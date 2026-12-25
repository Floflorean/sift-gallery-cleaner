package com.saulo.sift

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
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
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        val lifecycleOwner = LocalLifecycleOwner.current
        val scope = rememberCoroutineScope()

        var hasPermission by remember { mutableStateOf(checkMediaPermissions()) }
        var showTrashSheet by remember { mutableStateOf(false) }
        var isTrashSubmitting by remember { mutableStateOf(false) }

        // Chunked trash queue to stay safely under Android's 1 MB Binder IPC limit
        var remainingTrashBatches by remember { mutableStateOf<List<List<MediaItem>>>(emptyList()) }
        var activeTrashBatch by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
        // Android 10 (API 29) sequential delete queue for RecoverableSecurityException
        var pendingLegacyDeleteItem by remember { mutableStateOf<MediaItem?>(null) }
        var remainingLegacyDeletes by remember { mutableStateOf<List<MediaItem>>(emptyList()) }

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

        lateinit var launchNextTrashBatch: (List<List<MediaItem>>) -> Unit
        lateinit var processLegacyDeletes: (List<MediaItem>) -> Unit

        val trashIntentLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartIntentSenderForResult()
        ) { result ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (result.resultCode == Activity.RESULT_OK) {
                    val confirmed = activeTrashBatch
                    activeTrashBatch = emptyList()
                    if (confirmed.isNotEmpty()) {
                        viewModel.onTrashConfirmed(confirmed)
                    }
                    if (remainingTrashBatches.isNotEmpty()) {
                        launchNextTrashBatch(remainingTrashBatches)
                    } else {
                        isTrashSubmitting = false
                        showTrashSheet = false
                        Toast.makeText(
                            this,
                            "Moved items to Trash",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } else {
                    activeTrashBatch = emptyList()
                    remainingTrashBatches = emptyList()
                    isTrashSubmitting = false
                }
            } else {
                // Android 10 (API 29): RecoverableSecurityException only grants permission;
                // we must re-run contentResolver.delete() on IO after RESULT_OK!
                val pending = pendingLegacyDeleteItem
                val rest = remainingLegacyDeletes
                pendingLegacyDeleteItem = null
                remainingLegacyDeletes = emptyList()

                if (result.resultCode == Activity.RESULT_OK && pending != null) {
                    scope.launch {
                        val deleted = withContext(Dispatchers.IO) {
                            try {
                                contentResolver.delete(pending.uri, null, null) > 0
                            } catch (_: Exception) {
                                false
                            }
                        }
                        if (deleted) {
                            viewModel.onTrashConfirmed(listOf(pending))
                        }
                        if (rest.isNotEmpty()) {
                            processLegacyDeletes(rest)
                        } else {
                            isTrashSubmitting = false
                            showTrashSheet = false
                            Toast.makeText(
                                this@MainActivity,
                                "Deleted items",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                } else {
                    isTrashSubmitting = false
                }
            }
        }

        launchNextTrashBatch = { batches ->
            val batch = batches.firstOrNull()
            if (batch != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    val uris = batch.map { it.uri }
                    val pendingIntent = MediaStore.createTrashRequest(contentResolver, uris, true)
                    activeTrashBatch = batch
                    remainingTrashBatches = batches.drop(1)
                    trashIntentLauncher.launch(
                        IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                    )
                } catch (_: Exception) {
                    activeTrashBatch = emptyList()
                    remainingTrashBatches = emptyList()
                    isTrashSubmitting = false
                    Toast.makeText(
                        this,
                        "Some items were already removed — refreshing gallery",
                        Toast.LENGTH_SHORT
                    ).show()
                    viewModel.refreshMedia()
                }
            } else {
                isTrashSubmitting = false
            }
        }

        processLegacyDeletes = { queue ->
            scope.launch {
                val deleted = mutableListOf<MediaItem>()
                var recoverable: Pair<MediaItem, RecoverableSecurityException>? = null
                var nextIndex = 0

                withContext(Dispatchers.IO) {
                    for (i in queue.indices) {
                        val item = queue[i]
                        nextIndex = i + 1
                        try {
                            if (contentResolver.delete(item.uri, null, null) > 0) {
                                deleted.add(item)
                            }
                        } catch (rse: RecoverableSecurityException) {
                            recoverable = item to rse
                            break
                        } catch (_: Exception) {
                            // Skip stale/unwritable items safely without crashing
                        }
                    }
                }

                if (deleted.isNotEmpty()) {
                    viewModel.onTrashConfirmed(deleted)
                }

                val rsePair = recoverable
                if (rsePair != null) {
                    pendingLegacyDeleteItem = rsePair.first
                    remainingLegacyDeletes = queue.drop(nextIndex)
                    try {
                        trashIntentLauncher.launch(
                            IntentSenderRequest.Builder(rsePair.second.userAction.actionIntent.intentSender).build()
                        )
                    } catch (_: Exception) {
                        pendingLegacyDeleteItem = null
                        remainingLegacyDeletes = emptyList()
                        isTrashSubmitting = false
                    }
                } else {
                    isTrashSubmitting = false
                    showTrashSheet = false
                    if (deleted.isNotEmpty()) {
                        Toast.makeText(
                            this@MainActivity,
                            "Deleted items",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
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
                onRefresh = viewModel::refreshMedia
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
                onConfirmTrash = {
                    if (isTrashSubmitting || stagedItems.isEmpty()) return@TrashReviewSheet
                    isTrashSubmitting = true
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val batches = stagedItems.chunked(TRASH_BATCH_SIZE)
                        launchNextTrashBatch(batches)
                    } else {
                        processLegacyDeletes(stagedItems)
                    }
                },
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

    companion object {
        private const val TRASH_BATCH_SIZE = 100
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
