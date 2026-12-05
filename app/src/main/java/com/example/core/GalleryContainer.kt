package com.example.core

import android.content.Context
import com.example.data.ai.GeminiImageRepository
import com.example.data.cleanup.CleanupRepository
import com.example.data.datastore.SettingsRepository
import com.example.data.local.GalleryDatabase
import com.example.data.mediastore.MediaStoreRepository
import com.example.data.ml.SmartFeaturesRepository
import com.example.data.privatevault.PrivateVaultRepository
import com.example.data.video.VideoEditorRepository

class GalleryContainer private constructor(context: Context) {
    private val appContext = context.applicationContext

    val database: GalleryDatabase by lazy { GalleryDatabase.getInstance(appContext) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext) }
    val mediaStoreRepository: MediaStoreRepository by lazy {
        MediaStoreRepository(
            context = appContext,
            favoriteDao = database.favoriteDao(),
            trashDao = database.trashDao(),
        )
    }
    val smartFeaturesRepository: SmartFeaturesRepository by lazy { SmartFeaturesRepository(appContext) }
    val geminiImageRepository: GeminiImageRepository by lazy { GeminiImageRepository(appContext) }
    val privateVaultRepository: PrivateVaultRepository by lazy {
        PrivateVaultRepository(appContext, database.privateItemDao())
    }
    val cleanupRepository: CleanupRepository by lazy {
        CleanupRepository(appContext, mediaStoreRepository)
    }
    val videoEditorRepository: VideoEditorRepository by lazy {
        VideoEditorRepository(appContext, mediaStoreRepository)
    }

    companion object {
        @Volatile
        private var instance: GalleryContainer? = null

        fun getInstance(context: Context): GalleryContainer {
            return instance ?: synchronized(this) {
                instance ?: GalleryContainer(context).also { instance = it }
            }
        }
    }
}
