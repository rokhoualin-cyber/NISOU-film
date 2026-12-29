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
    fun fromHttpCode(code: Int, contextHint: String? = null): IptvError = when (code) {
        401 -> IptvError.Unauthorized(contextHint)
        403 -> IptvError.Forbidden(contextHint)
        404 -> IptvError.NotFound(contextHint)
        429 -> IptvError.RateLimited()
        884 -> IptvError.WafBlocked()
        in 500..599 -> IptvError.ServerError(code)
        else -> IptvError.Unknown("Unexpected HTTP status $code")
    }

    /**
     * Strict bounded retry policy: ONLY retry transient read/timeout/reset/5xx errors.
     * Never retry DNS failures, auth rejections (401/403), 404, 884 WAF, connection refused, TLS,
     * invalid URL/MAC, or empty playlists.
     */
    fun shouldRetry(error: IptvError): Boolean = when (error) {
        is IptvError.Timeout,
        is IptvError.SocketTimeout,
        is IptvError.ConnectionReset,
        is IptvError.ServerError -> true
        else -> false
    }

    fun fromThrowable(t: Throwable): IptvError = when (t) {
        is SocketTimeoutException -> {
            val msg = t.message?.lowercase().orEmpty()
            if ("connect" in msg || "failed to connect" in msg) {
                IptvError.ConnectTimeout()
            } else {
                IptvError.SocketTimeout()
            }
        }
        is UnknownHostException -> {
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
        is SSLHandshakeException, is SSLException -> IptvError.TlsError("TLS / SSL error: ${t.message ?: "certificate rejected"}.")
        is ConnectException -> {
            val msg = t.message?.lowercase().orEmpty()
            if ("refused" in msg || "econnrefused" in msg) {
                IptvError.ConnectionRefused()
            } else if ("timed out" in msg) {
                IptvError.ConnectTimeout()
            } else {
                IptvError.ServerUnavailable(t.message ?: "Connection failed.")
            }
        }
        is EOFException -> IptvError.ConnectionReset()
        is SocketException -> {
            val msg = t.message?.lowercase().orEmpty()
            when {
                "reset" in msg || "broken pipe" in msg || "aborted" in msg -> IptvError.ConnectionReset()
                "refused" in msg -> IptvError.ConnectionRefused()
                else -> IptvError.ServerUnavailable(t.message ?: "Socket error.")
            }
        }
        is IOException -> {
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
