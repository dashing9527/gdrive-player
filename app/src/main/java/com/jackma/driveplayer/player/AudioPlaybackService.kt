package com.jackma.driveplayer.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.jackma.driveplayer.GDrivePlayerApp
import com.jackma.driveplayer.MainActivity
import com.jackma.driveplayer.SleepTimerMode
import com.jackma.driveplayer.data.model.DriveFile
import com.jackma.driveplayer.data.model.SortOrder
import com.jackma.driveplayer.data.playback.ChapterUtils
import com.jackma.driveplayer.data.playback.LiveAudioState
import com.jackma.driveplayer.data.playback.QueueSplicer
import com.jackma.driveplayer.data.settings.AutoPrecacheNetworkPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executor
import java.util.concurrent.Executors

@OptIn(UnstableApi::class)
class AudioPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var audioFocusController: AudioFocusController? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val bitmapExecutor = Executors.newSingleThreadExecutor()
    private var progressTickJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var artworkJob: Job? = null
    private var artworkRotationJob: Job? = null
    private var vinylVersionJob: Job? = null
    private var folderExpansionJob: Job? = null
    private var activeExpansionWorkerJob: Job? = null
    private var latestExpansionSeq: Long = 0L
    private val expandedFolderTimestamps = mutableMapOf<String, Long>()
    private var precacheSettingsJob: Job? = null
    private var autoPrecacheJob: Job? = null
    private var activePrecacheSignature: String = ""
    private var currentArtworkFileId: String = ""
    private var currentArtworkUrls: List<String> = emptyList()
    private var currentArtworkIndex: Int = 0
    private var currentArtworkAlbum: String? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private var lastIntroSkippedFileId: String? = null
    private var lastOutroSkippedFileId: String? = null
    private var preFadeVolume: Float? = null
    // ExoPlayer dispatches onPositionDiscontinuity asynchronously via ListenerSet;
    // count our own internal intro-skip seeks so they are never misclassified as user scrubs.
    private var pendingInternalSeeks: Int = 0
    private var consecutiveErrorRetries: Int = 0
    private var errorRetryJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        val app = GDrivePlayerApp.instance
        val skipSec = app.settingsStore.settings.value.skipIntervalSeconds
        val player = MediaPlayerFactory.createExoPlayer(
            context = this,
            okHttpClient = app.driveRepository.authorizedHttpClient,
            isAudioOnly = true,
            seekIncrementMs = skipSec * 1000L
        ).apply {
            pauseAtEndOfMediaItems = false
        }

        audioFocusController = AudioFocusController(
            context = this,
            player = player,
            isAudioOnly = true
        )

        // Authorized BitmapLoader with 1:1 portrait-aware center-crop so notification & lock
        // screen cover thumbnails never stretch or awkwardly crop vertical character art.
        val authorizedDataSourceFactory = DefaultDataSource.Factory(
            this,
            OkHttpDataSource.Factory(app.driveRepository.authorizedHttpClient)
        )
        val rawBitmapLoader = DataSourceBitmapLoader(
            MoreExecutors.listeningDecorator(bitmapExecutor),
            authorizedDataSourceFactory
        )
        val bitmapLoader = CacheBitmapLoader(
            SquareCenterCropBitmapLoader(
                delegate = rawBitmapLoader,
                executor = bitmapExecutor,
                maxSizePx = NOTIFICATION_ARTWORK_MAX_PX
            )
        )

        // Custom ±15s buttons rendered in Notification & Lock Screen alongside Prev / Play-Pause / Next
        val seekBackCommand = SessionCommand(ACTION_SEEK_BACK, Bundle.EMPTY)
        val seekForwardCommand = SessionCommand(ACTION_SEEK_FORWARD, Bundle.EMPTY)
        val seekBackButton = CommandButton.Builder()
            .setDisplayName("快退 ${skipSec}秒")
            .setIconResId(android.R.drawable.ic_media_rew)
            .setSessionCommand(seekBackCommand)
            .build()
        val seekForwardButton = CommandButton.Builder()
            .setDisplayName("快进 ${skipSec}秒")
            .setIconResId(android.R.drawable.ic_media_ff)
            .setSessionCommand(seekForwardCommand)
            .build()

        // Re-resolve current item artwork whenever user refreshes DrivePlayer/vinyl.json
        vinylVersionJob = serviceScope.launch {
            var lastVersion = app.vinylCoverRepository.status.value.version
            app.vinylCoverRepository.status.collect { status ->
                if (status.version != lastVersion) {
                    lastVersion = status.version
                    refreshArtworkForCurrentItem(player)
                }
            }
        }

        // Lazily paginate ALL episodes of the active book/folder and splice them into ExoPlayer
        // in exact natural chapter order without interrupting playback, so long books (>50/100/1000
        // chapters) never stop at page 1 across any entry point.
        folderExpansionJob = serviceScope.launch {
            app.pendingFolderExpansion.collect { req ->
                if (req != null) {
                    app.pendingFolderExpansion.value = null
                    if (req.seq < latestExpansionSeq) return@collect
                    latestExpansionSeq = req.seq
                    activeExpansionWorkerJob?.cancel()
                    activeExpansionWorkerJob = serviceScope.launch {
                        expandFolderEpisodesIntoQueue(
                            player = player,
                            requestedFolderId = req.folderId,
                            requestedFolderName = req.folderName,
                            fallbackFileId = req.fallbackFileId,
                            requestSeq = req.seq
                        )
                    }
                }
            }
        }

        // React immediately when user toggles auto-precache, changes episode count, network policy,
        // or cover rotation interval.
        precacheSettingsJob = serviceScope.launch {
            var lastTriple = Triple(
                app.settingsStore.settings.value.autoPrecacheEnabled,
                app.settingsStore.settings.value.autoPrecacheCount,
                app.settingsStore.settings.value.autoPrecacheNetworkPolicy
            )
            var lastRotationSec = app.settingsStore.settings.value.coverRotationIntervalSeconds
            app.settingsStore.settings.collect { s ->
                val curTriple = Triple(
                    s.autoPrecacheEnabled,
                    s.autoPrecacheCount,
                    s.autoPrecacheNetworkPolicy
                )
                if (curTriple != lastTriple) {
                    lastTriple = curTriple
                    if (!s.autoPrecacheEnabled || !isPrecacheNetworkAllowed(s.autoPrecacheNetworkPolicy)) {
                        cancelAutoPrecache()
                    } else if (player.isPlaying) {
                        scheduleAutoPrecache(player, initialDelayMs = 500L)
                    }
                }
                if (s.coverRotationIntervalSeconds != lastRotationSec) {
                    lastRotationSec = s.coverRotationIntervalSeconds
                    updateArtworkRotation(player)
                }
            }
        }

        // Monitor network transitions (e.g. Cellular <-> Wi-Fi) so WIFI_ONLY starts/stops promptly
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val netCb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                serviceScope.launch {
                    val s = app.settingsStore.settings.value
                    if (!s.autoPrecacheEnabled) {
                        cancelAutoPrecache()
                    } else if (!isPrecacheNetworkAllowed(s.autoPrecacheNetworkPolicy)) {
                        cancelAutoPrecache()
                    } else if (player.isPlaying) {
                        scheduleAutoPrecache(player, initialDelayMs = 1_000L)
                    }
                }
            }

            override fun onLost(network: Network) {
                serviceScope.launch {
                    val s = app.settingsStore.settings.value
                    if (!s.autoPrecacheEnabled || !isPrecacheNetworkAllowed(s.autoPrecacheNetworkPolicy)) {
                        cancelAutoPrecache()
                    }
                }
            }
        }
        networkCallback = netCb
        try {
            connectivityManager?.registerDefaultNetworkCallback(netCb)
        } catch (_: Exception) {
            networkCallback = null
        }

        // Background sleep timer with 5-second volume fade-out (supports MINUTES & END_OF_EPISODE)
        sleepTimerJob = serviceScope.launch {
            while (isActive) {
                val mode = app.sleepTimerMode.value
                when (mode) {
                    SleepTimerMode.MINUTES -> {
                        val remaining = app.sleepTimerRemainingSec.value
                        if (remaining > 0) {
                            if (remaining <= FADE_OUT_SECONDS && player.isPlaying) {
                                applyFadeOutStep(player, remaining)
                            } else {
                                restorePreFadeVolume(player)
                            }
                            delay(1_000L)
                            if (app.sleepTimerMode.value == SleepTimerMode.MINUTES) {
                                val next = (app.sleepTimerRemainingSec.value - 1).coerceAtLeast(0)
                                app.sleepTimerRemainingSec.value = next
                                if (next == 0) {
                                    app.clearSleepTimer()
                                    audioFocusController?.cancelPendingResume()
                                    player.pause()
                                    restorePreFadeVolume(player)
                                    saveCurrentProgress(player)
                                    publishLiveState(player)
                                }
                            }
                        } else {
                            app.clearSleepTimer()
                            restorePreFadeVolume(player)
                            delay(500L)
                        }
                    }

                    SleepTimerMode.END_OF_EPISODE -> {
                        if (player.isPlaying) {
                            val dur = player.duration
                            val pos = player.currentPosition
                            val outroMs = app.settingsStore.settings.value.audioSkipOutroSeconds * 1000L
                            val effectiveEnd = if (dur > outroMs + 5_000L) dur - outroMs else dur
                            val remMs = effectiveEnd - pos
                            if (effectiveEnd > 0L && remMs in 1L..(FADE_OUT_SECONDS * 1000L)) {
                                val secLeft = ((remMs + 999L) / 1000L).toInt().coerceIn(1, FADE_OUT_SECONDS)
                                applyFadeOutStep(player, secLeft)
                            } else {
                                restorePreFadeVolume(player)
                            }
                        }
                        delay(500L)
                    }

                    SleepTimerMode.OFF -> {
                        restorePreFadeVolume(player)
                        delay(500L)
                    }
                }
            }
        }

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                publishLiveState(player)
                saveCurrentProgress(player)
                updateArtworkRotation(player)
                if (isPlaying) {
                    startPeriodicTick(player)
                    scheduleAutoPrecache(player)
                } else {
                    progressTickJob?.cancel()
                    cancelAutoPrecache()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val newFileId = mediaItem?.mediaId.orEmpty()
                if (app.manualSeekOverrideFileId != newFileId) {
                    app.manualSeekOverrideFileId = null
                }
                lastIntroSkippedFileId = null
                lastOutroSkippedFileId = null
                consecutiveErrorRetries = 0
                errorRetryJob?.cancel()

                // "Stop after current episode" mode: handle BOTH AUTO (next episode) AND REPEAT
                // (repeat-one or single-item repeat-all) so it always pauses cleanly.
                val isNaturalEpisodeEnd = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                if (isNaturalEpisodeEnd && app.sleepTimerMode.value == SleepTimerMode.END_OF_EPISODE) {
                    app.clearSleepTimer()
                    audioFocusController?.cancelPendingResume()
                    player.pause()
                    restorePreFadeVolume(player)
                } else if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
                ) {
                    maybeSkipAudioIntro(player)
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && player.playWhenReady) {
                        if (player.playbackState == Player.STATE_IDLE) {
                            player.prepare()
                        }
                        if (!player.isPlaying) {
                            player.play()
                        }
                    }
                }

                publishLiveState(player)
                saveCurrentProgress(player)
                refreshArtworkForCurrentItem(player)
                if (player.isPlaying || player.playWhenReady) {
                    scheduleAutoPrecache(player)
                } else {
                    cancelAutoPrecache()
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    if (pendingInternalSeeks > 0) {
                        pendingInternalSeeks--
                    } else if (oldPosition.mediaItemIndex == newPosition.mediaItemIndex) {
                        // In-track user seek (scrub / notification / headset) -> exempt from auto skip
                        val fid = player.currentMediaItem?.mediaId.orEmpty()
                        if (fid.isNotBlank()) {
                            app.manualSeekOverrideFileId = fid
                        }
                    }
                }
                publishLiveState(player)
                saveCurrentProgress(player)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    consecutiveErrorRetries = 0
                    errorRetryJob?.cancel()
                    maybeSkipAudioIntro(player)
                    refreshArtworkForCurrentItem(player)
                }
                if (playbackState == Player.STATE_ENDED) {
                    cancelAutoPrecache()
                    if (app.sleepTimerMode.value == SleepTimerMode.END_OF_EPISODE) {
                        app.clearSleepTimer()
                        restorePreFadeVolume(player)
                    } else if (player.hasNextMediaItem() && player.playWhenReady) {
                        // Safety net: if ExoPlayer ever lands in STATE_ENDED while a next episode
                        // exists and user did not request stop-at-end, advance and continue playing.
                        player.seekToNextMediaItem()
                        player.prepare()
                        player.play()
                    }
                } else if (playbackState == Player.STATE_IDLE) {
                    cancelAutoPrecache()
                }
                publishLiveState(player)
                if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) {
                    saveCurrentProgress(player)
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // Retry transient network / token errors during background episode transitions,
                // only if playback was still desired (never resume after manual/focus pause).
                if (consecutiveErrorRetries < MAX_ERROR_RETRIES &&
                    player.mediaItemCount > 0 &&
                    player.playWhenReady
                ) {
                    consecutiveErrorRetries++
                    errorRetryJob?.cancel()
                    errorRetryJob = serviceScope.launch {
                        delay(2_000L * consecutiveErrorRetries)
                        if (player.playWhenReady &&
                            player.playbackState == Player.STATE_IDLE &&
                            player.mediaItemCount > 0
                        ) {
                            player.prepare()
                            player.play()
                        }
                    }
                }
                publishLiveState(player)
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                publishLiveState(player)
                if (player.isPlaying) {
                    scheduleAutoPrecache(player)
                } else if (player.mediaItemCount == 0) {
                    cancelAutoPrecache()
                }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                publishLiveState(player)
                if (player.isPlaying) {
                    scheduleAutoPrecache(player)
                }
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                publishLiveState(player)
                if (player.isPlaying) {
                    scheduleAutoPrecache(player)
                }
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                publishLiveState(player)
            }
        })

        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val sessionCallback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                    .buildUpon()
                    .add(seekBackCommand)
                    .add(seekForwardCommand)
                    .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(sessionCommands)
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                val fid = player.currentMediaItem?.mediaId.orEmpty()
                if (fid.isNotBlank()) {
                    app.manualSeekOverrideFileId = fid
                }
                when (customCommand.customAction) {
                    ACTION_SEEK_BACK -> player.seekBack()
                    ACTION_SEEK_FORWARD -> player.seekForward()
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        }

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivityPendingIntent)
            .setBitmapLoader(bitmapLoader)
            .setCallback(sessionCallback)
            .setCustomLayout(listOf(seekBackButton, seekForwardButton))
            .build()
    }

    /**
     * Resolves all mapped cover URLs for the active episode (from `DrivePlayer/vinyl.json`,
     * auto-matched image folder, or book cover) and synchronizes both MediaSession artwork
     * (notification & lock screen) and [LiveAudioState] so multi-image rotation stays aligned.
     */
    private fun refreshArtworkForCurrentItem(player: Player) {
        val currentIdx = player.currentMediaItemIndex
        val currentItem = player.currentMediaItem ?: return
        val fileId = currentItem.mediaId
        if (fileId.isBlank()) return
        val title = currentItem.mediaMetadata.title?.toString().orEmpty()

        artworkJob?.cancel()
        artworkJob = serviceScope.launch {
            val app = GDrivePlayerApp.instance
            val matchedBook = app.bookshelfStore.findBookByFileId(fileId)
            val resolvedUrls = try {
                val mapped = app.vinylCoverRepository.resolveCoverUrlsForTrack(title, fileId)
                if (mapped.isNotEmpty()) mapped else listOfNotNull(matchedBook?.coverUrl)
            } catch (_: Exception) {
                listOfNotNull(matchedBook?.coverUrl)
            }

            if (player.currentMediaItemIndex != currentIdx ||
                player.currentMediaItem?.mediaId != fileId
            ) {
                return@launch
            }

            val changedTrackOrList = currentArtworkFileId != fileId || currentArtworkUrls != resolvedUrls
            currentArtworkFileId = fileId
            currentArtworkUrls = resolvedUrls
            currentArtworkAlbum = matchedBook?.title
            if (changedTrackOrList) {
                currentArtworkIndex = 0
            } else if (currentArtworkUrls.isNotEmpty()) {
                currentArtworkIndex = currentArtworkIndex.coerceIn(0, currentArtworkUrls.lastIndex)
            } else {
                currentArtworkIndex = 0
            }

            applyArtworkAtIndex(player, currentArtworkIndex)
            updateArtworkRotation(player)
        }
    }

    private fun applyArtworkAtIndex(player: Player, index: Int) {
        val currentIdx = player.currentMediaItemIndex
        val currentItem = player.currentMediaItem ?: return
        if (currentItem.mediaId != currentArtworkFileId) return

        val desiredUrl = currentArtworkUrls.getOrNull(index)
        val existingMeta = currentItem.mediaMetadata
        val desiredAlbum = currentArtworkAlbum ?: existingMeta.albumTitle?.toString()
        val desiredArtworkUri = desiredUrl?.let { Uri.parse(it) }
        val artworkChanged = existingMeta.artworkUri != desiredArtworkUri
        val albumChanged = !desiredAlbum.isNullOrBlank() && existingMeta.albumTitle?.toString() != desiredAlbum

        if (artworkChanged || albumChanged) {
            val metaBuilder = existingMeta.buildUpon()
            if (artworkChanged) {
                // Passing null explicitly clears stale artwork when source is OFF or empty
                metaBuilder.setArtworkUri(desiredArtworkUri)
            }
            if (albumChanged && !desiredAlbum.isNullOrBlank()) {
                metaBuilder.setAlbumTitle(desiredAlbum)
                metaBuilder.setArtist(desiredAlbum)
            }
            val updatedItem = currentItem.buildUpon()
                .setMediaMetadata(metaBuilder.build())
                .build()
            player.replaceMediaItem(currentIdx, updatedItem)
        }
        publishLiveState(player)
    }

    private fun updateArtworkRotation(player: Player) {
        artworkRotationJob?.cancel()
        artworkRotationJob = null
        if (!player.isPlaying || currentArtworkUrls.size <= 1) return
        val fileIdSnapshot = currentArtworkFileId
        artworkRotationJob = serviceScope.launch {
            val app = GDrivePlayerApp.instance
            while (isActive &&
                player.isPlaying &&
                currentArtworkFileId == fileIdSnapshot &&
                currentArtworkUrls.size > 1
            ) {
                val periodMs = app.settingsStore.settings.value
                    .coverRotationIntervalSeconds
                    .coerceIn(3, 120) * 1000L
                delay(periodMs)
                if (!isActive ||
                    !player.isPlaying ||
                    currentArtworkFileId != fileIdSnapshot ||
                    currentArtworkUrls.size <= 1
                ) {
                    break
                }
                currentArtworkIndex = (currentArtworkIndex + 1) % currentArtworkUrls.size
                applyArtworkAtIndex(player, currentArtworkIndex)
            }
        }
    }

    private fun applyFadeOutStep(player: Player, secondsRemaining: Int) {
        if (preFadeVolume == null) {
            preFadeVolume = player.volume.coerceIn(0.1f, 1.0f)
        }
        val base = preFadeVolume ?: 1.0f
        val factor = (secondsRemaining.toFloat() / FADE_OUT_SECONDS.toFloat()).coerceIn(0.1f, 1.0f)
        player.volume = (base * factor).coerceAtLeast(0.05f)
    }

    private fun restorePreFadeVolume(player: Player) {
        val saved = preFadeVolume ?: return
        player.volume = saved
        preFadeVolume = null
    }

    private fun maybeSkipAudioIntro(player: Player) {
        val app = GDrivePlayerApp.instance
        val skipIntroMs = app.settingsStore.settings.value.audioSkipIntroSeconds * 1000L
        if (skipIntroMs <= 0L) return
        val fileId = player.currentMediaItem?.mediaId.orEmpty()
        if (fileId.isBlank() || fileId == app.manualSeekOverrideFileId || fileId == lastIntroSkippedFileId) {
            return
        }
        val pos = player.currentPosition
        val dur = player.duration
        if (pos < skipIntroMs && (dur <= 0L || dur > skipIntroMs + 5_000L)) {
            lastIntroSkippedFileId = fileId
            pendingInternalSeeks++
            player.seekTo(skipIntroMs)
        }
    }

    private fun maybeSkipAudioOutro(player: Player) {
        val app = GDrivePlayerApp.instance
        val skipOutroMs = app.settingsStore.settings.value.audioSkipOutroSeconds * 1000L
        if (skipOutroMs <= 0L || !player.isPlaying) return
        val fileId = player.currentMediaItem?.mediaId.orEmpty()
        if (fileId.isBlank() || fileId == app.manualSeekOverrideFileId || fileId == lastOutroSkippedFileId) {
            return
        }
        val dur = player.duration
        val skipIntroMs = app.settingsStore.settings.value.audioSkipIntroSeconds * 1000L
        if (dur <= skipIntroMs + skipOutroMs + 5_000L) return
        val pos = player.currentPosition
        if (pos >= dur - skipOutroMs) {
            lastOutroSkippedFileId = fileId
            saveCurrentProgress(player)
            if (app.sleepTimerMode.value == SleepTimerMode.END_OF_EPISODE) {
                app.clearSleepTimer()
                audioFocusController?.cancelPendingResume()
                player.pause()
                restorePreFadeVolume(player)
                publishLiveState(player)
            } else if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                if (player.playbackState == Player.STATE_IDLE) {
                    player.prepare()
                }
                player.play()
            } else {
                // Last episode with repeat OFF: pause cleanly at outro
                audioFocusController?.cancelPendingResume()
                player.pause()
                publishLiveState(player)
            }
        }
    }

    private fun startPeriodicTick(player: Player) {
        progressTickJob?.cancel()
        progressTickJob = serviceScope.launch {
            var tickCount = 0
            while (isActive && player.isPlaying) {
                maybeSkipAudioOutro(player)
                publishLiveState(player)
                if (tickCount > 0 && tickCount % 6 == 0) {
                    saveCurrentProgress(player, forcePersist = false)
                }
                delay(500L)
                tickCount++
            }
            publishLiveState(player)
        }
    }

    private fun publishLiveState(player: Player) {
        val item = player.currentMediaItem
        val fileId = item?.mediaId.orEmpty()
        val title = item?.mediaMetadata?.title?.toString().orEmpty()
        val artworkUrl = if (fileId.isNotBlank() && fileId == currentArtworkFileId) {
            currentArtworkUrls.getOrNull(currentArtworkIndex)
        } else {
            null
        }
        val artworkCount = if (fileId.isNotBlank() && fileId == currentArtworkFileId) {
            currentArtworkUrls.size
        } else {
            0
        }
        GDrivePlayerApp.instance.liveAudioState.value = LiveAudioState(
            isServiceActive = fileId.isNotBlank() && player.mediaItemCount > 0,
            currentFileId = fileId,
            currentTitle = title,
            currentIndex = player.currentMediaItemIndex.coerceAtLeast(0),
            mediaItemCount = player.mediaItemCount,
            isPlaying = player.isPlaying,
            positionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = player.duration.coerceAtLeast(0L),
            repeatMode = player.repeatMode,
            shuffleEnabled = player.shuffleModeEnabled,
            playbackSpeed = player.playbackParameters.speed,
            playbackState = player.playbackState,
            currentArtworkUrl = artworkUrl,
            artworkCount = artworkCount
        )
    }

    private fun saveCurrentProgress(player: Player, forcePersist: Boolean = true) {
        val app = GDrivePlayerApp.instance
        val currentItem = player.currentMediaItem ?: return
        val fileId = currentItem.mediaId
        if (fileId.isBlank()) return
        val title = currentItem.mediaMetadata.title?.toString().orEmpty()
        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.coerceAtLeast(0L)
        app.playbackHistoryStore.updateCurrentAudioProgress(
            fileId = fileId,
            title = title,
            positionMs = pos,
            durationMs = dur,
            repeatMode = player.repeatMode,
            shuffleEnabled = player.shuffleModeEnabled,
            playbackSpeed = player.playbackParameters.speed
        )
        // BookshelfStore verifies fileId membership before updating, preventing cross-book corruption
        app.bookshelfStore.updateBookProgress(
            folderId = app.currentBookFolderId,
            fileId = fileId,
            episodeName = title,
            positionMs = pos,
            durationMs = dur,
            forcePersist = forcePersist
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player != null) {
            saveCurrentProgress(player)
            publishLiveState(player)
        }
        val waitingForResume = audioFocusController?.hasPendingResume == true
        if (player == null || (!player.playWhenReady && !waitingForResume) || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    private suspend fun expandFolderEpisodesIntoQueue(
        player: Player,
        requestedFolderId: String?,
        requestedFolderName: String?,
        fallbackFileId: String?,
        requestSeq: Long
    ) {
        val app = GDrivePlayerApp.instance
        try {
            if (requestSeq < latestExpansionSeq) return

            // Resolve & validate parent folder: NEVER expand Drive's root folder ("My Drive"),
            // whose real opaque ID is returned in `parents` instead of the literal string "root".
            var folderId = requestedFolderId?.takeIf { !app.driveRepository.isKnownRootFolderId(it) }
            var folderName = requestedFolderName?.takeIf { it.isNotBlank() }
            if (folderId == null && !fallbackFileId.isNullOrBlank()) {
                val resolved = app.driveRepository.getFileParentFolder(fallbackFileId)
                if (resolved == null) {
                    // Track sits directly in Drive root ("My Drive"): do not treat as a book
                    if (app.driveRepository.isKnownRootFolderId(app.currentBookFolderId)) {
                        app.currentBookFolderId = null
                        app.currentBookTitle = null
                    }
                    return
                }
                folderId = resolved.first
                folderName = resolved.second
            }
            val targetFolderId = folderId ?: return
            if (requestSeq < latestExpansionSeq) return

            // Verify targetFolderId is a real non-root subfolder (blocks root-level audio from
            // Search / All Audio / Root view whose parentId is the opaque rootFolderId).
            val verifiedFolderName = app.driveRepository.resolveExpandableFolderName(targetFolderId)
            if (verifiedFolderName == null) {
                if (app.currentBookFolderId == targetFolderId) {
                    app.currentBookFolderId = null
                    app.currentBookTitle = null
                }
                return
            }
            if (requestSeq < latestExpansionSeq) return

            // Skip redundant Drive API round-trip if we already expanded this exact folder
            // within the last 60s AND ExoPlayer already holds all known episodes of the book.
            val nowMs = System.currentTimeMillis()
            val lastExpanded = expandedFolderTimestamps[targetFolderId] ?: 0L
            val knownBook = app.bookshelfStore.books.value.firstOrNull { it.folderId == targetFolderId }
            if (nowMs - lastExpanded < FOLDER_EXPANSION_CACHE_MS &&
                knownBook != null &&
                knownBook.episodes.isNotEmpty() &&
                player.mediaItemCount >= knownBook.episodes.size
            ) {
                return
            }

            if (folderName.isNullOrBlank()) {
                folderName = knownBook?.title?.takeIf { it.isNotBlank() } ?: verifiedFolderName
            }

            val allFiles = app.driveRepository.listAllFilesInFolder(
                folderId = targetFolderId,
                sortOrder = SortOrder.NAME_ASC
            )
            if (requestSeq < latestExpansionSeq) return

            val fullAudios = ChapterUtils.sortNaturally(allFiles.filter { it.isAudio })
            if (fullAudios.isEmpty()) return

            val folderImg = allFiles.firstOrNull { it.isImage }
                ?.let { app.driveRepository.mediaDownloadUrl(it.id) }
            val book = app.bookshelfStore.upsertBook(
                folderId = targetFolderId,
                title = folderName,
                episodes = fullAudios,
                coverUrl = folderImg,
                replaceAll = true
            )
            val fullEpisodes = ChapterUtils.sortNaturally(book?.episodes ?: fullAudios)
            expandedFolderTimestamps[targetFolderId] = System.currentTimeMillis()

            // Wait briefly if MediaController is still setting initial items on cold start
            var activeId = player.currentMediaItem?.mediaId.orEmpty()
            var waitAttempts = 0
            while ((activeId.isBlank() || fullEpisodes.none { it.id == activeId }) && waitAttempts < 3) {
                delay(300L)
                if (requestSeq < latestExpansionSeq) return
                activeId = player.currentMediaItem?.mediaId.orEmpty()
                waitAttempts++
            }
            if (activeId.isBlank() || fullEpisodes.none { it.id == activeId }) return

            app.currentBookFolderId = targetFolderId
            app.currentBookTitle = folderName

            val currentQueueIds = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
            val curIdx = player.currentMediaItemIndex
            val splice = QueueSplicer.computeSplice(
                currentIds = currentQueueIds,
                currentIndex = curIdx,
                fullEpisodes = fullEpisodes
            )
            if (splice == null) {
                app.currentMediaList = fullEpisodes
                return
            }

            fun buildMediaItem(ep: DriveFile): MediaItem = MediaItem.Builder()
                .setMediaId(ep.id)
                .setUri(app.driveRepository.mediaDownloadUrl(ep.id))
                .setMediaMetadata(
                    androidx.media3.common.MediaMetadata.Builder()
                        .setTitle(ep.name)
                        .setAlbumTitle(folderName)
                        .setArtist(folderName)
                        .build()
                )
                .build()

            val afterItems = splice.addAfter.map(::buildMediaItem)
            val beforeItems = splice.addBefore.map(::buildMediaItem)

            // Splice strictly after & before currentMediaItemIndex so the active episode
            // continues playing uninterrupted while the entire queue aligns to natural chapter order.
            if (splice.removeAfterStart < splice.removeAfterEndExclusive) {
                player.removeMediaItems(splice.removeAfterStart, splice.removeAfterEndExclusive)
            }
            if (afterItems.isNotEmpty()) {
                player.addMediaItems(splice.removeAfterStart, afterItems)
            }
            if (splice.removeBeforeEndExclusive > 0) {
                player.removeMediaItems(0, splice.removeBeforeEndExclusive)
            }
            if (beforeItems.isNotEmpty()) {
                player.addMediaItems(0, beforeItems)
            }

            app.currentMediaList = fullEpisodes
            app.playbackHistoryStore.saveLastAudioSession(
                fileId = activeId,
                queue = fullEpisodes,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = player.duration.coerceAtLeast(0L),
                repeatMode = player.repeatMode,
                shuffleEnabled = player.shuffleModeEnabled,
                playbackSpeed = player.playbackParameters.speed,
                folderId = targetFolderId,
                folderName = folderName
            )
            publishLiveState(player)
            saveCurrentProgress(player, forcePersist = true)
            if (player.isPlaying) {
                scheduleAutoPrecache(player)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Best-effort background expansion; never disrupt active playback
        }
    }

    override fun onDestroy() {
        progressTickJob?.cancel()
        sleepTimerJob?.cancel()
        artworkJob?.cancel()
        artworkRotationJob?.cancel()
        vinylVersionJob?.cancel()
        folderExpansionJob?.cancel()
        activeExpansionWorkerJob?.cancel()
        precacheSettingsJob?.cancel()
        cancelAutoPrecache()
        errorRetryJob?.cancel()
        networkCallback?.let { cb ->
            try {
                connectivityManager?.unregisterNetworkCallback(cb)
            } catch (_: Exception) {
                // Ignore if already unregistered
            }
        }
        networkCallback = null
        connectivityManager = null
        GDrivePlayerApp.instance.clearSleepTimer()
        audioFocusController?.release()
        audioFocusController = null
        mediaSession?.run {
            restorePreFadeVolume(player)
            saveCurrentProgress(player)
            player.release()
            release()
        }
        mediaSession = null
        bitmapExecutor.shutdown()
        GDrivePlayerApp.instance.liveAudioState.value = LiveAudioState()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun isPrecacheNetworkAllowed(policy: AutoPrecacheNetworkPolicy): Boolean {
        val cm = connectivityManager
            ?: (getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        return when (policy) {
            AutoPrecacheNetworkPolicy.WIFI_ONLY ->
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            AutoPrecacheNetworkPolicy.ALWAYS -> true
        }
    }

    private fun cancelAutoPrecache() {
        autoPrecacheJob?.cancel()
        autoPrecacheJob = null
        activePrecacheSignature = ""
    }

    /**
     * Serially pre-caches the upcoming episodes (next episode first, then current if not yet
     * cached, then subsequent episodes up to [AppSettings.autoPrecacheCount]) in the background
     * without competing with active playback startup.
     */
    private fun scheduleAutoPrecache(
        player: Player,
        initialDelayMs: Long = PRECACHE_STARTUP_DELAY_MS
    ) {
        val app = GDrivePlayerApp.instance
        val settings = app.settingsStore.settings.value
        if (!settings.autoPrecacheEnabled || !isPrecacheNetworkAllowed(settings.autoPrecacheNetworkPolicy)) {
            cancelAutoPrecache()
            return
        }
        val count = player.mediaItemCount
        if (count <= 0) {
            cancelAutoPrecache()
            return
        }
        val currentIdx = player.currentMediaItemIndex.coerceIn(0, count - 1)
        val currentItem = player.getMediaItemAt(currentIdx)
        val currentFileId = currentItem.mediaId
        if (currentFileId.isBlank()) {
            cancelAutoPrecache()
            return
        }

        val upcomingCount = settings.autoPrecacheCount.coerceIn(0, 10)
        val timeline = player.currentTimeline
        val walkRepeat = if (player.repeatMode == Player.REPEAT_MODE_ONE) {
            Player.REPEAT_MODE_OFF
        } else {
            player.repeatMode
        }
        val shuffleEnabled = player.shuffleModeEnabled

        fun mediaItemToDriveFile(idx: Int): DriveFile? {
            val item = player.getMediaItemAt(idx)
            val id = item.mediaId
            if (id.isBlank()) return null
            val existing = app.currentMediaList.firstOrNull { it.id == id }
            if (existing != null) return existing
            return DriveFile(
                id = id,
                name = item.mediaMetadata.title?.toString().orEmpty().ifBlank { id },
                mimeType = "audio/mpeg",
                size = null,
                modifiedTime = null,
                thumbnailLink = null
            )
        }

        // Compute upcoming indices following ExoPlayer's actual playback order (including shuffle)
        val upcomingIndices = mutableListOf<Int>()
        if (upcomingCount >= 1 && !timeline.isEmpty) {
            var cursor = currentIdx
            repeat(upcomingCount) {
                val nextIdx = timeline.getNextWindowIndex(cursor, walkRepeat, shuffleEnabled)
                if (nextIdx == C.INDEX_UNSET || nextIdx == currentIdx || nextIdx in upcomingIndices) {
                    return@repeat
                }
                upcomingIndices.add(nextIdx)
                cursor = nextIdx
            }
        }

        val seen = linkedSetOf<String>()
        val orderedTargets = mutableListOf<DriveFile>()
        fun addIdx(idx: Int) {
            if (idx !in 0 until count) return
            val df = mediaItemToDriveFile(idx) ?: return
            if (seen.add(df.id)) orderedTargets.add(df)
        }

        // Priority 1: immediate next episode so chapter transition is instantaneous
        upcomingIndices.firstOrNull()?.let { addIdx(it) }
        // Priority 2: current episode (if not yet cached) so seek/replay/offline mid-chapter works
        addIdx(currentIdx)
        // Priority 3: remaining upcoming episodes 2..upcomingCount in playback order
        upcomingIndices.drop(1).forEach { addIdx(it) }

        val signature = buildString {
            append(currentFileId).append('|')
            append(settings.autoPrecacheEnabled).append('|')
            append(settings.autoPrecacheNetworkPolicy.name).append('|')
            append(upcomingCount).append('|')
            append(orderedTargets.joinToString(",") { it.id })
        }

        // Keep running if the exact same precache plan is already active
        if (autoPrecacheJob?.isActive == true && activePrecacheSignature == signature) {
            return
        }

        autoPrecacheJob?.cancel()
        activePrecacheSignature = signature
        autoPrecacheJob = serviceScope.launch {
            try {
                if (initialDelayMs > 0L) {
                    delay(initialDelayMs)
                }
                for (target in orderedTargets) {
                    if (!isActive || !player.isPlaying) return@launch
                    val liveSettings = app.settingsStore.settings.value
                    if (!liveSettings.autoPrecacheEnabled ||
                        !isPrecacheNetworkAllowed(liveSettings.autoPrecacheNetworkPolicy)
                    ) {
                        return@launch
                    }
                    if (app.audioCacheManager.isCached(target.id)) continue

                    var attempt = 0
                    var cached = false
                    while (!cached && attempt <= PRECACHE_SILENT_RETRIES && isActive && player.isPlaying) {
                        val s = app.settingsStore.settings.value
                        if (!s.autoPrecacheEnabled || !isPrecacheNetworkAllowed(s.autoPrecacheNetworkPolicy)) {
                            return@launch
                        }
                        cached = app.audioCacheManager.precacheTrackSuspending(
                            file = target,
                            protectFileId = currentFileId,
                            shouldContinue = {
                                val cur = app.settingsStore.settings.value
                                cur.autoPrecacheEnabled &&
                                    isPrecacheNetworkAllowed(cur.autoPrecacheNetworkPolicy)
                            }
                        )
                        if (!cached && attempt < PRECACHE_SILENT_RETRIES) {
                            delay(PRECACHE_RETRY_DELAY_MS)
                        }
                        attempt++
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Silent failure; never disturb active playback
            }
        }
    }

    companion object {
        private const val FADE_OUT_SECONDS = 5
        private const val MAX_ERROR_RETRIES = 2
        private const val FOLDER_EXPANSION_CACHE_MS = 60_000L
        private const val PRECACHE_STARTUP_DELAY_MS = 3_000L
        private const val PRECACHE_RETRY_DELAY_MS = 3_000L
        private const val PRECACHE_SILENT_RETRIES = 1
        private const val NOTIFICATION_ARTWORK_MAX_PX = 512
        private const val ACTION_SEEK_BACK = "com.jackma.driveplayer.action.SEEK_BACK"
        private const val ACTION_SEEK_FORWARD = "com.jackma.driveplayer.action.SEEK_FORWARD"
    }
}

/**
 * Wraps a Media3 [BitmapLoader] to produce a distortion-free 1:1 square Bitmap for system
 * notification & lock screen artwork. Vertical character portraits are cropped slightly toward
 * the upper third so faces remain centered without stretching.
 */
@OptIn(UnstableApi::class)
private class SquareCenterCropBitmapLoader(
    private val delegate: BitmapLoader,
    private val executor: Executor,
    private val maxSizePx: Int = 512
) : BitmapLoader {

    override fun supportsMimeType(mimeType: String): Boolean = delegate.supportsMimeType(mimeType)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
        return Futures.transform(
            delegate.decodeBitmap(data),
            { src -> cropToSquare(src, maxSizePx) },
            executor
        )
    }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        return Futures.transform(
            delegate.loadBitmap(uri),
            { src -> cropToSquare(src, maxSizePx) },
            executor
        )
    }

    private fun cropToSquare(src: Bitmap, maxSide: Int): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= 0 || h <= 0) return src

        val side = minOf(w, h)
        val left = (w - side) / 2
        // Bias vertical portrait crops slightly upward (~22% from top) to keep faces in frame
        val top = if (h > w) {
            ((h - side) * 0.22f).toInt().coerceIn(0, h - side)
        } else {
            (h - side) / 2
        }

        val cropped = if (left == 0 && top == 0 && w == side && h == side) {
            src
        } else {
            Bitmap.createBitmap(src, left, top, side, side)
        }

        if (side <= maxSide) {
            return cropped
        }

        val scaled = Bitmap.createScaledBitmap(cropped, maxSide, maxSide, true)
        if (cropped !== src && cropped !== scaled) {
            cropped.recycle()
        }
        return scaled
    }
}
