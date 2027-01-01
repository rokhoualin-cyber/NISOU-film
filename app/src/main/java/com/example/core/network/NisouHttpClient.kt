package com.example.core.network

import com.example.core.model.DnsCheckStatus
import com.example.core.model.DnsDiagnosticResult
import com.example.core.model.IptvError
import kotlinx.coroutines.delay
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLDecoder
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

data class ParsedXtreamUrl(
    val serverBaseUrl: String,
    val username: String? = null,
    val password: String? = null
)

/**
 * Pluggable DNS lookup interface enabling deterministic Mock DNS unit & network testing
 * without mutating production resolution or touching real IPTV providers.
 */
fun interface DnsLookupBackend {
    fun lookup(hostname: String): List<InetAddress>
}

/**
 * Shared strict-TLS OkHttpClient builder used across BOTH IPTV API clients (Xtream/Stalker/M3U)
 * AND Media3 ExoPlayer.
 *
 * - Never alters hostnames or domain names automatically.
 * - Never upgrades HTTP to HTTPS automatically.
 * - Never disables TLS verification or trusts all certificates.
 * - Supports System DNS AND real optional DoH (Cloudflare, Google, Quad9, or custom HTTPS DoH URL)
 *   for both IPv4 (A) and IPv6 (AAAA) with caching and graceful system DNS fallback.
 */
object NisouHttpClient {
    const val DEFAULT_USER_AGENT = "NISOU4K/1.0 (Android; SmartEntertainment)"
    const val PLAYER_FALLBACK_USER_AGENT = "VLC/3.0.20 LibVLC/3.0.20"
    const val PLAYER_ALT_USER_AGENT = "IPTVSmartersPlayer"
    const val PLAYER_TIVIMATE_USER_AGENT = "TiviMate/4.7.0"
    const val PLAYER_FFMPEG_USER_AGENT = "Lavf/60.3.100"

    private val dnsCache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()
    private const val DNS_CACHE_TTL_MS = 5 * 60 * 1000L

    private val dnsExecutor = Executors.newCachedThreadPool()

    private val bootstrapDohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    fun create(
        timeoutSeconds: Int = 12,
        customDnsHost: String = "",
        dnsBackendOverride: DnsLookupBackend? = null,
        readTimeoutSeconds: Int? = null,
        userAgentOverride: String? = null,
        forceHttp11: Boolean = false,
        disableGzip: Boolean = false,
        allowHttpToHttpsRedirect: Boolean = false
    ): OkHttpClient {
        val safeConnect = timeoutSeconds.coerceIn(5, 45).toLong()
        val safeRead = (readTimeoutSeconds ?: timeoutSeconds).coerceIn(5, 90).toLong()
        val ua = userAgentOverride?.takeIf { it.isNotBlank() } ?: DEFAULT_USER_AGENT
        val builder = OkHttpClient.Builder()
            .connectTimeout(safeConnect, TimeUnit.SECONDS)
            .readTimeout(safeRead, TimeUnit.SECONDS)
            .writeTimeout(safeConnect, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val reqBuilder = chain.request().newBuilder()
                    .header("User-Agent", ua)
                    .header("Accept", "*/*")
                if (disableGzip) {
                    reqBuilder.header("Accept-Encoding", "identity")
                }
                val initialReq = reqBuilder.build()
                var response = chain.proceed(initialReq)
                if (allowHttpToHttpsRedirect) {
                    var hops = 0
                    var currentReq = initialReq
                    while (hops < 3 && isRedirectCode(response.code)) {
                        val location = response.header("Location")?.trim() ?: break
                        val target = currentReq.url.resolve(location) ?: break
                        // Upgrade-only redirect: allow explicit server HTTP -> HTTPS load balancers,
                        // never allow HTTPS -> HTTP downgrade.
                        if (currentReq.url.scheme.equals("http", true) &&
                            target.scheme.equals("https", true)
                        ) {
                            response.close()
                            currentReq = currentReq.newBuilder().url(target).build()
                            response = chain.proceed(currentReq)
                            hops++
                        } else {
                            break
                        }
                    }
                }
                response
            }
        if (forceHttp11) {
            builder.protocols(listOf(okhttp3.Protocol.HTTP_1_1))
        }

        val dnsConfig = customDnsHost.trim()
        when {
            dnsBackendOverride != null -> {
                builder.dns(object : Dns {
                    override fun lookup(hostname: String): List<InetAddress> =
                        dnsBackendOverride.lookup(hostname)
                })
            }
            dnsConfig.isNotEmpty() -> {
                builder.dns(NisouDnsResolver(dnsConfig))
            }
            else -> {
                builder.dns(Dns.SYSTEM)
            }
        }
        return builder.build()
    }

