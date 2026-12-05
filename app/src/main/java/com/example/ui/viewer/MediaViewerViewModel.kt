package com.example.ui.viewer

import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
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
import com.example.data.datastore.GallerySettings
import com.example.data.datastore.SettingsRepository
import com.example.data.local.SearchIndexDao
import com.example.data.mediastore.MediaStoreRepository
import com.example.data.ml.SmartFeaturesRepository
import com.example.data.privatevault.PrivateVaultRepository
import com.example.domain.model.AlbumType
import com.example.domain.model.CutoutBackgroundMode
import com.example.domain.model.MediaExifInfo
import com.example.domain.model.MediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface OcrUiState {
    data object Idle : OcrUiState
    data object Loading : OcrUiState
    data class Result(val text: String, val fromCloud: Boolean) : OcrUiState
    data class Error(val message: String) : OcrUiState
}

sealed interface CutoutUiState {
    data object Idle : CutoutUiState
    data object Loading : CutoutUiState
    data class Ready(
        val original: Bitmap,
        val foreground: Bitmap,
        val mode: CutoutBackgroundMode = CutoutBackgroundMode.TRANSPARENT,
        val bgColorArgb: Int = 0xFFFFFFFF.toInt(),
    ) : CutoutUiState
    data class Error(val message: String) : CutoutUiState
}

