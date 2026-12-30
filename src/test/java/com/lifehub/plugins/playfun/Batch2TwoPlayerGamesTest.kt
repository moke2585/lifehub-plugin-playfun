package com.lifehub.plugins.playfun

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Batch2TwoPlayerGamesTest {

    @Test
    fun othelloFlipAiAndLanSync() {
        val def = GameCatalog.find(GameCatalog.ID_OTHELLO)!!
        val engine = OthelloEngine(def)

        // 1. 初始合法落点应为 4 个
        val initBoard = OthelloEngine.Board()
        val legal = engine.legalMoves(initBoard.grid, 0)
        assertEquals(4, legal.size)
        assertTrue((2 to 3) in legal)

        // 2. 黑方落 (2,3) 应翻转 (3,3)，黑子变 4、白子变 1
        val after = engine.applyMove(initBoard, 2, 3)!!
        assertEquals(4 to 1, engine.countDiscs(after.grid))
        assertEquals(listOf(3 * 8 + 3), after.lastFlipped)

        // 3. LAN 同步与字段长度校验
        var host = engine.startNew(11L, 1000L, playFunOptions(GameMode.LAN_2P, 8, localSide = 0))
        var client = engine.startNew(11L, 1000L, playFunOptions(GameMode.LAN_2P, 8, localSide = 1))
        val hStep = engine.handleTap(host, mapOf("row" to "2", "col" to "3"), 2000L)
        assertTrue(hStep.changed)
        host = hStep.state
        val cStep = engine.applyRemoteMove(client, engine.lastMoveToken(host)!!, 2100L)
        assertTrue(cStep.changed)
        assertEquals(engine.decodeBoard(host).grid, engine.decodeBoard(cStep.state).grid)
        assertTrue(engine.extraFieldValues(host, GameMode.LAN_2P).values.all { it.length <= 500 })

        // 4. 单人模式玩家走一步后 AI 自动应答
        val single = engine.startNew(99L, 1000L, playFunOptions(GameMode.SINGLE, 8, localSide = 0))
        val sStep = engine.handleTap(single, mapOf("row" to "2", "col" to "3"), 2000L)
        assertTrue(sStep.changed)
        assertEquals(2, sStep.state.steps)
        assertEquals(0, engine.decodeBoard(sStep.state).turn)
    }

    @Test
    fun patchworkBuyAdvanceTimeTrackAndLanSync() {
        val def = GameCatalog.find(GameCatalog.ID_PATCHWORK)!!
        val engine = PatchworkEngine(def)

        var host = engine.startNew(2026L, 1000L, playFunOptions(GameMode.LAN_2P, 7, localSide = 0))
        var client = engine.startNew(2026L, 1000L, playFunOptions(GameMode.LAN_2P, 7, localSide = 1))

        // 房主前进领扣：从 0 到 1，得 1 扣，随后轮到落后的 client(0 < 1)
        val advStep = engine.handleTap(host, mapOf("kind" to "adv"), 2000L)
        assertTrue(advStep.changed)
        host = advStep.state
        assertEquals(1, engine.decodeBoard(host).p0Pos)
        assertEquals(6, engine.decodeBoard(host).p0Btn)
        assertEquals(1, engine.decodeBoard(host).turn)

        // 客户端同步房主前进
        val cSync = engine.applyRemoteMove(client, engine.lastMoveToken(host)!!, 2100L)
        assertTrue(cSync.changed)
        client = cSync.state
        assertEquals(1, engine.decodeBoard(client).turn)

        // 校验 fieldValues 长度上限
        assertTrue(engine.extraFieldValues(host, GameMode.LAN_2P).values.all { it.length <= 500 })

        // 单人模式 AI 可正常自动响应
        val single = engine.startNew(777L, 1000L, playFunOptions(GameMode.SINGLE, 7, localSide = 0))
        val sAdv = engine.handleTap(single, mapOf("kind" to "adv"), 2000L)
        assertTrue(sAdv.changed)
        assertTrue(sAdv.state.steps >= 2)
    }

    @Test
    fun codenamesAsymmetricKeycardsAndCooperativeFlow() {
        val def = GameCatalog.find(GameCatalog.ID_CODENAMES)!!
        val engine = CodenamesEngine(def)

        // 1. LAN 双人：双方密钥必须不同，且各自只收到自己的密钥
        var host = engine.startNew(555L, 1000L, playFunOptions(GameMode.LAN_2P, 5, localSide = 0))
        var client = engine.startNew(555L, 1000L, playFunOptions(GameMode.LAN_2P, 5, localSide = 1))
        val hostFv = engine.extraFieldValues(host, GameMode.LAN_2P)
        val clientFv = engine.extraFieldValues(client, GameMode.LAN_2P)
        assertEquals(15, engine.totalTargetAgents(engine.decodeBoard(host)))
        assertNotEquals(hostFv["cn_key"], clientFv["cn_key"])
        assertTrue(hostFv.values.all { it.length <= 500 })

        // 2. 房主发送线索 -> 客户端同步 -> 客户端猜中房主密钥上的特工
        val clueStep = engine.handleTap(host, mapOf("kind" to "clue", "word" to "航海", "count" to "2"), 2000L)
        assertTrue(clueStep.changed)
        host = clueStep.state
        val clientAfterClue = engine.applyRemoteMove(client, engine.lastMoveToken(host)!!, 2100L)
        assertTrue(clientAfterClue.changed)
        client = clientAfterClue.state
        assertEquals(CodenamesEngine.PHASE_GUESS, engine.decodeBoard(client).phase)

        val agentIdx = engine.decodeBoard(host).key0.indexOf('G')
        val guessStep = engine.handleTap(client, mapOf("kind" to "guess", "idx" to "$agentIdx"), 2200L)
        assertTrue(guessStep.changed)
        assertEquals(1, engine.countFoundAgents(engine.decodeBoard(guessStep.state)))

        // 3. 单人模式开局即由 AI 给出有效线索
        val single = engine.startNew(888L, 1000L, playFunOptions(GameMode.SINGLE, 5, localSide = 0))
        val sb = engine.decodeBoard(single)
        assertEquals(CodenamesEngine.PHASE_GUESS, sb.phase)
        assertFalse(sb.clueWord.isBlank())
    }

    @Test
    fun batch3DuelArenaAndCoopLabyrinthEnginesRegistered() {
        val duelDef = GameCatalog.find(GameCatalog.ID_DUELARENA)!!
        assertTrue(duelDef.supportsLocal2P)
        assertEquals(GameCategory.ARCADE, duelDef.category)
        val duelEngine = DuelArenaEngine(duelDef)
        val dState = duelEngine.startNew(1L, 1000L, playFunOptions(GameMode.LOCAL_2P, 4, 0))
        assertEquals("local_2p", duelEngine.extraFieldValues(dState, GameMode.LOCAL_2P)["duel_mode"])

        val coopDef = GameCatalog.find(GameCatalog.ID_COOPLABYRINTH)!!
        assertTrue(coopDef.supportsLocal2P)
        assertEquals(GameCategory.PUZZLE, coopDef.category)
        val coopEngine = CoopLabyrinthEngine(coopDef)
        val cState = coopEngine.startNew(2L, 1000L, playFunOptions(GameMode.SINGLE, 10, 0))
        assertEquals("single", coopEngine.extraFieldValues(cState, GameMode.SINGLE)["coop_mode"])
    }
}
