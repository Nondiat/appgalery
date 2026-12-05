package com.example.domain.model

data class PrivateMediaItem(
    val id: Long,
    val encryptedFileName: String,
    val originalName: String,
    val mimeType: String,
    val isVideo: Boolean,
    val createdAtMs: Long,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
)

data class DuplicateGroup(
    val hash: String,
    val sizeBytes: Long,
    val items: List<MediaItem>,
)

data class CleanupScanResult(
    val duplicateGroups: List<DuplicateGroup>,
    val largeVideos: List<MediaItem>,
    val screenshots: List<MediaItem>,
    val totalReclaimableBytes: Long,
)

enum class ExpandSides {
    ALL,
    HORIZONTAL,
    VERTICAL,
}

enum class ExpandAspectRatio(val label: String, val widthRatio: Int, val heightRatio: Int) {
    RATIO_1_1("1:1", 1, 1),
    RATIO_4_3("4:3", 4, 3),
    RATIO_16_9("16:9", 16, 9),
    RATIO_9_16("9:16", 9, 16),
}

enum class CutoutBackgroundMode {
    TRANSPARENT,
    BLUR,
    COLOR,
}
