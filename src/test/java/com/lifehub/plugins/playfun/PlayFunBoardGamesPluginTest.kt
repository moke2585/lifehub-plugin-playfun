package com.lifehub.plugins.playfun

import com.lifehub.app.plugin.runtime.dataSourceKey
import com.lifehub.app.plugins.testing.FakePluginStorage
import com.lifehub.pluginapi.HostLanSendResult
import com.lifehub.pluginapi.HostLanStatusResult
import com.lifehub.pluginapi.PluginAction
import com.lifehub.pluginapi.PluginActionContext
import com.lifehub.pluginapi.PluginActionRequest
import com.lifehub.pluginapi.PluginActionResult
import com.lifehub.pluginapi.PluginDataResult
import com.lifehub.pluginapi.PluginLanEventRequest
import com.lifehub.pluginapi.PluginLanEventResponse
import com.lifehub.pluginapi.PluginLanEventTypes
import com.lifehub.pluginapi.PluginPageDataContext
import com.lifehub.pluginapi.PluginPageDataRequest
import com.lifehub.pluginapi.PluginQrScanContract
import com.lifehub.pluginapi.PluginStorage
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 棋盘游戏（中国象棋 / 五子棋）插件流程：详情、人机对局、回合制联机、二维码与历史记录。 */
class PlayFunBoardGamesPluginTest {

    private val storage = FakePluginStorage()
    private lateinit var bridge: FakeLanBridge
    private var now = 1_700_000_000_000L
    private var nextSeed = 424242L
    private val pluginId = PlayFunPlugin.PLUGIN_ID
    private val xiangqi: PlayFunGameEngine = GameCatalog.engine(GameCatalog.ID_XIANGQI)!!
    private val gomoku: PlayFunGameEngine = GameCatalog.engine(GameCatalog.ID_GOMOKU)!!

    @Before
    fun setUp() {
        bridge = FakeLanBridge()
        PlayFunRuntime.lan = bridge
        PlayFunRuntime.clock = { now }
        PlayFunRuntime.seedGenerator = { nextSeed }
        PlayFunRuntime.qrScanSupported = { false }
    }

    @After
    fun tearDown() {
        PlayFunRuntime.lan = null
        PlayFunRuntime.clock = System::currentTimeMillis
        PlayFunRuntime.seedGenerator = { kotlin.random.Random.nextLong() }
        PlayFunRuntime.qrScanSupported = { false }
    }

    // ------------------------------------------------------------------
    // 详情页与单人（人机对战）
    // ------------------------------------------------------------------

