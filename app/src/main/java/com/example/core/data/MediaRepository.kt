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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

const val CATALOG_BOUQUET_ALL = "__ALL__"
const val CATALOG_BOUQUET_FAV = "__FAV__"

data class SectionBouquetsState(
    val totalCount: Int = 0,
    val favoriteCount: Int = 0,
    val categories: List<CategoryCountRow> = emptyList()
)

/**
 * Provides strictly subscription-isolated catalog Flows, Paging 3 sources,
 * favorites, watch history, continue watching, and local Smart Hub recommendations.
 */
class MediaRepository(private val dbManager: SubscriptionDatabaseManager) {

    fun observeBouquetsForSection(subscriptionId: Long?, section: AppSection): Flow<SectionBouquetsState> {
        if (subscriptionId == null) return flowOf(SectionBouquetsState())
        val dao = dbManager.databaseFor(subscriptionId).mediaItemDao()
        val categoriesFlow: Flow<List<CategoryCountRow>> = when (section) {
            AppSection.LIVE_TV -> dao.observeCategoriesByMediaType(MediaType.LIVE.name)
            AppSection.MOVIES -> dao.observeCategoriesByMediaType(MediaType.MOVIE.name)
            AppSection.SERIES -> dao.observeCategoriesByMediaType(MediaType.SERIES.name)
            AppSection.SPORTS -> dao.observeCategoriesBySection("SPORTS")
            AppSection.KIDS -> dao.observeCategoriesBySection("KIDS")
            AppSection.DOCUMENTARIES -> dao.observeCategoriesBySection("DOCUMENTARIES")
            AppSection.CINEMA -> dao.observeCategoriesBySection("CINEMA")
            AppSection.INTERNATIONAL -> dao.observeCategoriesBySection("INTERNATIONAL")
            AppSection.ARABIC -> dao.observeCategoriesByLanguage("AR")
            AppSection.FRENCH -> dao.observeCategoriesByLanguage("FR")
            AppSection.FAVORITES -> dao.observeFavoriteCategories()
            AppSection.HISTORY -> dao.observeHistoryCategories()
            AppSection.CONTINUE_WATCHING -> dao.observeContinueCategories()
            AppSection.DOWNLOADS -> dao.observeDownloadCategories()
            else -> dao.observeCategoriesByMediaType(MediaType.LIVE.name)
        }
        val favCountFlow: Flow<Int> = when (section) {
            AppSection.LIVE_TV -> dao.observeFavoriteCountByMediaType(MediaType.LIVE.name)
            AppSection.MOVIES -> dao.observeFavoriteCountByMediaType(MediaType.MOVIE.name)
            AppSection.SERIES -> dao.observeFavoriteCountByMediaType(MediaType.SERIES.name)
            AppSection.SPORTS -> dao.observeFavoriteCountBySection("SPORTS")
            AppSection.KIDS -> dao.observeFavoriteCountBySection("KIDS")
            AppSection.DOCUMENTARIES -> dao.observeFavoriteCountBySection("DOCUMENTARIES")
            AppSection.CINEMA -> dao.observeFavoriteCountBySection("CINEMA")
            AppSection.INTERNATIONAL -> dao.observeFavoriteCountBySection("INTERNATIONAL")
            AppSection.ARABIC -> dao.observeFavoriteCountByLanguage("AR")
            AppSection.FRENCH -> dao.observeFavoriteCountByLanguage("FR")
            AppSection.FAVORITES -> flowOf(0)
            AppSection.HISTORY -> dao.observeFavoriteCountInHistory()
            AppSection.CONTINUE_WATCHING -> dao.observeFavoriteCountInContinue()
            AppSection.DOWNLOADS -> dao.observeFavoriteCountInDownloads()
            else -> dao.observeFavoriteCountByMediaType(MediaType.LIVE.name)
        }
        return combine(categoriesFlow, favCountFlow) { rawCats, favCount ->
            val cleaned = rawCats
                .filter { it.category.isNotBlank() && it.itemCount > 0 }
            val total = rawCats.sumOf { it.itemCount }
            SectionBouquetsState(
                totalCount = total,
                favoriteCount = if (section == AppSection.FAVORITES) 0 else favCount,
                categories = cleaned
            )
        }
    }

