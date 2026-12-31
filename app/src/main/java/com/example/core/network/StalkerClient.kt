package com.example.core.network

import com.example.core.model.IptvError
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import com.example.core.model.VerificationStepResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Stalker Portal / MAG Middleware client supporting flexible MAC normalization,
 * multiple portal API endpoint layouts (/server/load.php, /stalker_portal/server/load.php, /portal.php),
 * handshake token acquisition, get_profile validation, and 2-3 channel fast verification.
 */
class StalkerClient(private val httpClient: OkHttpClient) {

    suspend fun verifyFast(
        rawPortalUrl: String,
        rawMacAddress: String
    ): VerificationStepResult = withContext(Dispatchers.IO) {
        val base = NisouHttpClient.validateUrl(rawPortalUrl).getOrElse {
            return@withContext VerificationStepResult(
                error = IptvError.InvalidUrl(it.message ?: "Invalid Stalker portal URL")
            )
        }
        val usesHttp = base.startsWith("http://", ignoreCase = true)
        val cleanMac = NisouHttpClient.normalizeMacAddress(rawMacAddress)
            ?: return@withContext VerificationStepResult(
                usesPlainHttp = usesHttp,
                error = IptvError.InvalidMac("Invalid MAC format. Use 12 hex digits like 00:1A:79:AA:BB:CC.")
            )

        val candidates = candidateEndpoints(base)
        var resolvedEndpoint: String? = null
        var token: String? = null
        var lastError: IptvError? = null

        for (endpoint in candidates) {
            val (tok, err) = handshake(endpoint, cleanMac)
            if (!tok.isNullOrBlank() && err == null) {
                resolvedEndpoint = endpoint
                token = tok
                break
            }
            lastError = err
            // Stop scanning candidate paths if server itself is unreachable or blocked auth
            if (err is IptvError.DnsFailure || err is IptvError.ConnectionRefused ||
                err is IptvError.ConnectTimeout || err is IptvError.TlsError || err is IptvError.WafBlocked
            ) {
                break
            }
        }

        if (resolvedEndpoint == null || token.isNullOrBlank()) {
            val err = lastError ?: IptvError.StalkerTokenFailure()
            val reachable = err !is IptvError.DnsFailure && err !is IptvError.ConnectionRefused &&
                err !is IptvError.ServerUnavailable && err !is IptvError.ConnectTimeout
            return@withContext VerificationStepResult(
                serverReachable = reachable,
                httpReachable = reachable,
                usesPlainHttp = usesHttp,
                error = err,
                failedStage = if (reachable) "Auth" else "HTTP",
                httpStatusCode = err.httpStatusCode
            )
        }

        // Step 2: Check portal profile to confirm MAC authorization
        val profileUrl = "$resolvedEndpoint?type=stb&action=get_profile&JsHttpRequest=1-xml"
        val (profileBody, profileErr) = executeStalkerGet(profileUrl, cleanMac, token)
        if (profileErr is IptvError.Unauthorized || profileErr is IptvError.Forbidden) {
            return@withContext VerificationStepResult(
                serverReachable = true,
                httpReachable = true,
                authValid = false,
                usesPlainHttp = usesHttp,
                error = profileErr,
                failedStage = "Auth",
                httpStatusCode = profileErr.httpStatusCode
            )
        }
        val profileBlocked = profileBody?.contains("\"blocked\":1", true) == true
        if (profileBlocked) {
            return@withContext VerificationStepResult(
                serverReachable = true,
                httpReachable = true,
                authValid = false,
                usesPlainHttp = usesHttp,
                error = IptvError.SessionExpired(),
                failedStage = "Auth"
            )
        }

        kotlinx.coroutines.delay(250L)

        // Step 3: Probe tiny live sample (max 3 channels)
        val (items, listErr) = fetchChannelsInternal(-1L, resolvedEndpoint, cleanMac, token, maxItems = 3)
        if (listErr != null) {
            return@withContext VerificationStepResult(
                serverReachable = true,
                httpReachable = true,
                authValid = true,
                usesPlainHttp = usesHttp,
                error = listErr,
                failedStage = "Live",
                httpStatusCode = listErr.httpStatusCode
            )
        }
        if (items.isEmpty()) {
            return@withContext VerificationStepResult(
                serverReachable = true,
                httpReachable = true,
                authValid = true,
                usesPlainHttp = usesHttp,
                error = IptvError.EmptyResponse("Portal connected, but returned 0 channels."),
                failedStage = "Live"
            )
        }

        val protoNote = if (usesHttp) " (Unencrypted HTTP)" else " (HTTPS)"
        VerificationStepResult(
            serverReachable = true,
            httpReachable = true,
            authValid = true,
            sampleStreamsVerified = items.size,
            usesPlainHttp = usesHttp,
            summaryMessage = "Stalker handshake, MAG profile & ${items.size} sample channels verified$protoNote.",
            httpStatusCode = 200
        )
    }

