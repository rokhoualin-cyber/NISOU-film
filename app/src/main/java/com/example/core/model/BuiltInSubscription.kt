package com.example.core.model

/**
 * Marks the optional subscription that is provisioned automatically from the build-time
 * `BUILTIN_IPTV_URL` secret. It is shown as an ordinary "NISOU4K" source, while manual
 * edit / delete / QR export actions are disabled so provider details are never exposed.
 */
object BuiltInSubscription {
    const val NAME = "NISOU4K"
    private const val LEGACY_PREFIX = "NISOU4K-BUILTIN:"

    fun isBuiltIn(summary: SubscriptionSummary): Boolean = isMarkerName(summary.name)

    fun isMarkerName(name: String): Boolean {
        val clean = name.trim()
        return clean.startsWith(LEGACY_PREFIX) || clean == "$NAME •"
    }

    /** User-facing label: the internal marker suffix must never be displayed. */
    fun displayName(summary: SubscriptionSummary): String =
        if (isBuiltIn(summary)) NAME else summary.name

    /**
     * Accepts either a plain M3U/get.php URL or a bare provider host. Xtream `get.php`
     * links are recognized by the repository and verified through player_api.php.
     */
    fun normalizeConfiguredUrl(raw: String): String {
        val clean = raw.trim().trim('"', '\'')
        if (clean.isEmpty()) return ""
        if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
            return clean
        }
        return "http://$clean"
    }
}
