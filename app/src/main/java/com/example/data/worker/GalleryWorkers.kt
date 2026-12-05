package com.example.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.core.GalleryContainer
import com.example.data.local.ImageLabelEntity
import com.example.data.local.IndexedMediaEntity
import com.example.domain.model.MediaSortOrder
import java.util.concurrent.TimeUnit

class MediaIndexWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = GalleryContainer.getInstance(applicationContext)
        val mediaRepo = container.mediaStoreRepository
        val smartRepo = container.smartFeaturesRepository
        val dao = container.database.searchIndexDao()

        val forceReindex = inputData.getBoolean(KEY_FORCE_REINDEX, false)
        if (forceReindex) {
            dao.clearAllLabels()
            dao.clearAllIndexedMedia()
        }

        val photos = mediaRepo.queryMediaList(sortOrder = MediaSortOrder.DATE_DESC, onlyImages = true)
        val alreadyIndexed = dao.getAllIndexedMeta().associateBy { it.mediaId }

        val toIndex = photos.filter { photo ->
            val meta = alreadyIndexed[photo.id]
            meta == null || meta.dateModifiedSec != photo.dateModifiedSec
        }

        val total = toIndex.size
        if (total == 0) {
            setProgress(workDataOf(KEY_DONE to photos.size, KEY_TOTAL to photos.size))
            return Result.success()
        }

        toIndex.forEachIndexed { index, photo ->
            if (isStopped) return Result.retry()
            val labels = smartRepo.labelImage(photo.uri)
            val now = System.currentTimeMillis()
            dao.deleteLabelsForMedia(photo.id)
            if (labels.isNotEmpty()) {
                dao.insertLabels(
                    labels.map {
                        ImageLabelEntity(
                            mediaId = photo.id,
                            uriString = photo.uri.toString(),
                            label = it.text,
                            confidence = it.confidence,
                            indexedAtMs = now,
                        )
                    },
                )
            }
            dao.upsertIndexedMedia(
                IndexedMediaEntity(
                    mediaId = photo.id,
                    dateModifiedSec = photo.dateModifiedSec,
                    indexedAtMs = now,
                ),
            )
            setProgress(workDataOf(KEY_DONE to (index + 1), KEY_TOTAL to total))
        }

        return Result.success()
    }

    companion object {
        const val WORK_NAME = "gallery_media_index_work"
        const val KEY_FORCE_REINDEX = "force_reindex"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"

        fun enqueue(context: Context, forceReindex: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<MediaIndexWorker>()
                .setInputData(workDataOf(KEY_FORCE_REINDEX to forceReindex))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME,
                if (forceReindex) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                request,
            )
        }
    }
}

class TrashCleanupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = GalleryContainer.getInstance(applicationContext)
        val trashed = container.mediaStoreRepository.queryTrashedMedia()
        val expired = trashed.filter { it.isExpired }
        // On Android < 30 without scoped storage confirmation requirement, delete immediately.
        // On Android 11+, expired items remain flagged so Trash UI prompts createDeleteRequest confirmation.
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R && expired.isNotEmpty()) {
            container.mediaStoreRepository.createDeletePendingIntent(expired.map { it.media })
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "gallery_trash_cleanup_periodic"

        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<TrashCleanupWorker>(1, TimeUnit.DAYS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
