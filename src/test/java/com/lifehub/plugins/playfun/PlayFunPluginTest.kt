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
import com.lifehub.pluginapi.PluginMotionStyle
import com.lifehub.pluginapi.PluginPageDataContext
import com.lifehub.pluginapi.PluginPageDataRequest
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

class PlayFunPluginTest {

    private val storage = FakePluginStorage()
    private lateinit var bridge: FakeLanBridge
    private var now = 1_700_000_000_000L
    private var nextSeed = 424242L
    private val pluginId = PlayFunPlugin.PLUGIN_ID
    private val engine = GameCatalog.engine(GameCatalog.ID_2048)!!

    @Before
    fun setUp() {
        bridge = FakeLanBridge()
        PlayFunRuntime.lan = bridge
        PlayFunRuntime.clock = { now }
        PlayFunRuntime.seedGenerator = { nextSeed }
    }

    @After
    fun tearDown() {
        PlayFunRuntime.lan = null
        PlayFunRuntime.clock = System::currentTimeMillis
        PlayFunRuntime.seedGenerator = { kotlin.random.Random.nextLong() }
    }

    @Test
    fun hubShowsCatalogMetricsAndGameCards() {
        val result = data(PlayFunPlugin.SOURCE_HUB)

        assertEquals(listOf("已玩局数", "最佳纪录", "可玩游戏数"), result.metrics.map { it.label })
        assertEquals("0", result.metrics[0].value)
        assertEquals("2", result.metrics[2].value)
        assertEquals(listOf("game_2048", "game_2048_race"), result.items.map { it.id })
        val classicCard = result.items[0]
        assertTrue(classicCard.title.contains("2048"))
        assertTrue(classicCard.badge.contains("单人"))
        assertTrue(classicCard.badge.contains("益智"))
        val raceCard = result.items[1]
        assertTrue(raceCard.badge.contains("双人"))
        val click = raceCard.clickAction as PluginAction.Navigate
        assertEquals("game_detail", click.pageId)
        assertEquals(GameCatalog.ID_2048_RACE, click.params["gameId"])
    }

    @Test
    fun hubFilterPersistsAndRefreshesOnlyHubSource() {
        val filtered = action(
            PlayFunPlugin.ACTION_HUB_FILTER,
            mapOf("filter_players" to "lan", "filter_category" to "puzzle"),
        )
        assertRefresh(filtered, PlayFunPlugin.SOURCE_HUB)
        assertEquals(listOf("game_2048_race"), data(PlayFunPlugin.SOURCE_HUB).items.map { it.id })

        action(
            PlayFunPlugin.ACTION_HUB_FILTER,
            mapOf("filter_players" to "all", "filter_category" to "card"),
        )
        val empty = data(PlayFunPlugin.SOURCE_HUB)
        assertTrue(empty.items.isEmpty())
        assertTrue(empty.emptyTitle.isNotBlank())

        val reset = action(PlayFunPlugin.ACTION_HUB_RESET_FILTERS)
        assertRefresh(reset, PlayFunPlugin.SOURCE_HUB)
        assertEquals(2, data(PlayFunPlugin.SOURCE_HUB).items.size)
    }

    @Test
    fun detailShowsRulesBestScoresAndRecentThree() {
        repeat(4) { index ->
            PlayFunStore.addHistory(
                storage,
                HistoryDraft(
                    gameId = GameCatalog.ID_2048,
                    mode = GameMode.SINGLE,
                    category = GameCategory.PUZZLE,
                    result = HistoryResult.FINISHED,
                    score = (index + 1) * 100,
                    maxTile = 16 * (index + 1),
                    steps = 10 + index,
                    durationSec = 60 + index,
                ),
                playedAt = now + index,
            )
        }

        val detail = data(PlayFunPlugin.SOURCE_DETAIL, mapOf("gameId" to GameCatalog.ID_2048))

        assertEquals("400", detail.metrics[0].value)
        assertEquals("4", detail.metrics[2].value)
        assertEquals("rules", detail.items.first().id)
        assertTrue(detail.items.first().title.contains("2048"))
        assertTrue(detail.items.first().subtitle.contains("滑动"))
        // rules 之后是 3 条最近记录（倒序）
        val recent = detail.items.drop(2)
        assertEquals(3, recent.size)
        assertTrue(recent.first().subtitle.contains("400"))

        val missing = data(PlayFunPlugin.SOURCE_DETAIL, mapOf("gameId" to "nope"))
        assertEquals("未找到游戏", missing.emptyTitle)
    }

