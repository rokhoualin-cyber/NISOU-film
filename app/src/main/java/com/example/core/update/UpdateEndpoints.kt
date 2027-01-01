package com.example.core.update

import okhttp3.OkHttpClient
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Official, fixed HTTPS update sources bound exclusively to NISOU4K's target repository.
 * Every outbound request and redirect hop is validated against [TRUSTED_HOSTS].
 */
object UpdateEndpoints {
    const val REPO_SLUG = "rokhoualin-cyber/NISOU-film"
    const val REPO_BRANCH = "main"

    const val OFFICIAL_MANIFEST_URL =
        "https://raw.githubusercontent.com/$REPO_SLUG/$REPO_BRANCH/update/release-manifest.json"

    const val OFFICIAL_GITHUB_LATEST_RELEASE_API_URL =
        "https://api.github.com/repos/$REPO_SLUG/releases/latest"

    const val OFFICIAL_REMOTE_CONFIG_URL =
        "https://raw.githubusercontent.com/$REPO_SLUG/$REPO_BRANCH/update/remote-config.json"

    const val MAX_MANIFEST_BYTES = 128L * 1024L
    const val MAX_REMOTE_CONFIG_BYTES = 64L * 1024L
    const val MAX_APK_BYTES = 250L * 1024L * 1024L

    val TRUSTED_HOSTS: Set<String> = setOf(
        "raw.githubusercontent.com",
        "api.github.com",
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )

    fun isTrustedUrl(rawUrl: String, allowLoopbackForTests: Boolean = false): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase()?.trimEnd('.').orEmpty()
        if (host.isEmpty()) return false
        if (allowLoopbackForTests && (scheme == "http" || scheme == "https") &&
            (host == "127.0.0.1" || host == "localhost")
        ) {
            return true
        }
        if (scheme != "https") return false
        if (uri.userInfo != null) return false
        return host in TRUSTED_HOSTS
    }

    /**
     * Checks that a manifest or GitHub API URL belongs strictly to NISOU4K's repo when not in tests.
     */
    fun isTrustedRepoReleaseUrl(rawUrl: String, allowLoopbackForTests: Boolean = false): Boolean {
        if (!isTrustedUrl(rawUrl, allowLoopbackForTests)) return false
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        val host = uri.host?.lowercase()?.trimEnd('.').orEmpty()
        if (allowLoopbackForTests && (host == "127.0.0.1" || host == "localhost")) return true
        val path = uri.path.orEmpty()
        return when (host) {
            "github.com" -> path.startsWith("/$REPO_SLUG/releases/", ignoreCase = true)
            "raw.githubusercontent.com" -> path.startsWith("/$REPO_SLUG/", ignoreCase = true)
            "api.github.com" -> path.startsWith("/repos/$REPO_SLUG/releases", ignoreCase = true)
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com" -> true
            else -> false
        }
    }

    /**
     * Strict TLS OkHttp client that validates every redirect hop against [TRUSTED_HOSTS]
     * and never downgrades HTTPS to HTTP.
     */
    fun createUpdateHttpClient(
        connectTimeoutSec: Long = 8L,
        readTimeoutSec: Long = 15L,
        callTimeoutSec: Long = connectTimeoutSec + readTimeoutSec + 10L,
        allowLoopbackForTests: Boolean = false
    ): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(connectTimeoutSec, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
            .writeTimeout(connectTimeoutSec, TimeUnit.SECONDS)
            .callTimeout(callTimeoutSec.coerceAtLeast(0L), TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                var req = chain.request().newBuilder()
                    .header("User-Agent", "NISOU4K-Updater/1.0")
                    .header("Accept", "*/*")
                    .build()
                var response = chain.proceed(req)
                var hops = 0
                while (hops < 4 && isRedirect(response.code)) {
                    val loc = response.header("Location")?.trim() ?: break
                    val target = req.url.resolve(loc)?.toString() ?: break
                    if (!isTrustedUrl(target, allowLoopbackForTests)) {
                        response.close()
                        throw SecurityException("Blocked redirect to untrusted update host.")
                    }
                    response.close()
                    req = req.newBuilder().url(target).build()
                    response = chain.proceed(req)
                    hops++
                }
                response
            }
            .build()
    }

    private fun isRedirect(code: Int): Boolean =
        code == 301 || code == 302 || code == 303 || code == 307 || code == 308
}
