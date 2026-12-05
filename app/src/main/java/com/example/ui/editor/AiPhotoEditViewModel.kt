package com.example.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.core.GalleryContainer
import com.example.core.ThumbnailLoader
import com.example.data.ai.CloudAiResult
import com.example.data.ai.GeminiImageRepository
import com.example.data.datastore.SettingsRepository
import com.example.data.mediastore.MediaStoreRepository
import com.example.domain.model.ExpandAspectRatio
import com.example.domain.model.ExpandSides
import com.example.domain.model.MediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.min

enum class AiEditMode {
    ERASER,
    EXPAND,
}

data class AiStroke(
    val points: List<Offset>,
    val widthFraction: Float,
)

data class AiPhotoEditUiState(
    val mediaItem: MediaItem? = null,
    val originalBitmap: Bitmap? = null,
    val resultBitmap: Bitmap? = null,
    val isLoadingImage: Boolean = true,
    val isProcessing: Boolean = false,
    val errorMessage: String? = null,
    val strokes: List<AiStroke> = emptyList(),
    val targetAspect: ExpandAspectRatio = ExpandAspectRatio.RATIO_16_9,
    val expandSides: ExpandSides = ExpandSides.ALL,
)

class AiPhotoEditViewModel(
    private val context: Context,
    private val mediaRepo: MediaStoreRepository,
    private val geminiRepo: GeminiImageRepository,
    private val settingsRepo: SettingsRepository,
    private val mediaId: Long,
    val mode: AiEditMode,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AiPhotoEditUiState())
    val uiState: StateFlow<AiPhotoEditUiState> = _uiState.asStateFlow()

    val settings = settingsRepo.settings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        com.example.data.datastore.GallerySettings(),
    )

    init {
        loadPhoto()
    }

    private fun loadPhoto() {
        viewModelScope.launch {
            val item = mediaRepo.getMediaById(mediaId)
            val bmp = item?.let { ThumbnailLoader.loadFullBitmap(context, it.uri, maxDimension = 1536) }
            _uiState.value = _uiState.value.copy(
                mediaItem = item,
                originalBitmap = bmp,
                isLoadingImage = false,
            )
        }
    }

    fun addMaskStroke(points: List<Offset>, widthFraction: Float) {
        if (points.isEmpty()) return
        _uiState.value = _uiState.value.copy(
            strokes = _uiState.value.strokes + AiStroke(points, widthFraction),
            errorMessage = null,
        )
    }

    fun clearMask() {
        _uiState.value = _uiState.value.copy(strokes = emptyList(), errorMessage = null)
    }

    fun setAspectRatio(aspect: ExpandAspectRatio) {
        _uiState.value = _uiState.value.copy(targetAspect = aspect, errorMessage = null)
    }

    fun setExpandSides(sides: ExpandSides) {
        _uiState.value = _uiState.value.copy(expandSides = sides, errorMessage = null)
    }

    fun acceptConsent() {
        viewModelScope.launch {
            settingsRepo.setCloudAiConsentAccepted(true)
            settingsRepo.setCloudAiEnabled(true)
        }
    }

    fun runProcessing() {
        val item = _uiState.value.mediaItem ?: return
        val orig = _uiState.value.originalBitmap ?: return
        val s = settings.value

        if (item.isPrivate) {
            _uiState.value = _uiState.value.copy(
                errorMessage = context.getString(R.string.cloud_private_blocked),
            )
            return
        }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isProcessing = true, errorMessage = null)
            val result = when (mode) {
                AiEditMode.ERASER -> {
                    val maskBitmap = buildMaskBitmap(orig.width, orig.height, _uiState.value.strokes)
                    try {
                        geminiRepo.eraseMaskedObject(
                            original = orig,
                            maskOverlay = maskBitmap,
                            isPrivate = item.isPrivate,
                            cloudEnabled = s.cloudAiEnabled,
                            consentAccepted = s.cloudAiConsentAccepted,
                        )
                    } finally {
                        maskBitmap.recycle()
                    }
                }
                AiEditMode.EXPAND -> {
                    geminiRepo.expandFrame(
                        original = orig,
                        targetAspect = _uiState.value.targetAspect,
                        sides = _uiState.value.expandSides,
                        isPrivate = item.isPrivate,
                        cloudEnabled = s.cloudAiEnabled,
                        consentAccepted = s.cloudAiConsentAccepted,
                    )
                }
            }

            when (result) {
                is CloudAiResult.Success -> {
                    _uiState.value.resultBitmap?.recycle()
                    _uiState.value = _uiState.value.copy(
                        isProcessing = false,
                        resultBitmap = result.data,
                        errorMessage = null,
                    )
                }
                is CloudAiResult.Error -> {
                    _uiState.value = _uiState.value.copy(
                        isProcessing = false,
                        errorMessage = result.message,
                    )
                }
            }
        }
    }

    fun discardResult() {
        _uiState.value.resultBitmap?.recycle()
        _uiState.value = _uiState.value.copy(resultBitmap = null, errorMessage = null)
    }

    suspend fun applyAndSave(): Boolean {
        val item = _uiState.value.mediaItem ?: return false
        val result = _uiState.value.resultBitmap ?: return false
        val saved = mediaRepo.saveEditedBitmapAsCopy(
            sourceUri = item.uri,
            bitmap = result,
            displayNamePrefix = if (mode == AiEditMode.ERASER) "AI_ERASE" else "AI_EXPAND",
        )
        return saved != null
    }

    private fun buildMaskBitmap(w: Int, h: Int, strokes: List<AiStroke>): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val minSide = min(w, h).toFloat()
        strokes.forEach { stroke ->
            if (stroke.points.isEmpty()) return@forEach
            val path = Path()
            stroke.points.forEachIndexed { i, pt ->
                val px = pt.x * w
                val py = pt.y * h
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = Color.argb(210, 255, 45, 45)
                strokeWidth = (stroke.widthFraction * minSide).coerceAtLeast(10f)
            }
            canvas.drawPath(path, paint)
        }
        return out
    }

    override fun onCleared() {
        super.onCleared()
        _uiState.value.originalBitmap?.recycle()
        _uiState.value.resultBitmap?.recycle()
    }

    companion object {
        fun provideFactory(
            context: Context,
            mediaId: Long,
            mode: AiEditMode,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val c = GalleryContainer.getInstance(context)
                AiPhotoEditViewModel(
                    context = context.applicationContext,
                    mediaRepo = c.mediaStoreRepository,
                    geminiRepo = c.geminiImageRepository,
                    settingsRepo = c.settingsRepository,
                    mediaId = mediaId,
                    mode = mode,
                )
            }
        }
    }
}
