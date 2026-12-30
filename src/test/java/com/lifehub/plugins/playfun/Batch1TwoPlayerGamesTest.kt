package com.lifehub.plugins.playfun

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Batch1TwoPlayerGamesTest {

    @Test
    fun quoridorJumpDiagonalAndWallBfsValidation() {
        val def = GameCatalog.find(GameCatalog.ID_QUORIDOR)!!
        val engine = QuoridorEngine(def)

        // 1. 面对面直跳测试：p0 在 (4,4)，p1 在 (3,4)，无阻挡时 p0 可直接跳至 (2,4)
        val faceBoard = QuoridorEngine.Board(p0Row = 4, p0Col = 4, p1Row = 3, p1Col = 4)
        val movesOpen = engine.validPawnMoves(faceBoard, 0)
        assertTrue((2 to 4) in movesOpen)
        assertFalse((3 to 4) in movesOpen)

        // 2. 直跳背后被横板阻挡时，应允许斜跳到 (3,3) 与 (3,5)
        val blockedBehind = faceBoard.copy(walls = listOf(QuoridorEngine.Wall(2, 4, "H")))
        val movesDiag = engine.validPawnMoves(blockedBehind, 0)
        assertFalse((2 to 4) in movesDiag)
        assertTrue((3 to 3) in movesDiag)
        assertTrue((3 to 5) in movesDiag)

        // 3. BFS 封路校验：用 4 块横板加 1 块竖板将第 0 行彻底封死时，最后一块必须被拒绝
        val almostSealed = QuoridorEngine.Board(
            walls = listOf(
                QuoridorEngine.Wall(0, 0, "H"),
                QuoridorEngine.Wall(0, 2, "H"),
                QuoridorEngine.Wall(0, 4, "H"),
                QuoridorEngine.Wall(0, 6, "H"),
            ),
        )
        // 此时仅剩 (0,8)-(1,8) 通路，放竖板 V(0,7) 会将 p1 封死在左侧或阻断通路
        val sealWall = QuoridorEngine.Wall(0, 7, "V")
        // 放完 V(0,7) 后，(0,0..7) 无法到达 row=8，p1 在 (0,4) 将被彻底封死！
        assertFalse(engine.canPlaceWall(almostSealed, 0, sealWall))
    }

    @Test
    fun quoridorLanTurnBasedSyncAndSingleAi() {
        val def = GameCatalog.find(GameCatalog.ID_QUORIDOR)!!
        val engine = QuoridorEngine(def)

        // LAN 双方初始状态
        var hostState = engine.startNew(42L, 1000L, playFunOptions(GameMode.LAN_2P, 9, localSide = 0))
        var clientState = engine.startNew(42L, 1000L, playFunOptions(GameMode.LAN_2P, 9, localSide = 1))

        // 房主向上走一步 (8,4) -> (7,4)
        val hostStep = engine.handleTap(hostState, mapOf("kind" to "move", "row" to "7", "col" to "4"), 2000L)
        assertTrue(hostStep.changed)
        hostState = hostStep.state
        val token = engine.lastMoveToken(hostState)
        assertEquals("m:7,4", token)

        // 客户端重放该移动
        val clientSync = engine.applyRemoteMove(clientState, token!!, 2100L)
        assertTrue(clientSync.changed)
        clientState = clientSync.state
        assertEquals(7, engine.decodeBoard(clientState).p0Row)
        assertEquals(1, engine.decodeBoard(clientState).turn)

        // 单人模式玩家走一步后 AI 自动应答
        val singleStart = engine.startNew(77L, 1000L, playFunOptions(GameMode.SINGLE, 9, localSide = 0))
        val afterPlayer = engine.handleTap(singleStart, mapOf("kind" to "move", "row" to "7", "col" to "4"), 2000L)
        assertTrue(afterPlayer.changed)
        assertEquals(2, afterPlayer.state.steps)
        assertEquals(0, engine.decodeBoard(afterPlayer.state).turn)
    }

    @Test
    fun battleshipHiddenFleetLanAndSingleCombat() {
        val def = GameCatalog.find(GameCatalog.ID_BATTLESHIP)!!
        val engine = BattleshipEngine(def)

        // 随机舰队完整性测试
        val fleet = engine.generateRandomFleet(Random(1234L))
        assertTrue(engine.isFleetComplete(fleet))

        // LAN 隐藏布阵同步测试
        var host = engine.startNew(100L, 1000L, playFunOptions(GameMode.LAN_2P, 10, localSide = 0))
        var client = engine.startNew(100L, 1000L, playFunOptions(GameMode.LAN_2P, 10, localSide = 1))

        val hostReady = engine.handleTap(host, mapOf("kind" to "ready"), 2000L)
        assertTrue(hostReady.changed)
        host = hostReady.state
        val hostDeployToken = engine.lastMoveToken(host)
        assertNotNull(hostDeployToken)
        assertTrue(hostDeployToken!!.startsWith("deploy:0:"))

        // 客户端接收房主部署
        val clientRecv = engine.applyRemoteMove(client, hostDeployToken, 2100L)
        assertTrue(clientRecv.changed)
        client = clientRecv.state

        // 客户端准备开火，双方自动进入 BATTLE
        val clientReady = engine.handleTap(client, mapOf("kind" to "ready"), 2200L)
        assertTrue(clientReady.changed)
        client = clientReady.state
        assertEquals(BattleshipEngine.PHASE_BATTLE, engine.decodeBoard(client).phase)

        val hostRecv = engine.applyRemoteMove(host, engine.lastMoveToken(client)!!, 2300L)
        assertTrue(hostRecv.changed)
        host = hostRecv.state
        assertEquals(BattleshipEngine.PHASE_BATTLE, engine.decodeBoard(host).phase)

        // 确认 extraFieldValues 绝不泄露未击沉的敌舰，且每个字段严格遵守 500 字符上限！
        val hostFv = engine.extraFieldValues(host, GameMode.LAN_2P)
        assertTrue(hostFv["bs_enemy_ships"].isNullOrEmpty())
        assertTrue(hostFv.values.all { it.length <= 500 })

        // 房主命中敌方一艘船的所有格子应触发连击且揭晓该船
        val enemyDestroyer = engine.decodeBoard(host).p1Ships.first { it.id == "destroyer" }
        for ((r, c) in enemyDestroyer.cells()) {
            val fireStep = engine.handleTap(host, mapOf("kind" to "fire", "row" to "$r", "col" to "$c"), 3000L)
            assertTrue(fireStep.changed)
            host = fireStep.state
            // 命中保持房主回合（连击）
            assertEquals(0, engine.decodeBoard(host).turn)
        }
        val afterSinkFv = engine.extraFieldValues(host, GameMode.LAN_2P)
        assertEquals("destroyer", afterSinkFv["bs_enemy_sunk"])
        assertTrue(afterSinkFv["bs_enemy_ships"]!!.startsWith("destroyer,"))
        assertTrue(afterSinkFv.values.all { it.length <= 500 })
    }

    @Test
    fun airHockeyConfigAndCatalogRegistered() {
        val def = GameCatalog.find(GameCatalog.ID_AIRHOCKEY)!!
        assertTrue(def.supportsLocal2P)
        assertTrue(def.supportsSingle)
        assertEquals(GameCategory.ARCADE, def.category)

        val engine = AirHockeyEngine(def)
        val s0 = engine.startNew(1L, 1000L, playFunOptions(GameMode.LOCAL_2P, 7, 0))
        val step = engine.handleAction(
            s0,
            AirHockeyEngine.ACTION_CONFIG,
            mapOf("playMode" to "single", "targetScore" to "11", "aiLevel" to "3"),
            2000L,
        )
        assertTrue(step.changed)
        assertEquals(GameMode.SINGLE, step.state.mode)
        val b = engine.decodeBoard(step.state)
        assertEquals(11, b.targetScore)
        assertEquals(3, b.aiLevel)
    }
}
