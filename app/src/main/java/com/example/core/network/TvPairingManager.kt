package com.example.core.network

import android.util.Log
import com.example.core.model.ProtocolType
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ephemeral pairing payload displayed inside the TV's QR code.
 *
 * SECURITY: Never contains subscription URLs, usernames, passwords, or MAC addresses.
 * It only carries the TV's private LAN endpoint, a one-time random token, a 6-digit PIN,
 * and an expiration timestamp.
 */
data class TvPairingPayload(
    val host: String,
    val port: Int,
    val token: String,
    val pin: String,
    val expiresAtEpochMs: Long
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean = nowMs >= expiresAtEpochMs

    fun toPhoneLaunchUri(): String = "nisou4k://pair?data=${java.net.URLEncoder.encode(toJson(), "UTF-8")}"

    fun toJson(): String = JSONObject().apply {
        put("app", PAIRING_APP_ID)
        put("v", PAIRING_VERSION)
        put("host", host)
        put("port", port)
        put("token", token)
        put("pin", pin)
        put("exp", expiresAtEpochMs)
    }.toString()

    /**
     * Scannable LAN URL for ANY phone camera app (opens the built-in mobile entry form).
     * Never embeds the 6-digit PIN or any subscription credentials.
     */
    fun toWebPairUrl(): String = "http://$host:$port${TvPairingServer.FORM_PATH}?token=$token&exp=$expiresAtEpochMs"

    companion object {
        const val PAIRING_APP_ID = "NISOU4K_PAIR"
        const val PAIRING_VERSION = 1
        private val TOKEN_REGEX = Regex("^[a-fA-F0-9]{16,128}$")
        private val PIN_REGEX = Regex("^\\d{6}$")

        fun parse(raw: String, allowLoopback: Boolean = false): TvPairingPayload? {
            val trimmed = raw
                .replace(Regex("[\u200B-\u200F\u202A-\u202E\uFEFF]"), "")
                .trim()
            if (trimmed.startsWith("nisou4k://pair", ignoreCase = true)) {
                val encoded = runCatching {
                    java.net.URI(trimmed).rawQuery.orEmpty().split("&")
                        .firstOrNull { it.startsWith("data=") }
                        ?.substringAfter("data=")
                        ?.let { java.net.URLDecoder.decode(it, "UTF-8") }
                }.getOrNull() ?: return null
                return parse(encoded, allowLoopback)
            }
            if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                return parseWebPairUrl(trimmed, allowLoopback = allowLoopback)
            }
            if (!trimmed.startsWith("{")) return null
            val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
            if (obj.optString("app") != PAIRING_APP_ID) return null
            if (obj.optInt("v", 0) != PAIRING_VERSION) return null
            val host = obj.optString("host").trim()
            val port = obj.optInt("port", -1)
            val token = obj.optString("token").trim()
            val pin = obj.optString("pin").trim()
            val exp = obj.optLong("exp", 0L)
            if (host.isBlank() || port !in 1..65535) return null
            if (!TOKEN_REGEX.matches(token) || !PIN_REGEX.matches(pin) || exp <= System.currentTimeMillis()) return null
            val resolved = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return null
            if (!isPrivateLanAddress(resolved, allowLoopback = allowLoopback)) return null
            return TvPairingPayload(
                host = host,
                port = port,
                token = token.lowercase(Locale.US),
                pin = pin,
                expiresAtEpochMs = exp
            )
        }

        private fun parseWebPairUrl(rawUrl: String, allowLoopback: Boolean): TvPairingPayload? {
            val uri = runCatching { java.net.URI(rawUrl) }.getOrNull() ?: return null
            val host = uri.host?.trim().orEmpty()
            val port = uri.port
            if (host.isBlank() || port !in 1..65535) return null
            val resolved = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return null
            if (!isPrivateLanAddress(resolved, allowLoopback = allowLoopback)) return null
            val params = TvPairingServer.parseFormParams(uri.rawQuery.orEmpty())
            val token = params["token"].orEmpty().trim()
            if (!TOKEN_REGEX.matches(token)) return null
            // PIN may be omitted in QR URLs so the user confirms it from the TV screen.
            val pin = params["pin"].orEmpty().trim().takeIf { PIN_REGEX.matches(it) } ?: "000000"
            val exp = params["exp"]?.toLongOrNull()?.takeIf { it > 0L }
                ?: (System.currentTimeMillis() + TvPairingServer.DEFAULT_TTL_MS)
            if (exp <= System.currentTimeMillis()) return null
            return TvPairingPayload(
                host = host,
                port = port,
                token = token.lowercase(Locale.US),
                pin = pin,
                expiresAtEpochMs = exp
            )
        }
    }
}