    @Test
    fun singleGameFlowSwipeUndoRestartAndEndWritesHistory() {
        val start = action(PlayFunPlugin.ACTION_GAME_START, mapOf("gameId" to GameCatalog.ID_2048))
        val navigate = start as PluginActionResult.Navigate
        assertEquals("play", navigate.pageId)
        assertEquals("single", navigate.params["mode"])

        val playParams = mapOf("gameId" to GameCatalog.ID_2048, "mode" to "single")
        val initial = data(PlayFunPlugin.SOURCE_PLAY, playParams)
        val initialBoard = initial.motionBoard!!
        assertEquals(4, initialBoard.rows)
        assertEquals(4, initialBoard.cols)
        assertEquals(PluginMotionStyle.SPRING, initialBoard.defaultMotion)
        assertTrue(initialBoard.items.size >= 2)
        assertEquals(4, initial.items.size) // v1 文本棋盘 4 行
        assertTrue(initial.metrics.any { it.label == "分数" })
        assertTrue(initial.metrics.any { it.label == "最高块" })

        // 依次尝试方向，找到一个会改变棋盘的滑动
        var changed = false
        listOf("left", "down", "right", "up").forEach { dir ->
            if (!changed) {
                val result = action(PlayFunPlugin.ACTION_PLAY_SWIPE, playParams + ("direction" to dir))
                if (result is PluginActionResult.Refresh) {
                    changed = true
                    assertEquals(listOf(PlayFunPlugin.SOURCE_PLAY), result.sourceIds)
                }
            }
        }
        assertTrue(changed)
        val afterSwipe = PlayFunStore.loadActive(storage, GameCatalog.ID_2048)!!
        assertEquals(1, afterSwipe.steps)
        assertNotNull(afterSwipe.undoJson)

        val undo = action(PlayFunPlugin.ACTION_PLAY_UNDO, playParams)
        assertRefresh(undo, PlayFunPlugin.SOURCE_PLAY)
        assertEquals(0, PlayFunStore.loadActive(storage, GameCatalog.ID_2048)!!.steps)

        val restart = action(PlayFunPlugin.ACTION_PLAY_RESTART, playParams)
        assertRefresh(restart, PlayFunPlugin.SOURCE_PLAY)
        val restarted = PlayFunStore.loadActive(storage, GameCatalog.ID_2048)!!
        assertEquals(0, restarted.steps)
        assertNull(restarted.undoJson)

        now += 95_000L
        val end = action(PlayFunPlugin.ACTION_PLAY_END, playParams)
        assertEquals("hub", (end as PluginActionResult.Navigate).pageId)
        assertNull(PlayFunStore.loadActive(storage, GameCatalog.ID_2048))
        val history = PlayFunStore.loadHistory(storage)
        assertEquals(1, history.size)
        val record = history.single()
        assertEquals(GameCatalog.ID_2048, record.gameId)
        assertEquals(GameMode.SINGLE, record.mode)
        assertEquals(HistoryResult.FINISHED, record.result)
        assertEquals(95, record.durationSec)

        val historyData = data(PlayFunPlugin.SOURCE_HISTORY)
        assertEquals("1", historyData.metrics.first().value)
        val item = historyData.items.single()
        assertEquals(2, item.actions.size)
        assertEquals("再来一局", item.actions[0].label)
        assertEquals("删除记录", item.actions[1].label)
    }

    @Test
    fun hubShowsResumeEntryForUnfinishedSingleGame() {
        action(PlayFunPlugin.ACTION_GAME_START, mapOf("gameId" to GameCatalog.ID_2048))

        val hub = data(PlayFunPlugin.SOURCE_HUB)
        val resume = hub.items.first()
        assertEquals("resume_2048", resume.id)
        assertTrue(resume.title.contains("继续未完成"))

        val resumed = action(PlayFunPlugin.ACTION_HUB_RESUME)
        val navigate = resumed as PluginActionResult.Navigate
        assertEquals("play", navigate.pageId)
        assertEquals(GameCatalog.ID_2048, navigate.params["gameId"])
    }

