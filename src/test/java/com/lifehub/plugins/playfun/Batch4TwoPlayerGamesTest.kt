package com.lifehub.plugins.playfun

import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 新增双人游戏第 2 批（琉璃花砖 Azul + 风向炮台 Artillery）完整规则与联机测试。
 */
class Batch4TwoPlayerGamesTest {

    @Test
    fun glazeTileSetupFactoryTakeOverflowAndRoundScoring() {
        val engine = GameCatalog.engine(GameCatalog.ID_GLAZETILE) as GlazeTileEngine
        val state = engine.startNew(seed = 2026L, nowMillis = 1000L, options = playFunOptions(GameMode.LOCAL_2P, boardSize = 5, localSide = 0))
        val board = engine.decodeBoard(state)

        assertEquals(5, board.factories.size)
        assertTrue(board.factories.all { it.size == 4 })
        assertEquals(listOf(GlazeTileEngine.FIRST_PLAYER_TOKEN), board.center)
        assertEquals(80, board.bag.size)

        // 从 0 号工坊取走第一种颜色放入第 0 行（容量 1），多余的砖应落入地板，其余颜色落入中央池
        val color = board.factories[0].first()
        val sameCount = board.factories[0].count { it == color }
        val otherCount = 4 - sameCount
        val after = engine.applyToken(board, "take:0,$color,0")
        assertNotNull(after)
        assertTrue(after!!.factories[0].isEmpty())
        assertEquals(1 + otherCount, after.center.size)
        assertEquals(1, after.p0.patternCounts[0])
        assertEquals(sameCount - 1, after.p0.floor.size)
        assertEquals(1, after.turn)
    }

    @Test
    fun glazeTileEndGameTriggerAndBonuses() {
        val engine = GameCatalog.engine(GameCatalog.ID_GLAZETILE) as GlazeTileEngine
        // 构造只差 1 块砖即可清空全场且填满第 0 行的局面（前 4 格已贴满，第 0 行备砖已放满第 4 色）
        val almostFullRow = "####." + ".".repeat(20)
        val board = GlazeTileEngine.Board(
            round = 4,
            factories = listOf(emptyList(), emptyList(), emptyList(), emptyList(), emptyList()),
            center = listOf(4),
            p0 = GlazeTileEngine.PlayerBoard(
                score = 10,
                patternColors = listOf(-1, -1, -1, -1, -1),
                patternCounts = listOf(0, 0, 0, 0, 0),
                wall = almostFullRow,
            ),
            p1 = GlazeTileEngine.PlayerBoard(score = 5),
            turn = 0,
        )
        // 取中央池的 4 号色放进第 0 行 -> 全场清空 -> 上墙连成 5 块横行(+5分) + 终局横行奖分(+2分) = 17 分，玩家 1 胜
        val after = engine.applyToken(board, "take:-1,4,0")
        assertNotNull(after)
        assertEquals(0, after!!.outcome)
        assertEquals(17, after.p0.score)
    }

    @Test
    fun glazeTileSinglePlayerAiPlaysCleanly() {
        val engine = GameCatalog.engine(GameCatalog.ID_GLAZETILE) as GlazeTileEngine
        val state = engine.startNew(seed = 99L, nowMillis = 1000L, options = playFunOptions(GameMode.SINGLE, boardSize = 5, localSide = 0))
        val b0 = engine.decodeBoard(state)
        val color = b0.factories[0].first()
        val step = engine.handleAction(
            state,
            PLAYFUN_ACTION_TAP,
            mapOf("kind" to "take", "source" to "0", "color" to color.toString(), "row" to "1"),
            nowMillis = 2000L,
        )
        assertTrue(step.changed)
        val b1 = engine.decodeBoard(step.state)
        assertEquals(0, b1.turn) // AI 已自动完成一次合法取砖并交回玩家
    }

    @Test
    fun artilleryTerrainGenerationAndLanCommitSync() {
        val engine = GameCatalog.engine(GameCatalog.ID_ARTILLERY) as ArtilleryEngine
        val host = engine.startNew(seed = 88L, nowMillis = 1000L, options = playFunOptions(GameMode.LAN_2P, boardSize = 160, localSide = 0))
        val client = engine.startNew(seed = 88L, nowMillis = 1000L, options = playFunOptions(GameMode.LAN_2P, boardSize = 160, localSide = 1))
        val bHost = engine.decodeBoard(host)
        val bClient = engine.decodeBoard(client)

        assertEquals(ArtilleryEngine.SAMPLES, bHost.terrain.size)
        assertEquals(bHost.terrain, bClient.terrain)
        // 两端入海、中部高于海平面
        assertTrue(bHost.terrain[80] < ArtilleryEngine.WATER_Y - 80)

        val blastedTerrain = bHost.terrain.mapIndexed { idx, h -> if (idx in 125..135) h + 28 else h }
        val payload = ArtilleryEngine.CommitPayload(
            terrain = blastedTerrain,
            t0 = bHost.t0,
            t1 = bHost.t1.copy(hp = 68),
            turn = 1,
            wind = -4,
            outcome = -1,
            shot = ArtilleryEngine.ShotRecord(shooter = 0, startX = bHost.t0.x, angle = 48f, power = 72f, weapon = 2, wind = bHost.wind),
            event = "重炮弹直击蓝方！造成 32 伤害",
        )
        val step = engine.handleAction(
            host,
            PLAYFUN_ACTION_TAP,
            mapOf("kind" to "commit", "payload" to playFunJson.encodeToString(payload)),
            nowMillis = 2000L,
        )
        assertTrue(step.changed)
        val remote = engine.applyRemoteMove(client, engine.lastMoveToken(step.state), nowMillis = 2100L)
        assertTrue(remote.changed)
        val synced = engine.decodeBoard(remote.state)
        assertEquals(68, synced.t1.hp)
        assertEquals(-4, synced.wind)
        assertEquals(1, synced.turn)
    }
}
