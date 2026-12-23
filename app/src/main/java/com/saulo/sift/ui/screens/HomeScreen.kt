package com.saulo.sift.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import com.saulo.sift.model.GroupMode
import com.saulo.sift.model.MediaBucket
import com.saulo.sift.model.MediaFilter
import com.saulo.sift.model.SortOrder
import com.saulo.sift.model.formatFileSize
import com.saulo.sift.ui.HomeUiState
import com.saulo.sift.ui.icons.SiftIcons
import com.saulo.sift.ui.theme.KeepEmerald
import com.saulo.sift.ui.theme.TrashCoral

private val BucketCardShape = RoundedCornerShape(20.dp)
private val BucketThumbShape = RoundedCornerShape(14.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    onSelectFilter: (MediaFilter) -> Unit,
    onSelectGroupMode: (GroupMode) -> Unit,
    onSelectSortOrder: (SortOrder) -> Unit,
    onOpenBucket: (MediaBucket) -> Unit,
    onOpenQuickClean: () -> Unit,
    onOpenTrashSheet: () -> Unit,
    onToggleHideCompleted: () -> Unit,
    onResetProgress: () -> Unit,
    onRefresh: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val bucketThumbPx = remember(density) { with(density) { 64.dp.roundToPx().coerceIn(64, 256) } }
    val filteredSizeLabel = remember(state.totalFilteredSizeBytes) {
        formatFileSize(state.totalFilteredSizeBytes)
    }
    val trashSizeLabel = remember(state.stagedTrashBytes) {
        formatFileSize(state.stagedTrashBytes)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Sift",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${state.filteredCount} items · $filteredSizeLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (state.stagedTrash.isNotEmpty()) {
                    Surface(
                        onClick = onOpenTrashSheet,
                        shape = RoundedCornerShape(50),
                        color = TrashCoral.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, TrashCoral.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = SiftIcons.DeleteOutline,
                                contentDescription = "Trash Tray",
                                tint = TrashCoral,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "${state.stagedTrash.size} · $trashSizeLabel",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = TrashCoral
                            )
                        }
                    }
                }

                Box {
                    IconButton(onClick = { showSortMenu = true }) {
                        Icon(SiftIcons.Sort, contentDescription = "Sort order")
                    }
                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false }
                    ) {
                        SortOrder.entries.forEach { order ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (order == state.sortOrder) "✓ ${order.label}" else order.label,
                                        fontWeight = if (order == state.sortOrder) FontWeight.Bold else FontWeight.Normal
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

                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "More options")
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Refresh gallery") },
                            leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onRefresh()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (state.progress.hideCompleted) "Show completed groups"
                                    else "Hide completed groups"
                                )
                            },
                            leadingIcon = { Icon(SiftIcons.FilterList, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onToggleHideCompleted()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Reset reviewed progress") },
                            onClick = {
                                showMenu = false
                                showResetConfirm = true
                            }
                        )
                    }
                }
            }
        }

        // Media type filter chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(
                items = MediaFilter.entries,
                key = { it.name },
                contentType = { "filter_chip" }
            ) { filter ->
                FilterChip(
                    selected = state.selectedFilter == filter,
                    onClick = { onSelectFilter(filter) },
                    label = { Text(filter.label) },
                    shape = RoundedCornerShape(50)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Group mode segmented control
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            GroupMode.entries.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = state.groupMode == mode,
                    onClick = { onSelectGroupMode(mode) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = GroupMode.entries.size
                    )
                ) {
                    Text(mode.label, maxLines = 1)
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (state.isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "hero", contentType = "hero") {
                    HeroSummaryCard(
                        freedBytes = state.progress.totalFreedBytes,
                        deletedCount = state.progress.totalDeletedCount,
                        remainingCount = state.unreviewedFilteredCount,
                        filterLabel = state.selectedFilter.label,
                        sortLabel = state.sortOrder.label,
                        onQuickClean = onOpenQuickClean
                    )
                }

                if (state.buckets.isEmpty()) {
                    item(key = "empty", contentType = "empty") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(
                                modifier = Modifier.padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = SiftIcons.AutoAwesome,
                                    contentDescription = null,
                                    tint = KeepEmerald,
                                    modifier = Modifier.size(34.dp)
                                )
                                Text(
                                    text = "Nothing left to clean here",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Try switching filters or showing completed groups.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(
                        items = state.buckets,
                        key = { it.key },
                        contentType = { "bucket_card" }
                    ) { bucket ->
                        BucketCard(
                            bucket = bucket,
                            isRandomMode = state.groupMode == GroupMode.RANDOM,
                            thumbPx = bucketThumbPx,
                            onClick = { onOpenBucket(bucket) }
                        )
                    }
                }

                item(key = "bottom_spacer", contentType = "spacer") {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("Reset reviewed progress?") },
            text = {
                Text("Every photo and video you previously marked as Keep will reappear as unreviewed. Your trashed stats won't be affected.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        onResetProgress()
                    }
                ) {
                    Text("Reset", color = TrashCoral)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun HeroSummaryCard(
    freedBytes: Long,
    deletedCount: Int,
    remainingCount: Int,
    filterLabel: String,
    sortLabel: String,
    onQuickClean: () -> Unit
) {
    val freedLabel = remember(freedBytes) { formatFileSize(freedBytes) }
    val itemWord = if (deletedCount == 1) "item" else "items"
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column {
                Text(
                    text = "STORAGE RECLAIMED",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = freedLabel,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = KeepEmerald
                )
                Text(
                    text = "$deletedCount $itemWord trashed · $remainingCount unreviewed in $filterLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Button(
                onClick = onQuickClean,
                enabled = remainingCount > 0,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(
                    imageVector = SiftIcons.Swipe,
                    contentDescription = null,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Quick Clean $filterLabel ($sortLabel)",
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun BucketCard(
    bucket: MediaBucket,
    isRandomMode: Boolean,
    thumbPx: Int,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val sizeLabel = remember(bucket.totalSizeBytes) { bucket.formattedSize }
    val thumbRequest = if (!isRandomMode) {
        remember(bucket.coverUri, bucket.coverIsVideo, thumbPx) {
            ImageRequest.Builder(context)
                .data(bucket.coverUri)
                .apply { if (bucket.coverIsVideo) videoFrameMillis(500L) }
                .size(thumbPx)
                .build()
        }
    } else {
        null
    }

    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = BucketCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(BucketThumbShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (isRandomMode) {
                    Icon(
                        imageVector = SiftIcons.Shuffle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                } else {
                    AsyncImage(
                        model = thumbRequest,
                        contentDescription = bucket.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = bucket.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (bucket.isCompleted && !isRandomMode) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Completed",
                            tint = KeepEmerald,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Text(
                    text = if (isRandomMode) {
                        sizeLabel
                    } else {
                        "${bucket.remainingCount} left of ${bucket.totalCount} · $sizeLabel"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!isRandomMode) {
                    LinearProgressIndicator(
                        progress = { bucket.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                        color = if (bucket.isCompleted) KeepEmerald else MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                }
            }
        }
    }
}
