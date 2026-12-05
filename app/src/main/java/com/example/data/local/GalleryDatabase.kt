package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        FavoriteEntity::class,
        TrashRecordEntity::class,
        ImageLabelEntity::class,
        IndexedMediaEntity::class,
        SearchHistoryEntity::class,
        PrivateItemEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class GalleryDatabase : RoomDatabase() {
    abstract fun favoriteDao(): FavoriteDao
    abstract fun trashDao(): TrashDao
    abstract fun searchIndexDao(): SearchIndexDao
    abstract fun privateItemDao(): PrivateItemDao

    companion object {
        @Volatile
        private var instance: GalleryDatabase? = null

        fun getInstance(context: Context): GalleryDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    GalleryDatabase::class.java,
                    "gallery_database",
                ).build().also { instance = it }
            }
        }
    }
}
