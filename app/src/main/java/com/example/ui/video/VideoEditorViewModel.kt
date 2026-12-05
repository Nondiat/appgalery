package com.example.ui.video

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.GalleryContainer
import com.example.data.mediastore.MediaStoreRepository
import com.example.data.video.VideoEditorRepository
import com.example.data.video.VideoExportEvent
import com.example.domain.model.MediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class VideoEditorUiState(
    val mediaItem: MediaItem? = null,
    val durationMs: Long = 0L,
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    val muteAudio: Boolean = false,
    val volume: Float = 1f,
    val isExporting: Boolean = false,
    val exportProgress: Int = 0,
    val exportError: String? = null,
    val exportDone: Boolean = false,
)

class VideoEditorViewModel(
    private val mediaRepo: MediaStoreRepository,
    private val videoEditorRepo: VideoEditorRepository,
    private val mediaId: Long,
) : ViewModel() {

    private val _uiState = MutableStateFlow(VideoEditorUiState())
    val uiState: StateFlow<VideoEditorUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val item = mediaRepo.getMediaById(mediaId)
            val dur = item?.durationMs?.coerceAtLeast(1000L) ?: 1000L
            _uiState.value = VideoEditorUiState(
                mediaItem = item,
                durationMs = dur,
                startMs = 0L,
                endMs = dur,
            )
        }
    }

    fun updateDurationIfKnown(durMs: Long) {
        if (durMs > 0 && _uiState.value.durationMs != durMs) {
            _uiState.value = _uiState.value.copy(
                durationMs = durMs,
                endMs = durMs,
            )
        }
    }

    fun setTrimRange(startMs: Long, endMs: Long) {
        _uiState.value = _uiState.value.copy(
            startMs = startMs.coerceAtLeast(0L),
            endMs = endMs.coerceAtLeast(startMs + 500L),
        )
    }

    fun setMute(mute: Boolean) {
        _uiState.value = _uiState.value.copy(muteAudio = mute)
    }

    fun setVolume(volume: Float) {
        _uiState.value = _uiState.value.copy(volume = volume.coerceIn(0f, 2f))
    }

    fun exportVideo() {
        val item = _uiState.value.mediaItem ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isExporting = true,
                exportProgress = 0,
                exportError = null,
                exportDone = false,
            )
            videoEditorRepo.exportEditedVideo(
                sourceUri = item.uri,
                startMs = _uiState.value.startMs,
                endMs = _uiState.value.endMs,
                muteAudio = _uiState.value.muteAudio,
                volumeGain = _uiState.value.volume,
            ).collect { event ->
                when (event) {
                    is VideoExportEvent.Progress -> {
                        _uiState.value = _uiState.value.copy(exportProgress = event.percent)
                    }
                    is VideoExportEvent.Completed -> {
                        _uiState.value = _uiState.value.copy(
                            isExporting = false,
                            exportProgress = 100,
                            exportDone = true,
                        )
                    }
                    is VideoExportEvent.Error -> {
                        _uiState.value = _uiState.value.copy(
                            isExporting = false,
                            exportError = event.message,
                        )
                    }
                }
            }
        }
    }

    companion object {
        fun provideFactory(context: Context, mediaId: Long): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val c = GalleryContainer.getInstance(context)
                VideoEditorViewModel(c.mediaStoreRepository, c.videoEditorRepository, mediaId)
            }
        }
    }
}
