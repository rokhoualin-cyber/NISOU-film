package com.example

import android.app.Application
import androidx.room.Room
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.core.data.BuiltInCatalogSyncState
import com.example.core.data.MasterDatabase
import com.example.core.data.MediaRepository
import com.example.core.data.SettingsStore
import com.example.core.data.SubscriptionDatabaseManager
import com.example.core.data.SubscriptionRepository
import com.example.core.epg.EpgDatabase
import com.example.core.epg.EpgRepository
import com.example.core.kids.KidsIndexDatabase
import com.example.core.kids.KidsRepository
import com.example.core.model.BuiltInSubscription
import com.example.core.vault.PrivateVaultClient
import com.example.core.vault.PrivateVaultRepository
import com.example.core.vault.PrivateVaultStore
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

    val kidsDatabase: KidsIndexDatabase = Room.databaseBuilder(
        application,
        KidsIndexDatabase::class.java,
        KidsIndexDatabase.DB_NAME
    )
        .addMigrations(KidsIndexDatabase.MIGRATION_1_2)
        .build()

    val subscriptionRepository = SubscriptionRepository(
        dao = masterDatabase.subscriptionDao(),
        dbManager = dbManager
    )

    val mediaRepository = MediaRepository(dbManager)

    val freeChannelsRepository = com.example.core.free.FreeChannelsRepository(dbManager)

    val kidsRepository = KidsRepository(
        masterDao = masterDatabase.subscriptionDao(),
        dbManager = dbManager,
        kidsDao = kidsDatabase.kidsIndexDao()
    )

    val privateVaultStore = PrivateVaultStore(application)
    val privateVaultClient = PrivateVaultClient()
    val privateVaultRepository = PrivateVaultRepository(
        store = privateVaultStore,
        client = privateVaultClient,
        subscriptionRepository = subscriptionRepository
    )

    val epgDatabase: EpgDatabase = Room.databaseBuilder(
        application,
        EpgDatabase::class.java,
        EpgDatabase.DB_NAME
    )
        .fallbackToDestructiveMigration(dropAllTables = true)
        .build()

    val epgRepository = EpgRepository(
        context = application,
        dao = epgDatabase.epgDao()
    )

    val updateCoordinator = com.example.core.update.UpdateCoordinator(application)
}

class Nisou4kApp : Application(), ImageLoaderFactory {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Seed the bundled subscriptions once, without replacing user entries, then verify and
        // import their catalogs automatically so content is ready on first launch.
        appScope.launch {
            BuiltInCatalogSyncState.setSyncing(true)
            try {
                runCatching {
                    val repository = container.subscriptionRepository
                    val ids = DefaultSubscriptionSeeder(
                        dao = container.masterDatabase.subscriptionDao(),
                        repository = repository
                    ).seed()
                    if (ids.isEmpty()) return@runCatching

                    // The first seeded source (the build-time configured Noor TV Mine 4K) is the
                    // preferred active source when no active/content-bearing subscription exists yet.
                    val current = repository.getActive()
                    val activeIsEmpty = current == null || (
                        BuiltInSubscription.isBuiltIn(current) &&
                            (current.liveCount + current.movieCount + current.seriesCount) == 0
                        )
                    if (activeIsEmpty && current?.id != ids.first()) {
                        repository.setActive(ids.first())
                    }

                    val settings = container.settingsStore.settingsFlow.first()
                    // Import each provider catalog sequentially to respect panels with one connection.
                    ids.forEach { id ->
                        // Only run the automatic import once per source. Verification and sync
                        // update lastUpdatedEpochMs, so opening the app later won't repeatedly
                        // hammer provider panels or reload thousands of existing catalog rows.
                        // Failed/empty sources are retried on a later launch.
                        val row = container.masterDatabase.subscriptionDao().getById(id)
                            ?: return@forEach
                        val importedCount = row.liveCount + row.movieCount + row.seriesCount
                        if (row.status == "CONNECTED" && importedCount > 0 && row.lastUpdatedEpochMs != 0L) {
                            return@forEach
                        }
                        val verification = repository.verifySubscription(id, settings)
                        if (verification.error == null && verification.sampleStreamsVerified > 0) {
                            repository.syncAllCatalog(id, settings)
                        }
                    }
                    runCatching { container.kidsRepository.refreshFullIndex() }
                }
            } finally {
                BuiltInCatalogSyncState.setSyncing(false)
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
