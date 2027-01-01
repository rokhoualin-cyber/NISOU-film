package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.data.MasterDatabase
import com.example.core.data.MediaItemEntity
import com.example.core.data.SubscriptionDatabaseManager
import com.example.core.data.SubscriptionRepository
import com.example.core.data.toUi
import com.example.core.free.FREE_TV_SUB_ID
import com.example.core.free.FreeChannelsRepository
import com.example.core.free.FreeTvPack
import com.example.core.model.MediaType
import com.example.core.model.ProtocolType
import com.example.core.model.SubscriptionStatus
import com.example.core.model.UserSettings
import com.example.core.network.ImportedSubscriptionPayload
import com.example.core.network.M3uParser
import com.example.core.network.TvPairingPayload
import com.example.core.network.TvPairingServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
class MergeAndFreeTvTest {

    private lateinit var context: Context
    private lateinit var masterDb: MasterDatabase
    private lateinit var dbManager: SubscriptionDatabaseManager
    private lateinit var subRepo: SubscriptionRepository
    private lateinit var freeRepo: FreeChannelsRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        masterDb = Room.inMemoryDatabaseBuilder(context, MasterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dbManager = SubscriptionDatabaseManager(context)
        subRepo = SubscriptionRepository(masterDb.subscriptionDao(), dbManager)
        freeRepo = FreeChannelsRepository(dbManager)
    }

    @After
    fun tearDown() {
        dbManager.closeAndDelete(FREE_TV_SUB_ID)
        dbManager.clearAllCaches()
        masterDb.close()
    }

