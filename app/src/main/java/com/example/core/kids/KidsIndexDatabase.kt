package com.example.core.kids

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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Dedicated SQLite index exclusively for NISOU KIDS.
 * Completely separate from nisou4k_master.db and all isolated nisou4k_sub_{id}.db databases,
 * so adding/updating NISOU KIDS never alters or wipes user subscriptions or existing channels.
 */
@Entity(
    tableName = "kids_channels",
    indices = [
        Index(value = ["primaryCategory"]),
        Index(value = ["languageTag"]),
        Index(value = ["hasPlayableSource"]),
        Index(value = ["isFavorite"]),
        Index(value = ["displayName"])
    ]
)
data class KidsChannelEntity(
    @PrimaryKey val canonicalKey: String,
    val displayName: String,
    val logoUrl: String = "",
    val primaryCategory: String,
    /** Pipe-wrapped category tokens, e.g. "|CARTOON_CHANNELS|ARABIC_KIDS|", enabling exact LIKE matching. */
    val categoriesTokens: String,
    val languageTag: String = "INT",
    val region: String = "Global",
    val accessType: String = "SUB",
    val sourceCount: Int = 0,
    val isFavorite: Boolean = false,
    val hasPlayableSource: Boolean = false,
    val ageGroup: String = "ALL_AGES",
    val epgCurrent: String? = null,
    val epgNext: String? = null,
    val updatedAtMs: Long = 0L
)

@Entity(
    tableName = "kids_sources",
    indices = [
        Index(value = ["canonicalKey"]),
        Index(value = ["subscriptionId"])
    ]
)
data class KidsSourceEntity(
    @PrimaryKey val sourceId: String,
    val canonicalKey: String,
    val subscriptionId: Long,
    val subscriptionName: String,
    val protocolType: String,
    val mediaItemId: String,
    val title: String,
    val streamUrl: String,
    val logoUrl: String = "",
    val category: String = "",
    val languageTag: String = "INT",
    val mediaType: String = "LIVE",
    val httpHeadersJson: String = "",
    val isFavorite: Boolean = false,
    val epgCurrent: String? = null,
    val epgNext: String? = null,
    val updatedAtMs: Long = 0L
)

@Dao
interface KidsIndexDao {

    @Query(
        """
        SELECT * FROM kids_channels
        WHERE (:categoryKey = 'ALL' OR categoriesTokens LIKE '%|' || :categoryKey || '|%')
          AND (:mode = 'ALL'
               OR (:mode = 'PLAYABLE' AND hasPlayableSource = 1)
               OR (:mode = 'GUIDE' AND hasPlayableSource = 0))
          AND (:query = '' OR displayName LIKE '%' || :query || '%' OR region LIKE '%' || :query || '%' OR languageTag LIKE '%' || :query || '%')
        ORDER BY hasPlayableSource DESC, isFavorite DESC, sourceCount DESC, displayName ASC
        """
    )
    fun pagingChannels(
        categoryKey: String,
        mode: String,
        query: String
    ): PagingSource<Int, KidsChannelEntity>

    @Query("SELECT * FROM kids_channels")
    fun observeAllChannelsForStats(): Flow<List<KidsChannelEntity>>

    @Query("SELECT COUNT(*) FROM kids_channels WHERE hasPlayableSource = 1")
    fun observePlayableCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM kids_channels WHERE hasPlayableSource = 0")
    fun observeGuideCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM kids_sources")
    fun observeSourceCount(): Flow<Int>

    @Query("SELECT COUNT(DISTINCT subscriptionId) FROM kids_sources")
    fun observeMatchedSubscriptionsCount(): Flow<Int>

    @Query("SELECT MAX(updatedAtMs) FROM kids_channels")
    fun observeLastUpdatedAtMs(): Flow<Long?>

    @Query("SELECT * FROM kids_channels WHERE canonicalKey = :canonicalKey LIMIT 1")
    suspend fun getChannel(canonicalKey: String): KidsChannelEntity?

    @Query("SELECT * FROM kids_channels WHERE isFavorite = 1")
    suspend fun getFavoriteChannels(): List<KidsChannelEntity>

    @Query("SELECT * FROM kids_sources WHERE canonicalKey = :canonicalKey ORDER BY isFavorite DESC, subscriptionName ASC, title ASC")
    suspend fun getSourcesForChannel(canonicalKey: String): List<KidsSourceEntity>

    @Query("SELECT * FROM kids_sources WHERE subscriptionId = :subscriptionId")
    suspend fun getSourcesForSubscription(subscriptionId: Long): List<KidsSourceEntity>

    @Query("SELECT * FROM kids_sources")
    suspend fun getAllSourcesOnce(): List<KidsSourceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChannels(items: List<KidsChannelEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSources(items: List<KidsSourceEntity>)

    @Query("DELETE FROM kids_channels")
    suspend fun clearChannels()

    @Query("DELETE FROM kids_sources")
    suspend fun clearSources()

    @Query("DELETE FROM kids_sources WHERE subscriptionId = :subscriptionId")
    suspend fun deleteSourcesForSubscription(subscriptionId: Long)

    @Query("UPDATE kids_channels SET isFavorite = :favorite WHERE canonicalKey = :canonicalKey")
    suspend fun setChannelFavorite(canonicalKey: String, favorite: Boolean)

    @Query("UPDATE kids_sources SET isFavorite = :favorite WHERE sourceId = :sourceId")
    suspend fun setSourceFavorite(sourceId: String, favorite: Boolean)

    @Query("UPDATE kids_channels SET epgCurrent = :current, epgNext = :next WHERE canonicalKey = :canonicalKey")
    suspend fun updateChannelEpg(canonicalKey: String, current: String?, next: String?)

    @Query("UPDATE kids_sources SET epgCurrent = :current, epgNext = :next WHERE sourceId = :sourceId")
    suspend fun updateSourceEpg(sourceId: String, current: String?, next: String?)

    @Transaction
    suspend fun replaceFullIndex(
        channels: List<KidsChannelEntity>,
        sources: List<KidsSourceEntity>,
        chunkSize: Int = 400
    ) {
        clearSources()
        clearChannels()
        channels.chunked(chunkSize).forEach { upsertChannels(it) }
        sources.chunked(chunkSize).forEach { upsertSources(it) }
    }
}

@Database(
    entities = [KidsChannelEntity::class, KidsSourceEntity::class],
    version = 2,
    exportSchema = false
)
abstract class KidsIndexDatabase : RoomDatabase() {
    abstract fun kidsIndexDao(): KidsIndexDao

    companion object {
        const val DB_NAME = "nisou4k_kids_index.db"

        /**
         * Non-destructive migration adding the `ageGroup` classification column while
         * preserving all user favorites and indexed sources intact.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE kids_channels ADD COLUMN ageGroup TEXT NOT NULL DEFAULT 'ALL_AGES'"
                )
            }
        }
    }
}
