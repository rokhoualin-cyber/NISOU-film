package com.example.core.data

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class CategoryCountRow(
    val category: String,
    val itemCount: Int
)

@Entity(
    tableName = "media_items",
    indices = [
        Index(value = ["sectionTag"]),
        Index(value = ["mediaType"]),
        Index(value = ["languageTag"]),
        Index(value = ["isFavorite"]),
        Index(value = ["lastWatchedMs"])
    ]
)
data class MediaItemEntity(
    @PrimaryKey val id: String,
    val title: String,
    val streamUrl: String,
    val logoUrl: String = "",
    val category: String = "",
    val sectionTag: String = "LIVE_TV",
    val languageTag: String = "INT",
    val mediaType: String = "LIVE",
    val year: Int? = null,
    val subtitleUrl: String? = null,
    val allowsDownload: Boolean = false,
    val isFavorite: Boolean = false,
    val resumePositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val lastWatchedMs: Long = 0L,
    /** Original subscription owning this stream; zero is used by legacy rows. */
    val sourceSubscriptionId: Long = 0L
)

@Dao
interface MediaItemDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(items: List<MediaItemEntity>)

    @Query(
        """
        UPDATE media_items
        SET category = :category, sectionTag = :sectionTag, languageTag = :languageTag
        WHERE id = :id AND category IN ('', 'LIVE', 'MOVIES', 'SERIES', 'STALKER')
        """
    )
    suspend fun backfillCategoryIfPlaceholder(
        id: String,
        category: String,
        sectionTag: String,
        languageTag: String
    )

    @Transaction
    suspend fun upsertBatchPreservingUserData(items: List<MediaItemEntity>) {
        if (items.isEmpty()) return
        insertAllIgnore(items)
        items.forEach { item ->
            val cat = item.category.trim()
            if (cat.isNotEmpty() && cat !in PLACEHOLDER_CATEGORIES) {
                backfillCategoryIfPlaceholder(
                    id = item.id,
                    category = cat,
                    sectionTag = item.sectionTag,
                    languageTag = item.languageTag
                )
            }
        }
    }

    @Query("UPDATE media_items SET sourceSubscriptionId = :sourceId WHERE id = :id AND sourceSubscriptionId = 0")
    suspend fun backfillSourceSubscriptionIfUnset(id: String, sourceId: Long)

    @Query("SELECT COUNT(*) FROM media_items WHERE mediaType = :mediaType")
    suspend fun countByType(mediaType: String): Int

    @Query("SELECT COUNT(*) FROM media_items")
    suspend fun totalCount(): Int

    @Query("SELECT * FROM media_items ORDER BY rowid ASC LIMIT :limit OFFSET :offset")
    suspend fun readBatch(limit: Int, offset: Int): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MediaItemEntity?

    @Query("SELECT rowid FROM media_items WHERE id = :id LIMIT 1")
    suspend fun getRowIdById(id: String): Long?

    /**
     * Sliding-window slice centered on [anchorRowId] for unlimited channel zapping across
     * catalogs of any size (100k+ items) without capping at 8000 or bloating RAM.
     */
    @Query("SELECT * FROM media_items WHERE mediaType = :mediaType AND rowid <= :anchorRowId ORDER BY rowid DESC LIMIT :halfWindow")
    suspend fun queueBeforeAnchor(mediaType: String, anchorRowId: Long, halfWindow: Int): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE mediaType = :mediaType AND rowid > :anchorRowId ORDER BY rowid ASC LIMIT :halfWindow")
    suspend fun queueAfterAnchor(mediaType: String, anchorRowId: Long, halfWindow: Int): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE sectionTag = :section AND mediaType = :mediaType AND rowid <= :anchorRowId ORDER BY rowid DESC LIMIT :halfWindow")
    suspend fun queueSectionBeforeAnchor(section: String, mediaType: String, anchorRowId: Long, halfWindow: Int): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE sectionTag = :section AND mediaType = :mediaType AND rowid > :anchorRowId ORDER BY rowid ASC LIMIT :halfWindow")
    suspend fun queueSectionAfterAnchor(section: String, mediaType: String, anchorRowId: Long, halfWindow: Int): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE mediaType = :mediaType ORDER BY rowid ASC LIMIT :limit")
    suspend fun queueByMediaType(mediaType: String, limit: Int): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE sectionTag = :section AND mediaType = :mediaType ORDER BY rowid ASC LIMIT :limit")
    suspend fun queueBySectionAndType(section: String, mediaType: String, limit: Int): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE sectionTag = :section ORDER BY isFavorite DESC, title ASC")
    fun pagingBySection(section: String): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE sectionTag = :section AND (:category = '' OR TRIM(category) = :category) AND (:favoritesOnly = 0 OR isFavorite = 1) ORDER BY isFavorite DESC, title ASC")
    fun pagingBySectionFiltered(section: String, category: String, favoritesOnly: Boolean): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE mediaType = :type ORDER BY isFavorite DESC, title ASC")
    fun pagingByMediaType(type: String): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE mediaType = :type AND (:category = '' OR TRIM(category) = :category) AND (:favoritesOnly = 0 OR isFavorite = 1) ORDER BY isFavorite DESC, title ASC")
    fun pagingByMediaTypeFiltered(type: String, category: String, favoritesOnly: Boolean): PagingSource<Int, MediaItemEntity>

    @Query("SELECT COUNT(*) FROM media_items")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT sectionTag AS category, COUNT(*) AS itemCount FROM media_items GROUP BY sectionTag")
    fun observeCountsBySection(): Flow<List<CategoryCountRow>>

    @Query(
        """
        SELECT * FROM media_items
        WHERE (:section = '' OR sectionTag = :section)
          AND (:favoritesOnly = 0 OR isFavorite = 1)
          AND (:query = '' OR title LIKE '%' || :query || '%' OR category LIKE '%' || :query || '%')
        ORDER BY isFavorite DESC, title ASC
        """
    )
    fun pagingFreeChannels(
        section: String,
        favoritesOnly: Boolean,
        query: String
    ): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE languageTag = :lang ORDER BY isFavorite DESC, title ASC")
    fun pagingByLanguage(lang: String): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE languageTag = :lang AND (:category = '' OR TRIM(category) = :category) AND (:favoritesOnly = 0 OR isFavorite = 1) ORDER BY isFavorite DESC, title ASC")
    fun pagingByLanguageFiltered(lang: String, category: String, favoritesOnly: Boolean): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE isFavorite = 1 ORDER BY title ASC")
    fun pagingFavorites(): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE isFavorite = 1 AND (:category = '' OR TRIM(category) = :category) ORDER BY title ASC")
    fun pagingFavoritesFiltered(category: String): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE lastWatchedMs > 0 ORDER BY lastWatchedMs DESC")
    fun pagingHistory(): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE lastWatchedMs > 0 AND (:category = '' OR TRIM(category) = :category) AND (:favoritesOnly = 0 OR isFavorite = 1) ORDER BY lastWatchedMs DESC")
    fun pagingHistoryFiltered(category: String, favoritesOnly: Boolean): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE resumePositionMs > 0 AND mediaType != 'LIVE' ORDER BY lastWatchedMs DESC")
    fun pagingContinueWatching(): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE resumePositionMs > 0 AND mediaType != 'LIVE' AND (:category = '' OR TRIM(category) = :category) AND (:favoritesOnly = 0 OR isFavorite = 1) ORDER BY lastWatchedMs DESC")
    fun pagingContinueWatchingFiltered(category: String, favoritesOnly: Boolean): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE allowsDownload = 1 ORDER BY title ASC")
    fun pagingDownloadable(): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE allowsDownload = 1 AND (:category = '' OR TRIM(category) = :category) AND (:favoritesOnly = 0 OR isFavorite = 1) ORDER BY title ASC")
    fun pagingDownloadableFiltered(category: String, favoritesOnly: Boolean): PagingSource<Int, MediaItemEntity>

    @Query("SELECT TRIM(category) AS category, COUNT(*) AS itemCount FROM media_items WHERE mediaType = :type GROUP BY TRIM(category) ORDER BY TRIM(category) COLLATE NOCASE ASC")
    fun observeCategoriesByMediaType(type: String): Flow<List<CategoryCountRow>>

    @Query("SELECT COUNT(*) FROM media_items WHERE mediaType = :type AND isFavorite = 1")
    fun observeFavoriteCountByMediaType(type: String): Flow<Int>

    @Query("SELECT TRIM(category) AS category, COUNT(*) AS itemCount FROM media_items WHERE sectionTag = :section GROUP BY TRIM(category) ORDER BY TRIM(category) COLLATE NOCASE ASC")
    fun observeCategoriesBySection(section: String): Flow<List<CategoryCountRow>>

    @Query("SELECT COUNT(*) FROM media_items WHERE sectionTag = :section AND isFavorite = 1")
    fun observeFavoriteCountBySection(section: String): Flow<Int>

    @Query("SELECT TRIM(category) AS category, COUNT(*) AS itemCount FROM media_items WHERE languageTag = :lang GROUP BY TRIM(category) ORDER BY TRIM(category) COLLATE NOCASE ASC")
    fun observeCategoriesByLanguage(lang: String): Flow<List<CategoryCountRow>>

    @Query("SELECT COUNT(*) FROM media_items WHERE languageTag = :lang AND isFavorite = 1")
    fun observeFavoriteCountByLanguage(lang: String): Flow<Int>

    @Query("SELECT TRIM(category) AS category, COUNT(*) AS itemCount FROM media_items WHERE isFavorite = 1 GROUP BY TRIM(category) ORDER BY TRIM(category) COLLATE NOCASE ASC")
    fun observeFavoriteCategories(): Flow<List<CategoryCountRow>>

    @Query("SELECT TRIM(category) AS category, COUNT(*) AS itemCount FROM media_items WHERE lastWatchedMs > 0 GROUP BY TRIM(category) ORDER BY TRIM(category) COLLATE NOCASE ASC")
    fun observeHistoryCategories(): Flow<List<CategoryCountRow>>

    @Query("SELECT COUNT(*) FROM media_items WHERE lastWatchedMs > 0 AND isFavorite = 1")
    fun observeFavoriteCountInHistory(): Flow<Int>

    @Query("SELECT TRIM(category) AS category, COUNT(*) AS itemCount FROM media_items WHERE resumePositionMs > 0 AND mediaType != 'LIVE' GROUP BY TRIM(category) ORDER BY TRIM(category) COLLATE NOCASE ASC")
    fun observeContinueCategories(): Flow<List<CategoryCountRow>>

    @Query("SELECT COUNT(*) FROM media_items WHERE resumePositionMs > 0 AND mediaType != 'LIVE' AND isFavorite = 1")
    fun observeFavoriteCountInContinue(): Flow<Int>

    @Query("SELECT TRIM(category) AS category, COUNT(*) AS itemCount FROM media_items WHERE allowsDownload = 1 GROUP BY TRIM(category) ORDER BY TRIM(category) COLLATE NOCASE ASC")
    fun observeDownloadCategories(): Flow<List<CategoryCountRow>>

    @Query("SELECT COUNT(*) FROM media_items WHERE allowsDownload = 1 AND isFavorite = 1")
    fun observeFavoriteCountInDownloads(): Flow<Int>

    @Query("SELECT * FROM media_items ORDER BY isFavorite DESC, lastWatchedMs DESC LIMIT :limit")
    fun observeRecentOrFeatured(limit: Int = 20): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE isFavorite = 1 ORDER BY title ASC LIMIT :limit")
    fun observeFavorites(limit: Int = 20): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE resumePositionMs > 0 AND mediaType != 'LIVE' ORDER BY lastWatchedMs DESC LIMIT :limit")
    fun observeContinueWatching(limit: Int = 15): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE lastWatchedMs > 0 ORDER BY lastWatchedMs DESC LIMIT :limit")
    fun observeHistory(limit: Int = 20): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE mediaType = 'LIVE' ORDER BY isFavorite DESC, title ASC LIMIT :limit")
    fun observeLivePreview(limit: Int = 20): Flow<List<MediaItemEntity>>

    /**
     * Bounded horizontal rail for the Home screen. Section rows preserve provider playlist order
     * (`rowid`) when available and fall back to the whole media type so a partially synced
     * section never leaves the rail empty.
     */
    @Query("SELECT * FROM media_items WHERE sectionTag = :section ORDER BY rowid ASC LIMIT :limit")
    fun observeSectionRail(section: String, limit: Int = 14): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE mediaType = :mediaType ORDER BY rowid ASC LIMIT :limit")
    fun observeTypeRail(mediaType: String, limit: Int = 14): Flow<List<MediaItemEntity>>

    @Query(
        """
        SELECT * FROM media_items
        WHERE (:query = '' OR title LIKE '%' || :query || '%' OR category LIKE '%' || :query || '%')
          AND (:langFilter = '' OR languageTag = :langFilter)
          AND (:sectionFilter = '' OR sectionTag = :sectionFilter)
          AND (:yearFilter = 0 OR year = :yearFilter)
        ORDER BY isFavorite DESC, lastWatchedMs DESC, title ASC
        """
    )
    fun pagingSearch(
        query: String,
        langFilter: String,
        sectionFilter: String,
        yearFilter: Int
    ): PagingSource<Int, MediaItemEntity>

    @Query(
        """
        SELECT * FROM media_items
        WHERE (:query = '' OR title LIKE '%' || :query || '%' OR category LIKE '%' || :query || '%')
          AND (:langFilter = '' OR languageTag = :langFilter)
          AND (:sectionFilter = '' OR sectionTag = :sectionFilter)
          AND (:yearFilter = 0 OR year = :yearFilter)
        ORDER BY isFavorite DESC, lastWatchedMs DESC, title ASC
        """
    )
    fun search(
        query: String,
        langFilter: String,
        sectionFilter: String,
        yearFilter: Int
    ): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE sectionTag IN (:preferredSections) ORDER BY isFavorite DESC, year DESC LIMIT :limit")
    fun observeBySections(preferredSections: List<String>, limit: Int = 20): Flow<List<MediaItemEntity>>

    @Query("UPDATE media_items SET isFavorite = :fav WHERE id = :id")
    suspend fun setFavorite(id: String, fav: Boolean)

    @Query("UPDATE media_items SET title = :title, streamUrl = :streamUrl WHERE id = :id")
    suspend fun updateDetails(id: String, title: String, streamUrl: String)

    @Query("DELETE FROM media_items WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE media_items SET resumePositionMs = :posMs, durationMs = :durMs, lastWatchedMs = :watchedAt WHERE id = :id")
    suspend fun updateWatchProgress(id: String, posMs: Long, durMs: Long, watchedAt: Long)

    @Query("DELETE FROM media_items")
    suspend fun clearAll()
}

@Database(entities = [MediaItemEntity::class], version = 2, exportSchema = false)
abstract class SubscriptionMediaDatabase : RoomDatabase() {
    abstract fun mediaItemDao(): MediaItemDao
}

private val PLACEHOLDER_CATEGORIES = setOf("LIVE", "MOVIES", "SERIES", "STALKER")
