package com.example.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoAlbum
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.PhotoAlbum
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.R
import com.example.core.GalleryContainer
import com.example.domain.model.AlbumType
import com.example.ui.albums.AlbumsScreen
import com.example.ui.albums.AlbumsViewModel
import com.example.ui.cleanup.FreeUpSpaceScreen
import com.example.ui.cleanup.FreeUpSpaceViewModel
import com.example.ui.components.PermissionGateScreen
import com.example.ui.editor.AiEditMode
import com.example.ui.editor.AiPhotoEditScreen
import com.example.ui.editor.AiPhotoEditViewModel
import com.example.ui.editor.PhotoEditorScreen
import com.example.ui.editor.PhotoEditorViewModel
import com.example.ui.navigation.AiPhotoEditRoute
import com.example.ui.navigation.AlbumDetailRoute
import com.example.ui.navigation.AlbumsRoute
import com.example.ui.navigation.FreeUpSpaceRoute
import com.example.ui.navigation.PhotoEditorRoute
import com.example.ui.navigation.PhotosRoute
import com.example.ui.navigation.PrivateAlbumRoute
import com.example.ui.navigation.SearchRoute
import com.example.ui.navigation.SettingsRoute
import com.example.ui.navigation.TrashRoute
import com.example.ui.navigation.ViewerRoute
import com.example.ui.navigation.VideoEditorRoute
import com.example.ui.photos.PhotosScreen
import com.example.ui.photos.PhotosViewModel
import com.example.ui.privatevault.PrivateAlbumScreen
import com.example.ui.privatevault.PrivateAlbumViewModel
import com.example.ui.search.SearchScreen
import com.example.ui.search.SearchViewModel
import com.example.ui.settings.SettingsScreen
import com.example.ui.settings.SettingsViewModel
import com.example.ui.theme.GalleryTheme
import com.example.ui.trash.TrashScreen
import com.example.ui.trash.TrashViewModel
import com.example.ui.video.VideoEditorScreen
import com.example.ui.video.VideoEditorViewModel
import com.example.ui.viewer.MediaViewerScreen
import com.example.ui.viewer.MediaViewerViewModel
import kotlinx.coroutines.launch

private enum class PermissionLevel {
    NONE,
    PARTIAL,
    FULL,
}

private fun checkMediaPermissionLevel(context: android.content.Context): PermissionLevel {
    return when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
            val images = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) ==
                PackageManager.PERMISSION_GRANTED
            val video = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) ==
                PackageManager.PERMISSION_GRANTED
            val selected = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            ) == PackageManager.PERMISSION_GRANTED
            when {
                images && video -> PermissionLevel.FULL
                images || video || selected -> PermissionLevel.PARTIAL
                else -> PermissionLevel.NONE
            }
        }
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
            val images = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) ==
                PackageManager.PERMISSION_GRANTED
            val video = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) ==
                PackageManager.PERMISSION_GRANTED
            if (images || video) PermissionLevel.FULL else PermissionLevel.NONE
        }
        else -> {
            val storage = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
            if (storage) PermissionLevel.FULL else PermissionLevel.NONE
        }
    }
}

private fun requiredMediaPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
    )
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

