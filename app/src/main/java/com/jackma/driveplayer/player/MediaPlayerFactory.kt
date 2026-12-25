package com.jackma.driveplayer.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.jackma.driveplayer.GDrivePlayerApp
import okhttp3.OkHttpClient

object MediaPlayerFactory {
    private val DRIVE_FILE_ID_REGEX = Regex("/drive/v3/files/([^/?]+)")

    @OptIn(UnstableApi::class)
    fun createExoPlayer(
        context: Context,
        okHttpClient: OkHttpClient,
        isAudioOnly: Boolean = false,
        seekIncrementMs: Long = 15_000L
    ): ExoPlayer {
        // Wrap OkHttpDataSource in DefaultDataSource + ResolvingDataSource so:
        // 1) Already-queued MediaItems dynamically resolve to local file:// cache the moment
        //    offline caching finishes (playing offline seamlessly without rebuilding the queue).
        // 2) If a cached file is deleted, it cleanly falls back to the remote Google Drive URL
        //    instead of failing on a dead file:// URI.
        val okHttpFactory = OkHttpDataSource.Factory(okHttpClient)
        val baseFactory = DefaultDataSource.Factory(context, okHttpFactory)
        val resolvingFactory = ResolvingDataSource.Factory(baseFactory) { dataSpec: DataSpec ->
            resolveCacheOrRemote(dataSpec)
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(resolvingFactory)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(
                if (isAudioOnly) {
                    C.AUDIO_CONTENT_TYPE_MUSIC
                } else {
                    C.AUDIO_CONTENT_TYPE_MOVIE
                }
            )
            .build()

        val safeIncrement = seekIncrementMs.coerceIn(5_000L, 60_000L)

        // handleAudioFocus = false: delegated to AudioFocusController so transient loss,
        // delayed focus gain, ducking, and user-initiated pauses never conflict.
        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, false)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(safeIncrement)
            .setSeekForwardIncrementMs(safeIncrement)
            .build()
    }

    @OptIn(UnstableApi::class)
    private fun resolveCacheOrRemote(dataSpec: DataSpec): DataSpec {
        val uri = dataSpec.uri
        val fileId = DRIVE_FILE_ID_REGEX.find(uri.toString())?.groupValues?.getOrNull(1)
            ?: return dataSpec
        val cachedFile = try {
            GDrivePlayerApp.instance.audioCacheManager.getCachedFile(fileId)
        } catch (_: Exception) {
            null
        }
        return if (cachedFile != null) {
            dataSpec.withUri(Uri.fromFile(cachedFile))
        } else {
            dataSpec
        }
    }
}
