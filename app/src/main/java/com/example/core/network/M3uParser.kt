package com.example.core.network

import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import java.io.BufferedReader
import java.io.Reader
import java.security.MessageDigest

/**
 * Memory-safe streaming M3U / M3U8 parser.
 * Supports sample caps for fast subscription verification (2-3 items) and auto-classifies
 * sections, languages, years, and downloadable direct files.
 */
object M3uParser {
    private val ATTR_REGEX = Regex("""([a-zA-Z0-9_-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s,]+))""")
    private val YEAR_REGEX = Regex("""\b(19\d{2}|20\d{2})\b""")
    private val SERIES_EPISODE_REGEX = Regex("""s\d{1,2}e\d{1,2}""", RegexOption.IGNORE_CASE)

    fun parse(
        reader: Reader,
        subscriptionId: Long,
        maxItems: Int = Int.MAX_VALUE
    ): List<MediaItemUi> {
        val result = mutableListOf<MediaItemUi>()
        parseInternal(
            reader = reader,
            subscriptionId = subscriptionId,
            maxItems = maxItems
        ) { item ->
            result.add(item)
        }
        return result
    }

    /**
     * Streams an M3U/M3U8 playlist of arbitrary size with NO fixed cap.
     * Flushes items directly to [onBatch] in chunks of [batchSize] so heap usage stays flat
     * even for 100,000+ channel playlists. Returns total items emitted.
     */
    suspend fun parseStreaming(
        reader: Reader,
        subscriptionId: Long,
        batchSize: Int = 400,
        onBatch: suspend (List<MediaItemUi>) -> Unit
    ): Int {
        val effectiveBatch = batchSize.coerceIn(50, 1000)
        val br = if (reader is BufferedReader) reader else BufferedReader(reader)
        val batch = ArrayList<MediaItemUi>(effectiveBatch)
        var totalCount = 0

        var pendingTitle: String? = null
        var pendingLogo = ""
        var pendingGroup = ""
        var pendingId = ""
        var pendingSubtitle: String? = null
        val pendingHeaders = linkedMapOf<String, String>()

        while (true) {
            val rawLine = br.readLine() ?: break
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                pendingHeaders.clear()
                val attrs = mutableMapOf<String, String>()
                ATTR_REGEX.findAll(line).forEach { match ->
                    val value = match.groupValues[2]
                        .ifEmpty { match.groupValues[3] }
                        .ifEmpty { match.groupValues[4] }
                    attrs[match.groupValues[1].lowercase()] = value.trim()
                }
                pendingLogo = attrs["tvg-logo"].orEmpty()
                pendingGroup = attrs["group-title"].orEmpty()
                pendingId = attrs["tvg-id"].orEmpty()
                pendingSubtitle = attrs["tvg-sub"] ?: attrs["subtitles"]
                val commaIdx = line.lastIndexOf(',')
                pendingTitle = if (commaIdx >= 0 && commaIdx + 1 < line.length) {
                    line.substring(commaIdx + 1).trim()
                } else {
                    attrs["tvg-name"].orEmpty()
                }
            } else if (line.startsWith("#EXTGRP:", ignoreCase = true)) {
                val extGroup = line.substringAfter(':').trim()
                if (extGroup.isNotEmpty() && pendingGroup.isBlank()) {
                    pendingGroup = extGroup
                }
            } else if (line.startsWith("#EXTVLCOPT:", ignoreCase = true)) {
                applyVlcOpt(line, pendingHeaders)
            } else if (line.startsWith("#")) {
                continue
            } else if (isSupportedStreamUrl(line)) {
                val item = buildM3uItem(
                    subscriptionId = subscriptionId,
                    index = totalCount + 1,
                    line = line,
                    pendingTitle = pendingTitle,
                    pendingLogo = pendingLogo,
                    pendingGroup = pendingGroup,
                    pendingId = pendingId,
                    pendingSubtitle = pendingSubtitle,
                    pendingHeaders = pendingHeaders
                )
                batch.add(item)
                totalCount++
                if (batch.size >= effectiveBatch) {
                    onBatch(batch.toList())
                    batch.clear()
                }
                pendingTitle = null
                pendingLogo = ""
                pendingGroup = ""
                pendingId = ""
                pendingSubtitle = null
                pendingHeaders.clear()
            }
        }
        if (batch.isNotEmpty()) {
            onBatch(batch.toList())
            batch.clear()
        }
        return totalCount
    }

    private inline fun parseInternal(
        reader: Reader,
        subscriptionId: Long,
        maxItems: Int,
        onItem: (MediaItemUi) -> Unit
    ) {
        val br = if (reader is BufferedReader) reader else BufferedReader(reader)
        var emitted = 0

        var pendingTitle: String? = null
        var pendingLogo = ""
        var pendingGroup = ""
        var pendingId = ""
        var pendingSubtitle: String? = null
        val pendingHeaders = linkedMapOf<String, String>()

        while (emitted < maxItems) {
            val rawLine = br.readLine() ?: break
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                pendingHeaders.clear()
                val attrs = mutableMapOf<String, String>()
                ATTR_REGEX.findAll(line).forEach { match ->
                    val value = match.groupValues[2]
                        .ifEmpty { match.groupValues[3] }
                        .ifEmpty { match.groupValues[4] }
                    attrs[match.groupValues[1].lowercase()] = value.trim()
                }
                pendingLogo = attrs["tvg-logo"].orEmpty()
                pendingGroup = attrs["group-title"].orEmpty()
                pendingId = attrs["tvg-id"].orEmpty()
                pendingSubtitle = attrs["tvg-sub"] ?: attrs["subtitles"]
                val commaIdx = line.lastIndexOf(',')
                pendingTitle = if (commaIdx >= 0 && commaIdx + 1 < line.length) {
                    line.substring(commaIdx + 1).trim()
                } else {
                    attrs["tvg-name"].orEmpty()
                }
            } else if (line.startsWith("#EXTGRP:", ignoreCase = true)) {
                val extGroup = line.substringAfter(':').trim()
                if (extGroup.isNotEmpty() && pendingGroup.isBlank()) {
                    pendingGroup = extGroup
                }
            } else if (line.startsWith("#EXTVLCOPT:", ignoreCase = true)) {
                applyVlcOpt(line, pendingHeaders)
            } else if (line.startsWith("#")) {
                continue
            } else if (isSupportedStreamUrl(line)) {
                emitted++
                onItem(
                    buildM3uItem(
                        subscriptionId = subscriptionId,
                        index = emitted,
                        line = line,
                        pendingTitle = pendingTitle,
                        pendingLogo = pendingLogo,
                        pendingGroup = pendingGroup,
                        pendingId = pendingId,
                        pendingSubtitle = pendingSubtitle,
                        pendingHeaders = pendingHeaders
                    )
                )
                pendingTitle = null
                pendingLogo = ""
                pendingGroup = ""
                pendingId = ""
                pendingSubtitle = null
                pendingHeaders.clear()
            }
        }
    }

    private fun isSupportedStreamUrl(line: String): Boolean =
        line.startsWith("http://", true) ||
            line.startsWith("https://", true) ||
            line.startsWith("rtmp://", true) ||
            line.startsWith("rtsp://", true)

    private fun applyVlcOpt(line: String, pendingHeaders: MutableMap<String, String>) {
        val opt = line.substringAfter(':').trim()
        when {
            opt.startsWith("http-user-agent=", ignoreCase = true) -> {
                val ua = opt.substringAfter('=').trim()
                if (ua.isNotEmpty()) pendingHeaders["User-Agent"] = ua
            }
            opt.startsWith("http-referrer=", ignoreCase = true) ||
                opt.startsWith("http-referer=", ignoreCase = true) -> {
                val ref = opt.substringAfter('=').trim()
                if (ref.isNotEmpty()) pendingHeaders["Referer"] = ref
            }
            opt.startsWith("http-origin=", ignoreCase = true) -> {
                val origin = opt.substringAfter('=').trim()
                if (origin.isNotEmpty()) pendingHeaders["Origin"] = origin
            }
        }
    }

    private fun buildM3uItem(
        subscriptionId: Long,
        index: Int,
        line: String,
        pendingTitle: String?,
        pendingLogo: String,
        pendingGroup: String,
        pendingId: String,
        pendingSubtitle: String?,
        pendingHeaders: Map<String, String>
    ): MediaItemUi {
        val title = pendingTitle?.takeIf { it.isNotBlank() }
            ?: line.substringAfterLast('/').substringBefore('?').ifBlank { "Stream $index" }
        val mediaType = inferMediaType(line, pendingGroup, title)
        val sectionTag = inferSectionTag(pendingGroup, title, mediaType)
        val langTag = inferLanguageTag(pendingGroup, title)
        val year = YEAR_REGEX.find(title)?.groupValues?.get(1)?.toIntOrNull()
        val stableId = stableId(subscriptionId, pendingId.ifBlank { "$title|$line" })
        val allowsDownload = mediaType != MediaType.LIVE &&
            (line.contains(".mp4", true) || line.contains(".mkv", true))
        return MediaItemUi(
            id = stableId,
            subscriptionId = subscriptionId,
            title = title,
            streamUrl = line,
            logoUrl = pendingLogo,
            category = pendingGroup.ifBlank { sectionTag },
            sectionTag = sectionTag,
            languageTag = langTag,
            mediaType = mediaType,
            year = year,
            subtitleUrl = pendingSubtitle,
            allowsDownload = allowsDownload,
            httpHeaders = if (pendingHeaders.isEmpty()) emptyMap() else pendingHeaders.toMap()
        )
    }

    fun inferMediaType(url: String, group: String, title: String): MediaType {
        val g = group.lowercase()
        val t = title.lowercase()
        val u = url.lowercase()
        return when {
            "/series/" in u || "series" in g || "مسلسلات" in g || "séries" in g ||
                SERIES_EPISODE_REGEX.containsMatchIn(t) -> MediaType.SERIES
            "/movie/" in u || "/movies/" in u || "movie" in g || "vod" in g ||
                "film" in g || "أفلام" in g || "cinema" in g || u.endsWith(".mp4") || u.endsWith(".mkv") -> MediaType.MOVIE
            else -> MediaType.LIVE
        }
    }

    fun inferSectionTag(group: String, title: String, mediaType: MediaType): String {
        val text = "$group $title".lowercase()
        return when {
            "sport" in text || "رياض" in text || "bein" in text || "foot" in text || "match" in text -> "SPORTS"
            "kid" in text || "أطفال" in text || "enfant" in text || "cartoon" in text || "disney" in text || "spacetoon" in text -> "KIDS"
            "doc" in text || "وثائقي" in text || "discovery" in text || "nat geo" in text || "histoire" in text -> "DOCUMENTARIES"
            "cinema" in text || "سينما" in text || "cinéma" in text || "box office" in text -> "CINEMA"
            mediaType == MediaType.SERIES -> "SERIES"
            mediaType == MediaType.MOVIE -> "MOVIES"
            "ar:" in text || "arab" in text || "عربي" in text || "mbc" in text || "rotana" in text -> "ARABIC"
            "fr:" in text || "french" in text || "فرنس" in text || "france" in text || "canal+" in text || "tf1" in text -> "FRENCH"
            "int" in text || "world" in text || "عالمي" in text || "news" in text -> "INTERNATIONAL"
            else -> "LIVE_TV"
        }
    }

    fun inferLanguageTag(group: String, title: String): String {
        val text = "$group $title".lowercase()
        return when {
            text.contains(Regex("[\u0600-\u06FF]")) || "ar:" in text || "arab" in text || "mbc" in text || "bein" in text -> "AR"
            "fr:" in text || "french" in text || "france" in text || "canal" in text || "vf" in text || "tf1" in text -> "FR"
            "en:" in text || "english" in text || "usa" in text || "uk:" in text || "bbc" in text -> "EN"
            else -> "INT"
        }
    }

    fun stableId(subscriptionId: Long, seed: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest("$subscriptionId:$seed".toByteArray(Charsets.UTF_8))
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }
}
