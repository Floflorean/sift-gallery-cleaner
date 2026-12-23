package com.saulo.sift.model

import android.net.Uri
import androidx.compose.runtime.Immutable
import java.time.DateTimeException
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private val SIZE_UNITS = arrayOf("B", "KB", "MB", "GB", "TB")

@Immutable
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
    val isVideo: Boolean,
    val yearMonthInt: Int,
    val isScreenshot: Boolean
) {
    val stableKey: String = if (isVideo) "v_$id" else "i_$id"

    val formattedSize: String get() = formatFileSize(sizeBytes)

    val formattedDuration: String get() = if (isVideo) formatDuration(durationMillis) else ""

    val resolutionLabel: String get() = if (width > 0 && height > 0) "$width × $height" else ""

    fun formattedDate(zone: ZoneId = ZoneId.systemDefault()): String =
        try {
            DISPLAY_DATE_FORMATTER.format(Instant.ofEpochMilli(dateAddedMillis).atZone(zone))
        } catch (_: DateTimeException) {
            "Unknown date"
        }

    companion object {
        private val DISPLAY_DATE_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm", Locale.getDefault())

        private val MONTH_LABEL_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())

        private val monthLabelCache = ConcurrentHashMap<Int, String>(96)

        fun computeYearMonthInt(timestampMillis: Long, zone: ZoneId): Int =
            try {
                val zdt = Instant.ofEpochMilli(timestampMillis).atZone(zone)
                val year = zdt.year
                if (year in 1970..2200) year * 100 + zdt.monthValue else 0
            } catch (_: DateTimeException) {
                0
            }

        fun formatYearMonthLabel(yearMonthInt: Int): String {
            if (yearMonthInt <= 0) return "Unknown date"
            return monthLabelCache.getOrPut(yearMonthInt) {
                val year = yearMonthInt / 100
                val month = (yearMonthInt % 100).coerceIn(1, 12)
                try {
                    YearMonth.of(year, month)
                        .format(MONTH_LABEL_FORMATTER)
                        .replaceFirstChar { it.titlecase(Locale.getDefault()) }
                } catch (_: DateTimeException) {
                    "Unknown date"
                }
            }
        }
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

@Immutable
data class MediaBucket(
    val key: String,
    val title: String,
    val items: List<MediaItem>,
    val reviewedCount: Int,
    val totalSizeBytes: Long,
    val coverUri: Uri?,
    val coverIsVideo: Boolean,
    val numericSortKey: Int = 0
) {
    val totalCount: Int get() = items.size
    val remainingCount: Int get() = (totalCount - reviewedCount).coerceAtLeast(0)
    val isCompleted: Boolean get() = totalCount > 0 && remainingCount == 0
    val progress: Float get() = if (totalCount == 0) 0f else reviewedCount.toFloat() / totalCount.toFloat()
    val formattedSize: String get() = formatFileSize(totalSizeBytes)
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    if (bytes < 1024L) return "$bytes B"
    var value = bytes.toDouble()
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < SIZE_UNITS.lastIndex) {
        value /= 1024.0
        unitIndex++
    }
    return if (unitIndex <= 1) {
        String.format(Locale.US, "%.0f %s", value, SIZE_UNITS[unitIndex])
    } else {
        String.format(Locale.US, "%.1f %s", value, SIZE_UNITS[unitIndex])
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
