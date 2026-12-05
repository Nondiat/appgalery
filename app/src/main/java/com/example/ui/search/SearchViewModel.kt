package com.example.ui.search

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.core.GalleryContainer
import com.example.data.local.SearchHistoryEntity
import com.example.data.local.SearchIndexDao
import com.example.data.mediastore.MediaStoreRepository
import com.example.data.ml.SmartFeaturesRepository
import com.example.data.worker.MediaIndexWorker
import com.example.domain.model.MediaItem
import com.example.domain.model.MediaSortOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class IndexingProgress(
    val isRunning: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
)

data class SearchUiState(
    val query: String = "",
    val translatedQuery: String = "",
    val isTranslating: Boolean = false,
    val isSearching: Boolean = false,
    val results: List<MediaItem> = emptyList(),
    val hasSearched: Boolean = false,
)

class SearchViewModel(
    private val context: Context,
    private val mediaRepo: MediaStoreRepository,
    private val smartRepo: SmartFeaturesRepository,
    private val searchIndexDao: SearchIndexDao,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    val indexedCount: StateFlow<Int> = searchIndexDao.observeIndexedCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val suggestions: StateFlow<List<String>> = searchIndexDao.observeTopLabels(12)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentQueries: StateFlow<List<String>> = searchIndexDao.observeSearchHistory()
        .map { list -> list.map { it.query } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val indexingProgress: StateFlow<IndexingProgress> = WorkManager.getInstance(context)
        .getWorkInfosForUniqueWorkFlow(MediaIndexWorker.WORK_NAME)
        .map { infos ->
            val info = infos.firstOrNull()
            if (info != null && (info.state == WorkInfo.State.RUNNING || info.state == WorkInfo.State.ENQUEUED)) {
                IndexingProgress(
                    isRunning = true,
                    done = info.progress.getInt(MediaIndexWorker.KEY_DONE, 0),
                    total = info.progress.getInt(MediaIndexWorker.KEY_TOTAL, 0),
                )
            } else {
                IndexingProgress(isRunning = false)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), IndexingProgress())

    init {
        MediaIndexWorker.enqueue(context, forceReindex = false)
    }

    fun updateQuery(q: String) {
        _uiState.value = _uiState.value.copy(query = q)
        if (q.isBlank()) {
            _uiState.value = _uiState.value.copy(results = emptyList(), hasSearched = false, translatedQuery = "")
        }
    }

    fun submitSearch(rawQuery: String = _uiState.value.query) {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val isCyrillic = smartRepo.containsCyrillic(trimmed)
            _uiState.value = _uiState.value.copy(
                query = trimmed,
                isTranslating = isCyrillic,
                isSearching = true,
            )
            searchIndexDao.upsertSearchHistory(
                SearchHistoryEntity(query = trimmed, timestampMs = System.currentTimeMillis()),
            )

            val translated = if (isCyrillic) {
                smartRepo.translateRussianToEnglish(trimmed)
            } else {
                trimmed
            }

            val keywords = (listOf(trimmed, translated) + translated.split(" "))
                .map { it.trim() }
                .filter { it.length >= 2 }
                .distinct()

            val matchedIds = mutableSetOf<Long>()
            for (kw in keywords) {
                matchedIds += searchIndexDao.searchMediaIdsByLabel(kw)
            }

            val allMedia = mediaRepo.queryMediaList(MediaSortOrder.DATE_DESC)
            val filtered = allMedia.filter { item ->
                item.id in matchedIds ||
                    item.displayName.contains(trimmed, ignoreCase = true) ||
                    item.bucketName.contains(trimmed, ignoreCase = true)
            }

            _uiState.value = _uiState.value.copy(
                translatedQuery = if (translated != trimmed) translated else "",
                isTranslating = false,
                isSearching = false,
                results = filtered,
                hasSearched = true,
            )
        }
    }

    fun triggerReindex() {
        MediaIndexWorker.enqueue(context, forceReindex = true)
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val c = GalleryContainer.getInstance(context)
                SearchViewModel(
                    context = context.applicationContext,
                    mediaRepo = c.mediaStoreRepository,
                    smartRepo = c.smartFeaturesRepository,
                    searchIndexDao = c.database.searchIndexDao(),
                )
            }
        }
    }
}
