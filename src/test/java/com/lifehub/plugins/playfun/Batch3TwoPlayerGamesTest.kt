package com.lifehub.plugins.playfun

import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 新增双人游戏第 1 批（复古桌球 8 球 + 九线奇兵 Battle Line）完整规则与联机测试。
 */
class Batch3TwoPlayerGamesTest {

    @Test
    fun billiardsInitialRackFollowsOfficial8BallGeometry() {
        val engine = GameCatalog.engine(GameCatalog.ID_BILLIARDS) as BilliardsEngine
        val state = engine.startNew(seed = 2026L, nowMillis = 1000L, options = playFunOptions(GameMode.LOCAL_2P, boardSize = 8, localSide = 0))
        val board = engine.decodeBoard(state)

        assertEquals(16, board.balls.size)
        assertEquals(0, board.balls.first().id)
        // 第 3 排正中（除母球外索引 4，即 balls[5]）必须是 8 号黑球
        assertEquals(8, board.balls[5].id)
        // 第 5 排左右底角（balls[11] 与 balls[15]）必须一实一花
        val c1 = board.balls[11].id
        val c2 = board.balls[15].id
        val oneSolidOneStripe = (c1 in 1..7 && c2 in 9..15) || (c2 in 1..7 && c1 in 9..15)
        assertTrue("bottom corners must be one solid and one stripe: $c1, $c2", oneSolidOneStripe)
    }

    @Test
    fun billiardsCommitAndLanSyncKeepAuthoritativeState() {
        val engine = GameCatalog.engine(GameCatalog.ID_BILLIARDS) as BilliardsEngine
        val host = engine.startNew(seed = 77L, nowMillis = 1000L, options = playFunOptions(GameMode.LAN_2P, boardSize = 8, localSide = 0))
        val client = engine.startNew(seed = 77L, nowMillis = 1000L, options = playFunOptions(GameMode.LAN_2P, boardSize = 8, localSide = 1))
        val initial = engine.decodeBoard(host)
        val movedBalls = initial.balls.map {
            if (it.id == 1) it.copy(pocketed = true) else it
        }
        val payload = BilliardsEngine.CommitPayload(
            balls = movedBalls,
            turn = 0,
            p0Group = BilliardsEngine.GROUP_SOLIDS,
            p1Group = BilliardsEngine.GROUP_STRIPES,
            ballInHand = false,
            breakDone = true,
            outcome = -1,
            shot = BilliardsEngine.ShotVector(angle = 0.1f, power = 0.72f),
            event = "玩家 1 锁定全色球",
        )
        val step = engine.handleAction(
            host,
            PLAYFUN_ACTION_TAP,
            mapOf("kind" to "commit", "payload" to playFunJson.encodeToString(payload)),
            nowMillis = 2000L,
        )
        assertTrue(step.changed)
        val token = engine.lastMoveToken(step.state)
        assertTrue(token.isNotBlank())

        val remote = engine.applyRemoteMove(client, token, nowMillis = 2100L)
        assertTrue(remote.changed)
        val synced = engine.decodeBoard(remote.state)
        assertEquals(BilliardsEngine.GROUP_SOLIDS, synced.p0Group)
        assertEquals(BilliardsEngine.GROUP_STRIPES, synced.p1Group)
        assertTrue(synced.balls.first { it.id == 1 }.pocketed)
    }

    @Test
    fun battleLineFormationRankingAndLeaderOptimization() {
        val wedge = BattleLineEngine.evaluateFormation(listOf("0:7", "0:8", "0:9"), 3, fog = false)
        val phalanx = BattleLineEngine.evaluateFormation(listOf("0:9", "1:9", "2:9"), 3, fog = false)
        val flush = BattleLineEngine.evaluateFormation(listOf("1:2", "1:6", "1:9"), 3, fog = false)
        val straight = BattleLineEngine.evaluateFormation(listOf("0:5", "2:6", "4:7"), 3, fog = false)
        val host = BattleLineEngine.evaluateFormation(listOf("0:9", "1:8", "2:4"), 3, fog = false)

        assertTrue(wedge > phalanx)
        assertTrue(phalanx > flush)
        assertTrue(flush > straight)
        assertTrue(straight > host)

        // 统帅万能牌：红 8 + 红 7 + 统帅 -> 自动判定为红 7-8-9 同花顺（24 分）
        val withLeader = BattleLineEngine.evaluateFormation(listOf("0:7", "0:8", "T:L1"), 3, fog = false)
        assertEquals(BattleLineEngine.TIER_WEDGE, withLeader.tier)
        assertEquals(24, withLeader.sum)

        // 迷雾界碑纯比总点数：9+9+8 散牌击败 1-2-3 同花顺
        val fogHighSum = BattleLineEngine.evaluateFormation(listOf("0:9", "1:9", "2:8"), 3, fog = true)
        val fogLowWedge = BattleLineEngine.evaluateFormation(listOf("3:1", "3:2", "3:3"), 3, fog = true)
        assertTrue(fogHighSum > fogLowWedge)
    }