sealed class PhonePairSendResult {
    data class Success(val subscriptionName: String, val protocolType: ProtocolType) : PhonePairSendResult()
    data object InvalidPayload : PhonePairSendResult()
    data object ExpiredOrRevoked : PhonePairSendResult()
    data object Unauthorized : PhonePairSendResult()
    data object NotLanAddress : PhonePairSendResult()
    data object PayloadTooLarge : PhonePairSendResult()
    data class NetworkError(val detail: String) : PhonePairSendResult()
}

/**
 * Checks whether [address] belongs to a private RFC1918 or link-local IPv4 LAN range.
 * Loopback is rejected in production and allowed only when explicitly requested by tests.
 */
fun isPrivateLanAddress(address: InetAddress, allowLoopback: Boolean = false): Boolean {
    if (allowLoopback && address.isLoopbackAddress) return true
    if (address !is Inet4Address) return false
    val bytes = address.address
    if (bytes.size != 4) return false
    val b0 = bytes[0].toInt() and 0xFF
    val b1 = bytes[1].toInt() and 0xFF
    return when {
        b0 == 10 -> true // 10.0.0.0/8
        b0 == 172 && b1 in 16..31 -> true // 172.16.0.0/12
        b0 == 192 && b1 == 168 -> true // 192.168.0.0/16
        b0 == 169 && b1 == 254 -> true // 169.254.0.0/16 link-local
        else -> false
    }
}

/**
 * Finds the device's active private LAN IPv4 address for TV pairing QR display.
 */
fun findLanIpv4Address(): String? {
    val candidates = mutableListOf<String>()
    runCatching {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
        while (interfaces.hasMoreElements()) {
            val iface = interfaces.nextElement()
            if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
            val addresses = iface.inetAddresses
            while (addresses.hasMoreElements()) {
                val addr = addresses.nextElement()
                if (addr is Inet4Address && isPrivateLanAddress(addr, allowLoopback = false)) {
                    val host = addr.hostAddress ?: continue
                    if (host.startsWith("192.168.")) return host
                    candidates.add(host)
                }
            }
        }
    }
    return candidates.firstOrNull { it.startsWith("10.") }
        ?: candidates.firstOrNull { it.startsWith("172.") }
        ?: candidates.firstOrNull()
}

/**
 * Temporary local LAN HTTP receiver run by Android TV while the pairing dialog is open.
 *
 * Security controls:
 * - Bound to the TV's private LAN IPv4 address on an ephemeral port (0).
 * - One-time random 128-bit hex token + 6-digit PIN verified with constant-time comparison.
 * - Strict 5-minute TTL expiration and explicit revoke/stop support.
 * - Rejects non-LAN peers, wrong methods/paths, oversized bodies (> 16 KB), and invalid payloads.
 * - Never logs credentials, raw payloads, tokens, or PINs.
 */