    @Test
    fun boardDetailShowsStatsAndStartsXiangqiSingle() {
        val detail = data(PlayFunPlugin.SOURCE_DETAIL, mapOf("gameId" to GameCatalog.ID_XIANGQI))
        assertEquals(listOf("胜局", "负局", "游玩次数"), detail.metrics.map { it.label })
        assertEquals(listOf("0", "0", "0"), detail.metrics.map { it.value })
        assertEquals("rules", detail.items.first().id)
        assertTrue(detail.items.first().title.contains("中国象棋"))
        assertTrue(detail.items.first().title.contains("人机对战"))
        assertTrue(detail.items.first().subtitle.contains("红方先行"))
        assertEquals("no_record", detail.items[1].id)
        assertTrue(detail.fieldValues.isEmpty())

        PlayFunStore.addHistory(
            storage,
            HistoryDraft(
                GameCatalog.ID_XIANGQI, GameMode.SINGLE, GameCategory.BOARD,
                HistoryResult.WIN, 0, 0, 24, 110, boardSize = 10, statsKey = "xiangqi",
            ),
            playedAt = now,
        )
        PlayFunStore.addHistory(
            storage,
            HistoryDraft(
                GameCatalog.ID_XIANGQI, GameMode.LAN_2P, GameCategory.BOARD,
                HistoryResult.LOSE, 0, 0, 30, 150, boardSize = 10, statsKey = "xiangqi",
            ),
            playedAt = now + 1,
            opponentName = "阿明",
        )
        val withRecords = data(PlayFunPlugin.SOURCE_DETAIL, mapOf("gameId" to GameCatalog.ID_XIANGQI))
        assertEquals(listOf("1", "1", "2"), withRecords.metrics.map { it.value })
        val recent = withRecords.items.drop(2)
        assertEquals(2, recent.size)
        assertTrue(recent.first().title.contains("中国象棋 · 9×10"))

        val start = action(PlayFunPlugin.ACTION_GAME_START, mapOf("gameId" to GameCatalog.ID_XIANGQI))
        val nav = start as PluginActionResult.Navigate
        assertEquals("xiangqi_play", nav.pageId)
        assertEquals(GameCatalog.ID_XIANGQI, nav.params["gameId"])
        assertEquals("single", nav.params["mode"])
        assertNull(nav.params["side"])
        assertNotNull(PlayFunStore.loadActive(storage, "xiangqi"))
        assertEquals(GameCatalog.ID_XIANGQI, PlayFunStore.loadSettings(storage).lastGameId)

        val playParams = mapOf("gameId" to GameCatalog.ID_XIANGQI, "mode" to "single")
        val play = data(PlayFunPlugin.SOURCE_PLAY, playParams)
        assertEquals(10, play.motionBoard!!.rows)
        assertEquals(9, play.motionBoard!!.cols)
        assertEquals(32, play.motionBoard!!.items.size)
        assertTrue(play.motionBoard!!.subtitle.contains("中国象棋"))
        assertTrue(play.motionBoard!!.subtitle.contains("人机对战"))
        assertEquals(listOf("状态", "步数", "战绩"), play.metrics.map { it.label })
        // 前面已写入 1 胜 1 负的历史记录
        assertEquals(listOf("轮到你", "0", "1 胜 1 负"), play.metrics.map { it.value })
        assertEquals(10, play.items.size)
        assertTrue(play.items.first().subtitle.contains("文本棋盘 9×10（旧宿主降级视图）"))

        // 未选子点空格 → 提示；选中红兵 → 局部刷新并出现落点提示
        val noSelection = action(
            PlayFunPlugin.ACTION_PLAY_TAP,
            playParams + mapOf("row" to "5", "col" to "0"),
            pageId = "xiangqi_play",
        )
        assertTrue(noSelection is PluginActionResult.Failure)
        assertEquals("请先选择要走的棋子", (noSelection as PluginActionResult.Failure).message)

        val select = action(
            PlayFunPlugin.ACTION_PLAY_TAP,
            playParams + mapOf("row" to "6", "col" to "0"),
            pageId = "xiangqi_play",
        )
        assertRefresh(select, PlayFunPlugin.SOURCE_PLAY)
        val selectedPlay = data(PlayFunPlugin.SOURCE_PLAY, playParams)
        assertTrue(selectedPlay.motionBoard!!.items.any { it.subLabel == "已选" })
        assertTrue(selectedPlay.motionBoard!!.items.any { it.id == "hint-${5 * 9 + 0}" })

        // 走兵后 AI（黑方）自动回应：步数 2，轮到玩家
        val move = action(
            PlayFunPlugin.ACTION_PLAY_TAP,
            playParams + mapOf("row" to "5", "col" to "0"),
            pageId = "xiangqi_play",
        )
        assertRefresh(move, PlayFunPlugin.SOURCE_PLAY)
        val afterMove = PlayFunStore.loadActive(storage, "xiangqi")!!
        assertEquals(2, afterMove.steps)
        assertFalse(afterMove.finished)
        assertEquals(
            listOf("轮到你", "2", "1 胜 1 负"),
            data(PlayFunPlugin.SOURCE_PLAY, playParams).metrics.map { it.value },
        )

        val undo = action(PlayFunPlugin.ACTION_PLAY_UNDO, playParams, pageId = "xiangqi_play")
        assertRefresh(undo, PlayFunPlugin.SOURCE_PLAY)
        assertEquals(0, PlayFunStore.loadActive(storage, "xiangqi")!!.steps)

        // 再走一步后重开
        action(PlayFunPlugin.ACTION_PLAY_TAP, playParams + mapOf("row" to "6", "col" to "0"), pageId = "xiangqi_play")
        action(PlayFunPlugin.ACTION_PLAY_TAP, playParams + mapOf("row" to "5", "col" to "0"), pageId = "xiangqi_play")
        assertEquals(2, PlayFunStore.loadActive(storage, "xiangqi")!!.steps)
        val restart = action(PlayFunPlugin.ACTION_PLAY_RESTART, playParams, pageId = "xiangqi_play")
        assertTrue(restart is PluginActionResult.Refresh)
        val restarted = PlayFunStore.loadActive(storage, "xiangqi")!!
        assertEquals(0, restarted.steps)
        assertEquals(XIANGQI_INITIAL_CELLS, xiangqi.decodeXiangqiTest(restarted).cells)

        // 主动结束：写历史并清存档
        now += 65_000L
        action(PlayFunPlugin.ACTION_PLAY_TAP, playParams + mapOf("row" to "6", "col" to "0"), pageId = "xiangqi_play")
        action(PlayFunPlugin.ACTION_PLAY_TAP, playParams + mapOf("row" to "5", "col" to "0"), pageId = "xiangqi_play")
        val end = action(PlayFunPlugin.ACTION_PLAY_END, playParams, pageId = "xiangqi_play")
        assertEquals("hub", (end as PluginActionResult.Navigate).pageId)
        assertNull(PlayFunStore.loadActive(storage, "xiangqi"))
        val record = PlayFunStore.loadHistory(storage).first()
        assertEquals(GameCatalog.ID_XIANGQI, record.gameId)
        assertEquals(GameMode.SINGLE, record.mode)
        assertEquals(HistoryResult.FINISHED, record.result)
        assertEquals("xiangqi", record.statsKey)
        assertEquals(10, record.boardSize)
        assertEquals("主动结束", record.note)
        val history = data(PlayFunPlugin.SOURCE_HISTORY)
        val item = history.items.first()
        assertEquals("中国象棋 · 9×10 · 单人", item.title)
        assertTrue(item.subtitle.contains("共 2 步"))
        assertTrue(item.subtitle.contains("主动结束"))
        assertEquals("再来一局", item.actions.first().label)

        // 历史「再来一局」：单人重开并进入棋盘对局页
        val replay = action(
            PlayFunPlugin.ACTION_HISTORY_REPLAY,
            mapOf("gameId" to GameCatalog.ID_XIANGQI, "mode" to GameMode.SINGLE.name, "side" to record.boardSize.toString()),
        )
        val replayNav = replay as PluginActionResult.Navigate
        assertEquals("xiangqi_play", replayNav.pageId)
        assertEquals("single", replayNav.params["mode"])
        assertNotNull(PlayFunStore.loadActive(storage, "xiangqi"))
    }

