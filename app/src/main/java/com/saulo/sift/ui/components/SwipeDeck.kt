package com.saulo.sift.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import com.saulo.sift.model.MediaItem
import com.saulo.sift.ui.icons.SiftIcons
import com.saulo.sift.ui.theme.KeepEmerald
import com.saulo.sift.ui.theme.TrashCoral
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

enum class SwipeTrigger { KEEP, TRASH }

@Immutable
private data class ExitingCard(
    val token: Long,
    val item: MediaItem,
    val startX: Float,
    val startY: Float,
    val startRotation: Float,
    val targetX: Float,
    val velocityX: Float,
    val trigger: SwipeTrigger
)

private object SwipePhysics {
    const val DISTANCE_THRESHOLD_FRACTION = 0.24f
    const val VELOCITY_THRESHOLD_DP_PER_SEC = 360f
    const val MIN_FLICK_DP = 18f
    const val EXIT_DURATION_MS = 115
    const val EXIT_DISTANCE_MULTIPLIER = 1.35f
    const val MAX_ROTATION_DEG = 14f
    const val SNAP_BACK_DAMPING = 0.78f
}

@Composable
fun SwipeDeck(
    items: List<MediaItem>,
    cursorIndex: Int,
    pendingTrigger: Pair<Long, SwipeTrigger>?,
    onTriggerConsumed: () -> Unit,
    onSwipeKeep: (MediaItem) -> Unit,
    onSwipeTrash: (MediaItem) -> Unit,
    onTapInspect: (MediaItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val topItem = items.getOrNull(cursorIndex)
    val nextItem = items.getOrNull(cursorIndex + 1)

    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val exitingCards = remember { mutableStateListOf<ExitingCard>() }
    var exitSeq by remember { mutableLongStateOf(0L) }

    val latestKeep by rememberUpdatedState(onSwipeKeep)
    val latestTrash by rememberUpdatedState(onSwipeTrash)
    val latestConsume by rememberUpdatedState(onTriggerConsumed)

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val cardWidthPx = with(density) { maxWidth.toPx().coerceAtLeast(1f) }
        val cardHeightPx = with(density) { maxHeight.toPx().coerceAtLeast(1f) }
        val swipeThresholdPx = cardWidthPx * SwipePhysics.DISTANCE_THRESHOLD_FRACTION
        val velocityThresholdPx = with(density) { SwipePhysics.VELOCITY_THRESHOLD_DP_PER_SEC.dp.toPx() }
        val minFlickPx = with(density) { SwipePhysics.MIN_FLICK_DP.dp.toPx() }

        // Prefetch next 5 cards into Coil RAM cache at exact card pixel size for zero decode stall
        LaunchedEffect(cursorIndex, items.size, cardWidthPx, cardHeightPx) {
            val loader = context.imageLoader
            val w = cardWidthPx.toInt().coerceIn(320, 1440)
            val h = cardHeightPx.toInt().coerceIn(320, 2160)
            for (offset in 1..5) {
                val upcoming = items.getOrNull(cursorIndex + offset) ?: break
                loader.enqueue(
                    ImageRequest.Builder(context)
                        .data(upcoming.uri)
                        .size(w, h)
                        .apply { if (upcoming.isVideo) videoFrameMillis(500L) }
                        .build()
                )
            }
        }

        val offsetX = remember(topItem?.stableKey) { Animatable(0f) }
        val offsetY = remember(topItem?.stableKey) { Animatable(0f) }

        fun commitSwipe(item: MediaItem, trigger: SwipeTrigger, velocityX: Float) {
            val signDir = if (trigger == SwipeTrigger.KEEP) 1f else -1f
            val startX = offsetX.value
            val startY = offsetY.value
            val startRot = (startX / cardWidthPx) * SwipePhysics.MAX_ROTATION_DEG
            val targetX = signDir * cardWidthPx * SwipePhysics.EXIT_DISTANCE_MULTIPLIER

            // 1. Hand off to non-blocking 115ms flyout layer
            exitingCards.add(
                ExitingCard(
                    token = ++exitSeq,
                    item = item,
                    startX = startX,
                    startY = startY,
                    startRotation = startRot,
                    targetX = targetX,
                    velocityX = velocityX,
                    trigger = trigger
                )
            )
            // 2. Immediately advance deck so next card & buttons are 100% live on frame 0
            if (trigger == SwipeTrigger.KEEP) latestKeep(item) else latestTrash(item)
        }

        // Instant non-blocking button trigger (zero 210ms lock -> spam Keep/Trash smoothly)
        LaunchedEffect(pendingTrigger) {
            val trigger = pendingTrigger ?: return@LaunchedEffect
            latestConsume()
            val item = topItem ?: return@LaunchedEffect
            val flingV = if (trigger.second == SwipeTrigger.KEEP) 1_800f else -1_800f
            commitSwipe(item, trigger.second, flingV)
        }

        // Underlay preview card — reads offsetX ONLY inside graphicsLayer (0 recompositions!)
        if (nextItem != null) {
            MediaCardSurface(
                item = nextItem,
                isActive = false,
                cardWidthPx = cardWidthPx.toInt(),
                cardHeightPx = cardHeightPx.toInt(),
                onTapInspect = {},
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val dragProgress = (abs(offsetX.value) / swipeThresholdPx).coerceIn(0f, 1f)
                        val scale = 0.94f + (0.06f * dragProgress)
                        scaleX = scale
                        scaleY = scale
                        alpha = 0.72f + (0.28f * dragProgress)
                    }
            )
        }

        // Active draggable top card — zero recompositions during 120Hz drag!
        if (topItem != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = offsetX.value
                        translationY = offsetY.value
                        rotationZ = (offsetX.value / cardWidthPx) * SwipePhysics.MAX_ROTATION_DEG
                    }
                    .pointerInput(topItem.stableKey, swipeThresholdPx) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val tracker = VelocityTracker()
                            tracker.addPosition(down.uptimeMillis, down.position)

                            scope.launch {
                                offsetX.stop()
                                offsetY.stop()
                            }

                            val completed = horizontalDrag(down.id) { change ->
                                change.consume()
                                tracker.addPosition(change.uptimeMillis, change.position)
                                val delta = change.positionChange()
                                scope.launch {
                                    offsetX.snapTo(offsetX.value + delta.x)
                                    offsetY.snapTo(offsetY.value + (delta.y * 0.35f))
                                }
                            }

                            val vx = tracker.calculateVelocity().x
                            val dx = offsetX.value

                            val fastRight = vx >= velocityThresholdPx && dx > minFlickPx
                            val fastLeft = vx <= -velocityThresholdPx && dx < -minFlickPx
                            val pastDist = abs(dx) >= swipeThresholdPx

                            when {
                                !completed -> {
                                    scope.launch {
                                        offsetX.animateTo(0f, spring(SwipePhysics.SNAP_BACK_DAMPING, Spring.StiffnessMedium))
                                    }
                                    scope.launch {
                                        offsetY.animateTo(0f, spring(SwipePhysics.SNAP_BACK_DAMPING, Spring.StiffnessMedium))
                                    }
                                }
                                fastRight || (pastDist && dx > 0f) -> {
                                    commitSwipe(topItem, SwipeTrigger.KEEP, vx)
                                }
                                fastLeft || (pastDist && dx < 0f) -> {
                                    commitSwipe(topItem, SwipeTrigger.TRASH, vx)
                                }
                                else -> {
                                    scope.launch {
                                        offsetX.animateTo(
                                            targetValue = 0f,
                                            initialVelocity = vx,
                                            animationSpec = spring(SwipePhysics.SNAP_BACK_DAMPING, Spring.StiffnessMedium)
                                        )
                                    }
                                    scope.launch {
                                        offsetY.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(SwipePhysics.SNAP_BACK_DAMPING, Spring.StiffnessMedium)
                                        )
                                    }
                                }
                            }
                        }
                    }
            ) {
                MediaCardSurface(
                    item = topItem,
                    isActive = true,
                    cardWidthPx = cardWidthPx.toInt(),
                    cardHeightPx = cardHeightPx.toInt(),
                    onTapInspect = { onTapInspect(topItem) },
                    modifier = Modifier.fillMaxSize()
                )

                // KEEP directional stamp — alpha driven in graphicsLayer (0 recompositions!)
                SwipeStampBadge(
                    label = "KEEP",
                    icon = Icons.Rounded.Check,
                    color = KeepEmerald,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(20.dp)
                        .graphicsLayer {
                            alpha = (offsetX.value / swipeThresholdPx).coerceIn(0f, 1f)
                        }
                )

                // TRASH directional stamp — alpha driven in graphicsLayer (0 recompositions!)
                SwipeStampBadge(
                    label = "TRASH",
                    icon = SiftIcons.DeleteOutline,
                    color = TrashCoral,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(20.dp)
                        .graphicsLayer {
                            alpha = (-offsetX.value / swipeThresholdPx).coerceIn(0f, 1f)
                        }
                )
            }
        }

        // Non-blocking 115ms exiting flyout overlay (never holds ExoPlayer, uses warm Coil cache)
        exitingCards.forEach { flying ->
            key(flying.token) {
                val animX = remember { Animatable(flying.startX) }
                val animAlpha = remember { Animatable(1f) }

                LaunchedEffect(flying.token) {
                    launch {
                        animX.animateTo(
                            targetValue = flying.targetX,
                            initialVelocity = flying.velocityX,
                            animationSpec = tween(
                                durationMillis = SwipePhysics.EXIT_DURATION_MS,
                                easing = FastOutLinearInEasing
                            )
                        )
                    }
                    launch {
                        animAlpha.animateTo(
                            targetValue = 0f,
                            animationSpec = tween(
                                durationMillis = SwipePhysics.EXIT_DURATION_MS,
                                easing = FastOutLinearInEasing
                            )
                        )
                    }
                    delay(SwipePhysics.EXIT_DURATION_MS.toLong() + 20L)
                    exitingCards.removeAll { it.token == flying.token }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(10f)
                        .graphicsLayer {
                            val span = abs(flying.targetX - flying.startX).coerceAtLeast(1f)
                            val progress = (abs(animX.value - flying.startX) / span).coerceIn(0f, 1f)
                            translationX = animX.value
                            translationY = flying.startY
                            rotationZ = flying.startRotation + (sign(flying.targetX) * 6f * progress)
                            alpha = animAlpha.value
                        }
                ) {
                    MediaCardSurface(
                        item = flying.item,
                        isActive = false,
                        cardWidthPx = cardWidthPx.toInt(),
                        cardHeightPx = cardHeightPx.toInt(),
                        onTapInspect = {},
                        modifier = Modifier.fillMaxSize()
                    )

                    val isKeep = flying.trigger == SwipeTrigger.KEEP
                    SwipeStampBadge(
                        label = if (isKeep) "KEEP" else "TRASH",
                        icon = if (isKeep) Icons.Rounded.Check else SiftIcons.DeleteOutline,
                        color = if (isKeep) KeepEmerald else TrashCoral,
                        modifier = Modifier
                            .align(if (isKeep) Alignment.TopStart else Alignment.TopEnd)
                            .padding(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MediaCardSurface(
    item: MediaItem,
    isActive: Boolean,
    cardWidthPx: Int,
    cardHeightPx: Int,
    onTapInspect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val dateLabel = remember(item.stableKey) { item.formattedDate() }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        color = Color(0xFF0B0E12),
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (item.isVideo && isActive) {
                VideoPlayerCard(
                    uri = item.uri,
                    durationLabel = item.formattedDuration,
                    isActive = true,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                val w = cardWidthPx.coerceIn(320, 1440)
                val h = cardHeightPx.coerceIn(320, 2160)
                val request = remember(item.uri, item.isVideo, w, h) {
                    ImageRequest.Builder(context)
                        .data(item.uri)
                        .size(w, h)
                        .apply {
                            if (item.isVideo) videoFrameMillis(500L)
                        }
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(enabled = isActive, onClick = onTapInspect)
                )
            }

            // Subtle bottom gradient & metadata overlay
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.78f)
                            )
                        )
                    )
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MetaPill(
                            text = item.formattedSize,
                            accent = if (item.sizeBytes >= 25L * 1024 * 1024) TrashCoral else Color.White
                        )
                        MetaPill(
                            text = item.bucketName,
                            icon = SiftIcons.Folder
                        )
                        if (item.isVideo) {
                            MetaPill(
                                text = "Video",
                                icon = SiftIcons.Videocam,
                                accent = KeepEmerald
                            )
                        }
                    }

                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    val subtitle = remember(item.stableKey) {
                        buildString {
                            append(item.displayName)
                            if (item.resolutionLabel.isNotEmpty()) {
                                append(" · ")
                                append(item.resolutionLabel)
                            }
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun MetaPill(
    text: String,
    icon: ImageVector? = null,
    accent: Color = Color.White
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(13.dp)
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = accent,
            maxLines = 1
        )
    }
}

@Composable
private fun SwipeStampBadge(
    label: String,
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color.Black.copy(alpha = 0.65f),
        border = BorderStroke(2.dp, color)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = color
            )
        }
    }
}