class TvPairingServer(
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val allowLoopbackForTest: Boolean = false,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onSubscriptionReceived: ((ImportedSubscriptionPayload) -> Unit)? = null
) {
    private val secureRandom = SecureRandom()
    private val consumedOrRevoked = AtomicBoolean(false)

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var acceptThread: Thread? = null

    @Volatile
    var activePayload: TvPairingPayload? = null
        private set

    fun start(): Result<TvPairingPayload> {
        stop()
        return runCatching {
            val bindIp = if (allowLoopbackForTest) {
                "127.0.0.1"
            } else {
                findLanIpv4Address() ?: error("No private LAN IPv4 network detected")
            }
            val bindAddr = InetAddress.getByName(bindIp)
            val socket = ServerSocket()
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(bindAddr, 0), 8)

            val payload = TvPairingPayload(
                host = bindIp,
                port = socket.localPort,
                token = generateHexToken(16),
                pin = generateSixDigitPin(),
                expiresAtEpochMs = clock() + ttlMs
            )

            consumedOrRevoked.set(false)
            serverSocket = socket
            activePayload = payload

            val thread = Thread({ acceptLoop(socket, payload) }, "nisou4k-tv-pair-srv").apply {
                isDaemon = true
            }
            acceptThread = thread
            thread.start()
            payload
        }
    }

    fun regenerate(): Result<TvPairingPayload> = start()

    fun revoke() {
        consumedOrRevoked.set(true)
        stop()
    }

    fun stop() {
        val sock = serverSocket
        serverSocket = null
        activePayload = null
        runCatching { sock?.close() }
        val thread = acceptThread
        acceptThread = null
        if (thread != null && thread !== Thread.currentThread()) {
            thread.interrupt()
        }
    }

    private fun acceptLoop(socket: ServerSocket, session: TvPairingPayload) {
        while (!socket.isClosed && !Thread.currentThread().isInterrupted) {
            val client = try {
                socket.accept()
            } catch (_: SocketException) {
                break
            } catch (_: Throwable) {
                break
            }
            handleClient(client, session, socket)
        }
    }

    private fun handleClient(client: Socket, session: TvPairingPayload, serverSock: ServerSocket) {
        client.use { sock ->
            runCatching {
                sock.soTimeout = CLIENT_SO_TIMEOUT_MS
                val remoteAddr = sock.inetAddress
                val out = sock.getOutputStream()

                if (remoteAddr == null || !isPrivateLanAddress(remoteAddr, allowLoopbackForTest)) {
                    writeJsonResponse(out, 403, "Forbidden", """{"ok":false,"error":"lan_only"}""")
                    return
                }

                val input = BufferedInputStream(sock.getInputStream())
                val requestLine = readAsciiLine(input, MAX_LINE_BYTES) ?: run {
                    writeJsonResponse(out, 400, "Bad Request", """{"ok":false,"error":"empty_request"}""")
                    return
                }
                val parts = requestLine.trim().split(" ")
                if (parts.size < 2) {
                    writeJsonResponse(out, 400, "Bad Request", """{"ok":false,"error":"malformed_request"}""")
                    return
                }
                val method = parts[0].uppercase(Locale.US)
                val fullTarget = parts[1]
                val path = fullTarget.substringBefore("?")
                val rawQuery = if ('?' in fullTarget) fullTarget.substringAfter("?") else ""

                // 1) GET /pair?token=... -> Mobile browser subscription entry form (works with ANY phone camera!)
                if (method == "GET" && (path == FORM_PATH || path == "/")) {
                    val headers = readHeaders(input) ?: run {
                        writeJsonResponse(out, 400, "Bad Request", """{"ok":false,"error":"bad_headers"}""")
                        return
                    }
                    if (consumedOrRevoked.get() || session.isExpired(clock())) {
                        writeHtmlResponse(out, 410, "Gone", renderStatusHtml("Session Expired", "Please generate a new QR code on your TV.", isError = true))
                        return
                    }
                    val queryParams = parseFormParams(rawQuery)
                    val queryToken = queryParams["token"].orEmpty().trim().ifBlank { headers["x-pair-token"].orEmpty().trim() }
                    if (!constantTimeEquals(queryToken.lowercase(Locale.US), session.token.lowercase(Locale.US))) {
                        writeHtmlResponse(out, 401, "Unauthorized", renderStatusHtml("Invalid Pairing Link", "Scan the QR code shown on your TV again.", isError = true))
                        return
                    }
                    writeHtmlResponse(out, 200, "OK", renderEntryFormHtml(session.token))
                    return
                }

                if (path != PAIR_PATH) {
                    writeJsonResponse(out, 404, "Not Found", """{"ok":false,"error":"not_found"}""")
                    return
                }
                if (method != "POST") {
                    writeJsonResponse(out, 405, "Method Not Allowed", """{"ok":false,"error":"method_not_allowed"}""")
                    return
                }

                val headers = readHeaders(input) ?: run {
                    writeJsonResponse(out, 400, "Bad Request", """{"ok":false,"error":"bad_headers"}""")
                    return
                }

                val contentType = headers["content-type"].orEmpty().lowercase(Locale.US)
                val isFormSubmit = "application/x-www-form-urlencoded" in contentType

                if (consumedOrRevoked.get() || session.isExpired(clock())) {
                    if (isFormSubmit) {
                        writeHtmlResponse(out, 410, "Gone", renderStatusHtml("Session Expired", "Generate a new QR code on your TV and try again.", isError = true))
                    } else {
                        writeJsonResponse(out, 410, "Gone", """{"ok":false,"error":"expired_or_revoked"}""")
                    }
                    return
                }

                val contentLength = headers["content-length"]?.toIntOrNull()
                if (contentLength == null || contentLength < 0) {
                    writeJsonResponse(out, 400, "Bad Request", """{"ok":false,"error":"missing_length"}""")
                    return
                }
                if (contentLength > MAX_BODY_BYTES) {
                    if (isFormSubmit) {
                        writeHtmlResponse(out, 413, "Payload Too Large", renderStatusHtml("Payload Too Large", "Subscription details exceed the 16 KB limit.", isError = true))
                    } else {
                        writeJsonResponse(out, 413, "Payload Too Large", """{"ok":false,"error":"too_large"}""")
                    }
                    return
                }

                val bodyBytes = readExactBytes(input, contentLength) ?: run {
                    writeJsonResponse(out, 400, "Bad Request", """{"ok":false,"error":"incomplete_body"}""")
                    return
                }
                val rawBody = String(bodyBytes, StandardCharsets.UTF_8)

                // Support: (a) HTML form POST from phone browser, (b) JSON wrapper {token, pin, payload}, or (c) X-Pair-* headers + raw payload
                var providedToken = headers["x-pair-token"].orEmpty().trim()
                var providedPin = headers["x-pair-pin"].orEmpty().trim()
                var subscriptionRaw = rawBody

                if (isFormSubmit) {
                    val form = parseFormParams(rawBody)
                    if (providedToken.isBlank()) providedToken = form["token"].orEmpty().trim()
                    if (providedPin.isBlank()) providedPin = form["pin"].orEmpty().trim()
                    subscriptionRaw = buildPayloadFromForm(form)
                } else if (rawBody.trimStart().startsWith("{")) {
                    val obj = runCatching { JSONObject(rawBody) }.getOrNull()
                    if (obj != null && obj.has("payload")) {
                        if (providedToken.isBlank()) providedToken = obj.optString("token").trim()
                        if (providedPin.isBlank()) providedPin = obj.optString("pin").trim()
                        subscriptionRaw = when (val payloadField = obj.opt("payload")) {
                            is JSONObject -> payloadField.toString()
                            is String -> payloadField
                            else -> ""
                        }
                    }
                }

                val tokenOk = constantTimeEquals(
                    providedToken.lowercase(Locale.US),
                    session.token.lowercase(Locale.US)
                )
                val pinOk = constantTimeEquals(providedPin, session.pin)
                if (!tokenOk || !pinOk) {
                    if (isFormSubmit) {
                        writeHtmlResponse(out, 401, "Unauthorized", renderStatusHtml("Invalid PIN", "Check the 6-digit PIN displayed on your TV screen and try again.", isError = true))
                    } else {
                        writeJsonResponse(out, 401, "Unauthorized", """{"ok":false,"error":"unauthorized"}""")
                    }
                    return
                }

                val parsed = QrTransferCodec.parseTransferString(subscriptionRaw)
                if (parsed == null) {
                    if (isFormSubmit) {
                        writeHtmlResponse(out, 400, "Bad Request", renderStatusHtml("Invalid Subscription", "Please enter a valid HTTP/HTTPS server URL or playlist link.", isError = true))
                    } else {
                        writeJsonResponse(out, 400, "Bad Request", """{"ok":false,"error":"invalid_payload"}""")
                    }
                    return
                }

                if (!consumedOrRevoked.compareAndSet(false, true)) {
                    if (isFormSubmit) {
                        writeHtmlResponse(out, 410, "Gone", renderStatusHtml("Already Used", "This pairing session was already completed.", isError = true))
                    } else {
                        writeJsonResponse(out, 410, "Gone", """{"ok":false,"error":"already_used"}""")
                    }
                    return
                }

                if (isFormSubmit) {
                    writeHtmlResponse(
                        out,
                        200,
                        "OK",
                        renderStatusHtml(
                            "Sent to TV!",
                            "\"${escapeHtml(parsed.name)}\" (${escapeHtml(parsed.type.label)}) was delivered to your TV and is syncing now.",
                            isError = false
                        )
                    )
                } else {
                    val ack = JSONObject().apply {
                        put("ok", true)
                        put("name", parsed.name)
                        put("type", parsed.type.name)
                    }.toString()
                    writeJsonResponse(out, 200, "OK", ack)
                }

                Log.i(TAG, "Received paired subscription type=${parsed.type.name}")
                runCatching { serverSock.close() }
                activePayload = null
                onSubscriptionReceived?.invoke(parsed)
            }
        }
    }

    private fun buildPayloadFromForm(form: Map<String, String>): String {
        val rawLink = form["raw_link"].orEmpty().trim()
        val typeStr = form["type"].orEmpty().trim().uppercase(Locale.US)
        val serverUrl = form["url"].orEmpty().trim()
        if (rawLink.isNotBlank() && serverUrl.isBlank()) {
            return rawLink
        }
        val type = ProtocolType.entries.firstOrNull { it.name == typeStr } ?: ProtocolType.XTREAM
        val name = form["name"].orEmpty().trim().ifBlank { "${type.label} Subscription" }
        val user = form["user"].orEmpty().trim()
        val pass = form["pass"].orEmpty()
        val mac = form["mac"].orEmpty().trim()
        return QrTransferCodec.encodePayload(
            name = name,
            type = type,
            serverUrl = serverUrl,
            username = user,
            password = pass,
            macAddress = mac
        )
    }

    private fun renderEntryFormHtml(token: String): String {
        val safeToken = escapeHtml(token)
        return """
            <!DOCTYPE html>
            <html lang="ar" dir="rtl">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width,initial-scale=1">
              <title>NISOU4K · Send Subscription to TV</title>
              <style>
                *{box-sizing:border-box}
                body{margin:0;padding:18px;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;background:linear-gradient(160deg,#081426,#0A2438 55%,#072824);color:#F3F6FA;min-height:100vh}
                .card{max-width:460px;margin:0 auto;background:rgba(13,31,54,.92);border:1px solid rgba(212,175,55,.5);border-radius:20px;padding:20px;box-shadow:0 16px 40px rgba(0,0,0,.45)}
                h1{margin:0 0 4px;font-size:22px;color:#F5D77A;text-align:center}
                p.sub{margin:0 0 18px;font-size:13px;color:#9CE8CE;text-align:center}
                label{display:block;font-size:12px;color:#D8E2EE;margin:10px 0 4px;font-weight:600}
                input,select{width:100%;padding:12px;border-radius:12px;border:1px solid rgba(255,255,255,.22);background:#071222;color:#fff;font-size:15px}
                input:focus,select:focus{outline:none;border-color:#D4AF37}
                .pin{letter-spacing:6px;text-align:center;font-size:20px;font-weight:700;color:#F5D77A}
                .hidden{display:none}
                button{width:100%;margin-top:18px;padding:14px;border:0;border-radius:999px;background:#D4AF37;color:#081426;font-size:16px;font-weight:800;cursor:pointer}
                .note{margin-top:12px;font-size:11px;color:#9BB0C9;text-align:center}
              </style>
            </head>
            <body>
              <div class="card">
                <h1>NISOU4K · TV</h1>
                <p class="sub">أدخل بيانات الاشتراك ثم أرسلها للتلفاز · Enter subscription details</p>
                <form method="POST" action="$PAIR_PATH">
                  <input type="hidden" name="token" value="$safeToken">
                  <label>رمز PIN الظاهر على التلفاز (6 أرقام)</label>
                  <input class="pin" type="text" name="pin" inputmode="numeric" pattern="\d{6}" maxlength="6" placeholder="000000" required>
                  <label>نوع الاشتراك · Protocol</label>
                  <select id="type" name="type">
                    <option value="XTREAM">Xtream Codes</option>
                    <option value="M3U">M3U Link</option>
                    <option value="M3U8">M3U8 (HLS)</option>
                    <option value="STALKER">Stalker / MAG</option>
                  </select>
                  <label>اسم الاشتراك · Name</label>
                  <input type="text" name="name" placeholder="My IPTV">
                  <label>رابط السيرفر أو القائمة · Server / Playlist URL</label>
                  <input type="url" name="url" placeholder="http://example.com:8080" dir="ltr" required>
                  <div id="xtreamFields">
                    <label>اسم المستخدم · Username</label>
                    <input type="text" name="user" dir="ltr" autocomplete="off">
                    <label>كلمة المرور · Password</label>
                    <input type="password" name="pass" dir="ltr" autocomplete="off">
                  </div>
                  <div id="stalkerFields" class="hidden">
                    <label>عنوان MAC · MAC Address</label>
                    <input type="text" name="mac" placeholder="00:1A:79:XX:XX:XX" dir="ltr">
                  </div>
                  <button type="submit">إرسال إلى التلفاز · Send to TV</button>
                </form>
                <p class="note">اتصال محلي مباشر عبر Wi-Fi فقط · Local LAN only</p>
              </div>
              <script>
                var sel=document.getElementById('type');
                function sync(){
                  document.getElementById('xtreamFields').className=sel.value==='XTREAM'?'':'hidden';
                  document.getElementById('stalkerFields').className=sel.value==='STALKER'?'':'hidden';
                }
                sel.addEventListener('change',sync);sync();
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun renderStatusHtml(title: String, message: String, isError: Boolean): String {
        val accent = if (isError) "#FF6B6B" else "#48E5B5"
        return """
            <!DOCTYPE html>
            <html lang="ar" dir="rtl">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width,initial-scale=1">
              <title>NISOU4K · ${escapeHtml(title)}</title>
              <style>
                body{margin:0;padding:24px;display:flex;align-items:center;justify-content:center;min-height:100vh;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;background:linear-gradient(160deg,#081426,#0A2438 55%,#072824);color:#F3F6FA}
                .box{max-width:420px;width:100%;background:rgba(13,31,54,.94);border:1px solid $accent;border-radius:20px;padding:24px;text-align:center}
                h1{margin:0 0 10px;color:$accent;font-size:22px}
                p{margin:0;font-size:15px;line-height:1.5;color:#DCE5EF}
              </style>
            </head>
            <body>
              <div class="box">
                <h1>${escapeHtml(title)}</h1>
                <p>${escapeHtml(message)}</p>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    private fun readHeaders(input: BufferedInputStream): Map<String, String>? {
        val map = LinkedHashMap<String, String>()
        var totalBytes = 0
        var count = 0
        while (true) {
            val line = readAsciiLine(input, MAX_LINE_BYTES) ?: return null
            if (line.isEmpty()) return map
            count++
            totalBytes += line.length
            if (count > MAX_HEADERS || totalBytes > MAX_HEADERS_BYTES) return null
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val key = line.substring(0, idx).trim().lowercase(Locale.US)
            val value = line.substring(idx + 1).trim()
            map[key] = value
        }
    }

    private fun readAsciiLine(input: BufferedInputStream, maxBytes: Int): String? {
        val out = ByteArrayOutputStream(minOf(maxBytes, 128))
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (out.size() == 0) null else out.toString(StandardCharsets.ISO_8859_1.name())
            }
            if (b == '\n'.code) {
                return out.toString(StandardCharsets.ISO_8859_1.name()).removeSuffix("\r")
            }
            if (out.size() >= maxBytes) return null
            out.write(b)
        }
    }

    private fun readExactBytes(input: BufferedInputStream, length: Int): ByteArray? {
        val buf = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buf, offset, length - offset)
            if (read <= 0) return null
            offset += read
        }
        return buf
    }

    private fun writeJsonResponse(out: OutputStream, statusCode: Int, reason: String, json: String) {
        val body = json.toByteArray(StandardCharsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 ").append(statusCode).append(' ').append(reason).append("\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)
        out.write(header)
        out.write(body)
        out.flush()
    }

    private fun writeHtmlResponse(out: OutputStream, statusCode: Int, reason: String, html: String) {
        val body = html.toByteArray(StandardCharsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 ").append(statusCode).append(' ').append(reason).append("\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; form-action 'self'\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)
        out.write(header)
        out.write(body)
        out.flush()
    }

    private fun generateHexToken(numBytes: Int): String {
        val bytes = ByteArray(numBytes)
        secureRandom.nextBytes(bytes)
        val chars = CharArray(numBytes * 2)
        val hex = "0123456789abcdef"
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(chars)
    }

    private fun generateSixDigitPin(): String {
        val value = secureRandom.nextInt(1_000_000)
        return String.format(Locale.US, "%06d", value)
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        return MessageDigest.isEqual(
            a.toByteArray(StandardCharsets.UTF_8),
            b.toByteArray(StandardCharsets.UTF_8)
        )
    }

    companion object {
        private const val TAG = "TvPairingServer"
        const val FORM_PATH = "/pair"
        const val PAIR_PATH = "/pair/subscription"
        const val DEFAULT_TTL_MS = 5 * 60_000L
        const val MAX_BODY_BYTES = 16_384
        private const val MAX_LINE_BYTES = 2048
        private const val MAX_HEADERS = 64
        private const val MAX_HEADERS_BYTES = 8192
        private const val CLIENT_SO_TIMEOUT_MS = 5_000

        internal fun parseFormParams(raw: String): Map<String, String> {
            if (raw.isBlank()) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (pair in raw.split("&")) {
                val idx = pair.indexOf('=')
                if (idx <= 0) continue
                val key = runCatching {
                    java.net.URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                }.getOrDefault("").lowercase(Locale.US)
                val value = runCatching {
                    java.net.URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                }.getOrDefault("")
                if (key.isNotEmpty()) out[key] = value
            }
            return out
        }

        private fun escapeHtml(raw: String): String = buildString(raw.length) {
            for (ch in raw) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    else -> append(ch)
                }
            }
        }
    }
}

