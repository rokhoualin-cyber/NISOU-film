package com.example

import android.app.Application
import androidx.room.Room
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.core.data.MasterDatabase
import com.example.core.data.MediaRepository
import com.example.core.data.SettingsStore
import com.example.core.data.SubscriptionDatabaseManager
import com.example.core.data.SubscriptionRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

class AppContainer(application: Application) {
    val settingsStore = SettingsStore(application)
    val dbManager = SubscriptionDatabaseManager(application)

    val masterDatabase: MasterDatabase = Room.databaseBuilder(
        application,
        MasterDatabase::class.java,
        "nisou4k_master.db"
    )
        .fallbackToDestructiveMigration(dropAllTables = true)
        .build()

    val subscriptionRepository = SubscriptionRepository(
        dao = masterDatabase.subscriptionDao(),
        dbManager = dbManager
    )

    val mediaRepository = MediaRepository(dbManager)

    val updateCoordinator = com.example.core.update.UpdateCoordinator(application)
}

class Nisou4kApp : Application(), ImageLoaderFactory {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Seed the three owner-configured subscriptions once, without replacing user entries.
        appScope.launch {
            runCatching {
                val repository = container.subscriptionRepository
                val ids = DefaultSubscriptionSeeder(
                    dao = container.masterDatabase.subscriptionDao(),
                    repository = repository
                ).seed()
                val settings = container.settingsStore.settingsFlow.first()
                // Import each provider catalog sequentially to respect panels with one connection.
                ids.forEach { id ->
                    // Only run the automatic first-install import once. Verification and sync
                    // update lastUpdatedEpochMs, so opening the app later won't repeatedly
                    // hammer provider panels or reload thousands of existing catalog rows.
                    val current = container.masterDatabase.subscriptionDao().getById(id)
                        ?: return@forEach
                    if (current.lastUpdatedEpochMs != 0L || current.status != "IDLE") {
                        return@forEach
                    }
                    val verification = repository.verifySubscription(id, settings)
                    if (verification.error == null && verification.sampleStreamsVerified > 0) {
                        repository.syncAllCatalog(id, settings)
                    }
                }
            }
        }
    }

    /**
     * Memory-conscious Coil ImageLoader tuned for both smartphones and low-RAM Android TV devices.
     */
    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.18)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("nisou4k_img_cache"))
                    .maxSizeBytes(64L * 1024L * 1024L)
                    .build()
            }
            .crossfade(200)
            .respectCacheHeaders(false)
            .build()
    }
}
