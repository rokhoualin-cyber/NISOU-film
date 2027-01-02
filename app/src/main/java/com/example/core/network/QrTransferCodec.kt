package com.example.core.network

import android.graphics.Bitmap
import android.graphics.Color
import com.example.core.model.ProtocolType
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

data class ImportedSubscriptionPayload(
    val name: String,
    val type: ProtocolType,
    val serverUrl: String,
    val username: String = "",
    val password: String = "",
    val macAddress: String = ""
)

/**
 * Pure ZXing QR Code encoder/decoder for transferring subscriptions cleanly across devices.
 * Supports:
 * - Standard high-contrast QR export with proper quiet zone and error correction.
 * - Multi-pass bitmap decoding (alpha compositing, inverted dark-mode QR, Hybrid/Global binarizers).
 * - Fast zero-allocation PlanarYUV decoding for live CameraX scanning.
 * - Strict validation of NISOU4K JSON, aliases, Xtream, M3U/M3U8, and Stalker payloads.
 */
object QrTransferCodec {

    private val STALKER_MAC_PARAM_REGEX = Regex("""(?:[?&])mac=""", RegexOption.IGNORE_CASE)
    private val DOMAIN_PORT_OR_PATH_REGEX = Regex("""^[a-zA-Z0-9-]+(\.[a-zA-Z0-9-]+)+(:\d{1,5}(/.*)?|/.*)$""")
    private val IPV4_PORT_REGEX = Regex("""^\d{1,3}(\.\d{1,3}){3}(:\d{1,5})?(/.*)?$""")

