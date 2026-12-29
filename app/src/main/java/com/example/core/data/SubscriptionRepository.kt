package com.example.core.data

import com.example.core.model.IptvError
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import com.example.core.model.ProtocolType
import com.example.core.model.SubscriptionStatus
import com.example.core.model.SubscriptionSummary
import com.example.core.model.UserSettings
import com.example.core.model.VerificationStepResult
import com.example.core.network.IptvErrorMapper
import com.example.core.network.M3uParser
import com.example.core.network.NisouHttpClient
import com.example.core.network.StalkerClient
import com.example.core.network.XtreamClient
import com.example.core.security.RedactedLogger
import com.example.core.security.SubscriptionCrypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.net.URI

class SubscriptionRepository(
    private val dao: SubscriptionDao,
    private val dbManager: SubscriptionDatabaseManager
) {
    val allSubscriptions: Flow<List<SubscriptionSummary>> =
        dao.observeAll().map { list -> list.map { it.toSummary() } }

    val activeSubscription: Flow<SubscriptionSummary?> =
        dao.observeActive().map { it?.toSummary() }

    suspend fun getActive(): SubscriptionSummary? = dao.getActive()?.toSummary()

    suspend fun addOrUpdateSubscription(
        id: Long = 0L,
        name: String,
        type: ProtocolType,
        serverUrl: String,
        username: String,
        password: String,
        macAddress: String,
        makeActive: Boolean = false
    ): Long = withContext(Dispatchers.IO) {
        val cleanName = name.trim().ifBlank { "${type.label} Subscription" }
        var normalizedUrl = NisouHttpClient.normalizeUrl(serverUrl)
        var cleanUser = username.trim()
        var cleanPass = password
        var cleanMac = ""

        when (type) {
            ProtocolType.XTREAM -> {
                NisouHttpClient.parseXtreamInput(serverUrl).onSuccess { parsed ->
                    normalizedUrl = parsed.serverBaseUrl
                    if (cleanUser.isBlank() && !parsed.username.isNullOrBlank()) cleanUser = parsed.username
                    if (cleanPass.isBlank() && !parsed.password.isNullOrBlank()) cleanPass = parsed.password
                }
            }
            ProtocolType.STALKER -> {
                cleanUser = ""
                cleanPass = ""
                cleanMac = NisouHttpClient.normalizeMacAddress(macAddress) ?: macAddress.trim().uppercase()
            }
            ProtocolType.M3U, ProtocolType.M3U8 -> {
                cleanUser = ""
                cleanPass = ""
            }
        }

        val existing = if (id > 0L) dao.getById(id) else null
        val shouldBeActive = makeActive || existing?.isActive == true
        val entity = SubscriptionEntity(
            id = id,
            name = cleanName,
            protocolType = type.name,
            encryptedServerUrl = SubscriptionCrypto.encrypt(normalizedUrl),
            encryptedUsername = SubscriptionCrypto.encrypt(cleanUser),
            encryptedPassword = SubscriptionCrypto.encrypt(cleanPass),
            encryptedMac = SubscriptionCrypto.encrypt(cleanMac),
            redactedHost = RedactedLogger.extractHostOnly(normalizedUrl),
            isActive = shouldBeActive,
            status = existing?.status ?: SubscriptionStatus.IDLE.name,
            lastUpdatedEpochMs = existing?.lastUpdatedEpochMs ?: 0L,
            lastErrorCode = existing?.lastErrorCode,
            lastErrorMessage = existing?.lastErrorMessage,
            lastErrorSuggestion = existing?.lastErrorSuggestion,
            liveCount = existing?.liveCount ?: 0,
            movieCount = existing?.movieCount ?: 0,
            seriesCount = existing?.seriesCount ?: 0,
            expiryEpochMs = existing?.expiryEpochMs
        )
        if (makeActive) {
            dao.deactivateAll()
        }
        val savedId = dao.insert(entity)
        // Always keep all previous subscriptions; auto-activate only if none is active yet
        if (existing == null && dao.getActive() == null) {
            dao.activateById(savedId)
        }
        savedId
    }

    suspend fun setActive(id: Long) = withContext(Dispatchers.IO) {
        dao.deactivateAll()
        dao.activateById(id)
    }

    suspend fun deleteSubscription(id: Long) = withContext(Dispatchers.IO) {
        val existing = dao.getById(id)
        if (existing != null) {
            val url = SubscriptionCrypto.decrypt(existing.encryptedServerUrl)
            if (url.startsWith("file://", ignoreCase = true)) {
                runCatching { File(URI(url)).delete() }
            }
        }
        dao.deleteById(id)
        dbManager.closeAndDelete(id)
    }

    /**
     * Standalone DNS pre-flight check (default/configured DNS + optional alternate DoH).
     * Never deletes subscriptions, never changes hostnames/HTTP scheme, and never marks accounts expired.
     */
    suspend fun testDnsOnly(
        subscriptionId: Long,
        settings: UserSettings,
        alternateDohConfig: String = "1.1.1.1",
        primaryDnsBackend: com.example.core.network.DnsLookupBackend? = null,
        alternateDnsBackend: com.example.core.network.DnsLookupBackend? = null
    ): Pair<com.example.core.model.DnsDiagnosticResult, com.example.core.model.DnsDiagnosticResult?> = withContext(Dispatchers.IO) {
        val entity = dao.getById(subscriptionId)
            ?: return@withContext com.example.core.model.DnsDiagnosticResult(
                hostname = "",
                status = com.example.core.model.DnsCheckStatus.INVALID_HOST,
                resolverLabel = NisouHttpClient.resolverLabel(settings.effectiveDnsConfig),
                detail = "Subscription not found."
            ) to null

        val summary = entity.toSummary()
        NisouHttpClient.diagnoseWithAlternateDoh(
            rawUrl = summary.serverUrl,
            primaryDnsConfig = settings.effectiveDnsConfig,
            alternateDohConfig = if (settings.effectiveDnsConfig.equals(alternateDohConfig, true)) "8.8.8.8" else alternateDohConfig,
            timeoutSeconds = settings.connectionTimeoutSec.coerceIn(3, 12),
            primaryBackend = primaryDnsBackend,
            alternateBackend = alternateDnsBackend
        )
    }

    /**
     * Ordered 4-step verification:
     * 1) Pre-flight DNS check (default/configured DNS + optional alternate DoH if primary fails)
     * 2) Auth / Token / Reachability check (preserves exact hostname and HTTP vs HTTPS)
     * 3) Tiny live sample probe (confirms at least 1 playable channel exists)
     * 4) Full catalog sync is triggered separately right after verification succeeds.
     *
     * On DNS failure, subscription credentials & previously cached catalog remain untouched.
     */
    suspend fun verifySubscription(
        subscriptionId: Long,
        settings: UserSettings,
        primaryDnsBackend: com.example.core.network.DnsLookupBackend? = null,
        alternateDnsBackend: com.example.core.network.DnsLookupBackend? = null
    ): VerificationStepResult = withContext(Dispatchers.IO) {
        val entity = dao.getById(subscriptionId)
            ?: return@withContext VerificationStepResult(
                error = IptvError.Unknown("Subscription not found.")
            )
        val summary = entity.toSummary()
        dao.update(
            entity.copy(
                status = SubscriptionStatus.TESTING.name,
                lastErrorCode = null,
                lastErrorMessage = null,
                lastErrorSuggestion = null
            )
        )

        val usesHttp = summary.usesPlainHttp
        val dnsConfig = settings.effectiveDnsConfig
        val altDoh = if (dnsConfig.equals("1.1.1.1", true)) "8.8.8.8" else "1.1.1.1"
        val (primaryDns, alternateDns) = NisouHttpClient.diagnoseWithAlternateDoh(
            rawUrl = summary.serverUrl,
            primaryDnsConfig = dnsConfig,
            alternateDohConfig = altDoh,
            timeoutSeconds = settings.connectionTimeoutSec.coerceIn(3, 12),
            primaryBackend = primaryDnsBackend,
            alternateBackend = alternateDnsBackend
        )

        // Step 1 failed: DNS could not resolve or timed out — DO NOT delete or mark expired!
        if (!primaryDns.isReachableByDns) {
            val altHint = when {
                alternateDns?.isReachableByDns == true ->
                    " Alternate ${alternateDns.resolverLabel} DID resolve it — switch DNS in Settings > DNS & Network."
                alternateDns != null ->
                    " Alternate ${alternateDns.resolverLabel} also failed (${alternateDns.status.name}). Verify domain spelling or server status."
                else -> ""
            }
            val dnsError = when (primaryDns.status) {
                com.example.core.model.DnsCheckStatus.TIMEOUT -> IptvError.ConnectTimeout()
                com.example.core.model.DnsCheckStatus.INVALID_HOST -> IptvError.InvalidUrl(primaryDns.detail)
                else -> IptvError.DnsFailure(primaryDns.detail + altHint)
            }
            dao.update(
                entity.copy(
                    status = SubscriptionStatus.ERROR.name,
                    lastUpdatedEpochMs = System.currentTimeMillis(),
                    lastErrorCode = dnsError.code,
                    lastErrorMessage = dnsError.title,
                    lastErrorSuggestion = dnsError.suggestion
                )
            )
            return@withContext VerificationStepResult(
                dnsChecked = true,
                dnsResult = primaryDns,
                alternateDnsResult = alternateDns,
                serverReachable = false,
                usesPlainHttp = usesHttp,
                error = dnsError
            )
        }

        val client = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = dnsConfig,
            dnsBackendOverride = primaryDnsBackend
        )

        val rawResult = when (summary.type) {
            ProtocolType.XTREAM -> XtreamClient(client).verifyFast(
                summary.serverUrl, summary.username, summary.password
            )
            ProtocolType.STALKER -> StalkerClient(client).verifyFast(
                summary.serverUrl, summary.macAddress
            )
            ProtocolType.M3U, ProtocolType.M3U8 -> verifyM3uSample(client, summary.serverUrl, subscriptionId)
        }

        val result = rawResult.copy(
            dnsChecked = true,
            dnsResult = primaryDns,
            alternateDnsResult = alternateDns
        )

        val now = System.currentTimeMillis()
        if (result.error == null) {
            dao.update(
                entity.copy(
                    status = SubscriptionStatus.CONNECTED.name,
                    lastUpdatedEpochMs = now,
                    lastErrorCode = null,
                    lastErrorMessage = null,
                    lastErrorSuggestion = null,
                    expiryEpochMs = result.expiryEpochMs ?: entity.expiryEpochMs
                )
            )
        } else {
            dao.update(
                entity.copy(
                    status = SubscriptionStatus.ERROR.name,
                    lastUpdatedEpochMs = now,
                    lastErrorCode = result.error.code,
                    lastErrorMessage = result.error.title,
                    lastErrorSuggestion = result.error.suggestion
                )
            )
        }
        result
    }

    /**
     * Loads ALL available Live channels, Movies, and Series into the subscription's isolated DB
     * immediately after DNS + Auth + Live sample verification succeeds.
     */
    suspend fun syncAllCatalog(
        subscriptionId: Long,
        settings: UserSettings,
        dnsBackendOverride: com.example.core.network.DnsLookupBackend? = null
    ): CatalogSyncResult = withContext(Dispatchers.IO) {
        val entity = dao.getById(subscriptionId)
            ?: return@withContext CatalogSyncResult(0, 0, 0, IptvError.Unknown("Subscription not found."))
        val summary = entity.toSummary()
        val client = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = settings.effectiveDnsConfig,
            dnsBackendOverride = dnsBackendOverride
        )
        val mediaDao = dbManager.databaseFor(subscriptionId).mediaItemDao()
        var fatalError: IptvError? = null

        when (summary.type) {
            ProtocolType.XTREAM -> {
                val xtream = XtreamClient(client)
                val (liveItems, liveErr) = xtream.fetchLiveStreams(subscriptionId, summary.serverUrl, summary.username, summary.password)
                if (liveItems.isNotEmpty()) mediaDao.insertAllIgnore(liveItems.map { it.toEntity() })
                val (movieItems, movieErr) = xtream.fetchVodStreams(subscriptionId, summary.serverUrl, summary.username, summary.password)
                if (movieItems.isNotEmpty()) mediaDao.insertAllIgnore(movieItems.map { it.toEntity() })
                val (seriesItems, seriesErr) = xtream.fetchSeries(subscriptionId, summary.serverUrl, summary.username, summary.password)
                if (seriesItems.isNotEmpty()) mediaDao.insertAllIgnore(seriesItems.map { it.toEntity() })
                if (liveItems.isEmpty() && movieItems.isEmpty() && seriesItems.isEmpty()) {
                    fatalError = liveErr ?: movieErr ?: seriesErr
                }
            }
            ProtocolType.STALKER -> {
                val (items, err) = StalkerClient(client).fetchLiveChannels(subscriptionId, summary.serverUrl, summary.macAddress)
                if (items.isNotEmpty()) mediaDao.insertAllIgnore(items.map { it.toEntity() })
                else fatalError = err
            }
            ProtocolType.M3U, ProtocolType.M3U8 -> {
                val (items, err) = fetchM3uFull(client, summary.serverUrl, subscriptionId)
                if (items.isNotEmpty()) mediaDao.insertAllIgnore(items.map { it.toEntity() })
                else fatalError = err
            }
        }

        val liveCount = mediaDao.countByType(MediaType.LIVE.name)
        val movieCount = mediaDao.countByType(MediaType.MOVIE.name)
        val seriesCount = mediaDao.countByType(MediaType.SERIES.name)
        val hasAny = liveCount + movieCount + seriesCount > 0
        if (fatalError != null && !hasAny) {
            dao.update(
                entity.copy(
                    status = SubscriptionStatus.ERROR.name,
                    lastUpdatedEpochMs = System.currentTimeMillis(),
                    lastErrorCode = fatalError.code,
                    lastErrorMessage = fatalError.title,
                    lastErrorSuggestion = fatalError.suggestion
                )
            )
            CatalogSyncResult(liveCount, movieCount, seriesCount, fatalError)
        } else {
            dao.update(
                entity.copy(
                    status = SubscriptionStatus.CONNECTED.name,
                    lastUpdatedEpochMs = System.currentTimeMillis(),
                    lastErrorCode = null,
                    lastErrorMessage = null,
                    lastErrorSuggestion = null,
                    liveCount = liveCount,
                    movieCount = movieCount,
                    seriesCount = seriesCount
                )
            )
            CatalogSyncResult(liveCount, movieCount, seriesCount, null)
        }
    }

    suspend fun fetchSeriesInfo(
        seriesItem: MediaItemUi,
        settings: UserSettings
    ): Pair<com.example.core.network.SeriesInfoResult?, IptvError?> = withContext(Dispatchers.IO) {
        val entity = dao.getById(seriesItem.subscriptionId)
            ?: return@withContext null to IptvError.Unknown("Subscription not found.")
        val summary = entity.toSummary()
        if (summary.type != ProtocolType.XTREAM) {
            return@withContext null to null
        }
        val seriesId = XtreamClient.extractSeriesIdFromUrl(seriesItem.streamUrl)
            ?: return@withContext null to null
        val client = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = settings.effectiveDnsConfig
        )
        XtreamClient(client).fetchSeriesInfo(
            subscriptionId = summary.id,
            rawServerUrl = summary.serverUrl,
            rawUsername = summary.username,
            rawPassword = summary.password,
            seriesId = seriesId,
            seriesTitle = seriesItem.title,
            fallbackPoster = seriesItem.logoUrl
        )
    }

    /**
     * On-demand section sync into the subscription's isolated SQLite database.
     */
    suspend fun syncSection(
        subscriptionId: Long,
        targetType: MediaType?,
        settings: UserSettings,
        dnsBackendOverride: com.example.core.network.DnsLookupBackend? = null
    ): Pair<Int, IptvError?> = withContext(Dispatchers.IO) {
        val entity = dao.getById(subscriptionId)
            ?: return@withContext 0 to IptvError.Unknown("Subscription not found.")
        val summary = entity.toSummary()
        val client = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = settings.effectiveDnsConfig,
            dnsBackendOverride = dnsBackendOverride
        )

        val (items, error) = when (summary.type) {
            ProtocolType.XTREAM -> {
                val xtream = XtreamClient(client)
                when (targetType) {
                    MediaType.MOVIE -> xtream.fetchVodStreams(subscriptionId, summary.serverUrl, summary.username, summary.password)
                    MediaType.SERIES -> xtream.fetchSeries(subscriptionId, summary.serverUrl, summary.username, summary.password)
                    else -> xtream.fetchLiveStreams(subscriptionId, summary.serverUrl, summary.username, summary.password)
                }
            }
            ProtocolType.STALKER -> {
                StalkerClient(client).fetchLiveChannels(subscriptionId, summary.serverUrl, summary.macAddress)
            }
            ProtocolType.M3U, ProtocolType.M3U8 -> {
                fetchM3uFull(client, summary.serverUrl, subscriptionId)
            }
        }

        if (error != null) {
            dao.update(
                entity.copy(
                    status = SubscriptionStatus.ERROR.name,
                    lastUpdatedEpochMs = System.currentTimeMillis(),
                    lastErrorCode = error.code,
                    lastErrorMessage = error.title,
                    lastErrorSuggestion = error.suggestion
                )
            )
            return@withContext 0 to error
        }

        val mediaDao = dbManager.databaseFor(subscriptionId).mediaItemDao()
        mediaDao.insertAllIgnore(items.map { it.toEntity() })

        val liveCount = mediaDao.countByType(MediaType.LIVE.name)
        val movieCount = mediaDao.countByType(MediaType.MOVIE.name)
        val seriesCount = mediaDao.countByType(MediaType.SERIES.name)
        dao.update(
            entity.copy(
                status = SubscriptionStatus.CONNECTED.name,
                lastUpdatedEpochMs = System.currentTimeMillis(),
                lastErrorCode = null,
                lastErrorMessage = null,
                lastErrorSuggestion = null,
                liveCount = liveCount,
                movieCount = movieCount,
                seriesCount = seriesCount
            )
        )
        items.size to null
    }

    private fun verifyM3uSample(
        client: okhttp3.OkHttpClient,
        rawUrl: String,
        subId: Long
    ): VerificationStepResult {
        val url = NisouHttpClient.validateUrl(rawUrl).getOrElse {
            return VerificationStepResult(error = IptvError.InvalidUrl(it.message ?: "Invalid playlist URL"))
        }
        // Handle local M3U / M3U8 file cleanly
        if (url.startsWith("file://", ignoreCase = true)) {
            return try {
                val file = File(URI(url))
                if (!file.exists() || !file.canRead()) {
                    return VerificationStepResult(
                        error = IptvError.NotFound("Local playlist file not found or unreadable.")
                    )
                }
                val sample = InputStreamReader(FileInputStream(file), Charsets.UTF_8).use { reader ->
                    M3uParser.parse(reader, subscriptionId = subId, maxItems = 3)
                }
                if (sample.isEmpty()) {
                    VerificationStepResult(serverReachable = true, authValid = true, error = IptvError.EmptyResponse("Local file contains no playable streams."))
                } else {
                    VerificationStepResult(
                        serverReachable = true,
                        authValid = true,
                        sampleStreamsVerified = sample.size,
                        summaryMessage = "Verified local playlist & ${sample.size} sample streams."
                    )
                }
            } catch (t: Throwable) {
                VerificationStepResult(error = IptvError.Unknown("Could not read local playlist: ${t.message}"))
            }
        }

        val usesHttp = url.startsWith("http://", ignoreCase = true)
        return try {
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return VerificationStepResult(
                        serverReachable = true,
                        usesPlainHttp = usesHttp,
                        error = IptvErrorMapper.fromHttpCode(resp.code)
                    )
                }
                val stream = resp.body?.byteStream()
                    ?: return VerificationStepResult(serverReachable = true, usesPlainHttp = usesHttp, error = IptvError.EmptyResponse())
                val sample = InputStreamReader(stream, Charsets.UTF_8).use { reader ->
                    M3uParser.parse(reader, subscriptionId = subId, maxItems = 3)
                }
                if (sample.isEmpty()) {
                    VerificationStepResult(
                        serverReachable = true,
                        authValid = true,
                        usesPlainHttp = usesHttp,
                        error = IptvError.EmptyResponse()
                    )
                } else {
                    val protoNote = if (usesHttp) " (Unencrypted HTTP)" else " (HTTPS)"
                    VerificationStepResult(
                        serverReachable = true,
                        authValid = true,
                        sampleStreamsVerified = sample.size,
                        usesPlainHttp = usesHttp,
                        summaryMessage = "Verified playlist reachability & ${sample.size} sample streams$protoNote."
                    )
                }
            }
        } catch (t: Throwable) {
            val err = IptvErrorMapper.fromThrowable(t)
            val reachable = err !is IptvError.DnsFailure &&
                err !is IptvError.ConnectionRefused &&
                err !is IptvError.ConnectTimeout &&
                err !is IptvError.ServerUnavailable
            VerificationStepResult(serverReachable = reachable, usesPlainHttp = usesHttp, error = err)
        }
    }

    private fun fetchM3uFull(
        client: okhttp3.OkHttpClient,
        rawUrl: String,
        subId: Long
    ): Pair<List<MediaItemUi>, IptvError?> {
        val url = NisouHttpClient.validateUrl(rawUrl).getOrElse {
            return emptyList<MediaItemUi>() to IptvError.InvalidUrl(it.message ?: "Invalid playlist URL")
        }
        if (url.startsWith("file://", ignoreCase = true)) {
            return try {
                val file = File(URI(url))
                if (!file.exists()) return emptyList<MediaItemUi>() to IptvError.NotFound("Local playlist file missing.")
                val items = InputStreamReader(FileInputStream(file), Charsets.UTF_8).use { reader ->
                    M3uParser.parse(reader, subscriptionId = subId, maxItems = 15000)
                }
                if (items.isEmpty()) emptyList<MediaItemUi>() to IptvError.EmptyResponse()
                else items to null
            } catch (t: Throwable) {
                emptyList<MediaItemUi>() to IptvError.Unknown("Failed reading local playlist: ${t.message}")
            }
        }

        return try {
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return emptyList<MediaItemUi>() to IptvErrorMapper.fromHttpCode(resp.code)
                }
                val stream = resp.body?.byteStream()
                    ?: return emptyList<MediaItemUi>() to IptvError.EmptyResponse()
                val items = InputStreamReader(stream, Charsets.UTF_8).use { reader ->
                    M3uParser.parse(reader, subscriptionId = subId, maxItems = 15000)
                }
                if (items.isEmpty()) emptyList<MediaItemUi>() to IptvError.EmptyResponse()
                else items to null
            }
        } catch (t: Throwable) {
            emptyList<MediaItemUi>() to IptvErrorMapper.fromThrowable(t)
        }
    }

    private fun SubscriptionEntity.toSummary(): SubscriptionSummary {
        return SubscriptionSummary(
            id = id,
            name = name,
            type = ProtocolType.entries.firstOrNull { it.name == protocolType } ?: ProtocolType.M3U,
            redactedHost = redactedHost,
            serverUrl = SubscriptionCrypto.decrypt(encryptedServerUrl),
            username = SubscriptionCrypto.decrypt(encryptedUsername),
            password = SubscriptionCrypto.decrypt(encryptedPassword),
            macAddress = SubscriptionCrypto.decrypt(encryptedMac),
            isActive = isActive,
            status = SubscriptionStatus.entries.firstOrNull { it.name == status } ?: SubscriptionStatus.IDLE,
            lastUpdatedEpochMs = lastUpdatedEpochMs,
            lastErrorCode = lastErrorCode,
            lastErrorMessage = lastErrorMessage,
            lastErrorSuggestion = lastErrorSuggestion,
            liveCount = liveCount,
            movieCount = movieCount,
            seriesCount = seriesCount,
            expiryEpochMs = expiryEpochMs
        )
    }
}

