package com.jackma.driveplayer.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.Player

/**
 * Explicit Android AudioFocus state machine for ExoPlayer.
 *
 * Replaces Media3's built-in AudioFocusManager (which does not enable delayed focus gain
 * and can lose resume state across transient interruptions on OEM ROMs) with deterministic
 * handling for:
 * - AUDIOFOCUS_GAIN: resume if interrupted transiently or delayed; restore ducked volume.
 * - AUDIOFOCUS_LOSS_TRANSIENT: pause internally and remember to resume on gain.
 * - AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK: lower volume to 20% and restore on gain.
 * - AUDIOFOCUS_LOSS: pause internally; for audio-only playback, monitor external audio
 *   playback (e.g. Douyin/short video apps that take permanent focus and never return it)
 *   via AudioPlaybackCallback + bounded low-frequency polling, and automatically re-request
 *   audio focus and resume once external audio stays quiet for 1.5s.
 * - User manual pause / sleep timer / headphone unplug / STATE_ENDED: cancel all pending
 *   resume state immediately and never auto-resume.
 */
class AudioFocusController(
    context: Context,
    private val player: Player,
    private val isAudioOnly: Boolean
) {
    private val appContext = context.applicationContext
    private val audioManager =
        appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val audioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(
            if (isAudioOnly) {
                AudioAttributes.CONTENT_TYPE_MUSIC
            } else {
                AudioAttributes.CONTENT_TYPE_MOVIE
            }
        )
        .build()

    @Volatile
    var shouldResumeOnFocusGain: Boolean = false
        private set

    @Volatile
    var awaitingExternalAudioEnd: Boolean = false
        private set

    val hasPendingResume: Boolean
        get() = shouldResumeOnFocusGain || awaitingExternalAudioEnd

    private var hasAudioFocus: Boolean = false
    private var isDucked: Boolean = false
    private var preDuckVolume: Float = 1.0f
    private var released: Boolean = false
    private var focusAbandoned: Boolean = true
    // ExoPlayer dispatches listener callbacks asynchronously, so we count the
    // playWhenReady=false events produced by our own pauseInternally() calls.
    private var pendingInternalPauses: Int = 0

    // External audio monitor state (used after AUDIOFOCUS_LOSS in audio-only mode)
    private var monitorActive: Boolean = false
    private var lossStartedAtMs: Long = 0L
    private var quietSinceMs: Long = 0L

    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            if (released || !monitorActive || !awaitingExternalAudioEnd) return
            evaluateExternalAudioState()
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                // Headphones unplugged while waiting for external audio to end -> never auto-resume
                cancelPendingResume()
            }
        }
    }

    private val externalCheckRunnable = Runnable {
        if (released || !monitorActive || !awaitingExternalAudioEnd) return@Runnable
        evaluateExternalAudioState()
    }

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        if (released || focusAbandoned) return@OnAudioFocusChangeListener
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                stopExternalAudioMonitor()
                awaitingExternalAudioEnd = false
                hasAudioFocus = true
                restoreVolumeIfDucked()
                if (shouldResumeOnFocusGain) {
                    shouldResumeOnFocusGain = false
                    if (player.playbackState == Player.STATE_IDLE) {
                        player.prepare()
                    }
                    player.play()
                }
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hasAudioFocus = false
                val wasActive = (player.isPlaying || player.playWhenReady) &&
                    player.playbackState != Player.STATE_ENDED
                if (wasActive) {
                    shouldResumeOnFocusGain = true
                    pauseInternally()
                }
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (player.isPlaying || player.playWhenReady) {
                    if (!isDucked) {
                        preDuckVolume = player.volume.coerceIn(0f, 1f)
                        isDucked = true
                    }
                    player.volume = (preDuckVolume * DUCK_VOLUME_MULTIPLIER).coerceAtLeast(0.02f)
                }
            }

            AudioManager.AUDIOFOCUS_LOSS -> {
                val wasActive = ((player.isPlaying || player.playWhenReady) || shouldResumeOnFocusGain) &&
                    player.playbackState != Player.STATE_ENDED
                hasAudioFocus = false
                shouldResumeOnFocusGain = false
                restoreVolumeIfDucked()
                // Abandon focus BEFORE pauseInternally() so pendingInternalPauses stays
                // incremented when ExoPlayer asynchronously delivers onPlayWhenReadyChanged(false).
                abandonFocusInternal()
                pauseInternally()
                if (isAudioOnly && wasActive && player.mediaItemCount > 0) {
                    awaitingExternalAudioEnd = true
                    startExternalAudioMonitor()
                } else {
                    awaitingExternalAudioEnd = false
                    stopExternalAudioMonitor()
                }
            }
        }
    }

    private val focusRequest: AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(audioAttributes)
        .setAcceptsDelayedFocusGain(true)
        .setWillPauseWhenDucked(false)
        .setOnAudioFocusChangeListener(focusChangeListener, mainHandler)
        .build()

    private val playerListener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (released) return
            if (playWhenReady) {
                // User or service resumed playback; stop any external-loss monitor.
                stopExternalAudioMonitor()
                awaitingExternalAudioEnd = false
                // Any earlier internal pause event is now stale.
                pendingInternalPauses = 0
                if (!hasAudioFocus) {
                    requestFocusForPlayback()
                } else {
                    restoreVolumeIfDucked()
                }
            } else {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                    // Headphones unplugged / Bluetooth disconnected: never auto-resume.
                    cancelPendingResume()
                    abandonFocusInternal()
                    return
                }
                if (pendingInternalPauses > 0) {
                    pendingInternalPauses--
                    return
                }
                // Fallback for an internal pause whose event arrived after the flag/counter
                // was lost: focus is not held but a resume is pending, so keep it.
                if (hasPendingResume && !hasAudioFocus) {
                    return
                }
                // User manually paused (or focus request was denied).
                cancelPendingResume()
                abandonFocusInternal()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (released) return
            if (playbackState == Player.STATE_ENDED) {
                cancelPendingResume()
                abandonFocusInternal()
            }
        }
    }

    init {
        player.addListener(playerListener)
        if (player.playWhenReady && player.playbackState != Player.STATE_ENDED) {
            requestFocusForPlayback()
        }
    }

    /**
     * Cancels any pending automatic resume (both transient focus gain and external-audio-end
     * monitoring). Call before service-initiated intentional pauses such as sleep timer or
     * end-of-episode stop.
     */
    fun cancelPendingResume() {
        shouldResumeOnFocusGain = false
        awaitingExternalAudioEnd = false
        stopExternalAudioMonitor()
        restoreVolumeIfDucked()
    }

    private fun startExternalAudioMonitor() {
        if (released) return
        stopExternalAudioMonitor()
        monitorActive = true
        lossStartedAtMs = SystemClock.elapsedRealtime()
        quietSinceMs = 0L
        try {
            audioManager.registerAudioPlaybackCallback(playbackCallback, mainHandler)
        } catch (_: Exception) {
            // Fallback to Handler polling below
        }
        try {
            ContextCompat.registerReceiver(
                appContext,
                noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (_: Exception) {
            // Best-effort noisy guard while waiting
        }
        mainHandler.postDelayed(externalCheckRunnable, MIN_INITIAL_WAIT_MS)
    }

    private fun stopExternalAudioMonitor() {
        mainHandler.removeCallbacks(externalCheckRunnable)
        if (!monitorActive) return
        monitorActive = false
        quietSinceMs = 0L
        try {
            audioManager.unregisterAudioPlaybackCallback(playbackCallback)
        } catch (_: Exception) {
            // Ignore if not registered
        }
        try {
            appContext.unregisterReceiver(noisyReceiver)
        } catch (_: Exception) {
            // Ignore if not registered
        }
    }

    private fun evaluateExternalAudioState() {
        if (released || !monitorActive || !awaitingExternalAudioEnd) return

        // If playback already resumed, ended, or queue was cleared, stop monitoring.
        if (player.isPlaying || player.playWhenReady ||
            player.playbackState == Player.STATE_ENDED ||
            player.mediaItemCount == 0
        ) {
            awaitingExternalAudioEnd = false
            stopExternalAudioMonitor()
            return
        }

        val now = SystemClock.elapsedRealtime()
        val elapsed = now - lossStartedAtMs
        if (elapsed >= MAX_MONITOR_DURATION_MS) {
            // Bounded timeout so we never poll indefinitely in the background.
            awaitingExternalAudioEnd = false
            stopExternalAudioMonitor()
            return
        }

        mainHandler.removeCallbacks(externalCheckRunnable)

        if (elapsed < MIN_INITIAL_WAIT_MS) {
            quietSinceMs = 0L
            mainHandler.postDelayed(externalCheckRunnable, MIN_INITIAL_WAIT_MS - elapsed)
            return
        }

        val externalQuiet = !audioManager.isMusicActive &&
            audioManager.mode == AudioManager.MODE_NORMAL
        if (externalQuiet) {
            if (quietSinceMs == 0L) {
                quietSinceMs = now
                mainHandler.postDelayed(externalCheckRunnable, QUIET_CONFIRM_MS)
                return
            }
            val quietElapsed = now - quietSinceMs
            if (quietElapsed >= QUIET_CONFIRM_MS) {
                attemptAutoResumeAfterExternalLoss()
                return
            }
            mainHandler.postDelayed(externalCheckRunnable, QUIET_CONFIRM_MS - quietElapsed)
        } else {
            quietSinceMs = 0L
            val nextDelay = if (elapsed < FAST_POLL_WINDOW_MS) {
                FAST_POLL_INTERVAL_MS
            } else {
                SLOW_POLL_INTERVAL_MS
            }
            mainHandler.postDelayed(externalCheckRunnable, nextDelay)
        }
    }

    private fun attemptAutoResumeAfterExternalLoss() {
        if (released ||
            player.isPlaying ||
            player.playWhenReady ||
            player.playbackState == Player.STATE_ENDED ||
            player.mediaItemCount == 0
        ) {
            stopExternalAudioMonitor()
            awaitingExternalAudioEnd = false
            return
        }
        // Final safety check so we never overlap with another active audio stream or call.
        if (audioManager.isMusicActive || audioManager.mode != AudioManager.MODE_NORMAL) {
            quietSinceMs = 0L
            mainHandler.postDelayed(externalCheckRunnable, FAST_POLL_INTERVAL_MS)
            return
        }

        stopExternalAudioMonitor()
        awaitingExternalAudioEnd = false

        focusAbandoned = false
        val result = audioManager.requestAudioFocus(focusRequest)
        when (result) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                hasAudioFocus = true
                shouldResumeOnFocusGain = false
                restoreVolumeIfDucked()
                if (player.playbackState == Player.STATE_IDLE) {
                    player.prepare()
                }
                player.play()
            }

            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                hasAudioFocus = false
                shouldResumeOnFocusGain = true
            }

            else -> {
                hasAudioFocus = false
                shouldResumeOnFocusGain = false
                focusAbandoned = true
            }
        }
    }

    private fun requestFocusForPlayback() {
        focusAbandoned = false
        val result = audioManager.requestAudioFocus(focusRequest)
        when (result) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                hasAudioFocus = true
                shouldResumeOnFocusGain = false
                restoreVolumeIfDucked()
            }

            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                hasAudioFocus = false
                shouldResumeOnFocusGain = true
                pauseInternally()
            }

            else -> {
                hasAudioFocus = false
                shouldResumeOnFocusGain = false
                pauseInternally()
                abandonFocusInternal()
            }
        }
    }

    private fun pauseInternally() {
        if (player.playWhenReady) {
            pendingInternalPauses++
        }
        player.pause()
    }

    private fun restoreVolumeIfDucked() {
        if (isDucked) {
            player.volume = preDuckVolume
            isDucked = false
        }
    }

    private fun abandonFocusInternal() {
        hasAudioFocus = false
        focusAbandoned = true
        pendingInternalPauses = 0
        try {
            audioManager.abandonAudioFocusRequest(focusRequest)
        } catch (_: Exception) {
            // Ignore if already abandoned
        }
    }

    fun release() {
        if (released) return
        released = true
        cancelPendingResume()
        player.removeListener(playerListener)
        abandonFocusInternal()
    }

    companion object {
        private const val DUCK_VOLUME_MULTIPLIER = 0.2f
        private const val MIN_INITIAL_WAIT_MS = 2_000L
        private const val QUIET_CONFIRM_MS = 1_500L
        private const val FAST_POLL_WINDOW_MS = 60_000L
        private const val FAST_POLL_INTERVAL_MS = 1_500L
        private const val SLOW_POLL_INTERVAL_MS = 3_000L
        private const val MAX_MONITOR_DURATION_MS = 30 * 60 * 1000L
    }
}
