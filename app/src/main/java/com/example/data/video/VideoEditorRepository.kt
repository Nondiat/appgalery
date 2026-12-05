package com.example.data.video

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.data.mediastore.MediaStoreRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import kotlin.math.roundToInt

sealed interface VideoExportEvent {
    data class Progress(val percent: Int) : VideoExportEvent
    data class Completed(val outputUri: Uri) : VideoExportEvent
    data class Error(val message: String) : VideoExportEvent
}

@OptIn(UnstableApi::class)
private class VolumeAudioProcessor(private val gain: Float) : BaseAudioProcessor() {
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return if (inputAudioFormat.encoding == androidx.media3.common.C.ENCODING_PCM_16BIT) {
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val out = replaceOutputBuffer(remaining)
        while (inputBuffer.remaining() >= 2) {
            val sample = inputBuffer.short
            val scaled = (sample * gain).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out.putShort(scaled.toShort())
        }
        out.flip()
    }
}

class VideoEditorRepository(
    private val context: Context,
    private val mediaStoreRepository: MediaStoreRepository,
) {
    @OptIn(UnstableApi::class)
    fun exportEditedVideo(
        sourceUri: Uri,
        startMs: Long,
        endMs: Long,
        muteAudio: Boolean,
        volumeGain: Float,
    ): Flow<VideoExportEvent> = callbackFlow {
        val mainHandler = Handler(Looper.getMainLooper())
        val outFile = File(context.cacheDir, "video_edit_${System.currentTimeMillis()}.mp4")
        var transformer: Transformer? = null
        var stopped = false

        val progressHolder = ProgressHolder()
        val progressRunnable = object : Runnable {
            override fun run() {
                if (stopped) return
                val t = transformer ?: return
                val state = t.getProgress(progressHolder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    trySend(VideoExportEvent.Progress(progressHolder.progress))
                }
                if (state != Transformer.PROGRESS_STATE_NOT_STARTED && !stopped) {
                    mainHandler.postDelayed(this, 250L)
                }
            }
        }

        mainHandler.post {
            val clipping = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(startMs.coerceAtLeast(0L))
                .setEndPositionMs(endMs.coerceAtLeast(startMs + 200L))
                .build()

            val mediaItem = MediaItem.Builder()
                .setUri(sourceUri)
                .setClippingConfiguration(clipping)
                .build()

            val audioProcessors = if (!muteAudio && kotlin.math.abs(volumeGain - 1f) > 0.02f) {
                listOf(VolumeAudioProcessor(volumeGain.coerceIn(0f, 2f)))
            } else {
                emptyList()
            }

            val editedItem = EditedMediaItem.Builder(mediaItem)
                .setRemoveAudio(muteAudio)
                .setEffects(Effects(audioProcessors, emptyList()))
                .build()

            val listener = object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    stopped = true
                    mainHandler.removeCallbacks(progressRunnable)
                    launch {
                        val savedUri = saveMp4ToMediaStore(outFile)
                        outFile.delete()
                        if (savedUri != null) {
                            trySend(VideoExportEvent.Completed(savedUri))
                        } else {
                            trySend(VideoExportEvent.Error("Failed to save exported video"))
                        }
                        close()
                    }
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    stopped = true
                    mainHandler.removeCallbacks(progressRunnable)
                    outFile.delete()
                    trySend(VideoExportEvent.Error(exportException.localizedMessage ?: "Export error"))
                    close()
                }
            }

            val built = Transformer.Builder(context)
                .addListener(listener)
                .build()
            transformer = built
            built.start(editedItem, outFile.absolutePath)
            mainHandler.postDelayed(progressRunnable, 250L)
        }

        awaitClose {
            stopped = true
            mainHandler.post {
                mainHandler.removeCallbacks(progressRunnable)
                transformer?.cancel()
            }
        }
    }

    private suspend fun saveMp4ToMediaStore(file: File): Uri? = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext null
        val fileName = "VID_EDIT_${System.currentTimeMillis()}.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Gallery")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext null

        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                FileInputStream(file).use { input -> input.copyTo(out, bufferSize = 64 * 1024) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) },
                    null,
                    null,
                )
            }
            true
        }.getOrDefault(false)

        if (!ok) {
            runCatching { context.contentResolver.delete(uri, null, null) }
            return@withContext null
        }

        mediaStoreRepository.notifyMediaChanged()
        uri
    }
}
