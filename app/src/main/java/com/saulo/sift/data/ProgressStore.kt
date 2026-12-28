package com.saulo.sift.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val Context.siftDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sift_progress",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

data class SavedProgress(
    val keptKeys: Set<String> = emptySet(),
    val totalFreedBytes: Long = 0L,
    val totalDeletedCount: Int = 0,
    val hideCompleted: Boolean = false,
    val isDarkAmoled: Boolean = true
)

class ProgressStore(private val context: Context) {

    private object Keys {
        val KEPT_KEYS = stringSetPreferencesKey("kept_keys")
        val TOTAL_FREED_BYTES = longPreferencesKey("total_freed_bytes")
        val TOTAL_DELETED_COUNT = intPreferencesKey("total_deleted_count")
        val HIDE_COMPLETED = booleanPreferencesKey("hide_completed")
        val DARK_AMOLED = booleanPreferencesKey("dark_amoled")
    }

    private val ioExceptionHandler = CoroutineExceptionHandler { _, _ -> }
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + ioExceptionHandler)
    private val pendingLock = Any()
    private val diskMutex = Mutex()
    private val pendingAdds = LinkedHashSet<String>()
    private val pendingRemovals = LinkedHashSet<String>()
    private val inFlightAdds = LinkedHashSet<String>()
    private val inFlightRemovals = LinkedHashSet<String>()
    private var flushJob: Job? = null

    val progressFlow: Flow<SavedProgress> = context.siftDataStore.data.map { prefs ->
        SavedProgress(
            keptKeys = prefs[Keys.KEPT_KEYS] ?: emptySet(),
            totalFreedBytes = prefs[Keys.TOTAL_FREED_BYTES] ?: 0L,
            totalDeletedCount = prefs[Keys.TOTAL_DELETED_COUNT] ?: 0,
            hideCompleted = prefs[Keys.HIDE_COMPLETED] ?: false,
            isDarkAmoled = prefs[Keys.DARK_AMOLED] ?: true
        )
    }

    fun applyPending(base: Set<String>): Set<String> = synchronized(pendingLock) {
        if (inFlightAdds.isEmpty() && inFlightRemovals.isEmpty() &&
            pendingAdds.isEmpty() && pendingRemovals.isEmpty()
        ) {
            return base
        }
        LinkedHashSet(base).apply {
            removeAll(inFlightRemovals)
            addAll(inFlightAdds)
            removeAll(pendingRemovals)
            addAll(pendingAdds)
        }
    }

    fun markKeptBatched(stableKey: String) {
        val shouldFlushNow = synchronized(pendingLock) {
            pendingRemovals.remove(stableKey)
            pendingAdds.add(stableKey)
            val batchFull = (pendingAdds.size + pendingRemovals.size) >= FLUSH_BATCH_SIZE
            if (batchFull) {
                flushJob?.cancel()
                flushJob = null
            } else {
                scheduleDebouncedFlushLocked()
            }
            batchFull
        }
        if (shouldFlushNow) {
            launchSafeFlush()
        }
    }

    fun unmarkKeptBatched(stableKey: String) {
        val shouldFlushNow = synchronized(pendingLock) {
            pendingAdds.remove(stableKey)
            pendingRemovals.add(stableKey)
            val batchFull = (pendingAdds.size + pendingRemovals.size) >= FLUSH_BATCH_SIZE
            if (batchFull) {
                flushJob?.cancel()
                flushJob = null
            } else {
                scheduleDebouncedFlushLocked()
            }
            batchFull
        }
        if (shouldFlushNow) {
            launchSafeFlush()
        }
    }

    fun flushAsync() {
        launchSafeFlush()
    }

    private fun launchSafeFlush() {
        ioScope.launch {
            try {
                flushNow()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Pending items remain queued for retry on next flush
            }
        }
    }

    private fun scheduleDebouncedFlushLocked() {
        flushJob?.cancel()
        flushJob = ioScope.launch {
            delay(DEBOUNCE_MS)
            try {
                flushNow()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    private fun drainPendingToInFlightLocked(): Pair<LinkedHashSet<String>, LinkedHashSet<String>>? {
        if (pendingAdds.isEmpty() && pendingRemovals.isEmpty()) return null
        val adds = LinkedHashSet(pendingAdds)
        val removals = LinkedHashSet(pendingRemovals)
        pendingAdds.clear()
        pendingRemovals.clear()
        inFlightRemovals.removeAll(adds)
        inFlightAdds.removeAll(removals)
        inFlightAdds.addAll(adds)
        inFlightRemovals.addAll(removals)
        return adds to removals
    }

    private fun clearInFlight(adds: Set<String>, removals: Set<String>) {
        synchronized(pendingLock) {
            inFlightAdds.removeAll(adds)
            inFlightRemovals.removeAll(removals)
        }
    }

    private fun restorePendingOnFailure(
        adds: Set<String>,
        removals: Set<String>
    ) {
        synchronized(pendingLock) {
            inFlightAdds.removeAll(adds)
            inFlightRemovals.removeAll(removals)
            for (k in adds) {
                if (k !in pendingRemovals) pendingAdds.add(k)
            }
            for (k in removals) {
                if (k !in pendingAdds) pendingRemovals.add(k)
            }
        }
    }

    suspend fun flushNow() = withContext(NonCancellable + Dispatchers.IO) {
        diskMutex.withLock {
            val drained = synchronized(pendingLock) { drainPendingToInFlightLocked() } ?: return@withContext
            val (adds, removals) = drained
            try {
                context.siftDataStore.edit { prefs ->
                    val current = prefs[Keys.KEPT_KEYS] ?: emptySet()
                    val updated = LinkedHashSet(current)
                    var changed = false
                    if (removals.isNotEmpty() && updated.removeAll(removals)) changed = true
                    if (adds.isNotEmpty() && updated.addAll(adds)) changed = true
                    if (changed) {
                        prefs[Keys.KEPT_KEYS] = updated
                    }
                }
                clearInFlight(adds, removals)
            } catch (t: Throwable) {
                restorePendingOnFailure(adds, removals)
                throw t
            }
        }
    }

    suspend fun recordDeletion(deletedKeys: Collection<String>, freedBytes: Long) =
        withContext(NonCancellable + Dispatchers.IO) {
            diskMutex.withLock {
                val deletedSet = if (deletedKeys is Set<String>) deletedKeys else deletedKeys.toHashSet()
                val drained = synchronized(pendingLock) {
                    flushJob?.cancel()
                    flushJob = null
                    pendingAdds.removeAll(deletedSet)
                    pendingRemovals.removeAll(deletedSet)
                    inFlightAdds.removeAll(deletedSet)
                    inFlightRemovals.removeAll(deletedSet)
                    drainPendingToInFlightLocked()
                }
                try {
                    context.siftDataStore.edit { prefs ->
                        val current = prefs[Keys.KEPT_KEYS] ?: emptySet()
                        val updated = LinkedHashSet(current)
                        if (drained != null) {
                            val (adds, removals) = drained
                            if (removals.isNotEmpty()) updated.removeAll(removals)
                            if (adds.isNotEmpty()) updated.addAll(adds)
                        }
                        if (deletedSet.isNotEmpty()) updated.removeAll(deletedSet)
                        prefs[Keys.KEPT_KEYS] = updated
                        prefs[Keys.TOTAL_FREED_BYTES] = (prefs[Keys.TOTAL_FREED_BYTES] ?: 0L) + freedBytes
                        prefs[Keys.TOTAL_DELETED_COUNT] = (prefs[Keys.TOTAL_DELETED_COUNT] ?: 0) + deletedKeys.size
                    }
                    if (drained != null) {
                        clearInFlight(drained.first, drained.second)
                    }
                } catch (t: Throwable) {
                    if (drained != null) {
                        restorePendingOnFailure(drained.first, drained.second)
                    }
                    throw t
                }
            }
        }

    suspend fun setHideCompleted(hide: Boolean) {
        context.siftDataStore.edit { prefs ->
            prefs[Keys.HIDE_COMPLETED] = hide
        }
    }

    suspend fun setDarkAmoled(enabled: Boolean) {
        context.siftDataStore.edit { prefs ->
            prefs[Keys.DARK_AMOLED] = enabled
        }
    }

    suspend fun resetReviewedProgress() = withContext(NonCancellable + Dispatchers.IO) {
        diskMutex.withLock {
            synchronized(pendingLock) {
                flushJob?.cancel()
                flushJob = null
                pendingAdds.clear()
                pendingRemovals.clear()
                inFlightAdds.clear()
                inFlightRemovals.clear()
            }
            context.siftDataStore.edit { prefs ->
                prefs[Keys.KEPT_KEYS] = emptySet()
            }
        }
    }

    companion object {
        private const val FLUSH_BATCH_SIZE = 50
        private const val DEBOUNCE_MS = 2_000L
    }
}
