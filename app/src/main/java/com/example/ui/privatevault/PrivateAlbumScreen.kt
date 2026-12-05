package com.example.ui.privatevault

import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.domain.model.PrivateMediaItem
import com.example.ui.components.EmptyStateView
import com.example.ui.components.MediaThumbnailBitmapCard
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivateAlbumScreen(
    viewModel: PrivateAlbumViewModel,
    widthSizeClass: WindowWidthSizeClass,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    val isUnlocked by viewModel.isUnlocked.collectAsStateWithLifecycle()
    val items by viewModel.items.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    var viewingItem by remember { mutableStateOf<PrivateMediaItem?>(null) }

    // Enforce FLAG_SECURE on all Private Album screens
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    val launchBiometricAuth: () -> Unit = {
        val fragActivity = activity as? FragmentActivity
        if (fragActivity == null) {
            onShowMessage(context.getString(R.string.private_auth_failed))
        } else {
            val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL

            val manager = BiometricManager.from(fragActivity)
            if (manager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS) {
                val executor = ContextCompat.getMainExecutor(fragActivity)
                val prompt = BiometricPrompt(
                    fragActivity,
                    executor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            viewModel.setUnlocked(true)
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            onShowMessage(errString.toString())
                        }
                    },
                )
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle(context.getString(R.string.private_title))
                    .setSubtitle(context.getString(R.string.private_locked_subtitle))
                    .setAllowedAuthenticators(authenticators)
                    .build()
                prompt.authenticate(info)
            } else {
                // Device has no lock screen configured
                viewModel.setUnlocked(true)
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!isUnlocked && settings.privateAlbumWarned) {
            launchBiometricAuth()
        }
    }

    if (!settings.privateAlbumWarned) {
        AlertDialog(
            onDismissRequest = onBack,
            icon = { Icon(Icons.Filled.Warning, contentDescription = null) },
            title = { Text(stringResource(R.string.private_warning_title)) },
            text = { Text(stringResource(R.string.private_warning_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.acknowledgeUninstallWarning()
                        launchBiometricAuth()
                    },
                    modifier = Modifier.testTag("private_warning_ack_button"),
                ) {
                    Text(stringResource(R.string.private_warning_ack))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = onBack) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    val columns = when (widthSizeClass) {
        WindowWidthSizeClass.Compact -> 3
        WindowWidthSizeClass.Medium -> 5
        else -> 6
    }

    val currentViewing = viewingItem
    if (currentViewing != null) {
        PrivateItemViewer(
            item = currentViewing,
            viewModel = viewModel,
            onBack = { viewingItem = null },
            onRestore = {
                scope.launch {
                    val ok = viewModel.restoreToGallery(currentViewing)
                    viewingItem = null
                    if (ok) onShowMessage(context.getString(R.string.private_exported))
                }
            },
            onDeleteForever = {
                viewModel.deletePermanently(currentViewing)
                viewingItem = null
            },
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.private_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (!isUnlocked) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                        .width(340.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(72.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(36.dp),
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.private_locked_title),
                        style = MaterialTheme.typography.headlineSmall,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = stringResource(R.string.private_locked_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = launchBiometricAuth,
                        modifier = Modifier.testTag("private_unlock_button"),
                    ) {
                        Text(stringResource(R.string.private_unlock))
                    }
                }
            } else if (items.isEmpty()) {
                EmptyStateView(
                    icon = Icons.Filled.Lock,
                    title = stringResource(R.string.private_title),
                    subtitle = stringResource(R.string.private_empty),
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(items, key = { it.id }) { privateItem ->
                        val thumb by produceState<Bitmap?>(initialValue = null, privateItem.id) {
                            value = viewModel.loadThumbnail(privateItem)
                        }
                        MediaThumbnailBitmapCard(
                            bitmap = thumb,
                            contentDescription = privateItem.originalName,
                            isVideo = privateItem.isVideo,
                            durationMs = privateItem.durationMs,
                            isFavorite = false,
                            isSelectionMode = false,
                            isSelected = false,
                            onClick = { viewingItem = privateItem },
                            onLongClick = {},
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrivateItemViewer(
    item: PrivateMediaItem,
    viewModel: PrivateAlbumViewModel,
    onBack: () -> Unit,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
) {
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(item.originalName) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    IconButton(onClick = onRestore) {
                        Icon(Icons.Filled.Restore, contentDescription = stringResource(R.string.private_export))
                    }
                    IconButton(onClick = onDeleteForever) {
                        Icon(
                            Icons.Filled.DeleteForever,
                            contentDescription = stringResource(R.string.trash_delete_forever),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) {
            if (!item.isVideo) {
                val bmp by produceState<Bitmap?>(initialValue = null, item.id) {
                    value = viewModel.loadFullBitmap(item)
                }
                if (bmp != null) {
                    Image(
                        bitmap = bmp!!.asImageBitmap(),
                        contentDescription = item.originalName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    CircularProgressIndicator()
                }
            } else {
                var tempFile by remember { mutableStateOf<File?>(null) }
                LaunchedEffect(item.id) {
                    tempFile = viewModel.prepareVideoTempFile(item)
                }
                DisposableEffect(item.id) {
                    onDispose {
                        tempFile?.delete()
                    }
                }
                val file = tempFile
                if (file != null) {
                    val exoPlayer = remember(file.absolutePath) {
                        ExoPlayer.Builder(context).build().apply {
                            setMediaItem(ExoMediaItem.fromUri(Uri.fromFile(file)))
                            prepare()
                            playWhenReady = true
                        }
                    }
                    DisposableEffect(exoPlayer) {
                        onDispose { exoPlayer.release() }
                    }
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer
                                useController = true
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    CircularProgressIndicator()
                }
            }
        }
    }
}
