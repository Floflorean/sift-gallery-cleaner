package com.saulo.sift.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import com.saulo.sift.model.GroupMode
import com.saulo.sift.model.MediaBucket
import com.saulo.sift.model.MediaFilter
import com.saulo.sift.model.SortOrder
import com.saulo.sift.model.formatFileSize
import com.saulo.sift.ui.HomeUiState
import com.saulo.sift.ui.components.ThemeArtPill
import com.saulo.sift.ui.components.rememberAppHaptics
import com.saulo.sift.ui.components.tactileScale
import com.saulo.sift.ui.icons.SiftIcons
import com.saulo.sift.ui.theme.SiftTheme
import com.saulo.sift.ui.theme.TabularStyle
import kotlin.math.roundToInt

private val BucketCardShape = RoundedCornerShape(16.dp)
private val BucketThumbShape = RoundedCornerShape(12.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    isDarkAmoled: Boolean,
    onToggleTheme: (Offset) -> Unit,
    onSelectFilter: (MediaFilter) -> Unit,
    onSelectGroupMode: (GroupMode) -> Unit,
    onSelectSortOrder: (SortOrder) -> Unit,
    onOpenBucket: (MediaBucket) -> Unit,
    onOpenTrashSheet: () -> Unit,
    onToggleHideCompleted: () -> Unit,
    onResetProgress: () -> Unit,
    onRefresh: () -> Unit
) {
    val colors = SiftTheme.colors
    val haptics = rememberAppHaptics()
    val density = LocalDensity.current

    var showSettingsSheet by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }

    val bucketThumbPx = remember(density) { with(density) { 58.dp.roundToPx().coerceIn(64, 256) } }
    val filteredSizeLabel = remember(state.totalFilteredSizeBytes) {
        formatFileSize(state.totalFilteredSizeBytes)
    }
    val trashSizeLabel = remember(state.stagedTrashBytes) {
        formatFileSize(state.stagedTrashBytes)
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val pillBottomPadding = if (navBottom > 24.dp) navBottom + 10.dp else maxOf(navBottom, 16.dp)
    val bottomClearance = pillBottomPadding + 68.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // Symmetrical top bar: 60x28dp ThemeArtPill <-> centered "Sift" <-> 60x28dp borderless action capsule
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ThemeArtPill(
                    isDark = isDarkAmoled,
                    onToggle = onToggleTheme
                )

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Sift",
                        color = colors.textPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.2).sp,
                        maxLines = 1
                    )
                    Text(
                        text = "${state.filteredCount} items · $filteredSizeLabel",
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                        style = TabularStyle,
                        maxLines = 1
                    )
                }

                Box(
                    modifier = Modifier
                        .width(68.dp)
                        .height(48.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Row(
                        modifier = Modifier
                            .width(60.dp)
                            .height(28.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (colors.isDark) colors.surfaceCard else colors.surfaceHigh),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = SiftIcons.Sort,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        VerticalDivider(
                            modifier = Modifier.height(14.dp),
                            thickness = 0.5.dp,
                            color = colors.divider
                        )
                        Box(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .width(60.dp)
                            .fillMaxHeight()
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .semantics {
                                    contentDescription = "Sort order"
                                    role = Role.Button
                                }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    haptics.tick()
                                    showSortMenu = true
                                }
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .semantics {
                                    contentDescription = "Settings"
                                    role = Role.Button
                                }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    haptics.tick()
                                    showSettingsSheet = true
                                }
                        )
                    }

                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false },
                        shape = RoundedCornerShape(16.dp),
                        containerColor = if (colors.isDark) colors.surfaceHigh else colors.surface
                    ) {
                        SortOrder.entries.forEach { order ->
                            val isSelected = order == state.sortOrder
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
                                    haptics.tick()
                                    showSortMenu = false
                                    onSelectSortOrder(order)
                                }
                            )
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = colors.divider)

            // Borderless tonal media filter chips (44dp invisible touch height)
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(
                    items = MediaFilter.entries,
                    key = { it.name },
                    contentType = { "filter_chip" }
                ) { filter ->
                    val selected = state.selectedFilter == filter
                    val interaction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 44.dp)
                            .clickable(interactionSource = interaction, indication = null) {
                                haptics.tick()
                                onSelectFilter(filter)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .height(32.dp)
                                .tactileScale(interaction, 0.95f)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (selected) colors.accentSoft else colors.surfaceCard)
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = filter.label,
                                color = if (selected) colors.accentOnSoft else colors.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            if (state.isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = bottomClearance),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = colors.accent)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = bottomClearance
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (state.stagedTrash.isNotEmpty()) {
                        item(key = "trash_pill", contentType = "trash_pill") {
                            val trashInteraction = remember { MutableInteractionSource() }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tactileScale(trashInteraction, 0.98f)
                                    .clip(BucketCardShape)
                                    .background(colors.coralSoft)
                                    .clickable(interactionSource = trashInteraction, indication = null) {
                                        haptics.tick()
                                        onOpenTrashSheet()
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = SiftIcons.DeleteOutline,
                                        contentDescription = null,
                                        tint = colors.coral,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Review Trash (${state.stagedTrash.size})",
                                        color = colors.coral,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        style = TabularStyle
                                    )
                                }
                                Text(
                                    text = trashSizeLabel,
                                    color = colors.coral,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    style = TabularStyle
                                )
                            }
                        }
                    }

                    if (state.buckets.isEmpty()) {
                        item(key = "empty", contentType = "empty") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(BucketCardShape)
                                    .background(colors.surfaceCard)
                                    .padding(28.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = SiftIcons.AutoAwesome,
                                        contentDescription = null,
                                        tint = colors.accent,
                                        modifier = Modifier.size(32.dp)
                                    )
                                    Text(
                                        text = "Nothing left to clean here",
                                        color = colors.textPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Try switching filters or showing completed groups.",
                                        color = colors.textSecondary,
                                        fontSize = 12.sp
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
                                onClick = {
                                    haptics.tick()
                                    onOpenBucket(bucket)
                                }
                            )
                        }
                    }
                }
            }
        }

        // Concentric borderless Instagram icon-only floating pill (By Month · By Folder · Random)
        var pillInnerWidthPx by remember { mutableIntStateOf(0) }
        val selectedIdx = GroupMode.entries.indexOf(state.groupMode).coerceAtLeast(0)
        val animatedIdx by animateFloatAsState(
            targetValue = selectedIdx.toFloat(),
            animationSpec = spring(
                dampingRatio = 0.78f,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "siftFloatingNavIdx"
        )

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            colors.bg.copy(alpha = 0.82f),
                            colors.bg
                        )
                    )
                )
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = pillBottomPadding),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = CircleShape,
                color = colors.floatingPillBg,
                shadowElevation = if (colors.isDark) 10.dp else 12.dp,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(4.dp)
                        .onSizeChanged { pillInnerWidthPx = it.width }
                ) {
                    if (pillInnerWidthPx > 0) {
                        val itemWidthPx = pillInnerWidthPx / GroupMode.entries.size.toFloat()
                        Box(
                            modifier = Modifier
                                .width(with(density) { itemWidthPx.toDp() })
                                .fillMaxHeight()
                                .offset { IntOffset((animatedIdx * itemWidthPx).roundToInt(), 0) }
                                .clip(CircleShape)
                                .background(colors.navIndicator)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GroupMode.entries.forEach { mode ->
                            val isSelected = state.groupMode == mode
                            val icon = when (mode) {
                                GroupMode.MONTH -> if (isSelected) SiftIcons.CalendarMonth else SiftIcons.CalendarMonthOutlined
                                GroupMode.FOLDER -> if (isSelected) SiftIcons.Folder else SiftIcons.FolderOutlined
                                GroupMode.RANDOM -> SiftIcons.Shuffle
                            }
                            SiftFloatingNavItem(
                                label = mode.label,
                                icon = icon,
                                isSelected = isSelected,
                                onClick = {
                                    if (!isSelected) haptics.tick()
                                    onSelectGroupMode(mode)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSettingsSheet) {
        SiftSettingsSheet(
            hideCompleted = state.progress.hideCompleted,
            sortOrder = state.sortOrder,
            onToggleHideCompleted = {
                haptics.toggle(!state.progress.hideCompleted)
                onToggleHideCompleted()
            },
            onSelectSortOrder = { order ->
                haptics.tick()
                onSelectSortOrder(order)
            },
            onRefresh = {
                haptics.tick()
                showSettingsSheet = false
                onRefresh()
            },
            onResetProgress = {
                haptics.tick()
                showSettingsSheet = false
                showResetConfirm = true
            },
            onDismiss = { showSettingsSheet = false }
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = if (colors.isDark) colors.surfaceCard else colors.surface,
            title = { Text("Reset reviewed progress?", color = colors.textPrimary) },
            text = {
                Text(
                    "Every photo and video you previously marked as Keep will reappear as unreviewed. Your trashed stats won't be affected.",
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        onResetProgress()
                    }
                ) {
                    Text("Reset", color = colors.coral, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("Cancel", color = colors.textSecondary)
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SiftSettingsSheet(
    hideCompleted: Boolean,
    sortOrder: SortOrder,
    onToggleHideCompleted: () -> Unit,
    onSelectSortOrder: (SortOrder) -> Unit,
    onRefresh: () -> Unit,
    onResetProgress: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = SiftTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var sortDropdownExpanded by remember { mutableStateOf(false) }

    val sheetBg = if (colors.isDark) Color(0xFF0A0C0F) else colors.bg
    val groupBg = if (colors.isDark) Color(0xFF15191F) else colors.surfaceCard
    val controlBg = if (colors.isDark) Color(0xFF20262F) else colors.surfaceHigh
    val iconTint = colors.navIcon

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetBg,
        contentColor = colors.textPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Settings",
                color = colors.textPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.2).sp,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )

            // Group 1: Preferences (Hide completed + Sort dropdown)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(groupBg)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleHideCompleted)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        imageVector = SiftIcons.VisibilityOff,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(21.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Hide completed",
                            color = colors.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Hide groups with nothing left to review",
                            color = colors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = hideCompleted,
                        onCheckedChange = { onToggleHideCompleted() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.accentSolid,
                            checkedBorderColor = Color.Transparent,
                            uncheckedThumbColor = if (colors.isDark) Color(0xFFB6BDC6) else Color.White,
                            uncheckedTrackColor = controlBg,
                            uncheckedBorderColor = Color.Transparent
                        )
                    )
                }

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = colors.divider,
                    modifier = Modifier.padding(start = 51.dp, end = 16.dp)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { sortDropdownExpanded = true }
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        imageVector = SiftIcons.Sort,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(21.dp)
                    )
                    Text(
                        text = "Sort order",
                        color = colors.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Box {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(controlBg)
                                .clickable { sortDropdownExpanded = true }
                                .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = sortOrder.label,
                                color = colors.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Icon(
                                imageVector = SiftIcons.KeyboardArrowDown,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = sortDropdownExpanded,
                            onDismissRequest = { sortDropdownExpanded = false },
                            shape = RoundedCornerShape(16.dp),
                            containerColor = controlBg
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
                                        sortDropdownExpanded = false
                                        onSelectSortOrder(order)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Group 2: Library actions
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(groupBg)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onRefresh)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(21.dp)
                    )
                    Text(
                        text = "Refresh gallery",
                        color = colors.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = SiftIcons.ChevronRight,
                        contentDescription = null,
                        tint = colors.textTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Group 3: Destructive
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(groupBg)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onResetProgress)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        imageVector = SiftIcons.RestartAlt,
                        contentDescription = null,
                        tint = colors.coral,
                        modifier = Modifier.size(21.dp)
                    )
                    Text(
                        text = "Reset reviewed progress",
                        color = colors.coral,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = SiftIcons.ChevronRight,
                        contentDescription = null,
                        tint = colors.coral.copy(alpha = 0.6f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SiftFloatingNavItem(
    label: String,
    icon: ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = SiftTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val iconScale by animateFloatAsState(
        targetValue = if (isSelected) 1.06f else 1f,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "siftNavIconScale"
    )

    Box(
        modifier = modifier
            .fillMaxHeight()
            .semantics {
                contentDescription = label
                role = Role.Tab
                selected = isSelected
            }
            .tactileScale(interactionSource, pressedScale = 0.91f)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.navIcon,
            modifier = Modifier
                .size(21.dp)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                }
        )
    }
}

@Composable
private fun BucketCard(
    bucket: MediaBucket,
    isRandomMode: Boolean,
    thumbPx: Int,
    onClick: () -> Unit
) {
    val colors = SiftTheme.colors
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

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(BucketCardShape)
            .background(colors.surfaceCard)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(BucketThumbShape)
                .background(colors.surfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            if (isRandomMode) {
                Icon(
                    imageVector = SiftIcons.Shuffle,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(26.dp)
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
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = bucket.title,
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (bucket.isCompleted && !isRandomMode) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Completed",
                        tint = colors.accent,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            Text(
                text = if (isRandomMode) {
                    sizeLabel
                } else {
                    "${bucket.remainingCount} left of ${bucket.totalCount} · $sizeLabel"
                },
                color = colors.textSecondary,
                fontSize = 12.sp,
                style = TabularStyle
            )

            if (!isRandomMode) {
                LinearProgressIndicator(
                    progress = { bucket.progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = colors.accent,
                    trackColor = colors.surfaceHigh,
                    gapSize = 0.dp,
                    drawStopIndicator = {}
                )
            }
        }
    }
}
