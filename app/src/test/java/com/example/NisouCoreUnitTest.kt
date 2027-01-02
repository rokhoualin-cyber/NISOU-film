package com.example

import com.example.core.model.AppSection
import com.example.core.model.BuiltInSubscription
import com.example.core.model.IptvError
import com.example.core.model.MediaType
import com.example.core.model.ProtocolType
import com.example.core.model.VoiceCommandAction
import com.example.core.model.formatDetailDuration
import com.example.core.model.streamFormatLabel
import com.example.core.network.IptvErrorMapper
import com.example.core.network.M3uParser
import com.example.core.network.NisouHttpClient
import com.example.core.network.QrTransferCodec
import com.example.core.network.XtreamClient
import com.example.core.security.RedactedLogger
import com.example.core.security.UpdateVerifier
import com.example.core.voice.VoiceCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class NisouCoreUnitTest {

    @Test
    fun m3uParser_parsesAndCapsSampleAtThree() {
        val sample = """
            #EXTM3U
            #EXTINF:-1 tvg-id="ch1" group-title="AR: Sports",beIN Sports 1 4K
            https://example.org/live/1.m3u8
            #EXTINF:-1 tvg-id="mv1" group-title="Cinema Movies",Atlas Legend 2025
            https://example.org/movie/atlas.mp4
            #EXTINF:-1 tvg-id="sr1" group-title="French Series",Horizon S01E02
            https://example.org/series/horizon_s01e02.mp4
            #EXTINF:-1 tvg-id="ch4" group-title="Kids",Kids Zone
            https://example.org/live/4.m3u8
        """.trimIndent()

        val capped = M3uParser.parse(StringReader(sample), subscriptionId = 42L, maxItems = 3)
        assertEquals(3, capped.size)
        assertEquals("SPORTS", capped[0].sectionTag)
        assertEquals("AR", capped[0].languageTag)
        assertEquals(MediaType.LIVE, capped[0].mediaType)
        assertFalse(capped[0].allowsDownload)

        assertEquals(MediaType.MOVIE, capped[1].mediaType)
        assertEquals(2025, capped[1].year)
        assertTrue(capped[1].allowsDownload)

        assertEquals(MediaType.SERIES, capped[2].mediaType)
        assertEquals("FR", capped[2].languageTag)
    }

    @Test
    fun errorMapper_handlesAllRequiredHttpAndNetworkFailures() {
        assertTrue(IptvErrorMapper.fromHttpCode(401) is IptvError.Unauthorized)
        assertTrue(IptvErrorMapper.fromHttpCode(403) is IptvError.Forbidden)
        assertTrue(IptvErrorMapper.fromHttpCode(404) is IptvError.NotFound)
        assertTrue(IptvErrorMapper.fromHttpCode(429) is IptvError.RateLimited)
        assertTrue(IptvErrorMapper.fromHttpCode(500) is IptvError.ServerError)
        assertTrue(IptvErrorMapper.fromHttpCode(503) is IptvError.ServiceUnavailable503)
        assertTrue(IptvErrorMapper.fromHttpCode(884) is IptvError.WafBlocked)

        assertTrue(IptvErrorMapper.fromThrowable(UnknownHostException()) is IptvError.DnsFailure)
        assertTrue(IptvErrorMapper.fromThrowable(SocketTimeoutException()) is IptvError.SocketTimeout)
        assertTrue(IptvErrorMapper.fromThrowable(SSLHandshakeException("bad cert")) is IptvError.TlsError)
        assertTrue(IptvErrorMapper.fromThrowable(ConnectException()) is IptvError.ServerUnavailable)
        assertTrue(IptvErrorMapper.fromThrowable(SocketException("Connection reset")) is IptvError.ConnectionReset)

        // Never retry auth or WAF blocks endlessly
        assertFalse(IptvErrorMapper.shouldRetry(IptvError.Unauthorized()))
        assertFalse(IptvErrorMapper.shouldRetry(IptvError.Forbidden()))
        assertFalse(IptvErrorMapper.shouldRetry(IptvError.WafBlocked()))
        assertTrue(IptvErrorMapper.shouldRetry(IptvError.Timeout()))
    }

    @Test
    fun redactedLogger_stripsSensitiveCredentials() {
        val raw = "https://panel.test:8443/get.php?username=alice&password=secret123&type=m3u_plus"
        val safe = RedactedLogger.redactUrl(raw)
        assertFalse(safe.contains("secret123"))
        assertFalse(safe.contains("alice"))
        assertTrue(safe.contains("password=***"))

        val xtreamStream = RedactedLogger.redactUrl(
            "http://panel.test:8080/live/alice/secret123/98765.ts"
        )
        assertTrue(xtreamStream.contains("/live/***/***/98765.ts"))
        assertFalse(xtreamStream.contains("alice"))
        assertFalse(xtreamStream.contains("secret123"))

        val rootXtream = RedactedLogger.redactUrl(
            "http://panel.test:8080/alice/secret123/98765.ts"
        )
        assertTrue(rootXtream.contains("/***/***/98765.ts"))
        assertFalse(rootXtream.contains("alice"))
        assertFalse(rootXtream.contains("secret123"))

        val vodStream = RedactedLogger.redactText(
            "Rejected: https://panel.test:8443/movie/bob/pw456/123.mp4"
        )
        assertFalse(vodStream.contains("bob"))
        assertFalse(vodStream.contains("pw456"))
        assertEquals("panel.test:8443", RedactedLogger.extractHostOnly(raw))
    }

    @Test
    fun qrTransferCodec_parsesXtreamAndM3uLinks() {
        val link = "https://host.example/get.php?username=bob&password=pw9&type=m3u_plus"
        val parsedLink = QrTransferCodec.parseTransferString(link)
        assertNotNull(parsedLink)
        assertEquals(ProtocolType.XTREAM, parsedLink!!.type)
        assertEquals("bob", parsedLink.username)
        assertEquals("pw9", parsedLink.password)

        val m3u8 = QrTransferCodec.parseTransferString("https://cdn.example/live.m3u8")
        assertNotNull(m3u8)
        assertEquals(ProtocolType.M3U8, m3u8!!.type)
    }

    @Test
    fun voiceCommandParser_supportsArabicFrenchEnglish() {
        assertEquals(
            VoiceCommandAction.OpenSection(AppSection.SPORTS),
            VoiceCommandParser.parse("افتح الرياضة")
        )
        assertEquals(
            VoiceCommandAction.OpenSection(AppSection.SETTINGS),
            VoiceCommandParser.parse("Ouvrir paramètres")
        )
        assertEquals(
            VoiceCommandAction.OpenSection(AppSection.MOVIES),
            VoiceCommandParser.parse("open movies")
        )
        val search = VoiceCommandParser.parse("ابحث عن عربي") as VoiceCommandAction.SearchQuery
        assertEquals("AR", search.languageFilter)
    }

    @Test
    fun urlValidator_normalizesAndPreservesHttpAndIpv6() {
        assertEquals("http://panel.example.com:8080", NisouHttpClient.normalizeUrl("  panel.example.com:8080/ \u200B"))
        assertEquals("http://192.168.1.5:8000", NisouHttpClient.validateUrl("http://192.168.1.5:8000/").getOrNull())
        assertEquals("https://secure.example.com:8443", NisouHttpClient.validateUrl("https://secure.example.com:8443/").getOrNull())
        assertTrue(NisouHttpClient.validateUrl("http://[::1]:8080").isSuccess)
        assertTrue(NisouHttpClient.validateUrl("file:///data/user/0/test.m3u").isSuccess)
        assertEquals("file:///tmp/test.m3u", NisouHttpClient.validateUrl("file:/tmp/test.m3u").getOrNull())
        assertTrue(NisouHttpClient.validateUrl("file:///").isFailure)
        assertTrue(NisouHttpClient.validateUrl("ftp://invalid.example.com").isFailure)

        val xtream = NisouHttpClient.parseXtreamInput(
            "http://my.panel.tv:25461/get.php?username=demo_user&password=demo_pass&type=m3u_plus"
        ).getOrNull()
        assertNotNull(xtream)
        assertEquals("http://my.panel.tv:25461", xtream!!.serverBaseUrl)
        assertEquals("demo_user", xtream.username)
        assertEquals("demo_pass", xtream.password)
    }

    @Test
    fun macNormalizer_acceptsCommonFormatsAndRejectsInvalid() {
        assertEquals("00:1A:79:AA:BB:CC", NisouHttpClient.normalizeMacAddress("001a79aabbcc"))
        assertEquals("00:1A:79:AA:BB:CC", NisouHttpClient.normalizeMacAddress("00-1A-79-aa-bb-cc"))
        assertEquals("00:1A:79:AA:BB:CC", NisouHttpClient.normalizeMacAddress("00 1a 79 AA BB cc"))
        assertEquals(null, NisouHttpClient.normalizeMacAddress("00:1A:79:ZZ"))
    }

    @Test
    fun errorMapper_explainsHttpsOnPlainHttpPortWithoutDisablingTls() {
        val mismatch = IptvErrorMapper.fromThrowable(
            javax.net.ssl.SSLException("Unexpected response: wrong version number")
        )
        assertTrue(mismatch is IptvError.TlsError)
        assertTrue(mismatch.title.contains("protocol mismatch", ignoreCase = true))
        assertTrue(mismatch.suggestion.contains("HTTPS", ignoreCase = true) ||
            mismatch.suggestion.contains("port", ignoreCase = true))

        val certificate = IptvErrorMapper.fromThrowable(
            SSLHandshakeException("certificate expired")
        )
        assertTrue(certificate is IptvError.TlsError)
        assertTrue(certificate.title.contains("certificate", ignoreCase = true))
    }

    @Test
    fun errorMapper_distinguishesConnectionRefusedAndTimeoutsAndDnsNonExpiry() {
        assertTrue(IptvErrorMapper.fromThrowable(ConnectException("Connection refused")) is IptvError.ConnectionRefused)
        assertTrue(IptvErrorMapper.fromThrowable(SocketTimeoutException("failed to connect")) is IptvError.ConnectTimeout)
        assertTrue(IptvErrorMapper.fromThrowable(SocketTimeoutException("Read timed out")) is IptvError.SocketTimeout)

        val dns = IptvErrorMapper.fromThrowable(UnknownHostException("panel.dead"))
        assertTrue(dns is IptvError.DnsFailure)
        assertTrue(dns.suggestion.contains("NOT", ignoreCase = true))
        assertFalse(IptvErrorMapper.shouldRetry(dns))
        assertFalse(IptvErrorMapper.shouldRetry(IptvError.ConnectionRefused()))
        assertFalse(IptvErrorMapper.shouldRetry(IptvError.TlsError()))
        assertTrue(IptvErrorMapper.shouldRetry(IptvError.SocketTimeout()))
    }

    @Test
    fun versionCompare_works() {
        assertTrue(UpdateVerifier.isNewerVersion("1.0", "1.1"))
        assertFalse(UpdateVerifier.isNewerVersion("1.2.0", "1.1.9"))
    }

    @Test
    fun allTwentyRequiredSectionsExist() {
        assertEquals(22, AppSection.entries.size)
        assertTrue(AppSection.entries.contains(AppSection.KIDS))
        assertTrue(AppSection.entries.contains(AppSection.NISOU_KIDS))
        assertTrue(AppSection.entries.contains(AppSection.FREE_TV))
    }

    @Test
    fun mockDns_resolvesIpv4AndIpv6Separately() {
        val mockBackend = com.example.core.network.DnsLookupBackend { host ->
            assertEquals("8kstronk.online", host)
            listOf(
                java.net.InetAddress.getByName("93.184.216.34"),
                java.net.InetAddress.getByName("2606:2800:220:1:248:1893:25c8:1946")
            )
        }
        val res = NisouHttpClient.diagnoseDns(
            rawUrl = "http://8kstronk.online:8080/get.php",
            customDnsHost = "",
            timeoutSeconds = 3,
            backendOverride = mockBackend
        )
        assertEquals(com.example.core.model.DnsCheckStatus.RESOLVED, res.status)
        assertEquals("8kstronk.online", res.hostname)
        assertEquals(listOf("93.184.216.34"), res.ipv4Addresses)
        assertEquals(1, res.ipv6Addresses.size)
        assertTrue(res.isReachableByDns)
    }

    @Test
    fun mockDns_reportsUnresolvedTimeoutAndAlternateDohSuccess() {
        val failingSystem = com.example.core.network.DnsLookupBackend { host ->
            throw UnknownHostException("Unable to resolve host \"$host\": No address associated with hostname")
        }
        val workingDoh = com.example.core.network.DnsLookupBackend {
            listOf(java.net.InetAddress.getByName("198.51.100.10"))
        }

        val (primary, alternate) = NisouHttpClient.diagnoseWithAlternateDoh(
            rawUrl = "http://8kstronk.online/playlist.m3u",
            primaryDnsConfig = "",
            alternateDohConfig = "1.1.1.1",
            timeoutSeconds = 3,
            primaryBackend = failingSystem,
            alternateBackend = workingDoh
        )
        assertEquals(com.example.core.model.DnsCheckStatus.UNRESOLVED, primary.status)
        assertFalse(primary.isReachableByDns)
        assertNotNull(alternate)
        assertEquals(com.example.core.model.DnsCheckStatus.RESOLVED, alternate!!.status)
        assertEquals(listOf("198.51.100.10"), alternate.ipv4Addresses)

        val timeoutBackend = com.example.core.network.DnsLookupBackend {
            Thread.sleep(3000)
            emptyList()
        }
        val timedOut = NisouHttpClient.diagnoseDns(
            rawUrl = "http://slow.panel.test",
            customDnsHost = "",
            timeoutSeconds = 2,
            backendOverride = timeoutBackend
        )
        assertEquals(com.example.core.model.DnsCheckStatus.TIMEOUT, timedOut.status)
        assertFalse(timedOut.isReachableByDns)
    }

    @Test
    fun errorMapper_noDuplicateTextOnAndroidUnknownHostException() {
        val err = IptvErrorMapper.fromThrowable(
            UnknownHostException("Unable to resolve host \"8kstronk.online\": No address associated with hostname")
        )
        assertTrue(err is IptvError.DnsFailure)
        assertEquals(
            "Unable to resolve host \"8kstronk.online\": No address associated with hostname",
            err.title
        )
        assertFalse(err.title.contains("could not resolve Unable to resolve", ignoreCase = true))
    }

    @Test
    fun dnsMode_resolvesEffectiveConfigCorrectly() {
        assertEquals("", com.example.core.model.UserSettings(dnsMode = com.example.core.model.DnsMode.SYSTEM, customDnsHost = "1.1.1.1").effectiveDnsConfig)
        assertEquals("1.1.1.1", com.example.core.model.UserSettings(dnsMode = com.example.core.model.DnsMode.CLOUDFLARE).effectiveDnsConfig)
        assertEquals("8.8.8.8", com.example.core.model.UserSettings(dnsMode = com.example.core.model.DnsMode.GOOGLE).effectiveDnsConfig)
        assertEquals("9.9.9.9", com.example.core.model.UserSettings(dnsMode = com.example.core.model.DnsMode.QUAD9).effectiveDnsConfig)
        assertEquals(
            "https://dns.custom.example/dns-query",
            com.example.core.model.UserSettings(
                dnsMode = com.example.core.model.DnsMode.CUSTOM,
                customDnsHost = "https://dns.custom.example/dns-query"
            ).effectiveDnsConfig
        )
    }

    @Test
    fun m3uParser_supportsSingleQuotedAttrsExtGrpAndRtmpRtsp() {
        val sample = """
            #EXTM3U
            #EXTINF:-1 tvg-id='s1' group-title='Sports HD',Match 1
            rtmp://stream.example.org/live/match1
            #EXTINF:-1 tvg-id=r2,Doc Channel
            #EXTGRP:Documentaries
            rtsp://cam.example.org:554/doc
        """.trimIndent()

        val items = M3uParser.parse(StringReader(sample), subscriptionId = 9L)
        assertEquals(2, items.size)
        assertEquals("Sports HD", items[0].category)
        assertEquals("rtmp://stream.example.org/live/match1", items[0].streamUrl)
        assertEquals("Documentaries", items[1].category)
        assertEquals("DOCUMENTARIES", items[1].sectionTag)
        assertEquals("rtsp://cam.example.org:554/doc", items[1].streamUrl)
    }

    @Test
    fun xtreamStreamUrls_encodeReservedCredentialsAndKeepLogsRedacted() {
        val username = "alice@example.com"
        val password = "p/a?b#c%+d"
        val url = com.example.core.network.XtreamClient.buildStreamUrl(
            baseUrl = "https://panel.test:8443",
            mediaType = MediaType.LIVE,
            username = username,
            password = password,
            streamId = "55",
            containerExtension = "m3u8"
        )

        assertNotNull(url)
        val streamUrl = requireNotNull(url)
        val rawPath = java.net.URI(streamUrl).rawPath
        assertTrue(rawPath.contains("%2F"))
        assertTrue(rawPath.contains("%3F"))
        assertTrue(rawPath.contains("%23"))
        assertTrue(rawPath.contains("%25"))
        assertEquals(4, rawPath.split('/').count { it.isNotEmpty() })

        val extracted = NisouHttpClient.extractXtreamAccountFromStreamUrl(streamUrl)
        assertNotNull(extracted)
        assertEquals(username, extracted!!.username)
        assertEquals(password, extracted.password)

        val redacted = RedactedLogger.redactUrl(streamUrl)
        assertTrue(redacted.contains("/live/***/***/55.m3u8"))
        assertFalse(redacted.contains("alice"))
        assertFalse(redacted.contains("p%2F"))
    }

    @Test
    fun xtreamClient_extractsSeriesIdFromContainerUrl() {
        val id = com.example.core.network.XtreamClient.extractSeriesIdFromUrl(
            "http://panel.example:8080/series/alice/secret/4521.mp4"
        )
        assertEquals("4521", id)
    }

    @Test
    fun httpClient_appliesPlaylistReadTimeoutAndFallbackUserAgent() {
        var receivedUa = ""
        val server = java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())
        val thread = Thread {
            try {
                server.accept().use { sock ->
                    val reader = sock.getInputStream().bufferedReader()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("User-Agent:", ignoreCase = true)) {
                            receivedUa = line.substringAfter(':').trim()
                        }
                    }
                    val body = "#EXTM3U\n"
                    val response = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body"
                    sock.getOutputStream().write(response.toByteArray())
                    sock.getOutputStream().flush()
                }
            } catch (_: Exception) {
            }
        }
        thread.isDaemon = true
        thread.start()

        try {
            val client = NisouHttpClient.create(
                timeoutSeconds = 12,
                readTimeoutSeconds = 45,
                userAgentOverride = NisouHttpClient.PLAYER_FALLBACK_USER_AGENT
            )
            assertEquals(12_000, client.connectTimeoutMillis)
            assertEquals(45_000, client.readTimeoutMillis)

            val req = okhttp3.Request.Builder()
                .url("http://127.0.0.1:${server.localPort}/test.m3u")
                .build()
            client.newCall(req).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            thread.join(2000)
            assertEquals(NisouHttpClient.PLAYER_FALLBACK_USER_AGENT, receivedUa)
        } finally {
            server.close()
        }
    }

    @Test
    fun errorMapper_handles512And502And503And504And52xWithSnippetsAndRetryAfter() {
        val e512 = IptvErrorMapper.fromHttpCode(512, serverSnippet = "Rate limit exceeded", retryAfterSec = 3)
        assertTrue(e512 is IptvError.ProviderBlockedOrRateLimited512)
        assertEquals("HTTP_512", e512.code)
        assertTrue(e512.title.contains("Rate limit exceeded"))
        assertTrue(IptvErrorMapper.shouldRetry(e512))
        assertTrue(IptvErrorMapper.shouldTryPlayerFallback(e512))
        assertTrue(IptvErrorMapper.isWarningCode(e512.code))
        assertEquals(3000L, IptvErrorMapper.retryDelayMs(e512, 0))

        val e502 = IptvErrorMapper.fromHttpCode(502, serverSnippet = "Bad origin")
        assertTrue(e502 is IptvError.BadGateway502)
        assertEquals("HTTP_502", e502.code)
        assertTrue(IptvErrorMapper.shouldRetry(e502))
        assertTrue(IptvErrorMapper.shouldTryPlayerFallback(e502))
        assertTrue(IptvErrorMapper.isWarningCode(e502.code))

        val e503 = IptvErrorMapper.fromHttpCode(503, serverSnippet = "Maintenance")
        assertTrue(e503 is IptvError.ServiceUnavailable503)
        assertEquals("HTTP_503", e503.code)
        assertTrue(IptvErrorMapper.shouldRetry(e503))

        val e504 = IptvErrorMapper.fromHttpCode(504, serverSnippet = "Origin timeout")
        assertTrue(e504 is IptvError.GatewayTimeout504)
        assertEquals("HTTP_504", e504.code)
        assertTrue(IptvErrorMapper.shouldRetry(e504))

        val e522 = IptvErrorMapper.fromHttpCode(522)
        assertTrue(e522 is IptvError.CloudflareOriginError)
        assertEquals("HTTP_522", e522.code)
        assertTrue(IptvErrorMapper.isWarningCode(e522.code))

        val e406 = IptvErrorMapper.fromHttpCode(406)
        assertTrue(e406 is IptvError.NotAcceptable)
        assertTrue(IptvErrorMapper.shouldTryPlayerFallback(e406))
        assertFalse(IptvErrorMapper.shouldRetry(e406))
        assertFalse(IptvErrorMapper.isWarningCode("HTTP_401"))
    }

    @Test
    fun diagnoseDns_retriesOnceOnTransientTimeoutWithoutChangingHost() {
        val attempts = java.util.concurrent.atomic.AtomicInteger(0)
        val transientBackend = com.example.core.network.DnsLookupBackend { host ->
            assertEquals("premium.pro4ott.com", host)
            if (attempts.incrementAndGet() == 1) {
                throw java.net.SocketTimeoutException("DNS timeout")
            }
            listOf(java.net.InetAddress.getByName("192.142.27.137"))
        }
        val res = NisouHttpClient.diagnoseDns(
            rawUrl = "http://premium.pro4ott.com:2052/get.php",
            customDnsHost = "",
            timeoutSeconds = 3,
            backendOverride = transientBackend
        )
        assertEquals(2, attempts.get())
        assertEquals(com.example.core.model.DnsCheckStatus.RESOLVED, res.status)
        assertEquals("premium.pro4ott.com", res.hostname)
        assertEquals(listOf("192.142.27.137"), res.ipv4Addresses)
    }

    @Test
    fun errorMapper_handles511And885AndDiagnosticCategories() {
        val e511 = IptvErrorMapper.fromHttpCode(511)
        assertEquals("HTTP_511", e511.code)
        assertEquals(511, e511.httpStatusCode)
        assertEquals("AUTH_ERROR", IptvErrorMapper.diagnosticCategory(e511.code))

        val e885 = IptvErrorMapper.fromHttpCode(885)
        assertEquals("HTTP_885", e885.code)
        assertEquals(885, e885.httpStatusCode)
        assertFalse(IptvErrorMapper.shouldRetry(e885))

        assertEquals("DNS_ERROR", IptvErrorMapper.diagnosticCategory("DNS_ERROR"))
        assertEquals("HTTP_512", IptvErrorMapper.diagnosticCategory("HTTP_512"))
        assertEquals("AUTH_ERROR", IptvErrorMapper.diagnosticCategory("HTTP_401", "Auth"))
        assertEquals("AUTH_ERROR", IptvErrorMapper.diagnosticCategory("HTTP_403", "Live"))
        assertEquals("LIVE_ERROR", IptvErrorMapper.diagnosticCategory("EMPTY_PLAYLIST", "Live"))
        assertEquals("LIVE_ERROR", IptvErrorMapper.diagnosticCategory("SOCKET_TIMEOUT", "Live"))
    }

    @Test
    fun redactedLogger_neverLeaksCredentialsInHttpLogs() {
        val captured = mutableListOf<String>()
        RedactedLogger.logSink = { captured.add(it) }
        try {
            RedactedLogger.logHttpEvent(
                stage = "XTREAM",
                rawUrl = "http://premium.pro4ott.com:2052/player_api.php?username=alice_vip&password=super_secret_pw&token=tok99",
                statusCode = 512,
                snippet = "Rejected request for user=alice_vip password=super_secret_pw mac=00:1A:79:AA:BB:CC"
            )
            assertEquals(1, captured.size)
            val line = captured.first()
            assertTrue(line.contains("HTTP 512"))
            assertTrue(line.contains("premium.pro4ott.com:2052"))
            assertFalse(line.contains("super_secret_pw"))
            assertFalse(line.contains("alice_vip"))
            assertFalse(line.contains("tok99"))
            assertFalse(line.contains("00:1A:79:AA:BB:CC"))
        } finally {
            RedactedLogger.logSink = null
        }
    }

    @Test
    fun errorMapper_stopsFallbackAndRetryForHttp456And458PanelRejections() {
        val e456 = IptvErrorMapper.fromHttpCode(456, serverSnippet = "Max connections reached")
        assertTrue(e456 is IptvError.StreamRejected456)
        assertEquals("HTTP_456", e456.code)
        assertEquals(456, e456.httpStatusCode)
        assertTrue(e456.title.contains("Max connections reached"))
        assertFalse(IptvErrorMapper.shouldRetry(e456))
        assertFalse(IptvErrorMapper.shouldTryPlayerFallback(e456))
        assertTrue(IptvErrorMapper.isWarningCode(e456.code))

        val e458 = IptvErrorMapper.fromHttpCode(458)
        assertTrue(e458 is IptvError.StreamRejected456)
        assertEquals("HTTP_458", e458.code)
        assertFalse(IptvErrorMapper.shouldRetry(e458))
        assertFalse(IptvErrorMapper.shouldTryPlayerFallback(e458))
    }

    @Test
    fun alternateXtreamLiveUrl_switchesHlsAndTsOnlyForXtreamLive() {
        assertEquals(
            "http://panel.test:8080/live/alice/secret/12345.ts",
            NisouHttpClient.alternateXtreamLiveUrl("http://panel.test:8080/live/alice/secret/12345.m3u8")
        )
        assertEquals(
            "https://panel.test:8443/live/alice/secret/12345.m3u8?token=abc",
            NisouHttpClient.alternateXtreamLiveUrl("https://panel.test:8443/live/alice/secret/12345.ts?token=abc")
        )
        assertEquals(
            null,
            NisouHttpClient.alternateXtreamLiveUrl("http://panel.test:8080/movie/alice/secret/999.mp4")
        )
        assertEquals(
            null,
            NisouHttpClient.alternateXtreamLiveUrl("http://cdn.test/channel.m3u8")
        )
    }

    @Test
    fun qrTransferCodec_validatesUrlsAliasesAndRejectsNoise() {
        // Reject invalid random strings
        assertEquals(null, QrTransferCodec.parseTransferString("hello.world"))
        assertEquals(null, QrTransferCodec.parseTransferString("   "))

        // Raw + and percent-encoded %2B in credentials must remain literal plus signs.
        val plusCredential = QrTransferCodec.parseTransferString(
            "http://host.test:8080/get.php?username=user+name&password=ab+c%2Bd&type=m3u_plus"
        )
        assertNotNull(plusCredential)
        assertEquals("user+name", plusCredential!!.username)
        assertEquals("ab+c+d", plusCredential.password)

        // Query param aliases (user=/pass=)
        val shortXtream = QrTransferCodec.parseTransferString("http://host.test:8080/get.php?user=u1&pass=p1")
        assertNotNull(shortXtream)
        assertEquals(ProtocolType.XTREAM, shortXtream!!.type)
        assertEquals("u1", shortXtream.username)
        assertEquals("p1", shortXtream.password)

        // UserInfo form (http://user:pass@host:port/...)
        val userInfoXtream = QrTransferCodec.parseTransferString("http://ali:secret@host.test:8080/playlist.m3u")
        assertNotNull(userInfoXtream)
        assertEquals(ProtocolType.XTREAM, userInfoXtream!!.type)
        assertEquals("http://host.test:8080", userInfoXtream.serverUrl)
        assertEquals("ali", userInfoXtream.username)
        assertEquals("secret", userInfoXtream.password)

        // Bare host with port accepted
        val barePort = QrTransferCodec.parseTransferString("panel.test:8080/list.m3u8")
        assertNotNull(barePort)
        assertEquals(ProtocolType.M3U8, barePort!!.type)

        // Ensure query param like tarmac=1 doesn't falsely trigger Stalker when not ?mac= or &mac=
        val notStalker = QrTransferCodec.parseTransferString("http://cdn.test/live/tarmac=1.m3u8")
        assertNotNull(notStalker)
        assertEquals(ProtocolType.M3U8, notStalker!!.type)
    }

    @Test
    fun buildLiveStreamCandidates_buildsOrderedUniqueCandidatesAndSkipsVod() {
        val auto = NisouHttpClient.buildLiveStreamCandidates(
            "http://panel.test:8080/live/alice/secret/12345.m3u8",
            com.example.core.model.StreamFormatPreference.AUTO
        )
        assertEquals(
            listOf(
                "http://panel.test:8080/live/alice/secret/12345.m3u8",
                "http://panel.test:8080/live/alice/secret/12345.ts",
                "http://panel.test:8080/alice/secret/12345.ts",
                "http://panel.test:8080/alice/secret/12345"
            ),
            auto.map { it.first }
        )

        val tsFirst = NisouHttpClient.buildLiveStreamCandidates(
            "http://panel.test:8080/live/alice/secret/12345.m3u8?token=x",
            com.example.core.model.StreamFormatPreference.TS
        )
        assertEquals("http://panel.test:8080/live/alice/secret/12345.ts?token=x", tsFirst.first().first)
        assertEquals("TS", tsFirst.first().second)
        assertTrue(tsFirst.any { it.first == "http://panel.test:8080/alice/secret/12345?token=x" })

        val hlsFirst = NisouHttpClient.buildLiveStreamCandidates(
            "http://panel.test:8080/alice/secret/12345.ts",
            com.example.core.model.StreamFormatPreference.HLS
        )
        assertEquals("http://panel.test:8080/live/alice/secret/12345.m3u8", hlsFirst.first().first)
        assertEquals("HLS", hlsFirst.first().second)

        val vod = NisouHttpClient.buildLiveStreamCandidates("http://panel.test:8080/movie/alice/secret/999.mp4")
        assertEquals(listOf("http://panel.test:8080/movie/alice/secret/999.mp4"), vod.map { it.first })

        val nonXtream = NisouHttpClient.buildLiveStreamCandidates("https://cdn.example.org/channel/master.m3u8")
        assertEquals(listOf("https://cdn.example.org/channel/master.m3u8"), nonXtream.map { it.first })
    }

    @Test
    fun extractXtreamAccountFromStreamUrl_handlesAllFormatsAndIgnoresReserved() {
        val live = NisouHttpClient.extractXtreamAccountFromStreamUrl("http://panel.test:8080/live/u1/p1/55.m3u8")
        assertNotNull(live)
        assertEquals("http://panel.test:8080", live!!.serverBaseUrl)
        assertEquals("u1", live.username)
        assertEquals("p1", live.password)

        val movie = NisouHttpClient.extractXtreamAccountFromStreamUrl("https://panel.test:8443/movie/u2/p2/77.mp4")
        assertNotNull(movie)
        assertEquals("https://panel.test:8443", movie!!.serverBaseUrl)
        assertEquals("u2", movie.username)
        assertEquals("p2", movie.password)

        val root = NisouHttpClient.extractXtreamAccountFromStreamUrl("http://panel.test:8080/u3/p3/999.ts")
        assertNotNull(root)
        assertEquals("u3", root!!.username)
        assertEquals("p3", root.password)

        assertEquals(null, NisouHttpClient.extractXtreamAccountFromStreamUrl("http://panel.test:8080/timeshift/u3/123"))
        assertEquals(null, NisouHttpClient.extractXtreamAccountFromStreamUrl("http://cdn.test/hls/master.m3u8"))
    }

    @Test
    fun m3uParser_capturesExtVlcOptHeadersAndResetsBetweenEntries() {
        val sample = """
            #EXTM3U
            #EXTINF:-1 group-title="Sports",Protected Channel
            #EXTVLCOPT:http-user-agent=TiviMate/4.7.0
            #EXTVLCOPT:http-referrer=https://origin.example/
            #EXTVLCOPT:http-origin=https://origin.example
            http://panel.test:8080/live/u/p/1.m3u8
            #EXTINF:-1 group-title="News",Plain Channel
            http://panel.test:8080/live/u/p/2.m3u8
        """.trimIndent()

        val items = M3uParser.parse(StringReader(sample), subscriptionId = 5L)
        assertEquals(2, items.size)
        assertEquals("TiviMate/4.7.0", items[0].httpHeaders["User-Agent"])
        assertEquals("https://origin.example/", items[0].httpHeaders["Referer"])
        assertEquals("https://origin.example", items[0].httpHeaders["Origin"])
        assertTrue(items[1].httpHeaders.isEmpty())
    }

    @Test
    fun m3uParser_doesNotLeakHeadersFromIncompleteEntry() {
        val sample = """
            #EXTM3U
            #EXTINF:-1 group-title=\"Old\",Incomplete
            #EXTVLCOPT:http-user-agent=OldPlayer/1.0
            #EXTINF:-1 group-title=\"News\",Current Channel
            http://panel.test:8080/live/u/p/2.m3u8
        """.trimIndent()

        val items = M3uParser.parse(StringReader(sample), subscriptionId = 6L)
        assertEquals(1, items.size)
        assertTrue(items.single().httpHeaders.isEmpty())
    }

    @Test
    fun redactHeadersSummary_keepsSafeHeadersAndDropsSecrets() {
        val headers = mapOf(
            "Server" to listOf("nginx/1.24"),
            "Content-Type" to listOf("video/mp2t"),
            "Set-Cookie" to listOf("PHPSESSID=secret123"),
            "Authorization" to listOf("Bearer topsecret"),
            "CF-Ray" to listOf("8abc123-MAD")
        )
        val summary = NisouHttpClient.redactHeadersSummary(headers)
        assertNotNull(summary)
        assertTrue(summary!!.contains("Server: nginx/1.24"))
        assertTrue(summary.contains("Content-Type: video/mp2t"))
        assertTrue(summary.contains("CF-Ray: 8abc123-MAD"))
        assertFalse(summary.contains("secret123"))
        assertFalse(summary.contains("topsecret"))
        assertFalse(summary.contains("Set-Cookie"))
        assertFalse(summary.contains("Authorization"))
    }

    @Test
    fun redactHeadersSummary_handlesNullStatusLineKeyFromMedia3HeadersWithoutCrashing() {
        // Media3 HttpDataSource.InvalidResponseCodeException.headerFields is built from OkHttp
        // headers and contains `null -> ["HTTP/1.1 456 ..."]` for the status line. Accessing it
        // as Map<String, List<String>> crashed with NPE on every failed live channel.
        val raw = hashMapOf<String, List<String>>(
            "Server" to listOf("nginx/1.24"),
            "Content-Type" to listOf("video/mp2t")
        )
        @Suppress("UNCHECKED_CAST")
        (raw as MutableMap<String?, List<String>>)[null] = listOf("HTTP/1.1 456 Rejected")
        @Suppress("UNCHECKED_CAST")
        val withNullKey = raw as Map<String, List<String>>
        val summary = NisouHttpClient.redactHeadersSummary(withNullKey)
        assertNotNull(summary)
        assertTrue(summary!!.contains("Server: nginx/1.24"))
        assertTrue(summary.contains("Content-Type: video/mp2t"))
        assertFalse(summary.contains("HTTP/1.1"))
    }

    @Test
    fun extractMovieIdFromUrl_onlyMatchesXtreamMovieUrls() {
        assertEquals(
            "98765",
            XtreamClient.extractMovieIdFromUrl("http://panel.test:8080/movie/alice/secret/98765.mp4")
        )
        assertEquals(
            "123",
            XtreamClient.extractMovieIdFromUrl("https://panel.test:8443/movie/alice/secret/123.mkv?token=abc")
        )
        assertNull(XtreamClient.extractMovieIdFromUrl("http://panel.test:8080/live/alice/secret/123.ts"))
        assertNull(XtreamClient.extractMovieIdFromUrl("http://panel.test:8080/series/alice/secret/55.mp4"))
        assertNull(XtreamClient.extractMovieIdFromUrl("https://cdn.example/movie/file.mp4"))
    }

    @Test
    fun extractJsonArraySample_readsOnlyRequestedItemsWithStringsAndNesting() {
        val raw = "[ {\"stream_id\":1,\"name\":\"A, } \\\" [ still\"}, " +
            "{\"stream_id\":2,\"tags\":[\"x\",\"y\"]}, {\"stream_id\":3}, {\"stream_id\":4} ]"
        val expected = "[{\"stream_id\":1,\"name\":\"A, } \\\" [ still\"}," +
            "{\"stream_id\":2,\"tags\":[\"x\",\"y\"]},{\"stream_id\":3}]"
        assertEquals(
            expected,
            XtreamClient.extractJsonArraySample(okio.Buffer().writeUtf8(raw), maxItems = 3)
        )
        assertNull(XtreamClient.extractJsonArraySample(okio.Buffer().writeUtf8("[]"), maxItems = 3))
        assertNull(XtreamClient.extractJsonArraySample(okio.Buffer().writeUtf8("{\"user_info\":{}}"), maxItems = 3))
        assertNull(XtreamClient.extractJsonArraySample(okio.Buffer().writeUtf8("[{\"stream_id\":1"), maxItems = 3))
    }

    @Test
    fun builtInSubscription_markersAndUrlNormalization() {
        assertEquals("Noor TV Mine 4K •", BuiltInSubscription.markedName("Noor TV Mine 4K"))
        assertTrue(BuiltInSubscription.isMarkerName("Noor TV Mine 4K •"))
        assertTrue(BuiltInSubscription.isMarkerName("Noor TV Mine 4K"))
        assertTrue(BuiltInSubscription.isMarkerName("Falcon VIP"))
        assertTrue(BuiltInSubscription.isMarkerName("Koko Premium 4K"))
        assertTrue(BuiltInSubscription.isMarkerName("NISOU4K-BUILTIN:legacy"))
        assertFalse(BuiltInSubscription.isMarkerName("NISOU4K •"))
        assertFalse(BuiltInSubscription.isMarkerName("My Family IPTV"))
        assertEquals(
            "http://panel.example:80/get.php?username=u&password=p&type=m3u_plus",
            BuiltInSubscription.normalizeConfiguredUrl(" panel.example:80/get.php?username=u&password=p&type=m3u_plus ")
        )
        assertEquals(
            "https://panel.example/get.php",
            BuiltInSubscription.normalizeConfiguredUrl(" \"https://panel.example/get.php\" ")
        )
        assertEquals("", BuiltInSubscription.normalizeConfiguredUrl("   "))
    }

    @Test
    fun builtInSubscription_displayNameHidesInternalMarker() {
        fun summary(name: String) = com.example.core.model.SubscriptionSummary(
            id = 1L,
            name = name,
            type = ProtocolType.M3U,
            redactedHost = "hidden.example",
            serverUrl = "http://hidden.example/get.php",
            username = "",
            password = "",
            macAddress = "",
            isActive = true,
            status = com.example.core.model.SubscriptionStatus.CONNECTED,
            lastUpdatedEpochMs = 0L
        )
        assertEquals("NISOU4K", BuiltInSubscription.displayName(summary("Noor TV Mine 4K •")))
        assertEquals("NISOU4K", BuiltInSubscription.displayName(summary("Falcon VIP")))
        assertEquals("My IPTV", BuiltInSubscription.displayName(summary("My IPTV")))
    }

    @Test
    fun extractJsonArraySample_respectsRaisedSyncCap() {
        val raw = (1..12).joinToString(prefix = "[", postfix = "]") { "{\"stream_id\":$it}" }
        val result = XtreamClient.extractJsonArraySample(okio.Buffer().writeUtf8(raw), maxItems = 8)
        assertNotNull(result)
        assertEquals(8, Regex("\"stream_id\"").findAll(result!!).count())
        assertTrue(result.startsWith("[{\"stream_id\":1}"))
        assertFalse(result.contains("\"stream_id\":9"))
    }

    @Test
    fun mediaFormatting_labelsContainerAndRuntime() {
        assertEquals("HLS", streamFormatLabel("http://x.test/live/a.m3u8?token=1"))
        assertEquals("MPEG-TS", streamFormatLabel("http://x.test/live/a.ts"))
        assertEquals("MP4", streamFormatLabel("http://x.test/movie/a.mp4"))
        assertEquals("", streamFormatLabel("http://x.test/stream/unknown"))
        assertEquals("45m", formatDetailDuration(45 * 60_000L))
        assertEquals("2h 5m", formatDetailDuration(125 * 60_000L))
        assertEquals("1m", formatDetailDuration(1_000L))
    }

    @Test
    fun buildLiveStreamCandidates_tsInputTriesHlsImmediatelyInAutoMode() {
        val autoFromTs = NisouHttpClient.buildLiveStreamCandidates(
            "http://panel.test:8080/live/alice/secret/12345.ts",
            com.example.core.model.StreamFormatPreference.AUTO
        )
        assertEquals(
            listOf(
                "http://panel.test:8080/live/alice/secret/12345.ts",
                "http://panel.test:8080/live/alice/secret/12345.m3u8",
                "http://panel.test:8080/alice/secret/12345.ts",
                "http://panel.test:8080/alice/secret/12345"
            ),
            autoFromTs.map { it.first }
        )
    }

    @Test
    fun http456RecoveryPlanner_stopsForBlockedOrFullAndRespectsAllowedFormats() {
        val blocked = com.example.core.network.XtreamAccountDiagnostics(
            status = "Expired", activeConnections = 0, maxConnections = 1,
            expiryEpochMs = null, isTrial = false, allowedOutputFormats = listOf("ts")
        )
        val full = com.example.core.network.XtreamAccountDiagnostics(
            status = "Active", activeConnections = 1, maxConnections = 1,
            expiryEpochMs = null, isTrial = false, allowedOutputFormats = listOf("m3u8", "ts")
        )
        val healthy = com.example.core.network.XtreamAccountDiagnostics(
            status = "Active", activeConnections = 0, maxConnections = 1,
            expiryEpochMs = null, isTrial = false, allowedOutputFormats = listOf("ts")
        )
        assertTrue(com.example.player.Http456RecoveryPlanner.shouldStopForDiagnostics(blocked))
        assertTrue(com.example.player.Http456RecoveryPlanner.shouldStopForDiagnostics(full))
        assertFalse(com.example.player.Http456RecoveryPlanner.shouldStopForDiagnostics(healthy))

        val plan = listOf(
            com.example.player.StreamAttemptSpec(
                url = "http://panel.test/live/u/p/1.m3u8",
                userAgent = NisouHttpClient.PLAYER_FALLBACK_USER_AGENT,
                transport = com.example.player.StreamTransport.OKHTTP,
                label = "VLC · HLS",
                forceMimeType = true
            ),
            com.example.player.StreamAttemptSpec(
                url = "http://panel.test/live/u/p/1.ts",
                userAgent = NisouHttpClient.PLAYER_ALT_USER_AGENT,
                transport = com.example.player.StreamTransport.OKHTTP,
                label = "Smarters · TS",
                forceMimeType = false
            ),
            com.example.player.StreamAttemptSpec(
                url = "http://panel.test/u/p/1.ts",
                userAgent = NisouHttpClient.PLAYER_TIVIMATE_USER_AGENT,
                transport = com.example.player.StreamTransport.NATIVE_HTTP,
                label = "Native/TiviMate · Root-TS",
                forceMimeType = false
            )
        )
        // First fallback maximizes diversity: switches container (.m3u8 -> .ts), engine (OkHttp -> Native), and UA (VLC -> TiviMate).
        assertEquals(
            2,
            com.example.player.Http456RecoveryPlanner.nextAttemptIndex(
                plan = plan,
                currentIndex = 0,
                attemptedIndices = setOf(0),
                allowedOutputFormats = listOf("ts")
            )
        )
        assertEquals(
            1,
            com.example.player.Http456RecoveryPlanner.nextAttemptIndex(
                plan = plan,
                currentIndex = 2,
                attemptedIndices = setOf(0, 2),
                allowedOutputFormats = listOf("ts")
            )
        )
        assertNull(
            com.example.player.Http456RecoveryPlanner.nextAttemptIndex(
                plan = plan,
                currentIndex = 1,
                attemptedIndices = setOf(0, 2, 1),
                allowedOutputFormats = listOf("ts")
            )
        )
    }
}
