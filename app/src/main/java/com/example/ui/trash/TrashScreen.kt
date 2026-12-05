package com.example.ui.trash

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.TrashedMediaItem
import com.example.ui.components.EmptyStateView
import com.example.ui.components.MediaThumbnailCard
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(
    viewModel: TrashViewModel,
    widthSizeClass: WindowWidthSizeClass,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var pendingRestore by remember { mutableStateOf<List<TrashedMediaItem>>(emptyList()) }
    var pendingDelete by remember { mutableStateOf<List<TrashedMediaItem>>(emptyList()) }
    var confirmDeleteDialogItems by remember { mutableStateOf<List<TrashedMediaItem>?>(null) }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            scope.launch { viewModel.onRestoreConfirmed(pendingRestore) }
        }
        pendingRestore = emptyList()
    }

    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            scope.launch { viewModel.onPermanentDeleteConfirmed(pendingDelete) }
        }
        pendingDelete = emptyList()
    }

    val columns = when (widthSizeClass) {
        WindowWidthSizeClass.Compact -> 3
        WindowWidthSizeClass.Medium -> 5
        else -> 6
    }

    val isSelectionMode = uiState.selectedIds.isNotEmpty()
    val selectedItems = uiState.items.filter { it.media.id in uiState.selectedIds }

    Scaffold(
        modifier = modifier,
        topBar = {
            if (isSelectionMode) {
                TopAppBar(
                    title = { Text(stringResource(R.string.selected_count, selectedItems.size)) },
                    navigationIcon = {
                        IconButton(onClick = { viewModel.clearSelection() }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_clear_selection))
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                scope.launch {
                                    pendingRestore = selectedItems
                                    val pi = viewModel.requestRestore(selectedItems)
                                    if (pi != null) {
                                        restoreLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                                    } else {
                                        viewModel.onRestoreConfirmed(selectedItems)
                                    }
                                }
                            },
                            modifier = Modifier.testTag("trash_restore_button"),
                        ) {
                            Icon(Icons.Filled.RestoreFromTrash, contentDescription = stringResource(R.string.trash_restore))
                        }
                        IconButton(
                            onClick = { confirmDeleteDialogItems = selectedItems },
                            modifier = Modifier.testTag("trash_delete_forever_button"),
                        ) {
                            Icon(Icons.Filled.DeleteForever, contentDescription = stringResource(R.string.trash_delete_forever))
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text(stringResource(R.string.trash_title)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                        }
                    },
                    actions = {
                        if (uiState.items.isNotEmpty()) {
                            TextButton(
                                onClick = { confirmDeleteDialogItems = uiState.items },
                                modifier = Modifier.testTag("trash_empty_button"),
                            ) {
                                Text(stringResource(R.string.trash_empty_action))
                            }
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            Text(
                text = stringResource(R.string.trash_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )

            if (uiState.expiredItems.isNotEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.trash_expired_banner, uiState.expiredItems.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val exp = uiState.expiredItems
                                scope.launch {
                                    pendingDelete = exp
                                    val pi = viewModel.requestPermanentDelete(exp)
                                    if (pi != null) {
                                        deleteLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                                    } else {
                                        viewModel.onPermanentDeleteConfirmed(exp)
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                        ) {
                            Text(stringResource(R.string.trash_remove_expired))
                        }
                    }
                }
            }

            if (!uiState.isLoading && uiState.items.isEmpty()) {
                EmptyStateView(
                    icon = Icons.Filled.DeleteOutline,
                    title = stringResource(R.string.trash_empty_title),
                    subtitle = stringResource(R.string.trash_empty_subtitle),
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(uiState.items, key = { it.media.id }) { trashed ->
                        val badge = if (trashed.isExpired) {
                            stringResource(R.string.trash_expired)
                        } else {
                            stringResource(R.string.trash_days_left, trashed.daysRemaining)
                        }
                        MediaThumbnailCard(
                            item = trashed.media,
                            isSelectionMode = isSelectionMode,
                            isSelected = trashed.media.id in uiState.selectedIds,
                            badgeText = badge,
                            onClick = {
                                viewModel.toggleSelection(trashed.media.id)
                            },
                            onLongClick = {
                                viewModel.toggleSelection(trashed.media.id)
                            },
                        )
                    }
                }
            }
        }
    }

    confirmDeleteDialogItems?.let { itemsToDelete ->
        AlertDialog(
            onDismissRequest = { confirmDeleteDialogItems = null },
            title = { Text(stringResource(R.string.trash_delete_forever)) },
            text = { Text(stringResource(R.string.trash_confirm_permanent)) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDeleteDialogItems = null
                        scope.launch {
                            pendingDelete = itemsToDelete
                            val pi = viewModel.requestPermanentDelete(itemsToDelete)
                            if (pi != null) {
                                deleteLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                            } else {
                                viewModel.onPermanentDeleteConfirmed(itemsToDelete)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.trash_delete_forever))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { confirmDeleteDialogItems = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}