    /**
     * Reads a small redacted plain-text snippet from a non-2xx HTTP response so the user sees
     * the real provider reason (never leaking credentials or huge HTML documents).
     */
    fun extractErrorSnippet(response: okhttp3.Response): String? {
        return runCatching {
            val raw = response.peekBody(1024L).string()
            if (raw.isBlank()) return@runCatching response.message.takeIf { it.isNotBlank() }
            val stripped = raw
                .replace(Regex("(?is)<script.*?>.*?</script>"), " ")
                .replace(Regex("(?is)<style.*?>.*?</style>"), " ")
                .replace(Regex("<[^>]+>"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            val safe = com.example.core.security.RedactedLogger.redactText(stripped)
            when {
                safe.isNotBlank() -> safe.take(160)
                response.message.isNotBlank() -> response.message
                else -> null
            }
        }.getOrNull()
    }

    fun parseRetryAfterSeconds(response: okhttp3.Response): Int? {
        val raw = response.header("Retry-After")?.trim() ?: return null
        return raw.toIntOrNull()?.coerceIn(1, 5)
    }

    private fun isRedirectCode(code: Int): Boolean =
        code == 301 || code == 302 || code == 303 || code == 307 || code == 308

    private val XTREAM_LIVE_URL_REGEX = Regex("""^(https?://[^/]+)/live/([^/]+)/([^/]+)/([^/?#]+?)(?:\.(m3u8|ts))?(\?.*)?$""", RegexOption.IGNORE_CASE)
    private val XTREAM_ROOT_LIVE_REGEX = Regex("""^(https?://[^/]+)/([^/]+)/([^/]+)/(\d+)(?:\.(m3u8|ts))?(\?.*)?$""", RegexOption.IGNORE_CASE)
    private val RESERVED_XTREAM_PREFIXES = setOf("live", "movie", "movies", "series", "timeshift", "play", "portal.php", "server", "stalker_portal", "get.php", "player_api.php", "xmltv.php")

    /**
     * Returns a temporary alternate container URL (.m3u8 <-> .ts) ONLY for Xtream live streams
     * when a provider rejects the primary container (e.g., HTTP 456/403/406). Never mutates saved data.
     */
    fun alternateXtreamLiveUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        val match = XTREAM_LIVE_URL_REGEX.matchEntire(trimmed) ?: return null
        val base = match.groupValues[1]
        val user = match.groupValues[2]
        val pass = match.groupValues[3]
        val id = match.groupValues[4]
        val ext = match.groupValues[5].lowercase()
        val query = match.groupValues[6]
        val altExt = if (ext == "ts") "m3u8" else "ts"
        return "$base/live/$user/$pass/$id.$altExt$query"
    }

    /**
     * Builds an ordered list of temporary playback URLs for Xtream-shaped live streams:
     * /live/user/pass/id.m3u8, /live/user/pass/id.ts, /user/pass/id.ts, /user/pass/id.
     * Non-Xtream URLs are returned untouched. Never mutates saved subscriptions or DB.
     */
    fun buildLiveStreamCandidates(
        rawUrl: String,
        preferredFormat: com.example.core.model.StreamFormatPreference = com.example.core.model.StreamFormatPreference.AUTO
    ): List<Pair<String, String>> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return emptyList()

        val liveMatch = XTREAM_LIVE_URL_REGEX.matchEntire(trimmed)
        val rootMatch = if (liveMatch == null) {
            XTREAM_ROOT_LIVE_REGEX.matchEntire(trimmed)?.takeIf {
                it.groupValues[2].lowercase() !in RESERVED_XTREAM_PREFIXES
            }
        } else null

        val m = liveMatch ?: rootMatch ?: return listOf(
            trimmed to if (trimmed.substringBefore('?').endsWith(".ts", true)) "TS" else "HLS"
        )

        val base = m.groupValues[1]
        val user = m.groupValues[2]
        val pass = m.groupValues[3]
        val id = m.groupValues[4]
        val query = m.groupValues[6]

        val liveHls = "$base/live/$user/$pass/$id.m3u8$query" to "HLS"
        val liveTs = "$base/live/$user/$pass/$id.ts$query" to "TS"
        val rootTs = "$base/$user/$pass/$id.ts$query" to "Root-TS"
        val rootRaw = "$base/$user/$pass/$id$query" to "Direct"
        val origTag = if (trimmed.substringBefore('?').endsWith(".ts", true)) "TS" else "HLS"

        val ordered = when (preferredFormat) {
            com.example.core.model.StreamFormatPreference.TS -> listOf(liveTs, rootTs, rootRaw, liveHls)
            com.example.core.model.StreamFormatPreference.HLS -> listOf(liveHls, liveTs, rootTs, rootRaw)
            com.example.core.model.StreamFormatPreference.AUTO -> if (origTag == "TS") {
                listOf(trimmed to origTag, liveHls, rootTs, rootRaw)
            } else {
                listOf(trimmed to origTag, liveTs, rootTs, rootRaw, liveHls)
            }
        }
        return ordered.distinctBy { it.first }
    }

