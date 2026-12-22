package com.saulo.sift.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import androidx.compose.ui.platform.LocalContext
import com.saulo.sift.model.MediaItem
import com.saulo.sift.ui.theme.KeepEmerald
import com.saulo.sift.ui.theme.TrashCoral
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

enum class SwipeTrigger { KEEP, TRASH }

@Composable
fun SwipeDeck(
    items: List<MediaItem>,
    pendingTrigger: Pair<Long, SwipeTrigger>?,
    onTriggerConsumed: () -> Unit,
    onSwipeKeep: (MediaItem) -> Unit,
    onSwipeTrash: (MediaItem) -> Unit,
    onTapInspect: (MediaItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val topItem = items.firstOrNull() ?: return
    val nextItem = items.getOrNull(1)

    val density = LocalDensity.current
    val screenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    val swipeThresholdPx = screenWidthPx * 0.28f

    val offsetX = remember(topItem.stableKey) { Animatable(0f) }
    val offsetY = remember(topItem.stableKey) { Animatable(0f) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(pendingTrigger) {
        val trigger = pendingTrigger ?: return@LaunchedEffect
        val itemToSwipe = topItem
        try {
            val targetX = if (trigger.second == SwipeTrigger.KEEP) screenWidthPx * 1.35f else -screenWidthPx * 1.35f
            offsetX.animateTo(targetX, animationSpec = tween(durationMillis = 210))
            if (trigger.second == SwipeTrigger.KEEP) {
                onSwipeKeep(itemToSwipe)
            } else {
                onSwipeTrash(itemToSwipe)
            }
        } finally {
            onTriggerConsumed()
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        // Underlay preview card
        if (nextItem != null) {
            val dragProgress = (abs(offsetX.value) / swipeThresholdPx).coerceIn(0f, 1f)
            val scale = 0.94f + (0.06f * dragProgress)
            MediaCardSurface(
                item = nextItem,
                isActive = false,
                onTapInspect = {},
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        alpha = 0.72f + (0.28f * dragProgress)
                    }
            )
        }

        // Active draggable top card
        val rotationDeg = (offsetX.value / screenWidthPx) * 14f
        val keepAlpha = (offsetX.value / swipeThresholdPx).coerceIn(0f, 1f)
        val trashAlpha = (-offsetX.value / swipeThresholdPx).coerceIn(0f, 1f)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(offsetX.value.roundToInt(), offsetY.value.roundToInt()) }
                .graphicsLayer { rotationZ = rotationDeg }
                .pointerInput(topItem.stableKey) {
                    detectDragGestures(
                        onDragEnd = {
                            scope.launch {
                                when {
                                    offsetX.value > swipeThresholdPx -> {
                                        offsetX.animateTo(screenWidthPx * 1.35f, tween(180))
                                        onSwipeKeep(topItem)
                                    }
                                    offsetX.value < -swipeThresholdPx -> {
                                        offsetX.animateTo(-screenWidthPx * 1.35f, tween(180))
                                        onSwipeTrash(topItem)
                                    }
                                    else -> {
                                        launch {
                                            offsetX.animateTo(
                                                0f,
                                                spring(
                                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                                    stiffness = Spring.StiffnessMedium
                                                )
                                            )
                                        }
                                        launch {
                                            offsetY.animateTo(
                                                0f,
                                                spring(
                                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                                    stiffness = Spring.StiffnessMedium
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                launch { offsetX.animateTo(0f, spring()) }
                                launch { offsetY.animateTo(0f, spring()) }
                            }
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            scope.launch {
                                offsetX.snapTo(offsetX.value + dragAmount.x)
                                offsetY.snapTo(offsetY.value + dragAmount.y * 0.35f)
                            }
                        }
                    )
                }
        ) {
            MediaCardSurface(
                item = topItem,
                isActive = true,
                onTapInspect = { onTapInspect(topItem) },
                modifier = Modifier.fillMaxSize()
            )

            // KEEP directional stamp (shown on right swipe)
            if (keepAlpha > 0.05f) {
                SwipeStampBadge(
                    label = "KEEP",
                    icon = Icons.Rounded.Check,
                    color = KeepEmerald,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(20.dp)
                        .alpha(keepAlpha)
                )
            }

            // TRASH directional stamp (shown on left swipe)
            if (trashAlpha > 0.05f) {
                SwipeStampBadge(
                    label = "TRASH",
                    icon = Icons.Rounded.DeleteOutline,
                    color = TrashCoral,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(20.dp)
                        .alpha(trashAlpha)
                )
            }
        }
    }
}

@Composable
private fun MediaCardSurface(
    item: MediaItem,
    isActive: Boolean,
    onTapInspect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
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
                val request = remember(item.uri, item.isVideo) {
                    ImageRequest.Builder(context)
                        .data(item.uri)
                        .apply {
                            if (item.isVideo) videoFrameMillis(500L)
                        }
                        .crossfade(180)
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
                            icon = Icons.Rounded.Folder
                        )
                        if (item.isVideo) {
                            MetaPill(
                                text = "Video",
                                icon = Icons.Rounded.Videocam,
                                accent = KeepEmerald
                            )
                        }
                    }

                    Text(
                        text = item.formattedDate,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    val subtitle = buildString {
                        append(item.displayName)
                        if (item.resolutionLabel.isNotEmpty()) {
                            append(" · ")
                            append(item.resolutionLabel)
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
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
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
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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
