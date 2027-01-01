package com.example.core.epg

import android.content.Context
import android.net.Uri
import com.example.core.model.BuiltInSubscription
import com.example.core.model.MediaItemUi
import com.example.core.model.ProtocolType
import com.example.core.model.SubscriptionSummary
import com.example.core.model.UserSettings
import com.example.core.network.NisouHttpClient
import com.example.core.security.RedactedLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.net.URI
import kotlin.math.abs

/**
 * Coordinates XMLTV EPG source syncing, channel-to-schedule matching, and persistent
 * program reminders for NISOU4K live TV.
 */
class EpgRepository(
    private val context: Context,
    private val dao: EpgDao,
    private val reminderScheduler: EpgReminderScheduler = EpgReminderScheduler(context)
) {
    val sources: Flow<List<EpgSourceUi>> =
        dao.observeSources().map { rows -> rows.map { it.toUi() } }

    val upcomingReminders: Flow<List<EpgReminderUi>> =
        dao.observeUpcomingReminders().map { rows -> rows.map { it.toUi() } }

    suspend fun addCustomSource(label: String, rawUrl: String): Result<Long> = withContext(Dispatchers.IO) {
        val cleanUrl = rawUrl.trim()
        val isFile = cleanUrl.startsWith("file:", ignoreCase = true)
        if (!isFile) {
            NisouHttpClient.validateUrl(cleanUrl).getOrElse {
                return@withContext Result.failure(it)
            }
        }
        val existing = dao.getSourceByUrl(cleanUrl)
        if (existing != null) {
            return@withContext Result.success(existing.id)
        }
        val safeLabel = label.trim().ifBlank {
            runCatching { URI(cleanUrl).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: "XMLTV Guide"
        }
        val id = dao.upsertSource(
            EpgSourceEntity(
                label = safeLabel,
                url = cleanUrl,
                subscriptionId = null,
                isAutoXtream = false
            )
        )
        Result.success(id)
    }

    suspend fun deleteSource(sourceId: Long) = withContext(Dispatchers.IO) {
        dao.deleteSourceAndData(sourceId)
    }

    /**
     * Ensures an Xtream Codes (or `get.php`) subscription has an auto-managed `xmltv.php` source
     * without ever leaking provider credentials into the visible source label.
     */
    suspend fun ensureAutoXtreamSource(summary: SubscriptionSummary): Long? = withContext(Dispatchers.IO) {
        val xmltvUrl = resolveXtreamXmltvUrl(summary) ?: return@withContext null
        val displayLabel = BuiltInSubscription.displayName(summary) + " · XMLTV"
        val existing = dao.getAutoXtreamSource(summary.id)
        if (existing != null) {
            if (existing.url != xmltvUrl || existing.label != displayLabel) {
                dao.upsertSource(existing.copy(url = xmltvUrl, label = displayLabel))
            }
            return@withContext existing.id
        }
        dao.upsertSource(
            EpgSourceEntity(
                label = displayLabel,
                url = xmltvUrl,
                subscriptionId = summary.id,
                isAutoXtream = true
            )
        )
    }

    suspend fun syncSource(
        sourceId: Long,
        settings: UserSettings,
        nowMs: Long = System.currentTimeMillis()
    ): EpgSyncResult = withContext(Dispatchers.IO) {
        val source = dao.getSourceById(sourceId)
            ?: return@withContext EpgSyncResult(sourceId, 0, 0, "EPG source not found.")

        val readTimeout = maxOf(settings.connectionTimeoutSec, 60).coerceIn(30, 120)
        val client = if (!source.url.startsWith("file:", ignoreCase = true)) {
            NisouHttpClient.create(
                timeoutSeconds = settings.connectionTimeoutSec,
                customDnsHost = settings.effectiveDnsConfig,
                readTimeoutSeconds = readTimeout,
                forceHttp11 = true,
                disableGzip = true
            )
        } else null

        try {
            // Wipe old rows for this source before streaming the fresh guide so heap stays tiny.
            dao.deleteProgrammesForSource(sourceId)
            dao.deleteChannelsForSource(sourceId)
            dao.deleteExpiredProgrammes(nowMs - 2L * 60L * 60L * 1000L)

            val stats = if (source.url.startsWith("file:", ignoreCase = true)) {
                val file = File(URI(source.url))
                if (!file.exists() || !file.canRead()) {
                    throw IllegalStateException("Local XMLTV file not found.")
                }
                FileInputStream(file).use { fis ->
                    XmltvParser.parseStreaming(
                        input = fis,
                        sourceId = sourceId,
                        urlHint = source.url,
                        minStopEpochMs = nowMs - 2L * 60L * 60L * 1000L,
                        onChannelBatch = { dao.insertChannels(it) },
                        onProgrammeBatch = { dao.insertProgrammes(it) }
                    )
                }
            } else {
                val req = Request.Builder()
                    .url(source.url)
                    .header("Connection", "close")
                    .header("Accept", "application/xml, text/xml, application/gzip, */*")
                    .get()
                    .build()
                client!!.newCall(req).execute().use { resp ->
                    RedactedLogger.logHttpEvent("XMLTV_SYNC", source.url, resp.code)
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Server returned HTTP ${resp.code}.")
                    }
                    val stream = resp.body?.byteStream()
                        ?: throw IllegalStateException("Empty XMLTV response.")
                    XmltvParser.parseStreaming(
                        input = stream,
                        sourceId = sourceId,
                        urlHint = source.url,
                        minStopEpochMs = nowMs - 2L * 60L * 60L * 1000L,
                        onChannelBatch = { dao.insertChannels(it) },
                        onProgrammeBatch = { dao.insertProgrammes(it) }
                    )
                }
            }

            dao.upsertSource(
                source.copy(
                    lastSyncedEpochMs = nowMs,
                    channelCount = stats.channelCount,
                    programCount = stats.programmeCount,
                    lastError = null
                )
            )
            EpgSyncResult(sourceId, stats.channelCount, stats.programmeCount, null)
        } catch (t: Throwable) {
            val safeError = RedactedLogger.redactText(t.message ?: "Failed to sync XMLTV feed.").take(200)
            dao.upsertSource(source.copy(lastError = safeError))
            EpgSyncResult(sourceId, 0, 0, safeError)
        } finally {
            client?.let {
                runCatching { it.dispatcher.cancelAll() }
                runCatching { it.connectionPool.evictAll() }
                runCatching { it.dispatcher.executorService.shutdown() }
            }
        }
    }

    /**
     * Resolves an XMLTV schedule for a live TV channel by matching channel id or normalized title
     * (handles HD/FHD/UHD/4K suffixes and Arabic/French/English titles).
     */
    suspend fun getScheduleForChannel(
        item: MediaItemUi,
        nowMs: Long = System.currentTimeMillis(),
        limit: Int = 60
    ): ChannelEpgSchedule = withContext(Dispatchers.IO) {
        val normTitle = XmltvParser.normalizeChannelName(item.title)
        val rawLower = item.title.trim().lowercase()

        val matchedChannels = LinkedHashMap<String, EpgChannelEntity>()
        if (rawLower.isNotEmpty()) {
            dao.findChannelsByXmltvId(rawLower).forEach {
                matchedChannels["${it.sourceId}|${it.xmltvIdLower}"] = it
            }
        }
        if (normTitle.isNotEmpty()) {
            dao.findChannelsByNormalizedName(normTitle).forEach {
                matchedChannels["${it.sourceId}|${it.xmltvIdLower}"] = it
            }
        }

        val rows: List<EpgProgrammeEntity> = if (matchedChannels.isNotEmpty()) {
            val best = matchedChannels.values.first()
            val byPrimary = dao.getUpcomingForChannel(best.sourceId, best.xmltvIdLower, nowMs, limit)
            if (byPrimary.isNotEmpty()) byPrimary
            else {
                val keys = matchedChannels.values.map { it.xmltvIdLower }.distinct()
                dao.getUpcomingForKeys(keys, nowMs, limit)
            }
        } else {
            val fallbackKeys = listOfNotNull(
                rawLower.takeIf { it.isNotEmpty() },
                normTitle.takeIf { it.isNotEmpty() }
            ).distinct()
            if (fallbackKeys.isEmpty()) emptyList()
            else dao.getUpcomingForKeys(fallbackKeys, nowMs, limit)
        }

        val programmes = rows.map { it.toUi() }
        val nowProg = programmes.firstOrNull { it.isLiveAt(nowMs) }
        val upcoming = programmes.filter { it.startEpochMs > nowMs }
        val nextProg = upcoming.firstOrNull()
        ChannelEpgSchedule(
            channelTitle = item.title,
            matchedChannelName = matchedChannels.values.firstOrNull()?.displayName,
            now = nowProg,
            next = nextProg,
            upcoming = if (nowProg != null) listOf(nowProg) + upcoming else upcoming,
            matchedSourceCount = matchedChannels.values.map { it.sourceId }.distinct().size
        )
    }

    suspend fun toggleReminder(
        channel: MediaItemUi,
        programme: EpgProgrammeUi,
        leadMinutes: Int = 5,
        nowMs: Long = System.currentTimeMillis()
    ): EpgReminderActionResult = withContext(Dispatchers.IO) {
        val existing = dao.findReminder(channel.subscriptionId, channel.id, programme.startEpochMs)
        if (existing != null) {
            reminderScheduler.cancel(existing.requestCode)
            dao.deleteReminderById(existing.id)
            return@withContext EpgReminderActionResult.Cancelled
        }
        if (programme.startEpochMs <= nowMs) {
            return@withContext EpgReminderActionResult.AlreadyStarted
        }
        val clampedLead = leadMinutes.coerceIn(0, 60)
        val triggerAt = computeTriggerTimeMs(programme.startEpochMs, clampedLead, nowMs)
        val requestCode = stableRequestCode(channel.subscriptionId, channel.id, programme.startEpochMs)
        val entity = EpgReminderEntity(
            requestCode = requestCode,
            subscriptionId = channel.subscriptionId,
            mediaItemId = channel.id,
            channelTitle = channel.title,
            streamUrl = channel.streamUrl,
            logoUrl = channel.logoUrl,
            category = channel.category,
            sectionTag = channel.sectionTag,
            languageTag = channel.languageTag,
            programTitle = programme.title,
            startEpochMs = programme.startEpochMs,
            stopEpochMs = programme.stopEpochMs,
            leadMinutes = clampedLead,
            triggerAtEpochMs = triggerAt,
            createdAtEpochMs = nowMs
        )
        val savedId = dao.upsertReminder(entity)
        val saved = entity.copy(id = savedId)
        reminderScheduler.schedule(saved)
        EpgReminderActionResult.Scheduled(saved.toUi())
    }

    suspend fun cancelReminder(reminderId: Long) = withContext(Dispatchers.IO) {
        val existing = dao.getReminderById(reminderId) ?: return@withContext
        reminderScheduler.cancel(existing.requestCode)
        dao.deleteReminderById(reminderId)
    }

    suspend fun rescheduleAllPendingReminders(nowMs: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        dao.deleteExpiredReminders(nowMs - 60 * 60_000L)
        dao.getAllRemindersOnce().forEach { reminder ->
            if (reminder.triggerAtEpochMs > nowMs) {
                reminderScheduler.schedule(reminder)
            }
        }
    }

    suspend fun importLocalUri(label: String, uri: Uri): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.filesDir, "epg").apply { mkdirs() }
            val dest = File(dir, "custom_${System.currentTimeMillis()}.xml")
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { out -> input.copyTo(out) }
            } ?: error("Unable to open selected XMLTV file.")
            val fileUrl = dest.toURI().toString()
            addCustomSource(label.ifBlank { dest.nameWithoutExtension }, fileUrl).getOrThrow()
        }
    }

    companion object {
        fun resolveXtreamXmltvUrl(summary: SubscriptionSummary): String? {
            val parsed = when (summary.type) {
                ProtocolType.XTREAM -> {
                    val base = NisouHttpClient.parseXtreamInput(summary.serverUrl).getOrNull()?.serverBaseUrl
                        ?: summary.serverUrl.trimEnd('/')
                    if (summary.username.isBlank() || summary.password.isBlank()) return null
                    Triple(base, summary.username, summary.password)
                }
                ProtocolType.M3U, ProtocolType.M3U8 -> {
                    if (!summary.serverUrl.contains("get.php", ignoreCase = true)) return null
                    val info = NisouHttpClient.parseXtreamInput(summary.serverUrl).getOrNull() ?: return null
                    val u = info.username?.takeIf { it.isNotBlank() } ?: return null
                    val p = info.password?.takeIf { it.isNotBlank() } ?: return null
                    Triple(info.serverBaseUrl, u, p)
                }
                ProtocolType.STALKER -> return null
            }
            return "${parsed.first}/xmltv.php".toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("username", parsed.second)
                ?.addQueryParameter("password", parsed.third)
                ?.build()
                ?.toString()
        }

        fun computeTriggerTimeMs(startEpochMs: Long, leadMinutes: Int, nowMs: Long): Long {
            val ideal = startEpochMs - leadMinutes.coerceIn(0, 60) * 60_000L
            return maxOf(ideal, nowMs + 5_000L)
        }

        fun stableRequestCode(subId: Long, mediaItemId: String, startEpochMs: Long): Int {
            val raw = "$subId|$mediaItemId|$startEpochMs".hashCode()
            return if (raw == Int.MIN_VALUE) 1 else abs(raw)
        }
    }

    private fun EpgSourceEntity.toUi() = EpgSourceUi(
        id = id,
        label = label,
        url = url,
        subscriptionId = subscriptionId,
        isAutoXtream = isAutoXtream,
        lastSyncedEpochMs = lastSyncedEpochMs,
        channelCount = channelCount,
        programCount = programCount,
        lastError = lastError
    )

    private fun EpgProgrammeEntity.toUi() = EpgProgrammeUi(
        id = id,
        sourceId = sourceId,
        channelKey = channelKey,
        title = title,
        description = description,
        category = category,
        startEpochMs = startEpochMs,
        stopEpochMs = stopEpochMs
    )

    private fun EpgReminderEntity.toUi() = EpgReminderUi(
        id = id,
        requestCode = requestCode,
        subscriptionId = subscriptionId,
        mediaItemId = mediaItemId,
        channelTitle = channelTitle,
        streamUrl = streamUrl,
        logoUrl = logoUrl,
        category = category,
        sectionTag = sectionTag,
        languageTag = languageTag,
        programTitle = programTitle,
        startEpochMs = startEpochMs,
        stopEpochMs = stopEpochMs,
        leadMinutes = leadMinutes,
        triggerAtEpochMs = triggerAtEpochMs,
        createdAtEpochMs = createdAtEpochMs
    )
}
