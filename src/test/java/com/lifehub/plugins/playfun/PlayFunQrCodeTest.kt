package com.lifehub.plugins.playfun

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayFunQrCodeTest {

    @Test
    fun encodeAndParseRoundTrip() {
        val payload = PlayFunQrCode.encode(
            host = "10.142.8.240",
            port = 46471,
            gameId = GameCatalog.ID_2048,
            boardSize = 5,
        )
        assertEquals(
            "lifehub://playfun/join?host=10.142.8.240&port=46471&game=2048&size=5x5",
            payload,
        )
        val target = PlayFunQrCode.parse(payload)
        assertEquals("10.142.8.240", target?.host)
        assertEquals(46471, target?.port)
        assertEquals(GameCatalog.ID_2048, target?.gameId)
        assertEquals(5, target?.boardSize)
    }

    @Test
    fun legacyRaceIdAndMissingSizeFallBackSafely() {
        val legacy = PlayFunQrCode.encode("192.168.43.1", 19090, GameCatalog.LEGACY_ID_2048_RACE, 4)
        assertEquals(
            "lifehub://playfun/join?host=192.168.43.1&port=19090&game=2048&size=4x4",
            legacy,
        )
        val target = PlayFunQrCode.parse("lifehub://playfun/join?host=192.168.43.1&port=19090")
        assertEquals(GameCatalog.ID_2048, target?.gameId)
        assertNull(target?.boardSize)
        assertEquals("192.168.43.1", target?.host)
        assertEquals(19090, target?.port)
    }

    @Test
    fun rejectsForeignOrBrokenPayloads() {
        assertNull(PlayFunQrCode.parse(null))
        assertNull(PlayFunQrCode.parse(""))
        assertNull(PlayFunQrCode.parse("https://example.com/join?host=1.2.3.4&port=80"))
        assertNull(PlayFunQrCode.parse("lifehub://playfun/other?host=1.2.3.4&port=80"))
        assertNull(PlayFunQrCode.parse("lifehub://playfun/join?host=1.2.3.4&port=99999"))
        assertNull(PlayFunQrCode.parse("lifehub://playfun/join?host=1.2.3.4&port=abc"))
        assertNull(PlayFunQrCode.parse("lifehub://playfun/join?host=bad%20host&port=8080"))
        assertNull(PlayFunQrCode.parse("lifehub://playfun/join?port=8080"))
        assertNull(PlayFunQrCode.parse("lifehub://playfun/join?host=1.2.3.4&port=80&game=unknown"))
    }
}