    @Test
    fun settingsSaveUpdatesFieldValuesAndPlayMotionPreference() {
        val initial = data(PlayFunPlugin.SOURCE_SETTINGS)
        assertEquals("玩家", initial.fieldValues["nickname"])
        assertEquals("true", initial.fieldValues["anim_merge_pulse"])

        val saved = action(
            PlayFunPlugin.ACTION_SETTINGS_SAVE,
            mapOf(
                "nickname" to "  阿明  ",
                "anim_merge_pulse" to "false",
                "anim_spring" to "false",
            ),
        )
        assertRefresh(saved, PlayFunPlugin.SOURCE_SETTINGS)
        val next = data(PlayFunPlugin.SOURCE_SETTINGS)
        assertEquals("阿明", next.fieldValues["nickname"])
        assertEquals("false", next.fieldValues["anim_merge_pulse"])
        assertEquals("false", next.fieldValues["anim_spring"])
        assertEquals("阿明", next.metrics.first().value)

        action(PlayFunPlugin.ACTION_GAME_START, mapOf("gameId" to GameCatalog.ID_2048))
        val play = data(
            PlayFunPlugin.SOURCE_PLAY,
            mapOf("gameId" to GameCatalog.ID_2048, "mode" to "single"),
        )
        assertEquals(PluginMotionStyle.SLIDE, play.motionBoard!!.defaultMotion)
        assertTrue(play.motionBoard!!.items.none { it.merged })
    }

    @Test
    fun historyFiltersDeleteAndReplay() {
        val classic = PlayFunStore.addHistory(
            storage,
            HistoryDraft(
                GameCatalog.ID_2048, GameMode.SINGLE, GameCategory.PUZZLE,
                HistoryResult.FINISHED, 320, 64, 20, 120,
            ),
            playedAt = now,
        )
        val race = PlayFunStore.addHistory(
            storage,
            HistoryDraft(
                GameCatalog.ID_2048_RACE, GameMode.LAN_2P, GameCategory.PUZZLE,
                HistoryResult.WIN, 640, 512, 40, 180,
            ),
            playedAt = now + 1_000L,
            opponentName = "阿明",
            opponentScore = 320,
        )

        val all = data(PlayFunPlugin.SOURCE_HISTORY)
        assertEquals("2", all.metrics.first().value)
        assertEquals("100%", all.metrics[1].value)
        assertEquals(listOf(race.id, classic.id), all.items.map { it.id })
        assertTrue(all.items.first().subtitle.contains("阿明"))
        assertTrue(all.items.first().subtitle.contains("320"))

        val lanOnly = action(
            PlayFunPlugin.ACTION_HISTORY_FILTER,
            mapOf("filter_history_mode" to "lan", "filter_history_game" to "all"),
        )
        assertRefresh(lanOnly, PlayFunPlugin.SOURCE_HISTORY)
        assertEquals(listOf(race.id), data(PlayFunPlugin.SOURCE_HISTORY).items.map { it.id })

        val replay = action(
            PlayFunPlugin.ACTION_HISTORY_REPLAY,
            mapOf("gameId" to GameCatalog.ID_2048, "mode" to GameMode.SINGLE.name),
        )
        val navigatePlay = replay as PluginActionResult.Navigate
        assertEquals("play", navigatePlay.pageId)
        assertNotNull(PlayFunStore.loadActive(storage, GameCatalog.ID_2048))

        val delete = action(PlayFunPlugin.ACTION_HISTORY_DELETE, mapOf("id" to race.id))
        assertRefresh(delete, PlayFunPlugin.SOURCE_HISTORY)
        assertEquals(1, PlayFunStore.loadHistory(storage).size)

        val replayLan = action(
            PlayFunPlugin.ACTION_HISTORY_REPLAY,
            mapOf("gameId" to GameCatalog.ID_2048_RACE, "mode" to GameMode.LAN_2P.name),
        )
        val navigateLobby = replayLan as PluginActionResult.Navigate
        assertEquals("lobby", navigateLobby.pageId)
        assertEquals("host", navigateLobby.params["role"])
    }

