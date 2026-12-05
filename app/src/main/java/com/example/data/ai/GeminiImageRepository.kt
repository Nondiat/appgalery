package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import com.example.R
import com.example.core.NetworkConnectivity
import com.example.domain.model.ExpandAspectRatio
import com.example.domain.model.ExpandSides
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.math.min
import kotlin.math.roundToInt

private const val TAG = "GeminiImageRepo"
private const val IMAGE_EDIT_TIMEOUT_MS = 60_000L
private const val TEXT_PRIMARY_TIMEOUT_MS = 25_000L
private const val TEXT_FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

sealed interface CloudAiResult<out T> {
    data class Success<T>(val data: T) : CloudAiResult<T>
    data class Error(val message: String) : CloudAiResult<Nothing>
}

class GeminiImageRepository(private val context: Context) {

    private val imageEditModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            },
        )
    }

    private fun createTextModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
        )

    private val ocrPrimaryModel by lazy {
        createTextModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val ocrFallbackModel by lazy {
        createTextModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runTextWithFallback(
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(TEXT_PRIMARY_TIMEOUT_MS) { block(ocrPrimaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary OCR model timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary OCR model transient failure; falling back", e)
        }
        return withTimeout(TEXT_FALLBACK_TIMEOUT_MS) { block(ocrFallbackModel) }
    }

    suspend fun recognizeCyrillicText(
        bitmap: Bitmap,
        isPrivate: Boolean,
        cloudEnabled: Boolean,
        consentAccepted: Boolean,
    ): CloudAiResult<String> {
        val guard = validatePreconditions(isPrivate, cloudEnabled, consentAccepted)
        if (guard != null) return CloudAiResult.Error(guard)

        val resized = downscaleForPayload(bitmap, maxDim = 1600)
        return try {
            val text = withContext(Dispatchers.IO) {
                runTextWithFallback { model ->
                    val buffer = StringBuilder()
                    val prompt = content {
                        image(resized)
                        text(
                            "Extract and transcribe all visible text in this image accurately, " +
                                "preserving line breaks and Cyrillic/Russian and Latin characters. " +
                                "Output ONLY the extracted text without commentary.",
                        )
                    }
                    model.generateContentStream(prompt).collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) {
                            buffer.append(delta)
                        }
                    }
                    buffer.toString().trim()
                }
            }
            if (text.isBlank()) {
                CloudAiResult.Error(context.getString(R.string.ocr_no_text))
            } else {
                CloudAiResult.Success(text)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CloudAiResult.Error(mapExceptionToMessage(e))
        } finally {
            if (resized !== bitmap) resized.recycle()
        }
    }

    suspend fun eraseMaskedObject(
        original: Bitmap,
        maskOverlay: Bitmap,
        isPrivate: Boolean,
        cloudEnabled: Boolean,
        consentAccepted: Boolean,
    ): CloudAiResult<Bitmap> {
        val guard = validatePreconditions(isPrivate, cloudEnabled, consentAccepted)
        if (guard != null) return CloudAiResult.Error(guard)

        val scaledOriginal = downscaleForPayload(original, maxDim = 1536)
        val compositeWithMask = Bitmap.createBitmap(
            scaledOriginal.width,
            scaledOriginal.height,
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(compositeWithMask)
        canvas.drawBitmap(scaledOriginal, 0f, 0f, null)
        val scaledMask = Bitmap.createScaledBitmap(
            maskOverlay,
            scaledOriginal.width,
            scaledOriginal.height,
            true,
        )
        canvas.drawBitmap(scaledMask, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))
        scaledMask.recycle()

        return try {
            val edited = withContext(Dispatchers.IO) {
                withTimeout(IMAGE_EDIT_TIMEOUT_MS) {
                    val prompt = content {
                        image(scaledOriginal)
                        image(compositeWithMask)
                        text(
                            "Image 1 is the original photo. Image 2 shows the exact region to remove " +
                                "highlighted with a bright red mask. Remove the masked object(s) " +
                                "completely and realistically inpaint the background to match the " +
                                "surrounding lighting, textures, and perspective. Keep everything else unchanged.",
                        )
                    }
                    val response = imageEditModel.generateContent(prompt)
                    response.candidates.firstOrNull()
                        ?.content?.parts?.filterIsInstance<ImagePart>()
                        ?.firstOrNull()?.image
                }
            }
            if (edited != null) {
                CloudAiResult.Success(edited)
            } else {
                CloudAiResult.Error("Gemini did not return an edited image.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CloudAiResult.Error(mapExceptionToMessage(e))
        } finally {
            compositeWithMask.recycle()
            if (scaledOriginal !== original) scaledOriginal.recycle()
        }
    }

    suspend fun expandFrame(
        original: Bitmap,
        targetAspect: ExpandAspectRatio,
        sides: ExpandSides,
        isPrivate: Boolean,
        cloudEnabled: Boolean,
        consentAccepted: Boolean,
    ): CloudAiResult<Bitmap> {
        val guard = validatePreconditions(isPrivate, cloudEnabled, consentAccepted)
        if (guard != null) return CloudAiResult.Error(guard)

        val paddedCanvas = buildOutpaintCanvas(original, targetAspect, sides)
        return try {
            val sideDesc = when (sides) {
                ExpandSides.ALL -> "all four outer sides"
                ExpandSides.HORIZONTAL -> "the left and right white margins"
                ExpandSides.VERTICAL -> "the top and bottom white margins"
            }
            val edited = withContext(Dispatchers.IO) {
                withTimeout(IMAGE_EDIT_TIMEOUT_MS) {
                    val prompt = content {
                        image(paddedCanvas)
                        text(
                            "Outpaint and seamlessly extend this photograph to fill $sideDesc " +
                                "(replacing the solid white border margins). Match the exact lighting, " +
                                "color grading, depth of field, and natural scene continuation while " +
                                "keeping the center original photograph intact.",
                        )
                    }
                    val response = imageEditModel.generateContent(prompt)
                    response.candidates.firstOrNull()
                        ?.content?.parts?.filterIsInstance<ImagePart>()
                        ?.firstOrNull()?.image
                }
            }
            if (edited != null) {
                CloudAiResult.Success(edited)
            } else {
                CloudAiResult.Error("Gemini did not return an expanded image.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CloudAiResult.Error(mapExceptionToMessage(e))
        } finally {
            paddedCanvas.recycle()
        }
    }

    private fun buildOutpaintCanvas(
        source: Bitmap,
        targetAspect: ExpandAspectRatio,
        sides: ExpandSides,
    ): Bitmap {
        val scaled = downscaleForPayload(source, maxDim = 1024)
        val targetRatio = targetAspect.widthRatio.toFloat() / targetAspect.heightRatio.toFloat()

        val padFactor = 1.35f
        val (canvasW, canvasH) = when (sides) {
            ExpandSides.HORIZONTAL -> {
                val ch = scaled.height
                val cw = maxOf((scaled.width * padFactor).roundToInt(), (ch * targetRatio).roundToInt())
                cw to ch
            }
            ExpandSides.VERTICAL -> {
                val cw = scaled.width
                val ch = maxOf((scaled.height * padFactor).roundToInt(), (cw / targetRatio).roundToInt())
                cw to ch
            }
            ExpandSides.ALL -> {
                val baseW = (scaled.width * padFactor).roundToInt()
                val baseH = (scaled.height * padFactor).roundToInt()
                if (baseW.toFloat() / baseH.toFloat() < targetRatio) {
                    (baseH * targetRatio).roundToInt() to baseH
                } else {
                    baseW to (baseW / targetRatio).roundToInt()
                }
            }
        }

        val out = Bitmap.createBitmap(canvasW.coerceAtLeast(64), canvasH.coerceAtLeast(64), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val left = (out.width - scaled.width) / 2f
        val top = (out.height - scaled.height) / 2f
        canvas.drawBitmap(scaled, left, top, null)
        if (scaled !== source) scaled.recycle()
        return out
    }

    private fun validatePreconditions(
        isPrivate: Boolean,
        cloudEnabled: Boolean,
        consentAccepted: Boolean,
    ): String? {
        if (isPrivate) return context.getString(R.string.cloud_private_blocked)
        if (!cloudEnabled || !consentAccepted) return context.getString(R.string.cloud_disabled_error)
        if (!NetworkConnectivity.isOnline(context)) return context.getString(R.string.cloud_no_network)
        return null
    }

    private fun mapExceptionToMessage(e: Exception): String {
        Log.e(TAG, "Cloud AI request failed", e)
        return when (e) {
            is TimeoutCancellationException,
            is RequestTimeoutException -> context.getString(R.string.cloud_timeout)
            is QuotaExceededException -> context.getString(R.string.cloud_rate_limit)
            else -> {
                val msg = e.localizedMessage ?: "Cloud AI request failed."
                if ("429" in msg || "quota" in msg.lowercase()) {
                    context.getString(R.string.cloud_rate_limit)
                } else {
                    msg
                }
            }
        }
    }

    private fun downscaleForPayload(bitmap: Bitmap, maxDim: Int): Bitmap {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        if (maxSide <= maxDim) return bitmap
        val scale = maxDim.toFloat() / maxSide.toFloat()
        val w = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }
}
