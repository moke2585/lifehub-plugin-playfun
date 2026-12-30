package com.lifehub.plugins.playfun

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第 10 批：两款 2D 动作肉鸽《余烬守夜》与《灰烬地牢》引擎逻辑与联机生存竞速自检。 */
class Batch10RoguelikesTest {

    private val emberEngine = GameCatalog.engine(GameCatalog.ID_EMBERSTORM) as EmberstormEngine
    private val ashEngine = GameCatalog.engine(GameCatalog.ID_ASHCRYPT) as AshcryptEngine

    @Test
    fun emberstormLanSurvivalRaceResolvesWhenSurvivorOutlastsFallenOpponent() {
        var host = emberEngine.startNew(20261230L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "0"))
        var guest = emberEngine.startNew(20261230L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "1"))

        // 房主先上报存活 42 秒心跳
        val hb1 = emberEngine.handleTap(host, mapOf("token" to "hb:42:35:4:80"), 43_000L)
        assertTrue(hb1.changed)
        host = hb1.state
        guest = emberEngine.applyRemoteMove(guest, emberEngine.lastMoveToken(host)!!, 43_000L).state
        assertFalse(host.finished)
        assertFalse(guest.finished)

        // 搭档在第 45 秒阵亡
        val guestDead = emberEngine.handleTap(guest, mapOf("token" to "dead:45:38:4"), 46_000L)
        assertTrue(guestDead.changed)
        guest = guestDead.state
        host = emberEngine.applyRemoteMove(host, emberEngine.lastMoveToken(guest)!!, 46_000L).state
        // 房主上次心跳是 42s <= 45s，尚未超过搭档，因此仍在进行
        assertFalse(host.finished)
        assertFalse(guest.finished)

        // 房主撑到 48 秒心跳 -> 严格反超 45 秒，双方立即结算：房主 WIN，搭档 LOSE！
        val hostOutlast = emberEngine.handleTap(host, mapOf("token" to "hb:48:44:5:62"), 49_000L)
        assertTrue(hostOutlast.changed)
        host = hostOutlast.state
        guest = emberEngine.applyRemoteMove(guest, emberEngine.lastMoveToken(host)!!, 49_000L).state

        assertTrue(host.finished)
        assertTrue(guest.finished)
        assertEquals(HistoryResult.WIN, host.result)
        assertEquals(HistoryResult.LOSE, guest.result)
        assertEquals(48, host.score)
        assertEquals(45, guest.score)
    }

    @Test
    fun ashcryptEngineInitializesModesAndStatsCleanly() {
        val solo = ashEngine.startNew(777L, 1_000L, mapOf("mode" to "SINGLE"))
        val coop = ashEngine.startNew(777L, 1_000L, mapOf("mode" to "LOCAL_2P"))
        assertEquals("single", ashEngine.extraFieldValues(solo, GameMode.SINGLE)["ac_mode"])
        assertEquals("local_2p", ashEngine.extraFieldValues(coop, GameMode.LOCAL_2P)["ac_mode"])
        assertEquals("777", ashEngine.extraFieldValues(solo, GameMode.SINGLE)["ac_seed"])

        val stats = ashEngine.statsFor(
            listOf(
                HistoryRecord(
                    id = "r1",
                    gameId = GameCatalog.ID_ASHCRYPT,
                    mode = GameMode.LOCAL_2P,
                    category = GameCategory.ARCADE,
                    result = HistoryResult.WIN,
                    score = 18,
                    maxTile = 3,
                    steps = 45,
                    durationSec = 320,
                    playedAt = 2_000L,
                ),
            ),
            AshcryptEngine.STATS_KEY,
        )
        assertEquals("1", stats.first { it.key == BOARD_STAT_WINS }.value)
        assertEquals("18 间", stats.first { it.key == "best_rooms" }.value)
    }

    @Test
    fun realtimeBusChunksLongFramesWithoutStorageIoAndLanCoopSettlesBothEnds() {
        PlayFunRealtimeBus.clear()
        val sample = "h|" + "x".repeat(920)
        PlayFunRealtimeBus.publishIncoming(GameCatalog.ID_ASHCRYPT, sample)
        val fields = PlayFunRealtimeBus.fieldsFor(GameCatalog.ID_ASHCRYPT)
        assertEquals("3", fields["rt_n"])
        assertTrue(fields["rt_seq"]!!.toLong() > 0L)
        fields.values.forEach { v -> assertTrue("字段超长: ${v.length}", v.length <= 440) }
        val rebuilt = (0 until 3).joinToString("") { fields["rt_$it"].orEmpty() }
        assertEquals(sample, rebuilt)
        PlayFunRealtimeBus.clear()

        // 灰烬地牢 LAN 双机合作通关同步结算
        var ashHost = ashEngine.startNew(888L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "0"))
        var ashGuest = ashEngine.startNew(888L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "1"))
        val fin = ashEngine.handleTap(ashHost, mapOf("token" to "finish:WIN:18:62:3"), 300_000L)
        assertTrue(fin.changed)
        ashHost = fin.state
        ashGuest = ashEngine.applyRemoteMove(ashGuest, ashEngine.lastMoveToken(ashHost)!!, 300_000L).state
        assertTrue(ashHost.finished)
        assertTrue(ashGuest.finished)
        assertEquals(HistoryResult.WIN, ashHost.result)
        assertEquals(HistoryResult.WIN, ashGuest.result)

        // 余烬守夜 LAN 双机实时合作结算
        var emHost = emberEngine.startNew(888L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "0"))
        var emGuest = emberEngine.startNew(888L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "1"))
        val emFin = emberEngine.handleTap(emHost, mapOf("token" to "coop_done:210:145:9"), 211_000L)
        assertTrue(emFin.changed)
        emHost = emFin.state
        emGuest = emberEngine.applyRemoteMove(emGuest, emberEngine.lastMoveToken(emHost)!!, 211_000L).state
        assertTrue(emHost.finished)
        assertTrue(emGuest.finished)
        assertEquals(HistoryResult.WIN, emHost.result)
        assertEquals(HistoryResult.WIN, emGuest.result)
    }
}
