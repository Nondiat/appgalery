package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
object PhotosRoute

@Serializable
object AlbumsRoute

@Serializable
object SearchRoute

@Serializable
data class AlbumDetailRoute(
    val albumId: String,
    val albumName: String,
    val albumTypeName: String,
    val bucketId: Long? = null,
)

@Serializable
data class ViewerRoute(
    val initialMediaId: Long,
    val albumTypeName: String? = null,
    val bucketId: Long? = null,
    val searchQuery: String? = null,
)

@Serializable
data class PhotoEditorRoute(val mediaId: Long)

@Serializable
data class AiPhotoEditRoute(
    val mediaId: Long,
    val modeName: String, // "ERASER" or "EXPAND"
)

@Serializable
data class VideoEditorRoute(val mediaId: Long)

@Serializable
object TrashRoute

@Serializable
object PrivateAlbumRoute

@Serializable
object FreeUpSpaceRoute

@Serializable
object SettingsRoute
