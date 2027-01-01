package com.example.core.epg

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

/**
 * Isolated Room database exclusively for XMLTV EPG schedules and channel reminders.
 * Never alters or migrates `nisou4k_master.db` or any subscription catalog database.
 */
@Entity(tableName = "epg_sources")
data class EpgSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val label: String,
    val url: String,
    val subscriptionId: Long? = null,
    val isAutoXtream: Boolean = false,
    val lastSyncedEpochMs: Long = 0L,
    val channelCount: Int = 0,
    val programCount: Int = 0,
    val lastError: String? = null
)

@Entity(
    tableName = "epg_channels",
    primaryKeys = ["sourceId", "xmltvIdLower"],
    indices = [
        Index(value = ["sourceId"]),
        Index(value = ["normalizedName"])
    ]
)
data class EpgChannelEntity(
    val sourceId: Long,
    val xmltvId: String,
    val xmltvIdLower: String,
    val displayName: String,
    val normalizedName: String,
    val altNormalizedNames: String = "",
    val iconUrl: String = ""
)

@Entity(
    tableName = "epg_programmes",
    indices = [
        Index(value = ["sourceId"]),
        Index(value = ["channelKey", "startEpochMs"]),
        Index(value = ["stopEpochMs"])
    ]
)
data class EpgProgrammeEntity(
    @PrimaryKey val id: String,
    val sourceId: Long,
    val channelKey: String,
    val title: String,
    val description: String = "",
    val category: String = "",
    val startEpochMs: Long,
    val stopEpochMs: Long
)

@Entity(
    tableName = "epg_reminders",
    indices = [
        Index(value = ["triggerAtEpochMs"]),
        Index(value = ["subscriptionId", "mediaItemId", "startEpochMs"], unique = true)
    ]
)
data class EpgReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val requestCode: Int,
    val subscriptionId: Long,
    val mediaItemId: String,
    val channelTitle: String,
    val streamUrl: String,
    val logoUrl: String = "",
    val category: String = "",
    val sectionTag: String = "LIVE_TV",
    val languageTag: String = "INT",
    val programTitle: String,
    val startEpochMs: Long,
    val stopEpochMs: Long,
    val leadMinutes: Int = 5,
    val triggerAtEpochMs: Long,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Dao
interface EpgDao {
    // --- Sources ---
    @Query("SELECT * FROM epg_sources ORDER BY isAutoXtream DESC, id ASC")
    fun observeSources(): Flow<List<EpgSourceEntity>>

    @Query("SELECT * FROM epg_sources ORDER BY isAutoXtream DESC, id ASC")
    suspend fun getAllSourcesOnce(): List<EpgSourceEntity>

    @Query("SELECT * FROM epg_sources WHERE id = :id LIMIT 1")
    suspend fun getSourceById(id: Long): EpgSourceEntity?

    @Query("SELECT * FROM epg_sources WHERE subscriptionId = :subId AND isAutoXtream = 1 LIMIT 1")
    suspend fun getAutoXtreamSource(subId: Long): EpgSourceEntity?

    @Query("SELECT * FROM epg_sources WHERE url = :url LIMIT 1")
    suspend fun getSourceByUrl(url: String): EpgSourceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSource(entity: EpgSourceEntity): Long

    @Query("DELETE FROM epg_sources WHERE id = :id")
    suspend fun deleteSourceById(id: Long)

    // --- Channels ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannels(rows: List<EpgChannelEntity>)

    @Query("DELETE FROM epg_channels WHERE sourceId = :sourceId")
    suspend fun deleteChannelsForSource(sourceId: Long)

    @Query("SELECT * FROM epg_channels WHERE xmltvIdLower = :key LIMIT 20")
    suspend fun findChannelsByXmltvId(key: String): List<EpgChannelEntity>

    @Query(
        """
        SELECT * FROM epg_channels
        WHERE normalizedName = :norm
           OR altNormalizedNames LIKE '%|' || :norm || '|%'
        LIMIT 20
        """
    )
    suspend fun findChannelsByNormalizedName(norm: String): List<EpgChannelEntity>

    // --- Programmes ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProgrammes(rows: List<EpgProgrammeEntity>)

    @Query("DELETE FROM epg_programmes WHERE sourceId = :sourceId")
    suspend fun deleteProgrammesForSource(sourceId: Long)

    @Query("DELETE FROM epg_programmes WHERE stopEpochMs < :cutoffMs")
    suspend fun deleteExpiredProgrammes(cutoffMs: Long)

    @Query(
        """
        SELECT * FROM epg_programmes
        WHERE sourceId = :sourceId
          AND channelKey = :channelKey
          AND stopEpochMs > :nowMs
        ORDER BY startEpochMs ASC
        LIMIT :limit
        """
    )
    suspend fun getUpcomingForChannel(
        sourceId: Long,
        channelKey: String,
        nowMs: Long,
        limit: Int = 80
    ): List<EpgProgrammeEntity>

    @Query(
        """
        SELECT * FROM epg_programmes
        WHERE channelKey IN (:channelKeys)
          AND stopEpochMs > :nowMs
        ORDER BY startEpochMs ASC
        LIMIT :limit
        """
    )
    suspend fun getUpcomingForKeys(
        channelKeys: List<String>,
        nowMs: Long,
        limit: Int = 80
    ): List<EpgProgrammeEntity>

    @Transaction
    suspend fun deleteSourceAndData(sourceId: Long) {
        deleteProgrammesForSource(sourceId)
        deleteChannelsForSource(sourceId)
        deleteSourceById(sourceId)
    }

    // --- Reminders ---
    @Query("SELECT * FROM epg_reminders WHERE startEpochMs > :cutoffMs ORDER BY triggerAtEpochMs ASC")
    fun observeUpcomingReminders(cutoffMs: Long = System.currentTimeMillis() - 30 * 60_000L): Flow<List<EpgReminderEntity>>

    @Query("SELECT * FROM epg_reminders ORDER BY triggerAtEpochMs ASC")
    suspend fun getAllRemindersOnce(): List<EpgReminderEntity>

    @Query("SELECT * FROM epg_reminders WHERE id = :id LIMIT 1")
    suspend fun getReminderById(id: Long): EpgReminderEntity?

    @Query(
        """
        SELECT * FROM epg_reminders
        WHERE subscriptionId = :subId AND mediaItemId = :mediaItemId AND startEpochMs = :startMs
        LIMIT 1
        """
    )
    suspend fun findReminder(subId: Long, mediaItemId: String, startMs: Long): EpgReminderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReminder(entity: EpgReminderEntity): Long

    @Query("DELETE FROM epg_reminders WHERE id = :id")
    suspend fun deleteReminderById(id: Long)

    @Query("DELETE FROM epg_reminders WHERE stopEpochMs < :cutoffMs")
    suspend fun deleteExpiredReminders(cutoffMs: Long)
}

@Database(
    entities = [
        EpgSourceEntity::class,
        EpgChannelEntity::class,
        EpgProgrammeEntity::class,
        EpgReminderEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class EpgDatabase : RoomDatabase() {
    abstract fun epgDao(): EpgDao

    companion object {
        const val DB_NAME = "nisou4k_epg.db"
    }
}
