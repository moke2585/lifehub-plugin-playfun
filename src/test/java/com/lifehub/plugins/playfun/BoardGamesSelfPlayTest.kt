package com.lifehub.plugins.playfun

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第 5 层玩法与关卡自动试玩验证 — 回合制策略/桌游无头 AI 自博弈仿真。
 *
 * 通过无 UI 批量运行数百局真实完整对局，自动检测：
 *  1. 终局可达性（无死循环、无合法着法卡死、无隐性死局）；
 *  2. 规则不变量（路径连通、棋子/舰体守恒、防信息泄露、非负资源）；
 *  3. 策略深度与 AI 强度（内置 AI 对随机策略应显著占优，且双人模式胜负健康）；
 *  4. LAN 双机 token 同步一致性。
 */
class BoardGamesSelfPlayTest {

    @Test
    fun othelloSelfPlayCompletesAndAiOutperformsRandom() {
        val engine = GameCatalog.engine(GameCatalog.ID_OTHELLO) as OthelloEngine
        var aiWins = 0
        var randomWins = 0
        var draws = 0
        var totalSteps = 0
        val games = 30

        for (seed in 1..games) {
            val rng = Random(seed * 997L)
            var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
            var guard = 0
            while (!state.finished && guard++ < 120) {
                val board = engine.decodeBoard(state)
                assertEquals("单人模式轮到玩家前必须为黑方回合", 0, board.turn)
                val moves = engine.legalMoves(board.grid, 0)
                assertTrue("未终局且轮到黑方时必须有合法落点", moves.isNotEmpty())
                val (r, c) = moves[rng.nextInt(moves.size)]
                val step = engine.handleAction(
                    state,
                    PLAYFUN_ACTION_TAP,
                    mapOf("row" to r.toString(), "col" to c.toString()),
                    1_000L + guard * 500L,
                )
                assertTrue("合法落点应被接受", step.changed)
                state = step.state
            }
            assertTrue("黑白棋第 $seed 局应在 120 步内完赛", state.finished)
            val endBoard = engine.decodeBoard(state)
            assertTrue("终局双方均不应有合法落点", engine.legalMoves(endBoard.grid, 0).isEmpty())
            assertTrue("终局双方均不应有合法落点", engine.legalMoves(endBoard.grid, 1).isEmpty())
            when (endBoard.outcome) {
                0 -> randomWins++
                1 -> aiWins++
                2 -> draws++
            }
            totalSteps += state.steps
        }

        // 双随机同屏对局 20 局
        for (seed in 101..120) {
            val rng = Random(seed * 131L)
            var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "LOCAL_2P"))
            var guard = 0
            while (!state.finished && guard++ < 120) {
                val board = engine.decodeBoard(state)
                val moves = engine.legalMoves(board.grid, board.turn)
                assertTrue("LOCAL_2P 未终局时执方必有合法落点", moves.isNotEmpty())
                val (r, c) = moves[rng.nextInt(moves.size)]
                state = engine.handleAction(
                    state,
                    PLAYFUN_ACTION_TAP,
                    mapOf("row" to r.toString(), "col" to c.toString()),
                    1_000L + guard * 400L,
                ).state
            }
            assertTrue("黑白棋同屏第 $seed 局应正常完赛", state.finished)
        }

        println(
            "[SelfPlay] 黑白棋($games 局 Random vs AI): AI胜=$aiWins, 随机胜=$randomWins, 和=$draws, 均步=${totalSteps / games}",
        )
        assertTrue("黑白棋内置 AI 面对随机落子应稳定占优（AI胜=$aiWins/$games）", aiWins >= 22)
    }

    @Test
    fun quoridorSelfPlayNeverDeadlocksAndPreservesConnectivity() {
        val engine = GameCatalog.engine(GameCatalog.ID_QUORIDOR) as QuoridorEngine
        var p0Wins = 0
        var p1Wins = 0
        var totalTurns = 0
        val games = 20

        for (seed in 1..games) {
            val rng = Random(seed * 7919L)
            var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
            var guard = 0
            while (!state.finished && guard++ < 140) {
                val board = engine.decodeBoard(state)
                // 每一步校验双方连通性不变量
                assertTrue(
                    "白方路径被封死 (seed=$seed, turn=$guard)",
                    engine.shortestPathDistance(board.walls, board.p0Row, board.p0Col, 0) >= 0,
                )
                assertTrue(
                    "青方路径被封死 (seed=$seed, turn=$guard)",
                    engine.shortestPathDistance(board.walls, board.p1Row, board.p1Col, QuoridorEngine.BOARD_SIZE - 1) >= 0,
                )

                var moved = false
                // 25% 概率尝试随机放一块合法挡板，模拟真实对抗压力
                if (board.p0Walls > 0 && rng.nextInt(4) == 0) {
                    repeat(12) {
                        if (!moved) {
                            val wr = rng.nextInt(QuoridorEngine.BOARD_SIZE - 1)
                            val wc = rng.nextInt(QuoridorEngine.BOARD_SIZE - 1)
                            val wo = if (rng.nextBoolean()) "H" else "V"
                            if (engine.canPlaceWall(board, 0, QuoridorEngine.Wall(wr, wc, wo))) {
                                val step = engine.handleAction(
                                    state,
                                    PLAYFUN_ACTION_TAP,
                                    mapOf("kind" to "wall", "row" to wr.toString(), "col" to wc.toString(), "o" to wo),
                                    1_000L + guard * 500L,
                                )
                                if (step.changed) {
                                    state = step.state
                                    moved = true
                                }
                            }
                        }
                    }
                }
                if (!moved) {
                    // 选择缩短自身最短路的一步
                    val moves = engine.validPawnMoves(board, 0)
                    assertTrue("棋子必须至少有 1 个合法移动", moves.isNotEmpty())
                    val best = moves.minByOrNull { (r, c) ->
                        engine.shortestPathDistance(board.walls, r, c, 0)
                    }!!
                    val step = engine.handleAction(
                        state,
                        PLAYFUN_ACTION_TAP,
                        mapOf("kind" to "move", "row" to best.first.toString(), "col" to best.second.toString()),
                        1_000L + guard * 500L,
                    )
                    assertTrue("合法走子应被接受", step.changed)
                    state = step.state
                }
            }
            assertTrue("步步为营第 $seed 局应在 140 回合内分出胜负", state.finished)
            val end = engine.decodeBoard(state)
            if (end.outcome == 0) p0Wins++ else p1Wins++
            totalTurns += state.steps
        }

        println(
            "[SelfPlay] 步步为营($games 局 寻路玩家 vs AI): 玩家胜=$p0Wins, AI胜=$p1Wins, 均步=${totalTurns / games}",
        )
        assertTrue("步步为营双边应互有胜负或 AI 具备竞争力 (AI胜=$p1Wins)", p1Wins >= 3)
    }

    @Test
    fun battleshipSelfPlayEnforcesNoLeakAndLanSyncConsistency() {
        val engine = GameCatalog.engine(GameCatalog.ID_BATTLESHIP) as BattleshipEngine
        var aiWins = 0
        var randomWins = 0
        val games = 30

        for (seed in 1..games) {
            val rng = Random(seed * 3571L)
            var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
            state = engine.handleAction(state, PLAYFUN_ACTION_TAP, mapOf("kind" to "ready"), 2_000L).state

            val targets = (0 until 100).shuffled(rng).iterator()
            var guard = 0
            while (!state.finished && guard++ < 150) {
                val fv = engine.extraFieldValues(state, GameMode.SINGLE)
                // 未终局时绝不泄露未击沉敌舰
                val board = engine.decodeBoard(state)
                val revealedStr = fv["bs_enemy_ships"].orEmpty()
                val revealedCount = revealedStr.split(";").count { it.isNotBlank() }
                val sunkCount = fv["bs_enemy_sunk"].orEmpty().split(",").count { it.isNotBlank() }
                assertEquals("未终局时展示敌舰数量必须等于已击沉敌舰数量", sunkCount, revealedCount)
                assertEquals("舰队应始终恰好 5 艘共 17 格", 17, board.p0Ships.sumOf { it.length })
                assertEquals("敌舰应始终恰好 5 艘共 17 格", 17, board.p1Ships.sumOf { it.length })

                assertTrue("应仍有未开火目标", targets.hasNext())
                val cell = targets.next()
                val step = engine.handleAction(
                    state,
                    PLAYFUN_ACTION_TAP,
                    mapOf("kind" to "fire", "row" to (cell / 10).toString(), "col" to (cell % 10).toString()),
                    3_000L + guard * 300L,
                )
                assertTrue("未炮击坐标开火应生效", step.changed)
                state = step.state
            }
            assertTrue("铁甲海战第 $seed 局应正常完赛", state.finished)
            if (engine.decodeBoard(state).outcome == 1) aiWins++ else randomWins++
        }

        // LAN 双机完整对局同步验证（5 局）
        for (seed in 1..5) {
            val rng = Random(seed * 613L)
            var host = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "0"))
            var guest = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "1"))

            host = engine.handleAction(host, PLAYFUN_ACTION_TAP, mapOf("kind" to "ready"), 2_000L).state
            val hostDeploy = engine.lastMoveToken(host)!!
            guest = engine.applyRemoteMove(guest, hostDeploy, 2_100L).state

            guest = engine.handleAction(guest, PLAYFUN_ACTION_TAP, mapOf("kind" to "ready"), 2_200L).state
            val guestDeploy = engine.lastMoveToken(guest)!!
            host = engine.applyRemoteMove(host, guestDeploy, 2_300L).state

            val hShots = (0 until 100).shuffled(rng).iterator()
            val gShots = (0 until 100).shuffled(rng).iterator()
            var guard = 0
            while (!host.finished && !guest.finished && guard++ < 220) {
                val turn = engine.decodeBoard(host).turn
                assertEquals("双机当前回合应始终一致", turn, engine.decodeBoard(guest).turn)
                if (turn == 0) {
                    val idx = hShots.next()
                    host = engine.handleAction(
                        host,
                        PLAYFUN_ACTION_TAP,
                        mapOf("kind" to "fire", "row" to (idx / 10).toString(), "col" to (idx % 10).toString()),
                        3_000L + guard * 100L,
                    ).state
                    val tok = engine.lastMoveToken(host)!!
                    guest = engine.applyRemoteMove(guest, tok, 3_050L + guard * 100L).state
                } else {
                    val idx = gShots.next()
                    guest = engine.handleAction(
                        guest,
                        PLAYFUN_ACTION_TAP,
                        mapOf("kind" to "fire", "row" to (idx / 10).toString(), "col" to (idx % 10).toString()),
                        3_000L + guard * 100L,
                    ).state
                    val tok = engine.lastMoveToken(guest)!!
                    host = engine.applyRemoteMove(host, tok, 3_050L + guard * 100L).state
                }
            }
            assertTrue("LAN 海战第 $seed 局双机都应终局", host.finished && guest.finished)
            assertEquals(
                "LAN 海战双机终局胜者必须一致",
                engine.decodeBoard(host).outcome,
                engine.decodeBoard(guest).outcome,
            )
        }

        println("[SelfPlay] 铁甲海战($games 局 随机开火 vs Hunt/Target AI): AI胜=$aiWins, 随机胜=$randomWins")
        assertTrue("铁甲海战 Hunt/Target AI 面对随机开火应显著占优（AI胜=$aiWins/$games）", aiWins >= 22)
    }

    @Test
    fun patchworkSelfPlayCompletesWithHealthyEconomyAndAiStrength() {
        val engine = GameCatalog.engine(GameCatalog.ID_PATCHWORK) as PatchworkEngine
        var aiWins = 0
        var playerWins = 0
        var draws = 0
        var totalFilled0 = 0
        var totalFilled1 = 0
        val games = 25

        for (seed in 1..games) {
            val rng = Random(seed * 4093L)
            var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
            var guard = 0
            while (!state.finished && guard++ < 120) {
                val board = engine.decodeBoard(state)
                assertTrue("玩家纽扣绝不能为负", board.p0Btn >= 0)
                assertTrue("AI 纽扣绝不能为负", board.p1Btn >= 0)
                assertEquals("单人模式轮到玩家前应为 0 号行动", 0, board.turn)

                // 模拟随机休闲玩家：尝试随机购买一块买得起且放得下的布片，否则前进领扣
                val buyParams = findRandomBuyParams(engine, board, rng)
                val step = engine.handleAction(
                    state,
                    PLAYFUN_ACTION_TAP,
                    buyParams ?: mapOf("kind" to "adv"),
                    1_000L + guard * 400L,
                )
                assertTrue("合法拼布动作应生效", step.changed)
                state = step.state
            }
            assertTrue("拼布对决第 $seed 局应完赛", state.finished)
            val end = engine.decodeBoard(state)
            assertEquals("终局玩家应抵达终点 36", PatchworkEngine.TRACK_END, end.p0Pos)
            assertEquals("终局 AI 应抵达终点 36", PatchworkEngine.TRACK_END, end.p1Pos)
            totalFilled0 += end.g0.count { it != '.' }
            totalFilled1 += end.g1.count { it != '.' }
            when (end.outcome) {
                0 -> playerWins++
                1 -> aiWins++
                2 -> draws++
            }
        }

        val avgF0 = totalFilled0 / games
        val avgF1 = totalFilled1 / games
        println(
            "[SelfPlay] 拼布对决($games 局 随机购布 vs AI): AI胜=$aiWins, 玩家胜=$playerWins, 和=$draws, 均铺格=$avgF0/$avgF1 (满49)",
        )
        assertTrue("AI 拼布平均铺满格数应合理（>=22/49，实际 $avgF1）", avgF1 >= 22)
        assertTrue("拼布 AI 面对随机购布玩家应占优（AI胜=$aiWins/$games）", aiWins >= 16)
    }

    @Test
    fun codenamesSingleAndCoopSelfPlayAuditNoHiddenDeadlock() {
        val engine = GameCatalog.engine(GameCatalog.ID_CODENAMES) as CodenamesEngine

        // 1. 单人模式（AI 出题官 + 理解主题的玩家）30 局
        var singleWins = 0
        for (seed in 1..30) {
            var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
            var guard = 0
            while (!state.finished && guard++ < 80) {
                val b = engine.decodeBoard(state)
                assertEquals(CodenamesEngine.PHASE_GUESS, b.phase)
                // 玩家根据线索主题词寻找同主题未翻词卡，猜满 clueCount 立即收手换下一轮
                val themeMatches = (0 until 25).filter { i ->
                    b.revealed[i] == '.' && CodenamesEngine.WORD_BANK[b.wordIndices[i]].theme == b.clueWord
                }
                val pick = if (b.guessesThisTurn < b.clueCount) themeMatches.firstOrNull() else null
                val params = if (pick != null) {
                    mapOf("kind" to "guess", "idx" to pick.toString())
                } else {
                    mapOf("kind" to "end_turn")
                }
                val step = engine.handleAction(state, PLAYFUN_ACTION_TAP, params, 2_000L + guard * 200L)
                assertTrue("单人猜词/结束本轮应生效", step.changed)
                state = step.state
            }
            assertTrue("秘密代号单人第 $seed 局应正常终局", state.finished)
            if (engine.decodeBoard(state).outcome == 0) singleWins++
        }

        // 2. 双人模式关键边界校验：猜中「对出题方是路人、但对另一方是特工」的词卡后，另一方必须仍能将其揭晓！
        var hiddenDeadlockCases = 0
        for (seed in 1..10) {
            val state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "LOCAL_2P"))
            val b0 = engine.decodeBoard(state)
            // 找到一个 key0=='N' 但 key1=='G' 的格子（即对 A 是路人、对 B 是特工）
            val crossIdx = (0 until 25).firstOrNull { b0.key0[it] == 'N' && b0.key1[it] == 'G' }
            assertNotNull("非对称密钥必存在 A 为路人、B 为特工的词卡", crossIdx)
            val s1 = engine.handleAction(
                state,
                PLAYFUN_ACTION_TAP,
                mapOf("kind" to "clue", "word" to "测试", "count" to "2"),
                2_000L,
            ).state
            // B 在 A 出题时误猜了这个对 A 来说是路人的词卡
            val s2 = engine.handleAction(
                s1,
                PLAYFUN_ACTION_TAP,
                mapOf("kind" to "guess", "idx" to crossIdx!!.toString()),
                2_500L,
            ).state
            // 下一轮换 B 出题，此时 A 必须依然能够猜中 crossIdx 把它变成绿色特工，否则整局陷入隐性死局！
            val s3 = engine.handleAction(
                s2,
                PLAYFUN_ACTION_TAP,
                mapOf("kind" to "clue", "word" to "补救", "count" to "1"),
                3_000L,
            ).state
            val s4 = engine.handleAction(
                s3,
                PLAYFUN_ACTION_TAP,
                mapOf("kind" to "guess", "idx" to crossIdx.toString()),
                3_500L,
            )
            if (!s4.changed || engine.decodeBoard(s4.state).revealed[crossIdx] != 'G') {
                hiddenDeadlockCases++
            }
        }

        // 3. 双人合作完整对局（当一方密钥的 9 个特工已全部猜完，另一方还剩特工时是否能顺利收尾）
        var coopWins = 0
        for (seed in 1..20) {
            var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "LOCAL_2P"))
            var guard = 0
            while (!state.finished && guard++ < 90) {
                val b = engine.decodeBoard(state)
                if (b.phase == CodenamesEngine.PHASE_CLUE) {
                    val giverKey = if (b.clueGiver == 0) b.key0 else b.key1
                    val remForGiver = (0 until 25).count { b.revealed[it] != 'G' && giverKey[it] == 'G' }
                    val step = engine.handleAction(
                        state,
                        PLAYFUN_ACTION_TAP,
                        mapOf("kind" to "clue", "word" to "暗号", "count" to remForGiver.coerceIn(1, 3).toString()),
                        1_000L + guard * 100L,
                    )
                    assertTrue("出题应生效", step.changed)
                    state = step.state
                } else {
                    val giverKey = if (b.clueGiver == 0) b.key0 else b.key1
                    val targets = (0 until 25).filter { b.revealed[it] != 'G' && giverKey[it] == 'G' }
                    val params = if (targets.isNotEmpty() && b.guessesThisTurn < b.clueCount) {
                        mapOf("kind" to "guess", "idx" to targets.first().toString())
                    } else {
                        mapOf("kind" to "end_turn")
                    }
                    val step = engine.handleAction(state, PLAYFUN_ACTION_TAP, params, 1_000L + guard * 100L)
                    assertTrue("猜词/换边应生效", step.changed)
                    state = step.state
                }
            }
            if (state.finished && engine.decodeBoard(state).outcome == 0) coopWins++
        }

        println(
            "[SelfPlay] 秘密代号: 单人通关=$singleWins/30, 双人合作通关=$coopWins/20, 跨视角路人死局=$hiddenDeadlockCases/10",
        )
        assertTrue("单人模式按主题猜词应有合理通关率（实际 $singleWins/30）", singleWins >= 8)
        assertEquals(
            "发现双人隐性死局：误猜「对出题方是路人、对另一方是特工」的词卡后，另一方无法再将其揭晓！",
            0,
            hiddenDeadlockCases,
        )
        assertEquals("双人合作精准配合应 100% 通关", 20, coopWins)
    }

    private fun findRandomBuyParams(
        engine: PatchworkEngine,
        board: PatchworkEngine.Board,
        rng: Random,
    ): Map<String, String>? {
        val avail = minOf(3, board.market.size)
        val slots = (0 until avail).shuffled(rng)
        for (slot in slots) {
            val patch = PatchworkEngine.PATCH_MAP[board.market[(board.marker + slot) % board.market.size]] ?: continue
            if (patch.cost > board.p0Btn) continue
            for (rot in (0..3).shuffled(rng)) {
                val cells = engine.transformCells(patch.cells, rot, false)
                val candidates = ArrayList<Pair<Int, Int>>()
                for (r in 0 until PatchworkEngine.QUILT_SIZE) {
                    for (c in 0 until PatchworkEngine.QUILT_SIZE) {
                        if (engine.canPlace(board.g0, cells, r, c)) candidates.add(r to c)
                    }
                }
                if (candidates.isNotEmpty()) {
                    val (r, c) = candidates[rng.nextInt(candidates.size)]
                    return mapOf(
                        "kind" to "buy",
                        "slot" to slot.toString(),
                        "rot" to rot.toString(),
                        "flip" to "0",
                        "row" to r.toString(),
                        "col" to c.toString(),
                    )
                }
            }
        }
        return null
    }
}
