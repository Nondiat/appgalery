package com.example.ui.editor

import android.app.Activity
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.mediastore.PhotoBitmapProcessor
import com.example.domain.model.CropAspect
import com.example.domain.model.EditFilterPreset
import com.example.domain.model.EditorColorPalette
import com.example.domain.model.MarkupTool
import com.example.domain.model.NormalizedCropRect
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

private enum class EditorTab {
    CROP,
    ADJUST,
    FILTERS,
    MARKUP,
    TEXT,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoEditorScreen(
    viewModel: PhotoEditorViewModel,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var activeTab by remember { mutableStateOf(EditorTab.ADJUST) }
    var isComparingOriginal by remember { mutableStateOf(false) }
    var showSaveMenu by remember { mutableStateOf(false) }

    // Markup tool states
    var activeMarkupTool by remember { mutableStateOf(MarkupTool.BRUSH) }
    var activeColor by remember { mutableStateOf(EditorColorPalette.colors[2]) }
    var strokeWidthFraction by remember { mutableFloatStateOf(0.025f) }
    val currentStrokePoints = remember { mutableStateListOf<Offset>() }

    // Text tool states
    var showAddTextDialog by remember { mutableStateOf(false) }
    var pendingTextInput by remember { mutableStateOf("") }
    var selectedTextId by remember { mutableStateOf<Long?>(null) }

    val replaceWriteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            scope.launch {
                val ok = viewModel.executeReplaceOriginal()
                onShowMessage(context.getString(if (ok) R.string.editor_replaced else R.string.editor_save_error))
                if (ok) onBack()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.editor_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.undo() },
                        enabled = uiState.canUndo,
                        modifier = Modifier.testTag("editor_undo_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = stringResource(R.string.editor_undo))
                    }
                    IconButton(
                        onClick = { viewModel.redo() },
                        enabled = uiState.canRedo,
                        modifier = Modifier.testTag("editor_redo_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = stringResource(R.string.editor_redo))
                    }
                    IconButton(
                        onClick = { viewModel.resetAll() },
                        modifier = Modifier.testTag("editor_reset_button"),
                    ) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = stringResource(R.string.editor_reset))
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onPress = {
                                        isComparingOriginal = true
                                        tryAwaitRelease()
                                        isComparingOriginal = false
                                    },
                                )
                            }
                            .testTag("editor_compare_button"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Compare, contentDescription = stringResource(R.string.editor_compare))
                    }
                    Box {
                        IconButton(
                            onClick = { showSaveMenu = true },
                            enabled = !uiState.isSaving && uiState.sourceBitmap != null,
                            modifier = Modifier.testTag("editor_save_button"),
                        ) {
                            Icon(Icons.Filled.Save, contentDescription = stringResource(R.string.editor_save))
                        }
                        DropdownMenu(
                            expanded = showSaveMenu,
                            onDismissRequest = { showSaveMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_save_copy)) },
                                onClick = {
                                    showSaveMenu = false
                                    scope.launch {
                                        val ok = viewModel.saveAsCopy()
                                        onShowMessage(
                                            context.getString(
                                                if (ok) R.string.editor_saved_copy else R.string.editor_save_error,
                                            ),
                                        )
                                        if (ok) onBack()
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_replace_original)) },
                                onClick = {
                                    showSaveMenu = false
                                    scope.launch {
                                        val pi = viewModel.requestReplaceOriginalWrite()
                                        if (pi != null) {
                                            replaceWriteLauncher.launch(
                                                IntentSenderRequest.Builder(pi.intentSender).build(),
                                            )
                                        } else {
                                            val ok = viewModel.executeReplaceOriginal()
                                            onShowMessage(
                                                context.getString(
                                                    if (ok) R.string.editor_replaced else R.string.editor_save_error,
                                                ),
                                            )
                                            if (ok) onBack()
                                        }
                                    }
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Preview canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = uiState.sourceBitmap
                if (uiState.isLoading || bmp == null) {
                    CircularProgressIndicator()
                } else {
                    val state = uiState.editState
                    val composeColorMatrix = remember(state, isComparingOriginal) {
                        if (isComparingOriginal) ColorMatrix()
                        else ColorMatrix(PhotoBitmapProcessor.buildColorMatrix(state).array)
                    }

                    val transformedBmp = remember(
                        bmp,
                        isComparingOriginal,
                        state.rotationDegrees,
                        state.flipHorizontal,
                        state.flipVertical,
                    ) {
                        if (isComparingOriginal ||
                            (state.rotationDegrees == 0 && !state.flipHorizontal && !state.flipVertical)
                        ) {
                            bmp
                        } else {
                            val m = android.graphics.Matrix().apply {
                                if (state.flipHorizontal || state.flipVertical) {
                                    postScale(
                                        if (state.flipHorizontal) -1f else 1f,
                                        if (state.flipVertical) -1f else 1f,
                                    )
                                }
                                if (state.rotationDegrees != 0) {
                                    postRotate(state.rotationDegrees.toFloat())
                                }
                            }
                            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                        }
                    }

                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val boxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                        val boxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                        val imgW = transformedBmp.width.toFloat()
                        val imgH = transformedBmp.height.toFloat()
                        val fitScale = min(boxW / imgW, boxH / imgH)
                        val dispW = (imgW * fitScale).coerceAtLeast(1f)
                        val dispH = (imgH * fitScale).coerceAtLeast(1f)
                        val density = LocalDensity.current

                        Box(
                            modifier = Modifier
                                .size(
                                    width = with(density) { dispW.toDp() },
                                    height = with(density) { dispH.toDp() },
                                ),
                        ) {
                            Image(
                                bitmap = transformedBmp.asImageBitmap(),
                                contentDescription = uiState.mediaItem?.displayName,
                                contentScale = ContentScale.Fit,
                                colorFilter = ColorFilter.colorMatrix(composeColorMatrix),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        if (!isComparingOriginal) {
                                            rotationZ = state.horizonDegrees
                                        }
                                    },
                            )

                            if (!isComparingOriginal) {
                                // Vignette preview
                                if (state.vignette > 0.01f) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        drawRect(
                                            brush = androidx.compose.ui.graphics.Brush.radialGradient(
                                                colors = listOf(
                                                    Color.Transparent,
                                                    Color.Black.copy(alpha = state.vignette * 0.78f),
                                                ),
                                                radius = maxOf(size.width, size.height) * 0.7f,
                                            ),
                                        )
                                    }
                                }

                                // Markup strokes preview + drawing surface
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                        .then(
                                            if (activeTab == EditorTab.MARKUP) {
                                                Modifier.pointerInput(activeMarkupTool, activeColor, strokeWidthFraction) {
                                                    detectDragGestures(
                                                        onDragStart = { start ->
                                                            currentStrokePoints.clear()
                                                            currentStrokePoints.add(
                                                                Offset(
                                                                    (start.x / dispW).coerceIn(0f, 1f),
                                                                    (start.y / dispH).coerceIn(0f, 1f),
                                                                ),
                                                            )
                                                        },
                                                        onDrag = { change, _ ->
                                                            change.consume()
                                                            currentStrokePoints.add(
                                                                Offset(
                                                                    (change.position.x / dispW).coerceIn(0f, 1f),
                                                                    (change.position.y / dispH).coerceIn(0f, 1f),
                                                                ),
                                                            )
                                                        },
                                                        onDragEnd = {
                                                            viewModel.addStroke(
                                                                tool = activeMarkupTool,
                                                                colorArgb = activeColor.toArgb(),
                                                                widthFraction = strokeWidthFraction,
                                                                points = currentStrokePoints.toList(),
                                                            )
                                                            currentStrokePoints.clear()
                                                        },
                                                        onDragCancel = {
                                                            currentStrokePoints.clear()
                                                        },
                                                    )
                                                }
                                            } else {
                                                Modifier
                                            },
                                        ),
                                ) {
                                    val minSide = min(size.width, size.height)
                                    val drawStroke: (MarkupTool, Color, Float, List<Offset>) -> Unit =
                                        { tool, color, frac, pts ->
                                            if (pts.isNotEmpty()) {
                                                val p = Path().apply {
                                                    pts.forEachIndexed { i, pt ->
                                                        val px = pt.x * size.width
                                                        val py = pt.y * size.height
                                                        if (i == 0) moveTo(px, py) else lineTo(px, py)
                                                    }
                                                }
                                                val wPx = (frac * minSide).coerceAtLeast(4f)
                                                when (tool) {
                                                    MarkupTool.BRUSH -> drawPath(
                                                        path = p,
                                                        color = color,
                                                        style = Stroke(wPx, cap = StrokeCap.Round, join = StrokeJoin.Round),
                                                    )
                                                    MarkupTool.HIGHLIGHTER -> drawPath(
                                                        path = p,
                                                        color = color.copy(alpha = 0.4f),
                                                        style = Stroke(wPx * 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                                                    )
                                                    MarkupTool.MOSAIC -> drawPath(
                                                        path = p,
                                                        color = Color.LightGray.copy(alpha = 0.7f),
                                                        style = Stroke(wPx * 1.4f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                                                    )
                                                    MarkupTool.ERASER -> drawPath(
                                                        path = p,
                                                        color = Color.Transparent,
                                                        blendMode = BlendMode.Clear,
                                                        style = Stroke(wPx * 1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                                                    )
                                                }
                                            }
                                        }

                                    state.strokes.forEach { s ->
                                        drawStroke(s.tool, Color(s.colorArgb), s.strokeWidthFraction, s.points)
                                    }
                                    if (currentStrokePoints.isNotEmpty()) {
                                        drawStroke(
                                            activeMarkupTool,
                                            activeColor,
                                            strokeWidthFraction,
                                            currentStrokePoints,
                                        )
                                    }
                                }

                                // Text Overlays
                                state.textOverlays.forEach { overlay ->
                                    Text(
                                        text = overlay.text,
                                        color = Color(overlay.colorArgb),
                                        fontSize = (22f * overlay.scale).sp,
                                        modifier = Modifier
                                            .offset {
                                                IntOffset(
                                                    (overlay.position.x * dispW).roundToInt(),
                                                    (overlay.position.y * dispH).roundToInt(),
                                                )
                                            }
                                            .then(
                                                if (selectedTextId == overlay.id && activeTab == EditorTab.TEXT) {
                                                    Modifier.border(
                                                        1.dp,
                                                        MaterialTheme.colorScheme.primary,
                                                        MaterialTheme.shapes.extraSmall,
                                                    )
                                                } else {
                                                    Modifier
                                                },
                                            )
                                            .pointerInput(overlay.id, activeTab) {
                                                detectTapGestures(
                                                    onTap = { selectedTextId = overlay.id },
                                                )
                                            }
                                            .pointerInput(overlay.id, activeTab) {
                                                if (activeTab == EditorTab.TEXT) {
                                                    detectDragGestures(
                                                        onDragEnd = { viewModel.commitPreview() },
                                                    ) { change, drag ->
                                                        change.consume()
                                                        val nx = (overlay.position.x + drag.x / dispW).coerceIn(0f, 0.9f)
                                                        val ny = (overlay.position.y + drag.y / dispH).coerceIn(0.05f, 0.95f)
                                                        viewModel.updateTextOverlay(
                                                            overlay.id,
                                                            position = Offset(nx, ny),
                                                        )
                                                    }
                                                }
                                            }
                                            .padding(4.dp),
                                    )
                                }

                                // Crop overlay when on CROP tab
                                if (activeTab == EditorTab.CROP) {
                                    CropOverlay(
                                        cropRect = state.cropRect,
                                        onCropChange = { viewModel.updateCropRect(it) },
                                        onCropCommit = { viewModel.commitPreview() },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    }
                }

                if (uiState.isSaving) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            // Tab Controls
            PrimaryScrollableTabRow(
                selectedTabIndex = activeTab.ordinal,
                edgePadding = 8.dp,
            ) {
                val tabs = listOf(
                    Triple(EditorTab.CROP, R.string.editor_tab_crop, Icons.Filled.Crop),
                    Triple(EditorTab.ADJUST, R.string.editor_tab_adjust, Icons.Filled.Tune),
                    Triple(EditorTab.FILTERS, R.string.editor_tab_filters, Icons.Filled.AutoAwesome),
                    Triple(EditorTab.MARKUP, R.string.editor_tab_markup, Icons.Filled.Brush),
                    Triple(EditorTab.TEXT, R.string.editor_tab_text, Icons.Filled.TextFields),
                )
                tabs.forEach { (tab, labelRes, icon) ->
                    Tab(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        text = { Text(stringResource(labelRes)) },
                        icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                }
            }

            // Active Tool Panel
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                val state = uiState.editState
                when (activeTab) {
                    EditorTab.CROP -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                            ) {
                                listOf(
                                    CropAspect.FREE to R.string.crop_free,
                                    CropAspect.SQUARE to R.string.crop_1_1,
                                    CropAspect.RATIO_4_3 to R.string.crop_4_3,
                                    CropAspect.RATIO_16_9 to R.string.crop_16_9,
                                ).forEach { (aspect, labelRes) ->
                                    FilterChip(
                                        selected = state.cropAspect == aspect,
                                        onClick = { viewModel.setCropAspect(aspect) },
                                        label = { Text(stringResource(labelRes)) },
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { viewModel.rotate90() }) {
                                    Icon(Icons.Filled.Rotate90DegreesCw, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.crop_rotate))
                                }
                                OutlinedButton(onClick = { viewModel.toggleFlipH() }) {
                                    Icon(Icons.Filled.Flip, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.crop_flip_h))
                                }
                                OutlinedButton(onClick = { viewModel.toggleFlipV() }) {
                                    Text(stringResource(R.string.crop_flip_v))
                                }
                            }
                            LabeledSlider(
                                label = "${stringResource(R.string.crop_horizon)} (${state.horizonDegrees.roundToInt()}°)",
                                value = state.horizonDegrees,
                                range = -45f..45f,
                                onValueChange = { viewModel.previewState(state.copy(horizonDegrees = it)) },
                                onFinished = { viewModel.commitPreview() },
                            )
                        }
                    }

                    EditorTab.ADJUST -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LabeledSlider(
                                label = stringResource(R.string.adjust_brightness),
                                value = state.brightness,
                                range = -0.6f..0.6f,
                                onValueChange = { viewModel.previewState(state.copy(brightness = it)) },
                                onFinished = { viewModel.commitPreview() },
                            )
                            LabeledSlider(
                                label = stringResource(R.string.adjust_contrast),
                                value = state.contrast,
                                range = 0.5f..1.8f,
                                onValueChange = { viewModel.previewState(state.copy(contrast = it)) },
                                onFinished = { viewModel.commitPreview() },
                            )
                            LabeledSlider(
                                label = stringResource(R.string.adjust_saturation),
                                value = state.saturation,
                                range = 0f..2f,
                                onValueChange = { viewModel.previewState(state.copy(saturation = it)) },
                                onFinished = { viewModel.commitPreview() },
                            )
                            LabeledSlider(
                                label = stringResource(R.string.adjust_warmth),
                                value = state.warmth,
                                range = -1f..1f,
                                onValueChange = { viewModel.previewState(state.copy(warmth = it)) },
                                onFinished = { viewModel.commitPreview() },
                            )
                            LabeledSlider(
                                label = stringResource(R.string.adjust_sharpness),
                                value = state.sharpness,
                                range = 0f..1f,
                                onValueChange = { viewModel.previewState(state.copy(sharpness = it)) },
                                onFinished = { viewModel.commitPreview() },
                            )
                            LabeledSlider(
                                label = stringResource(R.string.adjust_vignette),
                                value = state.vignette,
                                range = 0f..1f,
                                onValueChange = { viewModel.previewState(state.copy(vignette = it)) },
                                onFinished = { viewModel.commitPreview() },
                            )
                        }
                    }

                    EditorTab.FILTERS -> {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(vertical = 12.dp),
                        ) {
                            listOf(
                                EditFilterPreset.ORIGINAL to R.string.filter_original,
                                EditFilterPreset.VIVID to R.string.filter_vivid,
                                EditFilterPreset.WARM to R.string.filter_warm,
                                EditFilterPreset.COOL to R.string.filter_cool,
                                EditFilterPreset.BW to R.string.filter_bw,
                                EditFilterPreset.VINTAGE to R.string.filter_vintage,
                                EditFilterPreset.DRAMATIC to R.string.filter_contrast,
                                EditFilterPreset.CINEMA to R.string.filter_cinematic,
                            ).forEach { (preset, labelRes) ->
                                FilterChip(
                                    selected = state.filterPreset == preset,
                                    onClick = { viewModel.setFilterPreset(preset) },
                                    label = { Text(stringResource(labelRes)) },
                                )
                            }
                        }
                    }

                    EditorTab.MARKUP -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                            ) {
                                listOf(
                                    MarkupTool.BRUSH to R.string.markup_brush,
                                    MarkupTool.HIGHLIGHTER to R.string.markup_highlighter,
                                    MarkupTool.MOSAIC to R.string.markup_mosaic,
                                    MarkupTool.ERASER to R.string.markup_eraser,
                                ).forEach { (tool, labelRes) ->
                                    FilterChip(
                                        selected = activeMarkupTool == tool,
                                        onClick = { activeMarkupTool = tool },
                                        label = { Text(stringResource(labelRes)) },
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                EditorColorPalette.colors.forEach { c ->
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(c)
                                            .border(
                                                width = if (activeColor == c) 3.dp else 1.dp,
                                                color = if (activeColor == c) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                shape = CircleShape,
                                            )
                                            .clickable { activeColor = c },
                                    )
                                }
                            }
                            LabeledSlider(
                                label = stringResource(R.string.markup_size),
                                value = strokeWidthFraction,
                                range = 0.008f..0.07f,
                                onValueChange = { strokeWidthFraction = it },
                                onFinished = {},
                            )
                        }
                    }

                    EditorTab.TEXT -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Button(onClick = { showAddTextDialog = true }) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.text_add))
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                EditorColorPalette.colors.forEach { c ->
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(c)
                                            .border(
                                                width = if (activeColor == c) 3.dp else 1.dp,
                                                color = if (activeColor == c) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                shape = CircleShape,
                                            )
                                            .clickable { activeColor = c },
                                    )
                                }
                            }
                            val selectedOverlay = state.textOverlays.firstOrNull { it.id == selectedTextId }
                            if (selectedOverlay != null) {
                                LabeledSlider(
                                    label = stringResource(R.string.text_scale),
                                    value = selectedOverlay.scale,
                                    range = 0.6f..2.5f,
                                    onValueChange = {
                                        viewModel.updateTextOverlay(selectedOverlay.id, scale = it)
                                    },
                                    onFinished = { viewModel.commitPreview() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddTextDialog) {
        AlertDialog(
            onDismissRequest = { showAddTextDialog = false },
            title = { Text(stringResource(R.string.text_add)) },
            text = {
                OutlinedTextField(
                    value = pendingTextInput,
                    onValueChange = { pendingTextInput = it },
                    placeholder = { Text(stringResource(R.string.text_hint)) },
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.addTextOverlay(pendingTextInput, activeColor.toArgb())
                        pendingTextInput = ""
                        showAddTextDialog = false
                    },
                ) {
                    Text(stringResource(R.string.common_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddTextDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onFinished: () -> Unit,
) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            onValueChangeFinished = onFinished,
        )
    }
}

@Composable
private fun CropOverlay(
    cropRect: NormalizedCropRect,
    onCropChange: (NormalizedCropRect) -> Unit,
    onCropCommit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val frameColor = MaterialTheme.colorScheme.primary
    val scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f)

    Canvas(
        modifier = modifier.pointerInput(cropRect) {
            detectDragGestures(
                onDragEnd = { onCropCommit() },
            ) { change, drag ->
                change.consume()
                val w = size.width.toFloat().coerceAtLeast(1f)
                val h = size.height.toFloat().coerceAtLeast(1f)
                val nx = change.position.x / w
                val ny = change.position.y / h
                val dx = drag.x / w
                val dy = drag.y / h

                // Drag nearest edge or move entire crop box if inside center
                val distL = kotlin.math.abs(nx - cropRect.left)
                val distR = kotlin.math.abs(nx - cropRect.right)
                val distT = kotlin.math.abs(ny - cropRect.top)
                val distB = kotlin.math.abs(ny - cropRect.bottom)
                val threshold = 0.08f

                var l = cropRect.left
                var t = cropRect.top
                var r = cropRect.right
                var b = cropRect.bottom

                when {
                    distL < threshold -> l = (l + dx).coerceIn(0f, r - 0.15f)
                    distR < threshold -> r = (r + dx).coerceIn(l + 0.15f, 1f)
                    distT < threshold -> t = (t + dy).coerceIn(0f, b - 0.15f)
                    distB < threshold -> b = (b + dy).coerceIn(t + 0.15f, 1f)
                    else -> {
                        val cw = r - l
                        val ch = b - t
                        l = (l + dx).coerceIn(0f, 1f - cw)
                        r = l + cw
                        t = (t + dy).coerceIn(0f, 1f - ch)
                        b = t + ch
                    }
                }
                onCropChange(NormalizedCropRect(l, t, r, b))
            }
        },
    ) {
        val l = cropRect.left * size.width
        val t = cropRect.top * size.height
        val r = cropRect.right * size.width
        val b = cropRect.bottom * size.height

        // Dim outside crop
        drawRect(scrimColor, Offset.Zero, Size(size.width, t))
        drawRect(scrimColor, Offset(0f, b), Size(size.width, size.height - b))
        drawRect(scrimColor, Offset(0f, t), Size(l, b - t))
        drawRect(scrimColor, Offset(r, t), Size(size.width - r, b - t))

        // Crop border
        drawRect(
            color = frameColor,
            topLeft = Offset(l, t),
            size = Size(r - l, b - t),
            style = Stroke(width = 3.dp.toPx()),
        )
    }
}
