package com.example.core.epg

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream

/**
 * Memory-safe streaming XMLTV parser (supports plain `.xml` and GZIP `.xml.gz` streams).
 *
 * Uses Android's built-in `XmlPullParser` with no external dependencies, disables DTD/entity
 * expansion for safety, enforces no fixed item cap, and flushes channels/programmes in batches.
 */
object XmltvParser {

    private val TIMESTAMP_REGEX = Regex(
        """^(\d{4})(\d{2})(\d{2})(\d{2})(\d{2})(\d{2})?\s*(Z|[+\-]\d{2}:?\d{2})?""",
        RegexOption.IGNORE_CASE
    )
    private val BRACKET_TAG_REGEX = Regex("""\[[^\]]*\]|\([^)]*\)""")
    private val QUALITY_TOKEN_REGEX = Regex(
        """\b(uhd|fhd|hd|sd|4k|8k|hevc|h\.?265|h\.?264|vip|raw|backup|low|hq|lq|multi)\b""",
        RegexOption.IGNORE_CASE
    )
    private val NON_ALNUM_UNICODE_REGEX = Regex("""[^\p{L}\p{N}]+""")

    data class ParseStats(
        val channelCount: Int,
        val programmeCount: Int
    )

    /**
     * Parses standard XMLTV timestamps such as:
     * - `20270101183000 +0100`
     * - `20270101183000 +0000`
     * - `20270101183000 -0500`
     * - `20270101183000Z`
     * - `202701011830` (assumed UTC)
     */
    fun parseXmltvTimestamp(raw: String?): Long? {
        val clean = raw?.trim().orEmpty()
        val match = TIMESTAMP_REGEX.find(clean) ?: return null
        val year = match.groupValues[1].toIntOrNull() ?: return null
        val month = (match.groupValues[2].toIntOrNull() ?: return null) - 1
        val day = match.groupValues[3].toIntOrNull() ?: return null
        val hour = match.groupValues[4].toIntOrNull() ?: return null
        val minute = match.groupValues[5].toIntOrNull() ?: return null
        val second = match.groupValues[6].toIntOrNull() ?: 0
        if (month !in 0..11 || day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) {
            return null
        }

        val tzRaw = match.groupValues[7].trim()
        val tz = when {
            tzRaw.isEmpty() || tzRaw.equals("Z", ignoreCase = true) -> TimeZone.getTimeZone("UTC")
            else -> {
                val normalized = if (":" in tzRaw) tzRaw else {
                    tzRaw.substring(0, 3) + ":" + tzRaw.substring(3)
                }
                TimeZone.getTimeZone("GMT$normalized")
            }
        }
        return runCatching {
            GregorianCalendar(tz).apply {
                isLenient = false
                clear()
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month)
                set(Calendar.DAY_OF_MONTH, day)
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, second)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }.getOrNull()
    }

    /**
     * Produces a stable normalized key for channel matching across Arabic, French, and English names.
     * Strips quality markers (HD/FHD/UHD/4K/SD/HEVC), bracketed tags, and punctuation.
     */
    fun normalizeChannelName(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val withoutBrackets = BRACKET_TAG_REGEX.replace(raw, " ")
        val withoutQuality = QUALITY_TOKEN_REGEX.replace(withoutBrackets, " ")
        val collapsed = NON_ALNUM_UNICODE_REGEX.replace(withoutQuality.lowercase(Locale.ROOT), "")
        return collapsed.ifBlank {
            NON_ALNUM_UNICODE_REGEX.replace(raw.lowercase(Locale.ROOT), "")
        }
    }

    /**
     * Auto-detects GZIP streams via magic bytes (`0x1F 0x8B`) or `.gz` URL suffix so both
     * `.xml` and `.xml.gz` feeds stream cleanly without loading everything into memory.
     */
    fun wrapMaybeGzip(input: InputStream, urlHint: String = ""): InputStream {
        val buffered = BufferedInputStream(input, 16 * 1024)
        buffered.mark(2)
        val b0 = buffered.read()
        val b1 = buffered.read()
        buffered.reset()
        val hasGzipMagic = (b0 == 0x1F && b1 == 0x8B)
        return if (hasGzipMagic || urlHint.substringBefore('?').endsWith(".gz", ignoreCase = true)) {
            GZIPInputStream(buffered, 16 * 1024)
        } else {
            buffered
        }
    }

    /**
     * Streams an XMLTV feed of arbitrary size and emits batches of [EpgChannelEntity] and
     * [EpgProgrammeEntity] with zero fixed cap. Skips only programmes that already ended
     * before [minStopEpochMs].
     */
    suspend fun parseStreaming(
        input: InputStream,
        sourceId: Long,
        urlHint: String = "",
        minStopEpochMs: Long = System.currentTimeMillis() - TWO_HOURS_MS,
        batchSize: Int = 400,
        onChannelBatch: suspend (List<EpgChannelEntity>) -> Unit,
        onProgrammeBatch: suspend (List<EpgProgrammeEntity>) -> Unit
    ): ParseStats {
        val effectiveBatch = batchSize.coerceIn(50, 1000)
        val channelBatch = ArrayList<EpgChannelEntity>(effectiveBatch)
        val programmeBatch = ArrayList<EpgProgrammeEntity>(effectiveBatch)
        var channelCount = 0
        var programmeCount = 0

        wrapMaybeGzip(input, urlHint).use { stream ->
            val factory = XmlPullParserFactory.newInstance().apply {
                isNamespaceAware = false
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", false) }
                runCatching { setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
            }
            val parser = factory.newPullParser()
            parser.setInput(stream, "UTF-8")

            var inChannel = false
            var chId = ""
            var chDisplayNames = mutableListOf<String>()
            var chIcon = ""

            var inProgramme = false
            var prChannel = ""
            var prStart = 0L
            var prStop = 0L
            var prTitle = ""
            var prDesc = ""
            var prCategory = ""

            var activeTextTag: String? = null
            val textBuf = StringBuilder()

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        val name = parser.name?.lowercase(Locale.ROOT).orEmpty()
                        when (name) {
                            "channel" -> {
                                inChannel = true
                                chId = parser.getAttributeValue(null, "id")?.trim().orEmpty()
                                chDisplayNames = mutableListOf()
                                chIcon = ""
                                activeTextTag = null
                            }
                            "programme" -> {
                                inProgramme = true
                                prChannel = parser.getAttributeValue(null, "channel")?.trim().orEmpty()
                                prStart = parseXmltvTimestamp(parser.getAttributeValue(null, "start")) ?: 0L
                                prStop = parseXmltvTimestamp(parser.getAttributeValue(null, "stop")) ?: 0L
                                prTitle = ""
                                prDesc = ""
                                prCategory = ""
                                activeTextTag = null
                            }
                            "icon" -> {
                                if (inChannel && chIcon.isBlank()) {
                                    chIcon = parser.getAttributeValue(null, "src")?.trim().orEmpty()
                                }
                            }
                            "display-name" -> if (inChannel) {
                                activeTextTag = "display-name"
                                textBuf.setLength(0)
                            }
                            "title" -> if (inProgramme && prTitle.isBlank()) {
                                activeTextTag = "title"
                                textBuf.setLength(0)
                            }
                            "desc" -> if (inProgramme && prDesc.isBlank()) {
                                activeTextTag = "desc"
                                textBuf.setLength(0)
                            }
                            "category" -> if (inProgramme && prCategory.isBlank()) {
                                activeTextTag = "category"
                                textBuf.setLength(0)
                            }
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (activeTextTag != null && parser.text != null) {
                            textBuf.append(parser.text)
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val name = parser.name?.lowercase(Locale.ROOT).orEmpty()
                        if (activeTextTag == name) {
                            val value = textBuf.toString().trim()
                            when (name) {
                                "display-name" -> if (value.isNotEmpty()) chDisplayNames.add(value)
                                "title" -> prTitle = value
                                "desc" -> prDesc = value.take(600)
                                "category" -> prCategory = value.take(80)
                            }
                            activeTextTag = null
                            textBuf.setLength(0)
                        }
                        when (name) {
                            "channel" -> {
                                if (inChannel && chId.isNotEmpty()) {
                                    val primaryName = chDisplayNames.firstOrNull().orEmpty().ifBlank { chId }
                                    val normalized = normalizeChannelName(primaryName)
                                    val altNames = chDisplayNames.drop(1)
                                        .map(::normalizeChannelName)
                                        .filter { it.isNotBlank() && it != normalized }
                                        .distinct()
                                        .joinToString("|")
                                    channelBatch.add(
                                        EpgChannelEntity(
                                            sourceId = sourceId,
                                            xmltvId = chId,
                                            xmltvIdLower = chId.lowercase(Locale.ROOT),
                                            displayName = primaryName,
                                            normalizedName = normalized,
                                            altNormalizedNames = if (altNames.isEmpty()) "" else "|$altNames|",
                                            iconUrl = chIcon
                                        )
                                    )
                                    channelCount++
                                    if (channelBatch.size >= effectiveBatch) {
                                        onChannelBatch(channelBatch.toList())
                                        channelBatch.clear()
                                    }
                                }
                                inChannel = false
                            }
                            "programme" -> {
                                if (inProgramme && prChannel.isNotEmpty() && prTitle.isNotEmpty() &&
                                    prStart > 0L && prStop > prStart && prStop >= minStopEpochMs
                                ) {
                                    val channelKey = prChannel.lowercase(Locale.ROOT)
                                    val rowId = programmeId(sourceId, channelKey, prStart, prStop)
                                    programmeBatch.add(
                                        EpgProgrammeEntity(
                                            id = rowId,
                                            sourceId = sourceId,
                                            channelKey = channelKey,
                                            title = prTitle,
                                            description = prDesc,
                                            category = prCategory,
                                            startEpochMs = prStart,
                                            stopEpochMs = prStop
                                        )
                                    )
                                    programmeCount++
                                    if (programmeBatch.size >= effectiveBatch) {
                                        onProgrammeBatch(programmeBatch.toList())
                                        programmeBatch.clear()
                                    }
                                }
                                inProgramme = false
                            }
                        }
                    }
                }
                eventType = parser.next()
            }
        }

        if (channelBatch.isNotEmpty()) {
            onChannelBatch(channelBatch.toList())
            channelBatch.clear()
        }
        if (programmeBatch.isNotEmpty()) {
            onProgrammeBatch(programmeBatch.toList())
            programmeBatch.clear()
        }
        return ParseStats(channelCount = channelCount, programmeCount = programmeCount)
    }

    internal fun programmeId(sourceId: Long, channelKey: String, startMs: Long, stopMs: Long): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest("$sourceId|$channelKey|$startMs|$stopMs".toByteArray(Charsets.UTF_8))
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }

    private const val TWO_HOURS_MS = 2L * 60L * 60L * 1000L
}
