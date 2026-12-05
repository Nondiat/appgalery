package com.example.ui.editor

import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.GalleryContainer
import com.example.core.ThumbnailLoader
import com.example.data.mediastore.MediaStoreRepository
import com.example.data.mediastore.PhotoBitmapProcessor
import com.example.domain.model.CropAspect
import com.example.domain.model.EditFilterPreset
import com.example.domain.model.MarkupStroke
import com.example.domain.model.MarkupTool
import com.example.domain.model.MediaItem
import com.example.domain.model.NormalizedCropRect
import com.example.domain.model.PhotoEditState
import com.example.domain.model.TextOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PhotoEditorUiState(
    val mediaItem: MediaItem? = null,
    val sourceBitmap: Bitmap? = null,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val editState: PhotoEditState = PhotoEditState(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
)

class PhotoEditorViewModel(
    private val context: Context,
    private val mediaRepo: MediaStoreRepository,
    private val mediaId: Long,
) : ViewModel() {

    private val history = mutableListOf(PhotoEditState())
    private var historyIndex = 0

    private val _uiState = MutableStateFlow(PhotoEditorUiState())
    val uiState: StateFlow<PhotoEditorUiState> = _uiState.asStateFlow()

    init {
        loadPhoto()
    }

    private fun loadPhoto() {
        viewModelScope.launch {
            val item = mediaRepo.getMediaById(mediaId)
            val bitmap = item?.let { ThumbnailLoader.loadFullBitmap(context, it.uri, maxDimension = 1800) }
            _uiState.value = _uiState.value.copy(
                mediaItem = item,
                sourceBitmap = bitmap,
                isLoading = false,
            )
        }
    }

    private fun commitState(newState: PhotoEditState) {
        if (historyIndex < history.lastIndex) {
            history.subList(historyIndex + 1, history.size).clear()
        }
        history.add(newState)
        historyIndex = history.lastIndex
        _uiState.value = _uiState.value.copy(
            editState = newState,
            canUndo = historyIndex > 0,
            canRedo = false,
        )
    }

    fun previewState(newState: PhotoEditState) {
        _uiState.value = _uiState.value.copy(editState = newState)
    }

    fun commitPreview() {
        val current = _uiState.value.editState
        if (current != history[historyIndex]) {
            commitState(current)
        }
    }

    fun undo() {
        if (historyIndex > 0) {
            historyIndex--
            _uiState.value = _uiState.value.copy(
                editState = history[historyIndex],
                canUndo = historyIndex > 0,
                canRedo = historyIndex < history.lastIndex,
            )
        }
    }

    fun redo() {
        if (historyIndex < history.lastIndex) {
            historyIndex++
            _uiState.value = _uiState.value.copy(
                editState = history[historyIndex],
                canUndo = historyIndex > 0,
                canRedo = historyIndex < history.lastIndex,
            )
        }
    }

    fun resetAll() {
        commitState(PhotoEditState())
    }

    fun setCropAspect(aspect: CropAspect) {
        val bmp = _uiState.value.sourceBitmap ?: return
        val current = _uiState.value.editState
        val swapped = current.rotationDegrees % 180 != 0
        val imgW = (if (swapped) bmp.height else bmp.width).toFloat()
        val imgH = (if (swapped) bmp.width else bmp.height).toFloat()
        val imgRatio = imgW / imgH

        val rect = if (aspect.ratio == null) {
            NormalizedCropRect(0f, 0f, 1f, 1f)
        } else {
            val target = aspect.ratio
            if (imgRatio > target) {
                val normW = (target / imgRatio).coerceIn(0.1f, 1f)
                val padX = (1f - normW) / 2f
                NormalizedCropRect(padX, 0f, 1f - padX, 1f)
            } else {
                val normH = (imgRatio / target).coerceIn(0.1f, 1f)
                val padY = (1f - normH) / 2f
                NormalizedCropRect(0f, padY, 1f, 1f - padY)
            }
        }
        commitState(current.copy(cropAspect = aspect, cropRect = rect))
    }

    fun updateCropRect(rect: NormalizedCropRect) {
        _uiState.value = _uiState.value.copy(
            editState = _uiState.value.editState.copy(cropRect = rect),
        )
    }

    fun rotate90() {
        val current = _uiState.value.editState
        commitState(current.copy(rotationDegrees = (current.rotationDegrees + 90) % 360))
    }

    fun toggleFlipH() {
        val current = _uiState.value.editState
        commitState(current.copy(flipHorizontal = !current.flipHorizontal))
    }

    fun toggleFlipV() {
        val current = _uiState.value.editState
        commitState(current.copy(flipVertical = !current.flipVertical))
    }

    fun setFilterPreset(preset: EditFilterPreset) {
        commitState(_uiState.value.editState.copy(filterPreset = preset))
    }

    fun addStroke(tool: MarkupTool, colorArgb: Int, widthFraction: Float, points: List<Offset>) {
        if (points.isEmpty()) return
        val current = _uiState.value.editState
        val newStroke = MarkupStroke(
            id = System.nanoTime(),
            tool = tool,
            colorArgb = colorArgb,
            strokeWidthFraction = widthFraction,
            points = points,
        )
        commitState(current.copy(strokes = current.strokes + newStroke))
    }

    fun addTextOverlay(text: String, colorArgb: Int) {
        if (text.isBlank()) return
        val current = _uiState.value.editState
        val overlay = TextOverlay(
            id = System.nanoTime(),
            text = text.trim(),
            colorArgb = colorArgb,
            position = Offset(0.35f, 0.5f),
            scale = 1f,
        )
        commitState(current.copy(textOverlays = current.textOverlays + overlay))
    }

    fun updateTextOverlay(id: Long, position: Offset? = null, scale: Float? = null) {
        val current = _uiState.value.editState
        val updated = current.textOverlays.map {
            if (it.id == id) {
                it.copy(
                    position = position ?: it.position,
                    scale = scale ?: it.scale,
                )
            } else {
                it
            }
        }
        _uiState.value = _uiState.value.copy(editState = current.copy(textOverlays = updated))
    }

    suspend fun saveAsCopy(): Boolean {
        val item = _uiState.value.mediaItem ?: return false
        val src = _uiState.value.sourceBitmap ?: return false
        _uiState.value = _uiState.value.copy(isSaving = true)
        return try {
            val rendered = withContext(Dispatchers.Default) {
                PhotoBitmapProcessor.renderEditedBitmap(src, _uiState.value.editState)
            }
            val uri = mediaRepo.saveEditedBitmapAsCopy(item.uri, rendered)
            if (rendered !== src) rendered.recycle()
            uri != null
        } finally {
            _uiState.value = _uiState.value.copy(isSaving = false)
        }
    }

    suspend fun requestReplaceOriginalWrite(): PendingIntent? {
        val item = _uiState.value.mediaItem ?: return null
        return mediaRepo.createWritePendingIntent(listOf(item.uri))
    }

    suspend fun executeReplaceOriginal(): Boolean {
        val item = _uiState.value.mediaItem ?: return false
        val src = _uiState.value.sourceBitmap ?: return false
        _uiState.value = _uiState.value.copy(isSaving = true)
        return try {
            val rendered = withContext(Dispatchers.Default) {
                PhotoBitmapProcessor.renderEditedBitmap(src, _uiState.value.editState)
            }
            val ok = mediaRepo.replaceOriginalBitmap(item.uri, rendered, item.mimeType)
            if (rendered !== src) rendered.recycle()
            ok
        } finally {
            _uiState.value = _uiState.value.copy(isSaving = false)
        }
    }

    override fun onCleared() {
        super.onCleared()
        _uiState.value.sourceBitmap?.recycle()
    }

    companion object {
        fun provideFactory(context: Context, mediaId: Long): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val c = GalleryContainer.getInstance(context)
                PhotoEditorViewModel(
                    context = context.applicationContext,
                    mediaRepo = c.mediaStoreRepository,
                    mediaId = mediaId,
                )
            }
        }
    }
}
