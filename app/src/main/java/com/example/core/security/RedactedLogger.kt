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
            val path = uri.path.orEmpty()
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
}
