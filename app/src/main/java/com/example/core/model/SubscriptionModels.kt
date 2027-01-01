package com.example.core.model

enum class ProtocolType(val label: String) {
    XTREAM("Xtream Codes"),
    M3U("M3U"),
    M3U8("M3U8"),
    STALKER("Stalker / MAG")
}

enum class SubscriptionStatus {
    IDLE,
    TESTING,
    CONNECTED,
    ERROR
}

sealed class IptvError(
    val code: String,
    val title: String,
    val suggestion: String,
    val retryAfterSec: Int? = null,
    val httpStatusCode: Int? = null
) {
    class Unauthorized(detail: String? = null, statusCode: Int = 401) : IptvError(
        "HTTP_$statusCode",
        detail ?: "Authentication failed (HTTP $statusCode).",
        "Verify your username and password with your IPTV provider.",
        httpStatusCode = statusCode
    )
    class Forbidden(detail: String? = null) : IptvError(
        "HTTP_403",
        detail ?: "Access forbidden by server (HTTP 403).",
        "Your account may be expired, IP-restricted, or rejecting the request headers."
    )
    class NotFound(detail: String? = null) : IptvError(
        "HTTP_404",
        detail ?: "Endpoint or playlist not found (HTTP 404).",
        "Check the server URL, port, and playlist path."
    )
    class NotAcceptable(detail: String? = null) : IptvError(
        "HTTP_406",
        detail ?: "Request rejected by panel filter (HTTP 406).",
        "The server rejected the client headers or User-Agent."
    )
    class RateLimited(detail: String? = null, retryAfterSec: Int? = null) : IptvError(
        "HTTP_429",
        detail ?: "Too many requests (HTTP 429).",
        "Wait 30–60 seconds before testing or refreshing again.",
        retryAfterSec = retryAfterSec
    )
    class StreamRejected456(detail: String? = null, statusCode: Int = 456) : IptvError(
        "HTTP_$statusCode",
        detail ?: "Stream rejected by IPTV panel (HTTP $statusCode).",
        "Common when the account hit max simultaneous connections, the session/IP is locked, or the panel rejected the player User-Agent/stream format. Close other active screens, wait a moment, and retry.",
        httpStatusCode = statusCode
    )
    class ProviderBlockedOrRateLimited512(
        detail: String? = null,
        retryAfterSec: Int? = null
    ) : IptvError(
        "HTTP_512",
        detail ?: "Panel throttled or rejected the request (HTTP 512).",
        "Common on IPTV panels when too many requests arrive quickly, the account reached max connections, or the User-Agent/IP is blocked. Wait 30–60s and retry, check active devices, or try another network/DNS.",
        retryAfterSec = retryAfterSec
    )
    class BadGateway502(detail: String? = null) : IptvError(
        "HTTP_502",
        detail ?: "Bad Gateway (HTTP 502): upstream IPTV server returned an invalid response.",
        "The proxy/CDN is reachable, but the provider panel behind it is down or restarting. Retry shortly."
    )
    class ServiceUnavailable503(
        detail: String? = null,
        retryAfterSec: Int? = null
    ) : IptvError(
        "HTTP_503",
        detail ?: "Service Unavailable (HTTP 503): IPTV panel is overloaded or in maintenance.",
        "Wait briefly and retry. If it persists, the provider server is temporarily unavailable.",
        retryAfterSec = retryAfterSec
    )
    class GatewayTimeout504(detail: String? = null) : IptvError(
        "HTTP_504",
        detail ?: "Gateway Timeout (HTTP 504): upstream IPTV panel took too long to respond.",
        "The playlist/API response stalled behind the server proxy. Try increasing timeout in Settings or retry shortly."
    )
    class CloudflareOriginError(statusCode: Int, detail: String? = null) : IptvError(
        "HTTP_$statusCode",
        detail ?: "Proxy/Cloudflare origin error (HTTP $statusCode).",
        "The domain resolved through its proxy, but the origin IPTV panel failed to respond."
    )
    class ServerError(statusCode: Int, detail: String? = null) : IptvError(
        "HTTP_$statusCode",
        detail ?: "Provider server error (HTTP $statusCode).",
        "The IPTV server returned an internal error. Try again later or contact your provider."
    )
    class WafBlocked(detail: String? = null, statusCode: Int = 884) : IptvError(
        "HTTP_$statusCode",
        detail ?: "Blocked by WAF / Proxy firewall (HTTP $statusCode).",
        "The host firewall rejected the request. Check credentials, playlist path, or try another network/DNS.",
        httpStatusCode = statusCode
    )
    class ConnectionReset : IptvError(
        "ECONNRESET",
        "Connection was reset by the server (ECONNRESET).",
        "The server or network closed the connection mid-stream. Retry shortly."
    )
    class ConnectionRefused : IptvError(
        "ECONNREFUSED",
        "Connection refused by server port.",
        "The server rejected the TCP port. Double-check the port number and protocol (HTTP vs HTTPS)."
    )
    class ConnectTimeout : IptvError(
        "CONNECT_TIMEOUT",
        "Connection timeout while reaching server.",
        "The host did not respond in time. Verify port/firewall or increase timeout in Settings."
    )
    class SocketTimeout : IptvError(
        "SOCKET_TIMEOUT",
        "Socket read timeout waiting for server data.",
        "The server accepted the connection but stalled sending data. Increase timeout in Settings."
    )
    class Timeout : IptvError(
        "TIMEOUT",
        "Connection timed out.",
        "Increase the timeout in Settings > DNS & Network or verify your network speed."
    )
    class DnsFailure(detail: String? = null) : IptvError(
        "DNS_ERROR",
        detail ?: "Domain DNS failure (UnknownHostException).",
        "Could not resolve hostname. This does NOT mean your subscription expired — verify spelling or set an optional DoH DNS server in Settings."
    )
    class TlsError(detail: String? = null) : IptvError(
        "TLS_ERROR",
        detail ?: "TLS / SSL certificate handshake failed.",
        "HTTPS certificate could not be verified. NISOU4K never disables TLS; check if your provider supports HTTP or fix its SSL certificate."
    )
    class ServerUnavailable(detail: String? = null) : IptvError(
        "UNAVAILABLE",
        detail ?: "Server unreachable or offline.",
        "Confirm your internet connection and verify the server address is online."
    )
    class EmptyResponse(detail: String? = null) : IptvError(
        "EMPTY_PLAYLIST",
        detail ?: "Server returned an empty playlist or response.",
        "No live channels, movies, or series were found. Check if the account has active bouquets."
    )
    class StalkerTokenFailure(detail: String? = null, statusCode: Int? = null) : IptvError(
        "STALKER_TOKEN",
        detail ?: "Invalid Stalker token or handshake failed.",
        "Verify the portal URL (/c or /server/load.php) and ensure your MAC address is registered.",
        httpStatusCode = statusCode
    )
    class SessionExpired : IptvError(
        "SESSION_EXPIRED",
        "Subscription session expired or invalid.",
        "Your account status reports expired or banned. Renew with your provider."
    )
    class InvalidMac(detail: String? = null) : IptvError(
        "INVALID_MAC",
        detail ?: "Invalid MAC address format.",
        "Enter 12 hex characters such as 00:1A:79:AA:BB:CC (separators optional)."
    )
    class InvalidUrl(reason: String) : IptvError(
        "INVALID_URL",
        reason,
        "Enter a valid http:// or https:// URL (with optional port, e.g. http://panel.example:8080)."
    )
    class AudioTrackError(detail: String? = null) : IptvError(
        "AUDIO_TRACK_ERROR",
        detail ?: "Device audio output could not be initialized.",
        "This TV audio output rejected the stream's audio format. Switch to stereo/PCM in your TV sound settings or choose another audio track."
    )
    class Unknown(message: String) : IptvError(
        "UNKNOWN",
        message,
        "Review your connection details and try again."
    )
}

