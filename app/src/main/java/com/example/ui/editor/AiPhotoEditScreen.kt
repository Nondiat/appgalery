package com.example.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.ExpandAspectRatio
import com.example.domain.model.ExpandSides
import com.example.ui.components.CloudConsentDialog
import kotlinx.coroutines.launch
import kotlin.math.min

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiPhotoEditScreen(
    viewModel: AiPhotoEditViewModel,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    var brushFraction by remember { mutableFloatStateOf(0.05f) }
    val activeStroke = remember { mutableStateListOf<Offset>() }
    var showOriginalCompare by remember { mutableStateOf(false) }
    var showConsentDialog by remember { mutableStateOf(false) }

    val triggerRun: () -> Unit = {
        if (!settings.cloudAiConsentAccepted) {
            showConsentDialog = true
        } else {
            viewModel.runProcessing()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (viewModel.mode == AiEditMode.ERASER) R.string.ai_eraser_title
                            else R.string.ai_expand_title,
                        ),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (uiState.resultBitmap != null) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onPress = {
                                            showOriginalCompare = true
                                            tryAwaitRelease()
                                            showOriginalCompare = false
                                        },
                                    )
                                }
                                .testTag("ai_compare_button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Filled.Compare, contentDescription = stringResource(R.string.editor_compare))
                        }
                    } else if (viewModel.mode == AiEditMode.ERASER && uiState.strokes.isNotEmpty()) {
                        IconButton(onClick = { viewModel.clearMask() }) {
                            Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.editor_reset))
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
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                contentAlignment = Alignment.Center,
            ) {
                val orig = uiState.originalBitmap
                val res = uiState.resultBitmap
                val displayBmp = if (res != null && !showOriginalCompare) res else orig

                if (uiState.isLoadingImage || displayBmp == null) {
                    CircularProgressIndicator()
                } else {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val boxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                        val boxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                        val fitScale = min(boxW / displayBmp.width, boxH / displayBmp.height)
                        val dispW = (displayBmp.width * fitScale).coerceAtLeast(1f)
                        val dispH = (displayBmp.height * fitScale).coerceAtLeast(1f)
                        val density = LocalDensity.current

                        Box(
                            modifier = Modifier.size(
                                width = with(density) { dispW.toDp() },
                                height = with(density) { dispH.toDp() },
                            ),
                        ) {
                            Image(
                                bitmap = displayBmp.asImageBitmap(),
                                contentDescription = uiState.mediaItem?.displayName,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )

                            if (viewModel.mode == AiEditMode.ERASER && res == null && !uiState.isProcessing) {
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .pointerInput(brushFraction) {
                                            detectDragGestures(
                                                onDragStart = { start ->
                                                    activeStroke.clear()
                                                    activeStroke.add(
                                                        Offset(
                                                            (start.x / dispW).coerceIn(0f, 1f),
                                                            (start.y / dispH).coerceIn(0f, 1f),
                                                        ),
                                                    )
                                                },
                                                onDrag = { change, _ ->
                                                    change.consume()
                                                    activeStroke.add(
                                                        Offset(
                                                            (change.position.x / dispW).coerceIn(0f, 1f),
                                                            (change.position.y / dispH).coerceIn(0f, 1f),
                                                        ),
                                                    )
                                                },
                                                onDragEnd = {
                                                    viewModel.addMaskStroke(activeStroke.toList(), brushFraction)
                                                    activeStroke.clear()
                                                },
                                                onDragCancel = { activeStroke.clear() },
                                            )
                                        },
                                ) {
                                    val minSide = min(size.width, size.height)
                                    val maskColor = Color(0xAAFF2D2D)
                                    val drawList: (List<Offset>, Float) -> Unit = { pts, frac ->
                                        if (pts.isNotEmpty()) {
                                            val p = Path().apply {
                                                pts.forEachIndexed { idx, pt ->
                                                    val x = pt.x * size.width
                                                    val y = pt.y * size.height
                                                    if (idx == 0) moveTo(x, y) else lineTo(x, y)
                                                }
                                            }
                                            drawPath(
                                                path = p,
                                                color = maskColor,
                                                style = Stroke(
                                                    width = (frac * minSide).coerceAtLeast(10f),
                                                    cap = StrokeCap.Round,
                                                    join = StrokeJoin.Round,
                                                ),
                                            )
                                        }
                                    }
                                    uiState.strokes.forEach { drawList(it.points, it.widthFraction) }
                                    if (activeStroke.isNotEmpty()) drawList(activeStroke, brushFraction)
                                }
                            }
                        }
                    }
                }

                if (uiState.isProcessing) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.ai_processing),
                                color = MaterialTheme.colorScheme.inverseOnSurface,
                            )
                        }
                    }
                }
            }

            // Bottom controls
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                uiState.errorMessage?.let { err ->
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                if (uiState.resultBitmap != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.discardResult() },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.ai_cancel))
                        }
                        Button(
                            onClick = {
                                scope.launch {
                                    val saved = viewModel.applyAndSave()
                                    onShowMessage(
                                        context.getString(
                                            if (saved) R.string.editor_saved_copy else R.string.editor_save_error,
                                        ),
                                    )
                                    if (saved) onBack()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("ai_apply_button"),
                        ) {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.ai_apply))
                        }
                    }
                } else {
                    if (viewModel.mode == AiEditMode.ERASER) {
                        Text(
                            text = stringResource(R.string.ai_eraser_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Slider(
                            value = brushFraction,
                            onValueChange = { brushFraction = it },
                            valueRange = 0.02f..0.12f,
                        )
                        Button(
                            onClick = triggerRun,
                            enabled = uiState.strokes.isNotEmpty() && !uiState.isProcessing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ai_eraser_run_button"),
                        ) {
                            Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.ai_eraser_run))
                        }
                    } else {
                        Text(stringResource(R.string.ai_expand_aspect), style = MaterialTheme.typography.labelLarge)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        ) {
                            ExpandAspectRatio.entries.forEach { aspect ->
                                FilterChip(
                                    selected = uiState.targetAspect == aspect,
                                    onClick = { viewModel.setAspectRatio(aspect) },
                                    label = { Text(aspect.label) },
                                )
                            }
                        }
                        Text(stringResource(R.string.ai_expand_sides), style = MaterialTheme.typography.labelLarge)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        ) {
                            listOf(
                                ExpandSides.ALL to R.string.ai_expand_all,
                                ExpandSides.HORIZONTAL to R.string.ai_expand_horizontal,
                                ExpandSides.VERTICAL to R.string.ai_expand_vertical,
                            ).forEach { (sides, labelRes) ->
                                FilterChip(
                                    selected = uiState.expandSides == sides,
                                    onClick = { viewModel.setExpandSides(sides) },
                                    label = { Text(stringResource(labelRes)) },
                                )
                            }
                        }
                        Button(
                            onClick = triggerRun,
                            enabled = !uiState.isProcessing && uiState.originalBitmap != null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ai_expand_run_button"),
                        ) {
                            Text(stringResource(R.string.ai_expand_run))
                        }
                    }
                }
            }
        }
    }

    if (showConsentDialog) {
        CloudConsentDialog(
            onConfirm = {
                viewModel.acceptConsent()
                showConsentDialog = false
                viewModel.runProcessing()
            },
            onDismiss = { showConsentDialog = false },
        )
    }
}
