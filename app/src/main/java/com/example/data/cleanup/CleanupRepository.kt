package com.example.data.cleanup

import android.content.Context
import com.example.data.mediastore.MediaStoreRepository
import com.example.domain.model.AlbumType
import com.example.domain.model.CleanupScanResult
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.MediaItem
import com.example.domain.model.MediaSortOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest

class CleanupRepository(
    private val context: Context,
    private val mediaStoreRepository: MediaStoreRepository,
) {
    suspend fun scanStorage(): CleanupScanResult = withContext(Dispatchers.IO) {
        val all = mediaStoreRepository.queryMediaList(MediaSortOrder.DATE_DESC)

        // 1. Exact duplicates: group by sizeBytes first, then SHA-256 hash
        val sizeGroups = all.filter { it.sizeBytes > 0L }.groupBy { it.sizeBytes }
            .filterValues { it.size >= 2 }

        val duplicateGroups = mutableListOf<DuplicateGroup>()
        for ((size, candidates) in sizeGroups) {
            val byHash = mutableMapOf<String, MutableList<MediaItem>>()
            for (item in candidates) {
                val hash = computeSha256(item) ?: continue
                byHash.getOrPut(hash) { mutableListOf() }.add(item)
            }
            byHash.forEach { (hash, groupItems) ->
                if (groupItems.size >= 2) {
                    duplicateGroups += DuplicateGroup(
                        hash = hash,
                        sizeBytes = size,
                        items = groupItems.sortedByDescending { it.effectiveTimestampMs },
                    )
                }
            }
        }

        // 2. Largest videos
        val largeVideos = all
            .filter { it.isVideo && it.sizeBytes > 0L }
            .sortedByDescending { it.sizeBytes }
            .take(25)

        // 3. Screenshots
        val screenshots = mediaStoreRepository.queryMediaList(
            sortOrder = MediaSortOrder.DATE_DESC,
            albumType = AlbumType.SCREENSHOTS,
        )

        val dupReclaimable = duplicateGroups.sumOf { group ->
            group.sizeBytes * (group.items.size - 1)
        }
        val videoBytes = largeVideos.sumOf { it.sizeBytes }
        val screenshotBytes = screenshots.sumOf { it.sizeBytes }

        // Avoid double counting if an item appears in both duplicates and another category
        val dupExtraIds = duplicateGroups.flatMap { it.items.drop(1) }.map { it.id }.toSet()
        val uniqueTotal = dupReclaimable +
            largeVideos.filter { it.id !in dupExtraIds }.sumOf { it.sizeBytes } +
            screenshots.filter { it.id !in dupExtraIds }.sumOf { it.sizeBytes }

        CleanupScanResult(
            duplicateGroups = duplicateGroups.sortedByDescending { it.sizeBytes * (it.items.size - 1) },
            largeVideos = largeVideos,
            screenshots = screenshots,
            totalReclaimableBytes = maxOf(uniqueTotal, maxOf(dupReclaimable, maxOf(videoBytes, screenshotBytes))),
        )
    }

    private fun computeSha256(item: MediaItem): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        context.contentResolver.openInputStream(item.uri)?.use { input ->
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                digest.update(buffer, 0, read)
            }
        } ?: return null
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()
}
