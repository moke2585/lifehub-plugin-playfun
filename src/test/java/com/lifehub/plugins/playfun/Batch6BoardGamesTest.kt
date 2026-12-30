package com.lifehub.plugins.playfun

import java.util.Locale
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 经典桌游第 1 批（《宝石播棋》《快艇骰子》）单元测试、LAN 同步与第 5.5 层 AI 难度校准测试。
 */
class Batch6BoardGamesTest {

    @Test
    fun mancalaExtraTurnCaptureEndgameAndLanSync() {
        val engine = GameCatalog.engine(GameCatalog.ID_MANCALA) as MancalaEngine

        // 1. 末粒入库连走：初始第 2 槽(index=2) 含 4 颗，播撒到 3,4,5,6(宝库) -> 连走！
        val s0 = engine.startNew(1L, 1_000L, mapOf("mode" to "LOCAL_2P"))
        val s1 = engine.handleAction(s0, PLAYFUN_ACTION_TAP, mapOf("kind" to "sow", "pit" to "2"), 1_500L)
        assertTrue(s1.changed)
        val b1 = engine.decodeBoard(s1.state)
        assertEquals(0, b1.turn)
        assertTrue("末粒进宝库应触发连走", b1.lastExtra)
        assertEquals(1, b1.pits[MancalaEngine.P0_STORE])
        assertEquals(48, b1.pits.sum())

        // 2. 空槽截胡：构造 P0 槽 0 有 1 颗、槽 1 为空、对面槽 11 有 6 颗
        val customBoard = MancalaEngine.Board(
            pits = listOf(1, 0, 2, 0, 0, 0, 10, 0, 0, 0, 0, 6, 2, 10),
            turn = 0,
        )
        val captured = engine.applyToken(customBoard, "sow:0")!!
        assertEquals("应截胡对面 6 颗 + 己方 1 颗 = 7 颗", 7, captured.lastCaptured)
        assertEquals(17, captured.pits[MancalaEngine.P0_STORE])
        assertEquals(0, captured.pits[1])
        assertEquals(0, captured.pits[11])
        assertEquals(1, captured.turn)

        // 3. LAN 双机完整对局同步 + 宝石总数 48 守恒
        var host = engine.startNew(99L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "0"))
        var guest = engine.startNew(99L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "1"))
        val rng = Random(42L)
        var guard = 0
        while (!host.finished && guard++ < 120) {
            val b = engine.decodeBoard(host)
            assertEquals(48, b.pits.sum())
            val legal = engine.legalPits(b, b.turn)
            val pick = legal[rng.nextInt(legal.size)]
            if (b.turn == 0) {
                host = engine.handleAction(host, PLAYFUN_ACTION_TAP, mapOf("kind" to "sow", "pit" to pick.toString()), 2_000L + guard * 100L).state
                guest = engine.applyRemoteMove(guest, engine.lastMoveToken(host), 2_050L + guard * 100L).state
            } else {
                guest = engine.handleAction(guest, PLAYFUN_ACTION_TAP, mapOf("kind" to "sow", "pit" to pick.toString()), 2_000L + guard * 100L).state
                host = engine.applyRemoteMove(host, engine.lastMoveToken(guest), 2_050L + guard * 100L).state
            }
        }
        assertTrue("LAN 播棋双机都应完赛", host.finished && guest.finished)
        assertEquals(engine.decodeBoard(host).pits, engine.decodeBoard(guest).pits)
        assertEquals(48, engine.decodeBoard(host).pits[MancalaEngine.P0_STORE] + engine.decodeBoard(host).pits[MancalaEngine.P1_STORE])
    }

    @Test
    fun mancalaThreeTierAiDifficultyCalibration() {
        val engine = GameCatalog.engine(GameCatalog.ID_MANCALA) as MancalaEngine
        fun runTier(tier: Int, games: Int): Double {
            var aiWins = 0
            for (seed in 1..games) {
                val rng = Random(seed * 911L + tier * 31L)
                var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
                var guard = 0
                while (!state.finished && guard++ < 120) {
                    val b = engine.decodeBoard(state)
                    val legal = engine.legalPits(b, 0)
                    val pit = when (tier) {
                        0 -> legal[rng.nextInt(legal.size)]
                        1 -> if (rng.nextBoolean()) pickGreedyMancalaPit(engine, b, legal) else legal[rng.nextInt(legal.size)]
                        else -> pickGreedyMancalaPit(engine, b, legal)
                    }
                    state = engine.handleAction(state, PLAYFUN_ACTION_TAP, mapOf("kind" to "sow", "pit" to pit.toString()), 1_000L + guard * 200L).state
                }
                assertTrue("播棋单人局应完赛", state.finished)
                if (engine.decodeBoard(state).outcome == 1) aiWins++
            }
            return aiWins * 100.0 / games
        }

        val r = runTier(0, 20)
        val c = runTier(1, 20)
        val t = runTier(2, 20)
        println(String.format(Locale.US, "[Difficulty] 宝石播棋 AI胜率: vsRandom=%.0f%%, vsCasual=%.0f%%, vsTactical=%.0f%%", r, c, t))
        assertTrue("播棋 AI 对随机应显著占优 (实际 $r%)", r >= 75.0)
    }

    private fun pickGreedyMancalaPit(engine: MancalaEngine, b: MancalaEngine.Board, legal: List<Int>): Int =
        legal.maxByOrNull { p ->
            val after = engine.applyToken(b, "sow:$p")!!
            (after.pits[MancalaEngine.P0_STORE] - b.pits[MancalaEngine.P0_STORE]) * 3 +
                (if (after.lastExtra) 5 else 0) + after.lastCaptured * 2
        }!!

    @Test
    fun yahtzeeScoringUpperBonusYahtzeeBonusAndLanSync() {
        // 1. 计分规则全验证
        assertEquals(15, YahtzeeEngine.evaluateCategory(listOf(5, 5, 5, 2, 1), 4))
        assertEquals(25, YahtzeeEngine.evaluateCategory(listOf(3, 3, 6, 6, 6), YahtzeeEngine.CAT_FULL_HOUSE))
        assertEquals(30, YahtzeeEngine.evaluateCategory(listOf(1, 2, 3, 4, 6), YahtzeeEngine.CAT_SMALL_STR))
        assertEquals(40, YahtzeeEngine.evaluateCategory(listOf(2, 3, 4, 5, 6), YahtzeeEngine.CAT_LARGE_STR))
        assertEquals(50, YahtzeeEngine.evaluateCategory(listOf(4, 4, 4, 4, 4), YahtzeeEngine.CAT_YAHTZEE))
        assertEquals(0, YahtzeeEngine.evaluateCategory(listOf(1, 2, 3, 5, 6), YahtzeeEngine.CAT_SMALL_STR))

        // 上区满 63 分奖励 +35
        val s63 = listOf(3, 6, 9, 12, 15, 18, 0, 0, 0, 0, 0, 50, 20)
        assertEquals(35, YahtzeeEngine.upperBonus(s63))
        assertEquals(63 + 35 + 70 + 50, YahtzeeEngine.totalScore(s63, yahtzeeBonus = 50))

        // 2. 确定性 LAN 双机 13 轮完整同步测试
        val engine = GameCatalog.engine(GameCatalog.ID_YAHTZEE) as YahtzeeEngine
        var host = engine.startNew(2026L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "0"))
        var guest = engine.startNew(2026L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "1"))
        var guard = 0
        while (!host.finished && guard++ < 120) {
            val b = engine.decodeBoard(host)
            val turn = b.turn
            val params = if (b.rollsLeft == 3) {
                mapOf("kind" to "roll", "hold" to "00000")
            } else {
                val arr = if (turn == 0) b.s0 else b.s1
                val openCat = arr.indexOfFirst { it < 0 }
                mapOf("kind" to "score", "cat" to openCat.toString())
            }
            if (turn == 0) {
                host = engine.handleAction(host, PLAYFUN_ACTION_TAP, params, 2_000L + guard * 100L).state
                guest = engine.applyRemoteMove(guest, engine.lastMoveToken(host), 2_050L + guard * 100L).state
            } else {
                guest = engine.handleAction(guest, PLAYFUN_ACTION_TAP, params, 2_000L + guard * 100L).state
                host = engine.applyRemoteMove(host, engine.lastMoveToken(guest), 2_050L + guard * 100L).state
            }
        }
        assertTrue("LAN 快艇骰子 13 轮后双方都应终局", host.finished && guest.finished)
        val hb = engine.decodeBoard(host)
        val gb = engine.decodeBoard(guest)
        assertEquals("双机 P0 计分卡应完全一致", hb.s0, gb.s0)
        assertEquals("双机 P1 计分卡应完全一致", hb.s1, gb.s1)
        assertFalse("终局前未掷骰不能填分", engine.applyToken(YahtzeeEngine.Board(), "score:0") != null)
    }

    @Test
    fun yahtzeeThreeTierAiDifficultyCalibration() {
        val engine = GameCatalog.engine(GameCatalog.ID_YAHTZEE) as YahtzeeEngine
        fun runTier(tier: Int, games: Int): Pair<Double, Double> {
            var aiWins = 0
            var aiScoreSum = 0.0
            for (seed in 1..games) {
                val rng = Random(seed * 617L + tier * 43L)
                var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
                var guard = 0
                while (!state.finished && guard++ < 80) {
                    // 第 1 次掷骰
                    state = engine.handleAction(state, PLAYFUN_ACTION_TAP, mapOf("kind" to "roll", "hold" to "00000"), 1_000L + guard * 200L).state
                    if (tier >= 1) {
                        // 休闲/进阶玩家再重掷 1~2 次（保留高频点数）
                        val rerolls = if (tier == 1) 1 else 2
                        repeat(rerolls) {
                            val b = engine.decodeBoard(state)
                            val bestFace = (1..6).maxByOrNull { f -> b.dice.count { it == f } * 10 + f }!!
                            val mask = b.dice.map { if (it == bestFace) '1' else '0' }.joinToString("")
                            if (mask != "11111") {
                                state = engine.handleAction(state, PLAYFUN_ACTION_TAP, mapOf("kind" to "roll", "hold" to mask), 1_050L + guard * 200L).state
                            }
                        }
                    }
                    val b = engine.decodeBoard(state)
                    val open = (0 until YahtzeeEngine.CAT_COUNT).filter { b.s0[it] < 0 }
                    val cat = when (tier) {
                        0 -> open[rng.nextInt(open.size)]
                        1 -> if (rng.nextInt(10) < 7) open.maxByOrNull { YahtzeeEngine.evaluateCategory(b.dice, it) }!! else open[rng.nextInt(open.size)]
                        else -> open.maxByOrNull { YahtzeeEngine.evaluateCategory(b.dice, it) }!!
                    }
                    state = engine.handleAction(state, PLAYFUN_ACTION_TAP, mapOf("kind" to "score", "cat" to cat.toString()), 1_100L + guard * 200L).state
                }
                assertTrue("快艇骰子单人局应完赛", state.finished)
                val end = engine.decodeBoard(state)
                if (end.outcome == 1) aiWins++
                aiScoreSum += YahtzeeEngine.totalScore(end.s1, end.yBonus1)
            }
            return (aiWins * 100.0 / games) to (aiScoreSum / games)
        }

        val (r, _) = runTier(0, 20)
        val (c, avgAi) = runTier(1, 20)
        val (t, _) = runTier(2, 20)
        println(String.format(Locale.US, "[Difficulty] 快艇骰子 AI胜率: vsRandom=%.0f%%, vsCasual=%.0f%%, vsTactical=%.0f%% (AI均分=%.1f)", r, c, t, avgAi))
        assertTrue("快艇骰子 AI 对随机应稳定占优 (实际 $r%)", r >= 80.0)
        assertTrue("快艇骰子 AI 均分应在健康区间 >= 150 (实际 $avgAi)", avgAi >= 150.0)
    }
}
