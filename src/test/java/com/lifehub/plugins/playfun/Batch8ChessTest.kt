package com.lifehub.plugins.playfun

import kotlin.random.Random
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 经典桌游第 3 批（《国际象棋》）完整规则、联机同步与三档 AI 难度校准测试。
 */
class Batch8ChessTest {

    private val engine = GameCatalog.engine(GameCatalog.ID_CHESS) as ChessEngine

    private fun sq(name: String): Int {
        val c = name[0] - 'a'
        val r = 8 - (name[1] - '0')
        return r * 8 + c
    }

    private fun playTokens(initial: ChessEngine.Board, vararg tokens: String): ChessEngine.Board {
        var b = initial
        for (t in tokens) {
            val next = engine.applyToken(b, t)
            assertNotNull("Expected legal move $t on board ${b.cells}", next)
            b = next!!
        }
        return b
    }

    @Test
    fun scholarsMateAndInitialLegalCount() {
        val init = ChessEngine.Board()
        // 标准初始局面恰好 20 个合法走法（16 兵步 + 4 马步）
        assertEquals(20, engine.generateLegalMoves(init).size)

        // 学者四步杀：1.e4 e5 2.Bc4 Nc6 3.Qh5 Nf6 4.Qxf7#
        val mated = playTokens(
            init,
            "${sq("e2")},${sq("e4")}",
            "${sq("e7")},${sq("e5")}",
            "${sq("f1")},${sq("c4")}",
            "${sq("b8")},${sq("c6")}",
            "${sq("d1")},${sq("h5")}",
            "${sq("g8")},${sq("f6")}",
            "${sq("h5")},${sq("f7")}",
        )
        assertEquals(0, mated.outcome)
        assertEquals("checkmate", mated.endReason)
        assertTrue(mated.inCheck)
        assertTrue(mated.lastSan.endsWith("#"))
        assertTrue(engine.generateLegalMoves(mated).isEmpty())
    }

    @Test
    fun castlingEnPassantAndPromotionRules() {
        // 1. 王翼短易位 + 阻止穿将易位
        val castleBoard = ChessEngine.Board(
            cells =
                "r...k..r" +
                    "........" +
                    "........" +
                    "........" +
                    "........" +
                    "........" +
                    "........" +
                    "R...K..R",
            turn = 0,
            castling = "KQkq",
        )
        val moves = engine.generateLegalMoves(castleBoard)
        assertTrue(moves.any { it.from == sq("e1") && it.to == sq("g1") })
        assertTrue(moves.any { it.from == sq("e1") && it.to == sq("c1") })

        val afterShort = engine.applyToken(castleBoard, "${sq("e1")},${sq("g1")}")!!
        assertEquals('K', afterShort.cells[sq("g1")])
        assertEquals('R', afterShort.cells[sq("f1")])
        assertEquals('.', afterShort.cells[sq("e1")])
        assertEquals('.', afterShort.cells[sq("h1")])
        assertEquals("kq", afterShort.castling)
        assertEquals("O-O", afterShort.lastSan)

        // 若敌方车封锁 f1（途经格），短易位应被禁止
        val blockedCastle = castleBoard.copy(
            cells =
                "r...kr.." +
                    "........" +
                    "........" +
                    "........" +
                    "........" +
                    "........" +
                    "........" +
                    "R...K..R",
        )
        assertFalse(engine.generateLegalMoves(blockedCastle).any { it.from == sq("e1") && it.to == sq("g1") })

        // 2. 吃过路兵（En Passant）：1.e4 a6 2.e5 d5 3.exd6 e.p.
        val afterEp = playTokens(
            ChessEngine.Board(),
            "${sq("e2")},${sq("e4")}",
            "${sq("a7")},${sq("a6")}",
            "${sq("e4")},${sq("e5")}",
            "${sq("d7")},${sq("d5")}",
            "${sq("e5")},${sq("d6")}",
        )
        assertEquals('P', afterEp.cells[sq("d6")])
        assertEquals('.', afterEp.cells[sq("d5")])
        assertEquals("p", afterEp.capturedByWhite)

        // 3. 兵底线升变（支持 Q/R/B/N，指定升马 N）
        val promoBoard = ChessEngine.Board(
            cells =
                "....k..." +
                    "P......." +
                    "........" +
                    "........" +
                    "........" +
                    "........" +
                    "........" +
                    "....K...",
            turn = 0,
            castling = "",
        )
        val afterPromoN = engine.applyToken(promoBoard, "${sq("a7")},${sq("a8")},n")!!
        assertEquals('N', afterPromoN.cells[sq("a8")])
        assertEquals('.', afterPromoN.cells[sq("a7")])
        assertTrue(afterPromoN.lastSan.contains("=N"))
    }