    /**
     * Extracts Xtream server base + username + password from an active stream URL (or /live/, /movie/, /series/)
     * solely to run a read-only player_api.php diagnostic check on HTTP 456/458/403.
     */
    private fun decodeXtreamPathCredential(value: String): String =
        runCatching {
            // URLDecoder treats '+' as a space, but '+' is literal inside a URL path segment.
            URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
        }.getOrDefault(value)

    fun extractXtreamAccountFromStreamUrl(rawUrl: String): ParsedXtreamUrl? {
        val trimmed = rawUrl.trim()
        XTREAM_LIVE_URL_REGEX.matchEntire(trimmed)?.let { m ->
            return ParsedXtreamUrl(m.groupValues[1], decodeXtreamPathCredential(m.groupValues[2]), decodeXtreamPathCredential(m.groupValues[3]))
        }
        val vodOrSeries = Regex("""^(https?://[^/]+)/(?:movie|series)/([^/]+)/([^/]+)/[^/?#]+""", RegexOption.IGNORE_CASE)
            .find(trimmed)
        if (vodOrSeries != null) {
            return ParsedXtreamUrl(vodOrSeries.groupValues[1], decodeXtreamPathCredential(vodOrSeries.groupValues[2]), decodeXtreamPathCredential(vodOrSeries.groupValues[3]))
        }
        XTREAM_ROOT_LIVE_REGEX.matchEntire(trimmed)?.takeIf {
            it.groupValues[2].lowercase() !in RESERVED_XTREAM_PREFIXES
        }?.let { m ->
            return ParsedXtreamUrl(m.groupValues[1], decodeXtreamPathCredential(m.groupValues[2]), decodeXtreamPathCredential(m.groupValues[3]))
        }
        return null
    }

    /**
     * Returns a compact, safe diagnostic summary of non-sensitive HTTP response headers.
     * Never exposes Set-Cookie, Authorization, or query tokens.
     */
    fun redactHeadersSummary(headers: Map<String, List<String>>): String? =
        redactHeadersSummarySafe(headers)