    @Test
    fun gomokuSingleFlowPlacementUndoAndWinWritesHistoryOnce() {
        val start = action(PlayFunPlugin.ACTION_GAME_START, mapOf("gameId" to GameCatalog.ID_GOMOKU))
        val nav = start as PluginActionResult.Navigate
        assertEquals("gomoku_play", nav.pageId)
        assertEquals(GameCatalog.ID_GOMOKU, nav.params["gameId"])
        assertNotNull(PlayFunStore.loadActive(storage, "gomoku"))

        val playParams = mapOf("gameId" to GameCatalog.ID_GOMOKU, "mode" to "single")
        val initial = data(PlayFunPlugin.SOURCE_PLAY, playParams)
        assertEquals(12, initial.motionBoard!!.rows)
        assertEquals(12, initial.motionBoard!!.cols)
        assertTrue(initial.motionBoard!!.items.isEmpty())
        assertEquals(listOf("状态", "步数", "战绩"), initial.metrics.map { it.label })
        assertEquals(12, initial.items.size)

        val place = action(
            PlayFunPlugin.ACTION_PLAY_TAP,
            playParams + mapOf("row" to "5", "col" to "5"),
            pageId = "gomoku_play",
        )
        assertRefresh(place, PlayFunPlugin.SOURCE_PLAY)
        val afterPlace = PlayFunStore.loadActive(storage, "gomoku")!!
        assertEquals(2, afterPlace.steps)
        val board = gomoku.decodeGomokuTest(afterPlace)
        assertEquals('X', board.cells[5 * 12 + 5])
        assertEquals(1, board.cells.count { it == 'O' })
        val playAfter = data(PlayFunPlugin.SOURCE_PLAY, playParams)
        assertEquals(2, playAfter.motionBoard!!.items.size)
        assertEquals(setOf("黑", "白"), playAfter.motionBoard!!.items.map { it.label }.toSet())
        assertEquals("2", playAfter.metrics[1].value)

        val occupied = action(
            PlayFunPlugin.ACTION_PLAY_TAP,
            playParams + mapOf("row" to "5", "col" to "5"),
            pageId = "gomoku_play",
        )
        assertTrue(occupied is PluginActionResult.Failure)
        assertEquals("这里已经有棋子了", (occupied as PluginActionResult.Failure).message)

        val undo = action(PlayFunPlugin.ACTION_PLAY_UNDO, playParams, pageId = "gomoku_play")
        assertRefresh(undo, PlayFunPlugin.SOURCE_PLAY)
        assertEquals(0, PlayFunStore.loadActive(storage, "gomoku")!!.steps)

        // 构造玩家四连局面，直接落子连五获胜并立即写入历史
        val cells = CharArray(GOMOKU_CELLS) { '.' }
        for (col in 2..5) cells[4 * 12 + col] = 'X'
        val winningBoard = GomokuBoardState(cells = cells.concatToString(), turn = 0, lastCell = 4 * 12 + 5)
        val winningState = GameStateEnvelope(
            gameId = GameCatalog.ID_GOMOKU,
            mode = GameMode.SINGLE,
            seed = 5L,
            startedAt = now - 30_000L,
            steps = 4,
            boardJson = playFunJson.encodeToString(winningBoard),
            boardSize = 12,
        )
        PlayFunStore.saveActive(storage, "gomoku", winningState)
        val win = action(
            PlayFunPlugin.ACTION_PLAY_TAP,
            playParams + mapOf("row" to "4", "col" to "6"),
            pageId = "gomoku_play",
        )
        assertTrue(win is PluginActionResult.Refresh)
        assertEquals("五子连珠，获胜！", (win as PluginActionResult.Refresh).message)
        val finished = PlayFunStore.loadActive(storage, "gomoku")!!
        assertTrue(finished.finished)
        assertEquals(HistoryResult.WIN, finished.result)
        val winningPlay = data(PlayFunPlugin.SOURCE_PLAY, playParams)
        assertEquals(listOf("胜利", "5"), winningPlay.metrics.take(2).map { it.value })
        assertTrue(winningPlay.motionBoard!!.items.any { it.level == 12 && it.tone.name == "POSITIVE" })

        val history = PlayFunStore.loadHistory(storage)
        assertEquals(1, history.size)
        val record = history.single()
        assertEquals(GameCatalog.ID_GOMOKU, record.gameId)
        assertEquals(HistoryResult.WIN, record.result)
        assertEquals("五子连珠", record.note)
        assertEquals("gomoku_12x12", record.statsKey)
        assertEquals(12, record.boardSize)

        // 已结束的存档不算「继续未完成」，也不再出现在大厅入口
        assertFalse(data(PlayFunPlugin.SOURCE_HUB).items.any { it.id == "resume_gomoku" })

        // 从对局设置页结束本局：已结算过，不再重复写历史
        val end = action(PlayFunPlugin.ACTION_BOARD_OPTIONS_END, emptyMap(), pageId = "board_options")
        assertEquals("hub", (end as PluginActionResult.Navigate).pageId)
        assertNull(PlayFunStore.loadActive(storage, "gomoku"))
        assertEquals(1, PlayFunStore.loadHistory(storage).size)
        val historyItem = data(PlayFunPlugin.SOURCE_HISTORY).items.single()
        assertEquals("五子棋 · 12×12 · 单人", historyItem.title)
        assertTrue(historyItem.subtitle.contains("五子连珠"))
    }

    // ------------------------------------------------------------------
    // 回合制联机：中国象棋
    // ------------------------------------------------------------------

    @Test
    fun xiangqiLanHostClientMoveSyncAndBothSidesRecordResult() {
        val created = action(PlayFunPlugin.ACTION_LOBBY_CREATE, mapOf("gameId" to GameCatalog.ID_XIANGQI))
        assertRefresh(created, PlayFunPlugin.SOURCE_LOBBY)
        assertEquals(listOf(GameCatalog.ID_XIANGQI), bridge.startedRooms)
        assertEquals(10, PlayFunStore.loadLanSession(storage)!!.boardSize)

        val lobby = data(PlayFunPlugin.SOURCE_LOBBY, mapOf("gameId" to GameCatalog.ID_XIANGQI))
        assertEquals(listOf("状态", "角色", "房间地址", "规格", "对手"), lobby.metrics.map { it.label })
        assertEquals("9×10", lobby.metrics[3].value)
        assertTrue(lobby.fieldValues.isEmpty())
        val qr = lobby.qrCode!!
        assertTrue(qr.payload.contains("game=xiangqi"))
        assertFalse(qr.payload.contains("size="))
        val target = PlayFunQrCode.parse(qr.payload)!!
        assertEquals(GameCatalog.ID_XIANGQI, target.gameId)
        assertNull(target.boardSize)

        // 棋盘游戏规格固定，房主不能切换 2048 式棋盘规格
        val resized = action(
            PlayFunPlugin.ACTION_LOBBY_BOARD_SIZE,
            mapOf("board_size" to "5x5"),
            pageId = "lobby",
        )
        assertTrue(resized is PluginActionResult.Failure)
        assertTrue((resized as PluginActionResult.Failure).message.contains("规格固定"))

        lanEvent(PluginLanEventTypes.PEER_CONNECTED, peerId = "guest-1")
        lanEvent(
            PluginLanEventTypes.PEER_MESSAGE,
            peerId = "guest-1",
            payloadJson = playFunJson.encodeToString(
                PlayFunLan.PeerMessage(type = PlayFunLan.MSG_HELLO, name = "阿明", boardSize = 10),
            ),
        )
        val started = action(PlayFunPlugin.ACTION_LOBBY_START, mapOf("gameId" to GameCatalog.ID_XIANGQI))
        val nav = started as PluginActionResult.Navigate
        assertEquals("xiangqi_play", nav.pageId)
        assertEquals("lan", nav.params["mode"])
        val startMessage = playFunJson.decodeFromString<PlayFunLan.PeerMessage>(bridge.sent.last())
        assertEquals(PlayFunLan.MSG_START, startMessage.type)
        assertEquals(GameCatalog.ID_XIANGQI, startMessage.gameId)
        assertEquals(10, startMessage.boardSize)
        assertEquals(0, PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID)!!.localSide)

