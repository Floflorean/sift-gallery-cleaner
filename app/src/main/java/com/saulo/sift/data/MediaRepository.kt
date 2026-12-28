package com.saulo.sift.data

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import com.saulo.sift.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId

class MediaRepository(private val context: Context) {

    suspend fun loadAllMedia(zone: ZoneId = ZoneId.systemDefault()): List<MediaItem> =
        coroutineScope {
            val imagesDeferred = async(Dispatchers.IO) { queryMedia(isVideo = false, zone = zone) }
            val videosDeferred = async(Dispatchers.IO) { queryMedia(isVideo = true, zone = zone) }
            mergeDescendingByDate(imagesDeferred.await(), videosDeferred.await())
        }

    private fun mergeDescendingByDate(
        a: List<MediaItem>,
        b: List<MediaItem>
    ): List<MediaItem> {
        val result = ArrayList<MediaItem>(a.size + b.size)
        var i = 0
        var j = 0
        while (i < a.size && j < b.size) {
            if (a[i].dateAddedMillis >= b[j].dateAddedMillis) {
                result.add(a[i++])
            } else {
                result.add(b[j++])
            }
        }
        while (i < a.size) result.add(a[i++])
        while (j < b.size) result.add(b[j++])
        return result
    }

    private fun normalizeTimestampMs(dateTakenRaw: Long, dateAddedRaw: Long, fallbackNowMs: Long): Long {
        val takenMs = when {
            dateTakenRaw in 1L..SECONDS_THRESHOLD -> dateTakenRaw * 1000L
            dateTakenRaw > SECONDS_THRESHOLD -> dateTakenRaw
            else -> 0L
        }
        if (takenMs > 0L) return takenMs

        val addedMs = when {
            dateAddedRaw in 1L..SECONDS_THRESHOLD -> dateAddedRaw * 1000L
            dateAddedRaw > SECONDS_THRESHOLD -> dateAddedRaw
            else -> 0L
        }
        return if (addedMs > 0L) addedMs else fallbackNowMs
    }

    private suspend fun queryMedia(isVideo: Boolean, zone: ZoneId): List<MediaItem> {
        val ctx = currentCoroutineContext()
        val collection = if (isVideo) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        val projection = buildList {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.MIME_TYPE)
            add(MediaStore.MediaColumns.SIZE)
            add(MediaStore.MediaColumns.DATE_ADDED)
            add(MediaStore.MediaColumns.DATE_TAKEN)
            add(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            add(MediaStore.MediaColumns.RELATIVE_PATH)
            add(MediaStore.MediaColumns.WIDTH)
            add(MediaStore.MediaColumns.HEIGHT)
            if (isVideo) {
                add(MediaStore.Video.Media.DURATION)
            }
        }.toTypedArray()

        val selectionParts = mutableListOf("${MediaStore.MediaColumns.SIZE} > 0")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            selectionParts.add("${MediaStore.MediaColumns.IS_PENDING} = 0")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            selectionParts.add("${MediaStore.MediaColumns.IS_TRASHED} = 0")
        }
        val selection = selectionParts.joinToString(" AND ")
        val sortOrder = "${MediaStore.MediaColumns.DATE_ADDED} DESC"

        val cursor = try {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                null,
                sortOrder
            )
        } catch (_: SecurityException) {
            return emptyList()
        } ?: return emptyList()

        val fallbackNowMs = System.currentTimeMillis()
        var isSorted = true
        var prevTimestampMs = Long.MAX_VALUE

        // Lightweight month-window cache avoids 99% of ZonedDateTime allocations on sorted scans
        var cachedMonthStartMs = Long.MIN_VALUE
        var cachedMonthEndMs = Long.MIN_VALUE
        var cachedYearMonthInt = 0

        val results = cursor.use { c ->
            val idCol = c.getColumnIndex(MediaStore.MediaColumns._ID)
            if (idCol < 0) return emptyList()

            val nameCol = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            val mimeCol = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
            val sizeCol = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
            val addedCol = c.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
            val takenCol = c.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
            val bucketCol = c.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            val pathCol = c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            val widthCol = c.getColumnIndex(MediaStore.MediaColumns.WIDTH)
            val heightCol = c.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
            val durationCol = if (isVideo) c.getColumnIndex(MediaStore.Video.Media.DURATION) else -1

            val initialCapacity = c.count.coerceIn(0, 200_000).coerceAtLeast(16)
            val list = ArrayList<MediaItem>(initialCapacity)

            while (c.moveToNext()) {
                ctx.ensureActive()
                val id = c.getLong(idCol)
                val uri = ContentUris.withAppendedId(collection, id)
                val name = (if (nameCol >= 0) c.getString(nameCol) else null) ?: "Untitled"
                val mime = (if (mimeCol >= 0) c.getString(mimeCol) else null) ?: if (isVideo) "video/*" else "image/*"
                val size = if (sizeCol >= 0) c.getLong(sizeCol) else 0L
                val dateAddedRaw = if (addedCol >= 0) c.getLong(addedCol) else 0L
                val dateTakenRaw = if (takenCol >= 0) c.getLong(takenCol) else 0L
                val timestampMs = normalizeTimestampMs(dateTakenRaw, dateAddedRaw, fallbackNowMs)

                if (timestampMs > prevTimestampMs) {
                    isSorted = false
                }
                prevTimestampMs = timestampMs

                val yearMonthInt = if (timestampMs in cachedMonthStartMs until cachedMonthEndMs) {
                    cachedYearMonthInt
                } else {
                    try {
                        val zdt = Instant.ofEpochMilli(timestampMs).atZone(zone)
                        val year = zdt.year
                        if (year in 1970..2200) {
                            val ym = year * 100 + zdt.monthValue
                            val startOfMonth = zdt.withDayOfMonth(1).toLocalDate().atStartOfDay(zone)
                            cachedMonthStartMs = startOfMonth.toInstant().toEpochMilli()
                            cachedMonthEndMs = startOfMonth.plusMonths(1).toInstant().toEpochMilli()
                            cachedYearMonthInt = ym
                            ym
                        } else {
                            0
                        }
                    } catch (_: DateTimeException) {
                        0
                    }
                }

                val bucket = if (bucketCol >= 0) c.getString(bucketCol).orEmpty().ifBlank { "Other" } else "Other"
                val relPath = if (pathCol >= 0) c.getString(pathCol).orEmpty() else ""
                val width = if (widthCol >= 0) c.getInt(widthCol) else 0
                val height = if (heightCol >= 0) c.getInt(heightCol) else 0
                val duration = if (durationCol >= 0) c.getLong(durationCol) else 0L
                val isScreenshot = bucket.contains("screenshot", ignoreCase = true) ||
                    relPath.contains("screenshot", ignoreCase = true) ||
                    name.startsWith("Screenshot", ignoreCase = true)

                list.add(
                    MediaItem(
                        id = id,
                        uri = uri,
                        displayName = name,
                        mimeType = mime,
                        sizeBytes = size,
                        dateAddedMillis = timestampMs,
                        durationMillis = duration,
                        bucketName = bucket,
                        relativePath = relPath,
                        width = width,
                        height = height,
                        isVideo = isVideo,
                        yearMonthInt = yearMonthInt,
                        isScreenshot = isScreenshot
                    )
                )
            }
            list
        }

        if (!isSorted) {
            results.sortByDescending { it.dateAddedMillis }
        }
        return results
    }

    companion object {
        // Values <= 99_999_999_999 are Unix seconds (up to year 5138); larger values are milliseconds
        private const val SECONDS_THRESHOLD = 99_999_999_999L
    }
}
