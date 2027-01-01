package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.data.MasterDatabase
import com.example.core.data.MediaItemEntity
import com.example.core.data.MediaRepository
import com.example.core.data.SubscriptionDatabaseManager
import com.example.core.data.SubscriptionMediaDatabase
import com.example.core.data.SubscriptionRepository
import com.example.core.kids.KidsIndexDatabase
import com.example.core.model.AppSection
import com.example.core.model.BuiltInSubscription
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import com.example.core.model.ProtocolType
import com.example.core.network.ImportedSubscriptionPayload
import com.example.core.network.PhonePairSendResult
import com.example.core.network.PhonePairingClient
import com.example.core.network.QrTransferCodec
import com.example.core.network.StalkerClient
import com.example.core.network.TvPairingPayload
import com.example.core.network.TvPairingServer
import com.example.core.network.XtreamClient
import androidx.media3.common.PlaybackException
import com.example.core.model.IptvError
import com.example.core.network.IptvErrorMapper
import com.example.core.network.M3uParser
import com.example.player.isAudioTrackPlaybackFailure
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ComprehensiveFixTest {

    private lateinit var context: Context
    private lateinit var masterDb: MasterDatabase
    private lateinit var dbManager: SubscriptionDatabaseManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        masterDb = Room.inMemoryDatabaseBuilder(context, MasterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dbManager = SubscriptionDatabaseManager(context)
    }

    @After
    fun tearDown() {
        dbManager.closeAndDelete(77L)
        masterDb.close()
    }

    // -------------------------------------------------------------------------
    // 1. Secure Phone -> TV LAN QR Pairing
    // -------------------------------------------------------------------------

    @Test
    fun tvPairing_rejectsExpiredQrPayloadDuringParsing() {
        val expired = TvPairingPayload(
            host = "127.0.0.1",
            port = 43127,
            token = "0123456789abcdef0123456789abcdef",
            pin = "483920",
            expiresAtEpochMs = System.currentTimeMillis() - 1L
        )
        assertNull(TvPairingPayload.parse(expired.toJson(), allowLoopback = true))
        val expiredWebLink = "http://127.0.0.1:43127/pair?token=0123456789abcdef0123456789abcdef&exp=${System.currentTimeMillis() - 1L}"
        assertNull(TvPairingPayload.parse(expiredWebLink, allowLoopback = true))
    }

    @Test
    fun tvPairing_qrPayloadContainsNoSubscriptionCredentials() {
        val server = TvPairingServer(allowLoopbackForTest = true)
        try {
            val payload = server.start().getOrThrow()
            val json = payload.toJson()
            val obj = JSONObject(json)
            assertEquals(TvPairingPayload.PAIRING_APP_ID, obj.getString("app"))
            assertFalse(obj.has("url"))
            assertFalse(obj.has("serverUrl"))
            assertFalse(obj.has("user"))
            assertFalse(obj.has("username"))
            assertFalse(obj.has("pass"))
            assertFalse(obj.has("password"))
            assertFalse(obj.has("mac"))
            assertEquals(6, payload.pin.length)
            assertTrue(payload.pin.all { it.isDigit() })
            assertNotNull(TvPairingPayload.parse(json, allowLoopback = true))
            val webUrl = payload.toWebPairUrl()
            assertTrue(webUrl.contains("exp=${payload.expiresAtEpochMs}"))
            assertEquals(
                payload.expiresAtEpochMs,
                TvPairingPayload.parse(webUrl, allowLoopback = true)?.expiresAtEpochMs
            )
            // Production parse rejects loopback
            assertNull(TvPairingPayload.parse(json, allowLoopback = false))
        } finally {
            server.stop()
        }
    }

    @Test
    fun tvPairing_endToEndRoundTripAndOneTimeUse() {
        val latch = CountDownLatch(1)
        val received = AtomicReference<ImportedSubscriptionPayload?>()
        val server = TvPairingServer(allowLoopbackForTest = true) { sub ->
            received.set(sub)
            latch.countDown()
        }
        try {
            val pairing = server.start().getOrThrow()
            val subPayload = QrTransferCodec.encodePayload(
                name = "Family Xtream",
                type = ProtocolType.XTREAM,
                serverUrl = "http://provider.example.com:8080",
                username = "alice",
                password = "secret-password",
                macAddress = ""
            )

            val res = PhonePairingClient.sendSubscription(
                pairing = pairing,
                rawSubscriptionPayload = subPayload,
                allowLoopbackForTest = true
            )
            assertTrue("Expected Success but got $res", res is PhonePairSendResult.Success)
            val ok = res as PhonePairSendResult.Success
            assertEquals("Family Xtream", ok.subscriptionName)
            assertEquals(ProtocolType.XTREAM, ok.protocolType)
            assertTrue(latch.await(3, TimeUnit.SECONDS))
            val got = received.get()!!
            assertEquals("alice", got.username)
            assertEquals("secret-password", got.password)

            // One-time use: second send must NOT succeed
            val replay = PhonePairingClient.sendSubscription(
                pairing = pairing,
                rawSubscriptionPayload = subPayload,
                allowLoopbackForTest = true
            )
            assertFalse(replay is PhonePairSendResult.Success)
        } finally {
            server.stop()
        }
    }

    @Test
    fun tvPairing_rejectsWrongPinExpiredRevokedInvalidAndOversized() {
        val subPayload = QrTransferCodec.encodePayload(
            name = "Test M3U",
            type = ProtocolType.M3U8,
            serverUrl = "https://example.com/list.m3u8",
            username = "",
            password = "",
            macAddress = ""
        )

        // Wrong PIN
        val srvPin = TvPairingServer(allowLoopbackForTest = true)
        try {
            val p = srvPin.start().getOrThrow()
            val wrongPin = if (p.pin == "000000") "111111" else "000000"
            val r = PhonePairingClient.sendSubscription(
                pairing = p.copy(pin = wrongPin),
                rawSubscriptionPayload = subPayload,
                allowLoopbackForTest = true
            )
            assertEquals(PhonePairSendResult.Unauthorized, r)
        } finally {
            srvPin.stop()
        }

        // Expired session (fake clock)
        var fakeNow = 1_000_000L
        val srvExp = TvPairingServer(ttlMs = 5_000L, allowLoopbackForTest = true, clock = { fakeNow })
        try {
            val p = srvExp.start().getOrThrow()
            fakeNow += 10_000L
            val r = PhonePairingClient.sendSubscription(
                pairing = p,
                rawSubscriptionPayload = subPayload,
                allowLoopbackForTest = true,
                nowMs = 1_001_000L // Bypass client-side expiry check to prove server enforces 410
            )
            assertEquals(PhonePairSendResult.ExpiredOrRevoked, r)
        } finally {
            srvExp.stop()
        }

        // Revoked session
        val srvRev = TvPairingServer(allowLoopbackForTest = true)
        try {
            val p = srvRev.start().getOrThrow()
            srvRev.revoke()
            val r = PhonePairingClient.sendSubscription(
                pairing = p,
                rawSubscriptionPayload = subPayload,
                allowLoopbackForTest = true
            )
            assertFalse(r is PhonePairSendResult.Success)
        } finally {
            srvRev.stop()
        }

        // Invalid unsupported payload
        val srvBad = TvPairingServer(allowLoopbackForTest = true)
        try {
            val p = srvBad.start().getOrThrow()
            val r = PhonePairingClient.sendSubscription(
                pairing = p,
                rawSubscriptionPayload = "not-a-valid-qr-payload",
                allowLoopbackForTest = true
            )
            assertEquals(PhonePairSendResult.InvalidPayload, r)

            // Oversized > 16KB body rejected with 413
            val giant = ByteArray(TvPairingServer.MAX_BODY_BYTES + 256) { 'A'.code.toByte() }
            val conn = (URL("http://${p.host}:${p.port}${TvPairingServer.PAIR_PATH}").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setFixedLengthStreamingMode(giant.size)
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write(giant) }
            assertEquals(413, conn.responseCode)
            conn.disconnect()
        } finally {
            srvBad.stop()
        }
    }

    // -------------------------------------------------------------------------
    // 2. Built-in 3-Slot Seeder (No Hardcoded Secrets, Skips DISABLED)
    // -------------------------------------------------------------------------

    @Test
    fun defaultSubscriptionSeeder_seedsThreeSlotsIdempotentlyAndPreservesExisting() = runBlocking {
        val dao = masterDb.subscriptionDao()
        val repo = SubscriptionRepository(dao, dbManager)

        val userId = repo.addOrUpdateSubscription(
            name = "My Private Sub",
            type = ProtocolType.M3U,
            serverUrl = "https://user.example.com/list.m3u",
            username = "",
            password = "",
            macAddress = "",
            makeActive = true
        )

        val testSources = listOf(
            BuiltInSourceSpec("Noor TV Mine 4K", "https://slot1.example.com/get.php", ProtocolType.M3U8),
            BuiltInSourceSpec("Falcon VIP", "https://slot2.example.com/get.php", ProtocolType.M3U8),
            BuiltInSourceSpec("Koko Premium 4K", "https://slot3.example.com/get.php", ProtocolType.M3U8),
            BuiltInSourceSpec(
                "SilverVPN MAG",
                "https://silvervpn.example.com/c/",
                ProtocolType.STALKER,
                macAddress = "00:11:22:33:44:55"
            )
        )
        val seeder = DefaultSubscriptionSeeder(dao, repo, testSources)
        val firstRun = seeder.seed()
        val secondRun = seeder.seed()

        assertEquals(4, firstRun.size)
        assertEquals(firstRun, secondRun)
        val all = dao.getAllOnce()
        assertEquals(5, all.size) // 1 user + 4 built-in
        assertEquals(userId, dao.getActive()?.id) // Existing active sub preserved
        val builtInNames = all.filter { BuiltInSubscription.isMarkerName(it.name) }
            .map { it.name.removeSuffix(" •") }
            .toSet()
        assertEquals(BuiltInSubscription.BUNDLED_RAW_NAMES, builtInNames)
    }

    @Test
    fun defaultSubscriptionSeeder_skipsBlankAndDisabledSlots() = runBlocking {
        val dao = masterDb.subscriptionDao()
        val repo = SubscriptionRepository(dao, dbManager)
        val seeder = DefaultSubscriptionSeeder(
            dao, repo,
            listOf(
                BuiltInSourceSpec("Noor TV Mine 4K", "DISABLED", ProtocolType.M3U8),
                BuiltInSourceSpec("Falcon VIP", "", ProtocolType.M3U8),
                BuiltInSourceSpec("Koko Premium 4K", "   ", ProtocolType.M3U8)
            )
        )
        val seeded = seeder.seed()
        assertTrue(seeded.isEmpty())
        assertTrue(dao.getAllOnce().isEmpty())
    }

    // -------------------------------------------------------------------------
    // 3. Unlimited Streaming & Truncation Accuracy (No 8000 / 15000 Cap)
    // -------------------------------------------------------------------------

    @Test
    fun xtreamStreaming_parsesBeyond8000AndDetectsTruncation() = runBlocking {
        val total = 9_500
        val sb = StringBuilder(total * 32)
        sb.append('[')
        for (i in 1..total) {
            if (i > 1) sb.append(',')
            sb.append("{\"stream_id\":").append(i).append(",\"name\":\"Channel ").append(i).append("\"}")
        }
        sb.append(']')

        val buffer = Buffer().writeUtf8(sb.toString())
        var count = 0
        val stats = XtreamClient.streamJsonArrayObjects(buffer) { count++ }
        assertEquals(total, count)
        assertEquals(total, stats.objectCount)
        assertTrue(stats.validArray)
        assertTrue(stats.reachedClosingBracket)

        // Truncated array missing ']' must report reachedClosingBracket == false
        val truncated = Buffer().writeUtf8("[{\"stream_id\":1,\"name\":\"A\"},{\"stream_id\":2,\"name\":\"B\"")
        var truncCount = 0
        val truncStats = XtreamClient.streamJsonArrayObjects(truncated) { truncCount++ }
        assertTrue(truncStats.validArray)
        assertFalse(truncStats.reachedClosingBracket)
    }

    @Test
    fun m3uStreaming_parsesBeyond15000WithZeroCap() = runBlocking {
        val total = 16_200
        val sb = StringBuilder(total * 64)
        sb.append("#EXTM3U\n")
        for (i in 1..total) {
            sb.append("#EXTINF:-1 tvg-id=\"ch").append(i)
                .append("\" group-title=\"Group\",Channel ").append(i).append('\n')
            sb.append("http://stream.example.com/live/").append(i).append(".ts\n")
        }

        val collectedIds = HashSet<String>(total * 2)
        val emitted = M3uParser.parseStreaming(
            reader = StringReader(sb.toString()),
            subscriptionId = 1L,
            batchSize = 500
        ) { batch ->
            batch.forEach { collectedIds.add(it.id) }
        }
        assertEquals(total, emitted)
        assertEquals(total, collectedIds.size)
    }

    // -------------------------------------------------------------------------
    // 4. Stalker Multi-Page Streaming + Loop Guard + VOD/Series
    // -------------------------------------------------------------------------

    @Test
    fun stalkerStreaming_paginatesPast1000StopsOnDuplicateAndSupportsVodSeries() = runBlocking {
        val pageCalls = AtomicInteger(0)
        val duplicateLoopMode = java.util.concurrent.atomic.AtomicBoolean(false)

        val mockInterceptor = Interceptor { chain ->
            val url = chain.request().url
            val action = url.queryParameter("action").orEmpty()
            val type = url.queryParameter("type").orEmpty()
            val page = url.queryParameter("p")?.toIntOrNull() ?: 1

            val jsonBody = when {
                action == "handshake" -> """{"js":{"token":"tok_abc"}}"""
                action == "get_all_channels" -> {
                    val arr = JSONArray()
                    for (i in 1..500) {
                        arr.put(JSONObject().put("id", "ch_$i").put("name", "Live $i").put("cmd", "http://tv.example.com/live/$i.ts"))
                    }
                    JSONObject().put("js", JSONObject().put("total_items", 1050).put("max_page_items", 500).put("data", arr)).toString()
                }
                action == "get_ordered_list" && type == "itv" -> {
                    pageCalls.incrementAndGet()
                    if (duplicateLoopMode.get()) {
                        // Always return the same item to test infinite-loop guard
                        val dup = JSONArray().put(JSONObject().put("id", "dup_1").put("name", "Dup 1").put("cmd", "http://tv.example.com/dup.ts"))
                        JSONObject().put("js", JSONObject().put("total_items", 9999).put("max_page_items", 1).put("data", dup)).toString()
                    } else {
                        val arr = JSONArray()
                        val start = (page - 1) * 500 + 1
                        val end = minOf(start + 499, 1050)
                        if (start <= 1050) {
                            for (i in start..end) {
                                arr.put(JSONObject().put("id", "ch_$i").put("name", "Live $i").put("cmd", "http://tv.example.com/live/$i.ts"))
                            }
                        }
                        JSONObject().put("js", JSONObject().put("total_items", 1050).put("max_page_items", 500).put("data", arr)).toString()
                    }
                }
                action == "get_ordered_list" && type == "vod" -> {
                    pageCalls.incrementAndGet()
                    if (duplicateLoopMode.get()) {
                        val dup = JSONArray().put(JSONObject().put("id", "dup_1").put("name", "Dup 1").put("cmd", "http://tv.example.com/dup.mp4"))
                        JSONObject().put("js", JSONObject().put("total_items", 9999).put("max_page_items", 1).put("data", dup)).toString()
                    } else {
                        val arr = JSONArray()
                        if (page == 1) {
                            for (i in 1..3) arr.put(JSONObject().put("id", "vod_$i").put("name", "Movie $i").put("cmd", "http://tv.example.com/vod/$i.mp4"))
                        }
                        JSONObject().put("js", JSONObject().put("total_items", 3).put("max_page_items", 14).put("data", arr)).toString()
                    }
                }
                action == "get_ordered_list" && type == "series" -> {
                    val arr = JSONArray()
                    if (page == 1) {
                        for (i in 1..2) arr.put(JSONObject().put("id", "ser_$i").put("name", "Series $i").put("cmd", "http://tv.example.com/ser/$i"))
                    }
                    JSONObject().put("js", JSONObject().put("total_items", 2).put("max_page_items", 14).put("data", arr)).toString()
                }
                else -> """{"js":{"data":[]}}"""
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(jsonBody.toResponseBody("application/json".toMediaType()))
                .build()
        }

        val client = OkHttpClient.Builder().addInterceptor(mockInterceptor).build()
        val stalker = StalkerClient(client)

        val liveItems = mutableListOf<MediaItemUi>()
        val liveRes = stalker.fetchLiveChannelsStreaming(1L, "http://portal.example.com/server/load.php", "00:1A:79:AA:BB:CC") {
            liveItems.addAll(it)
        }
        assertTrue(liveRes.completedAllPages)
        assertNull(liveRes.error)
        assertEquals(1050, liveItems.size)
        assertEquals(1050, liveRes.itemCount)

        val vodItems = mutableListOf<MediaItemUi>()
        val vodRes = stalker.fetchVodStreaming(1L, "http://portal.example.com/server/load.php", "00:1A:79:AA:BB:CC") {
            vodItems.addAll(it)
        }
        assertTrue(vodRes.completedAllPages)
        assertEquals(3, vodItems.size)

        val serItems = mutableListOf<MediaItemUi>()
        val serRes = stalker.fetchSeriesStreaming(1L, "http://portal.example.com/server/load.php", "00:1A:79:AA:BB:CC") {
            serItems.addAll(it)
        }
        assertTrue(serRes.completedAllPages)
        assertEquals(2, serItems.size)

        // Verify duplicate-page loop guard terminates immediately after seeing no new IDs
        duplicateLoopMode.set(true)
        pageCalls.set(0)
        val dupItems = mutableListOf<MediaItemUi>()
        val dupRes = stalker.fetchVodStreaming(1L, "http://portal.example.com/server/load.php", "00:1A:79:AA:BB:CC") {
            dupItems.addAll(it)
        }
        assertTrue(dupRes.completedAllPages)
        assertTrue("Loop guard should stop quickly, calls=${pageCalls.get()}", pageCalls.get() <= 3)
    }

    @Test
    fun stalker401_refreshesHandshakeAndRetainsPortalSessionCookies() = runBlocking {
        val handshakes = AtomicInteger(0)
        val profiles = AtomicInteger(0)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val action = request.url.queryParameter("action").orEmpty()
            val responseCode: Int
            val body: String
            val builder = Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .message("Mock")
            when (action) {
                "handshake" -> {
                    val tokenNumber = handshakes.incrementAndGet()
                    responseCode = 200
                    body = """{"js":{"token":"token-$tokenNumber"}}"""
                    builder.addHeader("Set-Cookie", "PHPSESSID=session-$tokenNumber; Path=/; HttpOnly")
                }
                "get_profile" -> {
                    val profileNumber = profiles.incrementAndGet()
                    val cookie = request.header("Cookie").orEmpty()
                    if (profileNumber == 1) {
                        responseCode = 401
                        body = """{"error":"stale token"}"""
                    } else {
                        assertTrue("Expected refreshed session cookie: $cookie", cookie.contains("PHPSESSID=session-2"))
                        assertEquals("Bearer token-2", request.header("Authorization"))
                        responseCode = 200
                        body = """{"js":{"blocked":0}}"""
                    }
                }
                "get_genres" -> {
                    responseCode = 200
                    body = """{"js":[]}"""
                }
                "get_all_channels" -> {
                    responseCode = 200
                    body = """{"js":{"total_items":1,"max_page_items":14,"data":[{"id":"one","name":"Test Channel","cmd":"http://stream.example.com/one.ts"}]}}"""
                }
                else -> {
                    responseCode = 200
                    body = """{"js":{"data":[]}}"""
                }
            }
            builder.code(responseCode)
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()

        val result = StalkerClient(client).verifyFast(
            "http://portal.example.com/c/",
            "00:1A:79:AA:BB:CC"
        )
        assertNull(result.error)
        assertTrue(result.authValid)
        assertEquals(1, result.sampleStreamsVerified)
        assertEquals(2, handshakes.get())
        assertEquals(2, profiles.get())
    }

    // -------------------------------------------------------------------------
    // 5. Room 8,500+ Items, Sliding-Window Queue Past 8,000, Paging Search > 120
    // -------------------------------------------------------------------------

    @Test
    fun mediaDbAndRepo_supports8500ItemsSlidingWindowAndUnboundedSearch() = runBlocking {
        val subId = 77L
        val dao = dbManager.databaseFor(subId).mediaItemDao()
        val total = 8_500
        val batch = ArrayList<MediaItemEntity>(500)
        for (i in 1..total) {
            val tag = if (i <= 260) "MatchQuery $i" else "Channel $i"
            batch.add(
                MediaItemEntity(
                    id = "live_$i",
                    title = tag,
                    streamUrl = "http://stream.example.com/$i.ts",
                    category = "General",
                    sectionTag = "LIVE_TV",
                    languageTag = "INT",
                    mediaType = MediaType.LIVE.name
                )
            )
            if (batch.size == 500) {
                dao.insertAllIgnore(batch)
                batch.clear()
            }
        }
        if (batch.isNotEmpty()) dao.insertAllIgnore(batch)

        assertEquals(total, dao.countByType(MediaType.LIVE.name))

        // Sliding window centered past index 8,000 (at 8,200)
        val repo = MediaRepository(dbManager)
        val anchor = repo.getItem(subId, "live_8200")!!
        val window = repo.queueForItem(subId, anchor, AppSection.LIVE_TV, halfWindow = 100)
        val ids = window.map { it.id }
        assertTrue(ids.contains("live_8150"))
        assertTrue(ids.contains("live_8200"))
        assertTrue(ids.contains("live_8250"))

        // Paging search returns all 260 matching items (> old LIMIT 120!)
        val pagingSource = dao.pagingSearch("MatchQuery", "", "", 0)
        val loadRes = pagingSource.load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 400, placeholdersEnabled = false)
        )
        assertTrue(loadRes is PagingSource.LoadResult.Page)
        val page = loadRes as PagingSource.LoadResult.Page
        assertEquals(260, page.data.size)
    }

    // -------------------------------------------------------------------------
    // 6. KidsIndexDatabase MIGRATION_1_2 Preserves Favorites & Adds ageGroup
    // -------------------------------------------------------------------------

    @Test
    fun kidsIndexMigration1To2_addsAgeGroupAndPreservesFavorites() {
        val dbFile = File(context.cacheDir, "kids_mig_test_${System.nanoTime()}.db")
        try {
            // Create v1 database with raw SQLite matching pre-ageGroup schema
            val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
            rawDb.execSQL(
                """
                CREATE TABLE kids_channels (
                    canonicalKey TEXT NOT NULL PRIMARY KEY,
                    displayName TEXT NOT NULL,
                    logoUrl TEXT NOT NULL,
                    primaryCategory TEXT NOT NULL,
                    categoriesTokens TEXT NOT NULL,
                    languageTag TEXT NOT NULL,
                    region TEXT NOT NULL,
                    accessType TEXT NOT NULL,
                    sourceCount INTEGER NOT NULL,
                    isFavorite INTEGER NOT NULL,
                    hasPlayableSource INTEGER NOT NULL,
                    epgCurrent TEXT,
                    epgNext TEXT,
                    updatedAtMs INTEGER NOT NULL
                )
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO kids_channels VALUES (
                    'spacetoon', 'Spacetoon', '', 'ARABIC_KIDS', '|ARABIC_KIDS|',
                    'AR', 'MENA', 'SUB', 2, 1, 1, NULL, NULL, 123456
                )
                """.trimIndent()
            )
            rawDb.version = 1
            rawDb.close()

            val helper = FrameworkSQLiteOpenHelperFactory().create(
                androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbFile.absolutePath)
                    .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(2) {
                        override fun onCreate(db: SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                            KidsIndexDatabase.MIGRATION_1_2.migrate(db)
                        }
                    })
                    .build()
            )
            val upgraded = helper.writableDatabase
            upgraded.query("SELECT canonicalKey, isFavorite, ageGroup FROM kids_channels WHERE canonicalKey = 'spacetoon'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("spacetoon", c.getString(0))
                assertEquals(1, c.getInt(1))
                assertEquals("ALL_AGES", c.getString(2))
            }
            helper.close()
        } finally {
            dbFile.delete()
        }
    }

    // -------------------------------------------------------------------------
    // 7. AudioTrack Failure Detection & Error Classification (Thomson TV Fix)
    // -------------------------------------------------------------------------

    @Test
    fun audioTrackError_detectedAndNeverMislabeledAsConnectionError() {
        assertTrue(IptvErrorMapper.isAudioTrackMessage("Cannot create AudioTrack"))
        assertTrue(IptvErrorMapper.isAudioTrackMessage("AudioTrack init failed 0"))
        assertTrue(IptvErrorMapper.isAudioTrackMessage("AudioSink initialization failed"))
        assertFalse(IptvErrorMapper.isAudioTrackMessage("Unable to resolve host"))

        val mapped = IptvErrorMapper.fromThrowable(IllegalStateException("Cannot create AudioTrack"))
        assertTrue("Expected AudioTrackError but got $mapped", mapped is IptvError.AudioTrackError)
        assertEquals("AUDIO_TRACK_ERROR", mapped.code)
        assertFalse(mapped.suggestion.contains("Review your connection details", ignoreCase = true))

        assertTrue(
            isAudioTrackPlaybackFailure(
                errorCode = PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
                causeClassNames = emptyList(),
                causeMessages = emptyList()
            )
        )
        assertTrue(
            isAudioTrackPlaybackFailure(
                errorCode = PlaybackException.ERROR_CODE_UNSPECIFIED,
                causeClassNames = listOf("androidx.media3.exoplayer.audio.AudioSink\$InitializationException"),
                causeMessages = listOf("Cannot create AudioTrack")
            )
        )
        assertFalse(
            isAudioTrackPlaybackFailure(
                errorCode = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                causeClassNames = listOf("java.net.SocketTimeoutException"),
                causeMessages = listOf("Read timed out")
            )
        )
    }

    // -------------------------------------------------------------------------
    // 8. Xtream & Stalker Category/Bouquet Mapping
    // -------------------------------------------------------------------------

    @Test
    fun xtreamAndStalkerCategories_mapIdsToRealBouquetNames() {
        val xtream = XtreamClient(OkHttpClient())
        val catJson = """
            [
              {"category_id":"10","category_name":"AR | beIN SPORTS 4K"},
              {"category_id":"20","category_name":"FR | CINEMA HD"},
              {"category_id":"","category_name":"Invalid"}
            ]
        """.trimIndent()
        val catMap = xtream.parseCategoryMapJson(catJson)
        assertEquals(2, catMap.size)
        assertEquals("AR | beIN SPORTS 4K", catMap["10"])

        val item = xtream.parseXtreamItem(
            subscriptionId = 1L,
            baseUrl = "http://panel.example.com:8080",
            username = "u",
            password = "p",
            obj = JSONObject("""{"stream_id":555,"name":"beIN 1 HD","category_id":"10"}"""),
            mediaType = MediaType.LIVE,
            categoryPrefix = "LIVE",
            categoryMap = catMap
        )
        assertNotNull(item)
        assertEquals("AR | beIN SPORTS 4K", item!!.category)
        assertEquals("SPORTS", item.sectionTag)
        assertEquals("AR", item.languageTag)

        // Fallback to category_ids array if category_id is absent
        val itemFromArray = xtream.parseXtreamItem(
            subscriptionId = 1L,
            baseUrl = "http://panel.example.com:8080",
            username = "u",
            password = "p",
            obj = JSONObject("""{"stream_id":556,"name":"Canal+ Cinema","category_ids":["20"]}"""),
            mediaType = MediaType.LIVE,
            categoryPrefix = "LIVE",
            categoryMap = catMap
        )
        assertEquals("FR | CINEMA HD", itemFromArray?.category)

        // Stalker genre map skips "*" / "All"
        val stalker = StalkerClient(OkHttpClient())
        val stalkerMap = stalker.parseStalkerCategoryMapJson(
            """{"js":[{"id":"*","title":"All"},{"id":"5","title":"OSN Movies"},{"id":"7","name":"Kids"}]}"""
        )
        assertEquals(2, stalkerMap.size)
        assertEquals("OSN Movies", stalkerMap["5"])
        assertEquals("Kids", stalkerMap["7"])
    }

    // -------------------------------------------------------------------------
    // 9. DB-Backed Bouquets Aggregation, Filtering & Safe Placeholder Backfill
    // -------------------------------------------------------------------------

    @Test
    fun mediaDbAndRepo_bouquetsAggregateAllRowsAndBackfillPlaceholdersSafely() = runBlocking {
        val subId = 77L
        val dao = dbManager.databaseFor(subId).mediaItemDao()
        val categories = listOf("ARABIC", "CINEMA", "DOCS", "KIDS", "SPORTS")
        val items = mutableListOf<MediaItemEntity>()
        for (catIdx in categories.indices) {
            val cat = categories[catIdx]
            for (i in 1..40) {
                // Prefix titles alphabetically so SPORTS lands well past page 1 (items 161..200)!
                items.add(
                    MediaItemEntity(
                        id = "${cat}_$i",
                        title = "${('A' + catIdx)}_Channel_$i",
                        streamUrl = "http://stream.example.com/$cat/$i.ts",
                        category = cat,
                        sectionTag = if (cat == "SPORTS") "SPORTS" else "LIVE_TV",
                        languageTag = "INT",
                        mediaType = MediaType.LIVE.name,
                        isFavorite = cat == "SPORTS" && i <= 3
                    )
                )
            }
        }
        dao.insertAllIgnore(items)

        val repo = MediaRepository(dbManager)
        val bouquetState = repo.observeBouquetsForSection(subId, AppSection.LIVE_TV).first()
        assertEquals(200, bouquetState.totalCount)
        assertEquals(3, bouquetState.favoriteCount)
        assertEquals(categories, bouquetState.categories.map { it.category })
        assertTrue(bouquetState.categories.all { it.itemCount == 40 })

        // Filtered PagingSource queries SQLite directly and returns all 40 SPORTS rows
        val filteredSource = dao.pagingByMediaTypeFiltered(MediaType.LIVE.name, "SPORTS", false)
        val loadRes = filteredSource.load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 100, placeholdersEnabled = false)
        )
        assertTrue(loadRes is PagingSource.LoadResult.Page)
        assertEquals(40, (loadRes as PagingSource.LoadResult.Page).data.size)

        // Safe placeholder backfill upgrades category="LIVE" without losing favorites or progress
        dao.insertAllIgnore(
            listOf(
                MediaItemEntity(
                    id = "legacy_1",
                    title = "beIN Sports 1",
                    streamUrl = "http://stream.example.com/bein1.ts",
                    category = "LIVE",
                    sectionTag = "LIVE_TV",
                    languageTag = "INT",
                    mediaType = MediaType.LIVE.name,
                    isFavorite = true,
                    resumePositionMs = 42_000L
                )
            )
        )
        dao.upsertBatchPreservingUserData(
            listOf(
                MediaItemEntity(
                    id = "legacy_1",
                    title = "beIN Sports 1",
                    streamUrl = "http://stream.example.com/bein1.ts",
                    category = "AR | beIN SPORTS 4K",
                    sectionTag = "SPORTS",
                    languageTag = "AR",
                    mediaType = MediaType.LIVE.name,
                    isFavorite = false,
                    resumePositionMs = 0L
                )
            )
        )
        val upgraded = dao.getById("legacy_1")!!
        assertEquals("AR | beIN SPORTS 4K", upgraded.category)
        assertEquals("SPORTS", upgraded.sectionTag)
        assertEquals("AR", upgraded.languageTag)
        assertTrue("Favorite must be preserved during category backfill", upgraded.isFavorite)
        assertEquals(42_000L, upgraded.resumePositionMs)
    }
}