    private val decodeHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.CHARACTER_SET to "UTF-8"
    )

    private val pureDecodeHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.PURE_BARCODE to true,
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.CHARACTER_SET to "UTF-8"
    )

    fun encodePayload(
        name: String,
        type: ProtocolType,
        serverUrl: String,
        username: String,
        password: String,
        macAddress: String
    ): String {
        return JSONObject().apply {
            put("app", "NISOU4K")
            put("v", 1)
            put("name", name.trim())
            put("type", type.name)
            put("url", serverUrl.trim())
            put("user", username.trim())
            put("pass", password)
            put("mac", macAddress.trim())
        }.toString()
    }

    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap? {
        if (content.isBlank() || sizePx <= 0) return null
        val matrix = runCatching {
            val hints = mapOf(
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 2
            )
            QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        }.getOrElse {
            // Fallback to ErrorCorrectionLevel.L for very long URLs / Arabic names
            runCatching {
                val hints = mapOf(
                    EncodeHintType.CHARACTER_SET to "UTF-8",
                    EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
                    EncodeHintType.MARGIN to 2
                )
                QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            }.getOrNull()
        } ?: return null

        return runCatching {
            val w = matrix.width
            val h = matrix.height
            val pixels = IntArray(w * h)
            for (y in 0 until h) {
                val rowOffset = y * w
                for (x in 0 until w) {
                    pixels[rowOffset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }

    fun decodeQrBitmap(bitmap: Bitmap): String? {
        if (bitmap.isRecycled) return null
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null
        val pixels = IntArray(w * h)
        runCatching {
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        }.getOrElse { return null }

        // Composite transparent pixels over white so PNG QR codes with alpha channel scan cleanly.
        for (i in pixels.indices) {
            val c = pixels[i]
            val a = (c ushr 24) and 0xFF
            if (a < 255) {
                val r = ((c shr 16) and 0xFF) * a / 255 + (255 - a)
                val g = ((c shr 8) and 0xFF) * a / 255 + (255 - a)
                val b = (c and 0xFF) * a / 255 + (255 - a)
                pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val source = RGBLuminanceSource(w, h, pixels)
        return decodeLuminanceSource(source, tryInverted = true, tryPure = true)
    }

    /**
     * Decodes a Y-plane luminance buffer from CameraX YUV_420_888 ImageAnalysis frames.
     * Rotates the luminance array only when needed for upright portrait/landscape sensors.
     */
    fun decodeYuvLuminance(
        yBytes: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int,
        rotationDegrees: Int
    ): String? {
        if (width <= 0 || height <= 0 || rowStride < width) return null

        val packed = if (rowStride == width && yBytes.size >= width * height) {
            yBytes
        } else {
            val buf = ByteArray(width * height)
            for (row in 0 until height) {
                val srcPos = row * rowStride
                val copyLen = minOf(width, yBytes.size - srcPos)
                if (copyLen <= 0) break
                System.arraycopy(yBytes, srcPos, buf, row * width, copyLen)
            }
            buf
        }

        // First try unrotated (QR codes are rotation-invariant in ZXing).
        val direct = PlanarYUVLuminanceSource(packed, width, height, 0, 0, width, height, false)
        decodeLuminanceSource(direct, tryInverted = false, tryPure = false)?.let { return it }

        // If device sensor rotation is 90/270 and direct failed, try inverted (dark screen QRs).
        val rotated = when ((rotationDegrees % 360 + 360) % 360) {
            90 -> rotateLuminance90(packed, width, height) to Pair(height, width)
            270 -> rotateLuminance270(packed, width, height) to Pair(height, width)
            else -> null
        }
        if (rotated != null) {
            val (rotData, dims) = rotated
            val rotSource = PlanarYUVLuminanceSource(rotData, dims.first, dims.second, 0, 0, dims.first, dims.second, false)
            decodeLuminanceSource(rotSource, tryInverted = true, tryPure = false)?.let { return it }
        } else {
            decodeLuminanceSource(direct.invert(), tryInverted = false, tryPure = false)?.let { return it }
        }
        return null
    }

    private fun decodeLuminanceSource(
        source: LuminanceSource,
        tryInverted: Boolean,
        tryPure: Boolean
    ): String? {
        val reader = MultiFormatReader()
        fun tryDecode(src: LuminanceSource, global: Boolean, hints: Map<DecodeHintType, Any>): String? {
            return runCatching {
                val binarizer = if (global) GlobalHistogramBinarizer(src) else HybridBinarizer(src)
                reader.decode(BinaryBitmap(binarizer), hints).text?.takeIf { it.isNotBlank() }
            }.getOrNull().also { reader.reset() }
        }

        tryDecode(source, global = false, decodeHints)?.let { return it }
        tryDecode(source, global = true, decodeHints)?.let { return it }
        if (tryPure) {
            tryDecode(source, global = false, pureDecodeHints)?.let { return it }
        }
        if (tryInverted) {
            val inverted = source.invert()
            tryDecode(inverted, global = false, decodeHints)?.let { return it }
            tryDecode(inverted, global = true, decodeHints)?.let { return it }
        }
        return null
    }

    private fun rotateLuminance90(data: ByteArray, width: Int, height: Int): ByteArray {
        val out = ByteArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                out[x * height + (height - 1 - y)] = data[y * width + x]
            }
        }
        return out
    }

    private fun rotateLuminance270(data: ByteArray, width: Int, height: Int): ByteArray {
        val out = ByteArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                out[(width - 1 - x) * height + y] = data[y * width + x]
            }
        }
        return out
    }

    fun parseTransferString(raw: String): ImportedSubscriptionPayload? {
        val text = raw
            .replace(Regex("[\u200B-\u200F\u202A-\u202E\uFEFF]"), "")
            .trim()
        if (text.isEmpty()) return null

        // 1) NISOU4K JSON QR format (also accepts common field aliases cleanly)
        if (text.startsWith("{")) {
            val obj = runCatching { JSONObject(text) }.getOrNull() ?: return null
            val rawUrl = obj.optString("url")
                .ifBlank { obj.optString("serverUrl") }
                .ifBlank { obj.optString("server") }
                .trim()
            if (rawUrl.isBlank()) return null
            val validatedUrl = NisouHttpClient.validateUrl(rawUrl).getOrNull() ?: return null

            val typeName = obj.optString("type", ProtocolType.M3U.name).trim()
            val type = ProtocolType.entries.firstOrNull { it.name.equals(typeName, true) }
                ?: ProtocolType.M3U

            val rawUser = obj.optString("user").ifBlank { obj.optString("username") }.trim()
            val rawPass = obj.optString("pass").ifBlank { obj.optString("password") }
            val rawMac = obj.optString("mac").ifBlank { obj.optString("macAddress") }.trim()
            val normalizedMac = if (type == ProtocolType.STALKER) {
                NisouHttpClient.normalizeMacAddress(rawMac) ?: rawMac
            } else ""

            return ImportedSubscriptionPayload(
                name = obj.optString("name").trim().ifBlank { "Imported ${type.label}" },
                type = type,
                serverUrl = validatedUrl,
                username = if (type == ProtocolType.XTREAM) rawUser else "",
                password = if (type == ProtocolType.XTREAM) rawPass else "",
                macAddress = normalizedMac
            )
        }

        // 2) Raw M3U / M3U8 URL, Xtream get.php / player_api.php link, or Stalker portal URL
        val hasScheme = text.startsWith("http://", true) || text.startsWith("https://", true)
        val hasFileScheme = text.startsWith("file://", true)
        if (!hasScheme && !hasFileScheme) {
            // Only accept bare host input if it clearly has a port or path (never random text like "hello.world")
            if (!DOMAIN_PORT_OR_PATH_REGEX.matches(text) && !IPV4_PORT_REGEX.matches(text)) {
                return null
            }
        }
        val normalized = NisouHttpClient.validateUrl(text).getOrNull() ?: return null
        if (normalized.startsWith("file://", true)) {
            val fileName = normalized.substringAfterLast('/').ifBlank { "Local Playlist" }
            val isM3u8 = normalized.contains(".m3u8", true)
            return ImportedSubscriptionPayload(
                name = fileName,
                type = if (isM3u8) ProtocolType.M3U8 else ProtocolType.M3U,
                serverUrl = normalized
            )
        }

        val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        val looksLikeHost = host.contains('.') || host.contains(':') || host.equals("localhost", true)
        if (!looksLikeHost) return null

        val pathPart = uri.path.orEmpty()
        val isM3u8 = pathPart.contains(".m3u8", true) || normalized.contains("output=m3u8", true) ||
            normalized.contains("output=hls", true)
        val queryMap = parseQueryMap(uri.rawQuery)
        val queryUser = queryMap["username"].orEmpty().ifBlank { queryMap["user"].orEmpty() }.trim()
        val queryPass = queryMap["password"].orEmpty().ifBlank { queryMap["pass"].orEmpty() }
        val userInfoParts = uri.rawUserInfo?.split(":", limit = 2)
        val infoUser = userInfoParts?.getOrNull(0)?.let { urlDecodeSafe(it) }.orEmpty().trim()
        val infoPass = userInfoParts?.getOrNull(1)?.let { urlDecodeSafe(it) }.orEmpty()

        val isXtream = (normalized.contains("get.php", true) || normalized.contains("player_api.php", true)) &&
            queryUser.isNotBlank()
        val isXtreamUserInfo = infoUser.isNotBlank() && infoPass.isNotBlank()
        val isStalker = normalized.contains("stalker_portal", true) ||
            normalized.contains("/portal.php", true) ||
            normalized.contains("/server/load.php", true) ||
            STALKER_MAC_PARAM_REGEX.containsMatchIn(normalized)

        return when {
            isXtream -> {
                val port = if (uri.port > 0) ":${uri.port}" else ""
                val hostFmt = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
                val base = "${uri.scheme.lowercase()}://$hostFmt$port"
                ImportedSubscriptionPayload(
                    name = "Xtream · $host",
                    type = ProtocolType.XTREAM,
                    serverUrl = base,
                    username = queryUser,
                    password = queryPass
                )
            }
            isXtreamUserInfo -> {
                val port = if (uri.port > 0) ":${uri.port}" else ""
                val hostFmt = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
                val base = "${uri.scheme.lowercase()}://$hostFmt$port"
                ImportedSubscriptionPayload(
                    name = "Xtream · $host",
                    type = ProtocolType.XTREAM,
                    serverUrl = base,
                    username = infoUser,
                    password = infoPass
                )
            }
            isStalker -> {
                val mac = NisouHttpClient.normalizeMacAddress(queryMap["mac"].orEmpty()).orEmpty()
                ImportedSubscriptionPayload(
                    name = "Stalker · $host",
                    type = ProtocolType.STALKER,
                    serverUrl = normalized,
                    macAddress = mac
                )
            }
            else -> ImportedSubscriptionPayload(
                name = if (isM3u8) "M3U8 · $host" else "M3U · $host",
                type = if (isM3u8) ProtocolType.M3U8 else ProtocolType.M3U,
                serverUrl = normalized
            )
        }
    }

    private fun parseQueryMap(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (part in rawQuery.split("&")) {
            val idx = part.indexOf('=')
            if (idx <= 0) continue
            val k = urlDecodeSafe(part.substring(0, idx)).lowercase()
            val v = urlDecodeSafe(part.substring(idx + 1))
            if (k.isNotEmpty()) map[k] = v
        }
        return map
    }

    private fun urlDecodeSafe(value: String): String =
        runCatching { URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }.getOrDefault(value)
}