    /**
     * Null-safe variant used by the ExoPlayer error path. Media3 exposes the raw header map of
     * [androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException] which contains the
     * HTTP status line under a `null` key (e.g. `null -> ["HTTP/1.1 200 OK"]`). Reading the map as
     * `Map<*, *>` guarantees the null key never reaches a non-null Kotlin `String` method.
     */
    fun redactHeadersSummarySafe(headers: Map<*, *>?): String? {
        if (headers.isNullOrEmpty()) return null
        val allowed = setOf("server", "content-type", "cf-ray", "x-cache", "retry-after", "x-powered-by")
        val parts = mutableListOf<String>()
        for ((rawKeyObj, rawValueObj) in headers) {
            val rawKey = rawKeyObj?.toString()?.trim().orEmpty()
            if (rawKey.isEmpty()) continue
            if (rawKey.lowercase(java.util.Locale.ROOT) !in allowed) continue
            val values = rawValueObj as? List<*> ?: continue
            val value = values.firstOrNull()?.toString()?.trim()?.take(48).orEmpty()
            if (value.isNotEmpty()) parts.add("$rawKey: $value")
            if (parts.size >= 4) break
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    /**
     * Resolves a human-readable label describing the active DNS resolver configuration.
     */
    fun resolverLabel(config: String): String {
        val trimmed = config.trim()
        if (trimmed.isEmpty()) return "System DNS"
        return when (trimmed.lowercase()) {
            "1.1.1.1", "1.0.0.1", "cloudflare", "cloudflare-dns.com" -> "Cloudflare DoH (1.1.1.1)"
            "8.8.8.8", "8.8.4.4", "google", "dns.google" -> "Google DoH (8.8.8.8)"
            "9.9.9.9", "quad9", "dns.quad9.net" -> "Quad9 DoH (9.9.9.9)"
            else -> if (trimmed.startsWith("https://", true)) "Custom DoH" else "Custom DNS ($trimmed)"
        }
    }

    /**
     * Runs a pre-flight DNS diagnostic probe on the exact hostname inside [rawUrl]
     * without changing the hostname or upgrading HTTP to HTTPS.
     * Separately reports IPv4 and IPv6 addresses, resolver used, latency, and exact status
     * (RESOLVED, UNRESOLVED, TIMEOUT, IP_LITERAL, LOCAL_FILE, INVALID_HOST).
     */
    fun diagnoseDns(
        rawUrl: String,
        customDnsHost: String = "",
        timeoutSeconds: Int = 8,
        backendOverride: DnsLookupBackend? = null,
        labelOverride: String? = null
    ): DnsDiagnosticResult {
        val label = labelOverride ?: resolverLabel(customDnsHost)
        val validUrl = validateUrl(rawUrl).getOrElse { err ->
            return DnsDiagnosticResult(
                hostname = "",
                status = DnsCheckStatus.INVALID_HOST,
                resolverLabel = label,
                detail = err.message ?: "Invalid server URL."
            )
        }
        if (validUrl.startsWith("file://", ignoreCase = true)) {
            return DnsDiagnosticResult(
                hostname = "Local File",
                status = DnsCheckStatus.LOCAL_FILE,
                resolverLabel = "Local Storage",
                detail = "Local playlist file does not require DNS."
            )
        }
        val hostname = extractHostname(validUrl)
        if (hostname.isNullOrBlank()) {
            return DnsDiagnosticResult(
                hostname = "",
                status = DnsCheckStatus.INVALID_HOST,
                resolverLabel = label,
                detail = "URL does not contain a valid hostname."
            )
        }
        if (isIpLiteral(hostname)) {
            val cleanIp = hostname.removeSurrounding("[", "]")
            val isV6 = ':' in cleanIp
            return DnsDiagnosticResult(
                hostname = hostname,
                status = DnsCheckStatus.IP_LITERAL,
                resolverLabel = "Direct IP",
                ipv4Addresses = if (!isV6) listOf(cleanIp) else emptyList(),
                ipv6Addresses = if (isV6) listOf(cleanIp) else emptyList(),
                detail = "Direct IP address — DNS lookup not required."
            )
        }

        val startMs = System.currentTimeMillis()
        val resolver: DnsLookupBackend = backendOverride ?: run {
            val dnsConfig = customDnsHost.trim()
            if (dnsConfig.isNotEmpty()) {
                val r = NisouDnsResolver(dnsConfig, fallbackToSystem = false)
                DnsLookupBackend { host -> r.lookup(host) }
            } else {
                DnsLookupBackend { host -> Dns.SYSTEM.lookup(host) }
            }
        }

        val safeTimeoutSec = timeoutSeconds.coerceIn(2, 20).toLong()
        var lastResult: DnsDiagnosticResult? = null
        val maxAttempts = 2
        for (attempt in 1..maxAttempts) {
            val result = try {
                val future = dnsExecutor.submit(Callable { resolver.lookup(hostname) })
                val addresses = future.get(safeTimeoutSec, TimeUnit.SECONDS)
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                val ipv4 = addresses.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }.distinct()
                val ipv6 = addresses.filterIsInstance<Inet6Address>().mapNotNull { it.hostAddress }.distinct()
                if (ipv4.isEmpty() && ipv6.isEmpty()) {
                    DnsDiagnosticResult(
                        hostname = hostname,
                        status = DnsCheckStatus.UNRESOLVED,
                        resolverLabel = label,
                        latencyMs = elapsed,
                        detail = "No IPv4 or IPv6 addresses returned for \"$hostname\"."
                    )
                } else {
                    val stack = buildList {
                        if (ipv4.isNotEmpty()) add("IPv4: ${ipv4.size}")
                        if (ipv6.isNotEmpty()) add("IPv6: ${ipv6.size}")
                    }.joinToString(" · ")
                    DnsDiagnosticResult(
                        hostname = hostname,
                        status = DnsCheckStatus.RESOLVED,
                        resolverLabel = label,
                        ipv4Addresses = ipv4,
                        ipv6Addresses = ipv6,
                        latencyMs = elapsed,
                        detail = "Resolved \"$hostname\" ($stack) in ${elapsed}ms."
                    )
                }
            } catch (_: TimeoutException) {
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                DnsDiagnosticResult(
                    hostname = hostname,
                    status = DnsCheckStatus.TIMEOUT,
                    resolverLabel = label,
                    latencyMs = elapsed,
                    detail = "DNS lookup timed out for \"$hostname\" after ${safeTimeoutSec}s."
                )
            } catch (t: Throwable) {
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                val root = t.cause ?: t
                when (root) {
                    is SocketTimeoutException -> DnsDiagnosticResult(
                        hostname = hostname,
                        status = DnsCheckStatus.TIMEOUT,
                        resolverLabel = label,
                        latencyMs = elapsed,
                        detail = "DNS lookup timed out for \"$hostname\"."
                    )
                    is UnknownHostException -> DnsDiagnosticResult(
                        hostname = hostname,
                        status = DnsCheckStatus.UNRESOLVED,
                        resolverLabel = label,
                        latencyMs = elapsed,
                        detail = root.message?.takeIf { it.isNotBlank() }
                            ?: "Unable to resolve host \"$hostname\": No address associated with hostname."
                    )
                    else -> DnsDiagnosticResult(
                        hostname = hostname,
                        status = DnsCheckStatus.UNRESOLVED,
                        resolverLabel = label,
                        latencyMs = elapsed,
                        detail = root.message ?: "DNS error for \"$hostname\"."
                    )
                }
            }
            lastResult = result
            // Only retry once on transient DNS timeout; never retry UNRESOLVED/NXDOMAIN repeatedly.
            if (result.status != DnsCheckStatus.TIMEOUT || attempt == maxAttempts) {
                return result
            }
            runCatching { Thread.sleep(250L) }
        }
        return lastResult ?: DnsDiagnosticResult(
            hostname = hostname,
            status = DnsCheckStatus.UNRESOLVED,
            resolverLabel = label,
            detail = "DNS lookup failed for \"$hostname\"."
        )
    }

    /**
     * Tests the primary configured DNS first; if it fails (UNRESOLVED or TIMEOUT), optionally
     * runs a second diagnostic using an alternate DoH resolver (default Cloudflare 1.1.1.1)
     * so users immediately know whether the issue is local ISP DNS or the domain itself.
     */
    fun diagnoseWithAlternateDoh(
        rawUrl: String,
        primaryDnsConfig: String,
        alternateDohConfig: String = "1.1.1.1",
        timeoutSeconds: Int = 8,
        primaryBackend: DnsLookupBackend? = null,
        alternateBackend: DnsLookupBackend? = null
    ): Pair<DnsDiagnosticResult, DnsDiagnosticResult?> {
        val primary = diagnoseDns(
            rawUrl = rawUrl,
            customDnsHost = primaryDnsConfig,
            timeoutSeconds = timeoutSeconds,
            backendOverride = primaryBackend
        )
        if (primary.isReachableByDns || primary.status == DnsCheckStatus.INVALID_HOST) {
            return primary to null
        }
        val altNorm = alternateDohConfig.trim()
        val primNorm = primaryDnsConfig.trim()
        if (altNorm.isEmpty() || altNorm.equals(primNorm, ignoreCase = true)) {
            return primary to null
        }
        val alternate = diagnoseDns(
            rawUrl = rawUrl,
            customDnsHost = altNorm,
            timeoutSeconds = timeoutSeconds,
            backendOverride = alternateBackend
        )
        return primary to alternate
    }

    fun extractHostname(rawUrl: String): String? {
        val normalized = normalizeUrl(rawUrl)
        if (normalized.isEmpty() || normalized.startsWith("file://", true)) return null
        return runCatching {
            URI(normalized).host?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    /**
     * Real optional DoH DNS resolver supporting IPv4 (A) + IPv6 (AAAA),
     * Cloudflare (1.1.1.1), Google (8.8.8.8 / dns.google), Quad9 (9.9.9.9), or custom DoH HTTPS URL.
     */
    private class NisouDnsResolver(
        private val config: String,
        private val fallbackToSystem: Boolean = true
    ) : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (isIpLiteral(hostname)) {
                return Dns.SYSTEM.lookup(hostname)
            }

            val cacheKey = "${config.lowercase()}|${hostname.lowercase()}"
            dnsCache[cacheKey]?.let { (ts, list) ->
                if (System.currentTimeMillis() - ts < DNS_CACHE_TTL_MS && list.isNotEmpty()) {
                    return list
                }
            }

            val dohEndpoint = resolveDohEndpoint(config)
            var sawNxDomain = false
            if (dohEndpoint != null) {
                val resolved = mutableListOf<InetAddress>()
                val aRes = queryDoh(dohEndpoint, hostname, "A")
                val aaaaRes = queryDoh(dohEndpoint, hostname, "AAAA")
                resolved += aRes.first
                resolved += aaaaRes.first
                sawNxDomain = aRes.second || aaaaRes.second
                if (resolved.isNotEmpty()) {
                    dnsCache[cacheKey] = System.currentTimeMillis() to resolved
                    return resolved
                }
            }

            if (!fallbackToSystem) {
                val msg = if (sawNxDomain) {
                    "Domain does not exist in global DNS (NXDOMAIN): \"$hostname\" via ${resolverLabel(config)}."
                } else {
                    "Unable to resolve host \"$hostname\" via ${resolverLabel(config)}."
                }
                throw UnknownHostException(msg)
            }

            return try {
                val sys = Dns.SYSTEM.lookup(hostname)
                if (sys.isNotEmpty()) {
                    dnsCache[cacheKey] = System.currentTimeMillis() to sys
                }
                sys
            } catch (_: UnknownHostException) {
                val msg = if (sawNxDomain) {
                    "Domain does not exist in global DNS (NXDOMAIN): \"$hostname\" via ${resolverLabel(config)} or System DNS."
                } else {
                    "Unable to resolve host \"$hostname\" via ${resolverLabel(config)} or System DNS."
                }
                throw UnknownHostException(msg)
            }
        }

        private fun resolveDohEndpoint(value: String): String? = when (value.lowercase()) {
            "1.1.1.1", "1.0.0.1", "cloudflare", "cloudflare-dns.com" ->
                "https://cloudflare-dns.com/dns-query"
            "8.8.8.8", "8.8.4.4", "google", "dns.google" ->
                "https://dns.google/resolve"
            "9.9.9.9", "quad9", "dns.quad9.net" ->
                "https://dns.quad9.net:5053/dns-query"
            else -> if (value.startsWith("https://", true)) value.trimEnd('/') else null
        }

        private fun queryDoh(endpoint: String, hostname: String, type: String): Pair<List<InetAddress>, Boolean> {
            return runCatching {
                val encodedName = URLEncoder.encode(hostname, "UTF-8")
                val sep = if ('?' in endpoint) "&" else "?"
                val url = "$endpoint${sep}name=$encodedName&type=$type"
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/dns-json")
                    .get()
                    .build()
                bootstrapDohClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return emptyList<InetAddress>() to false
                    val body = resp.body?.string() ?: return emptyList<InetAddress>() to false
                    val root = JSONObject(body)
                    val dnsStatus = root.optInt("Status", 0)
                    val answers = root.optJSONArray("Answer") ?: return emptyList<InetAddress>() to (dnsStatus == 3)
                    val out = mutableListOf<InetAddress>()
                    val expectedType = if (type == "A") 1 else 28
                    for (i in 0 until answers.length()) {
                        val obj = answers.optJSONObject(i) ?: continue
                        if (obj.optInt("type") == expectedType) {
                            val ip = obj.optString("data").trim()
                            if (ip.isNotEmpty()) {
                                runCatching { InetAddress.getByName(ip) }.getOrNull()?.let(out::add)
                            }
                        }
                    }
                    out to (dnsStatus == 3 && out.isEmpty())
                }
            }.getOrDefault(emptyList<InetAddress>() to false)
        }
    }

