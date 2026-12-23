package com.saulo.sift.model

import android.net.Uri
import androidx.compose.runtime.Immutable
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.log10
import kotlin.math.pow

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
    val stableKey: String = "${if (isVideo) "v" else "i"}_$id"

    val formattedSize: String = formatFileSize(sizeBytes)

    val formattedDuration: String = if (isVideo) formatDuration(durationMillis) else ""

    val resolutionLabel: String = if (width > 0 && height > 0) "$width × $height" else ""

    fun formattedDate(zone: ZoneId = ZoneId.systemDefault()): String =
        DISPLAY_DATE_FORMATTER.format(Instant.ofEpochMilli(dateAddedMillis).atZone(zone))

    companion object {
        private val DISPLAY_DATE_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm", Locale.getDefault())

        private val MONTH_LABEL_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())

        private val monthLabelCache = ConcurrentHashMap<Int, String>(96)

        fun computeYearMonthInt(timestampMillis: Long, zone: ZoneId): Int {
            val zdt = Instant.ofEpochMilli(timestampMillis).atZone(zone)
            return zdt.year * 100 + zdt.monthValue
        }

        fun formatYearMonthLabel(yearMonthInt: Int): String =
            monthLabelCache.getOrPut(yearMonthInt) {
                val year = yearMonthInt / 100
                val month = (yearMonthInt % 100).coerceIn(1, 12)
                YearMonth.of(year, month)
                    .format(MONTH_LABEL_FORMATTER)
                    .replaceFirstChar { it.titlecase(Locale.getDefault()) }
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
    val coverIsVideo: Boolean
) {
    val totalCount: Int get() = items.size
    val remainingCount: Int get() = (totalCount - reviewedCount).coerceAtLeast(0)
    val isCompleted: Boolean get() = totalCount > 0 && remainingCount == 0
    val progress: Float get() = if (totalCount == 0) 0f else reviewedCount.toFloat() / totalCount.toFloat()
    val formattedSize: String = formatFileSize(totalSizeBytes)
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
