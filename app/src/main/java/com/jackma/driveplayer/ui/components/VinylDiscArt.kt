package com.jackma.driveplayer.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.jackma.driveplayer.GDrivePlayerApp
import kotlinx.coroutines.delay

/**
 * Resolves the mapped image URLs for [trackName] from `DrivePlayer/vinyl.json` and
 * rotates through them every [intervalSeconds] while [isPlaying] is true.
 * Pauses cleanly on the current image; resets to index 0 when [trackName] changes.
 */
@Composable
fun rememberVinylCoverState(
    trackName: String,
    isPlaying: Boolean,
    intervalSeconds: Int,
    fileId: String? = null
): Pair<String?, Int> {
    val app = GDrivePlayerApp.instance
    val liveState by app.liveAudioState.collectAsState()
    val useServiceArtwork = liveState.isServiceActive &&
        !fileId.isNullOrBlank() &&
        liveState.currentFileId == fileId

    val repo = app.vinylCoverRepository
    val configStatus by repo.status.collectAsState()
    var urls by remember(trackName, fileId, configStatus.version) { mutableStateOf<List<String>>(emptyList()) }
    var activeIndex by remember(trackName, fileId, configStatus.version) { mutableIntStateOf(0) }

    LaunchedEffect(trackName, fileId, configStatus.version, useServiceArtwork) {
        if (useServiceArtwork) return@LaunchedEffect
        activeIndex = 0
        urls = if (trackName.isBlank()) {
            emptyList()
        } else {
            repo.resolveCoverUrlsForTrack(trackName = trackName, fileId = fileId)
        }
    }

    LaunchedEffect(urls, isPlaying, intervalSeconds, useServiceArtwork) {
        if (useServiceArtwork || !isPlaying || urls.size <= 1) return@LaunchedEffect
        val periodMs = intervalSeconds.coerceIn(3, 120) * 1000L
        while (true) {
            delay(periodMs)
            activeIndex = (activeIndex + 1) % urls.size
        }
    }

    if (useServiceArtwork) {
        return liveState.currentArtworkUrl to liveState.artworkCount
    }

    val currentUrl = urls.getOrNull(activeIndex.coerceIn(0, (urls.size - 1).coerceAtLeast(0)))
    return currentUrl to urls.size
}

/**
 * Smooth frame-driven rotation angle that freezes at the exact angle when paused
 * (never snaps back to 0 degrees).
 */
@Composable
private fun rememberPreservedRotationAngle(
    isPlaying: Boolean,
    degreesPerSecond: Float
): Float {
    var angle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying, degreesPerSecond) {
        if (!isPlaying) return@LaunchedEffect
        var lastFrameNanos = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dtSec = ((now - lastFrameNanos).coerceIn(0L, 100_000_000L)) / 1_000_000_000f
            lastFrameNanos = now
            angle = (angle + degreesPerSecond * dtSec) % 360f
        }
    }
    return angle
}

/**
 * Signature Object: Tactile Vinyl Disc with an outer Amber progress arc.
 * Optionally renders a circular character portrait from Google Drive inside the spinning disc.
 */
