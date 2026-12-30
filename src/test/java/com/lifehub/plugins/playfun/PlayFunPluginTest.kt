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
import com.lifehub.pluginapi.PluginQrScanContract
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
    // 大厅：一款游戏一张卡 + 通用指标 + 支持模式过滤
    // ------------------------------------------------------------------

    @Test
    fun hubShowsOneCardPerGameWithOnlyUniversalMetrics() {
        val result = data(PlayFunPlugin.SOURCE_HUB)

        assertEquals(listOf("玩过", "总场次", "最近玩"), result.metrics.map { it.label })
        assertEquals(listOf("0 款", "0 局", "-"), result.metrics.map { it.value })
        assertEquals(
            listOf(
                "game_2048",
                "game_xiangqi",
                "game_gomoku",
                "game_minesweeper",
                "game_spider",
                "game_redacted",
                "game_airhockey",
                "game_quoridor",
                "game_battleship",
                "game_othello",
                "game_patchwork",
                "game_codenames",
                "game_duelarena",
                "game_cooplabyrinth",
                "game_billiards",
                "game_battleline",
                "game_glazetile",
                "game_artillery",
                "game_lightcycle",
                "game_dotsandboxes",
                "game_turtlesoup",
                "game_mancala",
                "game_yahtzee",
                "game_lostcities",
                "game_splendor",
                "game_chess",
                "game_drawguess",
                "game_blindclock",
                "game_emberstorm",
                "game_ashcrypt",
            ),
            result.items.map { it.id },
        )
        val card = result.items.first()
        assertEquals("game_2048", card.id)
        assertEquals("2048", card.title)
        assertFalse(card.title.contains(card.leadingText))
        assertEquals("1–2 人 · 益智", card.badge)
        assertTrue(card.subtitle.contains("滑动合并"))
        assertEquals("已玩 0 局", card.footer)
        val click = card.clickAction as PluginAction.Navigate
        assertEquals("game_detail", click.pageId)
        assertEquals(GameCatalog.ID_2048, click.params["gameId"])

        val chess = result.items.first { it.id == "game_xiangqi" }
        assertTrue(chess.title.contains("中国象棋"))
        assertEquals("1–2 人 · 棋盘", chess.badge)
        assertTrue(chess.subtitle.contains("楚河汉界"))
        val chessClick = chess.clickAction as PluginAction.Navigate
        assertEquals("board_detail", chessClick.pageId)
        assertEquals(GameCatalog.ID_XIANGQI, chessClick.params["gameId"])

        val gomoku = result.items.first { it.id == "game_gomoku" }
        assertTrue(gomoku.title.contains("五子棋"))
        assertEquals("1–2 人 · 棋盘", gomoku.badge)
        assertEquals(GameCatalog.ID_GOMOKU, (gomoku.clickAction as PluginAction.Navigate).params["gameId"])
    }

    @Test
    fun hubFiltersMatchSupportedModesWithoutDuplicatingCards() {
        val single = action(
            PlayFunPlugin.ACTION_HUB_FILTER,
            mapOf("filter_players" to "single", "filter_category" to "all"),
        )
        assertRefresh(single, PlayFunPlugin.SOURCE_HUB)
        assertEquals(
            listOf(
                "game_2048",
                "game_xiangqi",
                "game_gomoku",
                "game_minesweeper",
                "game_spider",
                "game_redacted",
                "game_airhockey",
                "game_quoridor",
                "game_battleship",
                "game_othello",
                "game_patchwork",
                "game_codenames",
                "game_duelarena",
                "game_cooplabyrinth",
                "game_billiards",
                "game_battleline",
                "game_glazetile",
                "game_artillery",
                "game_lightcycle",
                "game_dotsandboxes",
                "game_turtlesoup",
                "game_mancala",
                "game_yahtzee",
                "game_lostcities",
                "game_splendor",
                "game_chess",
                "game_drawguess",
                "game_blindclock",
                "game_emberstorm",
                "game_ashcrypt",
            ),
            data(PlayFunPlugin.SOURCE_HUB).items.map { it.id },
        )

        val lan = action(
            PlayFunPlugin.ACTION_HUB_FILTER,
            mapOf("filter_players" to "lan", "filter_category" to "puzzle"),
        )
        assertRefresh(lan, PlayFunPlugin.SOURCE_HUB)
        assertEquals(listOf("game_2048"), data(PlayFunPlugin.SOURCE_HUB).items.map { it.id })

        val board = action(
            PlayFunPlugin.ACTION_HUB_FILTER,
            mapOf("filter_players" to "lan", "filter_category" to "board"),
        )
        assertRefresh(board, PlayFunPlugin.SOURCE_HUB)
        assertEquals(
            listOf("game_xiangqi", "game_gomoku", "game_quoridor", "game_othello", "game_patchwork", "game_glazetile", "game_dotsandboxes", "game_mancala", "game_yahtzee", "game_splendor", "game_chess"),
            data(PlayFunPlugin.SOURCE_HUB).items.map { it.id },
        )

        action(
            PlayFunPlugin.ACTION_HUB_FILTER,
            mapOf("filter_players" to "all", "filter_category" to "card"),
        )
        val cards = data(PlayFunPlugin.SOURCE_HUB)
        assertEquals(listOf("game_spider", "game_battleline", "game_lostcities"), cards.items.map { it.id })

        val reset = action(PlayFunPlugin.ACTION_HUB_RESET_FILTERS)
        assertRefresh(reset, PlayFunPlugin.SOURCE_HUB)
        assertEquals(30, data(PlayFunPlugin.SOURCE_HUB).items.size)

        // 同一款游戏的单人与双人记录都汇总到同一张卡片与通用指标上
        PlayFunStore.addHistory(
            storage,
            HistoryDraft(
                GameCatalog.ID_2048, GameMode.SINGLE, GameCategory.PUZZLE,
                HistoryResult.FINISHED, 320, 64, 20, 120,
            ),
            playedAt = now,
        )
        PlayFunStore.addHistory(
            storage,
            HistoryDraft(
                GameCatalog.ID_2048, GameMode.LAN_2P, GameCategory.PUZZLE,
                HistoryResult.WIN, 640, 512, 40, 180,
            ),
            playedAt = now + 1_000L,
            opponentName = "阿明",
            opponentScore = 320,
        )
        val hub = data(PlayFunPlugin.SOURCE_HUB)
        assertEquals(listOf("1 款", "2 局", "2048"), hub.metrics.map { it.value })
        assertEquals("已玩 2 局", hub.items.first { it.id == "game_2048" }.footer)
        assertEquals("已玩 0 局", hub.items.first { it.id == "game_xiangqi" }.footer)
    }

    // ------------------------------------------------------------------
    // 游戏详情：规格选择 + 按规格统计
    // ------------------------------------------------------------------

    @Test
    fun detailShowsPerSpecStatsRulesAndRecentThree() {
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
                    boardSize = 4,
                ),
                playedAt = now + index,
            )
        }
        PlayFunStore.addHistory(
            storage,
            HistoryDraft(
                gameId = GameCatalog.ID_2048,
                mode = GameMode.SINGLE,
                category = GameCategory.PUZZLE,
                result = HistoryResult.FINISHED,
                score = 900,
                maxTile = 128,
                steps = 30,
                durationSec = 90,
                boardSize = 5,
            ),
            playedAt = now - 100,
        )

        val detail = data(PlayFunPlugin.SOURCE_DETAIL, mapOf("gameId" to GameCatalog.ID_2048))

        assertEquals(listOf("本规格最高", "双人最佳", "游玩次数"), detail.metrics.map { it.label })
        assertEquals(listOf("400", "-", "4"), detail.metrics.map { it.value })
        assertEquals("4x4", detail.fieldValues["board_size"])
        assertEquals("rules", detail.items.first().id)
        assertTrue(detail.items.first().title.contains("2048"))
        assertTrue(detail.items.first().subtitle.contains("滑动"))
        assertEquals("1–2 人", detail.items.first().badge)
        val recent = detail.items.drop(2)
        assertEquals(3, recent.size)
        assertTrue(recent.first().title.contains("4×4"))
        assertTrue(recent.first().subtitle.contains("400"))

        // 切换规格：只刷新详情数据源，5×5 的统计与 4×4 互不干扰
        val switched = action(
            PlayFunPlugin.ACTION_BOARD_SIZE_SET,
            mapOf("board_size" to "5x5"),
            pageId = "game_detail",
        )
        assertRefresh(switched, PlayFunPlugin.SOURCE_DETAIL)
        val wide = data(PlayFunPlugin.SOURCE_DETAIL, mapOf("gameId" to GameCatalog.ID_2048))
        assertEquals(listOf("900", "-", "1"), wide.metrics.map { it.value })
        assertEquals("5x5", wide.fieldValues["board_size"])
        val wideRecent = wide.items.drop(2)
        assertEquals(1, wideRecent.size)
        assertTrue(wideRecent.first().title.contains("5×5"))
        assertTrue(wideRecent.first().subtitle.contains("900"))

        val missing = data(PlayFunPlugin.SOURCE_DETAIL, mapOf("gameId" to "nope"))
        assertEquals("未找到游戏", missing.emptyTitle)
    }

    @Test
    fun hubHidesZeroStepResumeAndZeroBestDisplaysZeroAndElapsedCapsIdleGap() {
        // 0 步未动过的新开局不应出现在大厅“继续未完成”
        action(PlayFunPlugin.ACTION_GAME_START, mapOf("gameId" to GameCatalog.ID_GOMOKU))
        assertTrue(data(PlayFunPlugin.SOURCE_HUB).items.none { it.id.startsWith("resume_") })

        // 0 分双人记录存在时，双人最佳应显示 "0" 而非 "-"
        PlayFunStore.addHistory(
            storage,
            HistoryDraft(
                gameId = GameCatalog.ID_2048,
                mode = GameMode.LAN_2P,
                category = GameCategory.PUZZLE,
                result = HistoryResult.WIN,
                score = 0,
                maxTile = 4,
                steps = 0,
                durationSec = 9,
                boardSize = 5,
            ),
            playedAt = now,
            opponentName = "对手",
            opponentScore = 200,
        )
        action(PlayFunPlugin.ACTION_BOARD_SIZE_SET, mapOf("board_size" to "5x5"), pageId = "game_detail")
        val wide = data(PlayFunPlugin.SOURCE_DETAIL, mapOf("gameId" to GameCatalog.ID_2048))
        assertEquals(listOf("-", "0", "1"), wide.metrics.map { it.value })

        // 挂机 13 小时后继续操作，单步增量受上限截断，不会虚高到十几小时
        val state = engine.startNew(nextSeed, now, mapOf("boardSize" to "4"))
        val afterLongIdle = state.copy(elapsedMs = 15_000L, lastActiveAt = now)
        val elapsed = accumulateElapsedMs(afterLongIdle, now + 13 * 3_600_000L)
        assertEquals(15_000L + MAX_ACTIVE_STEP_GAP_MS, elapsed)
    }

    // ------------------------------------------------------------------
    // 单人 2048：紧凑指标 + 撤销/重开/结束写历史
    // ------------------------------------------------------------------

    @Test
    fun singleGameFlowSwipeUndoRestartAndEndWritesHistory() {
        val start = action(PlayFunPlugin.ACTION_GAME_START, mapOf("gameId" to GameCatalog.ID_2048))
        val navigate = start as PluginActionResult.Navigate
        assertEquals("play", navigate.pageId)
        assertEquals("single", navigate.params["mode"])
        assertEquals("4", navigate.params["side"])

        val playParams = mapOf("gameId" to GameCatalog.ID_2048, "mode" to "single", "side" to "4")
        val initial = data(PlayFunPlugin.SOURCE_PLAY, playParams)
        val initialBoard = initial.motionBoard!!
        assertEquals(4, initialBoard.rows)
        assertEquals(4, initialBoard.cols)
        assertEquals(PluginMotionStyle.SPRING, initialBoard.defaultMotion)
        assertTrue(initialBoard.items.size >= 2)
        assertTrue(initialBoard.subtitle.contains("最高块"))
        assertEquals(4, initial.items.size) // v1 文本棋盘 4 行
        assertEquals(listOf("分数", "步数", "本规格最高"), initial.metrics.map { it.label })
        assertEquals("-", initial.metrics.last().value)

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
        val afterSwipe = PlayFunStore.loadSingleActive(storage, 4)!!
        assertEquals(1, afterSwipe.steps)
        assertNotNull(afterSwipe.undoJson)
        assertNull(PlayFunStore.loadActive(storage, GameCatalog.ID_2048))

        val undo = action(PlayFunPlugin.ACTION_PLAY_UNDO, playParams)
        assertRefresh(undo, PlayFunPlugin.SOURCE_PLAY)
        assertEquals(0, PlayFunStore.loadSingleActive(storage, 4)!!.steps)

        val restart = action(PlayFunPlugin.ACTION_PLAY_RESTART, playParams)
        assertRefresh(restart, PlayFunPlugin.SOURCE_PLAY)
        val restarted = PlayFunStore.loadSingleActive(storage, 4)!!
        assertEquals(0, restarted.steps)
        assertNull(restarted.undoJson)

        now += 95_000L
        val end = action(PlayFunPlugin.ACTION_PLAY_END, playParams)
        assertEquals("hub", (end as PluginActionResult.Navigate).pageId)
        assertNull(PlayFunStore.loadSingleActive(storage, 4))
        val history = PlayFunStore.loadHistory(storage)
        assertEquals(1, history.size)
        val record = history.single()
        assertEquals(GameCatalog.ID_2048, record.gameId)
        assertEquals(GameMode.SINGLE, record.mode)
        assertEquals(HistoryResult.FINISHED, record.result)
        assertEquals(4, record.boardSize)
        assertEquals("2048_4x4", record.statsKey)
        assertEquals(95, record.durationSec)

        val historyData = data(PlayFunPlugin.SOURCE_HISTORY)
        assertEquals("1", historyData.metrics.first().value)
        val item = historyData.items.single()
        assertTrue(item.title.contains("4×4"))
        assertTrue(item.title.contains("单人"))
        assertEquals(2, item.actions.size)
        assertEquals("再来一局", item.actions[0].label)
        assertEquals("删除记录", item.actions[1].label)
    }

    @Test
    fun boardSizesKeepSavesAndBestScoresSeparate() {
        PlayFunStore.addHistory(
            storage,
            HistoryDraft(
                GameCatalog.ID_2048, GameMode.SINGLE, GameCategory.PUZZLE,
                HistoryResult.FINISHED, 400, 64, 20, 120,
                boardSize = 4,
            ),
            playedAt = now,
        )
        action(PlayFunPlugin.ACTION_GAME_START, mapOf("gameId" to GameCatalog.ID_2048))
        assertNotNull(PlayFunStore.loadActive(storage, "2048_4x4"))

        val switched = action(
            PlayFunPlugin.ACTION_BOARD_SIZE_SET,
            mapOf("board_size" to "3x3"),
            pageId = "game_detail",
        )
        assertRefresh(switched, PlayFunPlugin.SOURCE_DETAIL)
        now += 1_000L
        val startSmall = action(PlayFunPlugin.ACTION_GAME_START, mapOf("gameId" to GameCatalog.ID_2048))
        val navigate = startSmall as PluginActionResult.Navigate
        assertEquals("3", navigate.params["side"])
        assertNotNull(PlayFunStore.loadActive(storage, "2048_3x3"))
        // 推进 1 步，确保大厅“继续未完成”只展示真正玩过的存档
        PlayFunStore.saveActive(
            storage,
            "2048_3x3",
            PlayFunStore.loadActive(storage, "2048_3x3")!!.copy(steps = 1),
        )
        // 4×4 的未完成存档仍然保留，不会被 3×3 覆盖
        assertNotNull(PlayFunStore.loadActive(storage, "2048_4x4"))

        val playSmall = data(PlayFunPlugin.SOURCE_PLAY, mapOf("gameId" to "2048", "mode" to "single", "side" to "3"))
        assertEquals(3, playSmall.motionBoard!!.rows)
        assertEquals(3, playSmall.motionBoard!!.cols)
        assertTrue(playSmall.motionBoard!!.subtitle.contains("3×3"))
        assertEquals(3, playSmall.items.size) // v1 文本棋盘 3 行
        assertEquals("-", playSmall.metrics.last().value)

        PlayFunStore.addHistory(
            storage,
            HistoryDraft(
                GameCatalog.ID_2048, GameMode.SINGLE, GameCategory.PUZZLE,
                HistoryResult.FINISHED, 150, 32, 18, 80,
                boardSize = 3,
            ),
            playedAt = now + 1,
        )
        val smallAfter = data(PlayFunPlugin.SOURCE_PLAY, mapOf("gameId" to "2048", "mode" to "single", "side" to "3"))
        assertEquals("150", smallAfter.metrics.last().value)
        val classicAfter = data(PlayFunPlugin.SOURCE_PLAY, mapOf("gameId" to "2048", "mode" to "single", "side" to "4"))
        assertEquals("400", classicAfter.metrics.last().value)

        // 大厅只保留最近开始的未完成存档入口
        val hub = data(PlayFunPlugin.SOURCE_HUB)
        val resume = hub.items.first()
        assertEquals("resume_2048", resume.id)
        assertTrue(resume.title.contains("3×3"))
        val resumed = action(PlayFunPlugin.ACTION_HUB_RESUME) as PluginActionResult.Navigate
        assertEquals("play", resumed.pageId)
        assertEquals("3", resumed.params["side"])
    }

    @Test
    fun hubShowsResumeEntryForUnfinishedSingleGame() {
        action(PlayFunPlugin.ACTION_GAME_START, mapOf("gameId" to GameCatalog.ID_2048))
        PlayFunStore.saveActive(
            storage,
            "2048_4x4",
            PlayFunStore.loadActive(storage, "2048_4x4")!!.copy(steps = 2),
        )

        val hub = data(PlayFunPlugin.SOURCE_HUB)
        val resume = hub.items.first()
        assertEquals("resume_2048", resume.id)
        assertTrue(resume.title.contains("继续未完成"))
        assertTrue(resume.title.contains("4×4"))

        val resumed = action(PlayFunPlugin.ACTION_HUB_RESUME)
        val navigate = resumed as PluginActionResult.Navigate
        assertEquals("play", navigate.pageId)
        assertEquals(GameCatalog.ID_2048, navigate.params["gameId"])
        assertEquals("4", navigate.params["side"])
    }

    @Test
    fun legacySingleSaveUnderGameIdMigratesToSpecKey() {
        val legacy = engine.startNew(seed = 5L, nowMillis = now).copy(steps = 3)
        PlayFunStore.saveActive(storage, GameCatalog.ID_2048, legacy)

        val hub = data(PlayFunPlugin.SOURCE_HUB)
        assertEquals("resume_2048", hub.items.first().id)

        val resumed = action(PlayFunPlugin.ACTION_HUB_RESUME) as PluginActionResult.Navigate
        assertEquals("4", resumed.params["side"])
        val play = data(PlayFunPlugin.SOURCE_PLAY, mapOf("gameId" to "2048", "mode" to "single", "side" to "4"))
        assertEquals(4, play.motionBoard!!.rows)
        assertNull(PlayFunStore.loadActive(storage, GameCatalog.ID_2048))
        assertNotNull(PlayFunStore.loadActive(storage, "2048_4x4"))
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
            mapOf("gameId" to GameCatalog.ID_2048, "mode" to "single", "side" to "4"),
        )
        assertEquals(PluginMotionStyle.SLIDE, play.motionBoard!!.defaultMotion)
        assertTrue(play.motionBoard!!.items.none { it.merged })
    }

    @Test
    fun playOptionsShowRulesAndSwitchingSpecRefreshesOptions() {
        action(PlayFunPlugin.ACTION_GAME_START, mapOf("gameId" to GameCatalog.ID_2048))
        val options = data(PlayFunPlugin.SOURCE_OPTIONS)
        assertEquals(listOf("当前模式", "棋盘规格", "本规格最高"), options.metrics.map { it.label })
        assertEquals(listOf("单人", "4×4", "-"), options.metrics.map { it.value })
        assertEquals("4x4", options.fieldValues["board_size"])
        assertEquals("rules", options.items.first().id)

        val switched = action(
            PlayFunPlugin.ACTION_BOARD_SIZE_SET,
            mapOf("board_size" to "6x6"),
            pageId = "play_options",
        )
        assertRefresh(switched, PlayFunPlugin.SOURCE_OPTIONS)
        val next = data(PlayFunPlugin.SOURCE_OPTIONS)
        assertEquals(listOf("单人", "6×6", "-"), next.metrics.map { it.value })
        assertEquals("6x6", next.fieldValues["board_size"])
    }

    // ------------------------------------------------------------------
    // 历史记录：归一化旧记录、筛选、再来一局、删除
    // ------------------------------------------------------------------

    @Test
    fun historyNormalizesLegacyRaceRecordsFiltersDeletesAndReplays() {
        val classic = PlayFunStore.addHistory(
            storage,
            HistoryDraft(
                GameCatalog.ID_2048, GameMode.SINGLE, GameCategory.PUZZLE,
                HistoryResult.FINISHED, 320, 64, 20, 120,
            ),
            playedAt = now,
        )
        // 旧版本双人竞速记录以独立 gameId 保存，读取时应归并到 2048 并补齐 4×4 规格
        val legacy = HistoryRecord(
            id = "legacy-race",
            gameId = GameCatalog.LEGACY_ID_2048_RACE,
            mode = GameMode.LAN_2P,
            category = GameCategory.PUZZLE,
            result = HistoryResult.WIN,
            score = 640,
            maxTile = 512,
            steps = 40,
            durationSec = 180,
            opponentName = "阿明",
            opponentScore = 320,
            playedAt = now + 1_000L,
        )
        storage.insert(PlayFunStore.COLLECTION_HISTORY, playFunJson.encodeToString(legacy), legacy.id)

        val loaded = PlayFunStore.loadHistory(storage)
        assertEquals(2, loaded.size)
        assertEquals("legacy-race", loaded.first().id)
        assertEquals(GameCatalog.ID_2048, loaded.first().gameId)
        assertEquals("2048_4x4", loaded.first().statsKey)
        assertEquals(4, loaded.first().boardSize)

        val all = data(PlayFunPlugin.SOURCE_HISTORY)
        assertEquals("2", all.metrics.first().value)
        assertEquals("100%", all.metrics[1].value)
        assertEquals("05:00", all.metrics[2].value)
        assertEquals(listOf("legacy-race", classic.id), all.items.map { it.id })
        assertTrue(all.items.first().title.contains("2048"))
        assertTrue(all.items.first().title.contains("4×4"))
        assertTrue(all.items.first().subtitle.contains("阿明"))
        assertTrue(all.items.first().subtitle.contains("320"))

        val lanOnly = action(
            PlayFunPlugin.ACTION_HISTORY_FILTER,
            mapOf("filter_history_mode" to "lan", "filter_history_game" to "all"),
        )
        assertRefresh(lanOnly, PlayFunPlugin.SOURCE_HISTORY)
        assertEquals(listOf("legacy-race"), data(PlayFunPlugin.SOURCE_HISTORY).items.map { it.id })

        val replay = action(
            PlayFunPlugin.ACTION_HISTORY_REPLAY,
            mapOf("gameId" to GameCatalog.ID_2048, "mode" to GameMode.SINGLE.name, "side" to "4"),
        )
        val navigatePlay = replay as PluginActionResult.Navigate
        assertEquals("play", navigatePlay.pageId)
        assertEquals("4", navigatePlay.params["side"])
        assertNotNull(PlayFunStore.loadSingleActive(storage, 4))

        val delete = action(PlayFunPlugin.ACTION_HISTORY_DELETE, mapOf("id" to "legacy-race"))
        assertRefresh(delete, PlayFunPlugin.SOURCE_HISTORY)
        assertEquals(1, PlayFunStore.loadHistory(storage).size)

        val replayLan = action(
            PlayFunPlugin.ACTION_HISTORY_REPLAY,
            mapOf("gameId" to GameCatalog.ID_2048, "mode" to GameMode.LAN_2P.name, "side" to "4"),
        )
        val navigateLobby = replayLan as PluginActionResult.Navigate
        assertEquals("lobby", navigateLobby.pageId)
        assertEquals("host", navigateLobby.params["role"])
        assertEquals(GameCatalog.ID_2048, navigateLobby.params["gameId"])
    }

    // ------------------------------------------------------------------
    // 双人热点：房主选规格 → 同步 → 对局指标 → 结算
    // ------------------------------------------------------------------

    @Test
    fun lobbyHostFlowSyncsBoardSizeStartProgressAndTargetWin() {
        assertEquals(
            "尚未创建房间",
            data(PlayFunPlugin.SOURCE_LOBBY, mapOf("gameId" to GameCatalog.ID_2048)).emptyTitle,
        )

        val created = action(PlayFunPlugin.ACTION_LOBBY_CREATE, mapOf("gameId" to GameCatalog.ID_2048))
        assertRefresh(created, PlayFunPlugin.SOURCE_LOBBY)
        assertEquals(listOf(GameCatalog.ID_2048), bridge.startedRooms)
        assertEquals(4, PlayFunStore.loadLanSession(storage)!!.boardSize)

        // 房主在准备阶段切换规格
        val resized = action(
            PlayFunPlugin.ACTION_LOBBY_BOARD_SIZE,
            mapOf("board_size" to "5x5"),
            pageId = "lobby",
        )
        assertRefresh(resized, PlayFunPlugin.SOURCE_LOBBY)
        assertEquals(5, PlayFunStore.loadLanSession(storage)!!.boardSize)

        val waiting = data(PlayFunPlugin.SOURCE_LOBBY, mapOf("gameId" to GameCatalog.ID_2048))
        assertEquals(listOf("状态", "角色", "房间地址", "规格", "对手"), waiting.metrics.map { it.label })
        assertEquals("等待连接", waiting.metrics[0].value)
        assertEquals("房主", waiting.metrics[1].value)
        assertEquals("192.168.43.1:19090", waiting.metrics[2].value)
        assertEquals("5×5", waiting.metrics[3].value)
        assertEquals("-", waiting.metrics[4].value)
        assertEquals("5x5", waiting.fieldValues["board_size"])

        // 对手连上并发送 hello；欢迎消息携带房主选定的规格
        val connected = lanEvent(PluginLanEventTypes.PEER_CONNECTED, peerId = "guest-1")
        val welcome = playFunJson.decodeFromString<PlayFunLan.PeerMessage>(connected.outbound.single().payloadJson)
        assertEquals(PlayFunLan.MSG_WELCOME, welcome.type)
        assertEquals(5, welcome.boardSize)
        val hello = lanEvent(
            PluginLanEventTypes.PEER_MESSAGE,
            peerId = "guest-1",
            payloadJson = playFunJson.encodeToString(
                PlayFunLan.PeerMessage(type = PlayFunLan.MSG_HELLO, name = "阿明", boardSize = 4),
            ),
        )
        assertTrue(hello.outbound.single().payloadJson.contains("welcome"))
        val ready = data(PlayFunPlugin.SOURCE_LOBBY, mapOf("gameId" to GameCatalog.ID_2048))
        assertEquals("已连接，等待开始", ready.metrics[0].value)
        assertEquals("阿明", ready.metrics[4].value)

        val started = action(PlayFunPlugin.ACTION_LOBBY_START, mapOf("gameId" to GameCatalog.ID_2048))
        val nav = started as PluginActionResult.Navigate
        assertEquals("play", nav.pageId)
        assertEquals("lan", nav.params["mode"])
        val startMessage = playFunJson.decodeFromString<PlayFunLan.PeerMessage>(bridge.sent.last())
        assertEquals(PlayFunLan.MSG_START, startMessage.type)
        assertEquals(nextSeed, startMessage.seed)
        assertEquals(5, startMessage.boardSize)

        val playParams = mapOf("gameId" to GameCatalog.ID_2048, "mode" to "lan")
        val play = data(PlayFunPlugin.SOURCE_PLAY, playParams)
        assertEquals(5, play.motionBoard!!.rows)
        assertEquals(5, play.motionBoard!!.cols)
        assertEquals(listOf("我方", "对手", "倒计时"), play.metrics.map { it.label })
        assertEquals("03:00", play.metrics.last().value)

        // 普通滑动：同步 progress（finished=false）
        val moved = swipeChangingDirection(playParams)
        assertTrue(moved)
        val progress = playFunJson.decodeFromString<PlayFunLan.PeerMessage>(bridge.sent.last())
        assertEquals(PlayFunLan.MSG_PROGRESS, progress.type)
        assertFalse(progress.finished)

        // 构造只差一步合出 512 的 5×5 局面，验证率先达成目标立即获胜并写入历史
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
        assertEquals(GameCatalog.ID_2048, history.gameId)
        assertEquals(GameMode.LAN_2P, history.mode)
        assertEquals(HistoryResult.WIN, history.result)
        assertEquals("阿明", history.opponentName)
        assertEquals(5, history.boardSize)
        assertEquals("2048_5x5", history.statsKey)
        assertEquals("率先合出 512", history.note)
        assertEquals(
            "对局已结束：胜",
            data(PlayFunPlugin.SOURCE_LOBBY, mapOf("gameId" to GameCatalog.ID_2048)).metrics[0].value,
        )
        val finishedPlay = data(PlayFunPlugin.SOURCE_PLAY, playParams)
        assertEquals("结果", finishedPlay.metrics.last().label)
        assertEquals("胜利", finishedPlay.metrics.last().value)
    }

    @Test
    fun lanClientJoinsReceivesBoardSizeAndLosesWhenOpponentFinishesFirst() {
        val joined = action(
            PlayFunPlugin.ACTION_LOBBY_JOIN,
            mapOf("host" to "192.168.43.1", "port" to "19090", "gameId" to GameCatalog.ID_2048),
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
                PlayFunLan.PeerMessage(type = PlayFunLan.MSG_WELCOME, name = "房主", boardSize = 6),
            ),
        )
        assertEquals(6, PlayFunStore.loadLanSession(storage)!!.boardSize)

        val startPayload = playFunJson.encodeToString(
            PlayFunLan.PeerMessage(
                type = PlayFunLan.MSG_START,
                gameId = GameCatalog.ID_2048,
                seed = 777L,
                startedAt = now,
                boardSize = 6,
            ),
        )
        val started = lanEvent(PluginLanEventTypes.PEER_MESSAGE, payloadJson = startPayload)
        assertTrue(PlayFunPlugin.SOURCE_LOBBY in started.refreshSourceIds)
        val state = PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID)!!
        assertEquals(777L, state.seed)
        assertEquals(GameMode.LAN_2P, state.mode)
        assertEquals(6, state.boardSize)

        val playParams = mapOf("gameId" to GameCatalog.ID_2048, "mode" to "lan")
        val enter = action(PlayFunPlugin.ACTION_LOBBY_START, mapOf("gameId" to GameCatalog.ID_2048))
        assertEquals("play", (enter as PluginActionResult.Navigate).pageId)
        val startedPlay = data(PlayFunPlugin.SOURCE_PLAY, playParams)
        assertEquals(6, startedPlay.motionBoard!!.rows)
        assertEquals(6, startedPlay.motionBoard!!.cols)
        assertEquals(listOf("我方", "对手", "倒计时"), startedPlay.metrics.map { it.label })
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
        assertEquals("120 · 最大 64", mid.metrics.first { it.label == "对手" }.value)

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
        assertEquals(6, record.boardSize)
        assertEquals("2048_6x6", record.statsKey)
        val finalPlay = data(PlayFunPlugin.SOURCE_PLAY, playParams)
        assertEquals("结果", finalPlay.metrics.last().label)
        assertEquals("落败", finalPlay.metrics.last().value)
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
                gameId = GameCatalog.ID_2048,
                phase = PlayFunLan.PHASE_PLAYING,
                seed = 9L,
                startedAt = now - 200_000L,
                connected = true,
                opponentName = "阿明",
                opponentScore = 320,
                opponentMaxTile = 16,
                boardSize = 4,
            ),
        )

        val play = data(
            PlayFunPlugin.SOURCE_PLAY,
            mapOf("gameId" to GameCatalog.ID_2048, "mode" to "lan"),
        )

        assertEquals("320 · 最大 16", play.metrics.first { it.label == "对手" }.value)
        assertEquals("结果", play.metrics.last().label)
        assertEquals("胜利", play.metrics.last().value)
        val record = PlayFunStore.loadHistory(storage).single()
        assertEquals(HistoryResult.WIN, record.result)
        assertEquals(500, record.score)
        assertEquals(320, record.opponentScore)
        assertEquals("限时结束比总分", record.note)
        assertEquals("2048_4x4", record.statsKey)
        val finishedMessage = playFunJson.decodeFromString<PlayFunLan.PeerMessage>(bridge.sent.last())
        assertTrue(finishedMessage.finished)
        assertEquals(PlayFunLan.REASON_TIMEOUT, finishedMessage.reason)
        assertEquals(PlayFunLan.PHASE_FINISHED, PlayFunStore.loadLanSession(storage)!!.phase)
    }

    @Test
    fun lobbyLeaveStopsHostOrLeavesClientAndClearsSession() {
        action(PlayFunPlugin.ACTION_LOBBY_CREATE, mapOf("gameId" to GameCatalog.ID_2048))
        action(PlayFunPlugin.ACTION_LOBBY_LEAVE)
        assertEquals(1, bridge.stopCalls)
        assertNull(PlayFunStore.loadLanSession(storage))
        assertTrue(
            data(PlayFunPlugin.SOURCE_LOBBY, mapOf("gameId" to GameCatalog.ID_2048)).items.isNotEmpty(),
        )

        action(
            PlayFunPlugin.ACTION_LOBBY_JOIN,
            mapOf("host" to "192.168.43.1", "port" to "19090", "gameId" to GameCatalog.ID_2048),
        )
        action(PlayFunPlugin.ACTION_LOBBY_LEAVE)
        assertEquals(1, bridge.leaveCalls)
        assertNull(PlayFunStore.loadLanSession(storage))
    }

    @Test
    fun leavingRoomDuringLanGameRecordsForfeit() {
        action(PlayFunPlugin.ACTION_LOBBY_CREATE, mapOf("gameId" to GameCatalog.ID_2048))
        lanEvent(PluginLanEventTypes.PEER_CONNECTED, peerId = "guest-1")
        lanEvent(
            PluginLanEventTypes.PEER_MESSAGE,
            peerId = "guest-1",
            payloadJson = playFunJson.encodeToString(
                PlayFunLan.PeerMessage(type = PlayFunLan.MSG_HELLO, name = "阿明"),
            ),
        )
        action(PlayFunPlugin.ACTION_LOBBY_START, mapOf("gameId" to GameCatalog.ID_2048))

        action(PlayFunPlugin.ACTION_LOBBY_LEAVE)

        val record = PlayFunStore.loadHistory(storage).single()
        assertEquals(HistoryResult.LOSE, record.result)
        assertEquals("主动结束", record.note)
        assertNull(PlayFunStore.loadLanSession(storage))
        assertEquals(1, bridge.stopCalls)
    }

    @Test
    fun playOptionsEndDuringLanGameEndsLanSessionNotSingleSave() {
        // 4×4 单人存档存在时，在联机对局中从设置页点「结束本局」不能误删单人存档
        val single = engine.startNew(seed = 3L, nowMillis = now)
        PlayFunStore.saveActive(storage, PlayFunStore.singleActiveKey(4), single)

        action(PlayFunPlugin.ACTION_LOBBY_CREATE, mapOf("gameId" to GameCatalog.ID_2048))
        lanEvent(PluginLanEventTypes.PEER_CONNECTED, peerId = "guest-1")
        lanEvent(
            PluginLanEventTypes.PEER_MESSAGE,
            peerId = "guest-1",
            payloadJson = playFunJson.encodeToString(
                PlayFunLan.PeerMessage(type = PlayFunLan.MSG_HELLO, name = "阿明"),
            ),
        )
        action(PlayFunPlugin.ACTION_LOBBY_START, mapOf("gameId" to GameCatalog.ID_2048))

        val end = action(
            PlayFunPlugin.ACTION_PLAY_OPTIONS_END,
            mapOf("board_size" to "4x4"),
            pageId = "play_options",
        )

        assertEquals("hub", (end as PluginActionResult.Navigate).pageId)
        assertNull(PlayFunStore.loadLanSession(storage))
        assertNotNull(PlayFunStore.loadSingleActive(storage, 4))
        val record = PlayFunStore.loadHistory(storage).single()
        assertEquals(GameMode.LAN_2P, record.mode)
        assertEquals(HistoryResult.LOSE, record.result)
        assertEquals("主动结束", record.note)
    }

    @Test
    fun playOptionsEndInSingleModeEndsSingleSaveAndKeepsRoom() {
        action(PlayFunPlugin.ACTION_GAME_START, mapOf("gameId" to GameCatalog.ID_2048))
        assertNotNull(PlayFunStore.loadSingleActive(storage, 4))

        val end = action(
            PlayFunPlugin.ACTION_PLAY_OPTIONS_END,
            mapOf("board_size" to "4x4"),
            pageId = "play_options",
        )

        assertEquals("hub", (end as PluginActionResult.Navigate).pageId)
        assertNull(PlayFunStore.loadSingleActive(storage, 4))
        val record = PlayFunStore.loadHistory(storage).single()
        assertEquals(GameMode.SINGLE, record.mode)
        assertEquals(4, record.boardSize)
        assertEquals("2048_4x4", record.statsKey)
    }

    @Test
    fun playOptionsEndAfterLanMatchFinishedClosesRoom() {
        action(PlayFunPlugin.ACTION_LOBBY_CREATE, mapOf("gameId" to GameCatalog.ID_2048))
        lanEvent(PluginLanEventTypes.PEER_CONNECTED, peerId = "guest-1")
        lanEvent(
            PluginLanEventTypes.PEER_MESSAGE,
            peerId = "guest-1",
            payloadJson = playFunJson.encodeToString(
                PlayFunLan.PeerMessage(type = PlayFunLan.MSG_HELLO, name = "阿明"),
            ),
        )
        action(PlayFunPlugin.ACTION_LOBBY_START, mapOf("gameId" to GameCatalog.ID_2048))
        lanEvent(PluginLanEventTypes.PEER_DISCONNECTED, peerId = "guest-1")
        assertEquals(PlayFunLan.PHASE_FINISHED, PlayFunStore.loadLanSession(storage)!!.phase)

        val end = action(
            PlayFunPlugin.ACTION_PLAY_OPTIONS_END,
            mapOf("board_size" to "4x4"),
            pageId = "play_options",
        )

        assertEquals("hub", (end as PluginActionResult.Navigate).pageId)
        assertNull(PlayFunStore.loadLanSession(storage))
        assertEquals(1, bridge.stopCalls)
    }

    @Test
    fun lobbyScanRequestsHostScannerOnlyWhenHostSupportsIt() {
        val unsupported = action(PlayFunPlugin.ACTION_LOBBY_SCAN)
        assertTrue(unsupported is PluginActionResult.Failure)
        assertTrue((unsupported as PluginActionResult.Failure).message.contains("不支持扫码"))

        PlayFunRuntime.qrScanSupported = { true }
        val request = action(PlayFunPlugin.ACTION_LOBBY_SCAN)
        val scan = request as PluginActionResult.RequestQrScan
        assertEquals(PlayFunPlugin.ACTION_LOBBY_SCAN_RESULT, scan.onResultActionId)
        assertTrue(scan.title.contains("扫码"))
        assertTrue(scan.hint.contains("二维码"))
    }

    @Test
    fun lobbyScanResultParsesQrAndJoinsRoomWithHostSpec() {
        val payload = PlayFunQrCode.encode("10.142.8.240", 46471, GameCatalog.ID_2048, 5)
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
        assertEquals(GameCatalog.ID_2048, session.gameId)
        assertEquals(5, session.boardSize)
        assertEquals(5, PlayFunStore.loadSettings(storage).boardSize)

        val invalid = action(
            PlayFunPlugin.ACTION_LOBBY_SCAN_RESULT,
            mapOf(PluginQrScanContract.PARAM_PAYLOAD to "https://example.com/x"),
        )
        assertTrue(invalid is PluginActionResult.Failure)
    }

    @Test
    fun lobbyDataExposesRoomQrCodeForHostOnly() {
        val before = data(PlayFunPlugin.SOURCE_LOBBY, mapOf("gameId" to GameCatalog.ID_2048))
        assertNull(before.qrCode)

        action(
            PlayFunPlugin.ACTION_BOARD_SIZE_SET,
            mapOf("board_size" to "5x5"),
            pageId = "game_detail",
        )
        action(PlayFunPlugin.ACTION_LOBBY_CREATE, mapOf("gameId" to GameCatalog.ID_2048))
        val host = data(PlayFunPlugin.SOURCE_LOBBY, mapOf("gameId" to GameCatalog.ID_2048))
        val qr = host.qrCode
        assertNotNull(qr)
        val target = PlayFunQrCode.parse(qr!!.payload)
        assertNotNull(target)
        assertEquals("192.168.43.1", target!!.host)
        assertEquals(19090, target.port)
        assertEquals(GameCatalog.ID_2048, target.gameId)
        assertEquals(5, target.boardSize)
        assertTrue(qr.label.contains("扫码"))

        action(PlayFunPlugin.ACTION_LOBBY_LEAVE)
        action(
            PlayFunPlugin.ACTION_LOBBY_JOIN,
            mapOf("host" to "192.168.43.1", "port" to "19090", "gameId" to GameCatalog.ID_2048),
        )
        assertNull(data(PlayFunPlugin.SOURCE_LOBBY, mapOf("gameId" to GameCatalog.ID_2048)).qrCode)
    }

    @Test
    fun disconnectedOpponentDuringPlayAwardsWinByForfeit() {
        action(PlayFunPlugin.ACTION_LOBBY_CREATE, mapOf("gameId" to GameCatalog.ID_2048))
        lanEvent(PluginLanEventTypes.PEER_CONNECTED, peerId = "guest-1")
        lanEvent(
            PluginLanEventTypes.PEER_MESSAGE,
            peerId = "guest-1",
            payloadJson = playFunJson.encodeToString(
                PlayFunLan.PeerMessage(type = PlayFunLan.MSG_HELLO, name = "阿明"),
            ),
        )
        action(PlayFunPlugin.ACTION_LOBBY_START, mapOf("gameId" to GameCatalog.ID_2048))

        val response = lanEvent(PluginLanEventTypes.PEER_DISCONNECTED, peerId = "guest-1")

        assertTrue(PlayFunPlugin.SOURCE_PLAY in response.refreshSourceIds)
        val record = PlayFunStore.loadHistory(storage).single()
        assertEquals(HistoryResult.WIN, record.result)
        assertEquals("对手已断开", record.note)
        assertEquals("2048_4x4", record.statsKey)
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

    private fun action(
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
