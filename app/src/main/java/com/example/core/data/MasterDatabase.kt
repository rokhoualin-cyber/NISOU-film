package com.example.core.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "subscriptions")
data class SubscriptionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val protocolType: String,
    val encryptedServerUrl: String,
    val encryptedUsername: String,
    val encryptedPassword: String,
    val encryptedMac: String,
    val redactedHost: String,
    val isActive: Boolean = false,
    val status: String = "IDLE",
    val lastUpdatedEpochMs: Long = 0L,
    val lastErrorCode: String? = null,
    val lastErrorMessage: String? = null,
    val lastErrorSuggestion: String? = null,
    val liveCount: Int = 0,
    val movieCount: Int = 0,
    val seriesCount: Int = 0,
    val expiryEpochMs: Long? = null
)

@Dao
interface SubscriptionDao {
    @Query("SELECT * FROM subscriptions ORDER BY isActive DESC, id DESC")
    fun observeAll(): Flow<List<SubscriptionEntity>>

    @Query("SELECT * FROM subscriptions ORDER BY isActive DESC, id DESC")
    suspend fun getAllOnce(): List<SubscriptionEntity>

    @Query("SELECT * FROM subscriptions WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SubscriptionEntity?

    @Query("SELECT * FROM subscriptions WHERE name = :name LIMIT 1")
    suspend fun getByName(name: String): SubscriptionEntity?

    @Query("SELECT * FROM subscriptions WHERE isActive = 1 LIMIT 1")
    fun observeActive(): Flow<SubscriptionEntity?>

    @Query("SELECT * FROM subscriptions WHERE isActive = 1 LIMIT 1")
    suspend fun getActive(): SubscriptionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: SubscriptionEntity): Long

    @Update
    suspend fun update(entity: SubscriptionEntity)

    @Query("UPDATE subscriptions SET isActive = 0")
    suspend fun deactivateAll()

    @Query("UPDATE subscriptions SET isActive = 1 WHERE id = :id")
    suspend fun activateById(id: Long)

    @Query("DELETE FROM subscriptions WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Database(entities = [SubscriptionEntity::class], version = 1, exportSchema = false)
abstract class MasterDatabase : RoomDatabase() {
    abstract fun subscriptionDao(): SubscriptionDao
}
