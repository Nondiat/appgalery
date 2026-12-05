package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FavoriteDao {
    @Query("SELECT mediaId FROM favorites")
    fun observeFavoriteIds(): Flow<List<Long>>

    @Query("SELECT mediaId FROM favorites")
    suspend fun getFavoriteIds(): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE mediaId = :mediaId")
    suspend fun deleteById(mediaId: Long)
}

@Dao
interface TrashDao {
    @Query("SELECT * FROM trash_records ORDER BY trashedAtMs DESC")
    fun observeAll(): Flow<List<TrashRecordEntity>>

    @Query("SELECT * FROM trash_records")
    suspend fun getAll(): List<TrashRecordEntity>

    @Query("SELECT * FROM trash_records WHERE mediaId = :mediaId LIMIT 1")
    suspend fun getById(mediaId: Long): TrashRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: TrashRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(records: List<TrashRecordEntity>)

    @Query("DELETE FROM trash_records WHERE mediaId = :mediaId")
    suspend fun deleteById(mediaId: Long)

    @Query("DELETE FROM trash_records WHERE mediaId IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)
}

@Dao
interface SearchIndexDao {
    @Query("SELECT COUNT(*) FROM indexed_media")
    fun observeIndexedCount(): Flow<Int>

    @Query("SELECT mediaId, dateModifiedSec FROM indexed_media")
    suspend fun getAllIndexedMeta(): List<IndexedMetaProjection>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIndexedMedia(entity: IndexedMediaEntity)

    @Query("DELETE FROM image_labels WHERE mediaId = :mediaId")
    suspend fun deleteLabelsForMedia(mediaId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLabels(labels: List<ImageLabelEntity>)

    @Query(
        """
        SELECT DISTINCT mediaId FROM image_labels
        WHERE LOWER(label) LIKE '%' || LOWER(:query) || '%'
        ORDER BY confidence DESC
        """,
    )
    suspend fun searchMediaIdsByLabel(query: String): List<Long>

    @Query(
        """
        SELECT label FROM image_labels
        GROUP BY label
        ORDER BY COUNT(*) DESC
        LIMIT :limit
        """,
    )
    fun observeTopLabels(limit: Int = 15): Flow<List<String>>

    @Query("SELECT * FROM search_history ORDER BY timestampMs DESC LIMIT 10")
    fun observeSearchHistory(): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearchHistory(entry: SearchHistoryEntity)

    @Query("DELETE FROM image_labels")
    suspend fun clearAllLabels()

    @Query("DELETE FROM indexed_media")
    suspend fun clearAllIndexedMedia()
}

data class IndexedMetaProjection(
    val mediaId: Long,
    val dateModifiedSec: Long,
)

@Dao
interface PrivateItemDao {
    @Query("SELECT * FROM private_items ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<PrivateItemEntity>>

    @Query("SELECT * FROM private_items ORDER BY createdAtMs DESC")
    suspend fun getAll(): List<PrivateItemEntity>

    @Query("SELECT * FROM private_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): PrivateItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: PrivateItemEntity): Long

    @Query("DELETE FROM private_items WHERE id = :id")
    suspend fun deleteById(id: Long)
}