    @Test
    fun lobbyHostFlowSyncsStartProgressAndTargetWin() {
        assertEquals("尚未创建房间", data(PlayFunPlugin.SOURCE_LOBBY, mapOf("gameId" to GameCatalog.ID_2048_RACE)).emptyTitle)

        val created = action(PlayFunPlugin.ACTION_LOBBY_CREATE, mapOf("gameId" to GameCatalog.ID_2048_RACE))
        assertRefresh(created, PlayFunPlugin.SOURCE_LOBBY)
        assertEquals(listOf(GameCatalog.ID_2048_RACE), bridge.startedRooms)

        val waiting = data(PlayFunPlugin.SOURCE_LOBBY, mapOf("gameId" to GameCatalog.ID_2048_RACE))
        assertEquals("等待连接", waiting.metrics.first().value)
        assertEquals("192.168.43.1", waiting.metrics[2].value)
        assertEquals("19090", waiting.metrics[3].value)

        // 对手连上并发送 hello
        val connected = lanEvent(PluginLanEventTypes.PEER_CONNECTED, peerId = "guest-1")
        assertTrue(connected.outbound.single().payloadJson.contains("welcome"))
        val hello = lanEvent(
            PluginLanEventTypes.PEER_MESSAGE,
            peerId = "guest-1",
            payloadJson = playFunJson.encodeToString(
                PlayFunLan.PeerMessage(type = PlayFunLan.MSG_HELLO, name = "阿明"),
            ),
        )
        assertTrue(hello.outbound.single().payloadJson.contains("welcome"))
        val ready = data(PlayFunPlugin.SOURCE_LOBBY, mapOf("gameId" to GameCatalog.ID_2048_RACE))
        assertEquals("阿明", ready.metrics[4].value)
        assertEquals("已连接，等待开始", ready.metrics[0].value)

        val started = action(PlayFunPlugin.ACTION_LOBBY_START, mapOf("gameId" to GameCatalog.ID_2048_RACE))
        val nav = started as PluginActionResult.Navigate
        assertEquals("play", nav.pageId)
        assertEquals("lan", nav.params["mode"])
        val startMessage = playFunJson.decodeFromString<PlayFunLan.PeerMessage>(bridge.sent.last())
        assertEquals(PlayFunLan.MSG_START, startMessage.type)
        assertEquals(nextSeed, startMessage.seed)

        val playParams = mapOf("gameId" to GameCatalog.ID_2048_RACE, "mode" to "lan")
        val play = data(PlayFunPlugin.SOURCE_PLAY, playParams)
        assertNotNull(play.motionBoard)
        assertTrue(play.metrics.any { it.label == "对手分数" })

        // 普通滑动：同步 progress（finished=false）
        val moved = swipeChangingDirection(playParams)
        assertTrue(moved)
        val progress = playFunJson.decodeFromString<PlayFunLan.PeerMessage>(bridge.sent.last())
        assertEquals(PlayFunLan.MSG_PROGRESS, progress.type)
        assertFalse(progress.finished)

        // 构造只差一步合出 512 的局面，验证率先达成目标立即获胜并写入历史
        val base = PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID)!!
        val targetBoard = BoardState(
            tiles = listOf(
                Tile(1, 256, 0, 0),
                Tile(2, 256, 0, 1),
                Tile(3, 2, 1, 1),
            ),
            spawnCount = 3,
            revision = 5,
        )
        PlayFunStore.saveActive(
            storage,
            PlayFunStore.LAN_GAME_ID,
            base.copy(
                boardJson = playFunJson.encodeToString(targetBoard),
                score = 500,
                maxTile = 256,
                steps = 10,
                finished = false,
                result = null,
            ),
        )
        val win = action(PlayFunPlugin.ACTION_PLAY_SWIPE, playParams + ("direction" to "left"))
        assertTrue(win is PluginActionResult.Refresh)
        val finishedMessage = playFunJson.decodeFromString<PlayFunLan.PeerMessage>(bridge.sent.last())
        assertEquals(PlayFunLan.MSG_PROGRESS, finishedMessage.type)
        assertTrue(finishedMessage.finished)
        assertEquals(PlayFunLan.REASON_TARGET, finishedMessage.reason)
        assertEquals(512, finishedMessage.maxTile)

