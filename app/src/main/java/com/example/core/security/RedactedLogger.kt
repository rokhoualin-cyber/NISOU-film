package com.example.core.security

import java.net.URI

/**
 * Ensures passwords, tokens, MAC addresses, and query credentials are never exposed in logs or UI summaries.
 */
object RedactedLogger {
    private val SENSITIVE_QUERY_KEYS = setOf(
        "password", "pass", "username", "user", "token", "auth", "key", "mac", "signature"
    )

    fun redactUrl(rawUrl: String): String {
        return try {
            val uri = URI(rawUrl.trim())
            val scheme = uri.scheme ?: "https"
            val host = uri.host ?: "server"
            val port = if (uri.port > 0) ":${uri.port}" else ""
            // Xtream stream URLs put account credentials in path segments rather than
            // query parameters: /live|movie|series/username/password/streamId.
            // Mask those segments too, otherwise player HTTP diagnostics leak credentials.
            val path = uri.rawPath.orEmpty()
                .replace(
                    Regex("(?i)(/(?:live|movie|series|timeshift)/)[^/]+/[^/]+(?=/|$)")
                ) { match -> match.groupValues[1] + "***/***" }
                // Some Xtream panels expose streams as /username/password/id.ext
                // without the /live, /movie, or /series prefix.
                .replace(
                    Regex("(?i)^/[^/]+/[^/]+/(?=[0-9]+(?:\\.[a-z0-9]+)?$)")
                ) { "/***/***/" }
            val query = uri.rawQuery
            if (query.isNullOrBlank()) {
                "$scheme://$host$port$path"
            } else {
                val safeQuery = query.split("&").joinToString("&") { pair ->
                    val idx = pair.indexOf('=')
                    if (idx <= 0) pair
                    else {
                        val k = pair.substring(0, idx)
                        if (k.lowercase() in SENSITIVE_QUERY_KEYS) "$k=***" else pair
                    }
                }
                "$scheme://$host$port$path?$safeQuery"
            }
        } catch (_: Throwable) {
            "***"
        }
    }

    fun extractHostOnly(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.startsWith("file://", ignoreCase = true)) {
            return "Local File"
        }
        return try {
            val normalized = if (trimmed.contains("://")) trimmed else "http://$trimmed"
            val uri = URI(normalized)
            val host = uri.host ?: return "unknown-host"
            if (uri.port > 0) "$host:${uri.port}" else host
        } catch (_: Throwable) {
            "invalid-host"
        }
    }

    fun maskMac(mac: String): String {
        val clean = mac.trim()
        if (clean.length < 6) return "***"
        return clean.take(5) + ":**:**:**" + clean.takeLast(2)
    }

    /**
     * Redacts sensitive query keys/credentials inside arbitrary plain-text error snippets
     * without destroying readable server error messages.
     */
    fun redactText(raw: String): String {
        return raw
            .replace(
                Regex("(?i)(password|pass|username|user|token|auth|key|mac|signature)=([^&\\s\"'<>]+)"),
                "$1=***"
            )
            .replace(
                Regex("(?i)https?://[^\\s\"'<>]+"),
                { match -> redactUrl(match.value) }
            )
            .trim()
    }

    @Volatile
    var logSink: ((String) -> Unit)? = null

    fun logHttpEvent(
        stage: String,
        rawUrl: String,
        statusCode: Int,
        snippet: String? = null
    ) {
        val safeUrl = redactUrl(rawUrl)
        val safeSnippet = snippet?.let { redactText(it).take(160) }?.takeIf { it.isNotBlank() }
        val line = buildString {
            append("[")
            append(stage)
            append("] HTTP ")
            append(statusCode)
            append(" ")
            append(safeUrl)
            if (safeSnippet != null) {
                append(" | ")
                append(safeSnippet)
            }
        }
        val sink = logSink
        if (sink != null) {
            sink.invoke(line)
        } else {
            runCatching { android.util.Log.i("NISOU4K_HTTP", line) }
        }
    }
}
