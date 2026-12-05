package com.example.data.mediastore

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import com.example.domain.model.EditFilterPreset
import com.example.domain.model.MarkupTool
import com.example.domain.model.PhotoEditState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object PhotoBitmapProcessor {

    fun buildColorMatrix(state: PhotoEditState): ColorMatrix {
        val result = ColorMatrix()

        // Preset filter first
        val presetMatrix = presetColorMatrix(state.filterPreset)
        result.postConcat(presetMatrix)

        // Saturation
        if (abs(state.saturation - 1f) > 0.001f) {
            val sat = ColorMatrix().apply { setSaturation(state.saturation.coerceIn(0f, 2f)) }
            result.postConcat(sat)
        }

        // Contrast & Brightness
        val contrast = state.contrast.coerceIn(0.4f, 2.0f)
        val translate = ((-0.5f * contrast + 0.5f) * 255f) + (state.brightness * 120f)
        val bcMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        result.postConcat(bcMatrix)

        // Warmth (shift Red vs Blue)
        if (abs(state.warmth) > 0.001f) {
            val rScale = (1f + state.warmth * 0.22f).coerceIn(0.6f, 1.4f)
            val bScale = (1f - state.warmth * 0.22f).coerceIn(0.6f, 1.4f)
            val warmMatrix = ColorMatrix(
                floatArrayOf(
                    rScale, 0f, 0f, 0f, 0f,
                    0f, 1f, 0f, 0f, 0f,
                    0f, 0f, bScale, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            result.postConcat(warmMatrix)
        }

        return result
    }

    fun presetColorMatrix(preset: EditFilterPreset): ColorMatrix {
        return when (preset) {
            EditFilterPreset.ORIGINAL -> ColorMatrix()
            EditFilterPreset.VIVID -> ColorMatrix().apply { setSaturation(1.45f) }
            EditFilterPreset.WARM -> ColorMatrix(
                floatArrayOf(
                    1.15f, 0f, 0f, 0f, 10f,
                    0f, 1.03f, 0f, 0f, 4f,
                    0f, 0f, 0.85f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            EditFilterPreset.COOL -> ColorMatrix(
                floatArrayOf(
                    0.88f, 0f, 0f, 0f, 0f,
                    0f, 1.02f, 0f, 0f, 4f,
                    0f, 0f, 1.18f, 0f, 12f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            EditFilterPreset.BW -> ColorMatrix().apply { setSaturation(0f) }
            EditFilterPreset.VINTAGE -> ColorMatrix(
                floatArrayOf(
                    0.393f, 0.769f, 0.189f, 0f, 10f,
                    0.349f, 0.686f, 0.168f, 0f, 5f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            EditFilterPreset.DRAMATIC -> ColorMatrix(
                floatArrayOf(
                    1.35f, 0f, 0f, 0f, -35f,
                    0f, 1.35f, 0f, 0f, -35f,
                    0f, 0f, 1.35f, 0f, -35f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            EditFilterPreset.CINEMA -> ColorMatrix(
                floatArrayOf(
                    1.12f, 0.05f, 0f, 0f, -12f,
                    0f, 1.05f, 0.05f, 0f, -8f,
                    0f, 0.05f, 1.15f, 0f, -4f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
        }
    }

    fun renderEditedBitmap(source: Bitmap, state: PhotoEditState): Bitmap {
        // 1. Apply rotation, flip, and horizon tilt
        val oriented = applyTransforms(source, state)

        // 2. Apply crop rect
        val cropL = (state.cropRect.left.coerceIn(0f, 0.98f) * oriented.width).roundToInt()
        val cropT = (state.cropRect.top.coerceIn(0f, 0.98f) * oriented.height).roundToInt()
        val cropR = (state.cropRect.right.coerceIn(0.02f, 1f) * oriented.width).roundToInt()
        val cropB = (state.cropRect.bottom.coerceIn(0.02f, 1f) * oriented.height).roundToInt()
        val cw = (cropR - cropL).coerceAtLeast(16)
        val ch = (cropB - cropT).coerceAtLeast(16)

        val cropped = Bitmap.createBitmap(
            oriented,
            cropL.coerceIn(0, oriented.width - 1),
            cropT.coerceIn(0, oriented.height - 1),
            cw.coerceAtMost(oriented.width - cropL.coerceIn(0, oriented.width - 1)),
            ch.coerceAtMost(oriented.height - cropT.coerceIn(0, oriented.height - 1)),
        )
        if (oriented !== source) oriented.recycle()

        // 3. Apply color matrix adjustments
        val output = Bitmap.createBitmap(cropped.width, cropped.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(buildColorMatrix(state))
        }
        canvas.drawBitmap(cropped, 0f, 0f, paint)
        if (cropped !== source) cropped.recycle()

        // 4. Apply sharpness if > 0
        val sharpened = if (state.sharpness > 0.05f) {
            applySharpen(output, state.sharpness).also {
                if (it !== output) output.recycle()
            }
        } else {
            output
        }

        val finalCanvas = Canvas(sharpened)

        // 5. Apply vignette if > 0
        if (state.vignette > 0.01f) {
            val radius = max(sharpened.width, sharpened.height) * 0.75f
            val alpha = (state.vignette.coerceIn(0f, 1f) * 210).roundToInt()
            val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    sharpened.width / 2f,
                    sharpened.height / 2f,
                    radius,
                    intArrayOf(0x00000000, 0x00000000, (alpha shl 24)),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            finalCanvas.drawRect(0f, 0f, sharpened.width.toFloat(), sharpened.height.toFloat(), vignettePaint)
        }

        // 6. Apply markup strokes (including mosaic & eraser on markup layer)
        if (state.strokes.isNotEmpty()) {
            drawMarkupLayer(sharpened, finalCanvas, state)
        }

        // 7. Apply text overlays
        if (state.textOverlays.isNotEmpty()) {
            val minSide = min(sharpened.width, sharpened.height).toFloat()
            state.textOverlays.forEach { overlay ->
                val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = overlay.colorArgb
                    textSize = minSide * 0.06f * overlay.scale
                    isFakeBoldText = true
                    setShadowLayer(4f, 2f, 2f, 0x99000000.toInt())
                }
                finalCanvas.drawText(
                    overlay.text,
                    overlay.position.x * sharpened.width,
                    overlay.position.y * sharpened.height,
                    textPaint,
                )
            }
        }

        return sharpened
    }

    private fun applyTransforms(source: Bitmap, state: PhotoEditState): Bitmap {
        val totalRot = state.rotationDegrees.toFloat() + state.horizonDegrees
        if (totalRot == 0f && !state.flipHorizontal && !state.flipVertical) return source
        val matrix = Matrix().apply {
            if (state.flipHorizontal || state.flipVertical) {
                postScale(
                    if (state.flipHorizontal) -1f else 1f,
                    if (state.flipVertical) -1f else 1f,
                )
            }
            if (totalRot != 0f) {
                postRotate(totalRot)
            }
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun drawMarkupLayer(baseBitmap: Bitmap, targetCanvas: Canvas, state: PhotoEditState) {
        val w = baseBitmap.width
        val h = baseBitmap.height
        val minSide = min(w, h).toFloat()

        // Draw mosaic strokes onto base first, and paint/highlighter/eraser onto an overlay layer
        val overlayLayer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val overlayCanvas = Canvas(overlayLayer)

        val mosaicLowRes by lazy {
            val blockScale = 18
            val sw = (w / blockScale).coerceAtLeast(8)
            val sh = (h / blockScale).coerceAtLeast(8)
            val small = Bitmap.createScaledBitmap(baseBitmap, sw, sh, false)
            Bitmap.createScaledBitmap(small, w, h, false).also { small.recycle() }
        }

        state.strokes.forEach { stroke ->
            if (stroke.points.isEmpty()) return@forEach
            val path = android.graphics.Path()
            stroke.points.forEachIndexed { idx, pt ->
                val px = pt.x * w
                val py = pt.y * h
                if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            val strokePx = (stroke.strokeWidthFraction * minSide).coerceAtLeast(4f)
            when (stroke.tool) {
                MarkupTool.BRUSH -> {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        color = stroke.colorArgb
                        strokeWidth = strokePx
                    }
                    overlayCanvas.drawPath(path, p)
                }
                MarkupTool.HIGHLIGHTER -> {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        color = (stroke.colorArgb and 0x00FFFFFF) or 0x66000000
                        strokeWidth = strokePx * 1.8f
                    }
                    overlayCanvas.drawPath(path, p)
                }
                MarkupTool.ERASER -> {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        strokeWidth = strokePx * 1.5f
                        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                    }
                    overlayCanvas.drawPath(path, p)
                }
                MarkupTool.MOSAIC -> {
                    val blockPx = (strokePx * 0.7f).roundToInt().coerceAtLeast(8)
                    val mosaicPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                    stroke.points.forEach { pt ->
                        val cx = (pt.x * w).roundToInt()
                        val cy = (pt.y * h).roundToInt()
                        val rect = Rect(
                            (cx - blockPx).coerceIn(0, w),
                            (cy - blockPx).coerceIn(0, h),
                            (cx + blockPx).coerceIn(0, w),
                            (cy + blockPx).coerceIn(0, h),
                        )
                        if (!rect.isEmpty) {
                            targetCanvas.drawBitmap(mosaicLowRes, rect, rect, mosaicPaint)
                        }
                    }
                }
            }
        }

        targetCanvas.drawBitmap(overlayLayer, 0f, 0f, null)
        overlayLayer.recycle()
    }

    private fun applySharpen(bitmap: Bitmap, amount: Float): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 3 || h < 3) return bitmap
        val strength = amount.coerceIn(0f, 1f) * 0.8f
        val src = IntArray(w * h)
        bitmap.getPixels(src, 0, w, 0, 0, w, h)
        val dst = src.copyOf()

        for (y in 1 until h - 1) {
            val rowOffset = y * w
            for (x in 1 until w - 1) {
                val idx = rowOffset + x
                val c = src[idx]
                val up = src[idx - w]
                val down = src[idx + w]
                val left = src[idx - 1]
                val right = src[idx + 1]

                val rC = (c shr 16) and 0xFF
                val gC = (c shr 8) and 0xFF
                val bC = c and 0xFF

                val rAvg = (((up shr 16) and 0xFF) + ((down shr 16) and 0xFF) + ((left shr 16) and 0xFF) + ((right shr 16) and 0xFF)) / 4
                val gAvg = (((up shr 8) and 0xFF) + ((down shr 8) and 0xFF) + ((left shr 8) and 0xFF) + ((right shr 8) and 0xFF)) / 4
                val bAvg = ((up and 0xFF) + (down and 0xFF) + (left and 0xFF) + (right and 0xFF)) / 4

                val rOut = (rC + ((rC - rAvg) * strength)).roundToInt().coerceIn(0, 255)
                val gOut = (gC + ((gC - gAvg) * strength)).roundToInt().coerceIn(0, 255)
                val bOut = (bC + ((bC - bAvg) * strength)).roundToInt().coerceIn(0, 255)

                dst[idx] = (c and 0xFF000000.toInt()) or (rOut shl 16) or (gOut shl 8) or bOut
            }
        }
        return Bitmap.createBitmap(dst, w, h, Bitmap.Config.ARGB_8888)
    }

    fun stackBlur(bitmap: Bitmap, radius: Int): Bitmap {
        val r = radius.coerceIn(2, 40)
        val smallScale = 0.25f
        val sw = (bitmap.width * smallScale).roundToInt().coerceAtLeast(16)
        val sh = (bitmap.height * smallScale).roundToInt().coerceAtLeast(16)
        val scaled = Bitmap.createScaledBitmap(bitmap, sw, sh, true)
        val blurred = fastBoxBlur(scaled, (r / 3).coerceAtLeast(2))
        if (blurred !== scaled) scaled.recycle()
        return Bitmap.createScaledBitmap(blurred, bitmap.width, bitmap.height, true).also {
            blurred.recycle()
        }
    }

    private fun fastBoxBlur(src: Bitmap, radius: Int): Bitmap {
        val w = src.width
        val h = src.height
        val pix = IntArray(w * h)
        src.getPixels(pix, 0, w, 0, 0, w, h)
        val tmp = IntArray(w * h)
        val div = radius * 2 + 1

        // Horizontal pass
        for (y in 0 until h) {
            val row = y * w
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (i in -radius..radius) {
                val p = pix[row + i.coerceIn(0, w - 1)]
                rSum += (p shr 16) and 0xFF
                gSum += (p shr 8) and 0xFF
                bSum += p and 0xFF
            }
            for (x in 0 until w) {
                tmp[row + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                val pAdd = pix[row + (x + radius + 1).coerceIn(0, w - 1)]
                val pSub = pix[row + (x - radius).coerceIn(0, w - 1)]
                rSum += ((pAdd shr 16) and 0xFF) - ((pSub shr 16) and 0xFF)
                gSum += ((pAdd shr 8) and 0xFF) - ((pSub shr 8) and 0xFF)
                bSum += (pAdd and 0xFF) - (pSub and 0xFF)
            }
        }

        // Vertical pass
        for (x in 0 until w) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (i in -radius..radius) {
                val p = tmp[i.coerceIn(0, h - 1) * w + x]
                rSum += (p shr 16) and 0xFF
                gSum += (p shr 8) and 0xFF
                bSum += p and 0xFF
            }
            for (y in 0 until h) {
                pix[y * w + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                val pAdd = tmp[(y + radius + 1).coerceIn(0, h - 1) * w + x]
                val pSub = tmp[(y - radius).coerceIn(0, h - 1) * w + x]
                rSum += ((pAdd shr 16) and 0xFF) - ((pSub shr 16) and 0xFF)
                gSum += ((pAdd shr 8) and 0xFF) - ((pSub shr 8) and 0xFF)
                bSum += (pAdd and 0xFF) - (pSub and 0xFF)
            }
        }

        return Bitmap.createBitmap(pix, w, h, Bitmap.Config.ARGB_8888)
    }
}
