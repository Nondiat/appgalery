package com.example.domain.model

import android.net.Uri

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class PhotoGroupMode {
    DAYS,
    MONTHS,
    YEARS,
}

enum class MediaSortOrder {
    DATE_DESC,
    DATE_ASC,
    SIZE_DESC,
    NAME_ASC,
}

data class MediaItem(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val isVideo: Boolean,
    val dateAddedSec: Long,
    val dateModifiedSec: Long,
    val dateTakenMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val bucketId: Long,
    val bucketName: String,
    val relativePath: String,
    val isFavorite: Boolean = false,
    val isTrashed: Boolean = false,
    val dateExpiresSec: Long = 0L,
    val isPrivate: Boolean = false,
) {
    val effectiveTimestampMs: Long
        get() = when {
            dateTakenMs > 0L -> dateTakenMs
            dateModifiedSec > 0L -> dateModifiedSec * 1000L
            else -> dateAddedSec * 1000L
        }
}

enum class AlbumType {
    CAMERA,
    SCREENSHOTS,
    VIDEOS,
    FAVORITES,
    FOLDER,
}

data class AlbumItem(
    val id: String,
    val name: String,
    val coverUri: Uri?,
    val count: Int,
    val type: AlbumType,
    val bucketId: Long? = null,
)

data class MediaExifInfo(
    val fileName: String,
    val path: String,
    val dateFormatted: String,
    val resolution: String,
    val sizeFormatted: String,
    val durationFormatted: String?,
    val cameraModel: String?,
    val exposureDetails: String?,
    val location: String?,
)

data class TrashedMediaItem(
    val media: MediaItem,
    val trashedAtMs: Long,
    val expiresAtMs: Long,
    val daysRemaining: Int,
    val isExpired: Boolean,
)