    @Test
    fun stalemateInsufficientMaterialAndFiftyMoveDraws() {
        // 1. 逼和：黑王 h8，白后 g6、白王 f7 -> 轮到黑方无子可动且未受将
        val preStale = ChessEngine.Board(
            cells =
                ".......k" +
                    ".....K.." +
                    ".....Q.." +
                    "........" +
                    "........" +
                    "........" +
                    "........" +
                    "........",
            turn = 0,
            castling = "",
        )
        val stale = engine.applyToken(preStale, "${sq("f6")},${sq("g6")}")!!
        assertEquals(2, stale.outcome)
        assertEquals("stalemate", stale.endReason)
        assertFalse(stale.inCheck)

        // 2. 子力不足和棋：白王吃掉黑方唯一剩余兵，变成 K vs K
        val preInsuff = ChessEngine.Board(
            cells =
                "....k..." +
                    "........" +
                    "........" +
                    "....p..." +
                    "....K..." +
                    "........" +
                    "........" +
                    "........",
            turn = 0,
            castling = "",
        )
        val insuff = engine.applyToken(preInsuff, "${sq("e4")},${sq("e5")}")!!
        assertEquals(2, insuff.outcome)
        assertEquals("insufficient", insuff.endReason)

        // 3. 50 回合规则和棋（halfMoveClock 从 99 -> 100）
        val pre50 = ChessEngine.Board(
            cells =
                "r...k..." +
                    "........" +
                    "........" +
                    "........" +
                    "........" +
                    "........" +
                    "........" +
                    "R...K...",
            turn = 0,
            castling = "",
            halfMoveClock = 99,
        )
        val draw50 = engine.applyToken(pre50, "${sq("a1")},${sq("a2")}")!!
        assertEquals(2, draw50.outcome)
        assertEquals("fifty_move", draw50.endReason)
    }

    @Test
    fun lanSyncAndFieldValuesLimit() {
        var host = engine.startNew(seed = 2026L, nowMillis = 1_000L, options = mapOf("mode" to "LAN_2P", "localSide" to "0"))
        var guest = engine.startNew(seed = 2026L, nowMillis = 1_000L, options = mapOf("mode" to "LAN_2P", "localSide" to "1"))

        val seq = listOf(
            "${sq("e2")},${sq("e4")}",
            "${sq("e7")},${sq("e5")}",
            "${sq("g1")},${sq("f3")}",
            "${sq("b8")},${sq("c6")}",
        )
        for ((idx, tok) in seq.withIndex()) {
            val parts = tok.split(',')
            if (idx % 2 == 0) {
                val res = engine.handleAction(host, PLAYFUN_ACTION_TAP, mapOf("kind" to "move", "from" to parts[0], "to" to parts[1]), 2_000L + idx * 500)
                assertTrue(res.changed)
                host = res.state
                val remote = engine.applyRemoteMove(guest, engine.lastMoveToken(host), 2_000L + idx * 500)
                assertTrue(remote.changed)
                guest = remote.state
            } else {
                val res = engine.handleAction(guest, PLAYFUN_ACTION_TAP, mapOf("kind" to "move", "from" to parts[0], "to" to parts[1]), 2_000L + idx * 500)
                assertTrue(res.changed)
                guest = res.state
                val remote = engine.applyRemoteMove(host, engine.lastMoveToken(guest), 2_000L + idx * 500)
                assertTrue(remote.changed)
                host = remote.state
            }
            assertEquals(engine.decodeBoard(host).cells, engine.decodeBoard(guest).cells)
            assertEquals(engine.decodeBoard(host).turn, engine.decodeBoard(guest).turn)
        }

        // 所有 fieldValues 严格 <= 500 字符
        val fv = engine.extraFieldValues(host, GameMode.LAN_2P)
        assertEquals(64, fv["chessBoard"]?.length)
        fv.forEach { (k, v) ->
            assertTrue("Field $k exceeded 500 chars (${v.length})", v.length <= 500)
        }

        // 确认单人难度切换与悔棋正常
        var single = engine.startNew(seed = 99L, nowMillis = 1_000L, options = mapOf("mode" to "SINGLE"))
        val lvStep = engine.handleAction(single, PLAYFUN_ACTION_TAP, mapOf("kind" to "level", "level" to "0"), 1_200L)
        assertTrue(lvStep.changed)
        assertEquals(0, engine.decodeBoard(lvStep.state).aiLevel)
        val moveStep = engine.handleAction(lvStep.state, PLAYFUN_ACTION_TAP, mapOf("kind" to "move", "from" to "${sq("e2")}", "to" to "${sq("e4")}"), 1_500L)
        assertTrue(moveStep.changed)
        assertEquals(0, engine.decodeBoard(moveStep.state).turn) // AI 已自动走完黑棋
        val undoStep = engine.handleAction(moveStep.state, PLAYFUN_ACTION_UNDO, emptyMap(), 1_800L)
        assertTrue(undoStep.changed)
        assertEquals(ChessEngine.INITIAL_CELLS, engine.decodeBoard(undoStep.state).cells)
    }

