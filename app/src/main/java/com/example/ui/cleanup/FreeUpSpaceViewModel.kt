package com.example.ui.cleanup

import android.app.PendingIntent
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.GalleryContainer
import com.example.data.cleanup.CleanupRepository
import com.example.data.mediastore.MediaStoreRepository
import com.example.domain.model.CleanupScanResult
import com.example.domain.model.MediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class CleanupUiState(
    val isScanning: Boolean = true,
    val scanResult: CleanupScanResult? = null,
    val selectedIds: Set<Long> = emptySet(),
)

class FreeUpSpaceViewModel(
    private val cleanupRepo: CleanupRepository,
    private val mediaRepo: MediaStoreRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CleanupUiState())
    val uiState: StateFlow<CleanupUiState> = _uiState.asStateFlow()

    init {
        scan()
    }

    fun scan() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isScanning = true)
            val result = cleanupRepo.scanStorage()
            // Pre-select redundant duplicate copies (keep newest item in each group)
            val preselected = result.duplicateGroups.flatMap { it.items.drop(1) }.map { it.id }.toSet()
            _uiState.value = CleanupUiState(
                isScanning = false,
                scanResult = result,
                selectedIds = preselected,
            )
        }
    }

    fun toggleItem(id: Long) {
        val current = _uiState.value.selectedIds
        _uiState.value = _uiState.value.copy(
            selectedIds = if (id in current) current - id else current + id,
        )
    }

    fun selectedItems(): List<MediaItem> {
        val res = _uiState.value.scanResult ?: return emptyList()
        val ids = _uiState.value.selectedIds
        val map = (res.duplicateGroups.flatMap { it.items } + res.largeVideos + res.screenshots)
            .associateBy { it.id }
        return ids.mapNotNull { map[it] }
    }

    suspend fun requestTrashSelected(): PendingIntent? {
        val items = selectedItems()
        if (items.isEmpty()) return null
        return mediaRepo.createTrashPendingIntent(items, toTrash = true)
    }

    suspend fun onTrashConfirmed() {
        val items = selectedItems()
        mediaRepo.markTrashConfirmed(items, toTrash = true)
        scan()
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val c = GalleryContainer.getInstance(context)
                FreeUpSpaceViewModel(c.cleanupRepository, c.mediaStoreRepository)
            }
        }
    }
}