    suspend fun fetchLiveChannels(
        subscriptionId: Long,
        rawPortalUrl: String,
        rawMacAddress: String,
        maxItems: Int = 1000
    ): Pair<List<MediaItemUi>, IptvError?> = withContext(Dispatchers.IO) {
        val base = NisouHttpClient.validateUrl(rawPortalUrl).getOrElse {
            return@withContext emptyList<MediaItemUi>() to IptvError.InvalidUrl(it.message ?: "Invalid URL")
        }
        val cleanMac = NisouHttpClient.normalizeMacAddress(rawMacAddress)
            ?: return@withContext emptyList<MediaItemUi>() to IptvError.InvalidMac()

        var resolvedEndpoint: String? = null
        var token: String? = null
        var lastError: IptvError? = null

        for (endpoint in candidateEndpoints(base)) {
            val (tok, err) = handshake(endpoint, cleanMac)
            if (!tok.isNullOrBlank() && err == null) {
                resolvedEndpoint = endpoint
                token = tok
                break
            }
            lastError = err
            if (err is IptvError.DnsFailure || err is IptvError.ConnectionRefused ||
                err is IptvError.ConnectTimeout || err is IptvError.TlsError || err is IptvError.WafBlocked
            ) {
                break
            }
        }
        if (resolvedEndpoint == null || token.isNullOrBlank()) {
            return@withContext emptyList<MediaItemUi>() to (lastError ?: IptvError.StalkerTokenFailure())
        }
        val first = fetchChannelsInternal(subscriptionId, resolvedEndpoint, cleanMac, token, maxItems)
        if (first.second is IptvError.StalkerTokenFailure) {
            val (refreshedToken, refreshErr) = handshake(resolvedEndpoint, cleanMac)
            if (!refreshedToken.isNullOrBlank() && refreshErr == null) {
                return@withContext fetchChannelsInternal(subscriptionId, resolvedEndpoint, cleanMac, refreshedToken, maxItems)
            }
        }
        first
    }

    /**
     * Resolves a Stalker channel command via type=itv&action=create_link to obtain a fresh
     * tokenized stream URL (required by many Ministra/Stalker panels that return HTTP 456/403 on raw cmd).
     */
    suspend fun resolvePlayableStreamUrl(
        rawPortalUrl: String,
        rawMacAddress: String,
        rawCmd: String
    ): String? = withContext(Dispatchers.IO) {
        val base = NisouHttpClient.validateUrl(rawPortalUrl).getOrNull() ?: return@withContext null
        val cleanMac = NisouHttpClient.normalizeMacAddress(rawMacAddress) ?: return@withContext null
        var resolvedEndpoint: String? = null
        var token: String? = null
        for (endpoint in candidateEndpoints(base)) {
            val (tok, err) = handshake(endpoint, cleanMac)
            if (!tok.isNullOrBlank() && err == null) {
                resolvedEndpoint = endpoint
                token = tok
                break
            }
            if (err is IptvError.DnsFailure || err is IptvError.ConnectionRefused ||
                err is IptvError.ConnectTimeout || err is IptvError.TlsError || err is IptvError.WafBlocked
            ) {
                break
            }
        }
        val endpoint = resolvedEndpoint ?: return@withContext null
        val tok = token ?: return@withContext null
        val encodedCmd = URLEncoder.encode(rawCmd.trim(), "UTF-8")
        val url = "$endpoint?type=itv&action=create_link&cmd=$encodedCmd&series=&forced_storage=undefined&disable_ad=0&download=0&JsHttpRequest=1-xml"
        var (body, err) = executeStalkerGet(url, cleanMac, tok)
        if (err is IptvError.StalkerTokenFailure) {
            val (refreshedToken, refreshErr) = handshake(endpoint, cleanMac)
            if (!refreshedToken.isNullOrBlank() && refreshErr == null) {
                val retry = executeStalkerGet(url, cleanMac, refreshedToken)
                body = retry.first
                err = retry.second
            }
        }
        if (err != null || body.isNullOrBlank()) return@withContext null
        val cmd = runCatching {
            JSONObject(body).optJSONObject("js")?.optString("cmd")
        }.getOrNull()?.replace(Regex("^ffrt\\s+|^ffmpeg\\s+"), "")?.trim()
        cmd?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }

