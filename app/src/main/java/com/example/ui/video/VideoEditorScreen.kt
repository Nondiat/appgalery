package com.example.ui.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.data.mediastore.MediaStoreRepository
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoEditorScreen(
    viewModel: VideoEditorViewModel,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(uiState.exportDone) {
        if (uiState.exportDone) {
            onShowMessage(context.getString(R.string.video_export_success))
            onBack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.video_editor_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        val item = uiState.mediaItem
        if (item == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        val exoPlayer = remember(item.uri) {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(ExoMediaItem.fromUri(item.uri))
                prepare()
            }
        }

        DisposableEffect(exoPlayer) {
            val listener = object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY && exoPlayer.duration > 0) {
                        viewModel.updateDurationIfKnown(exoPlayer.duration)
                    }
                }
            }
            exoPlayer.addListener(listener)
            onDispose {
                exoPlayer.removeListener(listener)
                exoPlayer.release()
            }
        }

        LaunchedEffect(uiState.muteAudio, uiState.volume) {
            exoPlayer.volume = if (uiState.muteAudio) 0f else uiState.volume.coerceIn(0f, 1f)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = true
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                val maxDur = uiState.durationMs.toFloat().coerceAtLeast(1000f)
                Text(
                    text = "${stringResource(R.string.video_trim)}: " +
                        "${MediaStoreRepository.formatDuration(uiState.startMs)} – " +
                        MediaStoreRepository.formatDuration(uiState.endMs),
                    style = MaterialTheme.typography.titleSmall,
                )
                RangeSlider(
                    value = uiState.startMs.toFloat()..uiState.endMs.toFloat().coerceAtLeast(uiState.startMs + 500f),
                    onValueChange = { range ->
                        viewModel.setTrimRange(range.start.toLong(), range.endInclusive.toLong())
                        exoPlayer.seekTo(range.start.toLong())
                    },
                    valueRange = 0f..maxDur,
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.video_mute), style = MaterialTheme.typography.bodyLarge)
                    Switch(
                        checked = uiState.muteAudio,
                        onCheckedChange = { viewModel.setMute(it) },
                        modifier = Modifier.testTag("video_mute_switch"),
                    )
                }

                if (!uiState.muteAudio) {
                    Text(
                        text = "${stringResource(R.string.video_volume)}: ${(uiState.volume * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Slider(
                        value = uiState.volume,
                        onValueChange = { viewModel.setVolume(it) },
                        valueRange = 0f..2f,
                    )
                }

                uiState.exportError?.let { err ->
                    Text(
                        text = stringResource(R.string.video_export_error, err),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                if (uiState.isExporting) {
                    Text(stringResource(R.string.video_exporting, uiState.exportProgress))
                    LinearProgressIndicator(
                        progress = { (uiState.exportProgress / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Button(
                        onClick = { viewModel.exportVideo() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("video_export_button"),
                    ) {
                        Text(stringResource(R.string.video_export))
                    }
                }
            }
        }
    }
}
