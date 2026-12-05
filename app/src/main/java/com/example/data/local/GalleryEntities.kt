package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val mediaId: Long,
    val uriString: String,
    val addedAtMs: Long,
)

@Entity(tableName = "trash_records")
data class TrashRecordEntity(
    @PrimaryKey val mediaId: Long,
    val uriString: String,
    val displayName: String,
    val trashedAtMs: Long,
    val expiresAtMs: Long,
    val sizeBytes: Long,
    val isVideo: Boolean,
)

@Entity(
    tableName = "image_labels",
    indices = [Index(value = ["label"]), Index(value = ["mediaId"])],
)
data class ImageLabelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mediaId: Long,
    val uriString: String,
    val label: String,
    val confidence: Float,
    val indexedAtMs: Long,
)

@Entity(tableName = "indexed_media")
data class IndexedMediaEntity(
    @PrimaryKey val mediaId: Long,
    val dateModifiedSec: Long,
    val indexedAtMs: Long,
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val timestampMs: Long,
)

@Entity(tableName = "private_items")
data class PrivateItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val encryptedFileName: String,
    val originalName: String,
    val mimeType: String,
    val isVideo: Boolean,
    val createdAtMs: Long,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
)