    private fun isIpLiteral(host: String): Boolean {
        val h = host.trim().removeSurrounding("[", "]")
        return h.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) || ':' in h
    }

    fun clearDnsCache() {
        dnsCache.clear()
    }

    /**
     * Cleans invisible whitespace/control characters and normalizes HTTP/HTTPS/file URLs WITHOUT
     * ever upgrading HTTP to HTTPS or altering the domain name.
     */
    fun normalizeUrl(raw: String): String {
        var s = raw
            .replace(Regex("[\u200B-\u200F\u202A-\u202E\uFEFF\\r\\n\\t]"), "")
            .trim()
        if (s.isEmpty()) return ""
        if (s.startsWith("file:/", ignoreCase = true)) {
            val rest = s.substring(5).trimStart('/')
            return "file:///$rest"
        }
        if (!s.contains("://")) {
            s = "http://$s"
        }
        return if ('?' in s) s else s.trimEnd('/')
    }

    fun validateUrl(raw: String): Result<String> {
        val normalized = normalizeUrl(raw)
        if (normalized.isEmpty()) {
            return Result.failure(IllegalArgumentException("Server URL is empty."))
        }
        if (normalized.startsWith("file://", true)) {
            val path = normalized.removePrefix("file://")
            return if (path.isBlank() || path == "/") {
                Result.failure(IllegalArgumentException("Local file path is empty."))
            } else {
                Result.success(normalized)
            }
        }
        return try {
            val uri = URI(normalized)
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") {
                return Result.failure(IllegalArgumentException("Unsupported scheme '$scheme://'. Use http:// or https://."))
            }
            val host = uri.host
            if (host.isNullOrBlank()) {
                return Result.failure(IllegalArgumentException("URL is missing a valid hostname or IP address."))
            }
            Result.success(normalized)
        } catch (_: Throwable) {
            Result.failure(IllegalArgumentException("Invalid URL syntax. Example: http://panel.example.com:8080"))
        }
    }

    /**
     * Extracts clean Xtream server base URL + optional username/password if the user pastes
     * a full get.php / player_api.php link.
     */
    fun parseXtreamInput(raw: String): Result<ParsedXtreamUrl> {
        val valid = validateUrl(raw).getOrElse { return Result.failure(it) }
        return try {
            val uri = URI(valid)
            val portPart = if (uri.port > 0) ":${uri.port}" else ""
            val hostPart = if (uri.host.contains(':') && !uri.host.startsWith("[")) "[${uri.host}]" else uri.host
            val base = "${uri.scheme}://$hostPart$portPart"
            val queryParams = uri.rawQuery?.split("&")?.mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null
                else pair.substring(0, idx).lowercase() to java.net.URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            }?.toMap().orEmpty()
            Result.success(
                ParsedXtreamUrl(
                    serverBaseUrl = base,
                    username = queryParams["username"]?.takeIf { it.isNotBlank() },
                    password = queryParams["password"]?.takeIf { it.isNotBlank() }
                )
            )
        } catch (_: Throwable) {
            Result.failure(IllegalArgumentException("Could not parse Xtream server URL."))
        }
    }

    /**
     * Accepts MAC addresses with any common separator (: - space .) or none,
     * validates 12 hex digits, and formats cleanly as AA:BB:CC:DD:EE:FF.
     */
    fun normalizeMacAddress(raw: String): String? {
        val hexOnly = raw.trim().uppercase().replace(Regex("[^0-9A-F]"), "")
        if (hexOnly.length != 12) return null
        return hexOnly.chunked(2).joinToString(":")
    }

    /**
     * Bounded retry helper with exponential backoff. Never retries DNS, Auth, 404, 884 WAF,
     * Connection Refused, TLS, or Invalid URL/MAC errors.
     */
    suspend fun <T> withBoundedRetry(
        maxRetries: Int = 2,
        initialDelayMs: Long = 700L,
        onAttempt: ((Int) -> Unit)? = null,
        block: suspend () -> Pair<T?, IptvError?>
    ): Pair<T?, IptvError?> {
        var attempt = 0
        var lastError: IptvError? = null
        while (attempt <= maxRetries) {
            onAttempt?.invoke(attempt + 1)
            val (result, error) = block()
            if (error == null) return result to null
            lastError = error
            if (!IptvErrorMapper.shouldRetry(error) || attempt == maxRetries) {
                return null to error
            }
            delay(IptvErrorMapper.retryDelayMs(error, attempt, initialDelayMs))
            attempt++
        }
        return null to (lastError ?: IptvError.Unknown("Request failed after retries"))
    }
}