@Composable
fun VinylDiscArt(
    isPlaying: Boolean,
    progressFraction: Float,
    modifier: Modifier = Modifier,
    size: Dp = 220.dp,
    coverImageUrl: String? = null
) {
    val accentColor = MaterialTheme.colorScheme.primary
    val trackBgColor = MaterialTheme.colorScheme.outlineVariant
    val rotationAngle = rememberPreservedRotationAngle(
        isPlaying = isPlaying,
        degreesPerSecond = 26f
    )
    val imageDiameter = (size - 26.dp) * 0.72f

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        // Base vinyl platter + outer progress ring
        Canvas(modifier = Modifier.fillMaxSize()) {
            val canvasSize = this.size.minDimension
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val strokeWidth = 4.dp.toPx()
            val arcInset = strokeWidth * 1.5f

            if (isPlaying) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.16f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = canvasSize * 0.52f
                    ),
                    radius = canvasSize * 0.52f,
                    center = center
                )
            }

            // Outer progress track
            drawArc(
                color = trackBgColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(arcInset, arcInset),
                size = Size(canvasSize - arcInset * 2f, canvasSize - arcInset * 2f),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )

            // Outer amber progress arc
            val sweep = (progressFraction.coerceIn(0f, 1f)) * 360f
            if (sweep > 0.5f) {
                drawArc(
                    color = accentColor,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(arcInset, arcInset),
                    size = Size(canvasSize - arcInset * 2f, canvasSize - arcInset * 2f),
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )
            }

            // Inner vinyl disc
            val discRadius = (canvasSize / 2f) - 13.dp.toPx()
            rotate(degrees = rotationAngle, pivot = center) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF282B33),
                            Color(0xFF15171C),
                            Color(0xFF0E1014)
                        ),
                        center = center,
                        radius = discRadius
                    ),
                    radius = discRadius,
                    center = center
                )

                drawArc(
                    color = Color.White.copy(alpha = 0.09f),
                    startAngle = -55f,
                    sweepAngle = 44f,
                    useCenter = true,
                    topLeft = Offset(center.x - discRadius, center.y - discRadius),
                    size = Size(discRadius * 2f, discRadius * 2f)
                )
                drawArc(
                    color = Color.White.copy(alpha = 0.06f),
                    startAngle = 125f,
                    sweepAngle = 44f,
                    useCenter = true,
                    topLeft = Offset(center.x - discRadius, center.y - discRadius),
                    size = Size(discRadius * 2f, discRadius * 2f)
                )

                val grooveFactors = listOf(0.92f, 0.84f, 0.76f, 0.64f, 0.52f)
                grooveFactors.forEach { factor ->
                    drawCircle(
                        color = Color.White.copy(alpha = 0.07f),
                        radius = discRadius * factor,
                        center = center,
                        style = Stroke(width = 0.8.dp.toPx())
                    )
                }

                // Default studio amber label (visible when no cover image or while loading)
                val labelRadius = discRadius * 0.34f
                drawCircle(
                    color = accentColor,
                    radius = labelRadius,
                    center = center
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.28f),
                    radius = labelRadius * 0.74f,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.85f),
                    radius = labelRadius * 0.12f,
                    center = Offset(center.x, center.y - labelRadius * 0.52f)
                )
                drawCircle(
                    color = Color(0xFF121418),
                    radius = labelRadius * 0.2f,
                    center = center
                )
            }
        }

        // Character portrait overlay clipped to circle inside the vinyl rim
        if (!coverImageUrl.isNullOrBlank()) {
            Crossfade(
                targetState = coverImageUrl,
                animationSpec = tween(durationMillis = 500),
                label = "vinyl_cover_crossfade"
            ) { url ->
                Box(
                    modifier = Modifier
                        .size(imageDiameter)
                        .graphicsLayer { rotationZ = rotationAngle }
                        .clip(CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = url,
                        imageLoader = GDrivePlayerApp.instance.imageLoader,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            // Subtle spindle hole & border ring on top of portrait so it stays unmistakably a vinyl disc
            Canvas(modifier = Modifier.size(imageDiameter)) {
                val r = this.size.minDimension / 2f
                val center = Offset(r, r)
                drawCircle(
                    color = Color.White.copy(alpha = 0.22f),
                    radius = r,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )
                drawCircle(
                    color = Color(0xFF121418).copy(alpha = 0.85f),
                    radius = r * 0.10f,
                    center = center
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.45f),
                    radius = r * 0.10f,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
            }
        }
    }
}

/**
 * Compact spinning vinyl badge for Mini Player & active list rows.
 * Supports optional circular cover image and preserves exact rotation angle when paused.
 */
@Composable
fun MiniVinylBadge(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    coverImageUrl: String? = null
) {
    val accentColor = MaterialTheme.colorScheme.primary
    val angle = rememberPreservedRotationAngle(
        isPlaying = isPlaying,
        degreesPerSecond = 55f
    )
    val imageSize = size * 0.78f

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2f
            val center = Offset(r, r)
            rotate(degrees = angle, pivot = center) {
                drawCircle(color = Color(0xFF191C22), radius = r, center = center)
                drawArc(
                    color = Color.White.copy(alpha = 0.18f),
                    startAngle = -50f,
                    sweepAngle = 48f,
                    useCenter = true,
                    topLeft = Offset.Zero,
                    size = Size(r * 2f, r * 2f)
                )
                drawArc(
                    color = Color.White.copy(alpha = 0.12f),
                    startAngle = 130f,
                    sweepAngle = 48f,
                    useCenter = true,
                    topLeft = Offset.Zero,
                    size = Size(r * 2f, r * 2f)
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.12f),
                    radius = r * 0.76f,
                    center = center,
                    style = Stroke(width = 0.8.dp.toPx())
                )
                drawCircle(color = accentColor, radius = r * 0.40f, center = center)
                drawCircle(
                    color = Color.White.copy(alpha = 0.9f),
                    radius = r * 0.09f,
                    center = Offset(center.x, center.y - r * 0.24f)
                )
                drawCircle(color = Color(0xFF191C22), radius = r * 0.13f, center = center)
            }
        }

        if (!coverImageUrl.isNullOrBlank()) {
            Crossfade(
                targetState = coverImageUrl,
                animationSpec = tween(durationMillis = 400),
                label = "mini_cover_crossfade"
            ) { url ->
                AsyncImage(
                    model = url,
                    imageLoader = GDrivePlayerApp.instance.imageLoader,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(imageSize)
                        .graphicsLayer { rotationZ = angle }
                        .clip(CircleShape)
                )
            }
            Canvas(modifier = Modifier.size(imageSize)) {
                val r = this.size.minDimension / 2f
                drawCircle(
                    color = Color(0xFF191C22).copy(alpha = 0.85f),
                    radius = r * 0.16f,
                    center = Offset(r, r)
                )
            }
        }
    }
}

/**
 * 3-bar animated equalizer indicator for active playing rows, queue sheet, and mini player.
 * Animates smoothly when playing and settles to a calm static level when paused.
 */
@Composable
fun PlayingEqualizerBars(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    width: Dp = 18.dp,
    height: Dp = 16.dp
) {
    val bar1: Float
    val bar2: Float
    val bar3: Float
    if (isPlaying) {
        val transition = rememberInfiniteTransition(label = "eq_bars")
        val a by transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 420, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_1"
        )
        val b by transition.animateFloat(
            initialValue = 0.90f,
            targetValue = 0.28f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 560, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_2"
        )
        val c by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.88f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 480, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_3"
        )
        bar1 = a
        bar2 = b
        bar3 = c
    } else {
        bar1 = 0.32f
        bar2 = 0.56f
        bar3 = 0.38f
    }

    Canvas(modifier = modifier.size(width = width, height = height)) {
        val barWidth = this.size.width / 5f
        val gap = barWidth
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
        val levels = listOf(bar1, bar2, bar3)
        levels.forEachIndexed { idx, frac ->
            val h = (this.size.height * frac).coerceAtLeast(barWidth)
            val left = idx * (barWidth + gap)
            drawRoundRect(
                color = color,
                topLeft = Offset(left, this.size.height - h),
                size = Size(barWidth, h),
                cornerRadius = corner
            )
        }
    }
}
