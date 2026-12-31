package com.example.core.network

import com.example.core.model.IptvError
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

object IptvErrorMapper {
    fun fromHttpCode(
        code: Int,
        contextHint: String? = null,
        serverSnippet: String? = null,
        retryAfterSec: Int? = null
    ): IptvError {
        val snippetSuffix = serverSnippet?.trim()?.takeIf { it.isNotEmpty() }?.let { " — Server: \"$it\"" }.orEmpty()
        val detail = contextHint?.takeIf { it.isNotBlank() }?.let { "$it$snippetSuffix" }
            ?: snippetSuffix.takeIf { it.isNotEmpty() }
        return when (code) {
            401 -> IptvError.Unauthorized(detail?.let { "Authentication failed (HTTP 401)$it" }, statusCode = 401)
            403 -> IptvError.Forbidden(detail?.let { "Access forbidden by server (HTTP 403)$it" })
            404 -> IptvError.NotFound(detail?.let { "Endpoint or playlist not found (HTTP 404)$it" })
            406 -> IptvError.NotAcceptable(detail?.let { "Request rejected by panel filter (HTTP 406)$it" })
            429 -> IptvError.RateLimited(
                detail = detail?.let { "Too many requests (HTTP 429)$it" },
                retryAfterSec = retryAfterSec
            )
            456, 458 -> IptvError.StreamRejected456(
                detail = detail?.let { "Stream rejected by IPTV panel (HTTP $code)$it" },
                statusCode = code
            )
            511 -> IptvError.Unauthorized(
                detail = detail?.let { "Network/panel authentication required (HTTP 511)$it" }
                    ?: "Panel authentication required (HTTP 511). Verify your credentials or active account.",
                statusCode = 511
            )
            512 -> IptvError.ProviderBlockedOrRateLimited512(
                detail = if (detail != null) {
                    "Panel throttled or rejected the request (HTTP 512)$detail"
                } else null,
                retryAfterSec = retryAfterSec
            )
            502 -> IptvError.BadGateway502(
                detail = detail?.let { "Bad Gateway (HTTP 502)$it" }
            )
            503 -> IptvError.ServiceUnavailable503(
                detail = detail?.let { "Service Unavailable (HTTP 503)$it" },
                retryAfterSec = retryAfterSec
            )
            504 -> IptvError.GatewayTimeout504(
                detail = detail?.let { "Gateway Timeout (HTTP 504)$it" }
            )
            in 520..526 -> IptvError.CloudflareOriginError(
                statusCode = code,
                detail = detail?.let { "Proxy/Cloudflare origin error (HTTP $code)$it" }
            )
            884, 885 -> IptvError.WafBlocked(
                detail = detail?.let { "Blocked by panel/proxy firewall (HTTP $code)$it" },
                statusCode = code
            )
            in 500..599 -> IptvError.ServerError(
                statusCode = code,
                detail = detail?.let { "Provider server error (HTTP $code)$it" }
            )
            else -> IptvError.Unknown("Unexpected HTTP status $code$snippetSuffix")
        }
    }

    /**
     * Classifies errors into clear diagnostic buckets requested by the UI:
     * DNS_ERROR, HTTP_512, AUTH_ERROR, LIVE_ERROR, or the exact HTTP/network code.
     */
    fun diagnosticCategory(errorCode: String?, failedStage: String? = null): String {
        return when {
            errorCode == "DNS_ERROR" -> "DNS_ERROR"
            errorCode == "HTTP_512" -> "HTTP_512"
            errorCode == "HTTP_401" || errorCode == "HTTP_403" || errorCode == "HTTP_511" ||
                errorCode == "SESSION_EXPIRED" || errorCode == "STALKER_TOKEN" ||
                failedStage.equals("Auth", ignoreCase = true) -> "AUTH_ERROR"
            failedStage.equals("Live", ignoreCase = true) && errorCode != "HTTP_502" &&
                errorCode != "HTTP_503" && errorCode != "HTTP_504" &&
                errorCode != "HTTP_884" && errorCode != "HTTP_885" -> "LIVE_ERROR"
            else -> errorCode?.takeIf { it.isNotBlank() } ?: "NETWORK_ERROR"
        }
    }

    /**
     * Strict bounded retry policy: ONLY retry transient read/timeout/reset/5xx/512 errors.
     * Never retry DNS failures, auth rejections (401/403/511), 404, 884/885 WAF, connection refused, TLS,
     * invalid URL/MAC, or empty playlists.
     */
    fun shouldRetry(error: IptvError): Boolean = when (error) {
        is IptvError.Timeout,
        is IptvError.SocketTimeout,
        is IptvError.ConnectionReset,
        is IptvError.BadGateway502,
        is IptvError.ServiceUnavailable503,
        is IptvError.GatewayTimeout504,
        is IptvError.CloudflareOriginError,
        is IptvError.ProviderBlockedOrRateLimited512,
        is IptvError.ServerError -> true
        else -> false
    }

    /**
     * Returns true when a fallback attempt using a standard player User-Agent / HTTP 1.1
     * is worth trying once before surfacing the error to the user.
     */
    fun shouldTryPlayerFallback(error: IptvError): Boolean = when (error) {
        is IptvError.SocketTimeout,
        is IptvError.ConnectionReset,
        is IptvError.Forbidden,
        is IptvError.NotAcceptable,
        is IptvError.ProviderBlockedOrRateLimited512,
        is IptvError.BadGateway502,
        is IptvError.ServiceUnavailable503,
        is IptvError.GatewayTimeout504,
        is IptvError.CloudflareOriginError -> true
        // HTTP 456/458 are explicit panel rejections; changing UA/transport only
        // creates extra requests and can worsen provider connection/WAF limits.
        is IptvError.StreamRejected456 -> false
        else -> false
    }

