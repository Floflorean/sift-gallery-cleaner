package com.saulo.sift

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saulo.sift.model.MediaItem
import com.saulo.sift.ui.GalleryViewModel
import com.saulo.sift.ui.components.RadialThemeRevealHost
import com.saulo.sift.ui.components.TrashReviewSheet
import com.saulo.sift.ui.icons.SiftIcons
import com.saulo.sift.ui.screens.DeckScreen
import com.saulo.sift.ui.screens.HomeScreen
import com.saulo.sift.ui.theme.SiftTheme

class MainActivity : ComponentActivity() {

    private val viewModel: GalleryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        requestHighestRefreshRate()

        setContent {
            val isDarkAmoled by viewModel.isDarkAmoledFlow.collectAsStateWithLifecycle()

            LaunchedEffect(isDarkAmoled) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDarkAmoled) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDarkAmoled) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                )
            }

            RadialThemeRevealHost(
                isDark = isDarkAmoled,
                onFlipTheme = { dark -> viewModel.toggleTheme(dark) }
            ) { triggerReveal ->
                SiftTheme(darkAmoled = isDarkAmoled) {
                    SiftAppRoot(
                        isDarkAmoled = isDarkAmoled,
                        onToggleTheme = triggerReveal
                    )
                }
            }
        }
    }

    private fun requestHighestRefreshRate() {
        runCatching {
            val activeDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay
            }
            val currentMode = activeDisplay?.mode ?: return
            val bestMode = activeDisplay.supportedModes
                .filter {
                    it.physicalWidth == currentMode.physicalWidth &&
                        it.physicalHeight == currentMode.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
            if (bestMode != null && bestMode.refreshRate > 60f) {
                val attrs = window.attributes
                attrs.preferredDisplayModeId = bestMode.modeId
                window.attributes = attrs
            }
        }
    }

    override fun onStop() {
        super.onStop()
        viewModel.flushPendingProgress()
    }

    @Composable
    private fun SiftAppRoot(
        isDarkAmoled: Boolean,
        onToggleTheme: (Offset) -> Unit
    ) {
        val deckState by viewModel.deckUiState.collectAsStateWithLifecycle()
        val isTrashSubmitting by viewModel.isTrashSubmitting.collectAsStateWithLifecycle()
        val pendingTrashIntentSender by viewModel.pendingTrashIntentSender.collectAsStateWithLifecycle()
        val trashEvent by viewModel.trashEvent.collectAsStateWithLifecycle()
        val lifecycleOwner = LocalLifecycleOwner.current

        var hasPermission by remember { mutableStateOf(checkMediaPermissions()) }
        var showTrashSheet by remember { mutableStateOf(false) }

        // Re-check permissions on ON_RESUME in case user granted/revoked access in Settings
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    hasPermission = checkMediaPermissions()
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        val permissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions()
        ) {
            hasPermission = checkMediaPermissions()
        }

        val trashIntentLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartIntentSenderForResult()
        ) { result ->
            viewModel.onTrashIntentResult(result.resultCode == Activity.RESULT_OK)
        }

        LaunchedEffect(pendingTrashIntentSender) {
            val sender = pendingTrashIntentSender ?: return@LaunchedEffect
            try {
                trashIntentLauncher.launch(IntentSenderRequest.Builder(sender).build())
            } catch (_: Exception) {
                viewModel.onTrashIntentResult(false)
            }
        }

        LaunchedEffect(trashEvent) {
            val ev = trashEvent ?: return@LaunchedEffect
            if (ev.closeSheet) showTrashSheet = false
            ev.message?.let { Toast.makeText(this@MainActivity, it, Toast.LENGTH_SHORT).show() }
            viewModel.consumeTrashEvent()
        }

        LaunchedEffect(hasPermission) {
            if (hasPermission) {
                viewModel.refreshMedia()
            }
        }

        if (!hasPermission) {
            PermissionOnboardingScreen(
                onGrantClick = {
                    permissionLauncher.launch(requiredMediaPermissions())
                }
            )
            return
        }

        val activeSession = deckState.session
        BackHandler(enabled = activeSession != null) {
            viewModel.closeDeck()
        }

        if (activeSession != null) {
            DeckScreen(
                session = activeSession,
                sortOrder = deckState.sortOrder,
                stagedTrashCount = deckState.stagedTrashCount,
                stagedTrashBytes = deckState.stagedTrashBytes,
                canUndo = deckState.canUndo,
                isTrashSheetOpen = showTrashSheet,
                onBack = viewModel::closeDeck,
                onSelectSortOrder = viewModel::selectSortOrder,
                onSwipeKeep = viewModel::swipeKeep,
                onSwipeTrash = viewModel::swipeTrash,
                onUndo = viewModel::undoLast,
                onShare = ::shareMediaItem,
                onOpenTrashSheet = { showTrashSheet = true }
            )
        } else {
            // Collect homeUiState ONLY when HomeScreen is visible so swiping in DeckScreen
            // never triggers the 25k-item bucketing pipeline!
            val homeState by viewModel.homeUiState.collectAsStateWithLifecycle()
            HomeScreen(
                state = homeState,
                isDarkAmoled = isDarkAmoled,
                onToggleTheme = onToggleTheme,
                onSelectFilter = viewModel::selectFilter,
                onSelectGroupMode = viewModel::selectGroupMode,
                onSelectSortOrder = viewModel::selectSortOrder,
                onOpenBucket = { viewModel.openBucket(it) },
                onOpenTrashSheet = { showTrashSheet = true },
                onToggleHideCompleted = viewModel::toggleHideCompleted,
                onResetProgress = viewModel::resetProgress,
                onRefresh = { viewModel.refreshMedia(force = true) }
            )
        }

        if (showTrashSheet) {
            val stagedItems by viewModel.stagedTrashFlow.collectAsStateWithLifecycle()
            TrashReviewSheet(
                stagedItems = stagedItems,
                isSubmitting = isTrashSubmitting,
                onRestoreItem = viewModel::restoreFromTrash,
                onRestoreAll = {
                    viewModel.clearTrashTray()
                    showTrashSheet = false
                },
                onConfirmTrash = { viewModel.submitTrash() },
                onDismiss = {
                    if (!isTrashSubmitting) {
                        showTrashSheet = false
                    }
                }
            )
        }
    }

    private fun requiredMediaPermissions(): Array<String> =
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO
            )
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    private fun checkMediaPermissions(): Boolean {
        val perms = requiredMediaPermissions()
        return perms.any {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun shareMediaItem(item: MediaItem) {
        val mime = item.mimeType.takeIf { it.isNotBlank() } ?: "*/*"
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, item.uri)
            clipData = ClipData.newRawUri("", item.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(shareIntent, "Share media"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "No app available to share this item", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
private fun PermissionOnboardingScreen(
    onGrantClick: () -> Unit
) {
    val colors = SiftTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = SiftIcons.PhotoLibrary,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(64.dp)
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "Clean your gallery at your own pace",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Everything runs 100% offline on your phone. Nothing is ever uploaded or deleted until you confirm in the Trash tray.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(28.dp))
        Button(
            onClick = onGrantClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(999.dp)
        ) {
            Text(
                text = "Allow Gallery Access",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
