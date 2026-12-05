package com.example.ui.trash

import android.app.PendingIntent
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.GalleryContainer
import com.example.data.mediastore.MediaStoreRepository
import com.example.domain.model.TrashedMediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class TrashUiState(
    val items: List<TrashedMediaItem> = emptyList(),
    val selectedIds: Set<Long> = emptySet(),
    val isLoading: Boolean = true,
) {
    val expiredItems: List<TrashedMediaItem>
        get() = items.filter { it.isExpired }
}

class TrashViewModel(
    private val mediaRepo: MediaStoreRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TrashUiState())
    val uiState: StateFlow<TrashUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val trashed = mediaRepo.queryTrashedMedia()
            _uiState.value = _uiState.value.copy(
                items = trashed,
                selectedIds = emptySet(),
                isLoading = false,
            )
        }
    }

    fun toggleSelection(id: Long) {
        val current = _uiState.value.selectedIds
        _uiState.value = _uiState.value.copy(
            selectedIds = if (id in current) current - id else current + id,
        )
    }

    fun clearSelection() {
        _uiState.value = _uiState.value.copy(selectedIds = emptySet())
    }

    suspend fun requestRestore(items: List<TrashedMediaItem>): PendingIntent? {
        return mediaRepo.createTrashPendingIntent(items.map { it.media }, toTrash = false)
    }

    suspend fun onRestoreConfirmed(items: List<TrashedMediaItem>) {
        mediaRepo.markTrashConfirmed(items.map { it.media }, toTrash = false)
        refresh()
    }

    suspend fun requestPermanentDelete(items: List<TrashedMediaItem>): PendingIntent? {
        return mediaRepo.createDeletePendingIntent(items.map { it.media })
    }

    suspend fun onPermanentDeleteConfirmed(items: List<TrashedMediaItem>) {
        mediaRepo.markDeletedConfirmed(items.map { it.media.id })
        refresh()
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                TrashViewModel(GalleryContainer.getInstance(context).mediaStoreRepository)
            }
        }
    }
}
