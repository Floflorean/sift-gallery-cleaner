package com.saulo.sift.ui

import android.app.Application
import android.app.RecoverableSecurityException
import android.content.IntentSender
import android.os.Build
import android.provider.MediaStore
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    private val undoDeque = ArrayDeque<SwipeDecision>()
    private val _canUndo = MutableStateFlow(false)
    private val _latestProgress = MutableStateFlow(SavedProgress())

    // Trash submission state kept in ViewModel so API 29/30+ IPC queues survive rotation
    private val _isTrashSubmitting = MutableStateFlow(false)
    val isTrashSubmitting: StateFlow<Boolean> = _isTrashSubmitting.asStateFlow()
    private val _pendingTrashIntentSender = MutableStateFlow<IntentSender?>(null)
    val pendingTrashIntentSender: StateFlow<IntentSender?> = _pendingTrashIntentSender.asStateFlow()
    private val _trashEvent = MutableStateFlow<TrashUiEvent?>(null)
    val trashEvent: StateFlow<TrashUiEvent?> = _trashEvent.asStateFlow()

    private var activeTrashBatch: List<MediaItem> = emptyList()
    private var remainingTrashBatches: List<List<MediaItem>> = emptyList()
    private var pendingLegacyDeleteItem: MediaItem? = null
    private var remainingLegacyDeletes: List<MediaItem> = emptyList()
    private var legacySessionDeletedCount: Int = 0
    private var hasLoadedOnce: Boolean = false

    private var refreshJob: Job? = null
    private var deckBuildJob: Job? = null

    init {
        viewModelScope.launch {
            progressStore.progressFlow.collect { saved ->
                _latestProgress.value = saved.copy(keptKeys = progressStore.applyPending(saved.keptKeys))
            }
        }
    }

    private val filterConfigFlow = combine(
        _selectedFilter,
        _groupMode,
        _sortOrder,
        _latestProgress.map { it.keptKeys to it.hideCompleted }.distinctUntilChanged()
    ) { filter, group, sort, keptAndHide ->
        FilterConfig(filter, group, sort, keptAndHide.first, keptAndHide.second)
    }

    /**
     * Lightweight list of staged trash items for TrashReviewSheet so DeckScreen
     * never has to subscribe to homeUiState's 25k-item bucketing pipeline.
     */
    val stagedTrashFlow: StateFlow<List<MediaItem>> = _stagedTrashMap
        .map { it.values.toList() }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    /**
     * Heavy 25k-item filtering & bucketing runs strictly off the main thread on Dispatchers.Default,
     * and only stays active while HomeScreen is subscribed (WhileSubscribed).
     */
    val homeUiState: StateFlow<HomeUiState> = combine(
        _isLoading,
        _allMedia,
        filterConfigFlow,
        _stagedTrashMap,
        _latestProgress
    ) { loading, allMedia, cfg, trashMap, progress ->
        val trashKeys = trashMap.keys
        val stagedList = trashMap.values.toList()
        var stagedBytes = 0L
        for (item in stagedList) stagedBytes += item.sizeBytes

        if (loading) {
            return@combine HomeUiState(
                isLoading = true,
                selectedFilter = cfg.filter,
                groupMode = cfg.groupMode,
                sortOrder = cfg.sortOrder,
                progress = progress,
                stagedTrash = stagedList,
                stagedTrashBytes = stagedBytes
            )
        }

        val filtered = ArrayList<MediaItem>(allMedia.size / 2 + 16)
        var totalFilteredBytes = 0L
        var unreviewedCount = 0
        val keptKeys = cfg.keptKeys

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
            hideCompleted = cfg.hideCompleted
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
            progress = progress,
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
        _canUndo
    ) { session, sort, trashMap, canUndo ->
        var bytes = 0L
        for (item in trashMap.values) bytes += item.sizeBytes
        DeckUiState(
            session = session,
            sortOrder = sort,
            stagedTrashCount = trashMap.size,
            stagedTrashBytes = bytes,
            canUndo = canUndo
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DeckUiState()
    )

    fun refreshMedia(force: Boolean = false) {
        if (!force && hasLoadedOnce) return
        hasLoadedOnce = true
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _isLoading.value = true
            try {
                val loaded = repository.loadAllMedia()
                _allMedia.value = loaded
                // Prune stale staged-trash entries that no longer exist on disk
                val currentTrash = _stagedTrashMap.value
                if (currentTrash.isNotEmpty()) {
                    val liveKeys = withContext(Dispatchers.Default) {
                        loaded.mapTo(HashSet(loaded.size)) { it.stableKey }
                    }
                    val pruned = LinkedHashMap<String, MediaItem>()
                    for ((k, v) in currentTrash) {
                        if (k in liveKeys) pruned[k] = v
                    }
                    if (pruned.size != currentTrash.size) {
                        _stagedTrashMap.value = pruned
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun flushPendingProgress() {
        progressStore.flushAsync()
    }

    fun selectFilter(filter: MediaFilter) {
        _selectedFilter.value = filter
    }

    fun selectGroupMode(mode: GroupMode) {
        _groupMode.value = mode
    }

    fun selectSortOrder(order: SortOrder) {
        _sortOrder.value = order
        val session = _activeSession.value ?: return
        deckBuildJob?.cancel()
        deckBuildJob = viewModelScope.launch {
            val splitIndex = session.reviewedInSession.coerceIn(0, session.queue.size)
            val reordered = withContext(Dispatchers.Default) {
                val reviewedPrefix = session.queue.subList(0, splitIndex)
                val remainingSorted = applySort(
                    session.queue.subList(splitIndex, session.queue.size),
                    order
                )
                reviewedPrefix + remainingSorted
            }
            if (_activeSession.value === session) {
                _activeSession.value = session.copy(queue = reordered)
            }
        }
    }

    val isDarkAmoledFlow: StateFlow<Boolean> = _latestProgress
        .map { it.isDarkAmoled }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = true
        )

    fun toggleTheme(dark: Boolean) {
        viewModelScope.launch {
            progressStore.setDarkAmoled(dark)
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
        val trashKeys = HashSet(_stagedTrashMap.value.keys)
        val groupMode = _groupMode.value
        val sortOrder = _sortOrder.value

        deckBuildJob?.cancel()
        deckBuildJob = viewModelScope.launch {
            val sorted = withContext(Dispatchers.Default) {
                val candidates = bucket.items.filter { item ->
                    item.stableKey !in trashKeys && (includeReviewed || item.stableKey !in kept)
                }
                val finalQueue = if (candidates.isEmpty() && !includeReviewed) {
                    bucket.items.filter { it.stableKey !in trashKeys }
                } else {
                    candidates
                }
                if (finalQueue.isEmpty()) {
                    emptyList()
                } else if (groupMode == GroupMode.RANDOM) {
                    finalQueue.shuffled()
                } else {
                    applySort(finalQueue, sortOrder)
                }
            }
            if (sorted.isEmpty()) return@launch
            clearUndoStack()
            _activeSession.value = DeckSession(
                title = bucket.title,
                queue = sorted,
                cursorIndex = 0
            )
        }
    }

    fun openQuickClean(limit: Int? = null, shuffle: Boolean = false) {
        val filter = _selectedFilter.value
        val sort = _sortOrder.value
        val kept = _latestProgress.value.keptKeys
        val trashKeys = HashSet(_stagedTrashMap.value.keys)
        val allMediaSnapshot = _allMedia.value

        deckBuildJob?.cancel()
        deckBuildJob = viewModelScope.launch {
            val finalQueue = withContext(Dispatchers.Default) {
                val filtered = allMediaSnapshot.filter { matchesFilter(it, filter) }
                val unreviewed = filtered.filter { it.stableKey !in kept && it.stableKey !in trashKeys }
                val base = unreviewed.ifEmpty { filtered.filter { it.stableKey !in trashKeys } }
                if (base.isEmpty()) return@withContext emptyList()
                val ordered = if (shuffle) base.shuffled() else applySort(base, sort)
                if (limit != null) ordered.take(limit) else ordered
            }
            if (finalQueue.isEmpty()) return@launch
            val title = when {
                shuffle && limit != null -> "Random $limit · ${filter.label}"
                shuffle -> "Random Mix · ${filter.label}"
                else -> "Quick Clean · ${filter.label}"
            }
            clearUndoStack()
            _activeSession.value = DeckSession(
                title = title,
                queue = finalQueue,
                cursorIndex = 0
            )
        }
    }

    fun closeDeck() {
        deckBuildJob?.cancel()
        _activeSession.value = null
        clearUndoStack()
        flushPendingProgress()
    }

    private fun pushUndo(decision: SwipeDecision) {
        if (undoDeque.size >= MAX_UNDO_HISTORY) undoDeque.removeFirst()
        undoDeque.addLast(decision)
        _canUndo.value = undoDeque.isNotEmpty()
    }

    private fun clearUndoStack() {
        undoDeque.clear()
        _canUndo.value = false
    }

    private fun removeUndoMatching(predicate: (SwipeDecision) -> Boolean) {
        val it = undoDeque.iterator()
        while (it.hasNext()) {
            if (predicate(it.next())) it.remove()
        }
        _canUndo.value = undoDeque.isNotEmpty()
    }

    /** O(1) advance + batched disk write (guarded against duplicate commits) */
    fun swipeKeep(item: MediaItem) {
        deckBuildJob?.cancel()
        if (!advanceCursorIfMatches(item)) return
        pushUndo(SwipeDecision(item, wasTrashed = false))
        progressStore.markKeptBatched(item.stableKey)
    }

    /** O(1) advance + map insert (guarded against duplicate commits) */
    fun swipeTrash(item: MediaItem) {
        deckBuildJob?.cancel()
        if (!advanceCursorIfMatches(item)) return
        val updated = LinkedHashMap(_stagedTrashMap.value)
        updated[item.stableKey] = item
        _stagedTrashMap.value = updated
        pushUndo(SwipeDecision(item, wasTrashed = true))
    }

    /** O(1) cursor rewind with duplicate-entry protection */
    fun undoLast() {
        deckBuildJob?.cancel()
        val last = undoDeque.removeLastOrNull() ?: return
        _canUndo.value = undoDeque.isNotEmpty()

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
                val split = session.reviewedInSession
                val suffix = session.queue.subList(split, session.queue.size)
                if (suffix.any { it.stableKey == last.item.stableKey }) {
                    val prefix = session.queue.subList(0, split)
                    session.copy(
                        queue = prefix + suffix.filterNot { it.stableKey == last.item.stableKey },
                        cursorIndex = prevIdx
                    )
                } else {
                    session.copy(cursorIndex = prevIdx)
                }
            } else {
                val split = session.reviewedInSession
                val cleanedPrefix = session.queue
                    .subList(0, split)
                    .filterNot { it.stableKey == last.item.stableKey }
                val suffix = session.queue
                    .subList(split, session.queue.size)
                    .filterNot { it.stableKey == last.item.stableKey }
                session.copy(
                    queue = cleanedPrefix + last.item + suffix,
                    cursorIndex = cleanedPrefix.size
                )
            }
        }
    }

    fun restoreFromTrash(item: MediaItem) {
        deckBuildJob?.cancel()
        val updated = LinkedHashMap(_stagedTrashMap.value)
        updated.remove(item.stableKey)
        _stagedTrashMap.value = updated
        removeUndoMatching { it.item.stableKey == item.stableKey }

        _activeSession.value = _activeSession.value?.let { session ->
            val split = session.reviewedInSession
            val prefix = session.queue.subList(0, split)
            val remaining = session.queue.subList(split, session.queue.size)
            val belongedToSession = prefix.any { it.stableKey == item.stableKey }
            if (belongedToSession && remaining.none { it.stableKey == item.stableKey }) {
                val cleanedPrefix = prefix.filterNot { it.stableKey == item.stableKey }
                session.copy(
                    queue = cleanedPrefix + item + remaining,
                    cursorIndex = cleanedPrefix.size
                )
            } else {
                session
            }
        }
    }

    fun clearTrashTray() {
        deckBuildJob?.cancel()
        val restored = _stagedTrashMap.value.values.toList()
        _stagedTrashMap.value = LinkedHashMap()
        if (restored.isNotEmpty()) {
            val restoredKeys = restored.mapTo(HashSet()) { it.stableKey }
            removeUndoMatching { it.item.stableKey in restoredKeys }

            _activeSession.value = _activeSession.value?.let { session ->
                val split = session.reviewedInSession
                val prefix = session.queue.subList(0, split)
                val remaining = session.queue.subList(split, session.queue.size)
                val prefixKeys = prefix.mapTo(HashSet()) { it.stableKey }
                val existingRemaining = remaining.mapTo(HashSet()) { it.stableKey }
                val toAdd = restored.filter {
                    it.stableKey in prefixKeys && it.stableKey !in existingRemaining
                }
                if (toAdd.isEmpty()) {
                    session
                } else {
                    val toAddKeys = toAdd.mapTo(HashSet()) { it.stableKey }
                    val cleanedPrefix = prefix.filterNot { it.stableKey in toAddKeys }
                    session.copy(
                        queue = cleanedPrefix + toAdd + remaining,
                        cursorIndex = cleanedPrefix.size
                    )
                }
            }
        }
    }

    fun consumeTrashEvent() {
        _trashEvent.value = null
    }

    fun submitTrash() {
        if (_isTrashSubmitting.value) return
        val stagedItems = _stagedTrashMap.value.values.toList()
        if (stagedItems.isEmpty()) return
        _isTrashSubmitting.value = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            launchNextTrashBatch(stagedItems.chunked(TRASH_BATCH_SIZE))
        } else {
            legacySessionDeletedCount = 0
            processLegacyDeletes(stagedItems)
        }
    }

    fun onTrashIntentResult(granted: Boolean) {
        _pendingTrashIntentSender.value = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (granted) {
                val confirmed = activeTrashBatch
                activeTrashBatch = emptyList()
                if (confirmed.isNotEmpty()) {
                    onTrashConfirmed(confirmed)
                }
                if (remainingTrashBatches.isNotEmpty()) {
                    launchNextTrashBatch(remainingTrashBatches)
                } else {
                    _isTrashSubmitting.value = false
                    _trashEvent.value = TrashUiEvent(
                        message = "Moved items to Trash",
                        closeSheet = true
                    )
                }
            } else {
                activeTrashBatch = emptyList()
                remainingTrashBatches = emptyList()
                _isTrashSubmitting.value = false
            }
        } else {
            val pending = pendingLegacyDeleteItem
            val rest = remainingLegacyDeletes
            pendingLegacyDeleteItem = null
            remainingLegacyDeletes = emptyList()

            if (granted && pending != null) {
                viewModelScope.launch {
                    var deleted = false
                    withContext(NonCancellable + Dispatchers.IO) {
                        deleted = try {
                            getApplication<Application>().contentResolver.delete(pending.uri, null, null) > 0
                        } catch (_: Exception) {
                            false
                        }
                        if (!deleted) {
                            removeMissingFromTrash(pending.stableKey)
                        }
                    }
                    if (deleted) {
                        legacySessionDeletedCount++
                        onTrashConfirmed(listOf(pending))
                    }
                    if (rest.isNotEmpty()) {
                        processLegacyDeletes(rest)
                    } else {
                        _isTrashSubmitting.value = false
                        _trashEvent.value = TrashUiEvent(
                            message = if (legacySessionDeletedCount > 0) "Deleted items" else null,
                            closeSheet = true
                        )
                    }
                }
            } else {
                _isTrashSubmitting.value = false
            }
        }
    }

    private fun launchNextTrashBatch(batches: List<List<MediaItem>>) {
        val batch = batches.firstOrNull()
        if (batch == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            _isTrashSubmitting.value = false
            return
        }
        viewModelScope.launch {
            val intentSender = try {
                withContext(Dispatchers.IO) {
                    val uris = batch.map { it.uri }
                    MediaStore.createTrashRequest(getApplication<Application>().contentResolver, uris, true)
                        .intentSender
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

            if (intentSender != null) {
                activeTrashBatch = batch
                remainingTrashBatches = batches.drop(1)
                _pendingTrashIntentSender.value = intentSender
            } else {
                activeTrashBatch = emptyList()
                remainingTrashBatches = emptyList()
                _isTrashSubmitting.value = false
                _trashEvent.value = TrashUiEvent(
                    message = "Some items were already removed — refreshing gallery",
                    closeSheet = false
                )
                refreshMedia(force = true)
            }
        }
    }

    private fun processLegacyDeletes(queue: List<MediaItem>) {
        viewModelScope.launch {
            val resolver = getApplication<Application>().contentResolver
            val deleted = mutableListOf<MediaItem>()
            val missingKeys = mutableListOf<String>()
            var recoverable: Pair<MediaItem, RecoverableSecurityException>? = null
            var nextIndex = 0

            withContext(NonCancellable + Dispatchers.IO) {
                for (i in queue.indices) {
                    val item = queue[i]
                    nextIndex = i + 1
                    try {
                        if (resolver.delete(item.uri, null, null) > 0) {
                            deleted.add(item)
                        } else {
                            missingKeys.add(item.stableKey)
                        }
                    } catch (rse: RecoverableSecurityException) {
                        recoverable = item to rse
                        break
                    } catch (_: SecurityException) {
                        // Skip unwritable item safely
                    } catch (_: Exception) {
                        missingKeys.add(item.stableKey)
                    }
                }
            }

            if (missingKeys.isNotEmpty()) {
                val updated = LinkedHashMap(_stagedTrashMap.value)
                for (k in missingKeys) updated.remove(k)
                _stagedTrashMap.value = updated
            }
            if (deleted.isNotEmpty()) {
                legacySessionDeletedCount += deleted.size
                onTrashConfirmed(deleted)
            }

            val rsePair = recoverable
            if (rsePair != null) {
                pendingLegacyDeleteItem = rsePair.first
                remainingLegacyDeletes = queue.drop(nextIndex)
                _pendingTrashIntentSender.value = rsePair.second.userAction.actionIntent.intentSender
            } else {
                _isTrashSubmitting.value = false
                _trashEvent.value = TrashUiEvent(
                    message = if (legacySessionDeletedCount > 0) "Deleted items" else null,
                    closeSheet = true
                )
            }
        }
    }

    private fun removeMissingFromTrash(stableKey: String) {
        val current = _stagedTrashMap.value
        if (stableKey !in current) return
        val updated = LinkedHashMap(current)
        updated.remove(stableKey)
        _stagedTrashMap.value = updated
    }

    fun onTrashConfirmed(deletedItems: List<MediaItem>) {
        deckBuildJob?.cancel()
        val deletedKeys = deletedItems.mapTo(HashSet()) { it.stableKey }
        val freedBytes = deletedItems.sumOf { it.sizeBytes }

        val updatedMap = LinkedHashMap(_stagedTrashMap.value)
        for (key in deletedKeys) updatedMap.remove(key)
        _stagedTrashMap.value = updatedMap

        _allMedia.value = _allMedia.value.filterNot { it.stableKey in deletedKeys }
        _activeSession.value = _activeSession.value?.let { session ->
            val split = session.reviewedInSession
            val remaining = session.queue
                .subList(split, session.queue.size)
                .filterNot { it.stableKey in deletedKeys }
            val prefix = session.queue
                .subList(0, split)
                .filterNot { it.stableKey in deletedKeys }
            session.copy(queue = prefix + remaining, cursorIndex = prefix.size)
        }
        removeUndoMatching { it.item.stableKey in deletedKeys }

        viewModelScope.launch {
            runCatching {
                progressStore.recordDeletion(deletedKeys, freedBytes)
            }.onFailure { if (it is CancellationException) throw it }
        }
    }

    override fun onCleared() {
        progressStore.flushAsync()
        super.onCleared()
    }

    private fun advanceCursorIfMatches(item: MediaItem): Boolean {
        val session = _activeSession.value ?: return false
        if (session.headItem?.stableKey != item.stableKey) return false
        _activeSession.value = session.copy(
            cursorIndex = (session.cursorIndex + 1).coerceAtMost(session.queue.size)
        )
        return true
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
                        coverIsVideo = cover?.isVideo == true,
                        numericSortKey = ym
                    )
                }.let { list ->
                    when (sortOrder) {
                        SortOrder.NEWEST -> list.sortedByDescending { it.numericSortKey }
                        SortOrder.OLDEST -> list.sortedBy { it.numericSortKey }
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
                val pool = unreviewed.ifEmpty { items }.shuffled()
                var sum25 = 0L
                var sum50 = 0L
                var sumAll = 0L
                for (i in pool.indices) {
                    val sz = pool[i].sizeBytes
                    sumAll += sz
                    if (i < 50) {
                        sum50 += sz
                        if (i < 25) sum25 += sz
                    }
                }
                val p25 = pool.take(25)
                buildList {
                    add(
                        MediaBucket(
                            key = "random_25",
                            title = "Quick Shuffle · ${p25.size} items",
                            items = p25,
                            reviewedCount = 0,
                            totalSizeBytes = sum25,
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
                                totalSizeBytes = sum50,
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
                            totalSizeBytes = sumAll,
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
        val keptKeys: Set<String>,
        val hideCompleted: Boolean
    )

    data class TrashUiEvent(
        val message: String? = null,
        val closeSheet: Boolean = false
    )

    companion object {
        private const val TRASH_BATCH_SIZE = 100
        private const val MAX_UNDO_HISTORY = 500
    }
}
