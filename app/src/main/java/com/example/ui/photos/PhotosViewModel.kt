package com.example.ui.photos

import android.app.PendingIntent
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.R
import com.example.core.GalleryContainer
import com.example.data.datastore.SettingsRepository
import com.example.data.mediastore.MediaPagingSource
import com.example.data.mediastore.MediaStoreRepository
import com.example.data.privatevault.PrivateVaultRepository
import com.example.domain.model.AlbumType
import com.example.domain.model.MediaItem
import com.example.domain.model.MediaSortOrder
import com.example.domain.model.PhotoGroupMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class PhotosViewModel(
    private val context: Context,
    private val mediaRepo: MediaStoreRepository,
    private val settingsRepo: SettingsRepository,
    private val privateVaultRepo: PrivateVaultRepository,
    private val albumType: AlbumType? = null,
    private val bucketId: Long? = null,
) : ViewModel() {

    private val _selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedIds: StateFlow<Set<Long>> = _selectedIds.asStateFlow()

    val settings = settingsRepo.settings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        com.example.data.datastore.GallerySettings(),
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    val pagedMedia: Flow<PagingData<MediaItem>> = combine(
        settingsRepo.settings,
        mediaRepo.mediaChangeTick,
    ) { prefs, _ ->
        prefs.mediaSortOrder
    }.flatMapLatest { sortOrder ->
        Pager(
            config = PagingConfig(pageSize = 60, enablePlaceholders = false, initialLoadSize = 90),
            pagingSourceFactory = {
                MediaPagingSource(
                    repository = mediaRepo,
                    sortOrder = sortOrder,
                    albumType = albumType,
                    bucketId = bucketId,
                )
            },
        ).flow
    }.cachedIn(viewModelScope)

    fun setGroupMode(mode: PhotoGroupMode) {
        viewModelScope.launch { settingsRepo.setPhotoGroupMode(mode) }
    }

    fun setSortOrder(order: MediaSortOrder) {
        viewModelScope.launch { settingsRepo.setMediaSortOrder(order) }
    }

    fun toggleSelection(id: Long) {
        _selectedIds.value = _selectedIds.value.let { current ->
            if (id in current) current - id else current + id
        }
    }

    fun selectAll(ids: List<Long>) {
        _selectedIds.value = ids.toSet()
    }

    fun clearSelection() {
        _selectedIds.value = emptySet()
    }

    suspend fun requestTrashSelected(items: List<MediaItem>): PendingIntent? {
        return mediaRepo.createTrashPendingIntent(items, toTrash = true)
    }

    suspend fun onTrashConfirmed(items: List<MediaItem>) {
        mediaRepo.markTrashConfirmed(items, toTrash = true)
        clearSelection()
    }

    suspend fun requestFavoriteSelected(items: List<MediaItem>, favorite: Boolean): PendingIntent? {
        val intent = mediaRepo.toggleFavorite(items, favorite)
        if (intent == null) {
            clearSelection()
        }
        return intent
    }

    fun onFavoriteConfirmed() {
        mediaRepo.notifyMediaChanged()
        clearSelection()
    }

    suspend fun moveSelectedToPrivate(
        items: List<MediaItem>,
    ): PendingIntent? {
        val imported = mutableListOf<MediaItem>()
        for (item in items) {
            val saved = privateVaultRepo.importFromMediaStore(item)
            if (saved != null) {
                imported += item
            }
        }
        clearSelection()
        if (imported.isEmpty()) return null
        return mediaRepo.createDeletePendingIntent(imported)
    }

    fun refresh() {
        mediaRepo.notifyMediaChanged()
    }

    fun formatSectionTitle(timestampMs: Long, mode: PhotoGroupMode): String {
        val locale = Locale.getDefault()
        return when (mode) {
            PhotoGroupMode.DAYS -> {
                val cal = Calendar.getInstance()
                val todayYear = cal.get(Calendar.YEAR)
                val todayDay = cal.get(Calendar.DAY_OF_YEAR)

                cal.timeInMillis = timestampMs
                val itemYear = cal.get(Calendar.YEAR)
                val itemDay = cal.get(Calendar.DAY_OF_YEAR)

                when {
                    itemYear == todayYear && itemDay == todayDay -> context.getString(R.string.today)
                    itemYear == todayYear && itemDay == todayDay - 1 -> context.getString(R.string.yesterday)
                    else -> SimpleDateFormat("d MMMM yyyy", locale).format(Date(timestampMs))
                }
            }
            PhotoGroupMode.MONTHS -> SimpleDateFormat("LLLL yyyy", locale).format(Date(timestampMs))
                .replaceFirstChar { it.titlecase(locale) }
            PhotoGroupMode.YEARS -> SimpleDateFormat("yyyy", locale).format(Date(timestampMs))
        }
    }

    companion object {
        fun provideFactory(
            context: Context,
            albumType: AlbumType? = null,
            bucketId: Long? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val c = GalleryContainer.getInstance(context)
                PhotosViewModel(
                    context = context.applicationContext,
                    mediaRepo = c.mediaStoreRepository,
                    settingsRepo = c.settingsRepository,
                    privateVaultRepo = c.privateVaultRepository,
                    albumType = albumType,
                    bucketId = bucketId,
                )
            }
        }
    }
}
