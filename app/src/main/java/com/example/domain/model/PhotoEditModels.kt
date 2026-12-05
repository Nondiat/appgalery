package com.example.domain.model

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color

enum class CropAspect(val ratio: Float?) {
    FREE(null),
    SQUARE(1f),
    RATIO_4_3(4f / 3f),
    RATIO_16_9(16f / 9f),
}

enum class EditFilterPreset {
    ORIGINAL,
    VIVID,
    WARM,
    COOL,
    BW,
    VINTAGE,
    DRAMATIC,
    CINEMA,
}

enum class MarkupTool {
    BRUSH,
    HIGHLIGHTER,
    MOSAIC,
    ERASER,
}

data class MarkupStroke(
    val id: Long,
    val tool: MarkupTool,
    val colorArgb: Int,
    val strokeWidthFraction: Float,
    val points: List<Offset>, // Normalized 0f..1f coordinates in crop/image space
)

data class TextOverlay(
    val id: Long,
    val text: String,
    val colorArgb: Int,
    val position: Offset, // Normalized 0f..1f
    val scale: Float = 1f,
)

data class NormalizedCropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
)

data class PhotoEditState(
    val cropAspect: CropAspect = CropAspect.FREE,
    val cropRect: NormalizedCropRect = NormalizedCropRect(),
    val rotationDegrees: Int = 0, // 0, 90, 180, 270
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val horizonDegrees: Float = 0f, // -45..45
    val brightness: Float = 0f, // -1..1
    val contrast: Float = 1f, // 0.5..1.8
    val saturation: Float = 1f, // 0..2
    val warmth: Float = 0f, // -1..1
    val sharpness: Float = 0f, // 0..1
    val vignette: Float = 0f, // 0..1
    val filterPreset: EditFilterPreset = EditFilterPreset.ORIGINAL,
    val strokes: List<MarkupStroke> = emptyList(),
    val textOverlays: List<TextOverlay> = emptyList(),
)

object EditorColorPalette {
    val colors: List<Color> = listOf(
        Color(0xFFFFFFFF),
        Color(0xFF000000),
        Color(0xFFE53935),
        Color(0xFFFB8C00),
        Color(0xFFFDD835),
        Color(0xFF43A047),
        Color(0xFF1E88E5),
        Color(0xFF8E24AA),
    )
}
