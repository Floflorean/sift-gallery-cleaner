package com.saulo.sift.model

import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

data class MediaItem(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val dateAddedMillis: Long,
    val durationMillis: Long,
    val bucketName: String,
    val relativePath: String,
    val width: Int,
    val height: Int,
    val isVideo: Boolean
) {
    val stableKey: String get() = "${if (isVideo) "v" else "i"}_$id"

    val isScreenshot: Boolean
        get() = bucketName.contains("screenshot", ignoreCase = true) ||
            relativePath.contains("screenshot", ignoreCase = true) ||
            displayName.startsWith("Screenshot", ignoreCase = true)

    val monthKey: String
        get() = monthKeyFormat.format(Date(dateAddedMillis))

    val monthLabel: String
        get() = monthLabelFormat.format(Date(dateAddedMillis))
            .replaceFirstChar { it.titlecase(Locale.getDefault()) }

    val formattedDate: String
        get() = fullDateFormat.format(Date(dateAddedMillis))

    val formattedSize: String
        get() = formatFileSize(sizeBytes)

    val formattedDuration: String
        get() = formatDuration(durationMillis)

    val resolutionLabel: String
        get() = if (width > 0 && height > 0) "${width} × ${height}" else ""

    companion object {
        private val monthKeyFormat = SimpleDateFormat("yyyy-MM", Locale.US)
        private val monthLabelFormat = SimpleDateFormat("MMMM yyyy", Locale.getDefault())
        private val fullDateFormat = SimpleDateFormat("MMM d, yyyy · HH:mm", Locale.getDefault())
    }
}

enum class MediaFilter(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    SCREENSHOTS("Screenshots"),
    LARGE_10MB("> 10 MB"),
    HUGE_50MB("> 50 MB")
}

enum class GroupMode(val label: String) {
    MONTH("By Month"),
    FOLDER("By Folder"),
    RANDOM("Random")
}

enum class SortOrder(val label: String) {
    NEWEST("Newest"),
    OLDEST("Oldest"),
    LARGEST("Largest")
}

data class MediaBucket(
    val key: String,
    val title: String,
    val items: List<MediaItem>,
    val reviewedCount: Int,
    val totalSizeBytes: Long,
    val coverUri: Uri?
) {
    val totalCount: Int get() = items.size
    val remainingCount: Int get() = (totalCount - reviewedCount).coerceAtLeast(0)
    val isCompleted: Boolean get() = totalCount > 0 && remainingCount == 0
    val progress: Float get() = if (totalCount == 0) 0f else reviewedCount.toFloat() / totalCount.toFloat()
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
    val value = bytes / 1024.0.pow(digitGroups.toDouble())
    return if (digitGroups <= 1) {
        String.format(Locale.US, "%.0f %s", value, units[digitGroups])
    } else {
        String.format(Locale.US, "%.1f %s", value, units[digitGroups])
    }
}

fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0L) return "0:00"
    val totalSeconds = durationMs / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}
