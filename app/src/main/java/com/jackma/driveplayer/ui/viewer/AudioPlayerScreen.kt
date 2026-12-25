package com.jackma.driveplayer.ui.viewer

import android.content.ComponentName
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.jackma.driveplayer.GDrivePlayerApp
import com.jackma.driveplayer.SleepTimerMode
import com.jackma.driveplayer.data.model.DriveFile
import com.jackma.driveplayer.player.AudioPlaybackService
import com.jackma.driveplayer.ui.components.AppIcons
import com.jackma.driveplayer.ui.components.PlayingEqualizerBars
import com.jackma.driveplayer.ui.components.VinylCoverPreviewHost
import com.jackma.driveplayer.ui.components.VinylDiscArt
import com.jackma.driveplayer.ui.components.rememberVinylCoverState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioPlayerScreen(
    fileId: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val app = GDrivePlayerApp.instance
    val historyStore = app.playbackHistoryStore
    val cacheManager = app.audioCacheManager
    val bookmarkStore = app.bookmarkStore
    val settings by app.settingsStore.settings.collectAsState()
    val progressMap by historyStore.progressMapFlow.collectAsState()
    val liveState by app.liveAudioState.collectAsState()
    val cachedItems by cacheManager.cachedItems.collectAsState()
    val activeDownloads by cacheManager.activeDownloads.collectAsState()
    val allBookmarks by bookmarkStore.bookmarks.collectAsState()
    val sleepMode by app.sleepTimerMode.collectAsState()
    val sleepRemainingSec by app.sleepTimerRemainingSec.collectAsState()
    val vinylStatus by app.vinylCoverRepository.status.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()

    var playlist by remember(fileId) {
        mutableStateOf(
            run {
                val current = app.currentMediaList
                if (current.isNotEmpty() && current.any { it.id == fileId }) {
                    current
                } else {
                    val saved = historyStore.lastAudioSessionFlow.value
                    if (saved != null && saved.queue.any { it.id == fileId }) {
                        app.currentMediaList = saved.queue
                        saved.queue
                    } else {
                        val fromHistory = historyStore.progressMapFlow.value[fileId]?.toDriveFile()
                        if (fromHistory != null) {
                            listOf(fromHistory)
                        } else {
                            current
                        }
                    }
                }
            }
        )
    }

    val initialIndex = remember(fileId) {
        playlist.indexOfFirst { it.id == fileId }.coerceAtLeast(0)
    }

    var controller by remember { mutableStateOf<MediaController?>(null) }
    var isConnecting by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(liveState.isPlaying) }
    var currentIndex by remember { mutableIntStateOf(initialIndex) }
    var currentPositionMs by remember { mutableLongStateOf(liveState.positionMs) }
    var durationMs by remember { mutableLongStateOf(liveState.durationMs) }
    var isUserSeeking by remember { mutableStateOf(false) }
    var sliderPositionMs by remember { mutableLongStateOf(0L) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val savedSession = remember { historyStore.lastAudioSessionFlow.value }
    // Only inherit savedSession.repeatMode when resuming the EXACT same queue & track;
    // starting a fresh multi-episode book queue that happens to share the same starting fileId
    // must use settings.defaultRepeatMode so a stale REPEAT_MODE_ONE never blocks auto-next.
    val initialRepeatMode = remember(fileId, playlist) {
        val isExactSameQueue = savedSession != null &&
            savedSession.fileId == fileId &&
            savedSession.queue.size == playlist.size &&
            savedSession.queue.map { it.id } == playlist.map { it.id }
        if (isExactSameQueue) {
            savedSession!!.repeatMode
        } else {
            settings.defaultRepeatMode
        }
    }
    var repeatMode by remember { mutableIntStateOf(initialRepeatMode) }
    var shuffleEnabled by remember { mutableStateOf(savedSession?.shuffleEnabled ?: false) }
    var playbackSpeed by remember { mutableFloatStateOf(savedSession?.playbackSpeed ?: settings.defaultPlaybackSpeed) }
    var resumedHint by remember { mutableStateOf<String?>(null) }

    var showQueueSheet by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showBookmarkSheet by remember { mutableStateOf(false) }
    var showAddBookmarkDialog by remember { mutableStateOf(false) }
    var bookmarkNoteInput by remember { mutableStateOf("") }
    var showCacheDialog by remember { mutableStateOf(false) }
    var showCoverPreview by remember { mutableStateOf(false) }
    var boundCoverUrls by remember { mutableStateOf<List<String>>(emptyList()) }

    fun syncUiFromController(mc: MediaController?) {
        val active = mc ?: return
        val liveMediaId = active.currentMediaItem?.mediaId
        val matchedIndex = if (!liveMediaId.isNullOrBlank()) {
            playlist.indexOfFirst { it.id == liveMediaId }
        } else {
            -1
        }
        currentIndex = if (matchedIndex >= 0) {
            matchedIndex
        } else {
            active.currentMediaItemIndex.coerceIn(0, (playlist.size - 1).coerceAtLeast(0))
        }
        isPlaying = active.isPlaying
        if (!isUserSeeking) {
            currentPositionMs = active.currentPosition.coerceAtLeast(0L)
            durationMs = active.duration.coerceAtLeast(0L)
        }
        repeatMode = active.repeatMode
        shuffleEnabled = active.shuffleModeEnabled
        playbackSpeed = active.playbackParameters.speed
    }

    fun persistNow(active: MediaController?) {
        val mc = active ?: return
        val liveMediaId = mc.currentMediaItem?.mediaId
        val activeFile = if (!liveMediaId.isNullOrBlank()) {
            playlist.firstOrNull { it.id == liveMediaId }
        } else {
            null
        } ?: playlist.getOrNull(
            mc.currentMediaItemIndex.coerceIn(0, (playlist.size - 1).coerceAtLeast(0))
        ) ?: return
        historyStore.saveLastAudioSession(
            fileId = activeFile.id,
            queue = playlist,
            positionMs = mc.currentPosition.coerceAtLeast(0L),
            durationMs = mc.duration.coerceAtLeast(0L),
            repeatMode = mc.repeatMode,
            shuffleEnabled = mc.shuffleModeEnabled,
            playbackSpeed = mc.playbackParameters.speed,
            folderId = app.currentBookFolderId,
            folderName = app.currentBookTitle
        )
        app.bookshelfStore.updateBookProgress(
            folderId = app.currentBookFolderId,
            fileId = activeFile.id,
            episodeName = activeFile.name,
            positionMs = mc.currentPosition.coerceAtLeast(0L),
            durationMs = mc.duration.coerceAtLeast(0L),
            forcePersist = true
        )
    }

    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START || event == Lifecycle.Event.ON_RESUME) {
                syncUiFromController(controller)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(liveState) {
        if (liveState.isServiceActive) {
            val matchedIndex = playlist.indexOfFirst { it.id == liveState.currentFileId }
            currentIndex = if (matchedIndex >= 0) {
                matchedIndex
            } else {
                liveState.currentIndex.coerceIn(0, (playlist.size - 1).coerceAtLeast(0))
            }
            isPlaying = liveState.isPlaying
            if (!isUserSeeking) {
                currentPositionMs = liveState.positionMs
                durationMs = liveState.durationMs
            }
            repeatMode = liveState.repeatMode
            shuffleEnabled = liveState.shuffleEnabled
            playbackSpeed = liveState.playbackSpeed
        }
    }

    DisposableEffect(context, fileId) {
        val sessionToken = SessionToken(
            context,
            ComponentName(context, AudioPlaybackService::class.java)
        )
        val controllerFuture = MediaController.Builder(context, sessionToken).buildAsync()
        var playerListener: Player.Listener? = null

        controllerFuture.addListener(
            {
                try {
                    val mediaController = controllerFuture.get()
                    controller = mediaController
                    isConnecting = false

                    val listener = object : Player.Listener {
                        override fun onIsPlayingChanged(playing: Boolean) {
                            syncUiFromController(mediaController)
                            persistNow(mediaController)
                        }

                        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                            syncUiFromController(mediaController)
                            persistNow(mediaController)
                        }

                        override fun onPositionDiscontinuity(
                            oldPosition: Player.PositionInfo,
                            newPosition: Player.PositionInfo,
                            reason: Int
                        ) {
                            syncUiFromController(mediaController)
                        }

                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_READY) {
                                errorMessage = null
                                syncUiFromController(mediaController)
                                persistNow(mediaController)
                            }
                        }

                        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                            if (mediaController.mediaItemCount > 0) {
                                val serviceIds = (0 until mediaController.mediaItemCount).mapNotNull { index ->
                                    mediaController.getMediaItemAt(index).mediaId.takeIf { it.isNotBlank() }
                                }
                                val currentIds = playlist.map { it.id }
                                if (serviceIds.isNotEmpty() && serviceIds != currentIds) {
                                    val expandedQueue = (0 until mediaController.mediaItemCount).mapNotNull { index ->
                                        val item = mediaController.getMediaItemAt(index)
                                        val id = item.mediaId.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                                        playlist.firstOrNull { it.id == id }
                                            ?: app.bookshelfStore.findBookByFileId(id)?.episodes?.firstOrNull { it.id == id }
                                            ?: DriveFile(
                                                id = id,
                                                name = item.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() } ?: id,
                                                mimeType = "audio/mpeg"
                                            )
                                    }
                                    if (expandedQueue.isNotEmpty()) {
                                        playlist = expandedQueue
                                        app.currentMediaList = expandedQueue
                                    }
                                }
                            }
                            syncUiFromController(mediaController)
                        }

                        override fun onRepeatModeChanged(newRepeatMode: Int) {
                            repeatMode = newRepeatMode
                        }

                        override fun onShuffleModeEnabledChanged(newShuffle: Boolean) {
                            shuffleEnabled = newShuffle
                        }

                        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                            playbackSpeed = playbackParameters.speed
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            errorMessage = "音频播放失败：${error.errorCodeName}（${error.message ?: "请检查网络或文件格式"}）"
                        }
                    }
                    playerListener = listener
                    mediaController.addListener(listener)

                    if (playlist.isNotEmpty()) {
                        val matchedBook = app.bookshelfStore.findBookByFileId(fileId)
                        val fileParentId = playlist.firstOrNull { it.id == fileId }?.parentId
                            ?.takeIf { !app.driveRepository.isKnownRootFolderId(it) }
                        val sessionFolderId = savedSession?.takeIf { it.queue.any { q -> q.id == fileId } }?.folderId
                            ?.takeIf { !app.driveRepository.isKnownRootFolderId(it) }
                        val resolvedFolderId = matchedBook?.folderId
                            ?: app.currentBookFolderId?.takeIf { !app.driveRepository.isKnownRootFolderId(it) }
                            ?: fileParentId
                            ?: sessionFolderId
                        val resolvedFolderTitle = matchedBook?.title
                            ?: app.currentBookTitle
                            ?: savedSession?.takeIf { it.queue.any { q -> q.id == fileId } }?.folderName
                        app.currentBookFolderId = resolvedFolderId
                        app.currentBookTitle = resolvedFolderTitle
                        val bookTitle = resolvedFolderTitle ?: "GDrive Player"
                        val mediaItems = playlist.map { file ->
                            // Always use canonical Drive URL; MediaPlayerFactory's ResolvingDataSource
                            // transparently switches to local offline cache when available and falls back
                            // to remote if cache is deleted.
                            MediaItem.Builder()
                                .setMediaId(file.id)
                                .setUri(app.driveRepository.mediaDownloadUrl(file.id))
                                .setMediaMetadata(
                                    MediaMetadata.Builder()
                                        .setTitle(file.name)
                                        .setAlbumTitle(bookTitle)
                                        .setArtist(bookTitle)
                                        .build()
                                )
                                .build()
                        }
                        val activeId = mediaController.currentMediaItem?.mediaId
                        val explicitRequestId = app.consumePendingAudioStartId()
                        val shouldKeepCurrentServicePlayback =
                            mediaController.mediaItemCount > 0 &&
                                !activeId.isNullOrBlank() &&
                                (explicitRequestId == null || activeId == explicitRequestId)

                        if (!shouldKeepCurrentServicePlayback) {
                            val targetId = explicitRequestId ?: fileId
                            // Clear any stale manual seek override when starting fresh playback
                            app.manualSeekOverrideFileId = null
                            val targetIdx = playlist.indexOfFirst { it.id == targetId }.coerceAtLeast(0)
                            val savedPos = if (settings.autoResumePlayback) {
                                historyStore.getResumePosition(targetId)
                            } else {
                                0L
                            }
                            val startPos = if (savedPos > 0L) {
                                savedPos
                            } else {
                                settings.audioSkipIntroSeconds * 1000L
                            }
                            if (savedPos > 0L) {
                                resumedHint = "已续播至 ${formatDuration(savedPos)}"
                            }
                            mediaController.setMediaItems(mediaItems, targetIdx, startPos)
                            mediaController.repeatMode = repeatMode
                            mediaController.shuffleModeEnabled = shuffleEnabled
                            mediaController.setPlaybackSpeed(playbackSpeed)
                            mediaController.prepare()
                            mediaController.play()
                            persistNow(mediaController)
                            // Trigger full-folder pagination AFTER setMediaItems so it can never
                            // race with initial queue setup, covering Folder/Bookshelf/Recent/Mini/Search.
                            val expandFolderId = matchedBook?.folderId ?: app.currentBookFolderId
                            val expandFolderTitle = matchedBook?.title ?: app.currentBookTitle
                            if (!expandFolderId.isNullOrBlank()) {
                                app.requestFolderExpansion(expandFolderId, expandFolderTitle)
                            } else {
                                // Legacy session or search item without cached parentId: reverse-lookup via Drive API
                                app.requestFolderExpansionByFile(targetId)
                            }
                        } else {
                            val serviceQueue = (0 until mediaController.mediaItemCount).mapNotNull { index ->
                                val item = mediaController.getMediaItemAt(index)
                                val id = item.mediaId.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                                playlist.firstOrNull { it.id == id }
                                    ?: historyStore.lastAudioSessionFlow.value?.queue?.firstOrNull { it.id == id }
                                    ?: DriveFile(
                                        id = id,
                                        name = item.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() } ?: id,
                                        mimeType = "audio/mpeg"
                                    )
                            }
                            if (serviceQueue.isNotEmpty()) {
                                playlist = serviceQueue
                                app.currentMediaList = serviceQueue
                                val activeIdx = serviceQueue.indexOfFirst { it.id == activeId }
                                if (activeIdx >= 0) currentIndex = activeIdx
                            }
                            if (explicitRequestId != null &&
                                explicitRequestId == activeId &&
                                !mediaController.isPlaying
                            ) {
                                mediaController.play()
                            }
                            val activeBook = activeId?.let { app.bookshelfStore.findBookByFileId(it) } ?: matchedBook
                            val expandFolderId = activeBook?.folderId ?: app.currentBookFolderId
                            val expandFolderTitle = activeBook?.title ?: app.currentBookTitle
                            if (!expandFolderId.isNullOrBlank()) {
                                app.requestFolderExpansion(expandFolderId, expandFolderTitle)
                            } else if (!activeId.isNullOrBlank()) {
                                app.requestFolderExpansionByFile(activeId)
                            }
                        }
                    }

                    syncUiFromController(mediaController)
                } catch (e: Exception) {
                    isConnecting = false
                    errorMessage = "无法连接音频播放服务：${e.message ?: "未知错误"}"
                }
            },
            ContextCompat.getMainExecutor(context)
        )

        onDispose {
            val activeController = controller
            persistNow(activeController)
            val activeListener = playerListener
            if (activeController != null && activeListener != null) {
                activeController.removeListener(activeListener)
            }
            MediaController.releaseFuture(controllerFuture)
        }
    }

    LaunchedEffect(controller, isPlaying) {
        val activeController = controller ?: return@LaunchedEffect
        var tick = 0
        while (true) {
            if (!isUserSeeking) {
                currentPositionMs = activeController.currentPosition.coerceAtLeast(0L)
                durationMs = activeController.duration.coerceAtLeast(0L)
            }
            if (tick > 0 && tick % 6 == 0) {
                persistNow(activeController)
            }
            if (!isPlaying) break
            delay(500L)
            tick++
        }
    }

    LaunchedEffect(resumedHint) {
        if (resumedHint != null) {
            delay(3500L)
            resumedHint = null
        }
    }

    val currentFile = playlist.getOrNull(currentIndex)
    val currentFileId = currentFile?.id ?: liveState.currentFileId.ifBlank { fileId }
    val currentTrackName = when {
        liveState.isServiceActive && liveState.currentTitle.isNotBlank() -> liveState.currentTitle
        else -> currentFile?.name
            ?: controller?.currentMediaItem?.mediaMetadata?.title?.toString()
            ?: "音频播放"
    }

    // Resolve bound character portraits (JSON mapping or Auto-Match folder)
    val (activeCoverUrl, coverCount) = rememberVinylCoverState(
        trackName = currentTrackName,
        isPlaying = isPlaying,
        intervalSeconds = settings.coverRotationIntervalSeconds,
        fileId = currentFileId
    )

    // Keep full URL list for tap-to-preview gallery (invalidated on vinylStatus.version change)
    LaunchedEffect(currentTrackName, currentFileId, vinylStatus.version) {
        boundCoverUrls = app.vinylCoverRepository.resolveCoverUrlsForTrack(
            trackName = currentTrackName,
            fileId = currentFileId
        )
    }

    val activeBook = remember(currentFileId) { app.bookshelfStore.findBookByFileId(currentFileId) }
    val cachedIdSet = remember(cachedItems) { cachedItems.map { it.fileId }.toSet() }
    val isCurrentCached = currentFileId in cachedIdSet
    val currentDownloadPct = activeDownloads[currentFileId]
    val trackBookmarks = remember(allBookmarks, currentFileId, activeBook?.folderId) {
        allBookmarks.filter { bm ->
            bm.fileId == currentFileId ||
                (!activeBook?.folderId.isNullOrBlank() && bm.bookId == activeBook?.folderId)
        }
    }

    val skipMs = settings.skipIntervalSeconds * 1000L
    val safeDuration = durationMs.coerceAtLeast(1L)
    val displayPos = if (isUserSeeking) sliderPositionMs else currentPositionMs
    val progressFraction = if (durationMs > 0L) {
        (displayPos.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回"
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = if (isPlaying) "正在播放" else "已暂停",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (playlist.size > 1) {
                            Text(
                                text = "第 ${currentIndex + 1} / ${playlist.size} 集" +
                                    if (isCurrentCached) " · 已缓存" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showBookmarkSheet = true }) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "书签",
                            tint = if (trackBookmarks.isNotEmpty()) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    TextButton(
                        onClick = { showCacheDialog = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = when {
                                currentDownloadPct != null -> "${(currentDownloadPct * 100).toInt()}%"
                                isCurrentCached -> "已缓存"
                                else -> "缓存"
                            },
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    IconButton(onClick = { showQueueSheet = true }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.List,
                            contentDescription = "播放列表"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        // Note: Scaffold innerPadding already includes navigation bar insets (no duplicate padding)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isCompactHeight = maxHeight < 580.dp
            val isNarrowWidth = maxWidth < 360.dp
            val discSize = when {
                maxHeight < 500.dp -> 132.dp
                isCompactHeight -> 164.dp
                else -> 220.dp
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = maxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = if (isNarrowWidth) 14.dp else 20.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (isCompactHeight) 12.dp else 16.dp)
            ) {
                Spacer(modifier = Modifier.height(2.dp))

                // Signature Object: Vinyl Disc with character portrait & tap-to-preview
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            if (boundCoverUrls.isNotEmpty()) {
                                showCoverPreview = true
                            } else {
                                uiScope.launch {
                                    snackbarHostState.showSnackbar("当前音频未匹配到人物图，可在「设置 / 书架 → 人物图」配置")
                                }
                            }
                        }
                ) {
                    VinylDiscArt(
                        isPlaying = isPlaying,
                        progressFraction = progressFraction,
                        size = discSize,
                        coverImageUrl = activeCoverUrl
                    )
                }

                // Title & Hints
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = currentTrackName,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    if (coverCount > 0) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (coverCount > 1) {
                                "已绑定 $coverCount 张人物图 · 点击唱片查看大图"
                            } else {
                                "已绑定人物图 · 点击唱片查看大图"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (resumedHint != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(
                                text = resumedHint.orEmpty(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                if (errorMessage != null) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    errorMessage = null
                                    controller?.prepare()
                                    controller?.play()
                                }
                            ) {
                                Text("重试")
                            }
                        }
                    }
                }

                // Progress Slider + Monospace Time
                Column(modifier = Modifier.fillMaxWidth()) {
                    Slider(
                        value = displayPos.coerceIn(0L, safeDuration).toFloat(),
                        onValueChange = { value ->
                            isUserSeeking = true
                            sliderPositionMs = value.toLong()
                        },
                        onValueChangeFinished = {
                            app.manualSeekOverrideFileId = currentFileId
                            controller?.seekTo(sliderPositionMs)
                            currentPositionMs = sliderPositionMs
                            isUserSeeking = false
                            persistNow(controller)
                        },
                        valueRange = 0f..safeDuration.toFloat(),
                        enabled = controller != null && durationMs > 0L,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatDuration(displayPos),
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = formatDuration(durationMs),
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Transport Controls (compact Surface pills for ±15s so narrow screens & large fonts never clip)
                if (isConnecting) {
                    CircularProgressIndicator()
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(if (isNarrowWidth) 4.dp else 8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CompactSkipButton(
                            label = "-${settings.skipIntervalSeconds}s",
                            enabled = controller != null,
                            compact = isNarrowWidth,
                            onClick = {
                                val active = controller ?: return@CompactSkipButton
                                app.manualSeekOverrideFileId = currentFileId
                                val target = (active.currentPosition - skipMs).coerceAtLeast(0L)
                                active.seekTo(target)
                                currentPositionMs = target
                                persistNow(active)
                            },
                            modifier = Modifier.weight(1f)
                        )

                        IconButton(
                            onClick = { controller?.seekToPreviousMediaItem() },
                            enabled = controller?.hasPreviousMediaItem() == true,
                            modifier = Modifier.size(if (isNarrowWidth) 42.dp else 46.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.SkipPrevious,
                                contentDescription = "上一集",
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        FilledIconButton(
                            onClick = {
                                val active = controller ?: return@FilledIconButton
                                if (active.isPlaying) {
                                    active.pause()
                                } else {
                                    active.play()
                                }
                            },
                            enabled = controller != null,
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.size(if (isNarrowWidth) 62.dp else 68.dp)
                        ) {
                            Icon(
                                imageVector = if (isPlaying) AppIcons.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "暂停" else "播放",
                                modifier = Modifier.size(34.dp)
                            )
                        }

                        IconButton(
                            onClick = { controller?.seekToNextMediaItem() },
                            enabled = controller?.hasNextMediaItem() == true,
                            modifier = Modifier.size(if (isNarrowWidth) 42.dp else 46.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.SkipNext,
                                contentDescription = "下一集",
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        CompactSkipButton(
                            label = "+${settings.skipIntervalSeconds}s",
                            enabled = controller != null,
                            compact = isNarrowWidth,
                            onClick = {
                                val active = controller ?: return@CompactSkipButton
                                app.manualSeekOverrideFileId = currentFileId
                                val maxDur = active.duration.coerceAtLeast(0L)
                                val target = if (maxDur > 0L) {
                                    (active.currentPosition + skipMs).coerceAtMost(maxDur)
                                } else {
                                    active.currentPosition + skipMs
                                }
                                active.seekTo(target)
                                currentPositionMs = target
                                persistNow(active)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f, fill = false))

                // Bottom Studio Controls Row: 4 equal-width single-line pills
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val modeLabel = when {
                        shuffleEnabled -> "随机"
                        repeatMode == Player.REPEAT_MODE_ONE -> "单曲"
                        repeatMode == Player.REPEAT_MODE_ALL -> "循环"
                        else -> "顺序"
                    }
                    StudioControlPill(
                        label = modeLabel,
                        active = shuffleEnabled || repeatMode != Player.REPEAT_MODE_OFF,
                        onClick = {
                            val active = controller ?: return@StudioControlPill
                            when {
                                !shuffleEnabled && repeatMode == Player.REPEAT_MODE_ALL -> {
                                    active.repeatMode = Player.REPEAT_MODE_ONE
                                    active.shuffleModeEnabled = false
                                }
                                !shuffleEnabled && repeatMode == Player.REPEAT_MODE_ONE -> {
                                    active.repeatMode = Player.REPEAT_MODE_ALL
                                    active.shuffleModeEnabled = true
                                }
                                shuffleEnabled -> {
                                    active.shuffleModeEnabled = false
                                    active.repeatMode = Player.REPEAT_MODE_OFF
                                }
                                else -> {
                                    active.shuffleModeEnabled = false
                                    active.repeatMode = Player.REPEAT_MODE_ALL
                                }
                            }
                            repeatMode = active.repeatMode
                            shuffleEnabled = active.shuffleModeEnabled
                            persistNow(active)
                        },
                        modifier = Modifier.weight(1f)
                    )

                    StudioControlPill(
                        label = "${playbackSpeed}x",
                        active = playbackSpeed != 1.0f,
                        monospace = true,
                        onClick = { showSpeedDialog = true },
                        modifier = Modifier.weight(1f)
                    )

                    val sleepLabel = when (sleepMode) {
                        SleepTimerMode.END_OF_EPISODE -> "本集停"
                        SleepTimerMode.MINUTES ->
                            "${sleepRemainingSec / 60}:${String.format(Locale.US, "%02d", sleepRemainingSec % 60)}"
                        SleepTimerMode.OFF -> "定时"
                    }
                    StudioControlPill(
                        label = sleepLabel,
                        active = sleepMode != SleepTimerMode.OFF,
                        monospace = sleepMode == SleepTimerMode.MINUTES,
                        onClick = { showSleepDialog = true },
                        modifier = Modifier.weight(1f)
                    )

                    StudioControlPill(
                        label = "队列 ${playlist.size}",
                        active = false,
                        onClick = { showQueueSheet = true },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    // Bound Character Portraits Preview + Full-Screen Zoomable Lightbox
    if (showCoverPreview && boundCoverUrls.isNotEmpty()) {
        VinylCoverPreviewHost(
            trackName = currentTrackName,
            imageUrls = boundCoverUrls,
            onDismiss = { showCoverPreview = false }
        )
    }

    if (showSpeedDialog) {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text("播放倍速") },
            text = {
                Column {
                    speeds.forEach { spd ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    playbackSpeed = spd
                                    controller?.setPlaybackSpeed(spd)
                                    persistNow(controller)
                                    showSpeedDialog = false
                                }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${spd}x",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (spd == playbackSpeed) FontWeight.Bold else FontWeight.Normal,
                                color = if (spd == playbackSpeed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                            if (spd == playbackSpeed) {
                                Text("当前", color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) { Text("关闭") }
            }
        )
    }

    if (showSleepDialog) {
        AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            title = { Text("睡眠定时（到点渐弱淡出）") },
            text = {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                app.clearSleepTimer()
                                showSleepDialog = false
                            }
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("关闭定时", style = MaterialTheme.typography.bodyLarge)
                        if (sleepMode == SleepTimerMode.OFF) {
                            Text("当前", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                app.setSleepTimerEndOfEpisode()
                                showSleepDialog = false
                                uiScope.launch {
                                    snackbarHostState.showSnackbar("已设为播完本集后渐弱暂停")
                                }
                            }
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "播完本集自动停",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (sleepMode == SleepTimerMode.END_OF_EPISODE) {
                            Text("当前", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    listOf(15, 30, 45, 60).forEach { minutes ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    app.setSleepTimerMinutes(minutes)
                                    showSleepDialog = false
                                }
                                .padding(vertical = 10.dp)
                        ) {
                            Text(text = "$minutes 分钟后暂停", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepDialog = false }) { Text("取消") }
            }
        )
    }

    if (showCacheDialog) {
        val next5 = playlist.drop(currentIndex).take(5)
        AlertDialog(
            onDismissRequest = { showCacheDialog = false },
            title = { Text("离线缓存到本地") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "缓存后无网也能直接播放，不重复下载（可在「设置 → 离线缓存管理」清理）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = {
                            currentFile?.let { cacheManager.cacheTrack(it) }
                            showCacheDialog = false
                            uiScope.launch { snackbarHostState.showSnackbar("已加入离线缓存：当前集") }
                        },
                        enabled = currentFile != null && !isCurrentCached
                    ) {
                        Text(if (isCurrentCached) "当前集已缓存" else "缓存当前集")
                    }
                    if (next5.size > 1) {
                        TextButton(
                            onClick = {
                                cacheManager.cacheTracks(next5)
                                showCacheDialog = false
                                uiScope.launch { snackbarHostState.showSnackbar("正在后台缓存当前及后续 ${next5.size} 集") }
                            }
                        ) {
                            Text("缓存当前及后续 ${next5.size} 集")
                        }
                    }
                    if (playlist.size > 1) {
                        TextButton(
                            onClick = {
                                cacheManager.cacheTracks(playlist)
                                showCacheDialog = false
                                uiScope.launch { snackbarHostState.showSnackbar("正在后台缓存整本（共 ${playlist.size} 集）") }
                            }
                        ) {
                            Text("缓存整本（共 ${playlist.size} 集）")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCacheDialog = false }) { Text("关闭") }
            }
        )
    }

    if (showBookmarkSheet) {
        ModalBottomSheet(onDismissRequest = { showBookmarkSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "章节书签（${trackBookmarks.size}）",
                        style = MaterialTheme.typography.titleMedium
                    )
                    TextButton(
                        onClick = {
                            bookmarkNoteInput = ""
                            showAddBookmarkDialog = true
                        }
                    ) {
                        Icon(imageVector = Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("记下当前位置")
                    }
                }
                HorizontalDivider()
                if (trackBookmarks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "暂无书签，点右上角记下精彩情节时间点",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp)
                    ) {
                        items(trackBookmarks, key = { it.id }) { bm ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val active = controller
                                        if (active != null && active.mediaItemCount > 0) {
                                            val serviceIdx = (0 until active.mediaItemCount)
                                                .firstOrNull { active.getMediaItemAt(it).mediaId == bm.fileId }
                                            if (serviceIdx != null) {
                                                app.manualSeekOverrideFileId = bm.fileId
                                                active.seekTo(serviceIdx, bm.positionMs)
                                                active.play()
                                            }
                                        }
                                        showBookmarkSheet = false
                                    }
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = bm.note.ifBlank { bm.fileName },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${bm.fileName} · ${formatDuration(bm.positionMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { bookmarkStore.deleteBookmark(bm.id) }) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "删除书签",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddBookmarkDialog) {
        AlertDialog(
            onDismissRequest = { showAddBookmarkDialog = false },
            title = { Text("添加书签 (${formatDuration(displayPos)})") },
            text = {
                OutlinedTextField(
                    value = bookmarkNoteInput,
                    onValueChange = { bookmarkNoteInput = it },
                    placeholder = { Text("可选备注，例如：主角突破金丹期") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        bookmarkStore.addBookmark(
                            fileId = currentFileId,
                            fileName = currentTrackName,
                            bookId = activeBook?.folderId,
                            positionMs = displayPos,
                            note = bookmarkNoteInput
                        )
                        showAddBookmarkDialog = false
                        uiScope.launch { snackbarHostState.showSnackbar("书签已保存") }
                    }
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddBookmarkDialog = false }) { Text("取消") }
            }
        )
    }

    if (showQueueSheet) {
        val queueListState = rememberLazyListState()
        val sheetScope = rememberCoroutineScope()
        LaunchedEffect(showQueueSheet) {
            if (playlist.isNotEmpty()) {
                val target = (currentIndex - 2).coerceIn(0, playlist.lastIndex)
                queueListState.scrollToItem(target)
            }
        }

        ModalBottomSheet(onDismissRequest = { showQueueSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "章节队列（${playlist.size} 集）",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (playlist.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                val firstUnfinished = playlist.indexOfFirst { ep ->
                                    progressMap[ep.id]?.isFinished != true
                                }
                                if (firstUnfinished >= 0) {
                                    val active = controller
                                    if (active != null && firstUnfinished < active.mediaItemCount) {
                                        val item = playlist[firstUnfinished]
                                        val resumePos = if (settings.autoResumePlayback) {
                                            historyStore.getResumePosition(item.id)
                                        } else {
                                            0L
                                        }
                                        active.seekTo(firstUnfinished, resumePos)
                                        active.play()
                                        currentIndex = firstUnfinished
                                        persistNow(active)
                                    }
                                    showQueueSheet = false
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("最新未听", maxLines = 1, softWrap = false)
                        }
                        TextButton(
                            onClick = {
                                sheetScope.launch {
                                    val target = (currentIndex - 2).coerceIn(0, playlist.lastIndex)
                                    queueListState.animateScrollToItem(target)
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("定位当前", maxLines = 1, softWrap = false)
                        }
                    }
                }
                HorizontalDivider()
                LazyColumn(
                    state = queueListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp)
                ) {
                    itemsIndexed(playlist, key = { idx, item -> "${item.id}_$idx" }) { idx, item ->
                        val isCurrent = idx == currentIndex
                        val savedProg = progressMap[item.id]
                        val isFinished = savedProg?.isFinished == true
                        val isCached = item.id in cachedIdSet
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isCurrent) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    }
                                )
                                .clickable {
                                    val active = controller
                                    if (active != null && active.mediaItemCount > 0) {
                                        val serviceIdx = (0 until active.mediaItemCount)
                                            .firstOrNull { active.getMediaItemAt(it).mediaId == item.id }
                                            ?: idx
                                        if (serviceIdx < active.mediaItemCount) {
                                            val resumePos = if (settings.autoResumePlayback) {
                                                historyStore.getResumePosition(item.id)
                                            } else {
                                                0L
                                            }
                                            active.seekTo(serviceIdx, resumePos)
                                            active.play()
                                            currentIndex = idx
                                            persistNow(active)
                                        }
                                    }
                                    showQueueSheet = false
                                }
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = String.format(Locale.US, "%02d", idx + 1),
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(32.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                    color = when {
                                        isCurrent -> MaterialTheme.colorScheme.primary
                                        isFinished -> MaterialTheme.colorScheme.onSurfaceVariant
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val metaParts = buildList {
                                    if (isFinished) add("已听完")
                                    else if (savedProg != null && savedProg.positionMs > 0L) {
                                        add(
                                            "已播 ${formatDuration(savedProg.positionMs)}" +
                                                if (savedProg.durationMs > 0L) " / ${formatDuration(savedProg.durationMs)}" else ""
                                        )
                                    }
                                    if (isCached) add("已缓存")
                                }
                                if (metaParts.isNotEmpty()) {
                                    Text(
                                        text = metaParts.joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (isCurrent) {
                                Spacer(modifier = Modifier.width(8.dp))
                                PlayingEqualizerBars(
                                    isPlaying = isPlaying,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactSkipButton(
    label: String,
    enabled: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = if (compact) 12.sp else 13.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            color = if (enabled) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            },
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun StudioControlPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    monospace: Boolean = false
) {
    val bgColor = if (active) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    }
    val borderColor = if (active) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val textColor = if (active) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSeconds = ms / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