        val playParams = mapOf("gameId" to GameCatalog.ID_XIANGQI, "mode" to "lan")
        val play = data(PlayFunPlugin.SOURCE_PLAY, playParams)
        assertEquals(listOf("状态", "步数", "对手"), play.metrics.map { it.label })
        assertEquals(listOf("轮到你", "0", "阿明"), play.metrics.map { it.value })

        // 选中只刷新本地舞台，不发同步消息
        val sentBeforeSelect = bridge.sent.size
        val select = action(
            PlayFunPlugin.ACTION_PLAY_TAP,
            playParams + mapOf("row" to "6", "col" to "0"),
            pageId = "xiangqi_play",
        )
        assertRefresh(select, PlayFunPlugin.SOURCE_PLAY)
        assertEquals(sentBeforeSelect, bridge.sent.size)

        // 走子后发送 move token；随后未轮到自己不能操作
        val move = action(
            PlayFunPlugin.ACTION_PLAY_TAP,
            playParams + mapOf("row" to "5", "col" to "0"),
            pageId = "xiangqi_play",
        )
        assertRefresh(move, PlayFunPlugin.SOURCE_PLAY)
        val moveMessage = playFunJson.decodeFromString<PlayFunLan.PeerMessage>(bridge.sent.last())
        assertEquals(PlayFunLan.MSG_MOVE, moveMessage.type)
        assertEquals("6,0,5,0", moveMessage.move)
        assertEquals(1, PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID)!!.steps)
        val tooEarly = action(
            PlayFunPlugin.ACTION_PLAY_TAP,
            playParams + mapOf("row" to "3", "col" to "0"),
            pageId = "xiangqi_play",
        )
        assertTrue(tooEarly is PluginActionResult.Failure)
        assertEquals("还没轮到你走棋", (tooEarly as PluginActionResult.Failure).message)

        // 另一台设备（客户端 storage）重放房主的 move token，局面与房主一致并轮到黑方
        val clientStorage = FakePluginStorage()
        val clientState = xiangqi.startNew(
            seed = 424242L,
            nowMillis = now,
            options = playFunOptions(GameMode.LAN_2P, 10, localSide = 1),
        )
        PlayFunStore.saveActive(clientStorage, PlayFunStore.LAN_GAME_ID, clientState)
        PlayFunStore.saveLanSession(
            clientStorage,
            LanSession(
                role = PlayFunLan.ROLE_CLIENT,
                gameId = GameCatalog.ID_XIANGQI,
                phase = PlayFunLan.PHASE_PLAYING,
                seed = 424242L,
                startedAt = now,
                connected = true,
                opponentName = "房主",
                boardSize = 10,
            ),
        )
        val delivered = lanEventOn(
            clientStorage,
            PluginLanEventTypes.PEER_MESSAGE,
            payloadJson = playFunJson.encodeToString(
                PlayFunLan.PeerMessage(type = PlayFunLan.MSG_MOVE, gameId = GameCatalog.ID_XIANGQI, move = "6,0,5,0"),
            ),
            role = PlayFunLan.ROLE_CLIENT,
        )
        assertTrue(PlayFunPlugin.SOURCE_PLAY in delivered.refreshSourceIds)
        val clientAfterRemote = PlayFunStore.loadActive(clientStorage, PlayFunStore.LAN_GAME_ID)!!
        assertEquals(1, clientAfterRemote.steps)
        assertEquals(xiangqi.decodeXiangqiTest(clientAfterRemote).cells, xiangqi.decodeXiangqiTest(PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID)!!).cells)

        // 客户端执黑走卒 (3,0)->(4,0)，同样发出 move token
        actionOn(
            clientStorage,
            PlayFunPlugin.ACTION_PLAY_TAP,
            mapOf("gameId" to GameCatalog.ID_XIANGQI, "mode" to "lan", "row" to "3", "col" to "0"),
            pageId = "xiangqi_play",
        )
        actionOn(
            clientStorage,
            PlayFunPlugin.ACTION_PLAY_TAP,
            mapOf("gameId" to GameCatalog.ID_XIANGQI, "mode" to "lan", "row" to "4", "col" to "0"),
            pageId = "xiangqi_play",
        )
        val clientMove = playFunJson.decodeFromString<PlayFunLan.PeerMessage>(bridge.sent.last())
        assertEquals(PlayFunLan.MSG_MOVE, clientMove.type)
        assertEquals("3,0,4,0", clientMove.move)
        assertEquals(2, PlayFunStore.loadActive(clientStorage, PlayFunStore.LAN_GAME_ID)!!.steps)
        // 房主重放客户端 move token
        lanEvent(
            PluginLanEventTypes.PEER_MESSAGE,
            payloadJson = playFunJson.encodeToString(
                PlayFunLan.PeerMessage(type = PlayFunLan.MSG_MOVE, gameId = GameCatalog.ID_XIANGQI, move = "3,0,4,0"),
            ),
        )
        val hostAfter = PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID)!!
        assertEquals(2, hostAfter.steps)
        assertEquals(
            xiangqi.decodeXiangqiTest(hostAfter).cells,
            xiangqi.decodeXiangqiTest(PlayFunStore.loadActive(clientStorage, PlayFunStore.LAN_GAME_ID)!!).cells,
        )
    }

    @Test
    fun xiangqiLanCheckmateFinalizesBothSidesWithOppositeResults() {
        val boardCells = xiangqiCells(
            listOf(
                0 * 9 + 4 to 'k',
                1 * 9 + 8 to 'R',
                2 * 9 + 0 to 'R',
                9 * 9 + 4 to 'K',
                5 * 9 + 4 to 'P',
            ),
        )
        val board = XiangqiBoardState(cells = boardCells, ids = xiangqiIds(boardCells), turn = 0)
        val hostState = GameStateEnvelope(
            gameId = GameCatalog.ID_XIANGQI,
            mode = GameMode.LAN_2P,
            seed = 5L,
            startedAt = now - 5_000L,
            boardJson = playFunJson.encodeToString(board),
            boardSize = 10,
            localSide = 0,
        )
        PlayFunStore.saveActive(storage, PlayFunStore.LAN_GAME_ID, hostState)
        PlayFunStore.saveLanSession(
            storage,
            LanSession(
                role = PlayFunLan.ROLE_HOST,
                gameId = GameCatalog.ID_XIANGQI,
                phase = PlayFunLan.PHASE_PLAYING,
                seed = 5L,
                startedAt = now - 5_000L,
                connected = true,
                opponentName = "阿明",
                boardSize = 10,
            ),
        )
        val playParams = mapOf("gameId" to GameCatalog.ID_XIANGQI, "mode" to "lan")
        action(
            PlayFunPlugin.ACTION_PLAY_TAP,
            playParams + mapOf("row" to "2", "col" to "0"),
            pageId = "xiangqi_play",
        )
        val win = action(
            PlayFunPlugin.ACTION_PLAY_TAP,
            playParams + mapOf("row" to "0", "col" to "0"),
            pageId = "xiangqi_play",
        )
        val winRefresh = win as PluginActionResult.Refresh
        assertEquals(listOf(PlayFunPlugin.SOURCE_PLAY, PlayFunPlugin.SOURCE_LOBBY), winRefresh.sourceIds)
        assertEquals("将死对手，获胜！", winRefresh.message)
        val moveMessage = playFunJson.decodeFromString<PlayFunLan.PeerMessage>(bridge.sent.last())
        assertEquals(PlayFunLan.MSG_MOVE, moveMessage.type)
        assertEquals("2,0,0,0", moveMessage.move)

        val hostRecord = PlayFunStore.loadHistory(storage).single()
        assertEquals(GameCatalog.ID_XIANGQI, hostRecord.gameId)
        assertEquals(GameMode.LAN_2P, hostRecord.mode)
        assertEquals(HistoryResult.WIN, hostRecord.result)
        assertEquals("阿明", hostRecord.opponentName)
        assertEquals("将死对手", hostRecord.note)
        assertEquals("xiangqi", hostRecord.statsKey)
        assertEquals(1, hostRecord.steps)
        val hostSession = PlayFunStore.loadLanSession(storage)!!
        assertEquals(PlayFunLan.PHASE_FINISHED, hostSession.phase)
        assertTrue(hostSession.matchFinished)
        assertEquals("WIN", hostSession.localResult)
        val hostPlay = data(PlayFunPlugin.SOURCE_PLAY, playParams)
        assertEquals(listOf("胜利", "1", "阿明"), hostPlay.metrics.map { it.value })

        // 客户端收到同一 token：本地判定落败并写入自己的历史
        val clientStorage = FakePluginStorage()
        PlayFunStore.saveActive(
            clientStorage,
            PlayFunStore.LAN_GAME_ID,
            hostState.copy(localSide = 1),
        )
        PlayFunStore.saveLanSession(
            clientStorage,
            LanSession(
                role = PlayFunLan.ROLE_CLIENT,
                gameId = GameCatalog.ID_XIANGQI,
                phase = PlayFunLan.PHASE_PLAYING,
                seed = 5L,
                startedAt = now - 5_000L,
                connected = true,
                opponentName = "房主",
                boardSize = 10,
            ),
        )
        val delivered = lanEventOn(
            clientStorage,
            PluginLanEventTypes.PEER_MESSAGE,
            payloadJson = playFunJson.encodeToString(
                PlayFunLan.PeerMessage(type = PlayFunLan.MSG_MOVE, gameId = GameCatalog.ID_XIANGQI, move = "2,0,0,0"),
            ),
            role = PlayFunLan.ROLE_CLIENT,
        )
        assertTrue(PlayFunPlugin.SOURCE_LOBBY in delivered.refreshSourceIds)
        val clientRecord = PlayFunStore.loadHistory(clientStorage).single()
        assertEquals(HistoryResult.LOSE, clientRecord.result)
        assertEquals("房主", clientRecord.opponentName)
        assertEquals("被对手将死", clientRecord.note)
        assertEquals("xiangqi", clientRecord.statsKey)
        val clientSession = PlayFunStore.loadLanSession(clientStorage)!!
        assertEquals(PlayFunLan.PHASE_FINISHED, clientSession.phase)
        assertEquals("LOSE", clientSession.localResult)
        val clientPlay = dataOn(
            clientStorage,
            PlayFunPlugin.SOURCE_PLAY,
            mapOf("gameId" to GameCatalog.ID_XIANGQI, "mode" to "lan"),
        )
        assertEquals("落败", clientPlay.metrics.first().value)
    }

    // ------------------------------------------------------------------
    // 回合制联机：五子棋（断线判胜 / 设置页结束）
    // ------------------------------------------------------------------

    @Test
    fun gomokuLanMoveSyncAndOpponentDisconnectAwardsWin() {
        action(PlayFunPlugin.ACTION_LOBBY_CREATE, mapOf("gameId" to GameCatalog.ID_GOMOKU))
        assertEquals(12, PlayFunStore.loadLanSession(storage)!!.boardSize)
        val qr = data(PlayFunPlugin.SOURCE_LOBBY, mapOf("gameId" to GameCatalog.ID_GOMOKU)).qrCode!!
        val target = PlayFunQrCode.parse(qr.payload)!!
        assertEquals(GameCatalog.ID_GOMOKU, target.gameId)
        assertEquals(12, PlayFunStore.loadLanSession(storage)!!.boardSize)

        lanEvent(PluginLanEventTypes.PEER_CONNECTED, peerId = "guest-1")
        lanEvent(
            PluginLanEventTypes.PEER_MESSAGE,
            peerId = "guest-1",
            payloadJson = playFunJson.encodeToString(
                PlayFunLan.PeerMessage(type = PlayFunLan.MSG_HELLO, name = "小美", boardSize = 12),
            ),
        )
        val started = action(PlayFunPlugin.ACTION_LOBBY_START, mapOf("gameId" to GameCatalog.ID_GOMOKU))
        assertEquals("gomoku_play", (started as PluginActionResult.Navigate).pageId)
        val startMessage = playFunJson.decodeFromString<PlayFunLan.PeerMessage>(bridge.sent.last())
        assertEquals(12, startMessage.boardSize)

        val playParams = mapOf("gameId" to GameCatalog.ID_GOMOKU, "mode" to "lan")
        assertEquals(
            listOf("轮到你", "0", "小美"),
            data(PlayFunPlugin.SOURCE_PLAY, playParams).metrics.map { it.value },
        )
        val placed = action(
            PlayFunPlugin.ACTION_PLAY_TAP,
            playParams + mapOf("row" to "5", "col" to "5"),
            pageId = "gomoku_play",
        )
        assertRefresh(placed, PlayFunPlugin.SOURCE_PLAY)
        val moveMessage = playFunJson.decodeFromString<PlayFunLan.PeerMessage>(bridge.sent.last())
        assertEquals(PlayFunLan.MSG_MOVE, moveMessage.type)
        assertEquals("5,5", moveMessage.move)
        val waiting = action(
            PlayFunPlugin.ACTION_PLAY_TAP,
            playParams + mapOf("row" to "5", "col" to "6"),
            pageId = "gomoku_play",
        )
        assertTrue(waiting is PluginActionResult.Failure)
        assertEquals("还没轮到你落子", (waiting as PluginActionResult.Failure).message)
        assertEquals("等待对手", data(PlayFunPlugin.SOURCE_PLAY, playParams).metrics.first().value)

        val disconnected = lanEvent(PluginLanEventTypes.PEER_DISCONNECTED, peerId = "guest-1")
        assertTrue(PlayFunPlugin.SOURCE_PLAY in disconnected.refreshSourceIds)
        val record = PlayFunStore.loadHistory(storage).single()
        assertEquals(GameCatalog.ID_GOMOKU, record.gameId)
        assertEquals(GameMode.LAN_2P, record.mode)
        assertEquals(HistoryResult.WIN, record.result)
        assertEquals("对手已断开", record.note)
        assertEquals("gomoku_12x12", record.statsKey)
        assertEquals("小美", record.opponentName)
        assertEquals("胜利", data(PlayFunPlugin.SOURCE_PLAY, playParams).metrics.first().value)
        val session = PlayFunStore.loadLanSession(storage)!!
        assertEquals(PlayFunLan.PHASE_FINISHED, session.phase)
        assertFalse(session.connected)
    }

    @Test
    fun gomokuBoardOptionsEndClosesLanRoomAndKeepsSingleSave() {
        // 先留一份同游戏单人存档，再从联机对局设置页结束本局：只结束联机，不误删单人存档
        val single = gomoku.startNew(
            seed = 3L,
            nowMillis = now - 10_000L,
            options = playFunOptions(GameMode.SINGLE, 12, 0),
        )
        PlayFunStore.saveActive(storage, "gomoku", single)

        action(PlayFunPlugin.ACTION_LOBBY_CREATE, mapOf("gameId" to GameCatalog.ID_GOMOKU))
        lanEvent(PluginLanEventTypes.PEER_CONNECTED, peerId = "guest-1")
        lanEvent(
            PluginLanEventTypes.PEER_MESSAGE,
            peerId = "guest-1",
            payloadJson = playFunJson.encodeToString(
                PlayFunLan.PeerMessage(type = PlayFunLan.MSG_HELLO, name = "小美", boardSize = 12),
            ),
        )
        action(PlayFunPlugin.ACTION_LOBBY_START, mapOf("gameId" to GameCatalog.ID_GOMOKU))
        val playParams = mapOf("gameId" to GameCatalog.ID_GOMOKU, "mode" to "lan")
        action(
            PlayFunPlugin.ACTION_PLAY_TAP,
            playParams + mapOf("row" to "6", "col" to "6"),
            pageId = "gomoku_play",
        )

        val options = data(PlayFunPlugin.SOURCE_BOARD_OPTIONS)
        assertEquals(listOf("状态", "步数", "游戏", "模式"), options.metrics.map { it.label })
        assertEquals(listOf("等待对手", "1", "五子棋", "双人热点"), options.metrics.map { it.value })
        assertEquals("玩法规则", options.items.first().title)
        assertTrue(options.items.first().subtitle.contains("连成五子"))

        val back = action(PlayFunPlugin.ACTION_BOARD_BACK_PLAY, emptyMap(), pageId = "board_options")
        val backNav = back as PluginActionResult.Navigate
        assertEquals("gomoku_play", backNav.pageId)
        assertEquals("lan", backNav.params["mode"])

        val lobbyNav = action(PlayFunPlugin.ACTION_BOARD_OPEN_LOBBY, emptyMap(), pageId = "board_options")
        val lobbyNavigate = lobbyNav as PluginActionResult.Navigate
        assertEquals("lobby", lobbyNavigate.pageId)
        assertEquals(GameCatalog.ID_GOMOKU, lobbyNavigate.params["gameId"])

        val end = action(PlayFunPlugin.ACTION_BOARD_OPTIONS_END, emptyMap(), pageId = "board_options")
        assertEquals("hub", (end as PluginActionResult.Navigate).pageId)
        assertNull(PlayFunStore.loadLanSession(storage))
        assertNull(PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID))
        assertEquals(1, bridge.stopCalls)
        val record = PlayFunStore.loadHistory(storage).single()
        assertEquals(GameMode.LAN_2P, record.mode)
        assertEquals(HistoryResult.LOSE, record.result)
        assertEquals("主动结束", record.note)
        // 单人存档仍在，但 0 步未动过的空开局不占用大厅“继续未完成”入口
        val kept = PlayFunStore.loadActive(storage, "gomoku")
        assertNotNull(kept)
        assertEquals(0, kept!!.steps)
        assertEquals(GameMode.SINGLE, kept.mode)
        assertFalse(data(PlayFunPlugin.SOURCE_HUB).items.any { it.id == "resume_gomoku" })
    }

    // ------------------------------------------------------------------
    // 棋盘设置页 / 扫码加入 / 大厅继续
    // ------------------------------------------------------------------

    @Test
    fun boardOptionsShowsCurrentGameAndNavigates() {
        action(PlayFunPlugin.ACTION_GAME_START, mapOf("gameId" to GameCatalog.ID_XIANGQI))
        val playParams = mapOf("gameId" to GameCatalog.ID_XIANGQI, "mode" to "single")
        action(PlayFunPlugin.ACTION_PLAY_TAP, playParams + mapOf("row" to "6", "col" to "0"), pageId = "xiangqi_play")
        action(PlayFunPlugin.ACTION_PLAY_TAP, playParams + mapOf("row" to "5", "col" to "0"), pageId = "xiangqi_play")

        val options = data(PlayFunPlugin.SOURCE_BOARD_OPTIONS)
        assertEquals(listOf("状态", "步数", "游戏", "模式"), options.metrics.map { it.label })
        assertEquals(listOf("轮到你", "2", "中国象棋", "人机对战"), options.metrics.map { it.value })
        assertEquals("rules", options.items.first().id)
        assertTrue(options.items.first().subtitle.contains("红方先行"))

        val back = action(PlayFunPlugin.ACTION_BOARD_BACK_PLAY, emptyMap(), pageId = "board_options")
        val nav = back as PluginActionResult.Navigate
        assertEquals("xiangqi_play", nav.pageId)
        assertEquals(GameCatalog.ID_XIANGQI, nav.params["gameId"])
        assertEquals("single", nav.params["mode"])

        val lobby = action(PlayFunPlugin.ACTION_BOARD_OPEN_LOBBY, emptyMap(), pageId = "board_options")
        assertEquals("lobby", (lobby as PluginActionResult.Navigate).pageId)

        val end = action(PlayFunPlugin.ACTION_BOARD_OPTIONS_END, emptyMap(), pageId = "board_options")
        assertEquals("hub", (end as PluginActionResult.Navigate).pageId)
        assertNull(PlayFunStore.loadActive(storage, "xiangqi"))
        val record = PlayFunStore.loadHistory(storage).single()
        assertEquals(HistoryResult.FINISHED, record.result)
        assertEquals("主动结束", record.note)
        assertEquals("xiangqi", record.statsKey)
        // 无对局时打开设置页返回空态
        val empty = data(PlayFunPlugin.SOURCE_BOARD_OPTIONS)
        assertEquals("暂无对局", empty.emptyTitle)
    }

    @Test
    fun qrScanForBoardGameJoinsWithoutTouching2048BoardSizePreference() {
        val payload = PlayFunQrCode.encode("10.142.8.240", 46471, GameCatalog.ID_GOMOKU)
        assertEquals("lifehub://playfun/join?host=10.142.8.240&port=46471&game=gomoku", payload)
        assertEquals(null, PlayFunQrCode.parse(payload)?.boardSize)
        // 非法的 size 对棋盘游戏无意义，解析仍只接受合法游戏
        assertEquals(GameCatalog.ID_XIANGQI, PlayFunQrCode.parse("lifehub://playfun/join?host=10.0.0.2&port=8080&game=xiangqi&size=5x5")?.gameId)

        val result = action(
            PlayFunPlugin.ACTION_LOBBY_SCAN_RESULT,
            mapOf(PluginQrScanContract.PARAM_PAYLOAD to payload),
        )
        assertRefresh(result, PlayFunPlugin.SOURCE_LOBBY)
        val join = bridge.joined.single()
        assertEquals("10.142.8.240", join.first)
        assertEquals(46471, join.second)
        val session = PlayFunStore.loadLanSession(storage)!!
        assertEquals(PlayFunLan.ROLE_CLIENT, session.role)
        assertEquals(GameCatalog.ID_GOMOKU, session.gameId)
        assertEquals(12, session.boardSize)
        // 2048 的棋盘规格偏好不被棋盘游戏污染
        assertEquals(4, PlayFunStore.loadSettings(storage).boardSize)
        // 加入后大厅展示棋盘规则与二维码不可用（客户端无房间码）
        assertNull(data(PlayFunPlugin.SOURCE_LOBBY, mapOf("gameId" to GameCatalog.ID_GOMOKU)).qrCode)
    }

    @Test
    fun hubResumeSupportsUnfinishedBoardGameSave() {
        action(PlayFunPlugin.ACTION_GAME_START, mapOf("gameId" to GameCatalog.ID_XIANGQI))
        val playParams = mapOf("gameId" to GameCatalog.ID_XIANGQI, "mode" to "single")
        action(PlayFunPlugin.ACTION_PLAY_TAP, playParams + mapOf("row" to "6", "col" to "0"), pageId = "xiangqi_play")
        action(PlayFunPlugin.ACTION_PLAY_TAP, playParams + mapOf("row" to "5", "col" to "0"), pageId = "xiangqi_play")
        val hub = data(PlayFunPlugin.SOURCE_HUB)
        val resume = hub.items.first()
        assertEquals("resume_xiangqi", resume.id)
        assertTrue(resume.title.contains("继续未完成 · 中国象棋"))
        assertTrue(resume.subtitle.contains("9×10"))
        assertTrue(resume.subtitle.contains("已走 2 步"))

        val resumed = action(PlayFunPlugin.ACTION_HUB_RESUME)
        val nav = resumed as PluginActionResult.Navigate
        assertEquals("xiangqi_play", nav.pageId)
        assertEquals(GameCatalog.ID_XIANGQI, nav.params["gameId"])
        assertEquals("single", nav.params["mode"])
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------

    private fun xiangqiCells(pieces: List<Pair<Int, Char>>): String {
        val arr = CharArray(XIANGQI_CELLS) { '.' }
        pieces.forEach { (index, ch) -> arr[index] = ch }
        return arr.concatToString()
    }

    private fun xiangqiIds(cells: String): List<Int> {
        var next = 1
        return cells.map { ch -> if (ch == '.') 0 else next++ }
    }

    /** 测试内读取象棋棋盘（内部解码函数在引擎内部，这里走公开渲染行为间接校验）。 */
    private fun PlayFunGameEngine.decodeXiangqiTest(state: GameStateEnvelope): XiangqiBoardState =
        requireNotNull(decodeXiangqiBoard(state.boardJson))

    private fun PlayFunGameEngine.decodeGomokuTest(state: GameStateEnvelope): GomokuBoardState =
        requireNotNull(decodeGomokuBoard(state.boardJson))

    private fun lanEvent(
        eventType: String,
        peerId: String = "host",
        payloadJson: String = "",
    ): PluginLanEventResponse = lanEventOn(storage, eventType, peerId, payloadJson, role = null)

    private fun lanEventOn(
        targetStorage: PluginStorage,
        eventType: String,
        peerId: String = "host",
        payloadJson: String = "",
        role: String? = null,
    ): PluginLanEventResponse = PlayFunLan.handleEvent(
        targetStorage,
        PluginLanEventRequest(
            eventType = eventType,
            role = role ?: if (eventType == PluginLanEventTypes.CLIENT_CONNECTED ||
                eventType == PluginLanEventTypes.CLIENT_DISCONNECTED ||
                peerId == "host"
            ) {
                PlayFunLan.ROLE_CLIENT
            } else {
                PlayFunLan.ROLE_HOST
            },
            peerId = peerId,
            payloadJson = payloadJson,
            timestampMillis = now,
        ),
        now,
    )

    private fun action(
        actionId: String,
        params: Map<String, String> = emptyMap(),
        pageId: String = "hub",
    ): PluginActionResult = actionOn(storage, actionId, params, pageId)

    private fun actionOn(
        targetStorage: PluginStorage,
        actionId: String,
        params: Map<String, String> = emptyMap(),
        pageId: String = "hub",
    ): PluginActionResult {
        val handler = PlayFunPlugin.actionHandlers[actionId] ?: error("未注册动作：$actionId")
        return handler.handle(
            PluginActionContext(
                request = PluginActionRequest(
                    pluginId = pluginId,
                    pageId = pageId,
                    actionId = actionId,
                    params = params,
                ),
                storage = targetStorage,
            ),
        )
    }

    private fun data(sourceId: String, params: Map<String, String> = emptyMap()): PluginDataResult =
        dataOn(storage, sourceId, params)

    private fun dataOn(
        targetStorage: PluginStorage,
        sourceId: String,
        params: Map<String, String> = emptyMap(),
    ): PluginDataResult {
        val handler = PlayFunPlugin.dataHandlers[dataSourceKey(pluginId, sourceId)]
            ?: error("未注册数据源：$sourceId")
        return handler.load(
            PluginPageDataContext(
                request = PluginPageDataRequest(
                    pluginId = pluginId,
                    pageId = "hub",
                    sourceId = sourceId,
                    params = params,
                ),
                storage = targetStorage,
            ),
        )
    }

    private fun assertRefresh(result: PluginActionResult, vararg sourceIds: String) {
        assertTrue("应返回 Refresh，实际：$result", result is PluginActionResult.Refresh)
        result as PluginActionResult.Refresh
        assertEquals(sourceIds.toList(), result.sourceIds)
    }

    private class FakeLanBridge : PlayFunLanBridge {
        val startedRooms = mutableListOf<String>()
        val joined = mutableListOf<Triple<String, Int, String?>>()
        val sent = mutableListOf<String>()
        var stopCalls = 0
        var leaveCalls = 0

        private var statusResult = HostLanStatusResult(
            active = true,
            role = "host",
            addresses = listOf("192.168.43.1"),
            port = 19090,
            connectedPeers = emptyList(),
        )

        override fun startHost(roomName: String): HostLanStatusResult {
            startedRooms.add(roomName)
            return statusResult
        }

        override fun stopHost(): HostLanStatusResult {
            stopCalls += 1
            statusResult = statusResult.copy(active = false)
            return statusResult
        }

        override fun join(host: String, port: Int, playerToken: String?): HostLanStatusResult {
            joined.add(Triple(host, port, playerToken))
            return HostLanStatusResult(
                active = false,
                role = "client",
                addresses = listOf(host),
                port = port,
                connectedPeers = emptyList(),
            )
        }

        override fun leave(): HostLanStatusResult {
            leaveCalls += 1
            return statusResult.copy(active = false)
        }

        override fun send(peerId: String?, payloadJson: String): HostLanSendResult {
            sent.add(payloadJson)
            return HostLanSendResult(accepted = true)
        }

        override fun status(): HostLanStatusResult = statusResult
    }
}
