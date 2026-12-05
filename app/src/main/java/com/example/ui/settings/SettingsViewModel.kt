package com.example.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.GalleryContainer
import com.example.data.datastore.GallerySettings
import com.example.data.datastore.SettingsRepository
import com.example.data.worker.MediaIndexWorker
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val context: Context,
    private val settingsRepo: SettingsRepository,
) : ViewModel() {

    val settings: StateFlow<GallerySettings> = settingsRepo.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GallerySettings())

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            settingsRepo.setThemeMode(mode)
        }
    }

    fun setCloudAiEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.setCloudAiEnabled(enabled)
        }
    }

    fun rebuildSearchIndex() {
        MediaIndexWorker.enqueue(context, forceReindex = true)
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val c = GalleryContainer.getInstance(context)
                SettingsViewModel(context.applicationContext, c.settingsRepository)
            }
        }
    }
}
