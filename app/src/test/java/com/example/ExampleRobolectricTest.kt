package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.data.MasterDatabase
import com.example.core.data.MediaItemEntity
import com.example.core.data.SubscriptionDatabaseManager
import com.example.core.data.SubscriptionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun appName_isNisou4k() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("NISOU4K", context.getString(R.string.app_name))
    }

    @Test
    fun subscriptions_haveIsolatedDatabasesAndSafeDelete() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbManager = SubscriptionDatabaseManager(context)

        val master = Room.inMemoryDatabaseBuilder(context, MasterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val subDao = master.subscriptionDao()

        val idA = subDao.insert(
            SubscriptionEntity(
                name = "Sub A",
                protocolType = "XTREAM",
                encryptedServerUrl = "PLAIN:https://a.example",
                encryptedUsername = "PLAIN:u1",
                encryptedPassword = "PLAIN:p1",
                encryptedMac = "",
                redactedHost = "a.example",
                isActive = true
            )
        )
        val idB = subDao.insert(
            SubscriptionEntity(
                name = "Sub B",
                protocolType = "M3U",
                encryptedServerUrl = "PLAIN:https://b.example/list.m3u",
                encryptedUsername = "",
                encryptedPassword = "",
                encryptedMac = "",
                redactedHost = "b.example"
            )
        )

        dbManager.databaseFor(idA).mediaItemDao().insertAllIgnore(
            listOf(MediaItemEntity(id = "item_a1", title = "Channel A", streamUrl = "https://a.example/1.m3u8"))
        )
        dbManager.databaseFor(idB).mediaItemDao().insertAllIgnore(
            listOf(MediaItemEntity(id = "item_b1", title = "Channel B", streamUrl = "https://b.example/1.m3u8"))
        )

        // Verify strict physical isolation
        assertEquals(1, dbManager.databaseFor(idA).mediaItemDao().totalCount())
        assertNull(dbManager.databaseFor(idA).mediaItemDao().getById("item_b1"))
        assertEquals(1, dbManager.databaseFor(idB).mediaItemDao().totalCount())
        assertNull(dbManager.databaseFor(idB).mediaItemDao().getById("item_a1"))

        // Verify deleting Sub A leaves Sub B intact
        subDao.deleteById(idA)
        dbManager.closeAndDelete(idA)
        assertEquals(1, subDao.observeAll().first().size)
        assertEquals("Sub B", subDao.observeAll().first().first().name)
        assertEquals(1, dbManager.databaseFor(idB).mediaItemDao().totalCount())

        dbManager.clearAllCaches()
        master.close()
    }

    @Test
    fun qrTransferCodec_roundTripsJsonAndBitmap() {
        val encoded = com.example.core.network.QrTransferCodec.encodePayload(
            name = "Home TV",
            type = com.example.core.model.ProtocolType.XTREAM,
            serverUrl = "https://iptv.example.com",
            username = "u1",
            password = "p1",
            macAddress = ""
        )
        val parsed = com.example.core.network.QrTransferCodec.parseTransferString(encoded)
        org.junit.Assert.assertNotNull(parsed)
        assertEquals("Home TV", parsed!!.name)
        assertEquals(com.example.core.model.ProtocolType.XTREAM, parsed.type)
        assertEquals("u1", parsed.username)

        val bitmap = com.example.core.network.QrTransferCodec.generateQrBitmap(encoded, 256)
        org.junit.Assert.assertNotNull(bitmap)
        val decoded = com.example.core.network.QrTransferCodec.decodeQrBitmap(bitmap!!)
        assertEquals(encoded, decoded)
    }

    @Test
    fun localM3uFile_verifiesAndKeepsAllPreviousSubscriptions() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempFile = java.io.File(context.cacheDir, "test_local.m3u")
        tempFile.writeText(
            """
            #EXTM3U
            #EXTINF:-1 group-title="Sports",Arena HD
            http://stream.local/live/1.m3u8
            #EXTINF:-1 group-title="Movies",Cinema 2025
            http://stream.local/movie/2.mp4
            """.trimIndent()
        )
        val master = Room.inMemoryDatabaseBuilder(context, MasterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dbManager = SubscriptionDatabaseManager(context)
        val repo = com.example.core.data.SubscriptionRepository(master.subscriptionDao(), dbManager)

        val firstId = repo.addOrUpdateSubscription(
            name = "Xtream Panel",
            type = com.example.core.model.ProtocolType.XTREAM,
            serverUrl = "http://panel.local:8080",
            username = "u1",
            password = "p1",
            macAddress = "",
            makeActive = true
        )
        val secondId = repo.addOrUpdateSubscription(
            name = "Local M3U",
            type = com.example.core.model.ProtocolType.M3U,
            serverUrl = tempFile.toURI().toString(),
            username = "",
            password = "",
            macAddress = "",
            makeActive = false
        )

        val all = repo.allSubscriptions.first()
        assertEquals(2, all.size)
        assertEquals(firstId, repo.getActive()?.id)

        val verify = repo.verifySubscription(secondId, com.example.core.model.UserSettings())
        assertNull(verify.error)
        assertEquals(2, verify.sampleStreamsVerified)

        tempFile.delete()
        dbManager.clearAllCaches()
        master.close()
    }

    @Test
    fun dnsFailure_preservesSubscriptionAndReportsAlternateDoh() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val master = Room.inMemoryDatabaseBuilder(context, MasterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dbManager = SubscriptionDatabaseManager(context)
        val repo = com.example.core.data.SubscriptionRepository(master.subscriptionDao(), dbManager)

        val originalUrl = "http://8kstronk.online:8080/get.php"
        val subId = repo.addOrUpdateSubscription(
            name = "11",
            type = com.example.core.model.ProtocolType.M3U,
            serverUrl = originalUrl,
            username = "",
            password = "",
            macAddress = "",
            makeActive = true
        )

        val failingDns = com.example.core.network.DnsLookupBackend { host ->
            throw java.net.UnknownHostException("Unable to resolve host \"$host\": No address associated with hostname")
        }
        val alternateWorkingDns = com.example.core.network.DnsLookupBackend {
            listOf(java.net.InetAddress.getByName("198.51.100.42"))
        }

        val verify = repo.verifySubscription(
            subscriptionId = subId,
            settings = com.example.core.model.UserSettings(dnsMode = com.example.core.model.DnsMode.SYSTEM),
            primaryDnsBackend = failingDns,
            alternateDnsBackend = alternateWorkingDns
        )

        // Must be DnsFailure — never SessionExpired, and never HTTPS-upgraded
        org.junit.Assert.assertTrue(verify.error is com.example.core.model.IptvError.DnsFailure)
        assertEquals(com.example.core.model.DnsCheckStatus.UNRESOLVED, verify.dnsResult?.status)
        assertEquals(com.example.core.model.DnsCheckStatus.RESOLVED, verify.alternateDnsResult?.status)

        // Subscription & exact HTTP URL must be preserved untouched
        val saved = repo.allSubscriptions.first().first()
        assertEquals(originalUrl, saved.serverUrl)
        org.junit.Assert.assertTrue(saved.usesPlainHttp)
        assertEquals(com.example.core.model.SubscriptionStatus.ERROR, saved.status)
        assertEquals("DNS_ERROR", saved.lastErrorCode)

        dbManager.clearAllCaches()
        master.close()
    }

    @Test
    fun qrTransferCodec_decodesEncodedXtreamStalkerAndRejectsMalformed() {
        val encodedXtream = "http://my.panel.tv:8080/player_api.php?username=john%20doe&password=p%40ss%21"
        val parsed = com.example.core.network.QrTransferCodec.parseTransferString(encodedXtream)
        org.junit.Assert.assertNotNull(parsed)
        assertEquals(com.example.core.model.ProtocolType.XTREAM, parsed!!.type)
        assertEquals("http://my.panel.tv:8080", parsed.serverUrl)
        assertEquals("john doe", parsed.username)
        assertEquals("p@ss!", parsed.password)

        val stalker = com.example.core.network.QrTransferCodec.parseTransferString(
            "http://mag.example.tv/c/portal.php?mac=001a79aabbcc"
        )
        org.junit.Assert.assertNotNull(stalker)
        assertEquals(com.example.core.model.ProtocolType.STALKER, stalker!!.type)
        assertEquals("00:1A:79:AA:BB:CC", stalker.macAddress)

        assertNull(com.example.core.network.QrTransferCodec.parseTransferString("http://"))
        assertNull(com.example.core.network.QrTransferCodec.parseTransferString("not-a-valid-payload"))
    }

    @Test
    fun xtreamSeriesInfo_parsesSeasonsAndPlayableEpisodeUrls() {
        val json = """
            {
              "info": {
                "name": "American Gods",
                "plot": "Shadow Moon meets Mr. Wednesday.",
                "rating": "7.9",
                "genre": "Fantasy, Drama"
              },
              "episodes": {
                "1": [
                  {
                    "id": "9001",
                    "episode_num": 1,
                    "title": "The Bone Orchard",
                    "container_extension": "mp4",
                    "info": { "duration": "62m", "plot": "Pilot episode", "movie_image": "https://img/ep1.jpg" }
                  }
                ],
                "2": [
                  {
                    "id": "9002",
                    "episode_num": 1,
                    "title": "House on the Rock",
                    "container_extension": "mkv"
                  }
                ]
              }
            }
        """.trimIndent()

        val result = com.example.core.network.XtreamClient.parseSeriesInfoJson(
            subscriptionId = 7L,
            baseUrl = "http://panel.test:8080",
            username = "u1",
            password = "p1",
            seriesTitle = "American Gods",
            fallbackPoster = "https://img/poster.jpg",
            rawJson = json
        )
        org.junit.Assert.assertNotNull(result)
        assertEquals("7.9", result!!.rating)
        assertEquals(listOf(1, 2), result.seasons.keys.toList())
        assertEquals(
            "http://panel.test:8080/series/u1/p1/9001.mp4",
            result.seasons[1]!!.first().streamUrl
        )
        assertEquals("62m", result.seasons[1]!!.first().durationLabel)
        assertEquals(
            "http://panel.test:8080/series/u1/p1/9002.mkv",
            result.seasons[2]!!.first().streamUrl
        )
    }
}
