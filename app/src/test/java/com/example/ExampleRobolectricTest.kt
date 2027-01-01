package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.data.MasterDatabase
import com.example.core.data.MediaItemEntity
import com.example.core.data.SubscriptionDatabaseManager
import com.example.core.data.SubscriptionEntity
import com.example.core.network.fetchAccountDiagnostics
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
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

    @Test
    fun vodInfoJson_parsesXtreamMovieMetadataAndRuntime() {
        val json = """
            {
              "info": {
                "plot": "A lone pilot crosses a storm to save her crew.",
                "genre": "Sci-Fi, Drama",
                "cast": "Nora Vale, Idris Kade",
                "releasedate": "2024-05-17",
                "duration": "2h 5m",
                "rating": "7.8",
                "movie_image": "https://cdn.example/poster.jpg"
              },
              "movie_data": { "name": "Storm Runner" }
            }
        """.trimIndent()
        val info = com.example.core.network.XtreamClient.parseVodInfoJson(
            fallbackTitle = "Fallback Title",
            fallbackYear = 2019,
            rawJson = json
        )
        org.junit.Assert.assertNotNull(info)
        assertEquals("Storm Runner", info!!.title)
        assertEquals("A lone pilot crosses a storm to save her crew.", info.plot)
        assertEquals("Sci-Fi, Drama", info.genre)
        assertEquals("Nora Vale, Idris Kade", info.cast)
        assertEquals(2024, info.year)
        assertEquals(7_500_000L, info.durationMs)
        assertEquals("7.8", info.rating)
        assertEquals("https://cdn.example/poster.jpg", info.posterUrl)
    }

    @Test
    fun vodInfoJson_fallsBackToCatalogYearAndHandlesOddPayloads() {
        val json = """{"info":{"description":"Only a description","duration":"112 mins"},"movie_data":{"name":"Old Film"}}"""
        val info = com.example.core.network.XtreamClient.parseVodInfoJson("Old Film", 1999, json)
        org.junit.Assert.assertNotNull(info)
        assertEquals("Only a description", info!!.plot)
        assertEquals(1999, info.year)
        assertEquals(112 * 60_000L, info.durationMs)
        val compact = com.example.core.network.XtreamClient.parseVodInfoJson("Compact", null, """{"info":{"duration":"1h30m"}}""")
        org.junit.Assert.assertNotNull(compact)
        assertEquals(90 * 60_000L, compact!!.durationMs)
        val words = com.example.core.network.XtreamClient.parseVodInfoJson("Words", null, """{"info":{"duration":"1 hour 5 minutes"}}""")
        org.junit.Assert.assertNotNull(words)
        assertEquals(65 * 60_000L, words!!.durationMs)
        assertNull(com.example.core.network.XtreamClient.parseVodInfoJson("x", null, "{}"))
        assertNull(com.example.core.network.XtreamClient.parseVodInfoJson("x", null, "not json"))
    }

    @Test
    fun m3uGetPhp_verifiesAndSyncsViaPlayerApiWithoutMutatingUrl() = runTest {
        val getPhpHits = java.util.concurrent.atomic.AtomicInteger(0)
        val playerApiHits = java.util.concurrent.atomic.AtomicInteger(0)
        val server = java.net.ServerSocket(0, 10, java.net.InetAddress.getLoopbackAddress())
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val thread = Thread {
            while (running.get()) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                try {
                    sock.use {
                        val reader = it.getInputStream().bufferedReader()
                        val requestLine = reader.readLine() ?: return@use
                        while (true) {
                            val h = reader.readLine() ?: break
                            if (h.isEmpty()) break
                        }
                        val path = requestLine.split(" ").getOrNull(1).orEmpty()
                        val body = when {
                            path.startsWith("/get.php") -> {
                                getPhpHits.incrementAndGet()
                                Thread.sleep(100)
                                "#EXTM3U"
                            }
                            path.startsWith("/player_api.php") && path.contains("action=get_live_streams") -> {
                                playerApiHits.incrementAndGet()
                                """[{"stream_id":101,"name":"BeIN 4K","category_name":"Sports","stream_icon":""}]"""
                            }
                            path.startsWith("/player_api.php") && path.contains("action=get_vod_streams") -> {
                                playerApiHits.incrementAndGet()
                                """[{"stream_id":202,"name":"Atlas Movie","category_name":"Movies","container_extension":"mp4"}]"""
                            }
                            path.startsWith("/player_api.php") && path.contains("action=get_series") -> {
                                playerApiHits.incrementAndGet()
                                """[{"series_id":303,"name":"Horizon","category_name":"Drama"}]"""
                            }
                            path.startsWith("/player_api.php") -> {
                                playerApiHits.incrementAndGet()
                                """{"user_info":{"auth":1,"status":"Active","max_connections":"1","active_cons":"0"}}"""
                            }
                            else -> ""
                        }
                        val bytes = body.toByteArray(Charsets.UTF_8)
                        val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        it.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                        it.getOutputStream().write(bytes)
                        it.getOutputStream().flush()
                    }
                } catch (_: Exception) {
                }
            }
        }
        thread.isDaemon = true
        thread.start()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val master = Room.inMemoryDatabaseBuilder(context, MasterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dbManager = SubscriptionDatabaseManager(context)
        val repo = com.example.core.data.SubscriptionRepository(master.subscriptionDao(), dbManager)

        try {
            val originalUrl = "http://127.0.0.1:${server.localPort}/get.php?username=demo&password=secret&type=m3u_plus"
            val subId = repo.addOrUpdateSubscription(
                name = "rt",
                type = com.example.core.model.ProtocolType.M3U,
                serverUrl = originalUrl,
                username = "",
                password = "",
                macAddress = "",
                makeActive = true
            )

            val verify = repo.verifySubscription(
                subscriptionId = subId,
                settings = com.example.core.model.UserSettings(connectionTimeoutSec = 5)
            )
            val verifyDiag = "verify.error=${verify.error?.let { "${it::class.simpleName}:${it.code}:${it.title}" }} " +
                "getPhpHits=${getPhpHits.get()} playerApiHits=${playerApiHits.get()}"
            assertNull(verifyDiag, verify.error)
            assertEquals(verifyDiag, 0, getPhpHits.get())
            org.junit.Assert.assertTrue(verifyDiag, playerApiHits.get() >= 2)

            val sync = repo.syncAllCatalog(
                subscriptionId = subId,
                settings = com.example.core.model.UserSettings(connectionTimeoutSec = 5)
            )
            assertNull(sync.error)
            assertEquals(1, sync.liveCount)
            assertEquals(1, sync.movieCount)
            assertEquals(1, sync.seriesCount)

            val saved = repo.allSubscriptions.first().first()
            assertEquals(originalUrl, saved.serverUrl)
            org.junit.Assert.assertTrue(saved.usesPlainHttp)
            assertEquals(com.example.core.model.SubscriptionStatus.CONNECTED, saved.status)
        } finally {
            running.set(false)
            server.close()
            dbManager.clearAllCaches()
            master.close()
        }
    }

    @Test
    fun m3uHtmlChallenge_failsHonestlyWithoutActiveStatus() = runTest {
        val server = java.net.ServerSocket(0, 4, java.net.InetAddress.getLoopbackAddress())
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val thread = Thread {
            while (running.get()) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                try {
                    sock.use {
                        val reader = it.getInputStream().bufferedReader()
                        while (true) {
                            val h = reader.readLine() ?: break
                            if (h.isEmpty()) break
                        }
                        val body = "<html><body>Just a moment...</body></html>"
                        val bytes = body.toByteArray(Charsets.UTF_8)
                        val resp = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        it.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                        it.getOutputStream().write(bytes)
                        it.getOutputStream().flush()
                    }
                } catch (_: Exception) {
                }
            }
        }
        thread.isDaemon = true
        thread.start()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val master = Room.inMemoryDatabaseBuilder(context, MasterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dbManager = SubscriptionDatabaseManager(context)
        val repo = com.example.core.data.SubscriptionRepository(master.subscriptionDao(), dbManager)

        try {
            val subId = repo.addOrUpdateSubscription(
                name = "html-test",
                type = com.example.core.model.ProtocolType.M3U,
                serverUrl = "http://127.0.0.1:${server.localPort}/playlist.m3u",
                username = "",
                password = "",
                macAddress = "",
                makeActive = true
            )
            val verify = repo.verifySubscription(
                subscriptionId = subId,
                settings = com.example.core.model.UserSettings(connectionTimeoutSec = 5)
            )
            org.junit.Assert.assertNotNull(verify.error)
            val saved = repo.allSubscriptions.first().first()
            assertEquals(com.example.core.model.SubscriptionStatus.ERROR, saved.status)
        } finally {
            running.set(false)
            server.close()
            dbManager.clearAllCaches()
            master.close()
        }
    }

    @Test
    fun m3uHttp512_retriesWithPlayerUserAgentAndPreservesSubscription() = runTest {
        val server = java.net.ServerSocket(0, 6, java.net.InetAddress.getLoopbackAddress())
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val seenUas = java.util.Collections.synchronizedList(mutableListOf<String>())
        val thread = Thread {
            while (running.get()) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                try {
                    sock.use {
                        val reader = it.getInputStream().bufferedReader()
                        var ua = ""
                        while (true) {
                            val h = reader.readLine() ?: break
                            if (h.isEmpty()) break
                            if (h.startsWith("User-Agent:", ignoreCase = true)) {
                                ua = h.substringAfter(':').trim()
                            }
                        }
                        seenUas.add(ua)
                        val isPlayerUa = ua.contains("VLC", ignoreCase = true)
                        val resp = if (!isPlayerUa) {
                            val body = "Blocked UA"
                            "HTTP/1.1 512 Rate Limited\r\nContent-Type: text/plain\r\nRetry-After: 1\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                        } else {
                            val body = "#EXTM3U\n#EXTINF:-1 group-title=\"Sports\",Channel 1\nhttp://127.0.0.1/live/1.m3u8\n"
                            "HTTP/1.1 200 OK\r\nContent-Type: audio/x-mpegurl\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body"
                        }
                        it.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                        it.getOutputStream().flush()
                    }
                } catch (_: Exception) {
                }
            }
        }
        thread.isDaemon = true
        thread.start()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val master = Room.inMemoryDatabaseBuilder(context, MasterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dbManager = SubscriptionDatabaseManager(context)
        val repo = com.example.core.data.SubscriptionRepository(master.subscriptionDao(), dbManager)

        try {
            val originalUrl = "http://127.0.0.1:${server.localPort}/playlist.m3u"
            val subId = repo.addOrUpdateSubscription(
                name = "yt",
                type = com.example.core.model.ProtocolType.M3U,
                serverUrl = originalUrl,
                username = "",
                password = "",
                macAddress = "",
                makeActive = true
            )
            val verify = repo.verifySubscription(
                subscriptionId = subId,
                settings = com.example.core.model.UserSettings(connectionTimeoutSec = 5)
            )
            assertNull(verify.error)
            org.junit.Assert.assertTrue(verify.usedPlayerUserAgent)
            assertEquals(2, verify.attemptsUsed)
            assertEquals(1, verify.sampleStreamsVerified)
            val saved = repo.allSubscriptions.first().first()
            assertEquals(originalUrl, saved.serverUrl)
            assertEquals(com.example.core.model.SubscriptionStatus.CONNECTED, saved.status)
        } finally {
            running.set(false)
            server.close()
            dbManager.clearAllCaches()
            master.close()
        }
    }

    @Test
    fun m3uHttp502_reportsRealServerSnippetAndNeverMarksConnected() = runTest {
        val server = java.net.ServerSocket(0, 6, java.net.InetAddress.getLoopbackAddress())
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val thread = Thread {
            while (running.get()) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                try {
                    sock.use {
                        val reader = it.getInputStream().bufferedReader()
                        while (true) {
                            val h = reader.readLine() ?: break
                            if (h.isEmpty()) break
                        }
                        val body = "<html><body>upstream panel offline</body></html>"
                        val bytes = body.toByteArray(Charsets.UTF_8)
                        val resp = "HTTP/1.1 502 Bad Gateway\r\nContent-Type: text/html\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        it.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                        it.getOutputStream().write(bytes)
                        it.getOutputStream().flush()
                    }
                } catch (_: Exception) {
                }
            }
        }
        thread.isDaemon = true
        thread.start()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val master = Room.inMemoryDatabaseBuilder(context, MasterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dbManager = SubscriptionDatabaseManager(context)
        val repo = com.example.core.data.SubscriptionRepository(master.subscriptionDao(), dbManager)

        try {
            val originalUrl = "http://127.0.0.1:${server.localPort}/list.m3u"
            val subId = repo.addOrUpdateSubscription(
                name = "gw-test",
                type = com.example.core.model.ProtocolType.M3U,
                serverUrl = originalUrl,
                username = "",
                password = "",
                macAddress = "",
                makeActive = true
            )
            val verify = repo.verifySubscription(
                subscriptionId = subId,
                settings = com.example.core.model.UserSettings(connectionTimeoutSec = 5)
            )
            org.junit.Assert.assertTrue(verify.dnsResult?.isReachableByDns == true)
            org.junit.Assert.assertTrue(verify.error is com.example.core.model.IptvError.BadGateway502)
            org.junit.Assert.assertTrue(verify.error!!.title.contains("upstream panel offline"))
            val saved = repo.allSubscriptions.first().first()
            assertEquals(originalUrl, saved.serverUrl)
            assertEquals(com.example.core.model.SubscriptionStatus.ERROR, saved.status)
            assertEquals("HTTP_502", saved.lastErrorCode)
        } finally {
            running.set(false)
            server.close()
            dbManager.clearAllCaches()
            master.close()
        }
    }

    @Test
    fun xtreamLiveFailure_doesNotRequestMoviesOrSeries() = runTest {
        val vodHits = java.util.concurrent.atomic.AtomicInteger(0)
        val seriesHits = java.util.concurrent.atomic.AtomicInteger(0)
        val server = java.net.ServerSocket(0, 8, java.net.InetAddress.getLoopbackAddress())
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val thread = Thread {
            while (running.get()) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                try {
                    sock.use {
                        val reader = it.getInputStream().bufferedReader()
                        val reqLine = reader.readLine() ?: return@use
                        while (true) {
                            val h = reader.readLine() ?: break
                            if (h.isEmpty()) break
                        }
                        val path = reqLine.split(" ").getOrNull(1).orEmpty()
                        when {
                            path.contains("action=get_vod_streams") -> vodHits.incrementAndGet()
                            path.contains("action=get_series") -> seriesHits.incrementAndGet()
                        }
                        val body = "Panel busy"
                        val resp = "HTTP/1.1 503 Service Unavailable\r\nRetry-After: 1\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                        it.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                        it.getOutputStream().flush()
                    }
                } catch (_: Exception) {
                }
            }
        }
        thread.isDaemon = true
        thread.start()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val master = Room.inMemoryDatabaseBuilder(context, MasterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dbManager = SubscriptionDatabaseManager(context)
        val repo = com.example.core.data.SubscriptionRepository(master.subscriptionDao(), dbManager)

        try {
            val subId = repo.addOrUpdateSubscription(
                name = "xt-busy",
                type = com.example.core.model.ProtocolType.XTREAM,
                serverUrl = "http://127.0.0.1:${server.localPort}",
                username = "u",
                password = "p",
                macAddress = "",
                makeActive = true
            )
            val sync = repo.syncAllCatalog(
                subscriptionId = subId,
                settings = com.example.core.model.UserSettings(connectionTimeoutSec = 5)
            )
            org.junit.Assert.assertTrue(sync.error is com.example.core.model.IptvError.ServiceUnavailable503)
            assertEquals(0, vodHits.get())
            assertEquals(0, seriesHits.get())
            val saved = repo.allSubscriptions.first().first()
            assertEquals(com.example.core.model.SubscriptionStatus.ERROR, saved.status)
            assertEquals("HTTP_503", saved.lastErrorCode)
        } finally {
            running.set(false)
            server.close()
            dbManager.clearAllCaches()
            master.close()
        }
    }

    @Test
    fun qrTransferCodec_roundTripAndJsonAliasesInAndroid() {
        val codec = com.example.core.network.QrTransferCodec
        val payload = codec.encodePayload(
            name = "اشتراك VIP",
            type = com.example.core.model.ProtocolType.XTREAM,
            serverUrl = "http://panel.example:8080",
            username = "ali",
            password = "pw1",
            macAddress = ""
        )
        val bmp = codec.generateQrBitmap(payload, 512)
        org.junit.Assert.assertNotNull(bmp)
        try {
            val decoded = codec.decodeQrBitmap(bmp!!)
            assertEquals(payload, decoded)
            val parsed = codec.parseTransferString(decoded!!)
            org.junit.Assert.assertNotNull(parsed)
            assertEquals("اشتراك VIP", parsed!!.name)
            assertEquals(com.example.core.model.ProtocolType.XTREAM, parsed.type)
            assertEquals("http://panel.example:8080", parsed.serverUrl)
            assertEquals("ali", parsed.username)
            assertEquals("pw1", parsed.password)

            // Also verify JSON field aliases & invalid URL rejection
            val aliasJson = """{"serverUrl":"http://alias.example:8080","type":"XTREAM","username":"bob","password":"secret","name":"Alias"}"""
            val aliasParsed = codec.parseTransferString(aliasJson)
            org.junit.Assert.assertNotNull(aliasParsed)
            assertEquals("http://alias.example:8080", aliasParsed!!.serverUrl)
            assertEquals("bob", aliasParsed.username)
            assertNull(codec.parseTransferString("""{"url":"ftp://bad.example","type":"M3U"}"""))
        } finally {
            bmp?.recycle()
        }
    }

    @Test
    fun xtreamAccountDiagnostics_parsesFullConnectionsAndAllowedFormats() = runTest {
        val server = java.net.ServerSocket(0, 4, java.net.InetAddress.getLoopbackAddress())
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val thread = Thread {
            while (running.get()) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                try {
                    sock.use {
                        val reader = it.getInputStream().bufferedReader()
                        while (true) {
                            val h = reader.readLine() ?: break
                            if (h.isEmpty()) break
                        }
                        val body = """
                            {
                              "user_info": {
                                "auth": 1,
                                "status": "Active",
                                "active_cons": "2",
                                "max_connections": "2",
                                "exp_date": "1893456000",
                                "is_trial": "0",
                                "allowed_output_formats": ["ts", "m3u8"],
                                "message": "Panel active for user"
                              }
                            }
                        """.trimIndent()
                        val bytes = body.toByteArray(Charsets.UTF_8)
                        val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        it.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                        it.getOutputStream().write(bytes)
                        it.getOutputStream().flush()
                    }
                } catch (_: Exception) {
                }
            }
        }
        thread.isDaemon = true
        thread.start()

        try {
            val client = com.example.core.network.XtreamClient(
                com.example.core.network.NisouHttpClient.create(timeoutSeconds = 5)
            )
            val (diag, err) = client.fetchAccountDiagnostics(
                rawServerUrl = "http://127.0.0.1:${server.localPort}",
                rawUsername = "demo",
                rawPassword = "secret"
            )
            assertNull(err)
            org.junit.Assert.assertNotNull(diag)
            assertEquals("Active", diag!!.status)
            assertEquals(2, diag.activeConnections)
            assertEquals(2, diag.maxConnections)
            org.junit.Assert.assertTrue(diag.isConnectionsFull)
            org.junit.Assert.assertFalse(diag.isAccountBlocked)
            assertEquals(listOf("ts", "m3u8"), diag.allowedOutputFormats)
        } finally {
            running.set(false)
            server.close()
        }
    }

    @Test
    fun logoAndSplash_useTrueTransparentPngAndFiveSecondDuration() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bmp = android.graphics.BitmapFactory.decodeResource(context.resources, R.drawable.ic_royal_nisou4k)
        org.junit.Assert.assertNotNull(bmp)
        try {
            assertEquals(0, android.graphics.Color.alpha(bmp.getPixel(0, 0)))
            assertEquals(0, android.graphics.Color.alpha(bmp.getPixel(bmp.width - 1, 0)))
            assertEquals(0, android.graphics.Color.alpha(bmp.getPixel(0, bmp.height - 1)))
            assertEquals(0, android.graphics.Color.alpha(bmp.getPixel(bmp.width - 1, bmp.height - 1)))
            // Center of the emblem should remain opaque
            org.junit.Assert.assertTrue(android.graphics.Color.alpha(bmp.getPixel(bmp.width / 2, bmp.height / 2)) > 200)
        } finally {
            bmp.recycle()
        }
        assertEquals(5000L, com.example.ui.screens.SPLASH_DURATION_MS)
    }

    @Test
    fun stalkerClient_reauthenticatesOnceOnExpiredToken() = runTest {
        val server = java.net.ServerSocket(0, 4, java.net.InetAddress.getLoopbackAddress())
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val handshakeCount = java.util.concurrent.atomic.AtomicInteger(0)
        val channelsCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val createLinkCalls = java.util.concurrent.atomic.AtomicInteger(0)

        val thread = Thread {
            while (running.get()) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                try {
                    sock.use {
                        val reader = it.getInputStream().bufferedReader()
                        val reqLine = reader.readLine().orEmpty()
                        var authHeader = ""
                        while (true) {
                            val h = reader.readLine() ?: break
                            if (h.isEmpty()) break
                            if (h.startsWith("Authorization:", ignoreCase = true)) {
                                authHeader = h.substringAfter(':').trim()
                            }
                        }
                        val (status, body) = when {
                            "action=handshake" in reqLine -> {
                                val n = handshakeCount.incrementAndGet()
                                "200 OK" to """{"js":{"token":"tok_$n"}}"""
                            }
                            "action=get_all_channels" in reqLine -> {
                                channelsCalls.incrementAndGet()
                                if (authHeader == "Bearer tok_1") {
                                    "401 Unauthorized" to """{"error":"expired"}"""
                                } else {
                                    "200 OK" to """{"js":{"data":[{"id":"1","name":"News HD","cmd":"http://stream.test/live/1.ts","logo":""}]}}"""
                                }
                            }
                            "action=create_link" in reqLine -> {
                                createLinkCalls.incrementAndGet()
                                if (authHeader == "Bearer tok_3") {
                                    "401 Unauthorized" to """{"error":"expired"}"""
                                } else {
                                    "200 OK" to """{"js":{"cmd":"ffmpeg http://stream.test/tokenized/1.m3u8"}}"""
                                }
                            }
                            else -> "404 Not Found" to ""
                        }
                        val bytes = body.toByteArray(Charsets.UTF_8)
                        val resp = "HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        it.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                        it.getOutputStream().write(bytes)
                        it.getOutputStream().flush()
                    }
                } catch (_: Exception) {
                }
            }
        }
        thread.isDaemon = true
        thread.start()

        try {
            val client = com.example.core.network.StalkerClient(
                com.example.core.network.NisouHttpClient.create(timeoutSeconds = 5)
            )
            val base = "http://127.0.0.1:${server.localPort}/server/load.php"
            val (channels, err) = client.fetchLiveChannels(1L, base, "00:1A:79:11:22:33")
            assertNull(err)
            assertEquals(1, channels.size)
            assertEquals("News HD", channels.first().title)
            assertEquals(2, channelsCalls.get())

            val resolved = client.resolvePlayableStream(base, "00:1A:79:11:22:33", "http://stream.test/live/1.ts")
            assertEquals("http://stream.test/tokenized/1.m3u8", resolved?.url)
            assertEquals(emptyMap<String, String>(), resolved?.httpHeaders)
            assertEquals(2, createLinkCalls.get())
        } finally {
            running.set(false)
            server.close()
        }
    }

    @Test
    fun xtreamClient_verifyFastCapsAtThreeAndHandlesNonArrayJson() = runTest {
        val server = java.net.ServerSocket(0, 4, java.net.InetAddress.getLoopbackAddress())
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val returnNonArray = java.util.concurrent.atomic.AtomicBoolean(false)

        val thread = Thread {
            while (running.get()) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                try {
                    sock.use {
                        val reader = it.getInputStream().bufferedReader()
                        val reqLine = reader.readLine().orEmpty()
                        while (true) {
                            val h = reader.readLine() ?: break
                            if (h.isEmpty()) break
                        }
                        val body = when {
                            "action=get_live_streams" in reqLine && returnNonArray.get() ->
                                """{"error":"temporarily blocked"}"""
                            "action=get_live_streams" in reqLine ->
                                """[
                                    {"stream_id":1,"name":"Ch 1"},
                                    {"stream_id":2,"name":"Ch 2"},
                                    {"stream_id":3,"name":"Ch 3"},
                                    {"stream_id":4,"name":"Ch 4"},
                                    {"stream_id":5,"name":"Ch 5"}
                                ]"""
                            else ->
                                """{"user_info":{"auth":1,"status":"Active","exp_date":"1893456000"}}"""
                        }
                        val bytes = body.toByteArray(Charsets.UTF_8)
                        val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        it.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                        it.getOutputStream().write(bytes)
                        it.getOutputStream().flush()
                    }
                } catch (_: Exception) {
                }
            }
        }
        thread.isDaemon = true
        thread.start()

        try {
            val client = com.example.core.network.XtreamClient(
                com.example.core.network.NisouHttpClient.create(timeoutSeconds = 5)
            )
            val base = "http://127.0.0.1:${server.localPort}"

            val okRes = client.verifyFast(base, "alice", "secret")
            assertNull(okRes.error)
            assertEquals(3, okRes.sampleStreamsVerified)

            returnNonArray.set(true)
            val badRes = client.verifyFast(base, "alice", "secret")
            org.junit.Assert.assertNotNull(badRes.error)
            assertEquals("Live", badRes.failedStage)
            assertEquals("EMPTY_PLAYLIST", badRes.error!!.code)
        } finally {
            running.set(false)
            server.close()
        }
    }
}
