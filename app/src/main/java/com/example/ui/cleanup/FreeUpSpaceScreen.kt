package com.example.ui.cleanup

import android.app.Activity
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.rememberMediaThumbnail
import com.example.domain.model.MediaItem
import com.example.ui.components.EmptyStateView
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FreeUpSpaceScreen(
    viewModel: FreeUpSpaceViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showConfirmDialog by remember { mutableStateOf(false) }

    val trashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            scope.launch { viewModel.onTrashConfirmed() }
        }
    }

    val selectedItems = viewModel.selectedItems()
    val selectedBytes = selectedItems.sumOf { it.sizeBytes }
    val selectedSizeStr = Formatter.formatFileSize(context, selectedBytes)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.cleanup_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
        bottomBar = {
            if (selectedItems.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                ) {
                    Button(
                        onClick = { showConfirmDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cleanup_trash_button"),
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.cleanup_move_selected_trash, selectedSizeStr))
                    }
                }
            }
        },
    ) { innerPadding ->
        val result = uiState.scanResult
        when {
            uiState.isScanning -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(stringResource(R.string.cleanup_scanning))
                    }
                }
            }
            result == null || (result.duplicateGroups.isEmpty() && result.largeVideos.isEmpty() && result.screenshots.isEmpty()) -> {
                EmptyStateView(
                    icon = Icons.Filled.CleaningServices,
                    title = stringResource(R.string.cleanup_title),
                    subtitle = stringResource(R.string.cleanup_empty),
                    modifier = Modifier.padding(innerPadding),
                )
            }
            else -> {
                val reclaimableStr = Formatter.formatFileSize(context, result.totalReclaimableBytes)
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(16.dp),
                            ) {
                                Icon(
                                    Icons.Filled.CleaningServices,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = stringResource(R.string.cleanup_total_reclaimable, reclaimableStr),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }

                    if (result.duplicateGroups.isNotEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.cleanup_duplicates),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        result.duplicateGroups.forEach { group ->
                            items(group.items, key = { "dup_${group.hash}_${it.id}" }) { media ->
                                CleanupMediaRow(
                                    item = media,
                                    checked = media.id in uiState.selectedIds,
                                    onToggle = { viewModel.toggleItem(media.id) },
                                )
                            }
                        }
                    }

                    if (result.largeVideos.isNotEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.cleanup_large_videos),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        items(result.largeVideos, key = { "vid_${it.id}" }) { media ->
                            CleanupMediaRow(
                                item = media,
                                checked = media.id in uiState.selectedIds,
                                onToggle = { viewModel.toggleItem(media.id) },
                            )
                        }
                    }

                    if (result.screenshots.isNotEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.cleanup_screenshots),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        items(result.screenshots, key = { "scr_${it.id}" }) { media ->
                            CleanupMediaRow(
                                item = media,
                                checked = media.id in uiState.selectedIds,
                                onToggle = { viewModel.toggleItem(media.id) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmDialog = false },
            title = { Text(stringResource(R.string.cleanup_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.cleanup_confirm_body,
                        selectedItems.size,
                        selectedSizeStr,
                    ),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmDialog = false
                        scope.launch {
                            val pi = viewModel.requestTrashSelected()
                            if (pi != null) {
                                trashLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.action_move_to_trash))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showConfirmDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun CleanupMediaRow(
    item: MediaItem,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    val context = LocalContext.current
    val thumb by rememberMediaThumbnail(item.uri, item.isVideo, sizePx = 160)

    ListItem(
        leadingContent = {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(MaterialTheme.shapes.small),
            ) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = item.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        },
        headlineContent = {
            Text(item.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = {
            Text(Formatter.formatFileSize(context, item.sizeBytes))
        },
        trailingContent = {
            Checkbox(checked = checked, onCheckedChange = { onToggle() })
        },
        modifier = Modifier.clickable(onClick = onToggle),
    )
}
