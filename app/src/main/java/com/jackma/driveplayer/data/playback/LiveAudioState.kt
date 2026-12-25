package com.jackma.driveplayer.data.playback

import androidx.media3.common.Player

data class LiveAudioState(
    val isServiceActive: Boolean = false,
    val currentFileId: String = "",
    val currentTitle: String = "",
    val currentIndex: Int = 0,
    val mediaItemCount: Int = 0,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val repeatMode: Int = Player.REPEAT_MODE_ALL,
    val shuffleEnabled: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val playbackState: Int = Player.STATE_IDLE,
    val currentArtworkUrl: String? = null,
    val artworkCount: Int = 0
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}