    @Test
    fun battleLineMathematicalProofAndWinDetection() {
        val engine = GameCatalog.engine(GameCatalog.ID_BATTLELINE) as BattleLineEngine
        // 红方在 0 号界碑打出 7-8-9 同花顺（绝对天花板，24 分）-> 哪怕对手一张未出，数学上也不可能超过
        val flags = List(9) { idx ->
            if (idx == 0) BattleLineEngine.FlagSlot(p0 = listOf("0:7", "0:8", "0:9"), p1 = emptyList(), firstFull = 0)
            else if (idx == 1) BattleLineEngine.FlagSlot(owner = 0)
            else if (idx == 2) BattleLineEngine.FlagSlot(owner = 0)
            else BattleLineEngine.FlagSlot()
        }
        val board = BattleLineEngine.Board(flags = flags, h0 = listOf("1:1"), h1 = listOf("2:2"), turn = 0)
        assertTrue(engine.canClaimFlag(board, side = 0, flagIdx = 0))

        // 夺下 0 号界碑后，0-1-2 连续三座 -> 红方立即获胜！
        val afterClaim = engine.applyToken(board, "claim:0")
        assertNotNull(afterClaim)
        assertEquals(0, afterClaim!!.outcome)
    }

    @Test
    fun battleLineTacticBalanceAndLanHandRedaction() {
        val engine = GameCatalog.engine(GameCatalog.ID_BATTLELINE) as BattleLineEngine
        val state = engine.startNew(seed = 101L, nowMillis = 1000L, options = playFunOptions(GameMode.LAN_2P, boardSize = 9, localSide = 0))
        val fields = engine.extraFieldValues(state, GameMode.LAN_2P)
        val sanitized = playFunJson.decodeFromString<BattleLineEngine.Board>(fields["battlelineState"]!!)
        // 房主能看到自己的 7 张牌，看不到对手的真实牌面
        assertEquals(7, sanitized.h0.size)
        assertTrue(sanitized.h0.none { it == "HIDDEN" })
        assertEquals(7, sanitized.h1.size)
        assertTrue(sanitized.h1.all { it == "HIDDEN" })

        // 验证战术牌数量差限制：p0Tactics=1, p1Tactics=0 时红方不可再打战术牌
        val blockedBoard = BattleLineEngine.Board(
            h0 = listOf("T:F1", "0:5"),
            h1 = listOf("1:5"),
            p0Tactics = 1,
            p1Tactics = 0,
            turn = 0,
        )
        assertEquals(null, engine.applyToken(blockedBoard, "play:T:F1,0"))
        assertNotNull(engine.applyToken(blockedBoard, "play:0:5,0"))
    }

    @Test
    fun battleLineSinglePlayerAiRespondsCleanly() {
        val engine = GameCatalog.engine(GameCatalog.ID_BATTLELINE) as BattleLineEngine
        var state = engine.startNew(seed = 42L, nowMillis = 1000L, options = playFunOptions(GameMode.SINGLE, boardSize = 9, localSide = 0))
        val b0 = engine.decodeBoard(state)
        val firstCard = b0.h0.first()

        // 玩家出 1 张牌 -> 进入 draw -> 抽 1 张部队牌 -> AI 自动完成整回合（出牌+抽牌）并交回给玩家
        val s1 = engine.handleAction(
            state,
            PLAYFUN_ACTION_TAP,
            mapOf("kind" to "play", "card" to firstCard, "flag" to "4"),
            nowMillis = 2000L,
        )
        assertTrue(s1.changed)
        state = s1.state
        val b1 = engine.decodeBoard(state)
        assertEquals(BattleLineEngine.PHASE_DRAW, b1.phase)

        val s2 = engine.handleAction(
            state,
            PLAYFUN_ACTION_TAP,
            mapOf("kind" to "draw", "deck" to "troop"),
            nowMillis = 3000L,
        )
        assertTrue(s2.changed)
        val b2 = engine.decodeBoard(s2.state)
        assertEquals(0, b2.turn)
        assertEquals(BattleLineEngine.PHASE_PLAY, b2.phase)
        assertFalse("AI should have deployed a card", b2.flags.all { it.p1.isEmpty() })
    }
}