class MediaViewerViewModel(
    private val context: Context,
    private val mediaRepo: MediaStoreRepository,
    private val settingsRepo: SettingsRepository,
    private val smartRepo: SmartFeaturesRepository,
    private val geminiRepo: GeminiImageRepository,
    private val privateVaultRepo: PrivateVaultRepository,
    private val searchIndexDao: SearchIndexDao,
    private val initialMediaId: Long,
    private val albumType: AlbumType?,
    private val bucketId: Long?,
    private val searchQuery: String?,
) : ViewModel() {

    private val _items = MutableStateFlow<List<MediaItem>>(emptyList())
    val items: StateFlow<List<MediaItem>> = _items.asStateFlow()

    private val _initialIndex = MutableStateFlow(0)
    val initialIndex: StateFlow<Int> = _initialIndex.asStateFlow()

    private val _exifInfo = MutableStateFlow<MediaExifInfo?>(null)
    val exifInfo: StateFlow<MediaExifInfo?> = _exifInfo.asStateFlow()

    private val _ocrState = MutableStateFlow<OcrUiState>(OcrUiState.Idle)
    val ocrState: StateFlow<OcrUiState> = _ocrState.asStateFlow()

    private val _cutoutState = MutableStateFlow<CutoutUiState>(CutoutUiState.Idle)
    val cutoutState: StateFlow<CutoutUiState> = _cutoutState.asStateFlow()

    val settings: StateFlow<GallerySettings> = settingsRepo.settings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        GallerySettings(),
    )

    init {
        loadItems()
    }

    fun loadItems() {
        viewModelScope.launch {
            val currentSettings = settings.value
            val list = if (!searchQuery.isNullOrBlank()) {
                val translated = smartRepo.translateRussianToEnglish(searchQuery)
                val labelIds = (searchIndexDao.searchMediaIdsByLabel(searchQuery) +
                    searchIndexDao.searchMediaIdsByLabel(translated)).toSet()
                val all = mediaRepo.queryMediaList(currentSettings.mediaSortOrder)
                all.filter {
                    it.id in labelIds || it.displayName.contains(searchQuery, ignoreCase = true)
                }
            } else {
                mediaRepo.queryMediaList(
                    sortOrder = currentSettings.mediaSortOrder,
                    albumType = albumType,
                    bucketId = bucketId,
                )
            }
            _items.value = list
            val idx = list.indexOfFirst { it.id == initialMediaId }.coerceAtLeast(0)
            _initialIndex.value = idx
        }
    }

    fun loadExif(item: MediaItem) {
        viewModelScope.launch {
            _exifInfo.value = mediaRepo.readExifInfo(item)
        }
    }

    suspend fun toggleFavorite(item: MediaItem): PendingIntent? {
        val pi = mediaRepo.toggleFavorite(listOf(item), !item.isFavorite)
        if (pi == null) {
            loadItems()
        }
        return pi
    }

    fun onMediaMutated() {
        mediaRepo.notifyMediaChanged()
        loadItems()
    }

    suspend fun requestTrash(item: MediaItem): PendingIntent? {
        return mediaRepo.createTrashPendingIntent(listOf(item), toTrash = true)
    }

    suspend fun onTrashConfirmed(item: MediaItem) {
        mediaRepo.markTrashConfirmed(listOf(item), toTrash = true)
        loadItems()
    }

    suspend fun moveToPrivate(item: MediaItem): PendingIntent? {
        val saved = privateVaultRepo.importFromMediaStore(item) ?: return null
        return mediaRepo.createDeletePendingIntent(listOf(item))
    }

    fun runOfflineOcr(item: MediaItem) {
        viewModelScope.launch {
            _ocrState.value = OcrUiState.Loading
            val bmp = ThumbnailLoader.loadFullBitmap(context, item.uri, 1600)
            if (bmp == null) {
                _ocrState.value = OcrUiState.Error(context.getString(R.string.ocr_no_text))
                return@launch
            }
            try {
                val text = smartRepo.recognizeLatinText(bmp)
                _ocrState.value = OcrUiState.Result(text = text, fromCloud = false)
            } catch (e: Exception) {
                _ocrState.value = OcrUiState.Error(e.localizedMessage ?: context.getString(R.string.ocr_no_text))
            } finally {
                bmp.recycle()
            }
        }
    }

    fun runCloudCyrillicOcr(item: MediaItem) {
        viewModelScope.launch {
            _ocrState.value = OcrUiState.Loading
            val bmp = ThumbnailLoader.loadFullBitmap(context, item.uri, 1600)
            if (bmp == null) {
                _ocrState.value = OcrUiState.Error(context.getString(R.string.ocr_no_text))
                return@launch
            }
            try {
                val s = settings.value
                when (
                    val res = geminiRepo.recognizeCyrillicText(
                        bitmap = bmp,
                        isPrivate = item.isPrivate,
                        cloudEnabled = s.cloudAiEnabled,
                        consentAccepted = s.cloudAiConsentAccepted,
                    )
                ) {
                    is CloudAiResult.Success -> {
                        _ocrState.value = OcrUiState.Result(text = res.data, fromCloud = true)
                    }
                    is CloudAiResult.Error -> {
                        _ocrState.value = OcrUiState.Error(res.message)
                    }
                }
            } finally {
                bmp.recycle()
            }
        }
    }

    fun clearOcr() {
        _ocrState.value = OcrUiState.Idle
    }

    fun runCutout(item: MediaItem) {
        viewModelScope.launch {
            _cutoutState.value = CutoutUiState.Loading
            val orig = ThumbnailLoader.loadFullBitmap(context, item.uri, 1440)
            if (orig == null) {
                _cutoutState.value = CutoutUiState.Error(context.getString(R.string.cutout_failed, "Bitmap decode"))
                return@launch
            }
            try {
                val fg = smartRepo.segmentForeground(orig)
                if (fg != null) {
                    _cutoutState.value = CutoutUiState.Ready(original = orig, foreground = fg)
                } else {
                    orig.recycle()
                    _cutoutState.value = CutoutUiState.Error(context.getString(R.string.cutout_failed, "Empty mask"))
                }
            } catch (e: Exception) {
                orig.recycle()
                _cutoutState.value = CutoutUiState.Error(
                    context.getString(R.string.cutout_failed, e.localizedMessage ?: "ML Kit error"),
                )
            }
        }
    }

    fun updateCutoutBackground(mode: CutoutBackgroundMode, colorArgb: Int? = null) {
        val current = _cutoutState.value as? CutoutUiState.Ready ?: return
        _cutoutState.value = current.copy(
            mode = mode,
            bgColorArgb = colorArgb ?: current.bgColorArgb,
        )
    }

    suspend fun saveCutoutResult(sourceItem: MediaItem): Boolean {
        val state = _cutoutState.value as? CutoutUiState.Ready ?: return false
        val composited = smartRepo.compositeCutout(
            original = state.original,
            foreground = state.foreground,
            mode = state.mode,
            backgroundColorArgb = state.bgColorArgb,
        )
        val asPng = state.mode == CutoutBackgroundMode.TRANSPARENT
        val savedUri = mediaRepo.saveEditedBitmapAsCopy(
            sourceUri = sourceItem.uri,
            bitmap = composited,
            displayNamePrefix = "CUTOUT",
            asPng = asPng,
        )
        composited.recycle()
        return savedUri != null
    }

    fun clearCutout() {
        val current = _cutoutState.value
        if (current is CutoutUiState.Ready) {
            current.original.recycle()
            current.foreground.recycle()
        }
        _cutoutState.value = CutoutUiState.Idle
    }

    fun acceptCloudConsent() {
        viewModelScope.launch {
            settingsRepo.setCloudAiConsentAccepted(true)
            settingsRepo.setCloudAiEnabled(true)
        }
    }

    companion object {
        fun provideFactory(
            context: Context,
            initialMediaId: Long,
            albumType: AlbumType?,
            bucketId: Long?,
            searchQuery: String?,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val c = GalleryContainer.getInstance(context)
                MediaViewerViewModel(
                    context = context.applicationContext,
                    mediaRepo = c.mediaStoreRepository,
                    settingsRepo = c.settingsRepository,
                    smartRepo = c.smartFeaturesRepository,
                    geminiRepo = c.geminiImageRepository,
                    privateVaultRepo = c.privateVaultRepository,
                    searchIndexDao = c.database.searchIndexDao(),
                    initialMediaId = initialMediaId,
                    albumType = albumType,
                    bucketId = bucketId,
                    searchQuery = searchQuery,
                )
            }
        }
    }
}
