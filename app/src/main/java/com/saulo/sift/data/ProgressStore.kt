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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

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

    val progressFlow: Flow<SavedProgress> = context.siftDataStore.data.map { prefs ->
        SavedProgress(
            keptKeys = prefs[Keys.KEPT_KEYS] ?: emptySet(),
            totalFreedBytes = prefs[Keys.TOTAL_FREED_BYTES] ?: 0L,
            totalDeletedCount = prefs[Keys.TOTAL_DELETED_COUNT] ?: 0,
            hideCompleted = prefs[Keys.HIDE_COMPLETED] ?: false
        )
    }

    suspend fun markKept(stableKey: String) {
        context.siftDataStore.edit { prefs ->
            val current = prefs[Keys.KEPT_KEYS] ?: emptySet()
            prefs[Keys.KEPT_KEYS] = current + stableKey
        }
    }

    suspend fun unmarkKept(stableKey: String) {
        context.siftDataStore.edit { prefs ->
            val current = prefs[Keys.KEPT_KEYS] ?: emptySet()
            prefs[Keys.KEPT_KEYS] = current - stableKey
        }
    }

    suspend fun recordDeletion(deletedKeys: Collection<String>, freedBytes: Long) {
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
        context.siftDataStore.edit { prefs ->
            prefs[Keys.KEPT_KEYS] = emptySet()
        }
    }
}