    @Test
    fun mergeAllSubscriptions_combinesMultiBatch_dedups_keepsOriginals_preservesFavorites() = runBlocking {
        val sub1Id = subRepo.addOrUpdateSubscription(
            name = "Source One",
            type = ProtocolType.M3U8,
            serverUrl = "https://one.example/list.m3u8",
            username = "",
            password = "",
            macAddress = "",
            makeActive = true
        )
        val sub2Id = subRepo.addOrUpdateSubscription(
            name = "Source Two",
            type = ProtocolType.XTREAM,
            serverUrl = "https://two.example:8080",
            username = "u2",
            password = "p2",
            macAddress = "",
            makeActive = false
        )

        val dao1 = dbManager.databaseFor(sub1Id).mediaItemDao()
        val dao2 = dbManager.databaseFor(sub2Id).mediaItemDao()

        // Insert 450 items in source 1 (> 400 batch size) + 2 movies
        val s1Items = (1..450).map { idx ->
            MediaItemEntity(
                id = M3uParser.stableId(sub1Id, "live-$idx"),
                title = "Live Channel $idx",
                streamUrl = "https://cdn.example/live/$idx.m3u8",
                category = "General",
                sectionTag = "LIVE_TV",
                mediaType = MediaType.LIVE.name
            )
        } + listOf(
            MediaItemEntity(
                id = M3uParser.stableId(sub1Id, "movie-1"),
                title = "Movie One",
                streamUrl = "https://cdn.example/movie/1.mp4",
                category = "Cinema",
                sectionTag = "MOVIES",
                mediaType = MediaType.MOVIE.name
            )
        )
        dao1.upsertBatchPreservingUserData(s1Items)

        // Source 2 has 10 duplicate live URLs + 3 unique series + 1 unique movie
        val s2Items = (1..10).map { idx ->
            MediaItemEntity(
                id = M3uParser.stableId(sub2Id, "dup-live-$idx"),
                title = "Dup Channel $idx",
                streamUrl = "https://cdn.example/live/$idx.m3u8",
                category = "General",
                sectionTag = "LIVE_TV",
                mediaType = MediaType.LIVE.name
            )
        } + listOf(
            MediaItemEntity(
                id = M3uParser.stableId(sub2Id, "series-1"),
                title = "Series One",
                streamUrl = "https://cdn.example/series/1",
                category = "Drama",
                sectionTag = "SERIES",
                mediaType = MediaType.SERIES.name
            ),
            MediaItemEntity(
                id = M3uParser.stableId(sub2Id, "movie-2"),
                title = "Movie Two",
                streamUrl = "https://cdn.example/movie/2.mp4",
                category = "Action",
                sectionTag = "MOVIES",
                mediaType = MediaType.MOVIE.name
            )
        )
        dao2.upsertBatchPreservingUserData(s2Items)

        val result = subRepo.mergeAllSubscriptionsIntoOne(makeActive = true)
        assertEquals(2, result.sourceCount)
        assertEquals(450, result.liveCount)
        assertEquals(2, result.movieCount)
        assertEquals(1, result.seriesCount)
        assertEquals(10, result.skippedDuplicates)

        // Merged rows retain the original subscription so playback resolves against
        // the correct Xtream/Stalker credentials rather than the synthetic merged entry.
        val mergedDaoForSources = dbManager.databaseFor(result.mergedSubId).mediaItemDao()
        val sourceOneMergedId = M3uParser.stableId(
            result.mergedSubId,
            "LIVE|https://cdn.example/live/1.m3u8"
        )
        val sourceOneMergedItem = mergedDaoForSources.getById(sourceOneMergedId)!!
        assertEquals(sub1Id, sourceOneMergedItem.sourceSubscriptionId)
        assertEquals(sub1Id, sourceOneMergedItem.toUi(result.mergedSubId).subscriptionId)
        val sourceTwoMergedId = M3uParser.stableId(
            result.mergedSubId,
            "SERIES|https://cdn.example/series/1"
        )
        assertEquals(
            sub2Id,
            mergedDaoForSources.getById(sourceTwoMergedId)!!.toUi(result.mergedSubId).subscriptionId
        )

        // Originals must still exist untouched
        val allSubs = masterDb.subscriptionDao().getAllOnce()
        assertEquals(3, allSubs.size)
        val active = subRepo.getActive()
        assertNotNull(active)
        assertTrue(SubscriptionRepository.isMerged(active!!))
        assertEquals(450, dao1.totalCount() - 1) // 450 live + 1 movie

        // Favorite an item in merged DB and verify re-merge & verifySubscription preserve it without duplicates
        val mergedDao = dbManager.databaseFor(result.mergedSubId).mediaItemDao()
        val sampleMergedId = M3uParser.stableId(result.mergedSubId, "LIVE|https://cdn.example/live/1.m3u8")
        mergedDao.setFavorite(sampleMergedId, true)

        val reVerify = subRepo.verifySubscription(result.mergedSubId, UserSettings())
        assertNull(reVerify.error)
        assertEquals(450, reVerify.syncedLiveCount)
        assertEquals(true, mergedDao.getById(sampleMergedId)?.isFavorite)
        assertEquals(453, mergedDao.totalCount())
    }

