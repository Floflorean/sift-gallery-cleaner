package com.saulo.sift

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saulo.sift.model.MediaItem
import com.saulo.sift.ui.GalleryViewModel
import com.saulo.sift.ui.components.TrashReviewSheet
import com.saulo.sift.ui.icons.SiftIcons
import com.saulo.sift.ui.screens.DeckScreen
import com.saulo.sift.ui.screens.HomeScreen
import com.saulo.sift.ui.theme.SiftTheme

class MainActivity : ComponentActivity() {

    private val viewModel: GalleryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            SiftTheme {
                SiftAppRoot()
            }
        }
    }

    override fun onStop() {
        viewModel.flushPendingProgress()
        super.onStop()
    }

    @Composable
    private fun SiftAppRoot() {
        val homeState by viewModel.homeUiState.collectAsStateWithLifecycle()
        val deckState by viewModel.deckUiState.collectAsStateWithLifecycle()
        var hasPermission by remember { mutableStateOf(checkMediaPermissions()) }
        var showTrashSheet by remember { mutableStateOf(false) }

        // Chunked trash queue to stay safely under Android's 1 MB Binder IPC limit
        var remainingTrashBatches by remember { mutableStateOf<List<List<MediaItem>>>(emptyList()) }
        var activeTrashBatch by remember { mutableStateOf<List<MediaItem>>(emptyList()) }

        val permissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions()
        ) {
            hasPermission = checkMediaPermissions()
            if (hasPermission) {
                viewModel.refreshMedia()
            }
        }

        lateinit var launchNextTrashBatch: (List<List<MediaItem>>) -> Unit

        val trashIntentLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartIntentSenderForResult()
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val confirmed = activeTrashBatch
                activeTrashBatch = emptyList()
                if (confirmed.isNotEmpty()) {
                    viewModel.onTrashConfirmed(confirmed)
                }
                if (remainingTrashBatches.isNotEmpty()) {
                    launchNextTrashBatch(remainingTrashBatches)
                } else {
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
            }
        }

        launchNextTrashBatch = { batches ->
            val batch = batches.firstOrNull()
            if (batch != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                activeTrashBatch = batch
                remainingTrashBatches = batches.drop(1)
                val uris = batch.map { it.uri }
                val pendingIntent = MediaStore.createTrashRequest(contentResolver, uris, true)
                trashIntentLauncher.launch(
                    IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                )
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
                onBack = { viewModel.closeDeck() },
                onSelectSortOrder = { viewModel.selectSortOrder(it) },
                onSwipeKeep = { viewModel.swipeKeep(it) },
                onSwipeTrash = { viewModel.swipeTrash(it) },
                onUndo = { viewModel.undoLast() },
                onShare = { shareMediaItem(it) },
                onOpenTrashSheet = { showTrashSheet = true }
            )
        } else {
            HomeScreen(
                state = homeState,
                onSelectFilter = { viewModel.selectFilter(it) },
                onSelectGroupMode = { viewModel.selectGroupMode(it) },
                onSelectSortOrder = { viewModel.selectSortOrder(it) },
                onOpenBucket = { viewModel.openBucket(it) },
                onOpenQuickClean = { viewModel.openQuickClean() },
                onOpenTrashSheet = { showTrashSheet = true },
                onToggleHideCompleted = { viewModel.toggleHideCompleted() },
                onResetProgress = { viewModel.resetProgress() },
                onRefresh = { viewModel.refreshMedia() }
            )
        }

        if (showTrashSheet) {
            TrashReviewSheet(
                stagedItems = homeState.stagedTrash,
                onRestoreItem = { viewModel.restoreFromTrash(it) },
                onRestoreAll = {
                    viewModel.clearTrashTray()
                    showTrashSheet = false
                },
                onConfirmTrash = {
                    val itemsToTrash = homeState.stagedTrash
                    if (itemsToTrash.isEmpty()) return@TrashReviewSheet

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val batches = itemsToTrash.chunked(TRASH_BATCH_SIZE)
                        launchNextTrashBatch(batches)
                    } else {
                        // Android 10 fallback
                        val deleted = mutableListOf<MediaItem>()
                        for (item in itemsToTrash) {
                            try {
                                if (contentResolver.delete(item.uri, null, null) > 0) {
                                    deleted.add(item)
                                }
                            } catch (rse: RecoverableSecurityException) {
                                activeTrashBatch = listOf(item)
                                trashIntentLauncher.launch(
                                    IntentSenderRequest.Builder(rse.userAction.actionIntent.intentSender).build()
                                )
                                break
                            }
                        }
                        if (deleted.isNotEmpty()) {
                            viewModel.onTrashConfirmed(deleted)
                            showTrashSheet = false
                        }
                    }
                },
                onDismiss = { showTrashSheet = false }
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
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = item.mimeType
            putExtra(Intent.EXTRA_STREAM, item.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(shareIntent, "Share media"))
    }

    companion object {
        private const val TRASH_BATCH_SIZE = 100
    }
}

@Composable
private fun PermissionOnboardingScreen(
    onGrantClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = SiftIcons.PhotoLibrary,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(64.dp)
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "Clean your gallery at your own pace",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Everything runs 100% offline on your phone. Nothing is ever uploaded or deleted until you confirm in the Trash tray.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(28.dp))
        Button(
            onClick = onGrantClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(18.dp)
        ) {
            Text(
                text = "Allow Gallery Access",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