data class SubscriptionSummary(
    val id: Long,
    val name: String,
    val type: ProtocolType,
    val redactedHost: String,
    val serverUrl: String,
    val username: String,
    val password: String,
    val macAddress: String,
    val isActive: Boolean,
    val status: SubscriptionStatus,
    val lastUpdatedEpochMs: Long,
    val lastErrorCode: String? = null,
    val lastErrorMessage: String? = null,
    val lastErrorSuggestion: String? = null,
    val liveCount: Int = 0,
    val movieCount: Int = 0,
    val seriesCount: Int = 0,
    val expiryEpochMs: Long? = null
) {
    val usesPlainHttp: Boolean
        get() = serverUrl.trim().startsWith("http://", ignoreCase = true)

    val isLocalFile: Boolean
        get() = serverUrl.trim().startsWith("file://", ignoreCase = true)
}

enum class DnsCheckStatus {
    NOT_TESTED,
    RESOLVED,
    UNRESOLVED,
    TIMEOUT,
    INVALID_HOST,
    IP_LITERAL,
    LOCAL_FILE
}

data class DnsDiagnosticResult(
    val hostname: String,
    val status: DnsCheckStatus,
    val resolverLabel: String,
    val ipv4Addresses: List<String> = emptyList(),
    val ipv6Addresses: List<String> = emptyList(),
    val latencyMs: Long = 0L,
    val detail: String = "",
    val testedAtMs: Long = System.currentTimeMillis()
) {
    val isReachableByDns: Boolean
        get() = status == DnsCheckStatus.RESOLVED ||
            status == DnsCheckStatus.IP_LITERAL ||
            status == DnsCheckStatus.LOCAL_FILE
}

data class VerificationStepResult(
    val dnsChecked: Boolean = false,
    val dnsResult: DnsDiagnosticResult? = null,
    val alternateDnsResult: DnsDiagnosticResult? = null,
    val serverReachable: Boolean = false,
    val authValid: Boolean = false,
    val sampleStreamsVerified: Int = 0,
    val usesPlainHttp: Boolean = false,
    val syncedLiveCount: Int? = null,
    val syncedMovieCount: Int? = null,
    val syncedSeriesCount: Int? = null,
    val error: IptvError? = null,
    val summaryMessage: String = "",
    val expiryEpochMs: Long? = null,
    val failedStage: String? = null,
    val attemptsUsed: Int = 1,
    val usedPlayerUserAgent: Boolean = false,
    val httpReachable: Boolean = false,
    val httpStatusCode: Int? = null
)
