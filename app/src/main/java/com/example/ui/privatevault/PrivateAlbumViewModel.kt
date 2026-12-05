package com.example.ui.privatevault

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.GalleryContainer
import com.example.data.datastore.SettingsRepository
import com.example.data.mediastore.MediaStoreRepository
import com.example.data.privatevault.PrivateVaultRepository
import com.example.domain.model.PrivateMediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class PrivateAlbumViewModel(
    private val privateRepo: PrivateVaultRepository,
    private val mediaRepo: MediaStoreRepository,
    private val settingsRepo: SettingsRepository,
) : ViewModel() {

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    val items: StateFlow<List<PrivateMediaItem>> = privateRepo.observeItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings = settingsRepo.settings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        com.example.data.datastore.GallerySettings(),
    )

    fun setUnlocked(unlocked: Boolean) {
        _isUnlocked.value = unlocked
    }

    fun acknowledgeUninstallWarning() {
        viewModelScope.launch {
            settingsRepo.setPrivateAlbumWarned(true)
        }
    }

    suspend fun loadThumbnail(item: PrivateMediaItem): Bitmap? =
        privateRepo.decryptThumbnail(item)

    suspend fun loadFullBitmap(item: PrivateMediaItem): Bitmap? =
        privateRepo.decryptBitmap(item)

    suspend fun prepareVideoTempFile(item: PrivateMediaItem): File? =
        privateRepo.decryptToTempFile(item)

    suspend fun restoreToGallery(item: PrivateMediaItem): Boolean {
        val uri = privateRepo.restoreToGallery(item)
        if (uri != null) {
            mediaRepo.notifyMediaChanged()
            return true
        }
        return false
    }

    fun deletePermanently(item: PrivateMediaItem) {
        viewModelScope.launch {
            privateRepo.deletePrivateItem(item)
        }
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val c = GalleryContainer.getInstance(context)
                PrivateAlbumViewModel(
                    privateRepo = c.privateVaultRepository,
                    mediaRepo = c.mediaStoreRepository,
                    settingsRepo = c.settingsRepository,
                )
            }
        }
    }
}
