package com.saulo.sift.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saulo.sift.data.MediaRepository
import com.saulo.sift.data.ProgressStore
import com.saulo.sift.data.SavedProgress
import com.saulo.sift.model.GroupMode
import com.saulo.sift.model.MediaBucket
import com.saulo.sift.model.MediaFilter
import com.saulo.sift.model.MediaItem
import com.saulo.sift.model.SortOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SwipeDecision(
    val item: MediaItem,
    val wasTrashed: Boolean
)

data class DeckSession(
    val title: String,
    val queue: List<MediaItem>,
    val initialCount: Int
) {
    val reviewedInSession: Int get() = (initialCount - queue.size).coerceAtLeast(0)
    val progress: Float get() = if (initialCount == 0) 1f else reviewedInSession.toFloat() / initialCount.toFloat()
}

data class GalleryUiState(
    val isLoading: Boolean = true,
    val allMedia: List<MediaItem> = emptyList(),
    val filteredMedia: List<MediaItem> = emptyList(),
    val buckets: List<MediaBucket> = emptyList(),
    val selectedFilter: MediaFilter = MediaFilter.ALL,
    val groupMode: GroupMode = GroupMode.MONTH,
    val sortOrder: SortOrder = SortOrder.NEWEST,
    val progress: SavedProgress = SavedProgress(),
    val activeSession: DeckSession? = null,
    val stagedTrash: List<MediaItem> = emptyList(),
    val canUndo: Boolean = false
) {
    val stagedTrashBytes: Long get() = stagedTrash.sumOf { it.sizeBytes }
    val totalFilteredSizeBytes: Long get() = filteredMedia.sumOf { it.sizeBytes }
    val unreviewedFilteredCount: Int
        get() {
            val trashKeys = stagedTrash.map { it.stableKey }.toSet()
            return filteredMedia.count { it.stableKey !in progress.keptKeys && it.stableKey !in trashKeys }
        }
}

class GalleryViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MediaRepository(application)
    private val progressStore = ProgressStore(application)

    private val _isLoading = MutableStateFlow(true)
    private val _allMedia = MutableStateFlow<List<MediaItem>>(emptyList())
    private val _selectedFilter = MutableStateFlow(MediaFilter.ALL)
    private val _groupMode = MutableStateFlow(GroupMode.MONTH)
    private val _sortOrder = MutableStateFlow(SortOrder.NEWEST)
    private val _activeSession = MutableStateFlow<DeckSession?>(null)
    private val _stagedTrash = MutableStateFlow<List<MediaItem>>(emptyList())
    private val _undoStack = MutableStateFlow<List<SwipeDecision>>(emptyList())

    private val filterConfigFlow = combine(
        _selectedFilter,
        _groupMode,
        _sortOrder,
        progressStore.progressFlow
    ) { filter, group, sort, progress ->
        FilterConfig(filter, group, sort, progress)
    }

    private val sessionStateFlow = combine(
        _activeSession,
        _stagedTrash,
        _undoStack
    ) { session, trash, undo ->
        SessionBundle(session, trash, undo)
    }

    val uiState: StateFlow<GalleryUiState> = combine(
        _isLoading,
        _allMedia,
        filterConfigFlow,
        sessionStateFlow
    ) { loading, allMedia, cfg, sessionBundle ->
        val filtered = applyFilter(allMedia, cfg.filter)
        val trashKeys = sessionBundle.stagedTrash.map { it.stableKey }.toSet()
        val buckets = buildBuckets(
            items = filtered,
            groupMode = cfg.groupMode,
            sortOrder = cfg.sortOrder,
            keptKeys = cfg.progress.keptKeys,
            trashKeys = trashKeys,
            hideCompleted = cfg.progress.hideCompleted
        )
        GalleryUiState(
            isLoading = loading,
            allMedia = allMedia,
            filteredMedia = filtered,
            buckets = buckets,
            selectedFilter = cfg.filter,
            groupMode = cfg.groupMode,
            sortOrder = cfg.sortOrder,
            progress = cfg.progress,
            activeSession = sessionBundle.session,
            stagedTrash = sessionBundle.stagedTrash,
            canUndo = sessionBundle.undoStack.isNotEmpty()
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GalleryUiState()
    )

    fun refreshMedia() {
        viewModelScope.launch {
            _isLoading.value = true
            _allMedia.value = repository.loadAllMedia()
            _isLoading.value = false
        }
    }

    fun selectFilter(filter: MediaFilter) {
        _selectedFilter.value = filter
    }

    fun selectGroupMode(mode: GroupMode) {
        _groupMode.value = mode
    }

    fun selectSortOrder(order: SortOrder) {
        _sortOrder.value = order
        // Re-sort active deck in place if user changes sort inside deck
        _activeSession.value = _activeSession.value?.let { session ->
            session.copy(queue = applySort(session.queue, order))
        }
    }

    fun toggleHideCompleted() {
        viewModelScope.launch {
            progressStore.setHideCompleted(!uiState.value.progress.hideCompleted)
        }
    }

    fun resetProgress() {
        viewModelScope.launch {
            progressStore.resetReviewedProgress()
        }
    }

    fun openBucket(bucket: MediaBucket, includeReviewed: Boolean = false) {
        val kept = uiState.value.progress.keptKeys
        val trashKeys = _stagedTrash.value.map { it.stableKey }.toSet()
        val candidates = bucket.items.filter { item ->
            item.stableKey !in trashKeys && (includeReviewed || item.stableKey !in kept)
        }
        val finalQueue = if (candidates.isEmpty() && !includeReviewed) {
            // If bucket is already 100% reviewed, let user re-browse it smoothly
            bucket.items.filter { it.stableKey !in trashKeys }
        } else {
            candidates
        }
        val sorted = if (_groupMode.value == GroupMode.RANDOM) {
            finalQueue.shuffled()
        } else {
            applySort(finalQueue, _sortOrder.value)
        }
        _undoStack.value = emptyList()
        _activeSession.value = DeckSession(
            title = bucket.title,
            queue = sorted,
            initialCount = sorted.size
        )
    }

    fun openQuickClean(limit: Int? = null, shuffle: Boolean = false) {
        val state = uiState.value
        val kept = state.progress.keptKeys
        val trashKeys = _stagedTrash.value.map { it.stableKey }.toSet()
        val unreviewed = state.filteredMedia.filter {
            it.stableKey !in kept && it.stableKey !in trashKeys
        }
        val base = unreviewed.ifEmpty { state.filteredMedia.filter { it.stableKey !in trashKeys } }
        val ordered = if (shuffle) base.shuffled() else applySort(base, state.sortOrder)
        val finalQueue = if (limit != null) ordered.take(limit) else ordered
        val title = when {
            shuffle && limit != null -> "Random $limit · ${state.selectedFilter.label}"
            shuffle -> "Random Mix · ${state.selectedFilter.label}"
            else -> "Quick Clean · ${state.selectedFilter.label}"
        }
        _undoStack.value = emptyList()
        _activeSession.value = DeckSession(
            title = title,
            queue = finalQueue,
            initialCount = finalQueue.size
        )
    }

    fun closeDeck() {
        _activeSession.value = null
        _undoStack.value = emptyList()
    }

    fun swipeKeep(item: MediaItem) {
        popItemFromSession(item)
        _undoStack.value = _undoStack.value + SwipeDecision(item, wasTrashed = false)
        viewModelScope.launch {
            progressStore.markKept(item.stableKey)
        }
    }

    fun swipeTrash(item: MediaItem) {
        popItemFromSession(item)
        if (_stagedTrash.value.none { it.stableKey == item.stableKey }) {
            _stagedTrash.value = _stagedTrash.value + item
        }
        _undoStack.value = _undoStack.value + SwipeDecision(item, wasTrashed = true)
    }

    fun undoLast() {
        val stack = _undoStack.value
        if (stack.isEmpty()) return
        val last = stack.last()
        _undoStack.value = stack.dropLast(1)

        if (last.wasTrashed) {
            _stagedTrash.value = _stagedTrash.value.filterNot { it.stableKey == last.item.stableKey }
        } else {
            viewModelScope.launch {
                progressStore.unmarkKept(last.item.stableKey)
            }
        }

        _activeSession.value = _activeSession.value?.let { session ->
            session.copy(queue = listOf(last.item) + session.queue)
        }
    }

    fun restoreFromTrash(item: MediaItem) {
        _stagedTrash.value = _stagedTrash.value.filterNot { it.stableKey == item.stableKey }
        _activeSession.value = _activeSession.value?.let { session ->
            if (session.queue.none { it.stableKey == item.stableKey }) {
                session.copy(queue = listOf(item) + session.queue)
            } else {
                session
            }
        }
    }

    fun clearTrashTray() {
        val restored = _stagedTrash.value
        _stagedTrash.value = emptyList()
        if (restored.isNotEmpty()) {
            _activeSession.value = _activeSession.value?.let { session ->
                val existing = session.queue.map { it.stableKey }.toSet()
                val toAdd = restored.filter { it.stableKey !in existing }
                session.copy(queue = toAdd + session.queue)
            }
        }
    }

    fun onTrashConfirmed(deletedItems: List<MediaItem>) {
        val deletedKeys = deletedItems.map { it.stableKey }.toSet()
        val freedBytes = deletedItems.sumOf { it.sizeBytes }
        _stagedTrash.value = _stagedTrash.value.filterNot { it.stableKey in deletedKeys }
        _allMedia.value = _allMedia.value.filterNot { it.stableKey in deletedKeys }
        _activeSession.value = _activeSession.value?.let { session ->
            session.copy(queue = session.queue.filterNot { it.stableKey in deletedKeys })
        }
        _undoStack.value = _undoStack.value.filterNot { it.item.stableKey in deletedKeys }

        viewModelScope.launch {
            progressStore.recordDeletion(deletedKeys, freedBytes)
        }
    }

    private fun popItemFromSession(item: MediaItem) {
        _activeSession.value = _activeSession.value?.let { session ->
            session.copy(queue = session.queue.filterNot { it.stableKey == item.stableKey })
        }
    }

    private fun applyFilter(items: List<MediaItem>, filter: MediaFilter): List<MediaItem> =
        when (filter) {
            MediaFilter.ALL -> items
            MediaFilter.PHOTOS -> items.filter { !it.isVideo }
            MediaFilter.VIDEOS -> items.filter { it.isVideo }
            MediaFilter.SCREENSHOTS -> items.filter { it.isScreenshot }
            MediaFilter.LARGE_10MB -> items.filter { it.sizeBytes >= 10L * 1024 * 1024 }
            MediaFilter.HUGE_50MB -> items.filter { it.sizeBytes >= 50L * 1024 * 1024 }
        }

    private fun applySort(items: List<MediaItem>, order: SortOrder): List<MediaItem> =
        when (order) {
            SortOrder.NEWEST -> items.sortedByDescending { it.dateAddedMillis }
            SortOrder.OLDEST -> items.sortedBy { it.dateAddedMillis }
            SortOrder.LARGEST -> items.sortedByDescending { it.sizeBytes }
        }

    private fun buildBuckets(
        items: List<MediaItem>,
        groupMode: GroupMode,
        sortOrder: SortOrder,
        keptKeys: Set<String>,
        trashKeys: Set<String>,
        hideCompleted: Boolean
    ): List<MediaBucket> {
        if (items.isEmpty()) return emptyList()

        val rawBuckets = when (groupMode) {
            GroupMode.MONTH -> {
                items.groupBy { it.monthKey }.map { (key, list) ->
                    val reviewed = list.count { it.stableKey in keptKeys || it.stableKey in trashKeys }
                    MediaBucket(
                        key = key,
                        title = list.first().monthLabel,
                        items = list,
                        reviewedCount = reviewed,
                        totalSizeBytes = list.sumOf { it.sizeBytes },
                        coverUri = list.firstOrNull()?.uri
                    )
                }.let { list ->
                    when (sortOrder) {
                        SortOrder.NEWEST -> list.sortedByDescending { it.key }
                        SortOrder.OLDEST -> list.sortedBy { it.key }
                        SortOrder.LARGEST -> list.sortedByDescending { it.totalSizeBytes }
                    }
                }
            }
            GroupMode.FOLDER -> {
                items.groupBy { it.bucketName }.map { (folder, list) ->
                    val reviewed = list.count { it.stableKey in keptKeys || it.stableKey in trashKeys }
                    MediaBucket(
                        key = folder,
                        title = folder,
                        items = list,
                        reviewedCount = reviewed,
                        totalSizeBytes = list.sumOf { it.sizeBytes },
                        coverUri = list.firstOrNull()?.uri
                    )
                }.let { list ->
                    when (sortOrder) {
                        SortOrder.LARGEST -> list.sortedByDescending { it.totalSizeBytes }
                        else -> list.sortedByDescending { it.totalCount }
                    }
                }
            }
            GroupMode.RANDOM -> {
                val reviewed = items.count { it.stableKey in keptKeys || it.stableKey in trashKeys }
                val unreviewed = items.filter { it.stableKey !in keptKeys && it.stableKey !in trashKeys }
                val pool = unreviewed.ifEmpty { items }
                buildList {
                    add(
                        MediaBucket(
                            key = "random_25",
                            title = "Quick Shuffle · 25 items",
                            items = pool.take(25),
                            reviewedCount = 0,
                            totalSizeBytes = pool.take(25).sumOf { it.sizeBytes },
                            coverUri = pool.firstOrNull()?.uri
                        )
                    )
                    if (pool.size > 25) {
                        add(
                            MediaBucket(
                                key = "random_50",
                                title = "Deep Shuffle · 50 items",
                                items = pool.take(50),
                                reviewedCount = 0,
                                totalSizeBytes = pool.take(50).sumOf { it.sizeBytes },
                                coverUri = pool.getOrNull(1)?.uri ?: pool.firstOrNull()?.uri
                            )
                        )
                    }
                    add(
                        MediaBucket(
                            key = "random_all",
                            title = "Full Shuffle · ${pool.size} items",
                            items = pool,
                            reviewedCount = if (unreviewed.isEmpty()) reviewed else 0,
                            totalSizeBytes = pool.sumOf { it.sizeBytes },
                            coverUri = pool.lastOrNull()?.uri
                        )
                    )
                }
            }
        }

        return if (hideCompleted && groupMode != GroupMode.RANDOM) {
            rawBuckets.filterNot { it.isCompleted }
        } else {
            rawBuckets
        }
    }

    private data class FilterConfig(
        val filter: MediaFilter,
        val groupMode: GroupMode,
        val sortOrder: SortOrder,
        val progress: SavedProgress
    )

    private data class SessionBundle(
        val session: DeckSession?,
        val stagedTrash: List<MediaItem>,
        val undoStack: List<SwipeDecision>
    )
}
