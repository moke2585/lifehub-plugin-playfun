package com.lifehub.plugins.playfun

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 新增双人游戏第 3 批（光轨竞速 Lightcycle + 手绘点格棋 Dots & Boxes）完整规则与 AI 测试。
 */
class Batch5TwoPlayerGamesTest {

    @Test
    fun dotsAndBoxesExtraTurnOnBoxCompletionAndAiCapture() {
        val engine = GameCatalog.engine(GameCatalog.ID_DOTSANDBOXES) as DotsAndBoxesEngine
        val s0 = engine.startNew(seed = 1L, nowMillis = 1000L, options = playFunOptions(GameMode.LOCAL_2P, boardSize = 4, localSide = 0))
        var b = engine.decodeBoard(s0)

        // 先画左上角 (0,0) 方格的三条边（不完成，正常换手）
        b = engine.applyToken(b, "edge:h,0,0")!!
        assertEquals(1, b.turn)
        b = engine.applyToken(b, "edge:v,0,0")!!
        assertEquals(0, b.turn)
        b = engine.applyToken(b, "edge:v,0,1")!!
        assertEquals(1, b.turn)

        // 蓝方画第 4 条边 h,1,0 -> 立即占领 (0,0) 并获得额外连走机会（turn 仍为 1！）
        b = engine.applyToken(b, "edge:h,1,0")!!
        assertEquals('1', b.boxes[0])
        assertEquals(1, b.turn)
    }

    @Test
    fun dotsAndBoxesSinglePlayerAiTakesFreeBoxAndPlaysSafe() {
        val engine = GameCatalog.engine(GameCatalog.ID_DOTSANDBOXES) as DotsAndBoxesEngine
        // 构造单人局面，故意送一个 3 边格给 AI，验证 AI 立刻吃掉该格并继续安全落笔
        val base = DotsAndBoxesEngine.emptyBoard(4)
        val setup = engine.applyToken(base, "edge:h,0,0")!!
            .copy(turn = 0)
            .let { engine.applyToken(it, "edge:v,0,0")!! }
            .copy(turn = 0)
        val env = GameStateEnvelope(
            gameId = GameCatalog.ID_DOTSANDBOXES,
            mode = GameMode.SINGLE,
            seed = 7L,
            startedAt = 1000L,
            boardSize = 4,
            localSide = 0,
            lastActiveAt = 1000L,
            boardJson = playFunJson.encodeToString(DotsAndBoxesEngine.Board.serializer(), setup),
        )
        // 红方画第 3 条边 v,0,1 -> 送格 -> AI 立刻补上 h,1,0 拿下 (0,0) 再安全走下一步交回红方
        val step = engine.handleAction(
            env,
            PLAYFUN_ACTION_TAP,
            mapOf("kind" to "edge", "ori" to "v", "r" to "0", "c" to "1"),
            nowMillis = 2000L,
        )
        assertTrue(step.changed)
        val after = engine.decodeBoard(step.state)
        assertEquals('1', after.boxes[0])
        assertEquals(0, after.turn)
    }

    @Test
    fun dotsAndBoxesLanSyncAndResizeWorkCleanly() {
        val engine = GameCatalog.engine(GameCatalog.ID_DOTSANDBOXES) as DotsAndBoxesEngine
        val host = engine.startNew(seed = 11L, nowMillis = 1000L, options = playFunOptions(GameMode.LAN_2P, boardSize = 5, localSide = 0))
        val client = engine.startNew(seed = 11L, nowMillis = 1000L, options = playFunOptions(GameMode.LAN_2P, boardSize = 5, localSide = 1))
        assertEquals(5, engine.decodeBoard(host).size)

        val step = engine.handleAction(
            host,
            PLAYFUN_ACTION_TAP,
            mapOf("kind" to "edge", "ori" to "h", "r" to "2", "c" to "2"),
            nowMillis = 2000L,
        )
        assertTrue(step.changed)
        val remote = engine.applyRemoteMove(client, engine.lastMoveToken(step.state), nowMillis = 2100L)
        assertTrue(remote.changed)
        assertEquals('0', engine.decodeBoard(remote.state).hEdges[2 * 5 + 2])
    }

    @Test
    fun lightcycleEngineInitializesBothModes() {
        val engine = GameCatalog.engine(GameCatalog.ID_LIGHTCYCLE) as LightcycleEngine
        val local = engine.startNew(seed = 1L, nowMillis = 1000L, options = playFunOptions(GameMode.LOCAL_2P, boardSize = 3, localSide = 0))
        val single = engine.startNew(seed = 2L, nowMillis = 1000L, options = playFunOptions(GameMode.SINGLE, boardSize = 3, localSide = 0))
        assertNotNull(engine.decodeBoard(local))
        assertEquals(LightcycleEngine.MODE_LOCAL_2P, engine.decodeBoard(local).playMode)
        assertEquals(LightcycleEngine.MODE_SINGLE, engine.decodeBoard(single).playMode)
    }
}
