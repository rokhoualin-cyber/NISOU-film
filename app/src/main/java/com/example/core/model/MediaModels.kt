package com.example.core.model

enum class MediaType {
    LIVE, MOVIE, SERIES
}

enum class AppLanguage(val code: String, val nativeName: String) {
    ARABIC("ar", "العربية"),
    FRENCH("fr", "Français"),
    ENGLISH("en", "English");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: ARABIC
    }
}

enum class BackdropStyle(val label: String) {
    OBSIDIAN_GOLD("Obsidian Gold"),
    MIDNIGHT_SAPPHIRE("Midnight Sapphire"),
    CINEMA_ONYX("Cinema Onyx");

    companion object {
        fun fromName(name: String?): BackdropStyle =
            entries.firstOrNull { it.name == name } ?: OBSIDIAN_GOLD
    }
}

enum class QualityPreference(val label: String, val maxHeight: Int) {
    AUTO("Auto (4K/8K)", Int.MAX_VALUE),
    UHD_4K("4K UHD", 2160),
    FHD_1080("1080p Full HD", 1080),
    HD_720("720p HD", 720),
    SD_480("480p Saver", 480);

    companion object {
        fun fromName(name: String?): QualityPreference =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class DnsMode(val label: String, val presetValue: String) {
    SYSTEM("System DNS", ""),
    CLOUDFLARE("Cloudflare DoH (1.1.1.1)", "1.1.1.1"),
    GOOGLE("Google DoH (8.8.8.8)", "8.8.8.8"),
    QUAD9("Quad9 DoH (9.9.9.9)", "9.9.9.9"),
    CUSTOM("Custom DoH URL", "");

    companion object {
        fun fromName(name: String?): DnsMode =
            entries.firstOrNull { it.name == name } ?: SYSTEM

        fun inferFromHost(host: String): DnsMode = when (host.trim().lowercase()) {
            "" -> SYSTEM
            "1.1.1.1", "1.0.0.1", "cloudflare", "cloudflare-dns.com" -> CLOUDFLARE
            "8.8.8.8", "8.8.4.4", "google", "dns.google" -> GOOGLE
            "9.9.9.9", "quad9", "dns.quad9.net" -> QUAD9
            else -> CUSTOM
        }
    }
}

enum class StreamFormatPreference(val label: String) {
    AUTO("Auto"),
    TS("MPEG-TS (.ts)"),
    HLS("HLS (.m3u8)");

    companion object {
        fun fromName(name: String?): StreamFormatPreference =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class PlayerUserAgentPreset(val label: String, val userAgent: String) {
    AUTO("Auto", ""),
    VLC("VLC", "VLC/3.0.20 LibVLC/3.0.20"),
    SMARTERS("Smarters", "IPTVSmartersPlayer"),
    TIVIMATE("TiviMate", "TiviMate/4.7.0"),
    FFMPEG("FFmpeg", "Lavf/60.3.100");

    companion object {
        fun fromName(name: String?): PlayerUserAgentPreset =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

data class UserSettings(
    val language: AppLanguage = AppLanguage.ARABIC,
    val backdropStyle: BackdropStyle = BackdropStyle.OBSIDIAN_GOLD,
    val qualityPreference: QualityPreference = QualityPreference.AUTO,
    val dnsMode: DnsMode = DnsMode.SYSTEM,
    val customDnsHost: String = "",
    val connectionTimeoutSec: Int = 12,
    val subtitleSizeSp: Int = 18,
    val preferArabicAudio: Boolean = true,
    val autoReconnectPlayer: Boolean = true,
    val hardwareDecoding: Boolean = true,
    val allowCleartextLegacyHosts: Boolean = false,
    val streamFormatPreference: StreamFormatPreference = StreamFormatPreference.AUTO,
    val playerUserAgentPreset: PlayerUserAgentPreset = PlayerUserAgentPreset.AUTO,
    val autoUpdateEnabled: Boolean = true
) {
    /** Effective DNS string passed to OkHttp / ExoPlayer / DNS probe. Empty means System DNS. */
    val effectiveDnsConfig: String
        get() = when (dnsMode) {
            DnsMode.SYSTEM -> ""
            DnsMode.CLOUDFLARE, DnsMode.GOOGLE, DnsMode.QUAD9 -> dnsMode.presetValue
            DnsMode.CUSTOM -> customDnsHost.trim()
        }
}

data class MediaItemUi(
    val id: String,
    val subscriptionId: Long,
    val title: String,
    val streamUrl: String,
    val logoUrl: String = "",
    val category: String = "",
    val sectionTag: String = "LIVE_TV",
    val languageTag: String = "INT",
    val mediaType: MediaType = MediaType.LIVE,
    val year: Int? = null,
    val subtitleUrl: String? = null,
    val allowsDownload: Boolean = false,
    val isFavorite: Boolean = false,
    val resumePositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val lastWatchedMs: Long = 0L,
    val httpHeaders: Map<String, String> = emptyMap()
)

sealed class VoiceCommandAction {
    data class OpenSection(val section: AppSection) : VoiceCommandAction()
    data class SearchQuery(val query: String, val languageFilter: String? = null) : VoiceCommandAction()
    data class Unknown(val rawText: String) : VoiceCommandAction()
}