@Composable
fun GalleryApp(
    widthSizeClass: WindowWidthSizeClass,
) {
    val context = LocalContext.current
    val container = remember(context) { GalleryContainer.getInstance(context) }
    val settings by container.settingsRepository.settings
        .collectAsStateWithLifecycle(initialValue = com.example.data.datastore.GallerySettings())

    var permRefreshTick by remember { mutableIntStateOf(0) }
    val permissionLevel = remember(permRefreshTick) { checkMediaPermissionLevel(context) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        permRefreshTick++
        container.mediaStoreRepository.notifyMediaChanged()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        permRefreshTick++
    }

    LaunchedEffect(Unit) {
        if (checkMediaPermissionLevel(context) == PermissionLevel.NONE) {
            permissionLauncher.launch(requiredMediaPermissions())
        }
    }

    LaunchedEffect(permissionLevel) {
        if (permissionLevel != PermissionLevel.NONE) {
            container.mediaStoreRepository.observeExternalMediaChanges().collect {
                container.mediaStoreRepository.notifyMediaChanged()
            }
        }
    }

    GalleryTheme(themeMode = settings.themeMode) {
        val snackbarHostState = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        val showMessage: (String) -> Unit = { msg ->
            scope.launch { snackbarHostState.showSnackbar(msg) }
        }

        if (permissionLevel == PermissionLevel.NONE) {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
            ) { innerPadding ->
                PermissionGateScreen(
                    showSettingsFallback = true,
                    onRequestPermission = { permissionLauncher.launch(requiredMediaPermissions()) },
                    onOpenSettings = {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        )
                        context.startActivity(intent)
                    },
                    modifier = Modifier.padding(innerPadding),
                )
            }
            return@GalleryTheme
        }

        val navController = rememberNavController()
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = navBackStackEntry?.destination

        val isTopLevel = currentDestination?.let { dest ->
            dest.hasRoute<PhotosRoute>() || dest.hasRoute<AlbumsRoute>() || dest.hasRoute<SearchRoute>()
        } ?: true

        val useRail = widthSizeClass != WindowWidthSizeClass.Compact
        val isPartialAccess = permissionLevel == PermissionLevel.PARTIAL

        val navigateTopLevel: (Any) -> Unit = { route ->
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (isTopLevel && !useRail) {
                    NavigationBar(
                        modifier = Modifier.navigationBarsPadding(),
                    ) {
                        val selectedPhotos = currentDestination?.hasRoute<PhotosRoute>() == true
                        val selectedAlbums = currentDestination?.hasRoute<AlbumsRoute>() == true
                        val selectedSearch = currentDestination?.hasRoute<SearchRoute>() == true

                        NavigationBarItem(
                            selected = selectedPhotos,
                            onClick = { navigateTopLevel(PhotosRoute) },
                            icon = {
                                Icon(
                                    if (selectedPhotos) Icons.Filled.Photo else Icons.Outlined.Photo,
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_photos)) },
                            modifier = Modifier.testTag("nav_photos"),
                        )
                        NavigationBarItem(
                            selected = selectedAlbums,
                            onClick = { navigateTopLevel(AlbumsRoute) },
                            icon = {
                                Icon(
                                    if (selectedAlbums) Icons.Filled.PhotoAlbum else Icons.Outlined.PhotoAlbum,
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_albums)) },
                            modifier = Modifier.testTag("nav_albums"),
                        )
                        NavigationBarItem(
                            selected = selectedSearch,
                            onClick = { navigateTopLevel(SearchRoute) },
                            icon = {
                                Icon(
                                    if (selectedSearch) Icons.Filled.Search else Icons.Outlined.Search,
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_search)) },
                            modifier = Modifier.testTag("nav_search"),
                        )
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (isTopLevel && useRail) {
                    NavigationRail(
                        modifier = Modifier
                            .fillMaxHeight()
                            .statusBarsPadding()
                            .navigationBarsPadding(),
                    ) {
                        val selectedPhotos = currentDestination?.hasRoute<PhotosRoute>() == true
                        val selectedAlbums = currentDestination?.hasRoute<AlbumsRoute>() == true
                        val selectedSearch = currentDestination?.hasRoute<SearchRoute>() == true

                        Spacer(modifier = Modifier.weight(1f))
                        NavigationRailItem(
                            selected = selectedPhotos,
                            onClick = { navigateTopLevel(PhotosRoute) },
                            icon = {
                                Icon(
                                    if (selectedPhotos) Icons.Filled.Photo else Icons.Outlined.Photo,
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_photos)) },
                        )
                        NavigationRailItem(
                            selected = selectedAlbums,
                            onClick = { navigateTopLevel(AlbumsRoute) },
                            icon = {
                                Icon(
                                    if (selectedAlbums) Icons.Filled.PhotoAlbum else Icons.Outlined.PhotoAlbum,
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_albums)) },
                        )
                        NavigationRailItem(
                            selected = selectedSearch,
                            onClick = { navigateTopLevel(SearchRoute) },
                            icon = {
                                Icon(
                                    if (selectedSearch) Icons.Filled.Search else Icons.Outlined.Search,
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_search)) },
                        )
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    NavHost(
                        navController = navController,
                        startDestination = PhotosRoute,
                    ) {
                        composable<PhotosRoute> {
                            val vm: PhotosViewModel = viewModel(
                                factory = PhotosViewModel.provideFactory(context),
                            )
                            PhotosScreen(
                                viewModel = vm,
                                title = stringResource(R.string.nav_photos),
                                widthSizeClass = widthSizeClass,
                                isPartialAccess = isPartialAccess,
                                onSelectMoreMedia = { permissionLauncher.launch(requiredMediaPermissions()) },
                                onOpenSettings = { navController.navigate(SettingsRoute) },
                                onMediaClick = { media ->
                                    navController.navigate(ViewerRoute(initialMediaId = media.id))
                                },
                                onShowMessage = showMessage,
                            )
                        }

                        composable<AlbumsRoute> {
                            val vm: AlbumsViewModel = viewModel(
                                factory = AlbumsViewModel.provideFactory(context),
                            )
                            AlbumsScreen(
                                viewModel = vm,
                                widthSizeClass = widthSizeClass,
                                onAlbumClick = { album ->
                                    navController.navigate(
                                        AlbumDetailRoute(
                                            albumId = album.id,
                                            albumName = album.name,
                                            albumTypeName = album.type.name,
                                            bucketId = album.bucketId,
                                        ),
                                    )
                                },
                                onOpenTrash = { navController.navigate(TrashRoute) },
                                onOpenPrivateAlbum = { navController.navigate(PrivateAlbumRoute) },
                                onOpenFreeUpSpace = { navController.navigate(FreeUpSpaceRoute) },
                                onOpenSettings = { navController.navigate(SettingsRoute) },
                            )
                        }

                        composable<SearchRoute> {
                            val vm: SearchViewModel = viewModel(
                                factory = SearchViewModel.provideFactory(context),
                            )
                            SearchScreen(
                                viewModel = vm,
                                widthSizeClass = widthSizeClass,
                                onMediaClick = { media, query ->
                                    navController.navigate(
                                        ViewerRoute(initialMediaId = media.id, searchQuery = query),
                                    )
                                },
                            )
                        }

                        composable<AlbumDetailRoute> { entry ->
                            val route = entry.toRoute<AlbumDetailRoute>()
                            val albumType = runCatching { AlbumType.valueOf(route.albumTypeName) }.getOrNull()
                            val vm: PhotosViewModel = viewModel(
                                key = "album_${route.albumId}",
                                factory = PhotosViewModel.provideFactory(
                                    context = context,
                                    albumType = albumType,
                                    bucketId = route.bucketId,
                                ),
                            )
                            PhotosScreen(
                                viewModel = vm,
                                title = route.albumName,
                                widthSizeClass = widthSizeClass,
                                isPartialAccess = false,
                                showBackButton = true,
                                onBack = { navController.popBackStack() },
                                onSelectMoreMedia = {},
                                onOpenSettings = { navController.navigate(SettingsRoute) },
                                onMediaClick = { media ->
                                    navController.navigate(
                                        ViewerRoute(
                                            initialMediaId = media.id,
                                            albumTypeName = route.albumTypeName,
                                            bucketId = route.bucketId,
                                        ),
                                    )
                                },
                                onShowMessage = showMessage,
                            )
                        }

                        composable<ViewerRoute> { entry ->
                            val route = entry.toRoute<ViewerRoute>()
                            val albumType = route.albumTypeName?.let {
                                runCatching { AlbumType.valueOf(it) }.getOrNull()
                            }
                            val vm: MediaViewerViewModel = viewModel(
                                factory = MediaViewerViewModel.provideFactory(
                                    context = context,
                                    initialMediaId = route.initialMediaId,
                                    albumType = albumType,
                                    bucketId = route.bucketId,
                                    searchQuery = route.searchQuery,
                                ),
                            )
                            MediaViewerScreen(
                                viewModel = vm,
                                onBack = { navController.popBackStack() },
                                onEditPhoto = { id -> navController.navigate(PhotoEditorRoute(id)) },
                                onEditVideo = { id -> navController.navigate(VideoEditorRoute(id)) },
                                onAiEraser = { id -> navController.navigate(AiPhotoEditRoute(id, AiEditMode.ERASER.name)) },
                                onAiExpand = { id -> navController.navigate(AiPhotoEditRoute(id, AiEditMode.EXPAND.name)) },
                                onShowMessage = showMessage,
                            )
                        }

                        composable<PhotoEditorRoute> { entry ->
                            val route = entry.toRoute<PhotoEditorRoute>()
                            val vm: PhotoEditorViewModel = viewModel(
                                factory = PhotoEditorViewModel.provideFactory(context, route.mediaId),
                            )
                            PhotoEditorScreen(
                                viewModel = vm,
                                onBack = { navController.popBackStack() },
                                onShowMessage = showMessage,
                            )
                        }

                        composable<AiPhotoEditRoute> { entry ->
                            val route = entry.toRoute<AiPhotoEditRoute>()
                            val mode = runCatching { AiEditMode.valueOf(route.modeName) }
                                .getOrDefault(AiEditMode.ERASER)
                            val vm: AiPhotoEditViewModel = viewModel(
                                factory = AiPhotoEditViewModel.provideFactory(context, route.mediaId, mode),
                            )
                            AiPhotoEditScreen(
                                viewModel = vm,
                                onBack = { navController.popBackStack() },
                                onShowMessage = showMessage,
                            )
                        }

                        composable<VideoEditorRoute> { entry ->
                            val route = entry.toRoute<VideoEditorRoute>()
                            val vm: VideoEditorViewModel = viewModel(
                                factory = VideoEditorViewModel.provideFactory(context, route.mediaId),
                            )
                            VideoEditorScreen(
                                viewModel = vm,
                                onBack = { navController.popBackStack() },
                                onShowMessage = showMessage,
                            )
                        }

                        composable<TrashRoute> {
                            val vm: TrashViewModel = viewModel(
                                factory = TrashViewModel.provideFactory(context),
                            )
                            TrashScreen(
                                viewModel = vm,
                                widthSizeClass = widthSizeClass,
                                onBack = { navController.popBackStack() },
                            )
                        }

                        composable<PrivateAlbumRoute> {
                            val vm: PrivateAlbumViewModel = viewModel(
                                factory = PrivateAlbumViewModel.provideFactory(context),
                            )
                            PrivateAlbumScreen(
                                viewModel = vm,
                                widthSizeClass = widthSizeClass,
                                onBack = { navController.popBackStack() },
                                onShowMessage = showMessage,
                            )
                        }

                        composable<FreeUpSpaceRoute> {
                            val vm: FreeUpSpaceViewModel = viewModel(
                                factory = FreeUpSpaceViewModel.provideFactory(context),
                            )
                            FreeUpSpaceScreen(
                                viewModel = vm,
                                onBack = { navController.popBackStack() },
                            )
                        }

                        composable<SettingsRoute> {
                            val vm: SettingsViewModel = viewModel(
                                factory = SettingsViewModel.provideFactory(context),
                            )
                            SettingsScreen(
                                viewModel = vm,
                                onBack = { navController.popBackStack() },
                                onReindexStarted = {
                                    showMessage(context.getString(R.string.search_reindex))
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
