package com.example.data.mediastore

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.format.Formatter
import androidx.exifinterface.media.ExifInterface
import com.example.R
import com.example.data.local.FavoriteDao
import com.example.data.local.FavoriteEntity
import com.example.data.local.TrashDao
import com.example.data.local.TrashRecordEntity
import com.example.domain.model.AlbumItem
import com.example.domain.model.AlbumType
import com.example.domain.model.MediaExifInfo
import com.example.domain.model.MediaItem
import com.example.domain.model.MediaSortOrder
import com.example.domain.model.TrashedMediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val TRASH_RETENTION_DAYS = 14L

class MediaStoreRepository(
    private val context: Context,
    private val favoriteDao: FavoriteDao,
    private val trashDao: TrashDao,
) {
    private val resolver: ContentResolver = context.contentResolver

    private val _mediaChangeTick = MutableStateFlow(0L)
    val mediaChangeTick: Flow<Long> = _mediaChangeTick.asStateFlow()

    fun notifyMediaChanged() {
        _mediaChangeTick.value = System.currentTimeMillis()
    }

    fun observeExternalMediaChanges(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        resolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        resolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        awaitClose {
            resolver.unregisterContentObserver(observer)
        }
    }

    private fun baseProjection(): Array<String> {
        val cols = mutableListOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.Files.FileColumns.DATE_ADDED,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.DATE_TAKEN,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.WIDTH,
            MediaStore.Files.FileColumns.HEIGHT,
            MediaStore.Video.VideoColumns.DURATION,
            MediaStore.Images.Media.BUCKET_ID,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cols += MediaStore.MediaColumns.RELATIVE_PATH
        } else {
            @Suppress("DEPRECATION")
            cols += MediaStore.MediaColumns.DATA
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            cols += MediaStore.MediaColumns.IS_FAVORITE
            cols += MediaStore.MediaColumns.IS_TRASHED
            cols += MediaStore.MediaColumns.DATE_EXPIRES
        }
        return cols.toTypedArray()
    }

    private fun sortClause(order: MediaSortOrder): String = when (order) {
        MediaSortOrder.DATE_DESC ->
            "COALESCE(${MediaStore.Files.FileColumns.DATE_TAKEN}, ${MediaStore.Files.FileColumns.DATE_MODIFIED} * 1000) DESC, ${MediaStore.Files.FileColumns._ID} DESC"
        MediaSortOrder.DATE_ASC ->
            "COALESCE(${MediaStore.Files.FileColumns.DATE_TAKEN}, ${MediaStore.Files.FileColumns.DATE_MODIFIED} * 1000) ASC, ${MediaStore.Files.FileColumns._ID} ASC"
        MediaSortOrder.SIZE_DESC ->
            "${MediaStore.Files.FileColumns.SIZE} DESC, ${MediaStore.Files.FileColumns._ID} DESC"
        MediaSortOrder.NAME_ASC ->
            "${MediaStore.Files.FileColumns.DISPLAY_NAME} COLLATE NOCASE ASC"
    }

    private fun cursorToMediaItem(cursor: Cursor, favoriteIds: Set<Long>): MediaItem {
        val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID))
        val name = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME))
            ?: "media_$id"
        val mime = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE))
            ?: "image/jpeg"
        val mediaType = cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE))
        val isVideo = mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
        val uri = ContentUris.withAppendedId(
            if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            id,
        )
        val dateAdded = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_ADDED))
        val dateModified = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED))
        val dateTaken = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_TAKEN))
        val size = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE))
        val width = cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.WIDTH))
        val height = cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.HEIGHT))
        val duration = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Video.VideoColumns.DURATION))
        val bucketId = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_ID))
        val bucketName = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME))
            ?: context.getString(R.string.app_name)

        val relPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)) ?: ""
        } else {
            @Suppress("DEPRECATION")
            val data = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)) ?: ""
            data.substringBeforeLast('/', "")
        }

        val isFavSystem = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_FAVORITE)) == 1
        } else {
            false
        }
        val isTrashed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_TRASHED)) == 1
        } else {
            false
        }
        val dateExpires = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_EXPIRES))
        } else {
            0L
        }

        return MediaItem(
            id = id,
            uri = uri,
            displayName = name,
            mimeType = mime,
            isVideo = isVideo,
            dateAddedSec = dateAdded,
            dateModifiedSec = dateModified,
            dateTakenMs = dateTaken,
            sizeBytes = size,
            width = width,
            height = height,
            durationMs = duration,
            bucketId = bucketId,
            bucketName = bucketName,
            relativePath = relPath,
            isFavorite = isFavSystem || favoriteIds.contains(id),
            isTrashed = isTrashed,
            dateExpiresSec = dateExpires,
        )
    }

    suspend fun queryMediaPaged(
        offset: Int,
        limit: Int,
        sortOrder: MediaSortOrder,
        albumType: AlbumType? = null,
        bucketId: Long? = null,
        onlyImages: Boolean = false,
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val all = queryMediaList(
            sortOrder = sortOrder,
            albumType = albumType,
            bucketId = bucketId,
            onlyImages = onlyImages,
        )
        if (offset >= all.size) emptyList()
        else all.subList(offset, (offset + limit).coerceAtMost(all.size))
    }

    suspend fun queryMediaList(
        sortOrder: MediaSortOrder = MediaSortOrder.DATE_DESC,
        albumType: AlbumType? = null,
        bucketId: Long? = null,
        onlyImages: Boolean = false,
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val favIds = favoriteDao.getFavoriteIds().toSet()
        val filesUri = MediaStore.Files.getContentUri("external")

        val selectionBuilder = StringBuilder()
        val selectionArgs = mutableListOf<String>()

        if (onlyImages) {
            selectionBuilder.append("${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?")
            selectionArgs += MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString()
        } else {
            selectionBuilder.append(
                "(${MediaStore.Files.FileColumns.MEDIA_TYPE} = ? OR ${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?)",
            )
            selectionArgs += MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString()
            selectionArgs += MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()
        }

        if (albumType == AlbumType.VIDEOS) {
            selectionBuilder.append(" AND ${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?")
            selectionArgs += MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()
        }

        if (bucketId != null) {
            selectionBuilder.append(" AND ${MediaStore.Images.Media.BUCKET_ID} = ?")
            selectionArgs += bucketId.toString()
        }

        val result = mutableListOf<MediaItem>()
        val queryArgs = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selectionBuilder.toString())
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, selectionArgs.toTypedArray())
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, sortClause(sortOrder))
        }

        val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            resolver.query(filesUri, baseProjection(), queryArgs, null)
        } else {
            resolver.query(
                filesUri,
                baseProjection(),
                selectionBuilder.toString(),
                selectionArgs.toTypedArray(),
                sortClause(sortOrder),
            )
        }

        cursor?.use { c ->
            while (c.moveToNext()) {
                val item = cursorToMediaItem(c, favIds)
                val matchesAlbum = when (albumType) {
                    AlbumType.CAMERA -> item.bucketName.equals("Camera", ignoreCase = true) ||
                        item.relativePath.contains("DCIM/Camera", ignoreCase = true)
                    AlbumType.SCREENSHOTS -> item.bucketName.equals("Screenshots", ignoreCase = true) ||
                        item.relativePath.contains("Screenshots", ignoreCase = true)
                    AlbumType.FAVORITES -> item.isFavorite
                    else -> true
                }
                if (matchesAlbum && !item.isTrashed) {
                    result += item
                }
            }
        }
        result
    }

    suspend fun getMediaById(mediaId: Long): MediaItem? = withContext(Dispatchers.IO) {
        queryMediaList().firstOrNull { it.id == mediaId }
    }

    suspend fun getMediaByIds(ids: List<Long>): List<MediaItem> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext emptyList()
        val idSet = ids.toSet()
        val byId = queryMediaList().filter { it.id in idSet }.associateBy { it.id }
        ids.mapNotNull { byId[it] }
    }

    suspend fun getAlbums(): List<AlbumItem> = withContext(Dispatchers.IO) {
        val all = queryMediaList(MediaSortOrder.DATE_DESC)
        val albums = mutableListOf<AlbumItem>()

        val cameraItems = all.filter {
            it.bucketName.equals("Camera", ignoreCase = true) ||
                it.relativePath.contains("DCIM/Camera", ignoreCase = true)
        }
        albums += AlbumItem(
            id = "camera",
            name = context.getString(R.string.album_camera),
            coverUri = cameraItems.firstOrNull()?.uri,
            count = cameraItems.size,
            type = AlbumType.CAMERA,
        )

        val screenshotItems = all.filter {
            it.bucketName.equals("Screenshots", ignoreCase = true) ||
                it.relativePath.contains("Screenshots", ignoreCase = true)
        }
        albums += AlbumItem(
            id = "screenshots",
            name = context.getString(R.string.album_screenshots),
            coverUri = screenshotItems.firstOrNull()?.uri,
            count = screenshotItems.size,
            type = AlbumType.SCREENSHOTS,
        )

        val videoItems = all.filter { it.isVideo }
        albums += AlbumItem(
            id = "videos",
            name = context.getString(R.string.album_videos),
            coverUri = videoItems.firstOrNull()?.uri,
            count = videoItems.size,
            type = AlbumType.VIDEOS,
        )

        val favoriteItems = all.filter { it.isFavorite }
        albums += AlbumItem(
            id = "favorites",
            name = context.getString(R.string.album_favorites),
            coverUri = favoriteItems.firstOrNull()?.uri,
            count = favoriteItems.size,
            type = AlbumType.FAVORITES,
        )

        val folderGroups = all.groupBy { it.bucketId }
        folderGroups.entries
            .sortedByDescending { it.value.size }
            .forEach { (bucketId, items) ->
                val first = items.first()
                albums += AlbumItem(
                    id = "folder_$bucketId",
                    name = first.bucketName,
                    coverUri = first.uri,
                    count = items.size,
                    type = AlbumType.FOLDER,
                    bucketId = bucketId,
                )
            }

        albums
    }

    suspend fun toggleFavorite(items: List<MediaItem>, favorite: Boolean): PendingIntent? =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            items.forEach { item ->
                if (favorite) {
                    favoriteDao.insert(FavoriteEntity(item.id, item.uri.toString(), now))
                } else {
                    favoriteDao.deleteById(item.id)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && items.isNotEmpty()) {
                MediaStore.createFavoriteRequest(resolver, items.map { it.uri }, favorite)
            } else {
                notifyMediaChanged()
                null
            }
        }

    suspend fun createTrashPendingIntent(items: List<MediaItem>, toTrash: Boolean): PendingIntent? =
        withContext(Dispatchers.IO) {
            if (items.isEmpty()) return@withContext null
            val now = System.currentTimeMillis()
            val expires = now + TimeUnit.DAYS.toMillis(TRASH_RETENTION_DAYS)
            if (toTrash) {
                trashDao.upsertAll(
                    items.map {
                        TrashRecordEntity(
                            mediaId = it.id,
                            uriString = it.uri.toString(),
                            displayName = it.displayName,
                            trashedAtMs = now,
                            expiresAtMs = expires,
                            sizeBytes = it.sizeBytes,
                            isVideo = it.isVideo,
                        )
                    },
                )
            } else {
                trashDao.deleteByIds(items.map { it.id })
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                MediaStore.createTrashRequest(resolver, items.map { it.uri }, toTrash)
            } else {
                null
            }
        }

    suspend fun createDeletePendingIntent(items: List<MediaItem>): PendingIntent? =
        withContext(Dispatchers.IO) {
            if (items.isEmpty()) return@withContext null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                MediaStore.createDeleteRequest(resolver, items.map { it.uri })
            } else {
                items.forEach { item ->
                    runCatching { resolver.delete(item.uri, null, null) }
                }
                trashDao.deleteByIds(items.map { it.id })
                notifyMediaChanged()
                null
            }
        }

    suspend fun createWritePendingIntent(uris: List<Uri>): PendingIntent? =
        withContext(Dispatchers.IO) {
            if (uris.isEmpty()) return@withContext null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                MediaStore.createWriteRequest(resolver, uris)
            } else {
                null
            }
        }

    suspend fun markTrashConfirmed(items: List<MediaItem>, toTrash: Boolean) {
        withContext(Dispatchers.IO) {
            if (!toTrash) {
                trashDao.deleteByIds(items.map { it.id })
            } else {
                val now = System.currentTimeMillis()
                val expires = now + TimeUnit.DAYS.toMillis(TRASH_RETENTION_DAYS)
                trashDao.upsertAll(
                    items.map {
                        TrashRecordEntity(
                            mediaId = it.id,
                            uriString = it.uri.toString(),
                            displayName = it.displayName,
                            trashedAtMs = now,
                            expiresAtMs = expires,
                            sizeBytes = it.sizeBytes,
                            isVideo = it.isVideo,
                        )
                    },
                )
            }
            notifyMediaChanged()
        }
    }

    suspend fun markDeletedConfirmed(ids: List<Long>) {
        withContext(Dispatchers.IO) {
            trashDao.deleteByIds(ids)
            notifyMediaChanged()
        }
    }

    suspend fun queryTrashedMedia(): List<TrashedMediaItem> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val favIds = favoriteDao.getFavoriteIds().toSet()
        val trashedItems = mutableListOf<MediaItem>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val filesUri = MediaStore.Files.getContentUri("external")
            val queryArgs = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
                putString(
                    ContentResolver.QUERY_ARG_SQL_SELECTION,
                    "(${MediaStore.Files.FileColumns.MEDIA_TYPE} = ? OR ${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?)",
                )
                putStringArray(
                    ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                    arrayOf(
                        MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
                        MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
                    ),
                )
                putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, sortClause(MediaSortOrder.DATE_DESC))
            }
            resolver.query(filesUri, baseProjection(), queryArgs, null)?.use { c ->
                while (c.moveToNext()) {
                    trashedItems += cursorToMediaItem(c, favIds)
                }
            }
        }

        val existingRecords = trashDao.getAll().associateBy { it.mediaId }
        val activeIds = trashedItems.map { it.id }.toSet()
        // Clean stale Room records that are no longer in MediaStore trash
        val staleIds = existingRecords.keys.filter { it !in activeIds }
        if (staleIds.isNotEmpty()) {
            trashDao.deleteByIds(staleIds)
        }

        trashedItems.map { item ->
            val record = existingRecords[item.id] ?: run {
                val trashedAt = now
                val expiresAt = trashedAt + TimeUnit.DAYS.toMillis(TRASH_RETENTION_DAYS)
                TrashRecordEntity(
                    mediaId = item.id,
                    uriString = item.uri.toString(),
                    displayName = item.displayName,
                    trashedAtMs = trashedAt,
                    expiresAtMs = expiresAt,
                    sizeBytes = item.sizeBytes,
                    isVideo = item.isVideo,
                ).also { trashDao.upsert(it) }
            }
            val remainingMs = (record.expiresAtMs - now).coerceAtLeast(0L)
            val daysRemaining = TimeUnit.MILLISECONDS.toDays(remainingMs).toInt()
                .coerceIn(0, TRASH_RETENTION_DAYS.toInt())
            TrashedMediaItem(
                media = item,
                trashedAtMs = record.trashedAtMs,
                expiresAtMs = record.expiresAtMs,
                daysRemaining = if (remainingMs > 0 && daysRemaining == 0) 1 else daysRemaining,
                isExpired = now >= record.expiresAtMs,
            )
        }
    }

    suspend fun readExifInfo(item: MediaItem): MediaExifInfo = withContext(Dispatchers.IO) {
        val dateStr = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.getDefault())
            .format(Date(item.effectiveTimestampMs))
        val resolution = if (item.width > 0 && item.height > 0) "${item.width} × ${item.height}" else "—"
        val sizeStr = Formatter.formatFileSize(context, item.sizeBytes)
        val durationStr = if (item.isVideo && item.durationMs > 0) formatDuration(item.durationMs) else null

        var cameraModel: String? = null
        var exposureDetails: String? = null
        var locationStr: String? = null

        if (!item.isVideo) {
            runCatching {
                resolver.openInputStream(item.uri)?.use { stream ->
                    val exif = ExifInterface(stream)
                    val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
                    val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
                    cameraModel = listOf(make, model).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { null }

                    val aperture = exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { "f/$it" }
                    val shutter = exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.toDoubleOrNull()?.let { sec ->
                        if (sec > 0 && sec < 1) "1/${(1.0 / sec).toInt()}s" else "${sec}s"
                    }
                    val iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.let { "ISO $it" }
                    val focal = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, -1.0)
                        .takeIf { it > 0 }?.let { "${it.toInt()}mm" }
                    exposureDetails = listOfNotNull(focal, aperture, shutter, iso)
                        .joinToString(" • ").ifEmpty { null }

                    val latLong = exif.latLong
                    if (latLong != null) {
                        locationStr = String.format(Locale.US, "%.5f, %.5f", latLong[0], latLong[1])
                    }
                }
            }
        }

        val displayPath = if (item.relativePath.isNotBlank()) {
            "${item.relativePath}${item.displayName}"
        } else {
            item.displayName
        }

        MediaExifInfo(
            fileName = item.displayName,
            path = displayPath,
            dateFormatted = dateStr,
            resolution = resolution,
            sizeFormatted = sizeStr,
            durationFormatted = durationStr,
            cameraModel = cameraModel,
            exposureDetails = exposureDetails,
            location = locationStr,
        )
    }

    suspend fun saveEditedBitmapAsCopy(
        sourceUri: Uri?,
        bitmap: Bitmap,
        displayNamePrefix: String = "IMG_EDIT",
        asPng: Boolean = false,
    ): Uri? = withContext(Dispatchers.IO) {
        val ext = if (asPng) "png" else "jpg"
        val mime = if (asPng) "image/png" else "image/jpeg"
        val fileName = "${displayNamePrefix}_${System.currentTimeMillis()}.$ext"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Gallery")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val outUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext null

        val success = runCatching {
            val bytes = encodeBitmapBytes(bitmap, asPng)
            resolver.openOutputStream(outUri)?.use { it.write(bytes) }
            if (!asPng && sourceUri != null) {
                copyExifMetadata(sourceUri, outUri, bitmap.width, bitmap.height)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                resolver.update(outUri, done, null, null)
            }
            true
        }.getOrDefault(false)

        if (!success) {
            runCatching { resolver.delete(outUri, null, null) }
            return@withContext null
        }

        notifyMediaChanged()
        outUri
    }

    suspend fun replaceOriginalBitmap(
        targetUri: Uri,
        bitmap: Bitmap,
        mimeType: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val isPng = mimeType.contains("png", ignoreCase = true)
        val tempExifSource = if (!isPng) {
            runCatching {
                val baos = ByteArrayOutputStream()
                resolver.openInputStream(targetUri)?.use { it.copyTo(baos) }
                baos.toByteArray()
            }.getOrNull()
        } else {
            null
        }

        val ok = runCatching {
            val bytes = encodeBitmapBytes(bitmap, isPng)
            resolver.openOutputStream(targetUri, "wt")?.use { it.write(bytes) }
            if (!isPng && tempExifSource != null) {
                copyExifFromBytes(tempExifSource, targetUri, bitmap.width, bitmap.height)
            }
            val update = ContentValues().apply {
                put(MediaStore.MediaColumns.SIZE, bytes.size)
                put(MediaStore.MediaColumns.WIDTH, bitmap.width)
                put(MediaStore.MediaColumns.HEIGHT, bitmap.height)
                put(MediaStore.MediaColumns.DATE_MODIFIED, System.currentTimeMillis() / 1000L)
            }
            resolver.update(targetUri, update, null, null)
            true
        }.getOrDefault(false)

        if (ok) notifyMediaChanged()
        ok
    }

    private fun encodeBitmapBytes(bitmap: Bitmap, asPng: Boolean): ByteArray {
        val baos = ByteArrayOutputStream()
        val format = if (asPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        val quality = if (asPng) 100 else 95
        bitmap.compress(format, quality, baos)
        return baos.toByteArray()
    }

    private fun copyExifMetadata(sourceUri: Uri, destUri: Uri, newW: Int, newH: Int) {
        runCatching {
            val srcBytes = resolver.openInputStream(sourceUri)?.use { it.readBytes() } ?: return
            copyExifFromBytes(srcBytes, destUri, newW, newH)
        }
    }

    private fun copyExifFromBytes(srcBytes: ByteArray, destUri: Uri, newW: Int, newH: Int) {
        runCatching {
            val srcExif = ExifInterface(ByteArrayInputStream(srcBytes))
            resolver.openFileDescriptor(destUri, "rw")?.use { pfd ->
                val dstExif = ExifInterface(pfd.fileDescriptor)
                val tags = listOf(
                    ExifInterface.TAG_MAKE,
                    ExifInterface.TAG_MODEL,
                    ExifInterface.TAG_DATETIME,
                    ExifInterface.TAG_DATETIME_ORIGINAL,
                    ExifInterface.TAG_EXPOSURE_TIME,
                    ExifInterface.TAG_F_NUMBER,
                    ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
                    ExifInterface.TAG_FOCAL_LENGTH,
                    ExifInterface.TAG_GPS_LATITUDE,
                    ExifInterface.TAG_GPS_LATITUDE_REF,
                    ExifInterface.TAG_GPS_LONGITUDE,
                    ExifInterface.TAG_GPS_LONGITUDE_REF,
                    ExifInterface.TAG_FLASH,
                    ExifInterface.TAG_WHITE_BALANCE,
                )
                for (tag in tags) {
                    val value = srcExif.getAttribute(tag)
                    if (value != null) {
                        dstExif.setAttribute(tag, value)
                    }
                }
                dstExif.setAttribute(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL.toString(),
                )
                dstExif.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, newW.toString())
                dstExif.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, newH.toString())
                dstExif.saveAttributes()
            }
        }
    }

    companion object {
        fun formatDuration(durationMs: Long): String {
            val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0) {
                String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
            }
        }
    }
}
