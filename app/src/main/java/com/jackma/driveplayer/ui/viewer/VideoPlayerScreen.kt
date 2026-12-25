package com.jackma.driveplayer.ui.viewer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import com.jackma.driveplayer.GDrivePlayerApp
import com.jackma.driveplayer.data.model.DriveFile
import com.jackma.driveplayer.player.AudioFocusController
import com.jackma.driveplayer.player.MediaPlayerFactory
import com.jackma.driveplayer.ui.components.AppIcons
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun VideoPlayerScreen(
    fileId: String,
    fileName: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val driveRepository = GDrivePlayerApp.instance.driveRepository
    val historyStore = GDrivePlayerApp.instance.playbackHistoryStore
    val settings by GDrivePlayerApp.instance.settingsStore.settings.collectAsState()

    val videoFile = remember(fileId, fileName) {
        DriveFile(id = fileId, name = fileName, mimeType = "video/mp4")
    }

    var isFullscreen by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var playbackSpeed by remember { mutableFloatStateOf(settings.defaultPlaybackSpeed) }
    var speedMenuOpen by remember { mutableStateOf(false) }
    var resumedHint by remember { mutableStateOf<String?>(null) }

    val savedResumePos = remember(fileId) {
        if (settings.autoResumePlayback) {
            historyStore.getResumePosition(fileId)
        } else {
            0L
        }
    }
    val initialSeekPos = remember(fileId, savedResumePos, settings.videoSkipIntroSeconds) {
        if (savedResumePos > 0L) savedResumePos else settings.videoSkipIntroSeconds * 1000L
    }
    var userManuallySeeked by remember(fileId) { mutableStateOf(false) }

    val exoPlayer = remember(fileId) {
        MediaPlayerFactory.createExoPlayer(
            context = context,
            okHttpClient = driveRepository.authorizedHttpClient,
            isAudioOnly = false
        ).apply {
            setMediaItem(MediaItem.fromUri(driveRepository.mediaDownloadUrl(fileId)))
            if (initialSeekPos > 0L) {
                seekTo(initialSeekPos)
            }
            setPlaybackSpeed(settings.defaultPlaybackSpeed)
            prepare()
        }
    }

    LaunchedEffect(fileId, savedResumePos, initialSeekPos) {
        resumedHint = when {
            savedResumePos > 0L -> "已续播至 ${formatVideoDuration(savedResumePos)}"
            initialSeekPos > 0L -> "已跳过片头 ${formatVideoDuration(initialSeekPos)}"
            else -> null
        }
    }

    fun saveVideoProgress() {
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val dur = exoPlayer.duration.coerceAtLeast(0L)
        if (pos > 0L || dur > 0L) {
            historyStore.saveProgress(videoFile, pos, dur)
        }
    }

    DisposableEffect(exoPlayer) {
        val focusController = AudioFocusController(
            context = context,
            player = exoPlayer,
            isAudioOnly = false
        )
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                errorMessage = "视频播放失败：${error.errorCodeName}（${error.message ?: "请检查网络或文件格式"}）"
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                saveVideoProgress()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    userManuallySeeked = true
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    errorMessage = null
                    saveVideoProgress()
                }
            }
        }
        exoPlayer.addListener(listener)
        // Start only after AudioFocusController is attached and listening so focus is
        // requested before the first playWhenReady change is handled.
        exoPlayer.playWhenReady = true
        onDispose {
            saveVideoProgress()
            focusController.release()
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer) {
        var outroHandled = false
        while (true) {
            delay(1_000L)
            if (exoPlayer.isPlaying) {
                val pos = exoPlayer.currentPosition
                val dur = exoPlayer.duration
                val skipOutroMs = settings.videoSkipOutroSeconds * 1000L
                val skipIntroMs = settings.videoSkipIntroSeconds * 1000L
                if (!userManuallySeeked && !outroHandled && skipOutroMs > 0L &&
                    dur > skipIntroMs + skipOutroMs + 5_000L &&
                    pos >= dur - skipOutroMs
                ) {
                    outroHandled = true
                    saveVideoProgress()
                    exoPlayer.pause()
                }
                if ((pos / 1000L) % 3L == 0L) {
                    saveVideoProgress()
                }
            }
        }
    }

    LaunchedEffect(resumedHint) {
        if (resumedHint != null) {
            delay(3_500L)
            resumedHint = null
        }
    }

    LaunchedEffect(isFullscreen) {
        activity?.let { act ->
            act.requestedOrientation = if (isFullscreen) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            setSystemBarsVisible(act, visible = !isFullscreen)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activity?.let { act ->
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                setSystemBarsVisible(act, visible = true)
            }
        }
    }

    BackHandler(enabled = isFullscreen) {
        isFullscreen = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = true
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (resumedHint != null) {
            Surface(
                color = Color.Black.copy(alpha = 0.7f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 84.dp)
            ) {
                Text(
                    text = resumedHint.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }

        if (!isFullscreen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 6.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = Color.White
                    )
                }
                Text(
                    text = fileName,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box {
                    TextButton(onClick = { speedMenuOpen = true }) {
                        Text(text = "${playbackSpeed}x", color = Color.White)
                    }
                    DropdownMenu(
                        expanded = speedMenuOpen,
                        onDismissRequest = { speedMenuOpen = false }
                    ) {
                        listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                            DropdownMenuItem(
                                text = { Text("${spd}x") },
                                onClick = {
                                    playbackSpeed = spd
                                    exoPlayer.setPlaybackSpeed(spd)
                                    speedMenuOpen = false
                                }
                            )
                        }
                    }
                }
                IconButton(onClick = { isFullscreen = true }) {
                    Icon(
                        imageVector = AppIcons.Fullscreen,
                        contentDescription = "全屏横屏",
                        tint = Color.White
                    )
                }
            }
        } else {
            Surface(
                color = Color.Black.copy(alpha = 0.45f),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
            ) {
                IconButton(onClick = { isFullscreen = false }) {
                    Icon(
                        imageVector = AppIcons.FullscreenExit,
                        contentDescription = "退出全屏",
                        tint = Color.White
                    )
                }
            }
        }

        if (errorMessage != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = errorMessage.orEmpty(),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = {
                            errorMessage = null
                            exoPlayer.prepare()
                            exoPlayer.playWhenReady = true
                        }
                    ) {
                        Text("重试播放")
                    }
                }
            }
        }
    }
}

private fun formatVideoDuration(ms: Long): String {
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

private fun setSystemBarsVisible(activity: Activity, visible: Boolean) {
    val window = activity.window ?: return
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    if (visible) {
        controller.show(WindowInsetsCompat.Type.systemBars())
    } else {
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
