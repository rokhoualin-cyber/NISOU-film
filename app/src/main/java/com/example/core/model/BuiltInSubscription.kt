package com.example.core.model

/**
 * Identifies subscriptions baked into the APK so they can be provisioned and synced
 * automatically while their provider details stay hidden from the UI.
 *
 * New installs get a trailing "•" marker in the stored name; older installs that already
 * used the plain bundled names are recognized as well.
 */
object BuiltInSubscription {
    const val NAME = "NISOU4K"
    private const val LEGACY_PREFIX = "NISOU4K-BUILTIN:"
    private const val MARKER_SUFFIX = " •"

    /** Raw names of the bundled providers used by DefaultSubscriptionSeeder. */
    val BUNDLED_RAW_NAMES: Set<String> = setOf(
        "Noor TV Mine 4K",
        "Falcon VIP",
        "Koko Premium 4K",
        "SilverVPN MAG"
    )

    fun markedName(rawName: String): String = rawName.trim() + MARKER_SUFFIX

    fun isBuiltIn(summary: SubscriptionSummary): Boolean = isMarkerName(summary.name)

    fun isMarkerName(name: String): Boolean {
        val clean = name.trim()
        return clean.startsWith(LEGACY_PREFIX) ||
            (clean.endsWith(MARKER_SUFFIX) && clean.removeSuffix(MARKER_SUFFIX).trim() in BUNDLED_RAW_NAMES) ||
            clean in BUNDLED_RAW_NAMES
    }

    /** Provider names, hosts and credentials of bundled sources are never shown. */
    fun displayName(summary: SubscriptionSummary): String =
        if (isBuiltIn(summary)) NAME else summary.name

    /** Clean user-facing card title without internal trailing marker or raw credentials. */
    fun subscriptionCardTitle(summary: SubscriptionSummary): String {
        val clean = summary.name.trim()
        return when {
            clean.startsWith(LEGACY_PREFIX) -> clean.removePrefix(LEGACY_PREFIX).trim().ifBlank { NAME }
            clean.endsWith(MARKER_SUFFIX) -> clean.removeSuffix(MARKER_SUFFIX).trim().ifBlank { NAME }
            else -> clean.ifBlank { NAME }
        }
    }

    /**
     * Accepts either a plain M3U/get.php URL or a bare provider host. Xtream `get.php`
     * links are recognized by the repository and verified through player_api.php.
     */
    fun normalizeConfiguredUrl(raw: String): String {
        val clean = raw.trim().trim('"', '\'')
        if (clean.isEmpty() || clean.equals("DISABLED", ignoreCase = true)) return ""
        if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
            return clean
        }
        return "http://$clean"
    }
}