    fun pagedForSection(
        subscriptionId: Long?,
        section: AppSection,
        categoryFilter: String = "",
        favoritesOnly: Boolean = false
    ): Flow<PagingData<MediaItemUi>> {
        if (subscriptionId == null) return flowOf(PagingData.empty())
        val dao = dbManager.databaseFor(subscriptionId).mediaItemDao()
        val cleanCategory = categoryFilter.trim()
        val isFiltered = cleanCategory.isNotEmpty() || favoritesOnly
        return Pager(
            config = PagingConfig(pageSize = 40, prefetchDistance = 12, enablePlaceholders = false),
            pagingSourceFactory = {
                if (!isFiltered) {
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
                } else {
                    when (section) {
                        AppSection.LIVE_TV -> dao.pagingByMediaTypeFiltered(MediaType.LIVE.name, cleanCategory, favoritesOnly)
                        AppSection.MOVIES -> dao.pagingByMediaTypeFiltered(MediaType.MOVIE.name, cleanCategory, favoritesOnly)
                        AppSection.SERIES -> dao.pagingByMediaTypeFiltered(MediaType.SERIES.name, cleanCategory, favoritesOnly)
                        AppSection.SPORTS -> dao.pagingBySectionFiltered("SPORTS", cleanCategory, favoritesOnly)
                        AppSection.KIDS -> dao.pagingBySectionFiltered("KIDS", cleanCategory, favoritesOnly)
                        AppSection.DOCUMENTARIES -> dao.pagingBySectionFiltered("DOCUMENTARIES", cleanCategory, favoritesOnly)
                        AppSection.CINEMA -> dao.pagingBySectionFiltered("CINEMA", cleanCategory, favoritesOnly)
                        AppSection.INTERNATIONAL -> dao.pagingBySectionFiltered("INTERNATIONAL", cleanCategory, favoritesOnly)
                        AppSection.ARABIC -> dao.pagingByLanguageFiltered("AR", cleanCategory, favoritesOnly)
                        AppSection.FRENCH -> dao.pagingByLanguageFiltered("FR", cleanCategory, favoritesOnly)
                        AppSection.FAVORITES -> dao.pagingFavoritesFiltered(cleanCategory)
                        AppSection.HISTORY -> dao.pagingHistoryFiltered(cleanCategory, favoritesOnly)
                        AppSection.CONTINUE_WATCHING -> dao.pagingContinueWatchingFiltered(cleanCategory, favoritesOnly)
                        AppSection.DOWNLOADS -> dao.pagingDownloadableFiltered(cleanCategory, favoritesOnly)
                        else -> dao.pagingByMediaTypeFiltered(MediaType.LIVE.name, cleanCategory, favoritesOnly)
                    }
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

    fun pagedSearch(
        subscriptionId: Long?,
        query: String,
        langFilter: String,
        sectionFilter: String,
        yearFilter: Int
    ): Flow<PagingData<MediaItemUi>> {
        if (subscriptionId == null) return flowOf(PagingData.empty())
        val dao = dbManager.databaseFor(subscriptionId).mediaItemDao()
        return Pager(
            config = PagingConfig(pageSize = 40, prefetchDistance = 12, enablePlaceholders = false),
            pagingSourceFactory = {
                dao.pagingSearch(
                    query = query.trim(),
                    langFilter = langFilter.trim(),
                    sectionFilter = sectionFilter.trim(),
                    yearFilter = yearFilter
                )
            }
        ).flow.map { data -> data.map { it.toUi(subscriptionId) } }
    }

    /**
     * Cinematic Home rails: movies ordered by the provider playlist, preferring the dedicated
     * MOVIES/CINEMA sections when present and falling back to any movie in the catalog.
     */
    fun observeMoviesRail(subscriptionId: Long?, limit: Int = 14): Flow<List<MediaItemUi>> {
        if (subscriptionId == null) return flowOf(emptyList())
        val dao = dbManager.databaseFor(subscriptionId).mediaItemDao()
        return combine(
            dao.observeSectionRail("MOVIES", limit),
            dao.observeSectionRail("CINEMA", limit),
            dao.observeTypeRail(MediaType.MOVIE.name, limit)
        ) { movies, cinema, fallback ->
            val merged = (movies + cinema + fallback).distinctBy { it.id }.take(limit)
            merged.map { it.toUi(subscriptionId) }
        }
    }

    /**
     * Cinematic Home rails: series ordered by the provider playlist, preferring the dedicated
     * SERIES section when present and falling back to any series in the catalog.
     */
    fun observeSeriesRail(subscriptionId: Long?, limit: Int = 14): Flow<List<MediaItemUi>> {
        if (subscriptionId == null) return flowOf(emptyList())
        val dao = dbManager.databaseFor(subscriptionId).mediaItemDao()
        return combine(
            dao.observeSectionRail("SERIES", limit),
            dao.observeTypeRail(MediaType.SERIES.name, limit)
        ) { series, fallback ->
            val merged = (series + fallback).distinctBy { it.id }.take(limit)
            merged.map { it.toUi(subscriptionId) }
        }
    }

    /**
     * Local Smart Hub recommendations derived from the user's watch history affinity.
     * Items sharing a category/section with recently watched titles are ranked first while
     * watched titles themselves are pushed back; falls back cleanly to featured items when the
     * history is empty. Runs as a cheap in-memory ranking over small, bounded queries.
     */
    fun observeSmartRecommendations(subscriptionId: Long?, limit: Int = 18): Flow<List<MediaItemUi>> {
        if (subscriptionId == null) return flowOf(emptyList())
        val dao = dbManager.databaseFor(subscriptionId).mediaItemDao()
        return combine(
            dao.observeHistory(25),
            dao.observeRecentOrFeatured(limit * 3)
        ) { history, recent ->
            if (history.isEmpty()) {
                recent.take(limit).map { it.toUi(subscriptionId) }
            } else {
                val historyIds = history.map { it.id }.toSet()
                val affinity = history.flatMap { listOf(it.category.lowercase(), it.sectionTag.lowercase(), it.mediaType.lowercase()) }
                    .filter { it.isNotBlank() }
                    .groupingBy { it }
                    .eachCount()
                val ranked = recent
                    .filter { it.id !in historyIds && it.mediaType != MediaType.LIVE.name }
                    .sortedWith(
                        compareByDescending<MediaItemEntity> { entity ->
                            val keys = listOf(entity.category.lowercase(), entity.sectionTag.lowercase(), entity.mediaType.lowercase())
                            keys.sumOf { affinity[it] ?: 0 }
                        }.thenByDescending { it.isFavorite }
                            .thenByDescending { it.year ?: 0 }
                    )
                val combined = (ranked + recent.filter { it.id !in historyIds })
                    .distinctBy { it.id }
                    .take(limit)
                combined.map { it.toUi(subscriptionId) }
            }
        }
    }

    suspend fun updateItem(subscriptionId: Long, itemId: String, title: String, streamUrl: String) {
        val cleanTitle = title.trim()
        val cleanUrl = streamUrl.trim()
        require(cleanTitle.isNotBlank()) { "Channel name cannot be empty." }
        require(cleanUrl.startsWith("http://", true) || cleanUrl.startsWith("https://", true) ||
            cleanUrl.startsWith("rtsp://", true) || cleanUrl.startsWith("rtmp://", true)) {
            "Stream URL must use HTTP, HTTPS, RTSP or RTMP."
        }
        withContext(Dispatchers.IO) {
            dbManager.databaseFor(subscriptionId).mediaItemDao()
                .updateDetails(itemId, cleanTitle, cleanUrl)
        }
    }

    suspend fun deleteItem(subscriptionId: Long, itemId: String) = withContext(Dispatchers.IO) {
        dbManager.databaseFor(subscriptionId).mediaItemDao().deleteById(itemId)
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
     * Loads a sliding playback queue window centered on [item]'s actual `rowid` position in SQLite.
     * Has NO 8000 / 3000 catalog cap: zapping works smoothly at any index (even past 100,000)
     * while keeping player memory constant.
     */
    suspend fun queueForItem(
        subscriptionId: Long,
        item: MediaItemUi,
        section: AppSection,
        halfWindow: Int = 250
    ): List<MediaItemUi> = withContext(Dispatchers.IO) {
        val dao = dbManager.databaseFor(subscriptionId).mediaItemDao()
        val window = halfWindow.coerceIn(25, 1000)
        val anchorRowId = dao.getRowIdById(item.id)
        val filter = section.catalogFilter
        val useSectionFilter = item.mediaType != MediaType.LIVE &&
            !filter.isNullOrBlank() && filter != "MOVIES" && filter != "SERIES"

        val entities = if (anchorRowId != null) {
            val sectionSlice = if (useSectionFilter) {
                val before = dao.queueSectionBeforeAnchor(filter, item.mediaType.name, anchorRowId, window).asReversed()
                val after = dao.queueSectionAfterAnchor(filter, item.mediaType.name, anchorRowId, window)
                before + after
            } else emptyList()
            if (sectionSlice.isNotEmpty()) {
                sectionSlice
            } else {
                val before = dao.queueBeforeAnchor(item.mediaType.name, anchorRowId, window).asReversed()
                val after = dao.queueAfterAnchor(item.mediaType.name, anchorRowId, window)
                before + after
            }
        } else {
            val fallbackLimit = window * 2
            if (useSectionFilter) {
                val bySection = dao.queueBySectionAndType(filter, item.mediaType.name, fallbackLimit)
                if (bySection.isNotEmpty()) bySection else dao.queueByMediaType(item.mediaType.name, fallbackLimit)
            } else {
                dao.queueByMediaType(item.mediaType.name, fallbackLimit)
            }
        }
        entities.map { it.toUi(subscriptionId) }
    }

    suspend fun clearActiveCatalog(subscriptionId: Long) = withContext(Dispatchers.IO) {
        dbManager.databaseFor(subscriptionId).mediaItemDao().clearAll()
    }
}
