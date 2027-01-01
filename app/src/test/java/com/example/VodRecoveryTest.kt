package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.network.NisouHttpClient
import com.example.player.CachedVodRecovery
import com.example.player.Http406VodRecoveryPlanner
import com.example.player.StreamAttemptSpec
import com.example.player.StreamTransport
import com.example.player.VodRecoveryCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VodRecoveryTest {

    @Test
    fun buildCandidates_keepsMovieIdentityAndQueryAndStaysBounded() {
        val original = "http://panel.test:8080/movie/alice/secret/123.mp4?token=abc&x=1#top"
        val candidates = Http406VodRecoveryPlanner.buildCandidates(original)

        assertEquals(1 + Http406VodRecoveryPlanner.MAX_FALLBACK_ATTEMPTS, candidates.size)
        assertEquals(original, candidates.first().first)

        val extensions = candidates.map { candidate ->
            candidate.first.substringBefore("?").substringAfterLast(".").lowercase()
        }
        assertEquals(candidates.size, extensions.distinct().size)
        assertTrue("mp4" == extensions.first())
        candidates.forEach { (url, _) ->
            assertTrue(url.startsWith("http://panel.test:8080/movie/alice/secret/123."))
            assertTrue(url.endsWith("?token=abc&x=1#top"))
        }
    }

    @Test
    fun buildCandidates_addsExtensionWhenMovieUrlHasNone() {
        val original = "https://panel.test/movie/alice/secret/123"
        val candidates = Http406VodRecoveryPlanner.buildCandidates(original)

        assertEquals(1 + Http406VodRecoveryPlanner.MAX_FALLBACK_ATTEMPTS, candidates.size)
        assertEquals(original, candidates.first().first)
        assertTrue(candidates.drop(1).all { it.first.startsWith("https://panel.test/movie/alice/secret/123.") })
    }

    @Test
    fun buildCandidates_preservesReverseProxyBasePathAndRejectsNonMovieShapes() {
        val prefixed = "https://panel.test/iptv/movie/alice/secret/123.mkv"
        val candidates = Http406VodRecoveryPlanner.buildCandidates(prefixed)
        assertEquals(1 + Http406VodRecoveryPlanner.MAX_FALLBACK_ATTEMPTS, candidates.size)
        assertEquals(prefixed, candidates.first().first)
        assertTrue(candidates.drop(1).all {
            it.first.startsWith("https://panel.test/iptv/movie/alice/secret/123.") && it.first != prefixed
        })

        listOf(
            "https://cdn.example.org/movie/alice/secret/123/segment.mp4",
            "https://cdn.example.org/play/movie/token/123.mp4",
            "https://cdn.example.org/play/movie/.mp4"
        ).forEach { url ->
            val result = Http406VodRecoveryPlanner.buildCandidates(url)
            assertEquals(listOf(url to "VOD"), result)
        }
    }

    @Test
    fun buildCandidates_neverRewritesLiveSeriesOrStalkerUrls() {
        val untouched = listOf(
            "http://panel.test:8080/live/alice/secret/123.ts",
            "http://panel.test:8080/series/alice/secret/123.mp4",
            "http://panel.test:8080/live/alice/secret/123.m3u8",
            "https://cdn.example.org/channel/master.m3u8",
            "http://portal.test/portal.php?type=itv&cmd=create_link"
        )
        untouched.forEach { url ->
            val result = Http406VodRecoveryPlanner.buildCandidates(url)
            assertEquals(1, result.size)
            assertEquals(url, result.first().first)
            assertEquals("VOD", result.first().second)
        }
    }

    @Test
    fun nextAttemptIndex_skipsAttemptedAndRespectsMaxFallbackAttempts() {
        val specs = (0..4).map { index ->
            StreamAttemptSpec(
                url = "http://panel.test/movie/alice/secret/123.e$index",
                userAgent = "UA-$index",
                transport = StreamTransport.OKHTTP,
                label = "spec-$index",
                forceMimeType = false
            )
        }
        assertEquals(1, Http406VodRecoveryPlanner.nextAttemptIndex(specs, setOf(0)))
        assertEquals(2, Http406VodRecoveryPlanner.nextAttemptIndex(specs, setOf(0, 1)))
        assertEquals(3, Http406VodRecoveryPlanner.nextAttemptIndex(specs, setOf(0, 1, 2)))
        assertNull(Http406VodRecoveryPlanner.nextAttemptIndex(specs, setOf(0, 1, 2, 3)))
        assertNull(Http406VodRecoveryPlanner.nextAttemptIndex(emptyList(), emptySet()))
    }

    @Test
    fun nextAttemptIndex_supportsBoundedSameUrlUaAndTransportFallbacks() {
        val originalUrl = "https://panel.test/live/alice/secret/42.ts"
        val specs = listOf(
            StreamAttemptSpec(originalUrl, "VLC", StreamTransport.OKHTTP, "primary", true),
            StreamAttemptSpec(originalUrl, "Smarters", StreamTransport.OKHTTP, "alternate UA", false),
            StreamAttemptSpec(originalUrl, "TiviMate", StreamTransport.NATIVE_HTTP, "native", false),
            StreamAttemptSpec(originalUrl, "FFmpeg", StreamTransport.NATIVE_HTTP, "native alt UA", false)
        )
        assertEquals(1, Http406VodRecoveryPlanner.nextAttemptIndex(specs, setOf(0)))
        assertEquals(2, Http406VodRecoveryPlanner.nextAttemptIndex(specs, setOf(0, 1)))
        assertEquals(3, Http406VodRecoveryPlanner.nextAttemptIndex(specs, setOf(0, 1, 2)))
        assertNull(Http406VodRecoveryPlanner.nextAttemptIndex(specs, setOf(0, 1, 2, 3)))
        assertTrue(specs.all { it.url == originalUrl })
    }

    @Test
    fun cache_persistsAndReordersExactSuccessfulRecipeIncludingUserAgentAndTransport() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences(VodRecoveryCache.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val original = "http://panel.test:8080/movie/alice/secret/123.mp4"
        val specs = listOf(
            StreamAttemptSpec(original, "VLC/3.0.20 LibVLC/3.0.20", StreamTransport.OKHTTP, "VLC", true),
            StreamAttemptSpec(original.replace(".mp4", ".mkv"), "IPTVSmartersPlayer", StreamTransport.OKHTTP, "Smarters", false),
            StreamAttemptSpec(original.replace(".mp4", ".m3u8"), "TiviMate/4.7.0", StreamTransport.NATIVE_HTTP, "TiviMate", false),
            StreamAttemptSpec(original.replace(".mp4", ".ts"), "Lavf/60.3.100", StreamTransport.NATIVE_HTTP, "FFmpeg", false)
        )

        VodRecoveryCache.write(prefs, original, specs[2])
        val cached = VodRecoveryCache.read(prefs, original)
        assertNotNull(cached)
        assertEquals(specs[2].url, cached!!.url)
        assertEquals(specs[2].userAgent, cached.userAgent)
        assertEquals(StreamTransport.NATIVE_HTTP.name, cached.transport)

        val reordered = VodRecoveryCache.reorder(specs, cached)
        assertEquals(specs[2], reordered.first())
        assertEquals(specs.size, reordered.size)
        assertEquals(specs.toSet(), reordered.toSet())

        // A stale UA no longer matches the exact saved recipe: keep the deterministic order.
        val mismatched = cached.copy(userAgent = "SomeOtherUA")
        assertEquals(specs, VodRecoveryCache.reorder(specs, mismatched))
    }

    @Test
    fun cache_readsLegacyUrlOnlyEntriesAndPromotesByUrl() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences(VodRecoveryCache.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val original = "http://panel.test:8080/movie/alice/secret/123.mp4"
        val alt = original.replace(".mp4", ".mkv")
        prefs.edit().putString(VodRecoveryCache.keyFor(original), alt).commit()

        val cached = VodRecoveryCache.read(prefs, original)
        assertNotNull(cached)
        assertEquals(alt, cached!!.url)
        assertNull(cached.userAgent)
        assertNull(cached.transport)

        val specs = listOf(
            StreamAttemptSpec(original, "UA1", StreamTransport.OKHTTP, "one", true),
            StreamAttemptSpec(alt, "UA2", StreamTransport.NATIVE_HTTP, "two", false)
        )
        assertEquals(alt, VodRecoveryCache.reorder(specs, CachedVodRecovery(alt)).first().url)
        assertEquals(specs, VodRecoveryCache.reorder(specs, CachedVodRecovery("http://other/movie/a/b/999.mp4")))
    }

    @Test
    fun plannerCoordinatesWithKnownUserAgentPresets() {
        val original = "http://panel.test:8080/movie/alice/secret/123.mp4"
        val candidates = Http406VodRecoveryPlanner.buildCandidates(original)
        val mapped = candidates.mapIndexed { index, (url, _) ->
            StreamAttemptSpec(
                url = url,
                userAgent = listOf(
                    NisouHttpClient.PLAYER_FALLBACK_USER_AGENT,
                    NisouHttpClient.PLAYER_ALT_USER_AGENT,
                    NisouHttpClient.PLAYER_TIVIMATE_USER_AGENT,
                    NisouHttpClient.PLAYER_FFMPEG_USER_AGENT
                )[index],
                transport = if (index < 2) StreamTransport.OKHTTP else StreamTransport.NATIVE_HTTP,
                label = "spec-$index",
                forceMimeType = index == 0
            )
        }
        assertEquals(4, mapped.map { it.userAgent }.distinct().size)
        assertEquals(2, mapped.count { it.transport == StreamTransport.OKHTTP })
        assertEquals(2, mapped.count { it.transport == StreamTransport.NATIVE_HTTP })
    }
}