    fun isWarningCode(errorCode: String?): Boolean = when (errorCode) {
        "HTTP_456", "HTTP_458", "HTTP_512", "HTTP_502", "HTTP_503", "HTTP_504", "HTTP_429",
        "HTTP_520", "HTTP_521", "HTTP_522", "HTTP_523", "HTTP_524", "HTTP_525", "HTTP_526",
        "CONNECT_TIMEOUT", "SOCKET_TIMEOUT", "TIMEOUT", "ECONNRESET" -> true
        else -> false
    }

    fun retryDelayMs(error: IptvError, attemptIndex: Int, defaultInitialMs: Long = 700L): Long {
        error.retryAfterSec?.let { return (it.coerceIn(1, 5) * 1000L) }
        val base = when (error) {
            is IptvError.ProviderBlockedOrRateLimited512 -> 1500L
            is IptvError.ServiceUnavailable503,
            is IptvError.GatewayTimeout504 -> 1200L
            else -> defaultInitialMs
        }
        return (base * (1L shl attemptIndex.coerceIn(0, 2))).coerceAtMost(5000L)
    }

    fun isAudioTrackMessage(message: String?): Boolean {
        val msg = message?.lowercase().orEmpty()
        if (msg.isEmpty()) return false
        return "cannot create audiotrack" in msg ||
            "audiotrack init failed" in msg ||
            "audiotrack write failed" in msg ||
            "audio track init failed" in msg ||
            "audiosink initialization" in msg ||
            ("audiotrack" in msg && ("failed" in msg || "error" in msg || "exception" in msg || "cannot" in msg))
    }

    fun fromThrowable(t: Throwable): IptvError = when {
        isAudioTrackMessage(t.message) || t.javaClass.name.contains("AudioSink", ignoreCase = true) ->
            IptvError.AudioTrackError(t.message?.takeIf { it.isNotBlank() })
        t is SocketTimeoutException -> {
            val msg = t.message?.lowercase().orEmpty()
            if ("connect" in msg || "failed to connect" in msg) {
                IptvError.ConnectTimeout()
            } else {
                IptvError.SocketTimeout()
            }
        }
        t is UnknownHostException -> {
            val rawMsg = t.message?.trim().orEmpty()
            val clean = if (rawMsg.isEmpty()) {
                "Domain DNS failure: could not resolve hostname."
            } else if (rawMsg.startsWith("Unable to resolve", ignoreCase = true) ||
                rawMsg.startsWith("Domain DNS", ignoreCase = true)
            ) {
                rawMsg
            } else {
                "Unable to resolve host \"$rawMsg\": No address associated with hostname."
            }
            IptvError.DnsFailure(clean)
        }
        t is SSLHandshakeException || t is SSLException -> {
            val raw = generateSequence<Throwable>(t) { it.cause }
                .mapNotNull { it.message }
                .joinToString(" | ")
                .take(600)
            val normalized = raw.lowercase()
            val protocolMismatch = listOf(
                "wrong version number",
                "unrecognized ssl message",
                "not an ssl/tls record",
                "plaintext connection",
                "plain http request was sent to https",
                "packet length too long",
                "record overflow",
                "unsupported or unrecognized ssl message"
            ).any { normalized.contains(it) }

            val detail = if (protocolMismatch) {
                "TLS protocol mismatch: the selected HTTPS address/port appears to speak plain HTTP (or the provider's HTTPS port is different). Ask the provider for the exact HTTP/HTTPS scheme and port, then correct only that subscription's URL. NISOU4K will not silently downgrade HTTPS or send credentials over unencrypted HTTP."
            } else {
                "TLS certificate/handshake failure: ${raw.ifBlank { "the provider rejected the secure connection" }}. Verify the provider's HTTPS certificate, hostname and TLS port. If the provider officially supports HTTP, change the scheme manually for this subscription only; TLS verification remains enabled."
            }
            IptvError.TlsError(detail)
        }
        t is ConnectException -> {
            val msg = t.message?.lowercase().orEmpty()
            if ("refused" in msg || "econnrefused" in msg) {
                IptvError.ConnectionRefused()
            } else if ("timed out" in msg) {
                IptvError.ConnectTimeout()
            } else {
                IptvError.ServerUnavailable(t.message ?: "Connection failed.")
            }
        }
        t is EOFException -> IptvError.ConnectionReset()
        t is SocketException -> {
            val msg = t.message?.lowercase().orEmpty()
            when {
                "reset" in msg || "broken pipe" in msg || "aborted" in msg -> IptvError.ConnectionReset()
                "refused" in msg -> IptvError.ConnectionRefused()
                else -> IptvError.ServerUnavailable(t.message ?: "Socket error.")
            }
        }
        t is IOException -> {
            val msg = t.message?.lowercase().orEmpty()
            when {
                "connect timed out" in msg -> IptvError.ConnectTimeout()
                "timeout" in msg -> IptvError.SocketTimeout()
                "reset" in msg -> IptvError.ConnectionReset()
                "refused" in msg -> IptvError.ConnectionRefused()
                "unable to resolve host" in msg || "no address associated" in msg -> IptvError.DnsFailure()
                "cleartext" in msg -> IptvError.InvalidUrl("Plain HTTP was blocked by system policy.")
                else -> IptvError.Unknown(t.message ?: "Network I/O error")
            }
        }
        else -> IptvError.Unknown(t.message ?: "Unexpected connection error")
    }
}