        val history = PlayFunStore.loadHistory(storage).single()
        assertEquals(GameCatalog.ID_2048_RACE, history.gameId)
        assertEquals(GameMode.LAN_2P, history.mode)
        assertEquals(HistoryResult.WIN, history.result)
        assertEquals("阿明", history.opponentName)
        assertEquals("率先合出 512", history.note)
        assertEquals("对局已结束：胜", data(PlayFunPlugin.SOURCE_LOBBY, mapOf("gameId" to GameCatalog.ID_2048_RACE)).metrics[0].value)
        assertEquals("胜利", data(PlayFunPlugin.SOURCE_PLAY, playParams).metrics.last().value)
    }

    @Test
    fun lanClientJoinsReceivesStartAndLosesWhenOpponentFinishesFirst() {
        val joined = action(
            PlayFunPlugin.ACTION_LOBBY_JOIN,
            mapOf("host" to "192.168.43.1", "port" to "19090", "gameId" to GameCatalog.ID_2048_RACE),
        )
        assertRefresh(joined, PlayFunPlugin.SOURCE_LOBBY)
        assertEquals(1, bridge.joined.size)
        assertEquals("192.168.43.1", bridge.joined.single().first)
        assertEquals(19090, bridge.joined.single().second)
        assertNotNull(bridge.joined.single().third)

        val hello = lanEvent(PluginLanEventTypes.CLIENT_CONNECTED)
        val helloMessage = playFunJson.decodeFromString<PlayFunLan.PeerMessage>(hello.outbound.single().payloadJson)
        assertEquals(PlayFunLan.MSG_HELLO, helloMessage.type)
        assertEquals("玩家", helloMessage.name)

        lanEvent(
            PluginLanEventTypes.PEER_MESSAGE,
            payloadJson = playFunJson.encodeToString(
                PlayFunLan.PeerMessage(type = PlayFunLan.MSG_WELCOME, name = "房主"),
            ),
        )
        val startPayload = playFunJson.encodeToString(
            PlayFunLan.PeerMessage(
                type = PlayFunLan.MSG_START,
                gameId = GameCatalog.ID_2048_RACE,
                seed = 777L,
                startedAt = now,
            ),
        )
        val started = lanEvent(PluginLanEventTypes.PEER_MESSAGE, payloadJson = startPayload)
        assertTrue(PlayFunPlugin.SOURCE_LOBBY in started.refreshSourceIds)
        val state = PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID)!!
        assertEquals(777L, state.seed)
        assertEquals(GameMode.LAN_2P, state.mode)

        val playParams = mapOf("gameId" to GameCatalog.ID_2048_RACE, "mode" to "lan")
        val enter = action(PlayFunPlugin.ACTION_LOBBY_START, mapOf("gameId" to GameCatalog.ID_2048_RACE))
        assertEquals("play", (enter as PluginActionResult.Navigate).pageId)
        val startedPlay = data(PlayFunPlugin.SOURCE_PLAY, playParams)
        assertEquals("剩余时间", startedPlay.metrics.last().label)
        assertEquals("03:00", startedPlay.metrics.last().value)

        lanEvent(
            PluginLanEventTypes.PEER_MESSAGE,
            payloadJson = playFunJson.encodeToString(
                PlayFunLan.PeerMessage(
                    type = PlayFunLan.MSG_PROGRESS,
                    score = 120,
                    maxTile = 64,
                    finished = false,
                ),
            ),
        )
        val mid = data(PlayFunPlugin.SOURCE_PLAY, playParams)
        assertTrue(mid.metrics.any { it.label == "对手分数" && it.value == "120" })
        assertTrue(mid.metrics.any { it.label == "对手最高块" && it.value == "64" })

        val finished = lanEvent(
            PluginLanEventTypes.PEER_MESSAGE,
            payloadJson = playFunJson.encodeToString(
                PlayFunLan.PeerMessage(
                    type = PlayFunLan.MSG_PROGRESS,
                    score = 520,
                    maxTile = 512,
                    finished = true,
                    reason = PlayFunLan.REASON_TARGET,
                ),
            ),
        )
        assertTrue(PlayFunPlugin.SOURCE_PLAY in finished.refreshSourceIds)
        val record = PlayFunStore.loadHistory(storage).single()
        assertEquals(HistoryResult.LOSE, record.result)
        assertEquals("房主", record.opponentName)
        assertEquals(520, record.opponentScore)
        assertEquals("落败", data(PlayFunPlugin.SOURCE_PLAY, playParams).metrics.last().value)
    }

    @Test
    fun lanTimeoutComparesTotalScoresAndSettles() {
        val base = engine.startNew(seed = 9L, nowMillis = now - 200_000L)
        PlayFunStore.saveActive(
            storage,
            PlayFunStore.LAN_GAME_ID,
            base.copy(score = 500, maxTile = 32, steps = 12),
        )
        PlayFunStore.saveLanSession(
            storage,
            LanSession(
                role = PlayFunLan.ROLE_HOST,
                gameId = GameCatalog.ID_2048_RACE,
                phase = PlayFunLan.PHASE_PLAYING,
                seed = 9L,
                startedAt = now - 200_000L,
                connected = true,
                opponentName = "阿明",
                opponentScore = 320,
                opponentMaxTile = 16,
            ),
        )

        val play = data(
            PlayFunPlugin.SOURCE_PLAY,
            mapOf("gameId" to GameCatalog.ID_2048_RACE, "mode" to "lan"),
        )

        assertEquals("胜利", play.metrics.last().value)
        val record = PlayFunStore.loadHistory(storage).single()
        assertEquals(HistoryResult.WIN, record.result)
        assertEquals(500, record.score)
        assertEquals(320, record.opponentScore)
        assertEquals("限时结束比总分", record.note)
        val finishedMessage = playFunJson.decodeFromString<PlayFunLan.PeerMessage>(bridge.sent.last())
        assertTrue(finishedMessage.finished)
        assertEquals(PlayFunLan.REASON_TIMEOUT, finishedMessage.reason)
        assertEquals(PlayFunLan.PHASE_FINISHED, PlayFunStore.loadLanSession(storage)!!.phase)
    }

    @Test
    fun lobbyLeaveStopsHostOrLeavesClientAndClearsSession() {
        action(PlayFunPlugin.ACTION_LOBBY_CREATE, mapOf("gameId" to GameCatalog.ID_2048_RACE))
        action(PlayFunPlugin.ACTION_LOBBY_LEAVE)
        assertEquals(1, bridge.stopCalls)
        assertNull(PlayFunStore.loadLanSession(storage))
        assertTrue(data(PlayFunPlugin.SOURCE_LOBBY, mapOf("gameId" to GameCatalog.ID_2048_RACE)).items.isNotEmpty())

        action(
            PlayFunPlugin.ACTION_LOBBY_JOIN,
            mapOf("host" to "192.168.43.1", "port" to "19090", "gameId" to GameCatalog.ID_2048_RACE),
        )
        action(PlayFunPlugin.ACTION_LOBBY_LEAVE)
        assertEquals(1, bridge.leaveCalls)
        assertNull(PlayFunStore.loadLanSession(storage))
    }

    @Test
    fun disconnectedOpponentDuringPlayAwardsWinByForfeit() {
        action(PlayFunPlugin.ACTION_LOBBY_CREATE, mapOf("gameId" to GameCatalog.ID_2048_RACE))
        lanEvent(PluginLanEventTypes.PEER_CONNECTED, peerId = "guest-1")
        lanEvent(
            PluginLanEventTypes.PEER_MESSAGE,
            peerId = "guest-1",
            payloadJson = playFunJson.encodeToString(
                PlayFunLan.PeerMessage(type = PlayFunLan.MSG_HELLO, name = "阿明"),
            ),
        )
        action(PlayFunPlugin.ACTION_LOBBY_START, mapOf("gameId" to GameCatalog.ID_2048_RACE))

        val response = lanEvent(PluginLanEventTypes.PEER_DISCONNECTED, peerId = "guest-1")

        assertTrue(PlayFunPlugin.SOURCE_PLAY in response.refreshSourceIds)
        val record = PlayFunStore.loadHistory(storage).single()
        assertEquals(HistoryResult.WIN, record.result)
        assertEquals("对手已断开", record.note)
        assertTrue(PlayFunStore.loadLanSession(storage)!!.matchFinished)
    }

    private fun swipeChangingDirection(playParams: Map<String, String>): Boolean {
        for (dir in listOf("left", "down", "right", "up")) {
            val result = action(PlayFunPlugin.ACTION_PLAY_SWIPE, playParams + ("direction" to dir))
            if (result is PluginActionResult.Refresh) return true
        }
        return false
    }

    private fun lanEvent(
        eventType: String,
        peerId: String = "host",
        payloadJson: String = "",
    ): PluginLanEventResponse = PlayFunLan.handleEvent(
        storage,
        PluginLanEventRequest(
            eventType = eventType,
            role = if (eventType == PluginLanEventTypes.CLIENT_CONNECTED ||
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

    private fun action(actionId: String, params: Map<String, String> = emptyMap()): PluginActionResult {
        val handler = PlayFunPlugin.actionHandlers[actionId] ?: error("未注册动作：$actionId")
        return handler.handle(
            PluginActionContext(
                request = PluginActionRequest(
                    pluginId = pluginId,
                    pageId = "hub",
                    actionId = actionId,
                    params = params,
                ),
                storage = storage,
            ),
        )
    }

    private fun data(sourceId: String, params: Map<String, String> = emptyMap()): PluginDataResult {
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
                storage = storage,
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