    private fun candidateEndpoints(base: String): List<String> {
        val clean = base.trimEnd('/')
        return when {
            clean.endsWith("load.php", true) || clean.endsWith("portal.php", true) -> listOf(clean)
            clean.endsWith("/c", true) -> {
                val root = clean.removeSuffix("/c")
                listOf(
                    "$root/server/load.php",
                    "$root/stalker_portal/server/load.php",
                    "$root/portal.php"
                )
            }
            else -> listOf(
                "$clean/server/load.php",
                "$clean/stalker_portal/server/load.php",
                "$clean/c/server/load.php",
                "$clean/portal.php"
            )
        }
    }

    private suspend fun handshake(endpoint: String, mac: String): Pair<String?, IptvError?> {
        val url = "$endpoint?type=stb&action=handshake&token=&JsHttpRequest=1-xml"
        val (body, err) = NisouHttpClient.withBoundedRetry(maxRetries = 1) {
            executeStalkerGet(url, mac, token = null)
        }
        if (err != null) return null to err
        val token = runCatching {
            JSONObject(body.orEmpty()).optJSONObject("js")?.optString("token")
        }.getOrNull()
        return if (token.isNullOrBlank()) {
            null to IptvError.StalkerTokenFailure("Portal did not return a valid Stalker token.")
        } else {
            token to null
        }
    }

    private suspend fun fetchChannelsInternal(
        subscriptionId: Long,
        endpoint: String,
        mac: String,
        token: String,
        maxItems: Int
    ): Pair<List<MediaItemUi>, IptvError?> {
        val url = "$endpoint?type=itv&action=get_all_channels&JsHttpRequest=1-xml"
        val (body, err) = NisouHttpClient.withBoundedRetry(maxRetries = 1) {
            executeStalkerGet(url, mac, token)
        }
        if (err != null) return emptyList<MediaItemUi>() to err
        val dataArray = runCatching {
            JSONObject(body.orEmpty()).optJSONObject("js")?.optJSONArray("data")
        }.getOrNull() ?: return emptyList<MediaItemUi>() to IptvError.EmptyResponse()

        val result = mutableListOf<MediaItemUi>()
        val count = minOf(dataArray.length(), maxItems)
        for (i in 0 until count) {
            val obj = dataArray.optJSONObject(i) ?: continue
            val name = obj.optString("name").trim()
            val cmd = obj.optString("cmd").replace(Regex("^ffrt\\s+|^ffmpeg\\s+"), "").trim()
            if (name.isEmpty() || cmd.isEmpty()) continue
            val logo = obj.optString("logo")
            val id = obj.optString("id").ifBlank { "$i" }
            val section = M3uParser.inferSectionTag("STALKER", name, MediaType.LIVE)
            val lang = M3uParser.inferLanguageTag("STALKER", name)
            result.add(
                MediaItemUi(
                    id = M3uParser.stableId(subscriptionId, "STALKER_$id"),
                    subscriptionId = subscriptionId,
                    title = name,
                    streamUrl = cmd,
                    logoUrl = logo,
                    category = section,
                    sectionTag = section,
                    languageTag = lang,
                    mediaType = MediaType.LIVE
                )
            )
        }
        return result to null
    }

    private fun executeStalkerGet(
        url: String,
        mac: String,
        token: String?
    ): Pair<String?, IptvError?> {
        return try {
            val encodedMac = URLEncoder.encode(mac, "UTF-8")
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Cookie", "mac=$encodedMac; stb_lang=en; timezone=UTC")
                .header("X-User-Agent", "Model: MAG250; Link: WiFi")
                .header("Connection", "close")
            if (!token.isNullOrBlank()) {
                reqBuilder.header("Authorization", "Bearer $token")
            }
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                when {
                    resp.code == 401 -> {
                        com.example.core.security.RedactedLogger.logHttpEvent("STALKER", url, resp.code, "Unauthorized MAC/token")
                        null to IptvError.StalkerTokenFailure("Invalid Stalker token or unauthorized MAC (HTTP 401).")
                    }
                    !resp.isSuccessful -> {
                        val snippet = NisouHttpClient.extractErrorSnippet(resp)
                        val retryAfter = NisouHttpClient.parseRetryAfterSeconds(resp)
                        com.example.core.security.RedactedLogger.logHttpEvent("STALKER", url, resp.code, snippet)
                        null to IptvErrorMapper.fromHttpCode(
                            code = resp.code,
                            serverSnippet = snippet,
                            retryAfterSec = retryAfter
                        )
                    }
                    else -> {
                        com.example.core.security.RedactedLogger.logHttpEvent("STALKER", url, resp.code)
                        val txt = resp.body?.string()
                        if (txt.isNullOrBlank()) null to IptvError.EmptyResponse()
                        else txt to null
                    }
                }
            }
        } catch (t: Throwable) {
            null to IptvErrorMapper.fromThrowable(t)
        }
    }
}
