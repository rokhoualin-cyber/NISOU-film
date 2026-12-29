package com.example

import com.example.core.model.AppSection
import com.example.core.model.IptvError
import com.example.core.model.MediaType
import com.example.core.model.ProtocolType
import com.example.core.model.VoiceCommandAction
import com.example.core.network.IptvErrorMapper
import com.example.core.network.M3uParser
import com.example.core.network.NisouHttpClient
import com.example.core.network.QrTransferCodec
import com.example.core.security.RedactedLogger
import com.example.core.security.UpdateVerifier
import com.example.core.voice.VoiceCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
        assertTrue(IptvErrorMapper.fromHttpCode(503) is IptvError.ServerError)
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
        assertEquals(20, AppSection.entries.size)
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
    fun xtreamClient_extractsSeriesIdFromContainerUrl() {
        val id = com.example.core.network.XtreamClient.extractSeriesIdFromUrl(
            "http://panel.example:8080/series/alice/secret/4521.mp4"
        )
        assertEquals("4521", id)
    }
}