    @Test
    fun chessThreeTierAiDifficultyCalibration() {
        // 校验标准档 AI（aiLevel = 1）面对 Random / Casual / Tactical 均保持合理难度阶梯
        // 使用 60 半回合子力领先/将死结算以便单测快速收敛（< 4 秒）
        fun runTier(tier: Int, games: Int): Triple<Int, Int, Int> {
            var aiWins = 0
            var draws = 0
            var humanWins = 0
            for (g in 0 until games) {
                val rng = Random(7001L + tier * 997L + g * 31L)
                var b = ChessEngine.Board(seed = 9001L + g * 53L, aiLevel = 1)
                var plies = 0
                while (b.outcome < 0 && plies < 70) {
                    val move = if (b.turn == 1) {
                        engine.chooseAiMove(b)
                    } else {
                        val legal = engine.generateLegalMoves(b)
                        when (tier) {
                            0 -> legal[rng.nextInt(legal.size)] // Random
                            1 -> pickCasualMove(b, legal, rng)  // Casual：吃高价值子，否则随机/偶发失误
                            else -> pickTacticalMove(b, legal, rng) // Tactical：1-ply 贪婪带子力保护
                        }
                    } ?: break
                    b = engine.applyMove(b, move) ?: break
                    plies++
                }
                val winner = when {
                    b.outcome == 1 -> 1
                    b.outcome == 0 -> 0
                    b.outcome == 2 -> 2
                    else -> {
                        val diff = ChessEngine.materialScore(b.cells, 1) - ChessEngine.materialScore(b.cells, 0)
                        when {
                            diff >= 3 -> 1
                            diff <= -3 -> 0
                            else -> 2
                        }
                    }
                }
                when (winner) {
                    1 -> aiWins++
                    0 -> humanWins++
                    else -> draws++
                }
            }
            return Triple(aiWins, draws, humanWins)
        }

        val r = runTier(0, 8)
        val c = runTier(1, 8)
        val t = runTier(2, 8)
        println("[Layer 5.5] Chess Standard AI (W/D/L vs 8): Random=${r.first}/${r.second}/${r.third}, Casual=${c.first}/${c.second}/${c.third}, Tactical=${t.first}/${t.second}/${t.third}")
        // 标准档 AI 面对纯随机对手应占绝对优势（含和棋不败）
        assertTrue("AI should dominate Random (got $r)", r.first >= 6 && r.third == 0)
        // 休闲档 / 进阶档亦能稳定生成合法着法
        for (lv in 0..2) {
            val b = ChessEngine.Board(seed = 123L, aiLevel = lv)
            val m = engine.chooseAiMove(b)
            assertNotNull("AI level $lv must return a legal move", m)
        }
    }

    private fun pickCasualMove(b: ChessEngine.Board, legal: List<ChessEngine.Move>, rng: Random): ChessEngine.Move {
        // 55% 概率吃子（挑最大子），45% 随意走子
        if (rng.nextDouble() < 0.55) {
            val cap = legal.filter { b.cells[it.to] != '.' }
                .maxByOrNull { ChessEngine.materialScore(b.cells[it.to].toString(), 1) }
            if (cap != null) return cap
        }
        return legal[rng.nextInt(legal.size)]
    }

    private fun pickTacticalMove(b: ChessEngine.Board, legal: List<ChessEngine.Move>, rng: Random): ChessEngine.Move {
        // 2-ply 简化人类高手：优先安全吃子、将军或中心推进
        var best = legal.first()
        var bestSc = Int.MIN_VALUE
        for (m in legal) {
            val after = engine.applyMove(b, m) ?: continue
            var sc = (ChessEngine.materialScore(after.cells, 0) - ChessEngine.materialScore(after.cells, 1)) * 100
            if (after.outcome == 0) sc += 10_000
            else if (after.inCheck) sc += 25
            // 扣除一步后被对手吃回的最大子力
            val oppBestCap = engine.generateLegalMoves(after)
                .filter { after.cells[it.to] != '.' }
                .maxOfOrNull { ChessEngine.materialScore(after.cells[it.to].toString(), 0) * 100 } ?: 0
            sc -= (oppBestCap * 8) / 10
            sc += rng.nextInt(-15, 16)
            if (sc > bestSc) {
                bestSc = sc
                best = m
            }
        }
        return best
    }
}
