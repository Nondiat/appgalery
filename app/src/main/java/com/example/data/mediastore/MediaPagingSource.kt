package com.example.data.mediastore

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.example.domain.model.AlbumType
import com.example.domain.model.MediaItem
import com.example.domain.model.MediaSortOrder

class MediaPagingSource(
    private val repository: MediaStoreRepository,
    private val sortOrder: MediaSortOrder,
    private val albumType: AlbumType? = null,
    private val bucketId: Long? = null,
) : PagingSource<Int, MediaItem>() {

    override fun getRefreshKey(state: PagingState<Int, MediaItem>): Int? {
        val anchorPosition = state.anchorPosition ?: return null
        val closestPage = state.closestPageToPosition(anchorPosition)
        return closestPage?.prevKey?.plus(state.config.pageSize)
            ?: closestPage?.nextKey?.minus(state.config.pageSize)
    }

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, MediaItem> {
        return try {
            val offset = params.key ?: 0
            val pageSize = params.loadSize
            val items = repository.queryMediaPaged(
                offset = offset,
                limit = pageSize,
                sortOrder = sortOrder,
                albumType = albumType,
                bucketId = bucketId,
            )
            LoadResult.Page(
                data = items,
                prevKey = if (offset == 0) null else (offset - pageSize).coerceAtLeast(0),
                nextKey = if (items.size < pageSize) null else offset + items.size,
            )
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }
}