/**
 * Phone-side HTTP client that securely delivers a validated subscription payload
 * to a paired TV listening on the same private LAN.
 */
object PhonePairingClient {

    fun sendSubscription(
        pairing: TvPairingPayload,
        rawSubscriptionPayload: String,
        allowLoopbackForTest: Boolean = false,
        connectTimeoutMs: Int = 5_000,
        readTimeoutMs: Int = 8_000,
        nowMs: Long = System.currentTimeMillis()
    ): PhonePairSendResult {
        val parsed = QrTransferCodec.parseTransferString(rawSubscriptionPayload)
            ?: return PhonePairSendResult.InvalidPayload

        if (pairing.isExpired(nowMs)) {
            return PhonePairSendResult.ExpiredOrRevoked
        }

        val resolvedHost = runCatching { InetAddress.getByName(pairing.host) }.getOrNull()
            ?: return PhonePairSendResult.NotLanAddress
        if (!isPrivateLanAddress(resolvedHost, allowLoopback = allowLoopbackForTest)) {
            return PhonePairSendResult.NotLanAddress
        }

        val bodyJson = JSONObject().apply {
            put("token", pairing.token)
            put("pin", pairing.pin)
            put("payload", rawSubscriptionPayload.trim())
        }.toString().toByteArray(StandardCharsets.UTF_8)

        if (bodyJson.size > TvPairingServer.MAX_BODY_BYTES) {
            return PhonePairSendResult.PayloadTooLarge
        }

        var conn: HttpURLConnection? = null
        return try {
            val endpoint = URL("http://${pairing.host}:${pairing.port}${TvPairingServer.PAIR_PATH}")
            conn = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                doOutput = true
                setFixedLengthStreamingMode(bodyJson.size)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("X-Pair-Token", pairing.token)
                setRequestProperty("X-Pair-Pin", pairing.pin)
            }
            conn.outputStream.use { it.write(bodyJson) }
            val code = conn.responseCode
            when (code) {
                200 -> {
                    val respText = runCatching {
                        conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                    }.getOrDefault("")
                    val obj = runCatching { JSONObject(respText) }.getOrNull()
                    val ackName = obj?.optString("name")?.takeIf { it.isNotBlank() } ?: parsed.name
                    val ackTypeName = obj?.optString("type").orEmpty()
                    val ackType = ProtocolType.entries.firstOrNull { it.name.equals(ackTypeName, true) }
                        ?: parsed.type
                    PhonePairSendResult.Success(ackName, ackType)
                }
                401 -> PhonePairSendResult.Unauthorized
                403 -> PhonePairSendResult.NotLanAddress
                410 -> PhonePairSendResult.ExpiredOrRevoked
                413 -> PhonePairSendResult.PayloadTooLarge
                400 -> PhonePairSendResult.InvalidPayload
                else -> PhonePairSendResult.NetworkError("HTTP $code")
            }
        } catch (t: Throwable) {
            PhonePairSendResult.NetworkError(t.message ?: t.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }
}
