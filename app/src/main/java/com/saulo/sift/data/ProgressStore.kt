package com.saulo.sift.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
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

private val Context.siftDataStore: DataStore<Preferences> by preferencesDataStore(name = "sift_progress")

data class SavedProgress(
    val keptKeys: Set<String> = emptySet(),
    val totalFreedBytes: Long = 0L,
    val totalDeletedCount: Int = 0,
    val hideCompleted: Boolean = false
)

class ProgressStore(private val context: Context) {

    private object Keys {
        val KEPT_KEYS = stringSetPreferencesKey("kept_keys")
        val TOTAL_FREED_BYTES = longPreferencesKey("total_freed_bytes")
        val TOTAL_DELETED_COUNT = intPreferencesKey("total_deleted_count")
        val HIDE_COMPLETED = booleanPreferencesKey("hide_completed")
    }

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val pendingAdds = LinkedHashSet<String>()
    private val pendingRemovals = LinkedHashSet<String>()
    private var flushJob: Job? = null

    val progressFlow: Flow<SavedProgress> = context.siftDataStore.data.map { prefs ->
        SavedProgress(
            keptKeys = prefs[Keys.KEPT_KEYS] ?: emptySet(),
            totalFreedBytes = prefs[Keys.TOTAL_FREED_BYTES] ?: 0L,
            totalDeletedCount = prefs[Keys.TOTAL_DELETED_COUNT] ?: 0,
            hideCompleted = prefs[Keys.HIDE_COMPLETED] ?: false
        )
    }

    fun markKeptBatched(stableKey: String) {
        ioScope.launch {
            val shouldFlushNow = mutex.withLock {
                pendingRemovals.remove(stableKey)
                pendingAdds.add(stableKey)
                (pendingAdds.size + pendingRemovals.size) >= FLUSH_BATCH_SIZE
            }
            if (shouldFlushNow) {
                flushNow()
            } else {
                scheduleDebouncedFlush()
            }
        }
    }

    fun unmarkKeptBatched(stableKey: String) {
        ioScope.launch {
            val shouldFlushNow = mutex.withLock {
                pendingAdds.remove(stableKey)
                pendingRemovals.add(stableKey)
                (pendingAdds.size + pendingRemovals.size) >= FLUSH_BATCH_SIZE
            }
            if (shouldFlushNow) {
                flushNow()
            } else {
                scheduleDebouncedFlush()
            }
        }
    }

    private fun scheduleDebouncedFlush() {
        flushJob?.cancel()
        flushJob = ioScope.launch {
            delay(DEBOUNCE_MS)
            flushNow()
        }
    }

    suspend fun flushNow() = withContext(NonCancellable + Dispatchers.IO) {
        val (adds, removals) = mutex.withLock {
            if (pendingAdds.isEmpty() && pendingRemovals.isEmpty()) return@withContext
            val a = ArrayList(pendingAdds)
            val r = ArrayList(pendingRemovals)
            pendingAdds.clear()
            pendingRemovals.clear()
            a to r
        }
        context.siftDataStore.edit { prefs ->
            val current = prefs[Keys.KEPT_KEYS] ?: emptySet()
            prefs[Keys.KEPT_KEYS] = (current - removals.toSet()) + adds
        }
    }

    suspend fun recordDeletion(deletedKeys: Collection<String>, freedBytes: Long) {
        flushNow()
        context.siftDataStore.edit { prefs ->
            val currentKept = prefs[Keys.KEPT_KEYS] ?: emptySet()
            prefs[Keys.KEPT_KEYS] = currentKept - deletedKeys.toSet()
            prefs[Keys.TOTAL_FREED_BYTES] = (prefs[Keys.TOTAL_FREED_BYTES] ?: 0L) + freedBytes
            prefs[Keys.TOTAL_DELETED_COUNT] = (prefs[Keys.TOTAL_DELETED_COUNT] ?: 0) + deletedKeys.size
        }
    }

    suspend fun setHideCompleted(hide: Boolean) {
        context.siftDataStore.edit { prefs ->
            prefs[Keys.HIDE_COMPLETED] = hide
        }
    }

    suspend fun resetReviewedProgress() {
        mutex.withLock {
            pendingAdds.clear()
            pendingRemovals.clear()
        }
        context.siftDataStore.edit { prefs ->
            prefs[Keys.KEPT_KEYS] = emptySet()
        }
    }

    companion object {
        private const val FLUSH_BATCH_SIZE = 20
        private const val DEBOUNCE_MS = 750L
    }
}
