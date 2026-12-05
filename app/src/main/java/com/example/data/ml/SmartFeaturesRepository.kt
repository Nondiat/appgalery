package com.example.data.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.util.Log
import com.example.core.ThumbnailLoader
import com.example.data.mediastore.PhotoBitmapProcessor
import com.example.domain.model.CutoutBackgroundMode
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "SmartFeaturesRepo"

data class LabelResult(
    val text: String,
    val confidence: Float,
)

class SmartFeaturesRepository(private val context: Context) {

    @Synchronized
    private fun ensureMlKitAccelerationStorage() {
        runCatching {
            val dir = File(context.filesDir, "com.google.mlkit.acceleration")
            if (!dir.exists()) {
                dir.mkdirs()
            }
            val analyticsFile = File(dir, "com.google.perception.acceleration_analytics_storage_v2.")
            if (!analyticsFile.exists()) {
                analyticsFile.createNewFile()
            }
        }
    }

    private val imageLabeler by lazy {
        ensureMlKitAccelerationStorage()
        ImageLabeling.getClient(
            ImageLabelerOptions.Builder()
                .setConfidenceThreshold(0.55f)
                .build(),
        )
    }

    private val textRecognizer by lazy {
        ensureMlKitAccelerationStorage()
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val subjectSegmenter by lazy {
        SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder()
                .enableForegroundBitmap()
                .build(),
        )
    }

    private val ruToEnTranslator by lazy {
        Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.RUSSIAN)
                .setTargetLanguage(TranslateLanguage.ENGLISH)
                .build(),
        )
    }

    suspend fun labelImage(uri: Uri): List<LabelResult> = withContext(Dispatchers.IO) {
        ensureMlKitAccelerationStorage()
        val bitmap = ThumbnailLoader.loadFullBitmap(context, uri, maxDimension = 1024)
            ?: return@withContext emptyList()
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val labels = imageLabeler.process(image).await()
            labels.map { LabelResult(it.text, it.confidence) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "Image labeling failed for $uri", e)
            emptyList()
        }
    }

    fun containsCyrillic(text: String): Boolean =
        text.any { it in '\u0400'..'\u04FF' }

    suspend fun translateRussianToEnglish(query: String): String = withContext(Dispatchers.IO) {
        if (!containsCyrillic(query)) return@withContext query
        try {
            val conditions = DownloadConditions.Builder().build()
            ruToEnTranslator.downloadModelIfNeeded(conditions).await()
            val translated = ruToEnTranslator.translate(query).await()
            translated.ifBlank { query }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "RU->EN translation failed, using original query", e)
            query
        }
    }

    suspend fun recognizeLatinText(bitmap: Bitmap): String = withContext(Dispatchers.Default) {
        ensureMlKitAccelerationStorage()
        val image = InputImage.fromBitmap(bitmap, 0)
        val result = textRecognizer.process(image).await()
        result.text.trim()
    }

    suspend fun segmentForeground(bitmap: Bitmap): Bitmap? = withContext(Dispatchers.Default) {
        val image = InputImage.fromBitmap(bitmap, 0)
        val result = subjectSegmenter.process(image).await()
        result.foregroundBitmap
    }

    fun compositeCutout(
        original: Bitmap,
        foreground: Bitmap,
        mode: CutoutBackgroundMode,
        backgroundColorArgb: Int,
    ): Bitmap {
        val w = foreground.width
        val h = foreground.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        when (mode) {
            CutoutBackgroundMode.TRANSPARENT -> {
                canvas.drawBitmap(foreground, 0f, 0f, paint)
            }
            CutoutBackgroundMode.COLOR -> {
                canvas.drawColor(backgroundColorArgb)
                canvas.drawBitmap(foreground, 0f, 0f, paint)
            }
            CutoutBackgroundMode.BLUR -> {
                val scaledOrig = if (original.width != w || original.height != h) {
                    Bitmap.createScaledBitmap(original, w, h, true)
                } else {
                    original
                }
                val blurred = PhotoBitmapProcessor.stackBlur(scaledOrig, 28)
                canvas.drawBitmap(blurred, 0f, 0f, paint)
                canvas.drawBitmap(foreground, 0f, 0f, paint)
                blurred.recycle()
                if (scaledOrig !== original) scaledOrig.recycle()
            }
        }
        return out
    }
}
