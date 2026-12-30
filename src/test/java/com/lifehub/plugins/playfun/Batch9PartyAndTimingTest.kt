package com.lifehub.plugins.playfun

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第 9 批：《你画我猜》与《盲表读秒》引擎核心规则与联机信息隔离自检。 */
class Batch9PartyAndTimingTest {

    private val drawEngine = GameCatalog.engine(GameCatalog.ID_DRAWGUESS) as DrawGuessEngine
    private val clockEngine = GameCatalog.engine(GameCatalog.ID_BLINDCLOCK) as BlindClockEngine

    @Test
    fun drawGuessWordBankIsRichAndUnique() {
        assertTrue(DrawGuessEngine.WORDS.size >= 120)
        assertEquals(
            DrawGuessEngine.WORDS.size,
            DrawGuessEngine.WORDS.map { it.word }.toSet().size,
        )
        DrawGuessEngine.WORDS.forEach { w ->
            assertTrue(w.word.isNotBlank())
            assertTrue(w.category.isNotBlank())
            assertTrue(w.hint.isNotBlank())
            assertTrue(w.difficulty in 1..3)
        }
    }

    @Test
    fun drawGuessLanRedactsSecretWordFromGuesserAndSyncsStrokes() {
        var host = drawEngine.startNew(2026L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "0"))
        var guest = drawEngine.startNew(2026L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "1"))

        // 选词阶段：画手看得到 3 个候选词，猜词手看不到候选词
        val hostPickFields = drawEngine.extraFieldValues(host, GameMode.LAN_2P)
        val guestPickFields = drawEngine.extraFieldValues(guest, GameMode.LAN_2P)
        assertTrue(hostPickFields["dg_cands"].orEmpty().isNotBlank())
        assertEquals("", guestPickFields["dg_cands"])
        assertEquals("", guestPickFields["dg_word"])

        // 房主选第 0 个词，同步到猜词手
        val pickStep = drawEngine.handleTap(host, mapOf("token" to "pick:0"), 2_000L)
        assertTrue(pickStep.changed)
        host = pickStep.state
        guest = drawEngine.applyRemoteMove(guest, drawEngine.lastMoveToken(host)!!, 2_000L).state

        val hostDrawFields = drawEngine.extraFieldValues(host, GameMode.LAN_2P)
        val guestDrawFields = drawEngine.extraFieldValues(guest, GameMode.LAN_2P)
        val secretWord = hostDrawFields["dg_word"].orEmpty()
        assertTrue(secretWord.isNotBlank())
        assertEquals("", guestDrawFields["dg_word"])
        assertEquals("", guestDrawFields["dg_hint"])

        // 画手落笔同步，且猜词手不能非法落笔
        val illegalGuestStroke = drawEngine.handleTap(guest, mapOf("token" to "stroke:0.7.0a0b1c1d"), 2_500L)
        assertFalse(illegalGuestStroke.changed)

        val strokeStep = drawEngine.handleTap(host, mapOf("token" to "stroke:1.7.0a0b2c2d4e4f"), 3_000L)
        assertTrue(strokeStep.changed)
        host = strokeStep.state
        guest = drawEngine.applyRemoteMove(guest, drawEngine.lastMoveToken(host)!!, 3_000L).state
        assertEquals("1", drawEngine.extraFieldValues(guest, GameMode.LAN_2P)["dg_s_chunks"])
        assertTrue(drawEngine.extraFieldValues(guest, GameMode.LAN_2P)["dg_s_0"].orEmpty().contains("1.7.0a0b2c2d4e4f"))

        // 猜词手先猜错，再猜对 -> 揭晓并双方加分
        val wrongStep = drawEngine.handleTap(guest, mapOf("token" to "guess:完全不对的词"), 4_000L)
        assertTrue(wrongStep.changed)
        guest = wrongStep.state
        host = drawEngine.applyRemoteMove(host, drawEngine.lastMoveToken(guest)!!, 4_000L).state
        assertEquals(DrawGuessEngine.PHASE_DRAW, drawEngine.decodeBoard(host).phase)

        val rightStep = drawEngine.handleTap(guest, mapOf("token" to "guess:$secretWord"), 5_000L)
        assertTrue(rightStep.changed)
        guest = rightStep.state
        host = drawEngine.applyRemoteMove(host, drawEngine.lastMoveToken(guest)!!, 5_000L).state
        assertEquals(DrawGuessEngine.PHASE_REVEAL, drawEngine.decodeBoard(host).phase)
        assertEquals(secretWord, drawEngine.extraFieldValues(guest, GameMode.LAN_2P)["dg_word"])
        assertTrue(drawEngine.decodeBoard(host).scores[1] > 0)
        assertTrue(drawEngine.decodeBoard(host).scores[0] > 0)

        // 所有下发字段均严格遵守单字段 < 480 字符上限
        drawEngine.extraFieldValues(host, GameMode.LAN_2P).values.forEach { v ->
            assertTrue("字段超长: ${v.length}", v.length <= 480)
        }
    }

    @Test
    fun blindClockLanHidesOpponentUntilBothSubmitAndResolves5Rounds() {
        var host = clockEngine.startNew(999L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "0"))
        var guest = clockEngine.startNew(999L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "1"))

        val targets = clockEngine.decodeBoard(host).rounds.map { it.targetMs }
        assertEquals(5, targets.size)
        assertEquals(targets, clockEngine.decodeBoard(guest).rounds.map { it.targetMs })

        // 第 1 轮：房主先提交，搭档端绝不能看到房主的真实毫秒数（应为 -2）
        val hostStop0 = clockEngine.handleTap(host, mapOf("token" to "stop:0:${targets[0] + 15}"), 4_000L)
        assertTrue(hostStop0.changed)
        host = hostStop0.state
        guest = clockEngine.applyRemoteMove(guest, clockEngine.lastMoveToken(host)!!, 4_000L).state

        val guestRoundsStr = clockEngine.extraFieldValues(guest, GameMode.LAN_2P)["bc_rounds"].orEmpty()
        assertTrue("搭档端应显示房主为保密锁表(-2): $guestRoundsStr", guestRoundsStr.startsWith("${targets[0]},-2,-1"))

        // 搭档提交一个偏差更大的成绩 -> 第 1 轮自动结算，房主胜，切第 2 轮
        val guestStop0 = clockEngine.handleTap(guest, mapOf("token" to "stop:0:${targets[0] + 120}"), 5_000L)
        assertTrue(guestStop0.changed)
        guest = guestStop0.state
        host = clockEngine.applyRemoteMove(host, clockEngine.lastMoveToken(guest)!!, 5_000L).state
        assertEquals(1, clockEngine.decodeBoard(host).currentRound)
        assertEquals(0, clockEngine.decodeBoard(host).rounds[0].winner())

        // 跑完剩余 4 轮，房主 4:1 获胜
        for (r in 1..4) {
            val t = targets[r]
            val hMs = if (r == 2) t + 200 else t + 20
            val gMs = if (r == 2) t + 10 else t + 90
            val hs = clockEngine.handleTap(host, mapOf("token" to "stop:$r:$hMs"), 10_000L + r * 2000L)
            host = hs.state
            guest = clockEngine.applyRemoteMove(guest, clockEngine.lastMoveToken(host)!!, 10_000L + r * 2000L).state
            val gs = clockEngine.handleTap(guest, mapOf("token" to "stop:$r:$gMs"), 11_000L + r * 2000L)
            guest = gs.state
            host = clockEngine.applyRemoteMove(host, clockEngine.lastMoveToken(guest)!!, 11_000L + r * 2000L).state
        }

        assertTrue(host.finished)
        assertTrue(guest.finished)
        assertEquals(HistoryResult.WIN, host.result)
        assertEquals(HistoryResult.LOSE, guest.result)
    }
}