data class CatalogSyncResult(
    val liveCount: Int,
    val movieCount: Int,
    val seriesCount: Int,
    val error: IptvError? = null
)

fun MediaItemEntity.toUi(subscriptionId: Long): MediaItemUi = MediaItemUi(
    id = id,
    subscriptionId = subscriptionId,
    title = title,
    streamUrl = streamUrl,
    logoUrl = logoUrl,
    category = category,
    sectionTag = sectionTag,
    languageTag = languageTag,
    mediaType = MediaType.entries.firstOrNull { it.name == mediaType } ?: MediaType.LIVE,
    year = year,
    subtitleUrl = subtitleUrl,
    allowsDownload = allowsDownload,
    isFavorite = isFavorite,
    resumePositionMs = resumePositionMs,
    durationMs = durationMs,
    lastWatchedMs = lastWatchedMs
)

fun MediaItemUi.toEntity(): MediaItemEntity = MediaItemEntity(
    id = id,
    title = title,
    streamUrl = streamUrl,
    logoUrl = logoUrl,
    category = category,
    sectionTag = sectionTag,
    languageTag = languageTag,
    mediaType = mediaType.name,
    year = year,
    subtitleUrl = subtitleUrl,
    allowsDownload = allowsDownload,
    isFavorite = isFavorite,
    resumePositionMs = resumePositionMs,
    durationMs = durationMs,
    lastWatchedMs = lastWatchedMs
)
