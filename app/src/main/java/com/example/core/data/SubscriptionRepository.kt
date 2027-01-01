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
import com.example.core.network.fetchAccountDiagnostics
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
    companion object {
        const val MERGED_SUBSCRIPTION_URI = "merged://all"
        const val MERGED_SUBSCRIPTION_NAME = "NISOU4K · Merged"
        private const val MERGE_BATCH_SIZE = 400

        fun isMerged(summary: SubscriptionSummary): Boolean =
            summary.serverUrl == MERGED_SUBSCRIPTION_URI

        fun isMergedEntity(entity: SubscriptionEntity): Boolean =
            SubscriptionCrypto.decrypt(entity.encryptedServerUrl) == MERGED_SUBSCRIPTION_URI
    }

    val allSubscriptions: Flow<List<SubscriptionSummary>> =
        dao.observeAll().map { list -> list.map { it.toSummary() } }

    val activeSubscription: Flow<SubscriptionSummary?> =
        dao.observeActive().map { it?.toSummary() }

    private fun closeTransientClient(client: okhttp3.OkHttpClient) {
        runCatching { client.dispatcher.cancelAll() }
        runCatching { client.connectionPool.evictAll() }
        runCatching { client.dispatcher.executorService.shutdown() }
    }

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
        if (existing?.isActive == true) {
            dao.getAllOnce().firstOrNull()?.let { next ->
                dao.activateById(next.id)
            }
        }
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
        if (isMerged(summary)) {
            val merged = mergeAllSubscriptionsIntoOne(makeActive = false)
            val total = merged.liveCount + merged.movieCount + merged.seriesCount
            return@withContext VerificationStepResult(
                dnsChecked = false,
                serverReachable = merged.sourceCount > 0,
                httpReachable = merged.sourceCount > 0,
                authValid = merged.sourceCount > 0,
                sampleStreamsVerified = total.coerceAtLeast(0),
                syncedLiveCount = merged.liveCount,
                syncedMovieCount = merged.movieCount,
                syncedSeriesCount = merged.seriesCount,
                summaryMessage = "Merged ${merged.sourceCount} subscriptions: ${merged.liveCount} live, ${merged.movieCount} movies, ${merged.seriesCount} series (${merged.skippedDuplicates} duplicates removed).",
                error = if (merged.sourceCount == 0) IptvError.EmptyResponse("No source subscriptions available to merge.") else null
            )
        }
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
                    "\nAlternate ${alternateDns.resolverLabel} DID resolve it — switch DNS in Settings > DNS & Network."
                alternateDns != null && alternateDns.detail.contains("NXDOMAIN", ignoreCase = true) ->
                    "\nAlternate ${alternateDns.resolverLabel} returned NXDOMAIN: this domain does not exist in global DNS. Ask your provider for a working URL or check spelling."
                alternateDns != null ->
                    "\nAlternate ${alternateDns.resolverLabel} also failed (${alternateDns.status.name}). Verify domain spelling or ask your provider for an active server address."
                else -> ""
            }
            val dnsError = when (primaryDns.status) {
                com.example.core.model.DnsCheckStatus.TIMEOUT -> IptvError.ConnectTimeout()
                com.example.core.model.DnsCheckStatus.INVALID_HOST -> IptvError.InvalidUrl(primaryDns.detail)
                else -> IptvError.DnsFailure(primaryDns.detail.trimEnd('.') + "." + altHint)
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

        val playlistReadTimeout = maxOf(settings.connectionTimeoutSec, 45).coerceIn(30, 90)
        val client = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = dnsConfig,
            dnsBackendOverride = primaryDnsBackend,
            forceHttp11 = true
        )
        val playlistClient = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = dnsConfig,
            dnsBackendOverride = primaryDnsBackend,
            readTimeoutSeconds = playlistReadTimeout,
            forceHttp11 = true,
            disableGzip = true
        )
        val fallbackPlaylistClient = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = dnsConfig,
            dnsBackendOverride = primaryDnsBackend,
            readTimeoutSeconds = playlistReadTimeout,
            userAgentOverride = NisouHttpClient.PLAYER_FALLBACK_USER_AGENT,
            forceHttp11 = true,
            disableGzip = true
        )

        val rawResult = try {
            when (summary.type) {
                ProtocolType.XTREAM -> XtreamClient(client).verifyFast(
                    summary.serverUrl, summary.username, summary.password
                )
                ProtocolType.STALKER -> StalkerClient(client).verifyFast(
                    summary.serverUrl, summary.macAddress
                )
                ProtocolType.M3U, ProtocolType.M3U8 -> verifyM3uSample(
                    apiClient = client,
                    playlistClient = playlistClient,
                    fallbackPlaylistClient = fallbackPlaylistClient,
                    rawUrl = summary.serverUrl,
                    subId = subscriptionId
                )
            }
        } finally {
            // These clients are created for this one verification only. Always release their
            // sockets and dispatcher threads, including when parsing or DAO work throws.
            listOf(client, playlistClient, fallbackPlaylistClient).forEach { closeTransientClient(it) }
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
        if (isMerged(summary)) {
            val merged = mergeAllSubscriptionsIntoOne(makeActive = false)
            return@withContext CatalogSyncResult(
                liveCount = merged.liveCount,
                movieCount = merged.movieCount,
                seriesCount = merged.seriesCount,
                error = if (merged.sourceCount == 0) IptvError.EmptyResponse("No source subscriptions available to merge.") else null,
                completedAllPages = true
            )
        }
        val playlistReadTimeout = maxOf(settings.connectionTimeoutSec, 45).coerceIn(30, 90)
        val client = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = settings.effectiveDnsConfig,
            dnsBackendOverride = dnsBackendOverride,
            forceHttp11 = true
        )
        val playlistClient = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = settings.effectiveDnsConfig,
            dnsBackendOverride = dnsBackendOverride,
            readTimeoutSeconds = playlistReadTimeout,
            forceHttp11 = true,
            disableGzip = true
        )
        val fallbackPlaylistClient = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = settings.effectiveDnsConfig,
            dnsBackendOverride = dnsBackendOverride,
            readTimeoutSeconds = playlistReadTimeout,
            userAgentOverride = NisouHttpClient.PLAYER_FALLBACK_USER_AGENT,
            forceHttp11 = true,
            disableGzip = true
        )
        try {
        // Acquire the database inside the protected scope so client pools are also
        // released if opening the subscription database fails.
        val mediaDao = dbManager.databaseFor(subscriptionId).mediaItemDao()
        var fatalError: IptvError? = null
        var partialError: IptvError? = null
        var allPagesCompleted = true

        suspend fun insertBatch(batch: List<MediaItemUi>) {
            if (batch.isNotEmpty()) mediaDao.upsertBatchPreservingUserData(batch.map { it.toEntity() })
        }

        when (summary.type) {
            ProtocolType.XTREAM -> {
                val xtream = XtreamClient(playlistClient)
                // STRICT ORDER: Load Live FIRST. Do NOT request Movies/Series if Live fails!
                val liveRes = xtream.fetchLiveStreamsStreaming(
                    subscriptionId, summary.serverUrl, summary.username, summary.password, batchSize = 400, onBatch = ::insertBatch
                )
                if (!liveRes.completedAllItems) allPagesCompleted = false
                if (liveRes.error != null && liveRes.itemCount == 0) {
                    fatalError = liveRes.error
                } else {
                    if (liveRes.error != null) partialError = liveRes.error
                    kotlinx.coroutines.delay(350L)
                    val movieRes = xtream.fetchVodStreamsStreaming(
                        subscriptionId, summary.serverUrl, summary.username, summary.password, batchSize = 400, onBatch = ::insertBatch
                    )
                    if (!movieRes.completedAllItems) allPagesCompleted = false
                    if (movieRes.error != null && partialError == null) partialError = movieRes.error

                    kotlinx.coroutines.delay(350L)
                    val seriesRes = xtream.fetchSeriesStreaming(
                        subscriptionId, summary.serverUrl, summary.username, summary.password, batchSize = 400, onBatch = ::insertBatch
                    )
                    if (!seriesRes.completedAllItems) allPagesCompleted = false
                    if (seriesRes.error != null && partialError == null) partialError = seriesRes.error

                    if (liveRes.itemCount == 0 && movieRes.itemCount == 0 && seriesRes.itemCount == 0) {
                        fatalError = liveRes.error ?: movieRes.error ?: seriesRes.error ?: IptvError.EmptyResponse()
                    }
                }
            }
            ProtocolType.STALKER -> {
                val stalker = StalkerClient(playlistClient)
                val liveRes = stalker.fetchLiveChannelsStreaming(
                    subscriptionId, summary.serverUrl, summary.macAddress, batchSize = 400, onBatch = ::insertBatch
                )
                if (!liveRes.completedAllPages) allPagesCompleted = false
                if (liveRes.error != null && liveRes.itemCount == 0) {
                    fatalError = liveRes.error
                } else {
                    if (liveRes.error != null) partialError = liveRes.error
                    kotlinx.coroutines.delay(300L)
                    val vodRes = stalker.fetchVodStreaming(
                        subscriptionId, summary.serverUrl, summary.macAddress, batchSize = 400, onBatch = ::insertBatch
                    )
                    if (!vodRes.completedAllPages) allPagesCompleted = false
                    if (vodRes.error != null && vodRes.itemCount == 0 && partialError == null) {
                        // Many Stalker portals only expose live channels; treat missing VOD as optional if live succeeded
                    } else if (vodRes.error != null && partialError == null) {
                        partialError = vodRes.error
                    }
                    kotlinx.coroutines.delay(300L)
                    val seriesRes = stalker.fetchSeriesStreaming(
                        subscriptionId, summary.serverUrl, summary.macAddress, batchSize = 400, onBatch = ::insertBatch
                    )
                    if (!seriesRes.completedAllPages) allPagesCompleted = false
                    if (seriesRes.error != null && seriesRes.itemCount > 0 && partialError == null) {
                        partialError = seriesRes.error
                    }
                    if (liveRes.itemCount == 0 && vodRes.itemCount == 0 && seriesRes.itemCount == 0) {
                        fatalError = liveRes.error ?: vodRes.error ?: seriesRes.error ?: IptvError.EmptyResponse()
                    }
                }
            }
            ProtocolType.M3U, ProtocolType.M3U8 -> {
                val parsedXtream = parseXtreamGetPhp(summary.serverUrl)
                if (parsedXtream != null) {
                    // Fast path: Xtream player_api.php avoids PHP stalling on huge get.php M3U files.
                    val xtream = XtreamClient(playlistClient)
                    val liveRes = xtream.fetchLiveStreamsStreaming(
                        subscriptionId, parsedXtream.serverBaseUrl, parsedXtream.username!!, parsedXtream.password!!, batchSize = 400, onBatch = ::insertBatch
                    )
                    if (liveRes.error != null && liveRes.itemCount == 0) {
                        val m3uRes = fetchM3uStreamingWithFallback(
                            playlistClient, fallbackPlaylistClient, summary.serverUrl, subscriptionId, ::insertBatch
                        )
                        allPagesCompleted = m3uRes.completedAllItems
                        if (m3uRes.itemCount == 0) fatalError = m3uRes.error ?: liveRes.error
                        else if (m3uRes.error != null) partialError = m3uRes.error
                    } else {
                        if (!liveRes.completedAllItems) allPagesCompleted = false
                        if (liveRes.error != null) partialError = liveRes.error
                        kotlinx.coroutines.delay(350L)
                        val movieRes = xtream.fetchVodStreamsStreaming(
                            subscriptionId, parsedXtream.serverBaseUrl, parsedXtream.username, parsedXtream.password, batchSize = 400, onBatch = ::insertBatch
                        )
                        if (!movieRes.completedAllItems) allPagesCompleted = false
                        if (movieRes.error != null && partialError == null) partialError = movieRes.error

                        kotlinx.coroutines.delay(350L)
                        val seriesRes = xtream.fetchSeriesStreaming(
                            subscriptionId, parsedXtream.serverBaseUrl, parsedXtream.username, parsedXtream.password, batchSize = 400, onBatch = ::insertBatch
                        )
                        if (!seriesRes.completedAllItems) allPagesCompleted = false
                        if (seriesRes.error != null && partialError == null) partialError = seriesRes.error

                        if (liveRes.itemCount == 0 && movieRes.itemCount == 0 && seriesRes.itemCount == 0) {
                            val m3uRes = fetchM3uStreamingWithFallback(
                                playlistClient, fallbackPlaylistClient, summary.serverUrl, subscriptionId, ::insertBatch
                            )
                            allPagesCompleted = m3uRes.completedAllItems
                            if (m3uRes.itemCount == 0) fatalError = m3uRes.error ?: liveRes.error ?: movieRes.error ?: seriesRes.error ?: IptvError.EmptyResponse()
                        }
                    }
                } else {
                    val m3uRes = fetchM3uStreamingWithFallback(
                        playlistClient, fallbackPlaylistClient, summary.serverUrl, subscriptionId, ::insertBatch
                    )
                    allPagesCompleted = m3uRes.completedAllItems
                    if (m3uRes.itemCount == 0) fatalError = m3uRes.error ?: IptvError.EmptyResponse()
                    else if (m3uRes.error != null) partialError = m3uRes.error
                }
            }
        }

        val liveCount = mediaDao.countByType(MediaType.LIVE.name)
        val movieCount = mediaDao.countByType(MediaType.MOVIE.name)
        val seriesCount = mediaDao.countByType(MediaType.SERIES.name)
        // ALWAYS report ERROR honestly if fatalError happened — while preserving existing cached DB rows & counts!
        if (fatalError != null) {
            dao.update(
                entity.copy(
                    status = SubscriptionStatus.ERROR.name,
                    lastUpdatedEpochMs = System.currentTimeMillis(),
                    lastErrorCode = fatalError.code,
                    lastErrorMessage = fatalError.title,
                    lastErrorSuggestion = fatalError.suggestion,
                    liveCount = liveCount,
                    movieCount = movieCount,
                    seriesCount = seriesCount
                )
            )
            CatalogSyncResult(liveCount, movieCount, seriesCount, fatalError, completedAllPages = false)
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
            CatalogSyncResult(liveCount, movieCount, seriesCount, partialError, completedAllPages = allPagesCompleted && partialError == null)
        }
        } finally {
            // Catalog clients are single-sync resources; don't retain idle pools after sync.
            listOf(client, playlistClient, fallbackPlaylistClient).forEach { closeTransientClient(it) }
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
        try {
            XtreamClient(client).fetchSeriesInfo(
                subscriptionId = summary.id,
                rawServerUrl = summary.serverUrl,
                rawUsername = summary.username,
                rawPassword = summary.password,
                seriesId = seriesId,
                seriesTitle = seriesItem.title,
                fallbackPoster = seriesItem.logoUrl
            )
        } finally {
            closeTransientClient(client)
        }
    }

    /**
     * Best-effort cinematic metadata for a movie when the subscription is Xtream Codes.
     * Returns `(null, null)` for non-Xtream sources or non-movie URLs so callers can silently
     * fall back to the catalog metadata already stored in the local database.
     */
    suspend fun fetchMovieInfo(
        item: MediaItemUi,
        settings: UserSettings
    ): Pair<com.example.core.network.VodInfoResult?, IptvError?> = withContext(Dispatchers.IO) {
        val entity = dao.getById(item.subscriptionId)
            ?: return@withContext null to null
        val summary = entity.toSummary()
        if (summary.type != ProtocolType.XTREAM) return@withContext null to null
        val movieId = XtreamClient.extractMovieIdFromUrl(item.streamUrl) ?: return@withContext null to null
        val client = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = settings.effectiveDnsConfig
        )
        try {
            XtreamClient(client).fetchVodInfo(
                rawServerUrl = summary.serverUrl,
                rawUsername = summary.username,
                rawPassword = summary.password,
                vodId = movieId,
                fallbackTitle = item.title,
                fallbackYear = item.year
            )
        } finally {
            closeTransientClient(client)
        }
    }

    /**
     * Performs a tiny read-only player_api.php diagnostic check to explain HTTP 456/458/403
     * (active_cons, max_connections, status, expiry, allowed_output_formats) without touching saved data.
     */
    suspend fun diagnosePlaybackAccount(
        item: MediaItemUi,
        settings: UserSettings
    ): com.example.core.network.XtreamAccountDiagnostics? = withContext(Dispatchers.IO) {
        val fromStream = NisouHttpClient.extractXtreamAccountFromStreamUrl(item.streamUrl)
        val summary = dao.getById(item.subscriptionId)?.toSummary()
        val parsed = when {
            summary?.type == ProtocolType.XTREAM && summary.username.isNotBlank() ->
                com.example.core.network.ParsedXtreamUrl(summary.serverUrl, summary.username, summary.password)
            fromStream != null && !fromStream.username.isNullOrBlank() && !fromStream.password.isNullOrBlank() ->
                fromStream
            summary != null -> parseXtreamGetPhp(summary.serverUrl)
            else -> null
        } ?: return@withContext null

        val user = parsed.username?.takeIf { it.isNotBlank() } ?: return@withContext null
        val pass = parsed.password?.takeIf { it.isNotBlank() } ?: return@withContext null
        val client = NisouHttpClient.create(
            timeoutSeconds = minOf(settings.connectionTimeoutSec, 8),
            customDnsHost = settings.effectiveDnsConfig,
            forceHttp11 = true
        )
        try {
            runCatching {
                com.example.core.network.XtreamClient(client)
                    .fetchAccountDiagnostics(parsed.serverBaseUrl, user, pass)
                    .first
            }.getOrNull()
        } finally {
            closeTransientClient(client)
        }
    }

    /**
     * Resolves Stalker channels via create_link when applicable. Returns original URL for Xtream/M3U.
     */
    suspend fun resolvePlayableItem(
        item: MediaItemUi,
        settings: UserSettings
    ): MediaItemUi = withContext(Dispatchers.IO) {
        val summary = dao.getById(item.subscriptionId)?.toSummary() ?: return@withContext item
        if (summary.type != ProtocolType.STALKER) return@withContext item
        val client = NisouHttpClient.create(
            timeoutSeconds = minOf(settings.connectionTimeoutSec, 10),
            customDnsHost = settings.effectiveDnsConfig,
            forceHttp11 = true
        )
        try {
            try {
                val resolved = StalkerClient(client).resolvePlayableStream(
                    rawPortalUrl = summary.serverUrl,
                    rawMacAddress = summary.macAddress,
                    rawCmd = item.streamUrl,
                    mediaType = item.mediaType
                )
                if (resolved == null) item else item.copy(
                    streamUrl = resolved.url,
                    httpHeaders = item.httpHeaders + resolved.httpHeaders
                )
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (_: Throwable) {
                item
            }
        } finally {
            closeTransientClient(client)
        }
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
        if (isMerged(summary)) {
            val merged = mergeAllSubscriptionsIntoOne(makeActive = false)
            val count = when (targetType) {
                MediaType.MOVIE -> merged.movieCount
                MediaType.SERIES -> merged.seriesCount
                else -> merged.liveCount
            }
            return@withContext count to if (merged.sourceCount == 0) IptvError.EmptyResponse("No source subscriptions available to merge.") else null
        }
        val playlistReadTimeout = maxOf(settings.connectionTimeoutSec, 45).coerceIn(30, 90)
        val client = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = settings.effectiveDnsConfig,
            dnsBackendOverride = dnsBackendOverride,
            forceHttp11 = true
        )
        val playlistClient = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = settings.effectiveDnsConfig,
            dnsBackendOverride = dnsBackendOverride,
            readTimeoutSeconds = playlistReadTimeout,
            forceHttp11 = true,
            disableGzip = true
        )
        val fallbackPlaylistClient = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = settings.effectiveDnsConfig,
            dnsBackendOverride = dnsBackendOverride,
            readTimeoutSeconds = playlistReadTimeout,
            userAgentOverride = NisouHttpClient.PLAYER_FALLBACK_USER_AGENT,
            forceHttp11 = true,
            disableGzip = true
        )

        try {
        val mediaDao = dbManager.databaseFor(subscriptionId).mediaItemDao()
        suspend fun insertBatch(batch: List<MediaItemUi>) {
            if (batch.isNotEmpty()) mediaDao.upsertBatchPreservingUserData(batch.map { it.toEntity() })
        }
        val (emittedCount, error) = when (summary.type) {
            ProtocolType.XTREAM -> {
                val xtream = XtreamClient(playlistClient)
                val res = when (targetType) {
                    MediaType.MOVIE -> xtream.fetchVodStreamsStreaming(subscriptionId, summary.serverUrl, summary.username, summary.password, batchSize = 400, onBatch = ::insertBatch)
                    MediaType.SERIES -> xtream.fetchSeriesStreaming(subscriptionId, summary.serverUrl, summary.username, summary.password, batchSize = 400, onBatch = ::insertBatch)
                    else -> xtream.fetchLiveStreamsStreaming(subscriptionId, summary.serverUrl, summary.username, summary.password, batchSize = 400, onBatch = ::insertBatch)
                }
                res.itemCount to res.error
            }
            ProtocolType.STALKER -> {
                val stalker = StalkerClient(playlistClient)
                val res = when (targetType) {
                    MediaType.MOVIE -> stalker.fetchVodStreaming(subscriptionId, summary.serverUrl, summary.macAddress, batchSize = 400, onBatch = ::insertBatch)
                    MediaType.SERIES -> stalker.fetchSeriesStreaming(subscriptionId, summary.serverUrl, summary.macAddress, batchSize = 400, onBatch = ::insertBatch)
                    else -> stalker.fetchLiveChannelsStreaming(subscriptionId, summary.serverUrl, summary.macAddress, batchSize = 400, onBatch = ::insertBatch)
                }
                res.itemCount to res.error
            }
            ProtocolType.M3U, ProtocolType.M3U8 -> {
                val parsedXtream = parseXtreamGetPhp(summary.serverUrl)
                if (parsedXtream != null) {
                    val xtream = XtreamClient(playlistClient)
                    val apiRes = when (targetType) {
                        MediaType.MOVIE -> xtream.fetchVodStreamsStreaming(subscriptionId, parsedXtream.serverBaseUrl, parsedXtream.username!!, parsedXtream.password!!, batchSize = 400, onBatch = ::insertBatch)
                        MediaType.SERIES -> xtream.fetchSeriesStreaming(subscriptionId, parsedXtream.serverBaseUrl, parsedXtream.username!!, parsedXtream.password!!, batchSize = 400, onBatch = ::insertBatch)
                        else -> xtream.fetchLiveStreamsStreaming(subscriptionId, parsedXtream.serverBaseUrl, parsedXtream.username!!, parsedXtream.password!!, batchSize = 400, onBatch = ::insertBatch)
                    }
                    if (apiRes.itemCount > 0 || apiRes.error == null) apiRes.itemCount to apiRes.error
                    else {
                        val m3uRes = fetchM3uStreamingWithFallback(playlistClient, fallbackPlaylistClient, summary.serverUrl, subscriptionId, ::insertBatch)
                        m3uRes.itemCount to m3uRes.error
                    }
                } else {
                    val m3uRes = fetchM3uStreamingWithFallback(playlistClient, fallbackPlaylistClient, summary.serverUrl, subscriptionId, ::insertBatch)
                    m3uRes.itemCount to m3uRes.error
                }
            }
        }

        if (error != null && emittedCount == 0) {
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
        emittedCount to error
        } finally {
            listOf(client, playlistClient, fallbackPlaylistClient).forEach { closeTransientClient(it) }
        }
    }

    private fun parseXtreamGetPhp(rawUrl: String): com.example.core.network.ParsedXtreamUrl? {
        if (!rawUrl.contains("get.php", ignoreCase = true)) return null
        val parsed = NisouHttpClient.parseXtreamInput(rawUrl).getOrNull() ?: return null
        return if (!parsed.username.isNullOrBlank() && !parsed.password.isNullOrBlank()) parsed else null
    }

    private suspend fun verifyM3uSample(
        apiClient: okhttp3.OkHttpClient,
        playlistClient: okhttp3.OkHttpClient,
        fallbackPlaylistClient: okhttp3.OkHttpClient,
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
                        httpReachable = true,
                        authValid = true,
                        sampleStreamsVerified = sample.size,
                        summaryMessage = "Verified local playlist & ${sample.size} sample streams."
                    )
                }
            } catch (t: Throwable) {
                VerificationStepResult(error = IptvError.Unknown("Could not read local playlist: ${t.message}"))
            }
        }

        // Fast path: if user pasted an Xtream get.php link under M3U, try player_api.php on exact same host/scheme first
        // so large dynamic M3U generation never causes unnecessary SOCKET_TIMEOUT.
        val parsedXtream = parseXtreamGetPhp(url)
        if (parsedXtream != null) {
            val apiRes = XtreamClient(apiClient).verifyFast(
                parsedXtream.serverBaseUrl,
                parsedXtream.username!!,
                parsedXtream.password!!
            )
            if (apiRes.error == null) {
                return apiRes.copy(
                    summaryMessage = "${apiRes.summaryMessage} (Fast Xtream API path)"
                )
            }
            // Retry API once with player-compatible User-Agent + HTTP/1.1 on 512/502/503/504/403/406/timeout/reset
            if (IptvErrorMapper.shouldTryPlayerFallback(apiRes.error)) {
                kotlinx.coroutines.delay(IptvErrorMapper.retryDelayMs(apiRes.error, 0))
                val uaRetry = XtreamClient(fallbackPlaylistClient).verifyFast(
                    parsedXtream.serverBaseUrl,
                    parsedXtream.username,
                    parsedXtream.password
                )
                if (uaRetry.error == null) {
                    return uaRetry.copy(
                        summaryMessage = "${uaRetry.summaryMessage} (Player UA fallback)",
                        attemptsUsed = apiRes.attemptsUsed + uaRetry.attemptsUsed,
                        usedPlayerUserAgent = true
                    )
                }
            }
        }

        // Direct M3U / M3U8 sample probe with bounded smart retry + player UA fallback
        var primaryAttempts = 0
        var firstAttempt: VerificationStepResult? = null
        while (primaryAttempts < 2) {
            primaryAttempts++
            val attemptRes = executeM3uSampleRequest(playlistClient, url, subId)
            firstAttempt = attemptRes.copy(attemptsUsed = primaryAttempts)
            if (attemptRes.error == null) return firstAttempt
            // If error is eligible for player UA fallback, break and try fallback player UA immediately
            if (IptvErrorMapper.shouldTryPlayerFallback(attemptRes.error)) break
            if (!IptvErrorMapper.shouldRetry(attemptRes.error) || primaryAttempts >= 2) break
            kotlinx.coroutines.delay(IptvErrorMapper.retryDelayMs(attemptRes.error, primaryAttempts - 1))
        }

        val initial = firstAttempt ?: return VerificationStepResult(
            error = IptvError.Unknown("Playlist verification did not run."),
            failedStage = "Live"
        )
        val err = initial.error ?: return initial
        return if (IptvErrorMapper.shouldTryPlayerFallback(err)) {
            kotlinx.coroutines.delay(IptvErrorMapper.retryDelayMs(err, 0))
            val fallbackRes = executeM3uSampleRequest(fallbackPlaylistClient, url, subId)
            fallbackRes.copy(
                attemptsUsed = primaryAttempts + 1,
                usedPlayerUserAgent = true,
                summaryMessage = if (fallbackRes.error == null) {
                    "${fallbackRes.summaryMessage} (Player UA fallback)"
                } else fallbackRes.summaryMessage
            )
        } else {
            initial
        }
    }

    private fun executeM3uSampleRequest(
        client: okhttp3.OkHttpClient,
        url: String,
        subId: Long
    ): VerificationStepResult {
        val usesHttp = url.startsWith("http://", ignoreCase = true)
        val req = Request.Builder()
            .url(url)
            .header("Connection", "close")
            .get()
            .build()
        val call = client.newCall(req)
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val snippet = NisouHttpClient.extractErrorSnippet(resp)
                    val retryAfter = NisouHttpClient.parseRetryAfterSeconds(resp)
                    com.example.core.security.RedactedLogger.logHttpEvent("M3U_SAMPLE", url, resp.code, snippet)
                    return VerificationStepResult(
                        serverReachable = true,
                        httpReachable = true,
                        usesPlainHttp = usesHttp,
                        error = IptvErrorMapper.fromHttpCode(
                            code = resp.code,
                            serverSnippet = snippet,
                            retryAfterSec = retryAfter
                        ),
                        failedStage = if (resp.code == 401 || resp.code == 403 || resp.code == 511) "Auth" else "Live",
                        httpStatusCode = resp.code
                    )
                }
                com.example.core.security.RedactedLogger.logHttpEvent("M3U_SAMPLE", url, resp.code)
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                val stream = resp.body?.byteStream()
                    ?: return VerificationStepResult(
                        serverReachable = true,
                        httpReachable = true,
                        usesPlainHttp = usesHttp,
                        error = IptvError.EmptyResponse(),
                        failedStage = "Live",
                        httpStatusCode = resp.code
                    )
                val sample = InputStreamReader(stream, Charsets.UTF_8).use { reader ->
                    M3uParser.parse(reader, subscriptionId = subId, maxItems = 3)
                }
                // Cancel immediately after extracting 3 sample items so we never stall draining a huge playlist!
                runCatching { call.cancel() }
                if (sample.isEmpty()) {
                    val hint = if ("text/html" in contentType) {
                        "Server returned an HTML page instead of an M3U playlist (possible panel block, Cloudflare challenge, or login page)."
                    } else null
                    VerificationStepResult(
                        serverReachable = true,
                        httpReachable = true,
                        authValid = true,
                        usesPlainHttp = usesHttp,
                        error = IptvError.EmptyResponse(hint),
                        failedStage = "Live",
                        httpStatusCode = resp.code
                    )
                } else {
                    val protoNote = if (usesHttp) " (Unencrypted HTTP)" else " (HTTPS)"
                    VerificationStepResult(
                        serverReachable = true,
                        httpReachable = true,
                        authValid = true,
                        sampleStreamsVerified = sample.size,
                        usesPlainHttp = usesHttp,
                        summaryMessage = "Verified playlist reachability & ${sample.size} sample streams$protoNote.",
                        httpStatusCode = resp.code
                    )
                }
            }
        } catch (t: Throwable) {
            val err = IptvErrorMapper.fromThrowable(t)
            val reachable = err !is IptvError.DnsFailure &&
                err !is IptvError.ConnectionRefused &&
                err !is IptvError.ConnectTimeout &&
                err !is IptvError.ServerUnavailable
            VerificationStepResult(
                serverReachable = reachable,
                httpReachable = reachable,
                usesPlainHttp = usesHttp,
                error = err,
                failedStage = if (reachable) "Live" else "HTTP"
            )
        }
    }

    private data class M3uStreamResult(
        val itemCount: Int,
        val completedAllItems: Boolean,
        val error: IptvError? = null
    )

    private suspend fun fetchM3uStreamingWithFallback(
        playlistClient: okhttp3.OkHttpClient,
        fallbackPlaylistClient: okhttp3.OkHttpClient,
        rawUrl: String,
        subId: Long,
        onBatch: suspend (List<MediaItemUi>) -> Unit
    ): M3uStreamResult {
        val first = fetchM3uStreaming(playlistClient, rawUrl, subId, onBatch)
        if (first.itemCount > 0 || first.error == null) return first
        val err = first.error
        return if (IptvErrorMapper.shouldTryPlayerFallback(err)) {
            kotlinx.coroutines.delay(IptvErrorMapper.retryDelayMs(err, 0))
            fetchM3uStreaming(fallbackPlaylistClient, rawUrl, subId, onBatch)
        } else {
            first
        }
    }

    private suspend fun fetchM3uStreaming(
        client: okhttp3.OkHttpClient,
        rawUrl: String,
        subId: Long,
        onBatch: suspend (List<MediaItemUi>) -> Unit
    ): M3uStreamResult {
        val url = NisouHttpClient.validateUrl(rawUrl).getOrElse {
            return M3uStreamResult(0, false, IptvError.InvalidUrl(it.message ?: "Invalid playlist URL"))
        }
        if (url.startsWith("file://", ignoreCase = true)) {
            return try {
                val file = File(URI(url))
                if (!file.exists()) return M3uStreamResult(0, false, IptvError.NotFound("Local playlist file missing."))
                val count = InputStreamReader(FileInputStream(file), Charsets.UTF_8).use { reader ->
                    M3uParser.parseStreaming(reader, subscriptionId = subId, batchSize = 400, onBatch = onBatch)
                }
                if (count == 0) M3uStreamResult(0, true, IptvError.EmptyResponse())
                else M3uStreamResult(count, true, null)
            } catch (t: Throwable) {
                M3uStreamResult(0, false, IptvError.Unknown("Failed reading local playlist: ${t.message}"))
            }
        }

        val req = Request.Builder()
            .url(url)
            .header("Connection", "close")
            .get()
            .build()
        val call = client.newCall(req)
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val snippet = NisouHttpClient.extractErrorSnippet(resp)
                    val retryAfter = NisouHttpClient.parseRetryAfterSeconds(resp)
                    com.example.core.security.RedactedLogger.logHttpEvent("M3U_FULL", url, resp.code, snippet)
                    return M3uStreamResult(
                        0,
                        false,
                        IptvErrorMapper.fromHttpCode(
                            code = resp.code,
                            serverSnippet = snippet,
                            retryAfterSec = retryAfter
                        )
                    )
                }
                com.example.core.security.RedactedLogger.logHttpEvent("M3U_FULL", url, resp.code)
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                val stream = resp.body?.byteStream()
                    ?: return M3uStreamResult(0, false, IptvError.EmptyResponse())
                val count = InputStreamReader(stream, Charsets.UTF_8).use { reader ->
                    M3uParser.parseStreaming(reader, subscriptionId = subId, batchSize = 400, onBatch = onBatch)
                }
                if (count == 0) {
                    val hint = if ("text/html" in contentType) {
                        "Server returned an HTML page instead of an M3U playlist."
                    } else null
                    M3uStreamResult(0, true, IptvError.EmptyResponse(hint))
                } else {
                    M3uStreamResult(count, true, null)
                }
            }
        } catch (t: Throwable) {
            M3uStreamResult(0, false, IptvErrorMapper.fromThrowable(t))
        }
    }

    /**
     * Merges every non-merged subscription's isolated SQLite database into a single unified
     * subscription database without deleting or modifying any original subscription.
     * Streams in bounded batches (zero fixed cap) and deduplicates identical stream URLs while
     * preserving existing favorites and watch progress inside the merged subscription.
     */
    suspend fun mergeAllSubscriptionsIntoOne(
        makeActive: Boolean = true
    ): MergeSubscriptionsResult = withContext(Dispatchers.IO) {
        val allEntities = dao.getAllOnce()
        val sources = allEntities.filterNot { isMergedEntity(it) }
        if (sources.isEmpty()) {
            return@withContext MergeSubscriptionsResult(
                mergedSubId = 0L,
                sourceCount = 0,
                liveCount = 0,
                movieCount = 0,
                seriesCount = 0,
                skippedDuplicates = 0
            )
        }

        val existingMerged = allEntities.firstOrNull { isMergedEntity(it) }
        val now = System.currentTimeMillis()
        val sourceLabel = "Merged (${sources.size} sources)"
        val mergedId = if (existingMerged != null) {
            existingMerged.id
        } else {
            dao.insert(
                SubscriptionEntity(
                    name = MERGED_SUBSCRIPTION_NAME,
                    protocolType = ProtocolType.M3U8.name,
                    encryptedServerUrl = SubscriptionCrypto.encrypt(MERGED_SUBSCRIPTION_URI),
                    encryptedUsername = SubscriptionCrypto.encrypt(""),
                    encryptedPassword = SubscriptionCrypto.encrypt(""),
                    encryptedMac = SubscriptionCrypto.encrypt(""),
                    redactedHost = sourceLabel,
                    isActive = makeActive,
                    status = SubscriptionStatus.TESTING.name,
                    lastUpdatedEpochMs = now
                )
            )
        }

        val mergedDao = dbManager.databaseFor(mergedId).mediaItemDao()
        var totalScanned = 0

        for (source in sources) {
            val sourceDao = dbManager.databaseFor(source.id).mediaItemDao()
            var offset = 0
            while (true) {
                val batch = sourceDao.readBatch(limit = MERGE_BATCH_SIZE, offset = offset)
                if (batch.isEmpty()) break
                val remapped = batch.map { entity ->
                    val normalizedUrl = entity.streamUrl.trim()
                    val stableMergedId = M3uParser.stableId(
                        mergedId,
                        "${entity.mediaType}|$normalizedUrl"
                    )
                    entity.copy(id = stableMergedId, streamUrl = normalizedUrl, sourceSubscriptionId = source.id)
                }
                mergedDao.upsertBatchPreservingUserData(remapped)
                // Backfill older merged rows once; first source wins for duplicate URLs.
                remapped.forEach { item -> mergedDao.backfillSourceSubscriptionIfUnset(item.id, source.id) }
                totalScanned += batch.size
                offset += batch.size
            }
        }

        val liveCount = mergedDao.countByType(MediaType.LIVE.name)
        val movieCount = mergedDao.countByType(MediaType.MOVIE.name)
        val seriesCount = mergedDao.countByType(MediaType.SERIES.name)
        val totalUnique = liveCount + movieCount + seriesCount
        val skippedDuplicates = (totalScanned - totalUnique).coerceAtLeast(0)

        if (makeActive) {
            dao.deactivateAll()
        }
        val latestMerged = dao.getById(mergedId)
        if (latestMerged != null) {
            dao.update(
                latestMerged.copy(
                    name = MERGED_SUBSCRIPTION_NAME,
                    redactedHost = sourceLabel,
                    isActive = makeActive || latestMerged.isActive,
                    status = if (totalUnique > 0) SubscriptionStatus.CONNECTED.name else SubscriptionStatus.IDLE.name,
                    lastUpdatedEpochMs = System.currentTimeMillis(),
                    lastErrorCode = null,
                    lastErrorMessage = null,
                    lastErrorSuggestion = null,
                    liveCount = liveCount,
                    movieCount = movieCount,
                    seriesCount = seriesCount
                )
            )
        }

        MergeSubscriptionsResult(
            mergedSubId = mergedId,
            sourceCount = sources.size,
            liveCount = liveCount,
            movieCount = movieCount,
            seriesCount = seriesCount,
            skippedDuplicates = skippedDuplicates
        )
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

data class MergeSubscriptionsResult(
    val mergedSubId: Long,
    val sourceCount: Int,
    val liveCount: Int,
    val movieCount: Int,
    val seriesCount: Int,
    val skippedDuplicates: Int
)

data class CatalogSyncResult(
    val liveCount: Int,
    val movieCount: Int,
    val seriesCount: Int,
    val error: IptvError? = null,
    val completedAllPages: Boolean = true
)

fun MediaItemEntity.toUi(subscriptionId: Long): MediaItemUi = MediaItemUi(
    id = id,
    subscriptionId = sourceSubscriptionId.takeIf { it > 0L } ?: subscriptionId,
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
    lastWatchedMs = lastWatchedMs,
    sourceSubscriptionId = subscriptionId
)
