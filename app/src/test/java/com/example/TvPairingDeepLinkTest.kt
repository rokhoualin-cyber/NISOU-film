package com.example

import com.example.core.network.TvPairingPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TvPairingDeepLinkTest {

    @Test
    fun phoneCameraDeepLink_roundTripsAndRejectsExpiredOrForeignPayloads() {
        val payload = TvPairingPayload(
            host = "192.168.1.20",
            port = 43127,
            token = "0123456789abcdef0123456789abcdef",
            pin = "483920",
            expiresAtEpochMs = System.currentTimeMillis() + 60_000L
        )

        val decoded = TvPairingPayload.parse(payload.toPhoneLaunchUri())
        assertNotNull(decoded)
        assertEquals(payload.host, decoded!!.host)
        assertEquals(payload.port, decoded.port)
        assertEquals(payload.token, decoded.token)
        assertEquals(payload.pin, decoded.pin)

        val expired = payload.copy(expiresAtEpochMs = System.currentTimeMillis() - 1L)
        assertNull(TvPairingPayload.parse(expired.toPhoneLaunchUri()))
        assertNull(TvPairingPayload.parse("nisou4k://pair?data=not-a-payload"))
    }
}
