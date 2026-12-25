package com.saulo.sift.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.saulo.sift.model.MediaItem
import com.saulo.sift.model.SortOrder
import com.saulo.sift.model.formatFileSize
import com.saulo.sift.ui.DeckSession
import com.saulo.sift.ui.components.SwipeDeck
import com.saulo.sift.ui.components.SwipeTrigger
import com.saulo.sift.ui.icons.SiftIcons
import com.saulo.sift.ui.theme.KeepEmerald
import com.saulo.sift.ui.theme.SiftTheme
import com.saulo.sift.ui.theme.TabularStyle
import com.saulo.sift.ui.theme.TrashCoral
import kotlinx.coroutines.delay

@Composable
fun DeckScreen(
    session: DeckSession,
    sortOrder: SortOrder,
    stagedTrashCount: Int,
    stagedTrashBytes: Long,
    canUndo: Boolean,
    isTrashSheetOpen: Boolean,
    onBack: () -> Unit,
    onSelectSortOrder: (SortOrder) -> Unit,
    onSwipeKeep: (MediaItem) -> Unit,
    onSwipeTrash: (MediaItem) -> Unit,
    onUndo: () -> Unit,
    onShare: (MediaItem) -> Unit,
    onOpenTrashSheet: () -> Unit
) {
    var pendingTrigger by remember { mutableStateOf<Pair<Long, SwipeTrigger>?>(null) }
    var triggerSeq by remember { mutableLongStateOf(0L) }
    var inspectItem by remember { mutableStateOf<MediaItem?>(null) }
    var showSortMenu by remember { mutableStateOf(false) }
    var hasSeenItems by remember { mutableStateOf(!session.isEmpty) }
    var didAutoBack by remember { mutableStateOf(false) }

    LaunchedEffect(session.isEmpty) {
        if (!session.isEmpty) hasSeenItems = true
    }

    val colors = SiftTheme.colors
    val topItem = session.headItem
    val trashSizeLabel = remember(stagedTrashBytes) { formatFileSize(stagedTrashBytes) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = {
                    if (!didAutoBack) {
                        didAutoBack = true
                        onBack()
                    }
                }
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = colors.textPrimary)
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${session.reviewedInSession} / ${session.initialCount} reviewed",
                    style = MaterialTheme.typography.labelSmall.merge(TabularStyle),
                    color = colors.textSecondary
                )
            }

            Box {
                IconButton(onClick = { showSortMenu = true }) {
                    Icon(SiftIcons.Sort, contentDescription = "Sort deck", tint = colors.textSecondary)
                }
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false },
                    shape = RoundedCornerShape(16.dp),
                    containerColor = if (colors.isDark) colors.surfaceHigh else colors.surface
                ) {
                    SortOrder.entries.forEach { order ->
                        val isSelected = order == sortOrder
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = order.label,
                                    color = if (isSelected) colors.accent else colors.textPrimary,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            },
                            trailingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = SiftIcons.Check,
                                        contentDescription = null,
                                        tint = colors.accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                showSortMenu = false
                                onSelectSortOrder(order)
                            }
                        )
                    }
                }
            }

            Surface(
                onClick = onOpenTrashSheet,
                shape = RoundedCornerShape(50),
                color = if (stagedTrashCount > 0) colors.coralSoft else colors.surfaceCard
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = SiftIcons.DeleteOutline,
                        contentDescription = "Review Trash",
                        tint = if (stagedTrashCount > 0) colors.coral else colors.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (stagedTrashCount > 0) "$stagedTrashCount · $trashSizeLabel" else "0",
                        style = MaterialTheme.typography.labelMedium.merge(TabularStyle),
                        fontWeight = FontWeight.SemiBold,
                        color = if (stagedTrashCount > 0) colors.coral else colors.textSecondary
                    )
                }
            }
        }

        LinearProgressIndicator(
            progress = { session.progress },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .height(4.dp)
                .clip(CircleShape),
            color = colors.accent,
            trackColor = colors.surfaceHigh,
            gapSize = 0.dp,
            drawStopIndicator = {}
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Auto-return straight to Gallery as soon as the final card finishes flying out
        LaunchedEffect(session.isEmpty, hasSeenItems, isTrashSheetOpen) {
            if (hasSeenItems && session.isEmpty && !isTrashSheetOpen && !didAutoBack) {
                delay(130L)
                if (!didAutoBack) {
                    didAutoBack = true
                    onBack()
                }
            }
        }

        // Main swipe card stage
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            SwipeDeck(
                items = session.queue,
                cursorIndex = session.cursorIndex,
                pendingTrigger = pendingTrigger,
                onTriggerConsumed = { pendingTrigger = null },
                onSwipeKeep = onSwipeKeep,
                onSwipeTrash = onSwipeTrash,
                onTapInspect = { item -> if (!item.isVideo) inspectItem = item },
                isVideoPaused = isTrashSheetOpen || inspectItem != null,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Bottom ergonomic thumb dock (zero button lock -> rapid-fire Keep/Trash taps work instantly!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalIconButton(
                onClick = onUndo,
                enabled = canUndo,
                modifier = Modifier.size(50.dp)
            ) {
                Icon(SiftIcons.Undo, contentDescription = "Undo")
            }

            FilledTonalIconButton(
                onClick = {
                    if (topItem != null) {
                        pendingTrigger = (++triggerSeq) to SwipeTrigger.TRASH
                    }
                },
                enabled = topItem != null,
                modifier = Modifier.size(66.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = TrashCoral.copy(alpha = 0.18f),
                    contentColor = TrashCoral
                )
            ) {
                Icon(
                    imageVector = SiftIcons.DeleteOutline,
                    contentDescription = "Trash",
                    modifier = Modifier.size(30.dp)
                )
            }

            FilledTonalIconButton(
                onClick = {
                    if (topItem != null) {
                        pendingTrigger = (++triggerSeq) to SwipeTrigger.KEEP
                    }
                },
                enabled = topItem != null,
                modifier = Modifier.size(66.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = KeepEmerald.copy(alpha = 0.18f),
                    contentColor = KeepEmerald
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Keep",
                    modifier = Modifier.size(32.dp)
                )
            }

            FilledTonalIconButton(
                onClick = { if (topItem != null) onShare(topItem) },
                enabled = topItem != null,
                modifier = Modifier.size(50.dp)
            ) {
                Icon(Icons.Rounded.Share, contentDescription = "Share")
            }
        }
    }

    // Pinch-to-zoom fullscreen photo inspector
    inspectItem?.let { item ->
        FullscreenImageDialog(
            item = item,
            onDismiss = { inspectItem = null }
        )
    }
}

@Composable
private fun FullscreenImageDialog(
    item: MediaItem,
    onDismiss: () -> Unit
) {
    var scale by remember(item.stableKey) { mutableFloatStateOf(1f) }
    var offset by remember(item.stableKey) { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onSizeChanged { viewportSize = it }
                .pointerInput(item.stableKey) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(1f, 5f)
                        scale = newScale
                        if (newScale > 1f) {
                            val maxX = ((viewportSize.width * (newScale - 1f)) / 2f).coerceAtLeast(0f)
                            val maxY = ((viewportSize.height * (newScale - 1f)) / 2f).coerceAtLeast(0f)
                            offset = Offset(
                                x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                y = (offset.y + pan.y).coerceIn(-maxY, maxY)
                            )
                        } else {
                            offset = Offset.Zero
                        }
                    }
                }
        ) {
            AsyncImage(
                model = item.uri,
                contentDescription = item.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(16.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.6f))
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close preview",
                    tint = Color.White
                )
            }
        }
    }
}