    @Test
    fun freeChannels_allPacksUseOfficialIptvOrg_andImportIsolatedFromMaster() = runBlocking {
        FreeTvPack.entries.forEach { pack ->
            assertTrue(
                "Pack ${pack.key} must use official iptv-org HTTPS playlist",
                pack.url.startsWith("https://iptv-org.github.io/iptv/")
            )
        }

        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-logo="https://logo.example/ar1.png" group-title="News",Al Jazeera Mubasher
            https://live-hls-web-ajm.getaj.net/AJM/index.m3u8
            #EXTINF:-1 group-title="General",Channel Two FTA
            https://example.org/fta/two.m3u8
        """.trimIndent()

        val imported = freeRepo.importFromReader(FreeTvPack.ARABIC, StringReader(m3u))
        assertEquals(2, imported)
        assertEquals(2, freeRepo.observeTotalCount().first())
        val counts = freeRepo.observePackCounts().first()
        assertEquals(2, counts[FreeTvPack.ARABIC.sectionTag])

        // Must never pollute MasterDatabase subscriptions
        assertTrue(masterDb.subscriptionDao().getAllOnce().isEmpty())

        // Favorite survives re-import
        val dao = dbManager.databaseFor(FREE_TV_SUB_ID).mediaItemDao()
        val first = dao.readBatch(limit = 1, offset = 0).first()
        dao.setFavorite(first.id, true)
        freeRepo.importFromReader(FreeTvPack.ARABIC, StringReader(m3u))
        assertEquals(true, dao.getById(first.id)?.isFavorite)
        assertEquals(2, dao.totalCount())
    }

    @Test
    fun tvPairing_webFormUrl_servesEntryForm_andDeliversFormSubscription() {
        val received = AtomicReference<ImportedSubscriptionPayload?>(null)
        val latch = CountDownLatch(1)
        val server = TvPairingServer(allowLoopbackForTest = true) { sub ->
            received.set(sub)
            latch.countDown()
        }

        try {
            val payload = server.start().getOrThrow()
            val qrUrl = payload.toWebPairUrl()
            assertTrue(qrUrl.startsWith("http://127.0.0.1:${payload.port}${TvPairingServer.FORM_PATH}?token="))
            // Security: QR URL must NEVER embed PIN or credentials
            assertTrue(!qrUrl.contains(payload.pin))

            val parsedFromUrl = TvPairingPayload.parse(qrUrl, allowLoopback = true)
            assertNotNull(parsedFromUrl)
            assertEquals(payload.token, parsedFromUrl!!.token)

            // Wrong token on GET form -> 401
            val badGet = (URL("http://127.0.0.1:${payload.port}/pair?token=0000000000000000").openConnection() as HttpURLConnection)
            assertEquals(401, badGet.responseCode)
            badGet.disconnect()

            // Valid GET form -> 200 HTML with subscription entry fields
            val okGet = (URL(qrUrl).openConnection() as HttpURLConnection)
            assertEquals(200, okGet.responseCode)
            val html = okGet.inputStream.bufferedReader().use { it.readText() }
            okGet.disconnect()
            assertTrue(html.contains("name=\"url\""))
            assertTrue(html.contains("name=\"pin\""))
            assertTrue(html.contains("XTREAM"))

            // Wrong PIN on form POST -> 401
            val wrongPinBody = "token=${payload.token}&pin=999999&type=XTREAM&name=Test&url=${
                URLEncoder.encode("http://panel.example:8080", "UTF-8")
            }&user=alice&pass=secret"
            val badPost = (URL("http://127.0.0.1:${payload.port}${TvPairingServer.PAIR_PATH}").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            badPost.outputStream.use { it.write(wrongPinBody.toByteArray(Charsets.UTF_8)) }
            assertEquals(401, badPost.responseCode)
            badPost.disconnect()

            // Valid form POST -> 200 HTML + callback triggered on TV
            val validBody = "token=${payload.token}&pin=${payload.pin}&type=XTREAM&name=${
                URLEncoder.encode("My Living Room IPTV", "UTF-8")
            }&url=${URLEncoder.encode("http://panel.example:8080", "UTF-8")}&user=alice&pass=secret123"
            val okPost = (URL("http://127.0.0.1:${payload.port}${TvPairingServer.PAIR_PATH}").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            okPost.outputStream.use { it.write(validBody.toByteArray(Charsets.UTF_8)) }
            assertEquals(200, okPost.responseCode)
            val respHtml = okPost.inputStream.bufferedReader().use { it.readText() }
            okPost.disconnect()
            assertTrue(respHtml.contains("Sent to TV!"))

            assertTrue(latch.await(3, TimeUnit.SECONDS))
            val sub = received.get()!!
            assertEquals("My Living Room IPTV", sub.name)
            assertEquals(ProtocolType.XTREAM, sub.type)
            assertEquals("http://panel.example:8080", sub.serverUrl)
            assertEquals("alice", sub.username)
            assertEquals("secret123", sub.password)
        } finally {
            server.stop()
        }
    }
}
