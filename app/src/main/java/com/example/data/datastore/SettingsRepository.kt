package com.example.data.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.MediaSortOrder
import com.example.domain.model.PhotoGroupMode
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "gallery_settings")

data class GallerySettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val photoGroupMode: PhotoGroupMode = PhotoGroupMode.DAYS,
    val mediaSortOrder: MediaSortOrder = MediaSortOrder.DATE_DESC,
    val cloudAiConsentAccepted: Boolean = false,
    val cloudAiEnabled: Boolean = true,
    val privateAlbumWarned: Boolean = false,
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val PHOTO_GROUP_MODE = stringPreferencesKey("photo_group_mode")
        val MEDIA_SORT_ORDER = stringPreferencesKey("media_sort_order")
        val CLOUD_AI_CONSENT = booleanPreferencesKey("cloud_ai_consent")
        val CLOUD_AI_ENABLED = booleanPreferencesKey("cloud_ai_enabled")
        val PRIVATE_ALBUM_WARNED = booleanPreferencesKey("private_album_warned")
    }

    val settings: Flow<GallerySettings> = context.dataStore.data.map { prefs ->
        GallerySettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            photoGroupMode = prefs[Keys.PHOTO_GROUP_MODE]?.let { runCatching { PhotoGroupMode.valueOf(it) }.getOrNull() }
                ?: PhotoGroupMode.DAYS,
            mediaSortOrder = prefs[Keys.MEDIA_SORT_ORDER]?.let { runCatching { MediaSortOrder.valueOf(it) }.getOrNull() }
                ?: MediaSortOrder.DATE_DESC,
            cloudAiConsentAccepted = prefs[Keys.CLOUD_AI_CONSENT] ?: false,
            cloudAiEnabled = prefs[Keys.CLOUD_AI_ENABLED] ?: true,
            privateAlbumWarned = prefs[Keys.PRIVATE_ALBUM_WARNED] ?: false,
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setPhotoGroupMode(mode: PhotoGroupMode) {
        context.dataStore.edit { it[Keys.PHOTO_GROUP_MODE] = mode.name }
    }

    suspend fun setMediaSortOrder(order: MediaSortOrder) {
        context.dataStore.edit { it[Keys.MEDIA_SORT_ORDER] = order.name }
    }

    suspend fun setCloudAiConsentAccepted(accepted: Boolean) {
        context.dataStore.edit { it[Keys.CLOUD_AI_CONSENT] = accepted }
    }

    suspend fun setCloudAiEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CLOUD_AI_ENABLED] = enabled }
    }

    suspend fun setPrivateAlbumWarned(warned: Boolean) {
        context.dataStore.edit { it[Keys.PRIVATE_ALBUM_WARNED] = warned }
    }
}
