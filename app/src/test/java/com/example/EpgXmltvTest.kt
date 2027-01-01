package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.data.MasterDatabase
import com.example.core.data.SubscriptionDatabaseManager
import com.example.core.data.SubscriptionRepository
import com.example.core.epg.EpgDatabase
import com.example.core.epg.EpgReminderActionResult
import com.example.core.epg.EpgRepository
import com.example.core.epg.EpgSourceUi
import com.example.core.epg.XmltvParser
import com.example.core.model.BuiltInSubscription
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import com.example.core.model.ProtocolType
import com.example.core.model.SubscriptionStatus
import com.example.core.model.SubscriptionSummary
import com.example.core.model.UserSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EpgXmltvTest {

    private lateinit var context: Context
    private lateinit var epgDb: EpgDatabase
    private lateinit var masterDb: MasterDatabase
    private lateinit var repo: EpgRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        epgDb = Room.inMemoryDatabaseBuilder(context, EpgDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        masterDb = Room.inMemoryDatabaseBuilder(context, MasterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = EpgRepository(context, epgDb.epgDao())
    }

    @After
    fun tearDown() {
        epgDb.close()
        masterDb.close()
    }

    @Test
    fun parseXmltvTimestamp_handlesOffsetsUtcAndInvalid() {
        val utcZ = XmltvParser.parseXmltvTimestamp("20270101120000Z")
        val plus01 = XmltvParser.parseXmltvTimestamp("20270101130000 +0100")
        val minus05 = XmltvParser.parseXmltvTimestamp("20270101070000 -0500")
        val bare = XmltvParser.parseXmltvTimestamp("202701011200")

        assertNotNull(utcZ)
        assertEquals(utcZ, plus01)
        assertEquals(utcZ, minus05)
        assertEquals(utcZ, bare)

        assertNull(XmltvParser.parseXmltvTimestamp(""))
        assertNull(XmltvParser.parseXmltvTimestamp("not-a-timestamp"))
        assertNull(XmltvParser.parseXmltvTimestamp("20271301120000 +0000"))
    }

    @Test
    fun normalizeChannelName_stripsQualityTagsAcrossArabicFrenchEnglish() {
        assertEquals(
            XmltvParser.normalizeChannelName("beIN Sports 1 HD"),
            XmltvParser.normalizeChannelName("[VIP] beIN Sports 1 (FHD) 4K")
        )
        assertEquals(
            XmltvParser.normalizeChannelName("الجزيرة الإخبارية HD"),
            XmltvParser.normalizeChannelName("الجزيرة الإخبارية UHD")
        )
        assertEquals(
            XmltvParser.normalizeChannelName("TF1 FHD HEVC"),
            XmltvParser.normalizeChannelName("TF1 SD")
        )
    }

    @Test
    fun parseStreaming_handlesPlainAndGzipFeedsWithoutCapAndSkipsExpired() = runBlocking {
        val now = System.currentTimeMillis()
        val xml = buildSampleXmltv(nowMs = now, extraProgramCount = 130)

        var plainChannelBatches = 0
        var plainProgBatches = 0
        val plainStats = XmltvParser.parseStreaming(
            input = ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)),
            sourceId = 1L,
            urlHint = "https://example.com/guide.xml",
            minStopEpochMs = now - 2L * 60L * 60L * 1000L,
            batchSize = 50,
            onChannelBatch = { plainChannelBatches++ },
            onProgrammeBatch = { plainProgBatches++ }
        )

        assertEquals(2, plainStats.channelCount)
        // 1 expired programme should be skipped; 1 now + 1 next + 130 extra = 132 programmes
        assertEquals(132, plainStats.programmeCount)
        assertEquals(1, plainChannelBatches)
        assertEquals(3, plainProgBatches) // 50 + 50 + 32

        val gzOut = ByteArrayOutputStream()
        GZIPOutputStream(gzOut).use { it.write(xml.toByteArray(Charsets.UTF_8)) }

        val gzStats = XmltvParser.parseStreaming(
            input = ByteArrayInputStream(gzOut.toByteArray()),
            sourceId = 2L,
            urlHint = "https://example.com/guide.bin", // detect purely by magic bytes
            minStopEpochMs = now - 2L * 60L * 60L * 1000L,
            batchSize = 50,
            onChannelBatch = {},
            onProgrammeBatch = {}
        )
        assertEquals(plainStats.channelCount, gzStats.channelCount)
        assertEquals(plainStats.programmeCount, gzStats.programmeCount)
    }

    @Test
    fun resolveXtreamXmltvUrl_andDisplayUrlRedaction() {
        val xtream = SubscriptionSummary(
            id = 1L,
            name = "My Xtream",
            type = ProtocolType.XTREAM,
            redactedHost = "provider.example:8080",
            serverUrl = "http://provider.example:8080",
            username = "alice",
            password = "supersecretpassword",
            macAddress = "",
            isActive = true,
            status = SubscriptionStatus.CONNECTED,
            lastUpdatedEpochMs = 0L,
            liveCount = 10,
            movieCount = 0,
            seriesCount = 0
        )
        val resolved = EpgRepository.resolveXtreamXmltvUrl(xtream)
        assertNotNull(resolved)
        assertTrue(resolved!!.contains("/xmltv.php?"))
        assertTrue(resolved.contains("username=alice"))
        assertTrue(resolved.contains("password=supersecretpassword"))

        val m3uGetPhp = xtream.copy(
            type = ProtocolType.M3U8,
            serverUrl = "http://provider.example:8080/get.php?username=bob&password=secretvalue&type=m3u_plus"
        )
        val resolvedM3u = EpgRepository.resolveXtreamXmltvUrl(m3uGetPhp)
        assertNotNull(resolvedM3u)
        assertTrue(resolvedM3u!!.contains("username=bob"))

        val stalker = xtream.copy(type = ProtocolType.STALKER, macAddress = "00:1A:79:12:34:56")
        assertNull(EpgRepository.resolveXtreamXmltvUrl(stalker))

        val ui = EpgSourceUi(
            id = 1L,
            label = "Provider XMLTV",
            url = resolved,
            subscriptionId = 1L,
            isAutoXtream = true,
            lastSyncedEpochMs = 0L,
            channelCount = 0,
            programCount = 0,
            lastError = null
        )
        assertFalse(ui.displayUrl.contains("supersecretpassword"))
        assertFalse(ui.displayUrl.contains("alice"))
        assertTrue(ui.displayUrl.contains("••••"))
    }

    @Test
    fun repository_syncsLocalXmltv_matchesNormalizedChannel_andTogglesReminders() = runBlocking {
        val now = System.currentTimeMillis()
        val tempFile = File.createTempFile("nisou_epg_test_", ".xml", context.cacheDir)
        try {
            tempFile.writeText(buildSampleXmltv(nowMs = now, extraProgramCount = 2))
            val sourceId = repo.addCustomSource("Local Test Guide", tempFile.toURI().toString()).getOrThrow()
            val result = repo.syncSource(sourceId, UserSettings(), nowMs = now)
            assertNull(result.error)
            assertEquals(2, result.channelCount)
            assertEquals(4, result.programCount)

            val channel = MediaItemUi(
                id = "live_1",
                subscriptionId = 99L,
                title = "beIN Sports 1 FHD",
                streamUrl = "http://example.invalid/live/1.ts",
                sectionTag = "LIVE_TV",
                languageTag = "AR",
                mediaType = MediaType.LIVE
            )
            val schedule = repo.getScheduleForChannel(channel, nowMs = now)
            assertTrue(schedule.hasData)
            assertEquals("Live Match Now", schedule.now?.title)
            assertEquals("Post Match Show", schedule.next?.title)
            assertEquals(4, schedule.upcoming.size)

            val nextProg = schedule.next!!
            val scheduled = repo.toggleReminder(channel, nextProg, leadMinutes = 5, nowMs = now)
            assertTrue(scheduled is EpgReminderActionResult.Scheduled)
            assertEquals(1, repo.upcomingReminders.first().size)

            // Tapping again toggles off (no duplicate reminders)
            val cancelled = repo.toggleReminder(channel, nextProg, leadMinutes = 5, nowMs = now)
            assertTrue(cancelled is EpgReminderActionResult.Cancelled)
            assertEquals(0, repo.upcomingReminders.first().size)

            // Already-started live programme cannot create a reminder
            val started = repo.toggleReminder(channel, schedule.now!!, leadMinutes = 5, nowMs = now)
            assertTrue(started is EpgReminderActionResult.AlreadyStarted)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun defaultSubscriptionSeeder_skipsInvalidStalkerMacAndSeedsValidMac() = runBlocking {
        val dbManager = SubscriptionDatabaseManager(context)
        val subRepo = SubscriptionRepository(masterDb.subscriptionDao(), dbManager)
        val seeder = DefaultSubscriptionSeeder(
            dao = masterDb.subscriptionDao(),
            repository = subRepo,
            sources = listOf(
                BuiltInSourceSpec(
                    rawName = "Blank MAC Stalker",
                    rawUrl = "http://stalker1.example/c/",
                    type = ProtocolType.STALKER,
                    macAddress = ""
                ),
                BuiltInSourceSpec(
                    rawName = "Disabled MAC Stalker",
                    rawUrl = "http://stalker2.example/c/",
                    type = ProtocolType.STALKER,
                    macAddress = "DISABLED"
                ),
                BuiltInSourceSpec(
                    rawName = "Bad MAC Stalker",
                    rawUrl = "http://stalker3.example/c/",
                    type = ProtocolType.STALKER,
                    macAddress = "ZZ:ZZ:ZZ:ZZ:ZZ:ZZ"
                ),
                BuiltInSourceSpec(
                    rawName = "Valid MAC Stalker",
                    rawUrl = "http://stalker4.example/c/",
                    type = ProtocolType.STALKER,
                    macAddress = "00:1a:79:ab:cd:ef"
                )
            )
        )

        val ids = seeder.seed()
        assertEquals(1, ids.size)
        val saved = masterDb.subscriptionDao().getById(ids.first())
        assertNotNull(saved)
        assertEquals(BuiltInSubscription.markedName("Valid MAC Stalker"), saved!!.name)
        assertEquals("00:1A:79:AB:CD:EF", com.example.core.security.SubscriptionCrypto.decrypt(saved.encryptedMac))
    }

    private fun buildSampleXmltv(nowMs: Long, extraProgramCount: Int): String {
        val fmt = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        fun ts(offsetMinutes: Long): String = fmt.format(Date(nowMs + offsetMinutes * 60_000L))

        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.append("<tv>")
        sb.append("""<channel id="bein1.ar"><display-name>beIN Sports 1 HD</display-name><display-name>بي ان سبورت 1</display-name></channel>""")
        sb.append("""<channel id="tf1.fr"><display-name>TF1 FHD</display-name></channel>""")
        // Expired programme (> 2h ago)
        sb.append("""<programme start="${ts(-300)}" stop="${ts(-180)}" channel="bein1.ar"><title>Old Show</title></programme>""")
        // Live now
        sb.append("""<programme start="${ts(-20)}" stop="${ts(40)}" channel="bein1.ar"><title>Live Match Now</title><desc>Derby</desc><category>Sports</category></programme>""")
        // Next up
        sb.append("""<programme start="${ts(40)}" stop="${ts(100)}" channel="bein1.ar"><title>Post Match Show</title></programme>""")
        for (i in 0 until extraProgramCount) {
            val startMin = 100L + i * 30L
            val stopMin = startMin + 30L
            sb.append("""<programme start="${ts(startMin)}" stop="${ts(stopMin)}" channel="bein1.ar"><title>Show #$i</title></programme>""")
        }
        sb.append("</tv>")
        return sb.toString()
    }
}
