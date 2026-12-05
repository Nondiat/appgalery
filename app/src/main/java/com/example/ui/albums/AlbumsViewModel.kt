package com.example.ui.albums

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.GalleryContainer
import com.example.data.mediastore.MediaStoreRepository
import com.example.domain.model.AlbumItem
import com.example.domain.model.AlbumType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AlbumsUiState(
    val smartAlbums: List<AlbumItem> = emptyList(),
    val deviceFolders: List<AlbumItem> = emptyList(),
    val trashedCount: Int = 0,
    val isLoading: Boolean = true,
)

class AlbumsViewModel(
    private val mediaRepo: MediaStoreRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AlbumsUiState())
    val uiState: StateFlow<AlbumsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            mediaRepo.mediaChangeTick.collect {
                loadAlbums()
            }
        }
    }

    fun loadAlbums() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val allAlbums = mediaRepo.getAlbums()
            val smart = allAlbums.filter { it.type != AlbumType.FOLDER }
            val folders = allAlbums.filter { it.type == AlbumType.FOLDER }
            val trashedCount = runCatching { mediaRepo.queryTrashedMedia().size }.getOrDefault(0)
            _uiState.value = AlbumsUiState(
                smartAlbums = smart,
                deviceFolders = folders,
                trashedCount = trashedCount,
                isLoading = false,
            )
        }
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                AlbumsViewModel(GalleryContainer.getInstance(context).mediaStoreRepository)
            }
        }
    }
}
