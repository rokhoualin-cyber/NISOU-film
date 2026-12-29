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
    val suggestion: String
) {
    class Unauthorized(detail: String? = null) : IptvError(
        "HTTP_401",
        detail ?: "Authentication failed (HTTP 401).",
        "Verify your username and password with your IPTV provider."
    )
    class Forbidden(detail: String? = null) : IptvError(
        "HTTP_403",
        detail ?: "Access forbidden by server (HTTP 403).",
        "Your account may be expired, IP-restricted, or blocked by provider rules."
    )
    class NotFound(detail: String? = null) : IptvError(
        "HTTP_404",
        detail ?: "Endpoint or playlist not found (HTTP 404).",
        "Check the server URL, port, and playlist path."
    )
    class RateLimited : IptvError(
        "HTTP_429",
        "Too many requests (HTTP 429).",
        "Wait briefly before testing or refreshing again."
    )
    class ServerError(statusCode: Int) : IptvError(
        "HTTP_$statusCode",
        "Provider server error (HTTP $statusCode).",
        "The IPTV server is experiencing an outage. Try again later."
    )
    class WafBlocked : IptvError(
        "HTTP_884",
        "Blocked by WAF / Proxy firewall (HTTP 884).",
        "The host firewall rejected the request. Try an optional DNS server or contact your provider."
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
    class StalkerTokenFailure(detail: String? = null) : IptvError(
        "STALKER_TOKEN",
        detail ?: "Invalid Stalker token or handshake failed.",
        "Verify the portal URL (/c or /server/load.php) and ensure your MAC address is registered."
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
    val expiryEpochMs: Long? = null
)
