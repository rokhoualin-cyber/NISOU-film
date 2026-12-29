package com.example.core.data

import android.content.Context
import androidx.room.Room
import java.util.concurrent.ConcurrentHashMap

/**
 * Guarantees complete physical SQLite isolation per IPTV subscription.
 * Channels, movies, series, favorites, and watch history of one subscription can never
 * leak into or collide with another subscription.
 */
class SubscriptionDatabaseManager(private val context: Context) {
    private val cache = ConcurrentHashMap<Long, SubscriptionMediaDatabase>()

    fun databaseFor(subscriptionId: Long): SubscriptionMediaDatabase {
        return cache.getOrPut(subscriptionId) {
            Room.databaseBuilder(
                context.applicationContext,
                SubscriptionMediaDatabase::class.java,
                dbName(subscriptionId)
            )
                .fallbackToDestructiveMigration(dropAllTables = true)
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
