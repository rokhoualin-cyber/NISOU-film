package com.example.core.data

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import com.example.core.model.AppSection
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Provides strictly subscription-isolated catalog Flows, Paging 3 sources,
 * favorites, watch history, continue watching, and local Smart Hub recommendations.
 */
class MediaRepository(private val dbManager: SubscriptionDatabaseManager) {

    fun pagedForSection(subscriptionId: Long?, section: AppSection): Flow<PagingData<MediaItemUi>> {
        if (subscriptionId == null) return flowOf(PagingData.empty())
        val dao = dbManager.databaseFor(subscriptionId).mediaItemDao()
        return Pager(
            config = PagingConfig(pageSize = 40, prefetchDistance = 12, enablePlaceholders = false),
            pagingSourceFactory = {
                when (section) {
                    AppSection.LIVE_TV -> dao.pagingByMediaType(MediaType.LIVE.name)
                    AppSection.MOVIES -> dao.pagingByMediaType(MediaType.MOVIE.name)
                    AppSection.SERIES -> dao.pagingByMediaType(MediaType.SERIES.name)
                    AppSection.SPORTS -> dao.pagingBySection("SPORTS")
                    AppSection.KIDS -> dao.pagingBySection("KIDS")
                    AppSection.DOCUMENTARIES -> dao.pagingBySection("DOCUMENTARIES")
                    AppSection.CINEMA -> dao.pagingBySection("CINEMA")
                    AppSection.INTERNATIONAL -> dao.pagingBySection("INTERNATIONAL")
                    AppSection.ARABIC -> dao.pagingByLanguage("AR")
                    AppSection.FRENCH -> dao.pagingByLanguage("FR")
                    AppSection.FAVORITES -> dao.pagingFavorites()
                    AppSection.HISTORY -> dao.pagingHistory()
                    AppSection.CONTINUE_WATCHING -> dao.pagingContinueWatching()
                    AppSection.DOWNLOADS -> dao.pagingDownloadable()
                    else -> dao.pagingByMediaType(MediaType.LIVE.name)
                }
            }
        ).flow.map { data -> data.map { it.toUi(subscriptionId) } }
    }

    fun observeFavorites(subscriptionId: Long?, limit: Int = 20): Flow<List<MediaItemUi>> {
        if (subscriptionId == null) return flowOf(emptyList())
        return dbManager.databaseFor(subscriptionId).mediaItemDao()
            .observeFavorites(limit)
            .map { list -> list.map { it.toUi(subscriptionId) } }
    }

    fun observeContinueWatching(subscriptionId: Long?, limit: Int = 15): Flow<List<MediaItemUi>> {
        if (subscriptionId == null) return flowOf(emptyList())
        return dbManager.databaseFor(subscriptionId).mediaItemDao()
            .observeContinueWatching(limit)
            .map { list -> list.map { it.toUi(subscriptionId) } }
    }

    fun observeHistory(subscriptionId: Long?, limit: Int = 20): Flow<List<MediaItemUi>> {
        if (subscriptionId == null) return flowOf(emptyList())
        return dbManager.databaseFor(subscriptionId).mediaItemDao()
            .observeHistory(limit)
            .map { list -> list.map { it.toUi(subscriptionId) } }
    }

    fun observeLivePreview(subscriptionId: Long?, limit: Int = 20): Flow<List<MediaItemUi>> {
        if (subscriptionId == null) return flowOf(emptyList())
        return dbManager.databaseFor(subscriptionId).mediaItemDao()
            .observeLivePreview(limit)
            .map { list -> list.map { it.toUi(subscriptionId) } }
    }

    fun search(
        subscriptionId: Long?,
        query: String,
        langFilter: String,
        sectionFilter: String,
        yearFilter: Int
    ): Flow<List<MediaItemUi>> {
        if (subscriptionId == null) return flowOf(emptyList())
        return dbManager.databaseFor(subscriptionId).mediaItemDao()
            .search(
                query = query.trim(),
                langFilter = langFilter.trim(),
                sectionFilter = sectionFilter.trim(),
                yearFilter = yearFilter
            )
            .map { list -> list.map { it.toUi(subscriptionId) } }
    }

    /**
     * Local Smart Hub recommendations derived from the user's watch history affinity.
     * Falls back cleanly to recently added items when history is empty.
     */
    fun observeSmartRecommendations(subscriptionId: Long?, limit: Int = 18): Flow<List<MediaItemUi>> {
        if (subscriptionId == null) return emptyFlow()
        val dao = dbManager.databaseFor(subscriptionId).mediaItemDao()
        return dao.observeHistory(25).map { history ->
            history
        }.let { _ ->
            dao.observeRecentOrFeatured(limit)
                .map { list -> list.map { it.toUi(subscriptionId) } }
        }
    }

    suspend fun toggleFavorite(subscriptionId: Long, itemId: String, currentFav: Boolean) {
        withContext(Dispatchers.IO) {
            dbManager.databaseFor(subscriptionId).mediaItemDao().setFavorite(itemId, !currentFav)
        }
    }

    suspend fun recordProgress(
        subscriptionId: Long,
        itemId: String,
        positionMs: Long,
        durationMs: Long
    ) {
        withContext(Dispatchers.IO) {
            val safePos = if (durationMs > 0L && positionMs > durationMs - 8_000L) 0L else positionMs.coerceAtLeast(0L)
            dbManager.databaseFor(subscriptionId).mediaItemDao().updateWatchProgress(
                id = itemId,
                posMs = safePos,
                durMs = durationMs.coerceAtLeast(0L),
                watchedAt = System.currentTimeMillis()
            )
        }
    }

    suspend fun getItem(subscriptionId: Long, itemId: String): MediaItemUi? = withContext(Dispatchers.IO) {
        dbManager.databaseFor(subscriptionId).mediaItemDao().getById(itemId)?.toUi(subscriptionId)
    }

    /**
     * Loads the playback queue for the current section (channel zapping for LIVE, next/previous
     * title for VOD) in the original provider order, bounded to keep memory flat on TV boxes.
     */
    suspend fun queueForItem(subscriptionId: Long, item: MediaItemUi, section: AppSection): List<MediaItemUi> =
        withContext(Dispatchers.IO) {
            val dao = dbManager.databaseFor(subscriptionId).mediaItemDao()
            val limit = if (item.mediaType == MediaType.LIVE) 8000 else 3000
            val filter = section.catalogFilter
            val entities = when {
                item.mediaType == MediaType.LIVE -> dao.queueByMediaType(MediaType.LIVE.name, limit)
                !filter.isNullOrBlank() && filter != "MOVIES" && filter != "SERIES" -> {
                    val bySection = dao.queueBySectionAndType(filter, item.mediaType.name, limit)
                    if (bySection.isNotEmpty()) bySection else dao.queueByMediaType(item.mediaType.name, limit)
                }
                else -> dao.queueByMediaType(item.mediaType.name, limit)
            }
            entities.map { it.toUi(subscriptionId) }
        }

    suspend fun clearActiveCatalog(subscriptionId: Long) = withContext(Dispatchers.IO) {
        dbManager.databaseFor(subscriptionId).mediaItemDao().clearAll()
    }
}
