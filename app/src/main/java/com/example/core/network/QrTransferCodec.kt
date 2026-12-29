package com.example.core.network

import android.graphics.Bitmap
import android.graphics.Color
import com.example.core.model.ProtocolType
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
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
 */
object QrTransferCodec {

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
            put("name", name)
            put("type", type.name)
            put("url", serverUrl)
            put("user", username)
            put("pass", password)
            put("mac", macAddress)
        }.toString()
    }

    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap? {
        return runCatching {
            val hints = mapOf(
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.MARGIN to 1
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val pixels = IntArray(sizePx * sizePx)
            for (y in 0 until sizePx) {
                for (x in 0 until sizePx) {
                    pixels[y * sizePx + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }

    fun decodeQrBitmap(bitmap: Bitmap): String? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val source = RGBLuminanceSource(w, h, pixels)
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.CHARACTER_SET to "UTF-8"
        )
        val reader = MultiFormatReader()
        val hybrid = runCatching {
            reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text
        }.getOrNull()
        if (!hybrid.isNullOrBlank()) return hybrid
        reader.reset()
        return runCatching {
            reader.decode(BinaryBitmap(GlobalHistogramBinarizer(source)), hints).text
        }.getOrNull()
    }

    fun parseTransferString(raw: String): ImportedSubscriptionPayload? {
        val text = raw.trim()
        if (text.isEmpty()) return null

        // 1) NISOU4K JSON QR format
        if (text.startsWith("{")) {
            val obj = runCatching { JSONObject(text) }.getOrNull() ?: return null
            val url = obj.optString("url").trim()
            if (url.isBlank()) return null
            val typeName = obj.optString("type", ProtocolType.M3U.name)
            val type = ProtocolType.entries.firstOrNull { it.name.equals(typeName, true) }
                ?: ProtocolType.M3U
            val rawMac = obj.optString("mac").trim()
            val normalizedMac = if (type == ProtocolType.STALKER) {
                NisouHttpClient.normalizeMacAddress(rawMac) ?: rawMac
            } else ""
            return ImportedSubscriptionPayload(
                name = obj.optString("name").ifBlank { "Imported ${type.label}" },
                type = type,
                serverUrl = NisouHttpClient.normalizeUrl(url),
                username = if (type == ProtocolType.XTREAM) obj.optString("user").trim() else "",
                password = if (type == ProtocolType.XTREAM) obj.optString("pass") else "",
                macAddress = normalizedMac
            )
        }

        // 2) Raw M3U / M3U8 URL, Xtream get.php / player_api.php link, or Stalker portal URL
        val hasScheme = text.startsWith("http://", true) || text.startsWith("https://", true)
        if (!hasScheme && !text.contains('.') && !text.contains(':')) {
            return null
        }
        val normalized = NisouHttpClient.normalizeUrl(text)
        if (normalized.startsWith("http://", true) || normalized.startsWith("https://", true)) {
            val uri = runCatching { URI(normalized) }.getOrNull()
            val host = uri?.host?.takeIf { it.isNotBlank() } ?: return null
            val looksLikeHost = host.contains('.') || host.contains(':') || host.equals("localhost", true)
            if (!looksLikeHost) return null
            val isM3u8 = normalized.contains(".m3u8", true)
            val isXtream = (normalized.contains("get.php", true) || normalized.contains("player_api.php", true)) &&
                normalized.contains("username=", true)
            val isStalker = normalized.contains("stalker_portal", true) || normalized.contains("/portal.php", true) ||
                normalized.contains("mac=", true)
            return when {
                isXtream -> {
                    val queryMap = uri.rawQuery?.split("&")?.associate { part ->
                        val kv = part.split("=", limit = 2)
                        val k = runCatching { URLDecoder.decode(kv[0], "UTF-8") }.getOrDefault(kv[0]).lowercase()
                        val v = kv.getOrNull(1)?.let { enc ->
                            runCatching { URLDecoder.decode(enc, "UTF-8") }.getOrDefault(enc)
                        }.orEmpty()
                        k to v
                    }.orEmpty()
                    val port = if (uri.port > 0) ":${uri.port}" else ""
                    val base = "${uri.scheme.lowercase()}://$host$port"
                    ImportedSubscriptionPayload(
                        name = "Xtream · $host",
                        type = ProtocolType.XTREAM,
                        serverUrl = base,
                        username = queryMap["username"].orEmpty().trim(),
                        password = queryMap["password"].orEmpty()
                    )
                }
                isStalker -> {
                    val queryMap = uri.rawQuery?.split("&")?.associate { part ->
                        val kv = part.split("=", limit = 2)
                        val k = kv[0].lowercase()
                        val v = kv.getOrNull(1)?.let { enc ->
                            runCatching { URLDecoder.decode(enc, "UTF-8") }.getOrDefault(enc)
                        }.orEmpty()
                        k to v
                    }.orEmpty()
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
        return null
    }
}
