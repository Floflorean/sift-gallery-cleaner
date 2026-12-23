package com.saulo.sift.data

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import com.saulo.sift.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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

    private fun queryMedia(isVideo: Boolean, zone: ZoneId): List<MediaItem> {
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

        val results = ArrayList<MediaItem>(256)

        context.contentResolver.query(
            collection,
            projection,
            selection,
            null,
            sortOrder
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val addedCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val takenCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
            val bucketCol = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            val pathCol = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            val widthCol = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH)
            val heightCol = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
            val durationCol = if (isVideo) cursor.getColumnIndex(MediaStore.Video.Media.DURATION) else -1

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(collection, id)
                val name = cursor.getString(nameCol) ?: "Untitled"
                val mime = cursor.getString(mimeCol) ?: if (isVideo) "video/*" else "image/*"
                val size = cursor.getLong(sizeCol)
                val dateAddedSec = cursor.getLong(addedCol)
                val dateTakenMs = if (takenCol >= 0) cursor.getLong(takenCol) else 0L
                val timestampMs = when {
                    dateTakenMs > 0L -> dateTakenMs
                    dateAddedSec > 0L -> dateAddedSec * 1000L
                    else -> System.currentTimeMillis()
                }
                val bucket = if (bucketCol >= 0) cursor.getString(bucketCol).orEmpty().ifBlank { "Other" } else "Other"
                val relPath = if (pathCol >= 0) cursor.getString(pathCol).orEmpty() else ""
                val width = if (widthCol >= 0) cursor.getInt(widthCol) else 0
                val height = if (heightCol >= 0) cursor.getInt(heightCol) else 0
                val duration = if (durationCol >= 0) cursor.getLong(durationCol) else 0L
                val isScreenshot = bucket.contains("screenshot", ignoreCase = true) ||
                    relPath.contains("screenshot", ignoreCase = true) ||
                    name.startsWith("Screenshot", ignoreCase = true)

                results.add(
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
                        yearMonthInt = MediaItem.computeYearMonthInt(timestampMs, zone),
                        isScreenshot = isScreenshot
                    )
                )
            }
        }

        // DATE_TAKEN can occasionally differ slightly from DATE_ADDED order; ensure monotonic order
        results.sortByDescending { it.dateAddedMillis }
        return results
    }
}
