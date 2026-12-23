package com.saulo.sift.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.saulo.sift.ui.theme.TrashCoral

@Composable
fun DeckScreen(
    session: DeckSession,
    sortOrder: SortOrder,
    stagedTrashCount: Int,
    stagedTrashBytes: Long,
    canUndo: Boolean,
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

    val topItem = session.headItem
    val trashSizeLabel = remember(stagedTrashBytes) { formatFileSize(stagedTrashBytes) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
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
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${session.reviewedInSession} / ${session.initialCount} reviewed",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Box {
                IconButton(onClick = { showSortMenu = true }) {
                    Icon(SiftIcons.Sort, contentDescription = "Sort deck")
                }
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false }
                ) {
                    SortOrder.entries.forEach { order ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (order == sortOrder) "✓ ${order.label}" else order.label,
                                    fontWeight = if (order == sortOrder) FontWeight.Bold else FontWeight.Normal
                                )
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
                color = if (stagedTrashCount > 0) TrashCoral.copy(alpha = 0.16f)
                else MaterialTheme.colorScheme.surfaceContainerHigh,
                border = if (stagedTrashCount > 0) BorderStroke(1.dp, TrashCoral.copy(alpha = 0.5f)) else null
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = SiftIcons.DeleteOutline,
                        contentDescription = "Review Trash",
                        tint = if (stagedTrashCount > 0) TrashCoral else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (stagedTrashCount > 0) "$stagedTrashCount · $trashSizeLabel" else "0",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (stagedTrashCount > 0) TrashCoral else MaterialTheme.colorScheme.onSurfaceVariant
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
            color = KeepEmerald,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Main swipe card stage
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            if (session.isEmpty) {
                DeckCompletedState(
                    stagedTrashCount = stagedTrashCount,
                    stagedTrashBytes = stagedTrashBytes,
                    onReviewTrash = onOpenTrashSheet,
                    onDone = onBack
                )
            } else {
                SwipeDeck(
                    items = session.queue,
                    cursorIndex = session.cursorIndex,
                    pendingTrigger = pendingTrigger,
                    onTriggerConsumed = { pendingTrigger = null },
                    onSwipeKeep = onSwipeKeep,
                    onSwipeTrash = onSwipeTrash,
                    onTapInspect = { item -> if (!item.isVideo) inspectItem = item },
                    modifier = Modifier.fillMaxSize()
                )
            }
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
private fun DeckCompletedState(
    stagedTrashCount: Int,
    stagedTrashBytes: Long,
    onReviewTrash: () -> Unit,
    onDone: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = KeepEmerald,
                modifier = Modifier.size(54.dp)
            )
            Text(
                text = "All caught up!",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (stagedTrashCount > 0) {
                    "You staged $stagedTrashCount items (${formatFileSize(stagedTrashBytes)}) for Trash."
                } else {
                    "Every item in this deck has been reviewed."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(6.dp))

            if (stagedTrashCount > 0) {
                Button(
                    onClick = onReviewTrash,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("Review & Empty Trash")
                }
            }

            Button(
                onClick = onDone,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("Back to Gallery")
            }
        }
    }
}

@Composable
private fun FullscreenImageDialog(
    item: MediaItem,
    onDismiss: () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(1f, 5f)
                        scale = newScale
                        offset = if (newScale > 1f) offset + pan else Offset.Zero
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
