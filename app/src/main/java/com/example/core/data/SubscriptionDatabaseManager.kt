package com.example.core.data

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.concurrent.ConcurrentHashMap

/**
 * Guarantees complete physical SQLite isolation per IPTV subscription.
 * Channels, movies, series, favorites, and watch history of one subscription can never
 * leak into or collide with another subscription.
 */
class SubscriptionDatabaseManager(private val context: Context) {
    private val migration1To2 = object : Migration(1, 2) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL("ALTER TABLE media_items ADD COLUMN sourceSubscriptionId INTEGER NOT NULL DEFAULT 0")
        }
    }
    private val cache = ConcurrentHashMap<Long, SubscriptionMediaDatabase>()

    fun databaseFor(subscriptionId: Long): SubscriptionMediaDatabase {
        return cache.getOrPut(subscriptionId) {
            Room.databaseBuilder(
                context.applicationContext,
                SubscriptionMediaDatabase::class.java,
                dbName(subscriptionId)
            )
                .addMigrations(migration1To2)
                .build()
        }
    }

    fun closeAndDelete(subscriptionId: Long) {
        val db = cache.remove(subscriptionId)
        runCatching { db?.close() }
        runCatching { context.deleteDatabase(dbName(subscriptionId)) }
    }

    fun clearAllCaches() {
        cache.values.forEach { db -> runCatching { db.close() } }
        cache.clear()
    }

    private fun dbName(subscriptionId: Long): String = "nisou4k_sub_${subscriptionId}.db"
}
