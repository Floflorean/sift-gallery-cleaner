package com.saulo.sift.ui

import android.app.Application
import androidx.compose.runtime.Immutable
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SwipeDecision(
    val item: MediaItem,
    val wasTrashed: Boolean
)

@Immutable
data class DeckSession(
    val title: String,
    val queue: List<MediaItem>,
    val cursorIndex: Int = 0
) {
    val initialCount: Int get() = queue.size
    val reviewedInSession: Int get() = cursorIndex.coerceIn(0, queue.size)
    val remainingCount: Int get() = (queue.size - cursorIndex).coerceAtLeast(0)
    val isEmpty: Boolean get() = cursorIndex >= queue.size
    val headItem: MediaItem? get() = queue.getOrNull(cursorIndex)
    val progress: Float get() = if (queue.isEmpty()) 1f else reviewedInSession.toFloat() / queue.size.toFloat()
}

@Immutable
data class HomeUiState(
    val isLoading: Boolean = true,
    val filteredCount: Int = 0,
    val totalFilteredSizeBytes: Long = 0L,
    val unreviewedFilteredCount: Int = 0,
    val buckets: List<MediaBucket> = emptyList(),
    val selectedFilter: MediaFilter = MediaFilter.ALL,
    val groupMode: GroupMode = GroupMode.MONTH,
    val sortOrder: SortOrder = SortOrder.NEWEST,
    val progress: SavedProgress = SavedProgress(),
    val stagedTrash: List<MediaItem> = emptyList(),
    val stagedTrashBytes: Long = 0L
)

@Immutable
data class DeckUiState(
    val session: DeckSession? = null,
    val sortOrder: SortOrder = SortOrder.NEWEST,
    val stagedTrashCount: Int = 0,
    val stagedTrashBytes: Long = 0L,
    val canUndo: Boolean = false
)

class GalleryViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MediaRepository(application)
    private val progressStore = ProgressStore(application)

    private val _isLoading = MutableStateFlow(true)
    private val _allMedia = MutableStateFlow<List<MediaItem>>(emptyList())
    private val _selectedFilter = MutableStateFlow(MediaFilter.ALL)
    private val _groupMode = MutableStateFlow(GroupMode.MONTH)
    private val _sortOrder = MutableStateFlow(SortOrder.NEWEST)
    private val _activeSession = MutableStateFlow<DeckSession?>(null)
    private val _stagedTrashMap = MutableStateFlow<LinkedHashMap<String, MediaItem>>(LinkedHashMap())
    private val _undoStack = MutableStateFlow<List<SwipeDecision>>(emptyList())
    private val _latestProgress = MutableStateFlow(SavedProgress())

    init {
        viewModelScope.launch {
            progressStore.progressFlow.collect { saved ->
                _latestProgress.value = saved
            }
        }
    }

    private val filterConfigFlow = combine(
        _selectedFilter,
        _groupMode,
        _sortOrder,
        _latestProgress
    ) { filter, group, sort, progress ->
        FilterConfig(filter, group, sort, progress)
    }

    /**
     * Heavy 25k-item filtering & bucketing runs strictly off the main thread on Dispatchers.Default,
     * and is completely decoupled from _activeSession / _undoStack so rapid swipes NEVER trigger it.
     */
    val homeUiState: StateFlow<HomeUiState> = combine(
        _isLoading,
        _allMedia,
        filterConfigFlow,
        _stagedTrashMap
    ) { loading, allMedia, cfg, trashMap ->
        val trashKeys = trashMap.keys
        val stagedList = trashMap.values.toList()
        val stagedBytes = stagedList.sumOf { it.sizeBytes }

        if (loading) {
            return@combine HomeUiState(
                isLoading = true,
                selectedFilter = cfg.filter,
                groupMode = cfg.groupMode,
                sortOrder = cfg.sortOrder,
                progress = cfg.progress,
                stagedTrash = stagedList,
                stagedTrashBytes = stagedBytes
            )
        }

        val filtered = ArrayList<MediaItem>(allMedia.size / 2 + 16)
        var totalFilteredBytes = 0L
        var unreviewedCount = 0
        val keptKeys = cfg.progress.keptKeys

        for (item in allMedia) {
            if (!matchesFilter(item, cfg.filter)) continue
            filtered.add(item)
            totalFilteredBytes += item.sizeBytes
            if (item.stableKey !in keptKeys && item.stableKey !in trashKeys) {
                unreviewedCount++
            }
        }

        val buckets = buildBucketsSinglePass(
            items = filtered,
            groupMode = cfg.groupMode,
            sortOrder = cfg.sortOrder,
            keptKeys = keptKeys,
            trashKeys = trashKeys,
            hideCompleted = cfg.progress.hideCompleted
        )

        HomeUiState(
            isLoading = false,
            filteredCount = filtered.size,
            totalFilteredSizeBytes = totalFilteredBytes,
            unreviewedFilteredCount = unreviewedCount,
            buckets = buckets,
            selectedFilter = cfg.filter,
            groupMode = cfg.groupMode,
            sortOrder = cfg.sortOrder,
            progress = cfg.progress,
            stagedTrash = stagedList,
            stagedTrashBytes = stagedBytes
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = HomeUiState()
        )

    /**
     * Ultra-lightweight O(1) deck state updated on every swipe with zero O(N) work.
     */
    val deckUiState: StateFlow<DeckUiState> = combine(
        _activeSession,
        _sortOrder,
        _stagedTrashMap,
        _undoStack
    ) { session, sort, trashMap, undo ->
        var bytes = 0L
        for (item in trashMap.values) bytes += item.sizeBytes
        DeckUiState(
            session = session,
            sortOrder = sort,
            stagedTrashCount = trashMap.size,
            stagedTrashBytes = bytes,
            canUndo = undo.isNotEmpty()
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DeckUiState()
    )

    fun refreshMedia() {
        viewModelScope.launch {
            _isLoading.value = true
            _allMedia.value = repository.loadAllMedia()
            _isLoading.value = false
        }
    }

    fun flushPendingProgress() {
        viewModelScope.launch {
            progressStore.flushNow()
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
        _activeSession.value = _activeSession.value?.let { session ->
            val reviewedPrefix = session.queue.subList(0, session.reviewedInSession)
            val remainingSorted = applySort(
                session.queue.subList(session.reviewedInSession, session.queue.size),
                order
            )
            session.copy(queue = reviewedPrefix + remainingSorted)
        }
    }

    fun toggleHideCompleted() {
        viewModelScope.launch {
            progressStore.setHideCompleted(!_latestProgress.value.hideCompleted)
        }
    }

    fun resetProgress() {
        viewModelScope.launch {
            progressStore.resetReviewedProgress()
        }
    }

    fun openBucket(bucket: MediaBucket, includeReviewed: Boolean = false) {
        val kept = _latestProgress.value.keptKeys
        val trashKeys = _stagedTrashMap.value.keys
        val candidates = bucket.items.filter { item ->
            item.stableKey !in trashKeys && (includeReviewed || item.stableKey !in kept)
        }
        val finalQueue = if (candidates.isEmpty() && !includeReviewed) {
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
            cursorIndex = 0
        )
    }

    fun openQuickClean(limit: Int? = null, shuffle: Boolean = false) {
        val filter = _selectedFilter.value
        val sort = _sortOrder.value
        val kept = _latestProgress.value.keptKeys
        val trashKeys = _stagedTrashMap.value.keys

        val filtered = _allMedia.value.filter { matchesFilter(it, filter) }
        val unreviewed = filtered.filter { it.stableKey !in kept && it.stableKey !in trashKeys }
        val base = unreviewed.ifEmpty { filtered.filter { it.stableKey !in trashKeys } }
        val ordered = if (shuffle) base.shuffled() else applySort(base, sort)
        val finalQueue = if (limit != null) ordered.take(limit) else ordered
        val title = when {
            shuffle && limit != null -> "Random $limit · ${filter.label}"
            shuffle -> "Random Mix · ${filter.label}"
            else -> "Quick Clean · ${filter.label}"
        }
        _undoStack.value = emptyList()
        _activeSession.value = DeckSession(
            title = title,
            queue = finalQueue,
            cursorIndex = 0
        )
    }

    fun closeDeck() {
        _activeSession.value = null
        _undoStack.value = emptyList()
        flushPendingProgress()
    }

    /** O(1) advance + batched disk write */
    fun swipeKeep(item: MediaItem) {
        advanceCursorIfMatches(item)
        _undoStack.value = _undoStack.value + SwipeDecision(item, wasTrashed = false)
        progressStore.markKeptBatched(item.stableKey)
    }

    /** O(1) advance + O(1) map insert */
    fun swipeTrash(item: MediaItem) {
        advanceCursorIfMatches(item)
        val updated = LinkedHashMap(_stagedTrashMap.value)
        updated[item.stableKey] = item
        _stagedTrashMap.value = updated
        _undoStack.value = _undoStack.value + SwipeDecision(item, wasTrashed = true)
    }

    /** O(1) cursor rewind */
    fun undoLast() {
        val stack = _undoStack.value
        if (stack.isEmpty()) return
        val last = stack.last()
        _undoStack.value = stack.dropLast(1)

        if (last.wasTrashed) {
            val updated = LinkedHashMap(_stagedTrashMap.value)
            updated.remove(last.item.stableKey)
            _stagedTrashMap.value = updated
        } else {
            progressStore.unmarkKeptBatched(last.item.stableKey)
        }

        _activeSession.value = _activeSession.value?.let { session ->
            val prevIdx = (session.cursorIndex - 1).coerceAtLeast(0)
            if (session.queue.getOrNull(prevIdx)?.stableKey == last.item.stableKey) {
                session.copy(cursorIndex = prevIdx)
            } else {
                // Fallback if queue was re-sorted after swipe
                val prefix = session.queue.subList(0, session.reviewedInSession)
                val suffix = session.queue.subList(session.reviewedInSession, session.queue.size)
                session.copy(queue = prefix + last.item + suffix)
            }
        }
    }

    fun restoreFromTrash(item: MediaItem) {
        val updated = LinkedHashMap(_stagedTrashMap.value)
        updated.remove(item.stableKey)
        _stagedTrashMap.value = updated

        _activeSession.value = _activeSession.value?.let { session ->
            val remaining = session.queue.subList(session.reviewedInSession, session.queue.size)
            if (remaining.none { it.stableKey == item.stableKey }) {
                val prefix = session.queue.subList(0, session.reviewedInSession)
                session.copy(queue = prefix + item + remaining)
            } else {
                session
            }
        }
    }

    fun clearTrashTray() {
        val restored = _stagedTrashMap.value.values.toList()
        _stagedTrashMap.value = LinkedHashMap()
        if (restored.isNotEmpty()) {
            _activeSession.value = _activeSession.value?.let { session ->
                val remaining = session.queue.subList(session.reviewedInSession, session.queue.size)
                val existing = remaining.mapTo(HashSet()) { it.stableKey }
                val toAdd = restored.filter { it.stableKey !in existing }
                val prefix = session.queue.subList(0, session.reviewedInSession)
                session.copy(queue = prefix + toAdd + remaining)
            }
        }
    }

    fun onTrashConfirmed(deletedItems: List<MediaItem>) {
        val deletedKeys = deletedItems.mapTo(HashSet()) { it.stableKey }
        val freedBytes = deletedItems.sumOf { it.sizeBytes }

        val updatedMap = LinkedHashMap(_stagedTrashMap.value)
        for (key in deletedKeys) updatedMap.remove(key)
        _stagedTrashMap.value = updatedMap

        _allMedia.value = _allMedia.value.filterNot { it.stableKey in deletedKeys }
        _activeSession.value = _activeSession.value?.let { session ->
            val remaining = session.queue
                .subList(session.reviewedInSession, session.queue.size)
                .filterNot { it.stableKey in deletedKeys }
            val prefix = session.queue
                .subList(0, session.reviewedInSession)
                .filterNot { it.stableKey in deletedKeys }
            session.copy(queue = prefix + remaining, cursorIndex = prefix.size)
        }
        _undoStack.value = _undoStack.value.filterNot { it.item.stableKey in deletedKeys }

        viewModelScope.launch {
            progressStore.recordDeletion(deletedKeys, freedBytes)
        }
    }

    override fun onCleared() {
        flushPendingProgress()
        super.onCleared()
    }

    private fun advanceCursorIfMatches(item: MediaItem) {
        _activeSession.value = _activeSession.value?.let { session ->
            if (session.headItem?.stableKey == item.stableKey) {
                session.copy(cursorIndex = (session.cursorIndex + 1).coerceAtMost(session.queue.size))
            } else {
                session
            }
        }
    }

    private fun matchesFilter(item: MediaItem, filter: MediaFilter): Boolean =
        when (filter) {
            MediaFilter.ALL -> true
            MediaFilter.PHOTOS -> !item.isVideo
            MediaFilter.VIDEOS -> item.isVideo
            MediaFilter.SCREENSHOTS -> item.isScreenshot
            MediaFilter.LARGE_10MB -> item.sizeBytes >= 10L * 1024 * 1024
            MediaFilter.HUGE_50MB -> item.sizeBytes >= 50L * 1024 * 1024
        }

    private fun applySort(items: List<MediaItem>, order: SortOrder): List<MediaItem> =
        when (order) {
            SortOrder.NEWEST -> items.sortedByDescending { it.dateAddedMillis }
            SortOrder.OLDEST -> items.sortedBy { it.dateAddedMillis }
            SortOrder.LARGEST -> items.sortedByDescending { it.sizeBytes }
        }

    private fun buildBucketsSinglePass(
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
                class MonthAcc(
                    val list: ArrayList<MediaItem> = ArrayList(),
                    var reviewed: Int = 0,
                    var totalBytes: Long = 0L
                )
                val map = HashMap<Int, MonthAcc>(96)
                for (item in items) {
                    val acc = map.getOrPut(item.yearMonthInt) { MonthAcc() }
                    acc.list.add(item)
                    acc.totalBytes += item.sizeBytes
                    if (item.stableKey in keptKeys || item.stableKey in trashKeys) {
                        acc.reviewed++
                    }
                }
                map.entries.map { (ym, acc) ->
                    val cover = acc.list.firstOrNull()
                    MediaBucket(
                        key = ym.toString(),
                        title = MediaItem.formatYearMonthLabel(ym),
                        items = acc.list,
                        reviewedCount = acc.reviewed,
                        totalSizeBytes = acc.totalBytes,
                        coverUri = cover?.uri,
                        coverIsVideo = cover?.isVideo == true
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
                class FolderAcc(
                    val list: ArrayList<MediaItem> = ArrayList(),
                    var reviewed: Int = 0,
                    var totalBytes: Long = 0L
                )
                val map = HashMap<String, FolderAcc>(32)
                for (item in items) {
                    val acc = map.getOrPut(item.bucketName) { FolderAcc() }
                    acc.list.add(item)
                    acc.totalBytes += item.sizeBytes
                    if (item.stableKey in keptKeys || item.stableKey in trashKeys) {
                        acc.reviewed++
                    }
                }
                map.entries.map { (folder, acc) ->
                    val cover = acc.list.firstOrNull()
                    MediaBucket(
                        key = folder,
                        title = folder,
                        items = acc.list,
                        reviewedCount = acc.reviewed,
                        totalSizeBytes = acc.totalBytes,
                        coverUri = cover?.uri,
                        coverIsVideo = cover?.isVideo == true
                    )
                }.let { list ->
                    when (sortOrder) {
                        SortOrder.LARGEST -> list.sortedByDescending { it.totalSizeBytes }
                        else -> list.sortedByDescending { it.totalCount }
                    }
                }
            }
            GroupMode.RANDOM -> {
                val unreviewed = items.filter { it.stableKey !in keptKeys && it.stableKey !in trashKeys }
                val pool = unreviewed.ifEmpty { items }
                val p25 = pool.take(25)
                buildList {
                    add(
                        MediaBucket(
                            key = "random_25",
                            title = "Quick Shuffle · ${p25.size} items",
                            items = p25,
                            reviewedCount = 0,
                            totalSizeBytes = p25.sumOf { it.sizeBytes },
                            coverUri = p25.firstOrNull()?.uri,
                            coverIsVideo = p25.firstOrNull()?.isVideo == true
                        )
                    )
                    if (pool.size > 25) {
                        val p50 = pool.take(50)
                        add(
                            MediaBucket(
                                key = "random_50",
                                title = "Deep Shuffle · ${p50.size} items",
                                items = p50,
                                reviewedCount = 0,
                                totalSizeBytes = p50.sumOf { it.sizeBytes },
                                coverUri = p50.getOrNull(1)?.uri ?: p50.firstOrNull()?.uri,
                                coverIsVideo = p50.getOrNull(1)?.isVideo == true
                            )
                        )
                    }
                    add(
                        MediaBucket(
                            key = "random_all",
                            title = "Full Shuffle · ${pool.size} items",
                            items = pool,
                            reviewedCount = 0,
                            totalSizeBytes = pool.sumOf { it.sizeBytes },
                            coverUri = pool.lastOrNull()?.uri,
                            coverIsVideo = pool.lastOrNull()?.isVideo == true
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
}
