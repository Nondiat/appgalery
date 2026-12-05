package com.example.ui.viewer

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.core.ThumbnailLoader
import com.example.data.mediastore.PhotoBitmapProcessor
import com.example.domain.model.CutoutBackgroundMode
import com.example.domain.model.EditorColorPalette
import com.example.domain.model.MediaItem
import com.example.ui.components.CloudConsentDialog
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaViewerScreen(
    viewModel: MediaViewerViewModel,
    onBack: () -> Unit,
    onEditPhoto: (Long) -> Unit,
    onEditVideo: (Long) -> Unit,
    onAiEraser: (Long) -> Unit,
    onAiExpand: (Long) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items by viewModel.items.collectAsStateWithLifecycle()
    val initialIndex by viewModel.initialIndex.collectAsStateWithLifecycle()
    val exifInfo by viewModel.exifInfo.collectAsStateWithLifecycle()
    val ocrState by viewModel.ocrState.collectAsStateWithLifecycle()
    val cutoutState by viewModel.cutoutState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    var showChrome by remember { mutableStateOf(true) }
    var showInfoSheet by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1f) }
    var pendingCloudAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val pagerState = rememberPagerState(
        initialPage = initialIndex,
        pageCount = { items.size },
    )

    LaunchedEffect(initialIndex, items.size) {
        if (items.isNotEmpty() && initialIndex in items.indices && pagerState.currentPage != initialIndex) {
            pagerState.scrollToPage(initialIndex)
        }
    }

    val currentItem = items.getOrNull(pagerState.currentPage)

    var pendingTrashItem by remember { mutableStateOf<MediaItem?>(null) }
    val trashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            pendingTrashItem?.let { item ->
                scope.launch {
                    viewModel.onTrashConfirmed(item)
                    if (viewModel.items.value.isEmpty()) onBack()
                }
            }
        }
        pendingTrashItem = null
    }

    val favoriteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            viewModel.onMediaMutated()
        }
    }

    val deleteAfterPrivateLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            viewModel.onMediaMutated()
            onShowMessage(context.getString(R.string.private_moved))
        }
    }

    val runWithCloudConsent: (() -> Unit) -> Unit = { action ->
        if (!settings.cloudAiEnabled && settings.cloudAiConsentAccepted) {
            onShowMessage(context.getString(R.string.cloud_disabled_error))
        } else if (!settings.cloudAiConsentAccepted) {
            pendingCloudAction = action
        } else {
            action()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            if (showChrome && currentItem != null) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    ),
                    title = {
                        Text(
                            text = currentItem.displayName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                            )
                        }
                    },
                    actions = {
                        if (currentItem.isVideo) {
                            Box {
                                IconButton(
                                    onClick = { showSpeedMenu = true },
                                    modifier = Modifier.testTag("video_speed_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Speed,
                                        contentDescription = stringResource(R.string.playback_speed),
                                    )
                                }
                                DropdownMenu(
                                    expanded = showSpeedMenu,
                                    onDismissRequest = { showSpeedMenu = false },
                                ) {
                                    listOf(0.5f, 1f, 1.25f, 1.5f, 2f).forEach { speed ->
                                        DropdownMenuItem(
                                            text = { Text("${speed}x") },
                                            onClick = {
                                                playbackSpeed = speed
                                                showSpeedMenu = false
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        IconButton(
                            onClick = {
                                viewModel.loadExif(currentItem)
                                showInfoSheet = true
                            },
                            modifier = Modifier.testTag("viewer_info_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = stringResource(R.string.action_info),
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { showMoreMenu = true },
                                modifier = Modifier.testTag("viewer_more_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MoreVert,
                                    contentDescription = stringResource(R.string.action_more),
                                )
                            }
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false },
                            ) {
                                if (!currentItem.isVideo) {
                                    DropdownMenuItem(
                                        leadingIcon = { Icon(Icons.Filled.DocumentScanner, contentDescription = null) },
                                        text = { Text(stringResource(R.string.action_ocr)) },
                                        onClick = {
                                            showMoreMenu = false
                                            viewModel.runOfflineOcr(currentItem)
                                        },
                                    )
                                    DropdownMenuItem(
                                        leadingIcon = { Icon(Icons.Filled.ContentCut, contentDescription = null) },
                                        text = { Text(stringResource(R.string.action_cutout)) },
                                        onClick = {
                                            showMoreMenu = false
                                            viewModel.runCutout(currentItem)
                                        },
                                    )
                                    DropdownMenuItem(
                                        leadingIcon = { Icon(Icons.Filled.AutoFixHigh, contentDescription = null) },
                                        text = { Text(stringResource(R.string.action_ai_eraser)) },
                                        onClick = {
                                            showMoreMenu = false
                                            runWithCloudConsent { onAiEraser(currentItem.id) }
                                        },
                                    )
                                    DropdownMenuItem(
                                        leadingIcon = { Icon(Icons.Filled.AspectRatio, contentDescription = null) },
                                        text = { Text(stringResource(R.string.action_ai_expand)) },
                                        onClick = {
                                            showMoreMenu = false
                                            runWithCloudConsent { onAiExpand(currentItem.id) }
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                                    text = { Text(stringResource(R.string.action_move_to_private)) },
                                    onClick = {
                                        showMoreMenu = false
                                        scope.launch {
                                            val pi = viewModel.moveToPrivate(currentItem)
                                            if (pi != null) {
                                                deleteAfterPrivateLauncher.launch(
                                                    IntentSenderRequest.Builder(pi.intentSender).build(),
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    },
                    modifier = Modifier.statusBarsPadding(),
                )
            }
        },
        bottomBar = {
            if (showChrome && currentItem != null) {
                BottomAppBar(
                    modifier = Modifier.navigationBarsPadding(),
                ) {
                    IconButton(
                        onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = currentItem.mimeType
                                putExtra(Intent.EXTRA_STREAM, currentItem.uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(
                                Intent.createChooser(share, context.getString(R.string.action_share)),
                            )
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.action_share))
                    }
                    IconButton(
                        onClick = {
                            scope.launch {
                                val pi = viewModel.toggleFavorite(currentItem)
                                if (pi != null) {
                                    favoriteLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = if (currentItem.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = stringResource(R.string.action_favorite),
                            tint = if (currentItem.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(
                        onClick = {
                            if (currentItem.isVideo) onEditVideo(currentItem.id)
                            else onEditPhoto(currentItem.id)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("viewer_edit_button"),
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.action_edit))
                    }
                    if (!currentItem.isVideo) {
                        IconButton(
                            onClick = { viewModel.runOfflineOcr(currentItem) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("viewer_ocr_button"),
                        ) {
                            Icon(Icons.Filled.DocumentScanner, contentDescription = stringResource(R.string.action_ocr))
                        }
                    }
                    IconButton(
                        onClick = {
                            scope.launch {
                                pendingTrashItem = currentItem
                                val pi = viewModel.requestTrash(currentItem)
                                if (pi != null) {
                                    trashLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("viewer_delete_button"),
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete))
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (items.isEmpty()) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    val media = items[page]
                    val isCurrent = page == pagerState.currentPage
                    if (media.isVideo) {
                        VideoPlayerPage(
                            item = media,
                            isActive = isCurrent,
                            playbackSpeed = playbackSpeed,
                        )
                    } else {
                        ZoomablePhotoPage(
                            item = media,
                            onTap = { showChrome = !showChrome },
                        )
                    }
                }
            }
        }
    }

    if (showInfoSheet && exifInfo != null) {
        val info = exifInfo!!
        ModalBottomSheet(onDismissRequest = { showInfoSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = stringResource(R.string.info_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                InfoRow(stringResource(R.string.info_filename), info.fileName)
                InfoRow(stringResource(R.string.info_path), info.path)
                InfoRow(stringResource(R.string.info_date), info.dateFormatted)
                InfoRow(stringResource(R.string.info_resolution), info.resolution)
                InfoRow(stringResource(R.string.info_size), info.sizeFormatted)
                info.durationFormatted?.let { InfoRow(stringResource(R.string.info_duration), it) }
                info.cameraModel?.let { InfoRow(stringResource(R.string.info_camera), it) }
                info.exposureDetails?.let { InfoRow(stringResource(R.string.info_exposure), it) }
                info.location?.let { InfoRow(stringResource(R.string.info_location), it) }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (ocrState !is OcrUiState.Idle && currentItem != null) {
        ModalBottomSheet(onDismissRequest = { viewModel.clearOcr() }) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
            ) {
                Text(stringResource(R.string.ocr_title), style = MaterialTheme.typography.titleLarge)
                when (val s = ocrState) {
                    is OcrUiState.Loading -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(stringResource(R.string.ocr_processing))
                        }
                    }
                    is OcrUiState.Error -> {
                        Text(s.message, color = MaterialTheme.colorScheme.error)
                        Button(
                            onClick = {
                                runWithCloudConsent { viewModel.runCloudCyrillicOcr(currentItem) }
                            },
                        ) {
                            Text(stringResource(R.string.ocr_try_cloud_cyrillic))
                        }
                    }
                    is OcrUiState.Result -> {
                        if (s.text.isBlank()) {
                            Text(stringResource(R.string.ocr_no_text))
                        } else {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(200.dp),
                            ) {
                                SelectionContainer(
                                    modifier = Modifier
                                        .padding(12.dp)
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    Text(s.text, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("OCR", s.text))
                                        onShowMessage(context.getString(R.string.ocr_copied))
                                    },
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.ocr_copy_all))
                                }
                                OutlinedButton(
                                    onClick = {
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, s.text)
                                        }
                                        context.startActivity(
                                            Intent.createChooser(share, context.getString(R.string.action_share)),
                                        )
                                    },
                                ) {
                                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.action_share))
                                }
                            }
                        }
                        if (!s.fromCloud) {
                            OutlinedButton(
                                onClick = {
                                    runWithCloudConsent { viewModel.runCloudCyrillicOcr(currentItem) }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.ocr_try_cloud_cyrillic))
                            }
                        }
                    }
                    OcrUiState.Idle -> {}
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (cutoutState !is CutoutUiState.Idle && currentItem != null) {
        ModalBottomSheet(onDismissRequest = { viewModel.clearCutout() }) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
            ) {
                Text(stringResource(R.string.cutout_title), style = MaterialTheme.typography.titleLarge)
                when (val s = cutoutState) {
                    is CutoutUiState.Loading -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(stringResource(R.string.cutout_processing))
                        }
                    }
                    is CutoutUiState.Error -> {
                        Text(s.message, color = MaterialTheme.colorScheme.error)
                    }
                    is CutoutUiState.Ready -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.2f)
                                .clip(MaterialTheme.shapes.medium)
                                .background(
                                    if (s.mode == CutoutBackgroundMode.COLOR) Color(s.bgColorArgb)
                                    else MaterialTheme.colorScheme.surfaceContainerHighest,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (s.mode == CutoutBackgroundMode.BLUR) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    Image(
                                        bitmap = s.original.asImageBitmap(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                renderEffect = RenderEffect
                                                    .createBlurEffect(28f, 28f, Shader.TileMode.CLAMP)
                                                    .asComposeRenderEffect()
                                            },
                                    )
                                } else {
                                    val blurredFallback = remember(s.original) {
                                        PhotoBitmapProcessor.stackBlur(s.original, 28)
                                    }
                                    Image(
                                        bitmap = blurredFallback.asImageBitmap(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            Image(
                                bitmap = s.foreground.asImageBitmap(),
                                contentDescription = stringResource(R.string.cutout_title),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = s.mode == CutoutBackgroundMode.TRANSPARENT,
                                onClick = { viewModel.updateCutoutBackground(CutoutBackgroundMode.TRANSPARENT) },
                                label = { Text(stringResource(R.string.cutout_bg_transparent)) },
                            )
                            FilterChip(
                                selected = s.mode == CutoutBackgroundMode.BLUR,
                                onClick = { viewModel.updateCutoutBackground(CutoutBackgroundMode.BLUR) },
                                label = { Text(stringResource(R.string.cutout_bg_blur)) },
                            )
                            FilterChip(
                                selected = s.mode == CutoutBackgroundMode.COLOR,
                                onClick = { viewModel.updateCutoutBackground(CutoutBackgroundMode.COLOR) },
                                label = { Text(stringResource(R.string.cutout_bg_color)) },
                            )
                        }

                        if (s.mode == CutoutBackgroundMode.COLOR) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                EditorColorPalette.colors.forEach { color ->
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(color)
                                            .border(
                                                width = if (s.bgColorArgb == color.toArgb()) 3.dp else 1.dp,
                                                color = if (s.bgColorArgb == color.toArgb()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                shape = CircleShape,
                                            )
                                            .clickable {
                                                viewModel.updateCutoutBackground(
                                                    CutoutBackgroundMode.COLOR,
                                                    color.toArgb(),
                                                )
                                            },
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                scope.launch {
                                    val saved = viewModel.saveCutoutResult(currentItem)
                                    viewModel.clearCutout()
                                    onShowMessage(
                                        context.getString(
                                            if (saved) R.string.cutout_saved else R.string.editor_save_error,
                                        ),
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.cutout_save))
                        }
                    }
                    CutoutUiState.Idle -> {}
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    pendingCloudAction?.let { action ->
        CloudConsentDialog(
            onConfirm = {
                viewModel.acceptCloudConsent()
                pendingCloudAction = null
                action()
            },
            onDismiss = { pendingCloudAction = null },
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    ListItem(
        headlineContent = { Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        supportingContent = { Text(value, style = MaterialTheme.typography.bodyMedium) },
    )
}

@Composable
private fun ZoomablePhotoPage(
    item: MediaItem,
    onTap: () -> Unit,
) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, item.uri) {
        value = ThumbnailLoader.loadFullBitmap(context, item.uri, maxDimension = 2048)
    }

    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(item.id) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = {
                        if (scale > 1.1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    },
                )
            }
            .pointerInput(item.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val pointerCount = event.changes.size
                        if (pointerCount > 1 || scale > 1.02f) {
                            val newScale = (scale * zoomChange).coerceIn(1f, 5f)
                            scale = newScale
                            offset = if (newScale > 1.02f) {
                                offset + panChange
                            } else {
                                Offset.Zero
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = item.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
            )
        } else {
            CircularProgressIndicator()
        }
    }
}

@Composable
private fun VideoPlayerPage(
    item: MediaItem,
    isActive: Boolean,
    playbackSpeed: Float,
) {
    val context = LocalContext.current
    val exoPlayer = remember(item.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(ExoMediaItem.fromUri(item.uri))
            prepare()
        }
    }

    LaunchedEffect(isActive) {
        exoPlayer.playWhenReady = isActive
        if (!isActive) exoPlayer.pause()
    }

    LaunchedEffect(playbackSpeed) {
        exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer.release()
        }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                player = exoPlayer
                useController = true
            }
        },
        update = { view ->
            if (view.player !== exoPlayer) {
                view.player = exoPlayer
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}
