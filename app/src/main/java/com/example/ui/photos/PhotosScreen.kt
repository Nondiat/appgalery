package com.example.ui.photos

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import com.example.R
import com.example.domain.model.AlbumType
import com.example.domain.model.MediaItem
import com.example.domain.model.MediaSortOrder
import com.example.domain.model.PhotoGroupMode
import com.example.ui.components.EmptyStateView
import com.example.ui.components.MediaThumbnailCard
import com.example.ui.components.PartialAccessBanner
import kotlinx.coroutines.launch

private sealed interface PhotoGridEntry {
    data class Header(val title: String, val key: String) : PhotoGridEntry
    data class Item(val media: MediaItem, val sectionTitle: String) : PhotoGridEntry
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotosScreen(
    viewModel: PhotosViewModel,
    title: String,
    widthSizeClass: WindowWidthSizeClass,
    isPartialAccess: Boolean,
    showBackButton: Boolean = false,
    onBack: () -> Unit = {},
    onSelectMoreMedia: () -> Unit,
    onOpenSettings: () -> Unit,
    onMediaClick: (MediaItem) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selectedIds.collectAsStateWithLifecycle()
    val pagingItems = viewModel.pagedMedia.collectAsLazyPagingItems()
    val gridState = rememberLazyGridState()

    var showSortMenu by remember { mutableStateOf(false) }
    var pendingTrashItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var pendingDeletedIds by remember { mutableStateOf<List<Long>>(emptyList()) }

    val trashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            scope.launch { viewModel.onTrashConfirmed(pendingTrashItems) }
        }
        pendingTrashItems = emptyList()
    }

    val favoriteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            viewModel.onFavoriteConfirmed()
        }
    }

    val deleteAfterPrivateLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            viewModel.refresh()
            onShowMessage(context.getString(R.string.private_moved))
        }
        pendingDeletedIds = emptyList()
    }

    val snapshotItems = pagingItems.itemSnapshotList.items
    val isSelectionMode = selectedIds.isNotEmpty()

    val gridEntries by remember(snapshotItems, settings.photoGroupMode, settings.mediaSortOrder) {
        derivedStateOf {
            if (snapshotItems.isEmpty()) return@derivedStateOf emptyList()
            val showGroupHeaders = settings.mediaSortOrder == MediaSortOrder.DATE_DESC ||
                settings.mediaSortOrder == MediaSortOrder.DATE_ASC

            if (!showGroupHeaders) {
                snapshotItems.map { PhotoGridEntry.Item(it, "") }
            } else {
                val entries = mutableListOf<PhotoGridEntry>()
                var currentHeader: String? = null
                snapshotItems.forEach { item ->
                    val section = viewModel.formatSectionTitle(
                        item.effectiveTimestampMs,
                        settings.photoGroupMode,
                    )
                    if (section != currentHeader) {
                        currentHeader = section
                        entries += PhotoGridEntry.Header(section, "hdr_${section}_${item.id}")
                    }
                    entries += PhotoGridEntry.Item(item, section)
                }
                entries
            }
        }
    }

    val stickyHeaderTitle by remember(gridEntries) {
        derivedStateOf {
            val firstIdx = gridState.firstVisibleItemIndex
            when (val entry = gridEntries.getOrNull(firstIdx)) {
                is PhotoGridEntry.Header -> entry.title
                is PhotoGridEntry.Item -> entry.sectionTitle
                null -> ""
            }
        }
    }

    val columns = when (widthSizeClass) {
        WindowWidthSizeClass.Compact -> 3
        WindowWidthSizeClass.Medium -> 5
        else -> 6
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            if (isSelectionMode) {
                TopAppBar(
                    title = {
                        Text(stringResource(R.string.selected_count, selectedIds.size))
                    },
                    navigationIcon = {
                        IconButton(onClick = { viewModel.clearSelection() }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_clear_selection))
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { viewModel.selectAll(snapshotItems.map { it.id }) },
                            modifier = Modifier.testTag("select_all_button"),
                        ) {
                            Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.action_select_all))
                        }
                        val selectedItems = snapshotItems.filter { it.id in selectedIds }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    val allFav = selectedItems.all { it.isFavorite }
                                    val pi = viewModel.requestFavoriteSelected(selectedItems, !allFav)
                                    if (pi != null) {
                                        favoriteLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                                    }
                                }
                            },
                        ) {
                            Icon(Icons.Filled.Favorite, contentDescription = stringResource(R.string.action_favorite))
                        }
                        IconButton(
                            onClick = {
                                if (selectedItems.isNotEmpty()) {
                                    val shareIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                        type = "*/*"
                                        putParcelableArrayListExtra(
                                            Intent.EXTRA_STREAM,
                                            ArrayList(selectedItems.map { it.uri }),
                                        )
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(
                                        Intent.createChooser(shareIntent, context.getString(R.string.action_share)),
                                    )
                                }
                            },
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.action_share))
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    pendingDeletedIds = selectedItems.map { it.id }
                                    val pi = viewModel.moveSelectedToPrivate(selectedItems)
                                    if (pi != null) {
                                        deleteAfterPrivateLauncher.launch(
                                            IntentSenderRequest.Builder(pi.intentSender).build(),
                                        )
                                    } else {
                                        onShowMessage(context.getString(R.string.private_moved))
                                    }
                                }
                            },
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.action_move_to_private))
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    pendingTrashItems = selectedItems
                                    val pi = viewModel.requestTrashSelected(selectedItems)
                                    if (pi != null) {
                                        trashLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                                    }
                                }
                            },
                            modifier = Modifier.testTag("delete_selected_button"),
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_move_to_trash))
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = {
                        Text(
                            text = title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        if (showBackButton) {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.action_back),
                                )
                            }
                        }
                    },
                    actions = {
                        Box {
                            IconButton(
                                onClick = { showSortMenu = true },
                                modifier = Modifier.testTag("sort_menu_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Sort,
                                    contentDescription = stringResource(R.string.sort_title),
                                )
                            }
                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false },
                            ) {
                                val options = listOf(
                                    MediaSortOrder.DATE_DESC to R.string.sort_date_desc,
                                    MediaSortOrder.DATE_ASC to R.string.sort_date_asc,
                                    MediaSortOrder.SIZE_DESC to R.string.sort_size_desc,
                                    MediaSortOrder.NAME_ASC to R.string.sort_name_asc,
                                )
                                options.forEach { (order, labelRes) ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(labelRes)) },
                                        onClick = {
                                            viewModel.setSortOrder(order)
                                            showSortMenu = false
                                        },
                                    )
                                }
                            }
                        }
                        if (!showBackButton) {
                            IconButton(
                                onClick = onOpenSettings,
                                modifier = Modifier.testTag("settings_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Settings,
                                    contentDescription = stringResource(R.string.settings_title),
                                )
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
            if (isPartialAccess) {
                PartialAccessBanner(onSelectMore = onSelectMoreMedia)
            }

            if (settings.mediaSortOrder == MediaSortOrder.DATE_DESC ||
                settings.mediaSortOrder == MediaSortOrder.DATE_ASC
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    val modes = listOf(
                        PhotoGroupMode.DAYS to R.string.view_days,
                        PhotoGroupMode.MONTHS to R.string.view_months,
                        PhotoGroupMode.YEARS to R.string.view_years,
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        modes.forEachIndexed { idx, (mode, labelRes) ->
                            SegmentedButton(
                                shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                                selected = settings.photoGroupMode == mode,
                                onClick = { viewModel.setGroupMode(mode) },
                                modifier = Modifier.testTag("group_mode_${mode.name.lowercase()}"),
                            ) {
                                Text(stringResource(labelRes))
                            }
                        }
                    }
                }
            }

            val isInitialLoading = pagingItems.loadState.refresh is LoadState.Loading && snapshotItems.isEmpty()
            if (!isInitialLoading && snapshotItems.isEmpty()) {
                EmptyStateView(
                    icon = Icons.Filled.PhotoLibrary,
                    title = stringResource(R.string.empty_photos_title),
                    subtitle = stringResource(R.string.empty_photos_subtitle),
                )
            } else {
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = gridState,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(
                            count = gridEntries.size,
                            key = { idx ->
                                when (val e = gridEntries[idx]) {
                                    is PhotoGridEntry.Header -> e.key
                                    is PhotoGridEntry.Item -> e.media.id
                                }
                            },
                            span = { idx ->
                                when (gridEntries[idx]) {
                                    is PhotoGridEntry.Header -> GridItemSpan(maxLineSpan)
                                    is PhotoGridEntry.Item -> GridItemSpan(1)
                                }
                            },
                        ) { idx ->
                            when (val entry = gridEntries[idx]) {
                                is PhotoGridEntry.Header -> {
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 6.dp, vertical = 10.dp),
                                    )
                                }
                                is PhotoGridEntry.Item -> {
                                    // Trigger paging prefetch when scrolling near the end
                                    if (idx >= gridEntries.size - 12 && pagingItems.itemCount > 0) {
                                        pagingItems[pagingItems.itemCount - 1]
                                    }
                                    MediaThumbnailCard(
                                        item = entry.media,
                                        isSelectionMode = isSelectionMode,
                                        isSelected = entry.media.id in selectedIds,
                                        onClick = {
                                            if (isSelectionMode) {
                                                viewModel.toggleSelection(entry.media.id)
                                            } else {
                                                onMediaClick(entry.media)
                                            }
                                        },
                                        onLongClick = {
                                            viewModel.toggleSelection(entry.media.id)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (stickyHeaderTitle.isNotBlank() && gridState.firstVisibleItemIndex > 0) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                            tonalElevation = 2.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopStart),
                        ) {
                            Text(
                                text = stickyHeaderTitle,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
