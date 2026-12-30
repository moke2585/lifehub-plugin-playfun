package com.lifehub.plugins.playfun

import com.lifehub.app.plugin.runtime.PluginModule
import com.lifehub.app.plugin.runtime.dataSourceKey
import com.lifehub.pluginapi.PluginAction
import com.lifehub.pluginapi.PluginActionContext
import com.lifehub.pluginapi.PluginActionHandler
import com.lifehub.pluginapi.PluginActionResult
import com.lifehub.pluginapi.PluginConfirmDialog
import com.lifehub.pluginapi.PluginDataAction
import com.lifehub.pluginapi.PluginDataItem
import com.lifehub.pluginapi.PluginDataLimits
import com.lifehub.pluginapi.PluginDataResult
import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionStyle
import com.lifehub.pluginapi.PluginPageDataContext
import com.lifehub.pluginapi.PluginPageDataHandler
import com.lifehub.pluginapi.PluginPageDataRequest
import com.lifehub.pluginapi.PluginQrCodeData
import com.lifehub.pluginapi.PluginQrScanContract
import com.lifehub.pluginapi.PluginStorage
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 玩趣（PlayFun）插件入口：游戏大厅、详情、联机房间、对局、对局设置、历史与设置。
 *
 * 信息架构约束：
 * - 一款游戏只在大厅占一张卡片（2048 同时支持单人/双人热点，不拆卡）；
 * - 大厅顶部只放跨游戏通用指标（玩过/总场次/最近玩），游戏专属成绩只出现在详情/对局/历史；
 * - 对局页只有「1 行指标 + 1 个动效棋盘 + 1 行（≤3 个）按钮」，其余收进顶栏设置页。
 */
object PlayFunPlugin : PluginModule {

    const val PLUGIN_ID = "com.lifehub.plugin.playfun"
    private const val PREFIX = "com.lifehub.plugin.playfun."

    const val SOURCE_HUB = "hub_games"
    const val SOURCE_DETAIL = "game_detail"
    const val SOURCE_LOBBY = "lobby_state"
    const val SOURCE_PLAY = "play_state"
    const val SOURCE_OPTIONS = "play_options"
    const val SOURCE_HISTORY = "history"
    const val SOURCE_SETTINGS = "settings_state"
    const val SOURCE_BOARD_OPTIONS = "board_options"
    const val SOURCE_REDACTED_BRIEF = "redacted_brief"
    const val SOURCE_REDACTED_CLUES = "redacted_clues"
    const val SOURCE_REDACTED_SUSPECTS = "redacted_suspects"
    const val SOURCE_REDACTED_CASES = "redacted_cases"
    const val SOURCE_REDACTED_DOSSIER = "redacted_dossier"
    const val SOURCE_REDACTED_SNAPSHOT = "redacted_snapshot"

    const val ACTION_OPEN_SETTINGS = PREFIX + "open_settings"
    const val ACTION_OPEN_HISTORY = PREFIX + "open_history"
    const val ACTION_HUB_FILTER = PREFIX + "hub_filter"
    const val ACTION_HUB_RESET_FILTERS = PREFIX + "hub_reset_filters"
    const val ACTION_HUB_RESUME = PREFIX + "hub_resume"
    const val ACTION_GAME_START = PREFIX + "game_start"
    const val ACTION_BOARD_SIZE_SET = PREFIX + "board_size_set"
    const val ACTION_OPEN_LOBBY_HOST = PREFIX + "open_lobby_host"
    const val ACTION_OPEN_LOBBY_JOIN = PREFIX + "open_lobby_join"
    const val ACTION_LOBBY_CREATE = PREFIX + "lobby_create"
    const val ACTION_LOBBY_JOIN = PREFIX + "lobby_join"
    const val ACTION_LOBBY_REFRESH = PREFIX + "lobby_refresh"
    const val ACTION_LOBBY_BOARD_SIZE = PREFIX + "lobby_board_size"
    const val ACTION_LOBBY_START = PREFIX + "lobby_start"
    const val ACTION_LOBBY_LEAVE = PREFIX + "lobby_leave"
    const val ACTION_LOBBY_SCAN = PREFIX + "lobby_scan"
    const val ACTION_LOBBY_SCAN_RESULT = PREFIX + "lobby_scan_result"
    const val ACTION_PLAY_SWIPE = PREFIX + "play_swipe"
    const val ACTION_PLAY_TAP = PREFIX + "play_tap"
    const val ACTION_PLAY_DROP = PREFIX + "play_drop"
    const val ACTION_PLAY_TOGGLE_FLAG = PREFIX + "play_toggle_flag"
    const val ACTION_PLAY_DEAL = PREFIX + "play_deal"
    const val ACTION_REDACTED_CASE = PREFIX + "redacted_case"
    const val ACTION_PLAY_FINISH_LOCAL = PREFIX + "play_finish_local"
    /** 高频实时联机帧发送（零存储读写，供双机同房肉鸽合作使用）。 */
    const val ACTION_PLAY_RT_SEND = PREFIX + "play_rt_send"
    const val ACTION_AIRHOCKEY_CONFIG = PREFIX + "airhockey_config"
    const val ACTION_PLAY_UNDO = PREFIX + "play_undo"
    const val ACTION_PLAY_RESTART = PREFIX + "play_restart"
    const val ACTION_PLAY_END = PREFIX + "play_end"
    const val ACTION_PLAY_OPTIONS_END = PREFIX + "play_options_end"
    const val ACTION_BOARD_OPTIONS_END = PREFIX + "board_options_end"
    const val ACTION_BOARD_OPEN_LOBBY = PREFIX + "board_open_lobby"
    const val ACTION_BOARD_BACK_PLAY = PREFIX + "board_back_play"
    const val ACTION_HISTORY_REPLAY = PREFIX + "history_replay"
    const val ACTION_HISTORY_DELETE = PREFIX + "history_delete"
    const val ACTION_HISTORY_FILTER = PREFIX + "history_filter"
    const val ACTION_SETTINGS_SAVE = PREFIX + "settings_save"
    const val ACTION_SETTINGS_CLEAR_HISTORY = PREFIX + "settings_clear_history"

    override val pluginId: String = PLUGIN_ID

    override val actionHandlers: Map<String, PluginActionHandler> = mapOf(
        ACTION_OPEN_SETTINGS to PluginActionHandler { _ -> Navigate("settings") },
        ACTION_OPEN_HISTORY to PluginActionHandler { _ -> Navigate("history") },
        ACTION_HUB_FILTER to PluginActionHandler(::hubFilter),
        ACTION_HUB_RESET_FILTERS to PluginActionHandler(::hubResetFilters),
        ACTION_HUB_RESUME to PluginActionHandler(::hubResume),
        ACTION_GAME_START to PluginActionHandler(::gameStart),
        ACTION_BOARD_SIZE_SET to PluginActionHandler(::boardSizeSet),
        ACTION_OPEN_LOBBY_HOST to PluginActionHandler { context -> openLobby(context, host = true) },
        ACTION_OPEN_LOBBY_JOIN to PluginActionHandler { context -> openLobby(context, host = false) },
        ACTION_LOBBY_CREATE to PluginActionHandler(::lobbyCreate),
        ACTION_LOBBY_JOIN to PluginActionHandler(::lobbyJoin),
        ACTION_LOBBY_REFRESH to PluginActionHandler(::lobbyRefresh),
        ACTION_LOBBY_BOARD_SIZE to PluginActionHandler(::lobbyBoardSize),
        ACTION_LOBBY_START to PluginActionHandler(::lobbyStart),
        ACTION_LOBBY_LEAVE to PluginActionHandler(::lobbyLeave),
        ACTION_LOBBY_SCAN to PluginActionHandler(::lobbyScan),
        ACTION_LOBBY_SCAN_RESULT to PluginActionHandler(::lobbyScanResult),
        ACTION_PLAY_SWIPE to PluginActionHandler(::playSwipe),
        ACTION_PLAY_TAP to PluginActionHandler(::playTap),
        ACTION_PLAY_DROP to PluginActionHandler(::playDrop),
        ACTION_PLAY_TOGGLE_FLAG to PluginActionHandler(::playToggleFlag),
        ACTION_PLAY_DEAL to PluginActionHandler(::playDeal),
        ACTION_REDACTED_CASE to PluginActionHandler(::redactedSelectCase),
        ACTION_PLAY_FINISH_LOCAL to PluginActionHandler(::playFinishLocal),
        ACTION_PLAY_RT_SEND to PluginActionHandler(::playRtSend),
        ACTION_AIRHOCKEY_CONFIG to PluginActionHandler(::airHockeyConfig),
        ACTION_PLAY_UNDO to PluginActionHandler(::playUndo),
        ACTION_PLAY_RESTART to PluginActionHandler(::playRestart),
        ACTION_PLAY_END to PluginActionHandler(::playEnd),
        ACTION_PLAY_OPTIONS_END to PluginActionHandler(::playOptionsEnd),
        ACTION_BOARD_OPTIONS_END to PluginActionHandler(::boardOptionsEnd),
        ACTION_BOARD_OPEN_LOBBY to PluginActionHandler(::boardOpenLobby),
        ACTION_BOARD_BACK_PLAY to PluginActionHandler(::boardBackPlay),
        ACTION_HISTORY_REPLAY to PluginActionHandler(::historyReplay),
        ACTION_HISTORY_DELETE to PluginActionHandler(::historyDelete),
        ACTION_HISTORY_FILTER to PluginActionHandler(::historyFilter),
        ACTION_SETTINGS_SAVE to PluginActionHandler(::settingsSave),
        ACTION_SETTINGS_CLEAR_HISTORY to PluginActionHandler(::settingsClearHistory),
    )

    override val dataHandlers: Map<String, PluginPageDataHandler> = mapOf(
        dataSourceKey(PLUGIN_ID, SOURCE_HUB) to PluginPageDataHandler(::loadHub),
        dataSourceKey(PLUGIN_ID, SOURCE_DETAIL) to PluginPageDataHandler(::loadDetail),
        dataSourceKey(PLUGIN_ID, SOURCE_LOBBY) to PluginPageDataHandler(::loadLobby),
        dataSourceKey(PLUGIN_ID, SOURCE_PLAY) to PluginPageDataHandler(::loadPlay),
        dataSourceKey(PLUGIN_ID, SOURCE_OPTIONS) to PluginPageDataHandler(::loadPlayOptions),
        dataSourceKey(PLUGIN_ID, SOURCE_HISTORY) to PluginPageDataHandler(::loadHistory),
        dataSourceKey(PLUGIN_ID, SOURCE_SETTINGS) to PluginPageDataHandler(::loadSettings),
        dataSourceKey(PLUGIN_ID, SOURCE_REDACTED_BRIEF) to PluginPageDataHandler(::loadRedactedBrief),
        dataSourceKey(PLUGIN_ID, SOURCE_REDACTED_CLUES) to PluginPageDataHandler(::loadRedactedClues),
        dataSourceKey(PLUGIN_ID, SOURCE_REDACTED_SUSPECTS) to PluginPageDataHandler(::loadRedactedSuspects),
        dataSourceKey(PLUGIN_ID, SOURCE_REDACTED_CASES) to PluginPageDataHandler(::loadRedactedCases),
        dataSourceKey(PLUGIN_ID, SOURCE_REDACTED_DOSSIER) to PluginPageDataHandler(::loadRedactedDossier),
        dataSourceKey(PLUGIN_ID, SOURCE_REDACTED_SNAPSHOT) to PluginPageDataHandler(::loadRedactedSnapshot),
        dataSourceKey(PLUGIN_ID, SOURCE_BOARD_OPTIONS) to PluginPageDataHandler(::loadBoardOptions),
    )

    // ---------------------------------------------------------------------
    // 通用工具
    // ---------------------------------------------------------------------

    private fun now(): Long = PlayFunRuntime.clock()

    private fun Navigate(pageId: String, params: Map<String, String> = emptyMap()): PluginActionResult =
        PluginActionResult.Navigate(pageId, params)

    private fun okRefresh(
        vararg sourceIds: String,
        message: String? = null,
    ): PluginActionResult = PluginActionResult.Refresh(
        message = message,
        sourceIds = sourceIds.toList(),
    )

    private fun storageOrNull(context: PluginActionContext): PluginStorage? = context.storage

    private fun storageOrNull(context: PluginPageDataContext): PluginStorage? = context.storage

    private fun storageError(): PluginDataResult = PluginDataResult(
        emptyTitle = "无法读取数据",
        emptyMessage = "需要存储授权后才能使用玩趣。",
        isError = true,
    )

    private fun failure(message: String): PluginActionResult = PluginActionResult.Failure(message)

    private fun formatScore(score: Int): String = formatPlayFunScore(score)

    private fun formatScoreOrDash(score: Int): String = formatPlayFunScoreOrDash(score)

    private fun formatDuration(totalSeconds: Int): String {
        val seconds = totalSeconds.coerceAtLeast(0)
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, secs)
        }
    }

    private fun formatDateTime(millis: Long): String =
        DATE_TIME_FORMATTER.format(Instant.ofEpochMilli(millis))

    private val DATE_TIME_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())

    private fun modeLabel(mode: GameMode): String = when (mode) {
        GameMode.SINGLE -> "单人"
        GameMode.LOCAL_2P -> "同屏双人"
        GameMode.LAN_2P -> "双人热点"
    }

    private fun modeBadge(mode: GameMode): String = when (mode) {
        GameMode.SINGLE -> "单人"
        GameMode.LOCAL_2P -> "同屏双人"
        GameMode.LAN_2P -> "双人热点"
    }

    private fun definitionModeLabel(definition: GameDefinition): String = buildList {
        if (definition.supportsSingle) {
            val fixedBoard = GameCatalog.engine(definition.id)?.hasBoardSizeOption == false
            add(if (fixedBoard && (definition.supportsLan || definition.supportsLocal2P)) "人机对战" else "单人")
        }
        if (definition.supportsLocal2P) add("同屏双人")
        if (definition.supportsLan) add("双人热点")
    }.joinToString(" / ")

    private fun categoryLabel(category: GameCategory): String = when (category) {
        GameCategory.PUZZLE -> "益智"
        GameCategory.DEDUCTION -> "推理"
        GameCategory.BOARD -> "棋盘"
        GameCategory.CARD -> "卡牌"
        GameCategory.ARCADE -> "竞技"
    }

    private fun categoryValue(category: GameCategory): String = when (category) {
        GameCategory.PUZZLE -> "puzzle"
        GameCategory.DEDUCTION -> "deduction"
        GameCategory.BOARD -> "board"
        GameCategory.CARD -> "card"
        GameCategory.ARCADE -> "arcade"
    }

    private fun resultText(result: HistoryResult?): String = when (result) {
        HistoryResult.WIN -> "胜"
        HistoryResult.LOSE -> "负"
        HistoryResult.FINISHED, null -> "完成"
    }

    private fun resultFromName(name: String): HistoryResult? =
        runCatching { HistoryResult.valueOf(name) }.getOrNull()

    private fun boardSizeLabel(side: Int): String = "${side}×${side}"

    private fun boardSizeValue(side: Int): String = "${side}x${side}"

    /** 对局页路由：2048 使用滑动舞台页，棋盘/扫雷/纸牌/新双人游戏使用对应专属舞台页。 */
    private fun playPageId(gameId: String): String = when (gameId) {
        GameCatalog.ID_XIANGQI -> "xiangqi_play"
        GameCatalog.ID_GOMOKU -> "gomoku_play"
        GameCatalog.ID_MINESWEEPER -> "minesweeper_play"
        GameCatalog.ID_SPIDER -> "spider_play"
        GameCatalog.ID_REDACTED -> "redacted_play"
        GameCatalog.ID_AIRHOCKEY -> "airhockey_play"
        GameCatalog.ID_QUORIDOR -> "quoridor_play"
        GameCatalog.ID_BATTLESHIP -> "battleship_play"
        GameCatalog.ID_OTHELLO -> "othello_play"
        GameCatalog.ID_PATCHWORK -> "patchwork_play"
        GameCatalog.ID_CODENAMES -> "codenames_play"
        GameCatalog.ID_DUELARENA -> "duelarena_play"
        GameCatalog.ID_COOPLABYRINTH -> "cooplabyrinth_play"
        GameCatalog.ID_BILLIARDS -> "billiards_play"
        GameCatalog.ID_BATTLELINE -> "battleline_play"
        GameCatalog.ID_GLAZETILE -> "glazetile_play"
        GameCatalog.ID_ARTILLERY -> "artillery_play"
        GameCatalog.ID_LIGHTCYCLE -> "lightcycle_play"
        GameCatalog.ID_DOTSANDBOXES -> "dotsandboxes_play"
        GameCatalog.ID_TURTLESOUP -> "turtlesoup_play"
        GameCatalog.ID_MANCALA -> "mancala_play"
        GameCatalog.ID_YAHTZEE -> "yahtzee_play"
        GameCatalog.ID_LOSTCITIES -> "lostcities_play"
        GameCatalog.ID_SPLENDOR -> "splendor_play"
        GameCatalog.ID_CHESS -> "chess_play"
        GameCatalog.ID_DRAWGUESS -> "drawguess_play"
        GameCatalog.ID_BLINDCLOCK -> "blindclock_play"
        GameCatalog.ID_EMBERSTORM -> "emberstorm_play"
        GameCatalog.ID_ASHCRYPT -> "ashcrypt_play"
        else -> "play"
    }

    internal fun playRefreshSources(gameId: String): Array<String> =
        if (gameId == GameCatalog.ID_REDACTED) {
            arrayOf(
                SOURCE_PLAY,
                SOURCE_REDACTED_BRIEF,
                SOURCE_REDACTED_CLUES,
                SOURCE_REDACTED_SUSPECTS,
                SOURCE_REDACTED_DOSSIER,
                SOURCE_REDACTED_CASES,
                SOURCE_REDACTED_SNAPSHOT,
            )
        } else {
            arrayOf(SOURCE_PLAY)
        }

    /** 游戏详情页路由：按支持的模式组合分发对应详情页。 */
    private fun detailPageId(gameId: String): String {
        val def = GameCatalog.find(gameId)
        return when {
            gameId == GameCatalog.ID_2048 -> "game_detail"
            def != null && def.supportsLocal2P && def.supportsLan -> "tri_detail"
            def != null && def.supportsLocal2P && !def.supportsLan -> "local_detail"
            def?.supportsLan == false -> "single_detail"
            else -> "board_detail"
        }
    }

    private fun boardLabelOf(gameId: String, side: Int): String =
        GameCatalog.engine(gameId)?.boardLabel(side) ?: boardSizeLabel(side)

    /** 解析动作/数据请求所指向的游戏：显式参数优先，其次联机会话、最近进入的游戏，最后回落 2048。 */
    private fun resolveGameId(
        storage: PluginStorage,
        params: Map<String, String>,
        session: LanSession? = null,
    ): String {
        val raw = params["gameId"].orEmpty()
            .ifBlank { session?.gameId.orEmpty() }
            .ifBlank { PlayFunStore.loadSettings(storage).lastGameId }
            .ifBlank { GameCatalog.ID_2048 }
        return GameCatalog.normalizeId(raw).takeIf { GameCatalog.find(it) != null }
            ?: GameCatalog.ID_2048
    }

    /** 记住最近进入的游戏，供不带参数的设置/规则页恢复上下文。 */
    private fun rememberGame(storage: PluginStorage, gameId: String) {
        val settings = PlayFunStore.loadSettings(storage)
        if (settings.lastGameId != gameId) {
            PlayFunStore.saveSettings(storage, settings.copy(lastGameId = gameId))
        }
    }

    /** 读取单人未完成存档：2048 按规格分 key，棋盘游戏按 gameId。 */
    private fun loadSingleFor(
        engine: PlayFunGameEngine,
        storage: PluginStorage,
        side: Int,
    ): GameStateEnvelope? = if (engine.hasBoardSizeOption) {
        PlayFunStore.loadSingleActive(storage, side)
    } else {
        PlayFunStore.loadActive(storage, engine.singleActiveKey(side))
    }

    private data class SingleResume(
        val gameId: String,
        val side: Int,
        val state: GameStateEnvelope,
    )

    /** 全部游戏里最近开始的未完成单人存档。 */
    private fun latestSingleResume(storage: PluginStorage): SingleResume? {
        val candidates = ArrayList<SingleResume>()
        TwentyFortyEightEngine.BOARD_SIZES.forEach { side ->
            PlayFunStore.loadSingleActive(storage, side)
                ?.takeIf { !it.finished && it.steps > 0 }
                ?.let { candidates.add(SingleResume(GameCatalog.ID_2048, side, it)) }
        }
        for (gameId in GameCatalog.TAP_SINGLE_GAME_IDS) {
            val engine = GameCatalog.engine(gameId) ?: continue
            val side = engine.sanitizeBoardSize(0)
            PlayFunStore.loadActive(storage, engine.singleActiveKey(side))
                ?.takeIf { !it.finished && it.steps > 0 }
                ?.let { candidates.add(SingleResume(gameId, side, it)) }
        }
        return candidates.sortedByDescending { it.state.startedAt }.firstOrNull()
    }

    // ---------------------------------------------------------------------
    // 大厅
    // ---------------------------------------------------------------------

    private fun hubFilter(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val current = PlayFunStore.loadSettings(storage)
        val players = params["filter_players"].orEmpty()
            .takeIf { it in setOf("all", "single", "local", "lan") } ?: current.hubPlayers
        val category = params["filter_category"].orEmpty()
            .takeIf { it in setOf("all", "puzzle", "deduction", "board", "card", "arcade") } ?: current.hubCategory
        PlayFunStore.saveSettings(storage, current.copy(hubPlayers = players, hubCategory = category))
        return okRefresh(SOURCE_HUB)
    }

    private fun hubResetFilters(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val current = PlayFunStore.loadSettings(storage)
        PlayFunStore.saveSettings(
            storage,
            current.copy(hubPlayers = "all", hubCategory = "all"),
        )
        return okRefresh(SOURCE_HUB, message = "已重置筛选")
    }

    private fun hubResume(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val lan = PlayFunStore.loadLanSession(storage)
        if (lan != null) {
            if (lan.phase == PlayFunLan.PHASE_PLAYING &&
                PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID) != null
            ) {
                return Navigate(playPageId(lan.gameId), mapOf("gameId" to lan.gameId, "mode" to "lan"))
            }
            if (lan.phase == PlayFunLan.PHASE_LOBBY) {
                return Navigate(
                    "lobby",
                    mapOf(
                        "gameId" to lan.gameId,
                        "role" to if (lan.role == PlayFunLan.ROLE_HOST) "host" else "join",
                    ),
                )
            }
        }
        val resume = latestSingleResume(storage) ?: return failure("暂无未完成的对局")
        val engine = GameCatalog.engine(resume.gameId) ?: return failure("暂无未完成的对局")
        rememberGame(storage, resume.gameId)
        if (engine.hasBoardSizeOption) {
            val side = TwentyFortyEightEngine.sanitizeBoardSize(resume.state.boardSize)
            val settings = PlayFunStore.loadSettings(storage)
            if (settings.boardSize != side) {
                PlayFunStore.saveSettings(storage, settings.copy(boardSize = side))
            }
            return Navigate(
                playPageId(resume.gameId),
                mapOf(
                    "gameId" to resume.gameId,
                    "mode" to "single",
                    "side" to side.toString(),
                ),
            )
        }
        return Navigate(
            playPageId(resume.gameId),
            mapOf("gameId" to resume.gameId, "mode" to "single"),
        )
    }

    private fun loadHub(context: PluginPageDataContext): PluginDataResult {
        val storage = storageOrNull(context) ?: return storageError()
        val settings = PlayFunStore.loadSettings(storage)
        val history = PlayFunStore.loadHistory(storage)
        val playedGames = history.map { it.gameId }.distinct()
        val latest = history.firstOrNull()?.let { record ->
            GameCatalog.find(record.gameId)?.name ?: record.gameId
        } ?: "-"
        // 大厅顶部只放跨游戏通用指标：不同游戏结算方式不同，绝不放大厅级「最高纪录」。
        val metrics = listOf(
            PluginMetric(label = "玩过", value = "${playedGames.size} 款"),
            PluginMetric(label = "总场次", value = "${history.size} 局"),
            PluginMetric(label = "最近玩", value = latest),
        )
        val items = ArrayList<PluginDataItem>()

        // 存在未完成对局时，把「继续未完成」放在卡片列表最前面；默认筛选下即可看到。
        val showResume = settings.hubPlayers == "all" && settings.hubCategory == "all"
        if (showResume) {
            resumeItem(storage)?.let { items.add(it) }
        }

        // 按「是否支持」过滤：同时支持单人+双人的游戏在三个筛选项下都能命中，且只出现一次。
        val filtered = GameCatalog.definitions.filter { definition ->
            val playersMatch = when (settings.hubPlayers) {
                "single" -> definition.supportsSingle
                "local" -> definition.supportsLocal2P
                "lan" -> definition.supportsLan
                else -> true
            }
            val categoryMatch = settings.hubCategory == "all" ||
                categoryValue(definition.category) == settings.hubCategory
            playersMatch && categoryMatch
        }
        filtered.forEach { definition ->
            val records = history.filter { it.gameId == definition.id }
            items.add(
                PluginDataItem(
                    id = "game_${definition.id}",
                    title = definition.name,
                    subtitle = definition.summary,
                    leadingText = definition.icon,
                    badge = "${definition.playerBadge} · ${categoryLabel(definition.category)}",
                    footer = "已玩 ${records.size} 局",
                    clickAction = PluginAction.Navigate(
                        detailPageId(definition.id),
                        mapOf("gameId" to definition.id),
                    ),
                ),
            )
        }
        return PluginDataResult(
            metrics = metrics,
            items = items,
            emptyTitle = "没有符合条件的游戏",
            emptyMessage = "换个筛选条件试试，或重置筛选。",
        )
    }

    /** 未完成对局入口卡片：联机房间/对局优先，其次全部游戏里最近开始的单人存档。 */
    private fun resumeItem(storage: PluginStorage): PluginDataItem? {
        val lan = PlayFunStore.loadLanSession(storage)
        if (lan != null && (lan.phase == PlayFunLan.PHASE_PLAYING || lan.phase == PlayFunLan.PHASE_LOBBY)) {
            val gameName = GameCatalog.find(lan.gameId)?.name ?: lan.gameId
            val playing = lan.phase == PlayFunLan.PHASE_PLAYING
            val boardText = boardLabelOf(lan.gameId, lan.boardSize)
            return PluginDataItem(
                id = "resume_lan",
                title = if (playing) "继续未完成 · $gameName" else "回到联机房间 · $gameName",
                subtitle = if (playing) {
                    "双人热点对局进行中 · $boardText"
                } else {
                    "房间已创建，等待对手加入或准备开始 · $boardText"
                },
                leadingText = "⏯",
                trailing = "继续",
                badge = "未完成",
                tone = PluginDataTone.POSITIVE,
                clickAction = PluginAction.Host(ACTION_HUB_RESUME),
            )
        }
        val resume = latestSingleResume(storage) ?: return null
        val gameName = GameCatalog.find(resume.gameId)?.name ?: resume.gameId
        val title = if (resume.gameId == GameCatalog.ID_2048) {
            "继续未完成 · 2048（${boardSizeLabel(resume.side)}）"
        } else {
            "继续未完成 · $gameName"
        }
        val subtitle = if (resume.gameId == GameCatalog.ID_2048) {
            "分数 ${formatScore(resume.state.score)} · 最高块 ${resume.state.maxTile} · 已走 ${resume.state.steps} 步"
        } else {
            "${boardLabelOf(resume.gameId, resume.side)} · 已走 ${resume.state.steps} 步 · 点击继续对局"
        }
        return PluginDataItem(
            id = "resume_${resume.gameId}",
            title = title,
            subtitle = subtitle,
            leadingText = "⏯",
            trailing = "继续",
            badge = "未完成",
            tone = PluginDataTone.POSITIVE,
            clickAction = PluginAction.Host(ACTION_HUB_RESUME),
        )
    }

    // ---------------------------------------------------------------------
    // 游戏详情
    // ---------------------------------------------------------------------

    private fun gameStart(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val gameId = resolveGameId(storage, params)
        val definition = GameCatalog.find(gameId) ?: return failure("未知游戏：$gameId")
        val wantLocal2P = params["playMode"] == "local_2p" && definition.supportsLocal2P
        val targetMode = when {
            wantLocal2P -> GameMode.LOCAL_2P
            definition.supportsSingle -> GameMode.SINGLE
            definition.supportsLocal2P -> GameMode.LOCAL_2P
            else -> return failure("该游戏仅支持双人热点，请创建或加入房间")
        }
        val engine = GameCatalog.engine(gameId) ?: return failure("玩法引擎不可用")
        val settings = PlayFunStore.loadSettings(storage)
        val side = if (engine.hasBoardSizeOption) {
            TwentyFortyEightEngine.sanitizeBoardSize(
                TwentyFortyEightEngine.parseBoardSize(params["board_size"])
                    ?: params["side"]?.toIntOrNull()
                    ?: settings.boardSize,
            )
        } else {
            engine.sanitizeBoardSize(0)
        }
        if (engine.hasBoardSizeOption && settings.boardSize != side) {
            PlayFunStore.saveSettings(storage, settings.copy(boardSize = side))
        }
        rememberGame(storage, gameId)
        val key = engine.singleActiveKey(side)
        val existing = loadSingleFor(engine, storage, side)
        if (existing == null || existing.finished || existing.mode != targetMode) {
            val state = engine.startNew(
                PlayFunRuntime.seedGenerator(),
                now(),
                playFunOptions(targetMode, side, localSide = 0),
            )
            PlayFunStore.saveActive(storage, key, state)
        }
        val navigateParams = buildMap {
            put("gameId", gameId)
            put("mode", if (targetMode == GameMode.LOCAL_2P) "local" else "single")
            if (engine.hasBoardSizeOption) put("side", side.toString())
        }
        return Navigate(playPageId(gameId), navigateParams)
    }

    private fun boardSizeSet(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val side = TwentyFortyEightEngine.parseBoardSize(context.request.params["board_size"])
            ?: return failure("不支持的棋盘规格")
        val current = PlayFunStore.loadSettings(storage)
        if (current.boardSize != side) {
            PlayFunStore.saveSettings(storage, current.copy(boardSize = side))
        }
        val source = if (context.request.pageId == "play_options") SOURCE_OPTIONS else SOURCE_DETAIL
        return okRefresh(source, message = "棋盘规格已切换为 ${boardSizeLabel(side)}")
    }

    private fun openLobby(context: PluginActionContext, host: Boolean): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val gameId = resolveGameId(storage, params)
        val definition = GameCatalog.find(gameId) ?: return failure("未知游戏：$gameId")
        if (!definition.supportsLan) {
            return failure("该游戏为单人游戏，无需联机")
        }
        rememberGame(storage, gameId)
        return Navigate(
            "lobby",
            mapOf("gameId" to gameId, "role" to if (host) "host" else "join"),
        )
    }

    private fun loadDetail(context: PluginPageDataContext): PluginDataResult {
        val storage = storageOrNull(context) ?: return storageError()
        val explicitId = context.request.params["gameId"].orEmpty().trim()
        if (explicitId.isNotBlank() && GameCatalog.find(GameCatalog.normalizeId(explicitId)) == null) {
            return PluginDataResult(
                emptyTitle = "未找到游戏",
                emptyMessage = "请返回大厅重新选择游戏。",
            )
        }
        val gameId = resolveGameId(storage, context.request.params)
        val definition = GameCatalog.find(gameId)
            ?: return PluginDataResult(
                emptyTitle = "未找到游戏",
                emptyMessage = "请返回大厅重新选择游戏。",
            )
        val settings = PlayFunStore.loadSettings(storage)
        val engine = GameCatalog.engine(gameId)
        val side = if (engine?.hasBoardSizeOption == true) {
            TwentyFortyEightEngine.sanitizeBoardSize(settings.boardSize)
        } else {
            engine?.sanitizeBoardSize(0) ?: 0
        }
        val allRecords = PlayFunStore.loadHistory(storage).filter { it.gameId == definition.id }
        val statsKey = engine?.detailStatsKey(side) ?: ""
        val scopedRecords = if (engine?.hasBoardSizeOption == true && statsKey.isNotBlank()) {
            allRecords.filter { it.statsKey == statsKey }
        } else {
            allRecords
        }
        val stats = engine?.statsFor(allRecords, statsKey).orEmpty()
        val metrics = stats.map { stat ->
            PluginMetric(label = stat.label, value = stat.value, tone = stat.tone)
        }
        val items = ArrayList<PluginDataItem>()
        items.add(
            PluginDataItem(
                id = "rules",
                title = "${definition.icon} ${definition.name} · ${definitionModeLabel(definition)} · ${categoryLabel(definition.category)}",
                subtitle = definition.rules,
                titleMaxLines = 1,
                subtitleMaxLines = 8,
                roomy = true,
                badge = definition.playerBadge,
            ),
        )
        if (scopedRecords.isEmpty()) {
            items.add(
                PluginDataItem(
                    id = "no_record",
                    title = "还没有对局记录",
                    subtitle = when {
                        !definition.supportsLan -> "点击下方「开始游戏」即可开局。"
                        engine?.hasBoardSizeOption == true ->
                            "当前 ${boardSizeLabel(side)} 暂无记录；选择规格后点击「单人开局」，或创建热点房邀请对手来一局。"
                        else -> "点击「单人开局」挑战 AI，或创建热点房邀请对手来一局。"
                    },
                    leadingText = "🎮",
                ),
            )
        } else {
            items.add(
                PluginDataItem(
                    id = "recent_header",
                    title = "最近 3 局",
                    subtitle = if (engine?.hasBoardSizeOption == true) {
                        "当前查看 ${boardSizeLabel(side)} 的专属成绩；各规格最高分独立统计"
                    } else {
                        "最近 3 局对局记录（点击历史记录可查看全部）"
                    },
                ),
            )
            scopedRecords.take(3).forEach { record ->
                items.add(historyItem(record, withActions = false))
            }
        }
        return PluginDataResult(
            metrics = metrics,
            items = items,
            fieldValues = if (engine?.hasBoardSizeOption == true) {
                mapOf("board_size" to boardSizeValue(side))
            } else {
                emptyMap()
            },
        )
    }

    // ---------------------------------------------------------------------
    // 联机房间
    // ---------------------------------------------------------------------

    private fun lobbyCreate(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val session = PlayFunStore.loadLanSession(storage)
        val gameId = resolveGameId(storage, params, session)
        val definition = GameCatalog.find(gameId) ?: return failure("未知游戏：$gameId")
        if (!definition.supportsLan) return failure("该游戏不支持联机")
        val engine = GameCatalog.engine(gameId)
        val settings = PlayFunStore.loadSettings(storage)
        val side = if (engine?.hasBoardSizeOption == true) {
            TwentyFortyEightEngine.sanitizeBoardSize(
                TwentyFortyEightEngine.parseBoardSize(params["board_size"]) ?: settings.boardSize,
            )
        } else {
            engine?.sanitizeBoardSize(0) ?: 0
        }
        return try {
            val status = PlayFunLan.bridge().startHost(gameId.take(40))
            PlayFunStore.clearLanSession(storage)
            if (engine?.hasBoardSizeOption == true && settings.boardSize != side) {
                PlayFunStore.saveSettings(storage, settings.copy(boardSize = side))
            }
            rememberGame(storage, gameId)
            PlayFunStore.saveLanSession(
                storage,
                LanSession(
                    role = PlayFunLan.ROLE_HOST,
                    gameId = gameId,
                    phase = PlayFunLan.PHASE_LOBBY,
                    port = status.port,
                    addresses = status.addresses,
                    lastError = status.lastError.orEmpty(),
                    boardSize = side,
                ),
            )
            okRefresh(SOURCE_LOBBY, message = "房间已创建：端口 ${status.port}")
        } catch (error: Exception) {
            failure(error.message ?: "创建房间失败")
        }
    }

    private fun lobbyJoin(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val host = params["host"].orEmpty().trim()
        if (host.isBlank()) return failure("请填写房主 IP 地址")
        val portText = params["port"].orEmpty().trim()
        val port = portText.toIntOrNull() ?: return failure("端口必须是数字，例如 19090")
        val session = PlayFunStore.loadLanSession(storage)
        val gameId = resolveGameId(storage, params, session)
        val definition = GameCatalog.find(gameId) ?: return failure("未知游戏：$gameId")
        if (!definition.supportsLan) return failure("该游戏不支持联机")
        val engine = GameCatalog.engine(gameId)

        var settings = PlayFunStore.loadSettings(storage)
        val token = settings.playerToken.ifBlank {
            "guest-" + (1000..9999).random()
        }
        if (token != settings.playerToken) {
            settings = PlayFunStore.saveSettings(storage, settings.copy(playerToken = token))
        }
        val side = if (engine?.hasBoardSizeOption == true) {
            TwentyFortyEightEngine.sanitizeBoardSize(settings.boardSize)
        } else {
            engine?.sanitizeBoardSize(0) ?: 0
        }
        return try {
            PlayFunLan.bridge().join(host, port, token)
            PlayFunStore.clearLanSession(storage)
            rememberGame(storage, gameId)
            PlayFunStore.saveLanSession(
                storage,
                LanSession(
                    role = PlayFunLan.ROLE_CLIENT,
                    gameId = gameId,
                    phase = PlayFunLan.PHASE_LOBBY,
                    host = host,
                    port = port,
                    playerToken = token,
                    boardSize = side,
                ),
            )
            okRefresh(SOURCE_LOBBY, message = "正在加入 $host:$port")
        } catch (error: Exception) {
            failure(error.message ?: "加入房间失败")
        }
    }

    /** 请求宿主打开内置扫码页；旧宿主没有扫码能力时提示手动输入。 */
    private fun lobbyScan(context: PluginActionContext): PluginActionResult {
        if (!PlayFunRuntime.qrScanSupported()) {
            return failure("当前 LifeHub 版本不支持扫码加入，请手动输入房主 IP 与端口")
        }
        return PluginActionResult.RequestQrScan(
            onResultActionId = ACTION_LOBBY_SCAN_RESULT,
            title = "扫码加入房间",
            hint = "将房主屏幕上的房间二维码放入取景框",
        )
    }

    /** 宿主扫码回调：解析房间二维码并复用与手动输入完全相同的加入流程。 */
    private fun lobbyScanResult(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val payload = context.request.params[PluginQrScanContract.PARAM_PAYLOAD]
        val target = PlayFunQrCode.parse(payload)
            ?: return failure("二维码不是有效的玩趣房间码")
        val engine = GameCatalog.engine(target.gameId)
        val settings = PlayFunStore.loadSettings(storage)
        if (engine?.hasBoardSizeOption == true && target.boardSize != null &&
            settings.boardSize != target.boardSize
        ) {
            PlayFunStore.saveSettings(storage, settings.copy(boardSize = target.boardSize))
        }
        val joinParams = mapOf(
            "host" to target.host,
            "port" to target.port.toString(),
            "gameId" to target.gameId,
        )
        return lobbyJoin(context.copy(request = context.request.copy(params = joinParams)))
    }

    private fun lobbyBoardSize(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val side = TwentyFortyEightEngine.parseBoardSize(context.request.params["board_size"])
            ?: return failure("不支持的棋盘规格")
        val session = PlayFunStore.loadLanSession(storage)
        val gameId = session?.gameId ?: PlayFunStore.loadSettings(storage).lastGameId
        val engine = GameCatalog.engine(gameId)
        if (engine != null && !engine.hasBoardSizeOption) {
            return failure("该游戏棋盘规格固定，无需切换")
        }
        if (session != null) {
            if (session.role != PlayFunLan.ROLE_HOST) {
                return failure("棋盘规格由房主选定")
            }
            if (session.phase != PlayFunLan.PHASE_LOBBY) {
                return failure("对局开始后不能修改棋盘规格")
            }
            PlayFunStore.saveLanSession(storage, session.copy(boardSize = side))
        }
        val settings = PlayFunStore.loadSettings(storage)
        if (settings.boardSize != side) {
            PlayFunStore.saveSettings(storage, settings.copy(boardSize = side))
        }
        return okRefresh(SOURCE_LOBBY, message = "棋盘规格：${boardSizeLabel(side)}")
    }

    private fun lobbyRefresh(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val session = PlayFunStore.loadLanSession(storage) ?: return failure("当前没有联机房间")
        return try {
            val status = PlayFunLan.bridge().status()
            val peerId = status.connectedPeers.firstOrNull().orEmpty()
            val connected = if (session.role == PlayFunLan.ROLE_HOST) {
                status.connectedPeers.isNotEmpty()
            } else {
                status.active
            }
            PlayFunStore.saveLanSession(
                storage,
                session.copy(
                    port = if (status.port > 0) status.port else session.port,
                    addresses = if (session.role == PlayFunLan.ROLE_HOST && status.addresses.isNotEmpty()) {
                        status.addresses
                    } else {
                        session.addresses
                    },
                    peerId = if (session.role == PlayFunLan.ROLE_HOST && peerId.isNotBlank()) {
                        peerId
                    } else {
                        session.peerId
                    },
                    connected = connected,
                    lastError = status.lastError ?: session.lastError,
                ),
            )
            okRefresh(SOURCE_LOBBY, message = "状态已刷新")
        } catch (error: Exception) {
            failure(error.message ?: "刷新联机状态失败")
        }
    }

    private fun lobbyStart(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val session = PlayFunStore.loadLanSession(storage) ?: return failure("请先创建或加入房间")
        if (session.phase == PlayFunLan.PHASE_PLAYING) {
            return Navigate(playPageId(session.gameId), mapOf("gameId" to session.gameId, "mode" to "lan"))
        }
        if (session.phase == PlayFunLan.PHASE_FINISHED) {
            return failure("本局已结束，请重新创建房间")
        }
        if (session.role == PlayFunLan.ROLE_CLIENT) {
            return failure("等待房主开始对局，开始后再次点击进入对局")
        }
        if (!session.connected) return failure("等待对手加入房间")
        if (!session.opponentReady) return failure("等待对手准备完成")
        val engine = GameCatalog.engine(session.gameId) ?: return failure("玩法引擎不可用")
        val startedAt = now()
        val seed = PlayFunRuntime.seedGenerator()
        val side = engine.sanitizeBoardSize(session.boardSize)
        PlayFunRealtimeBus.clear()
        val state = engine.startNew(
            seed,
            startedAt,
            playFunOptions(GameMode.LAN_2P, side, localSide = 0),
        )
        PlayFunStore.saveActive(storage, PlayFunStore.LAN_GAME_ID, state)
        PlayFunStore.saveLanSession(
            storage,
            session.copy(
                phase = PlayFunLan.PHASE_PLAYING,
                seed = seed,
                startedAt = startedAt,
                boardSize = side,
                matchFinished = false,
                localResult = "",
                finishedReason = "",
                opponentScore = 0,
                opponentMaxTile = 0,
                lastError = "",
            ),
        )
        PlayFunLan.sendMessage(
            session,
            PlayFunLan.PeerMessage(
                type = PlayFunLan.MSG_START,
                gameId = session.gameId,
                seed = seed,
                startedAt = startedAt,
                boardSize = side,
            ),
        )
        return Navigate(playPageId(session.gameId), mapOf("gameId" to session.gameId, "mode" to "lan"))
    }

    private fun lobbyLeave(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val session = PlayFunStore.loadLanSession(storage)
        if (session != null) {
            endLanSession(storage, session, now())
        }
        return okRefresh(SOURCE_LOBBY, message = "已离开房间")
    }

    /** 结束当前联机会话：进行中的对局按主动结束记为负并通知对手（回合制由对端据断线判胜），然后停止/离开宿主会话。 */
    private fun endLanSession(storage: PluginStorage, session: LanSession, nowMillis: Long) {
        PlayFunRealtimeBus.clear()
        if (session.phase == PlayFunLan.PHASE_PLAYING && !session.matchFinished) {
            val state = PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID)
            val engine = GameCatalog.engine(session.gameId)
            if (engine?.lanSyncMode == LanSyncMode.TURN_BASED) {
                if (state != null) {
                    PlayFunLan.finalizeTurnBasedMatch(
                        storage = storage,
                        session = session,
                        state = state,
                        result = HistoryResult.LOSE,
                        reason = PlayFunLan.REASON_END,
                        nowMillis = nowMillis,
                        noteOverride = "主动结束",
                    )
                }
            } else {
                val finished = state?.copy(
                    finished = true,
                    result = HistoryResult.LOSE,
                    elapsedMs = (nowMillis - state.startedAt).coerceAtLeast(0L),
                )
                PlayFunLan.finalizeMatch(
                    storage = storage,
                    session = session,
                    envelope = finished,
                    result = HistoryResult.LOSE,
                    reason = PlayFunLan.REASON_END,
                    nowMillis = nowMillis,
                    notifyOpponent = true,
                )
            }
        }
        runCatching {
            if (session.role == PlayFunLan.ROLE_HOST) {
                PlayFunLan.bridge().stopHost()
            } else {
                PlayFunLan.bridge().leave()
            }
        }
        PlayFunStore.clearLanSession(storage)
    }

    private fun loadLobby(context: PluginPageDataContext): PluginDataResult {
        val storage = storageOrNull(context) ?: return storageError()
        val params = context.request.params
        val session = PlayFunStore.loadLanSession(storage)
        val gameId = resolveGameId(storage, params, session)
        val definition = GameCatalog.find(gameId)
        val engine = GameCatalog.engine(gameId)
        val metrics = ArrayList<PluginMetric>()
        val items = ArrayList<PluginDataItem>()

        if (session == null) {
            val side = if (engine?.hasBoardSizeOption == true) {
                TwentyFortyEightEngine.sanitizeBoardSize(PlayFunStore.loadSettings(storage).boardSize)
            } else {
                engine?.sanitizeBoardSize(0) ?: 0
            }
            metrics.add(PluginMetric(label = "状态", value = "未创建房间"))
            metrics.add(PluginMetric(label = "游戏", value = definition?.name ?: "-"))
            metrics.add(PluginMetric(label = "规格", value = boardLabelOf(gameId, side)))
            metrics.add(PluginMetric(label = "房间地址", value = "-"))
            items.add(
                PluginDataItem(
                    id = "hint_host",
                    title = "我要当房主",
                    subtitle = if (engine?.hasBoardSizeOption == true) {
                        "先选好棋盘规格并点击「创建房间」，再把显示的 IP 与端口告诉对手。"
                    } else {
                        "点击「创建房间」，再把显示的 IP、端口（或二维码）告诉对手。"
                    },
                    leadingText = "🏠",
                ),
            )
            items.add(
                PluginDataItem(
                    id = "hint_join",
                    title = "我要加入",
                    subtitle = "与房主连接同一热点/局域网，扫描房主屏幕二维码或输入 IP 与端口加入，棋盘规则由房主同步。",
                    leadingText = "🔗",
                ),
            )
            return PluginDataResult(
                metrics = metrics,
                items = items,
                fieldValues = if (engine?.hasBoardSizeOption == true) {
                    mapOf("board_size" to boardSizeValue(side))
                } else {
                    emptyMap()
                },
                emptyTitle = "尚未创建房间",
                emptyMessage = "点击「创建房间」，或输入 IP 与端口加入。",
            )
        }

        val side = engine?.sanitizeBoardSize(session.boardSize) ?: session.boardSize
        val boardText = boardLabelOf(session.gameId, side)
        val endpoint = if (session.port > 0) ":${session.port}" else ""
        val addressText = when {
            session.role == PlayFunLan.ROLE_HOST && session.addresses.isNotEmpty() ->
                session.addresses.joinToString(" / ") + endpoint

            session.host.isNotBlank() -> session.host + endpoint
            else -> "-"
        }
        val phaseText = when (session.phase) {
            PlayFunLan.PHASE_PLAYING -> "对局进行中"
            PlayFunLan.PHASE_FINISHED -> "对局已结束：${resultText(resultFromName(session.localResult))}"
            else -> if (session.connected) "已连接，等待开始" else "等待连接"
        }
        val opponentText = when {
            session.opponentName.isNotBlank() -> session.opponentName
            session.connected -> "已连接"
            else -> "-"
        }
        val sessionEngine = GameCatalog.engine(session.gameId)
        val roomQr = if (
            session.role == PlayFunLan.ROLE_HOST &&
            session.phase == PlayFunLan.PHASE_LOBBY &&
            session.addresses.isNotEmpty() &&
            session.port > 0
        ) {
            PluginQrCodeData(
                payload = PlayFunQrCode.encode(
                    host = session.addresses.first(),
                    port = session.port,
                    gameId = session.gameId,
                    boardSize = if (sessionEngine?.hasBoardSizeOption == true) side else null,
                ),
                label = "对手扫码加入房间",
                hint = "同一热点 / 局域网下，在加入页点「扫码加入房间」扫描此二维码",
            )
        } else {
            null
        }
        metrics.add(PluginMetric(label = "状态", value = phaseText))
        metrics.add(
            PluginMetric(
                label = "角色",
                value = if (session.role == PlayFunLan.ROLE_HOST) "房主" else "加入者",
            ),
        )
        metrics.add(PluginMetric(label = "房间地址", value = addressText))
        metrics.add(PluginMetric(label = "规格", value = boardText))
        metrics.add(PluginMetric(label = "对手", value = opponentText))

        items.add(
            PluginDataItem(
                id = "room",
                title = "游戏：${definition?.name ?: session.gameId} · $boardText",
                subtitle = "房间地址 $addressText · 棋盘 $boardText",
                leadingText = definition?.icon ?: "🎮",
                badge = if (session.role == PlayFunLan.ROLE_HOST) "房主" else "加入者",
                roomy = true,
            ),
        )
        items.add(
            PluginDataItem(
                id = "guide",
                title = if (session.role == PlayFunLan.ROLE_HOST) "等待对手加入" else "等待房主开始",
                subtitle = if (session.role == PlayFunLan.ROLE_HOST) {
                    "让对手连接同一热点并扫描上方二维码或输入 IP 与端口；对手准备完成后即可开始对局。"
                } else {
                    "连接成功后会自动发送准备信息；房主开始对局后，这里会出现「进入对局」入口。"
                },
                leadingText = "📡",
            ),
        )
        if (session.lastError.isNotBlank()) {
            items.add(
                PluginDataItem(
                    id = "error",
                    title = "最近错误",
                    subtitle = session.lastError,
                    leadingText = "⚠️",
                    tone = PluginDataTone.NEGATIVE,
                ),
            )
        }
        val lanGame = PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID)
        if (lanGame != null && session.phase != PlayFunLan.PHASE_LOBBY) {
            items.add(
                PluginDataItem(
                    id = "enter_game",
                    title = if (lanGame.finished) "对局已结束" else "对局进行中",
                    subtitle = "点击进入对局页面查看棋盘与比分",
                    leadingText = "🎯",
                    trailing = "进入",
                    tone = PluginDataTone.POSITIVE,
                    clickAction = PluginAction.Navigate(
                        playPageId(session.gameId),
                        mapOf("gameId" to session.gameId, "mode" to "lan"),
                    ),
                ),
            )
        }
        return PluginDataResult(
            metrics = metrics,
            items = items,
            qrCode = roomQr,
            fieldValues = if (sessionEngine?.hasBoardSizeOption == true) {
                mapOf("board_size" to boardSizeValue(side))
            } else {
                emptyMap()
            },
        )
    }

    // ---------------------------------------------------------------------
    // 对局
    // ---------------------------------------------------------------------

    internal data class PlayContext(
        val gameId: String,
        val mode: GameMode,
        val state: GameStateEnvelope,
        val session: LanSession?,
    )

    internal fun resolvePlay(storage: PluginStorage, params: Map<String, String>): PlayContext? {
        val modeRaw = params["mode"].orEmpty()
        if (modeRaw == "lan") {
            val session = PlayFunStore.loadLanSession(storage) ?: return null
            val state = PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID) ?: return null
            return PlayContext(session.gameId, GameMode.LAN_2P, state, session)
        }
        val settings = PlayFunStore.loadSettings(storage)
        val gameId = GameCatalog.normalizeId(params["gameId"].orEmpty())
            .ifBlank { settings.lastGameId }
            .ifBlank { GameCatalog.ID_2048 }
            .takeIf {
                val def = GameCatalog.find(it)
                def != null && (def.supportsSingle || def.supportsLocal2P)
            }
            ?: GameCatalog.ID_2048
        val engine = GameCatalog.engine(gameId) ?: return null
        val side = if (engine.hasBoardSizeOption) {
            TwentyFortyEightEngine.sanitizeBoardSize(
                params["side"]?.toIntOrNull()
                    ?: TwentyFortyEightEngine.parseBoardSize(params["board_size"])
                    ?: settings.boardSize,
            )
        } else {
            engine.sanitizeBoardSize(0)
        }
        val state = loadSingleFor(engine, storage, side) ?: return null
        return PlayContext(gameId, state.mode, state, null)
    }

    private fun playSwipe(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val ctx = resolvePlay(storage, params) ?: return failure("没有进行中的对局")
        if (ctx.state.finished) return failure("对局已结束")
        val direction = params["direction"].orEmpty()
        val engine = GameCatalog.engine(ctx.gameId) ?: return failure("玩法引擎不可用")
        // 棋盘游戏靠点选走子，滑动不产生任何动作。
        if (engine.lanSyncMode != LanSyncMode.RACE) return PluginActionResult.Success
        val now = now()
        return when (ctx.mode) {
            GameMode.SINGLE, GameMode.LOCAL_2P -> singleSwipe(storage, ctx.gameId, engine, ctx.state, direction, now)
            GameMode.LAN_2P -> lanSwipe(storage, ctx, engine, direction, now)
        }
    }

    private fun singleSwipe(
        storage: PluginStorage,
        gameId: String,
        engine: PlayFunGameEngine,
        state: GameStateEnvelope,
        direction: String,
        now: Long,
    ): PluginActionResult {
        val step = engine.handleAction(state, TwentyFortyEightEngine.ACTION_SWIPE, mapOf("direction" to direction), now)
        if (!step.changed) {
            return step.message?.let(::failure) ?: PluginActionResult.Success
        }
        val key = engine.singleActiveKey(step.state.boardSize)
        PlayFunStore.saveActive(storage, key, step.state)
        if (step.state.finished) {
            val draft = engine.summarizeForHistory(step.state, "")
            PlayFunStore.addHistory(
                storage = storage,
                draft = draft,
                playedAt = now,
                result = HistoryResult.FINISHED,
                durationSec = (step.state.elapsedMs / 1000L).toInt(),
                note = "棋盘已满",
            )
            return okRefresh(SOURCE_PLAY, message = step.message ?: "棋盘已满，本局结束")
        }
        return okRefresh(SOURCE_PLAY, message = step.message)
    }

    private fun lanSwipe(
        storage: PluginStorage,
        ctx: PlayContext,
        engine: PlayFunGameEngine,
        direction: String,
        now: Long,
    ): PluginActionResult {
        val session = ctx.session ?: return failure("未找到联机房间")
        if (session.phase != PlayFunLan.PHASE_PLAYING || session.matchFinished) {
            return failure("对局已结束")
        }
        val step = engine.handleAction(
            ctx.state,
            TwentyFortyEightEngine.ACTION_SWIPE,
            mapOf("direction" to direction),
            now,
        )
        if (!step.changed) {
            return step.message?.let(::failure) ?: PluginActionResult.Success
        }
        val state = step.state
        if (state.maxTile >= TwentyFortyEightEngine.RACE_TARGET_TILE) {
            PlayFunLan.finalizeMatch(
                storage = storage,
                session = session,
                envelope = state,
                result = HistoryResult.WIN,
                reason = PlayFunLan.REASON_TARGET,
                nowMillis = now,
                notifyOpponent = true,
            )
            return okRefresh(
                SOURCE_PLAY,
                SOURCE_LOBBY,
                message = "成功合出 ${TwentyFortyEightEngine.RACE_TARGET_TILE}，获胜！",
            )
        }
        if (state.finished) {
            PlayFunLan.finalizeMatch(
                storage = storage,
                session = session,
                envelope = state,
                result = HistoryResult.LOSE,
                reason = PlayFunLan.REASON_BLOCKED,
                nowMillis = now,
                notifyOpponent = true,
            )
            return okRefresh(SOURCE_PLAY, SOURCE_LOBBY, message = "棋盘无法继续移动，本局结束")
        }
        PlayFunStore.saveActive(storage, PlayFunStore.LAN_GAME_ID, state)
        PlayFunLan.sendProgress(session, state, finished = false, reason = "")
        if (session.startedAt > 0L &&
            now - session.startedAt >= TwentyFortyEightEngine.RACE_TIME_LIMIT_MS
        ) {
            PlayFunLan.maybeTimeout(storage, session, state, now)
            return okRefresh(SOURCE_PLAY, SOURCE_LOBBY, message = "时间到，本局结束")
        }
        return okRefresh(SOURCE_PLAY)
    }

    /** 棋盘游戏点选：选中/走子/落子；支持单人（人机）与回合制联机（走子同步给对手）。 */
    private fun playTap(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val ctx = resolvePlay(storage, params) ?: return failure("没有进行中的对局")
        if (ctx.state.finished) return failure("对局已结束")
        val engine = GameCatalog.engine(ctx.gameId) ?: return failure("玩法引擎不可用")
        if (engine.lanSyncMode != LanSyncMode.TURN_BASED) return PluginActionResult.Success
        val now = now()
        return if (ctx.mode != GameMode.LAN_2P) {
            singleTap(storage, ctx, engine, params, now)
        } else {
            lanTap(storage, ctx, engine, params, now)
        }
    }

    private fun singleTap(
        storage: PluginStorage,
        ctx: PlayContext,
        engine: PlayFunGameEngine,
        params: Map<String, String>,
        now: Long,
    ): PluginActionResult {
        val step = engine.handleTap(ctx.state, params, now)
        if (!step.changed) {
            return step.message?.let(::failure) ?: PluginActionResult.Success
        }
        val key = engine.singleActiveKey(step.state.boardSize)
        PlayFunStore.saveActive(storage, key, step.state)
        if (step.state.finished) {
            val draft = engine.summarizeForHistory(step.state, "")
            PlayFunStore.addHistory(
                storage = storage,
                draft = draft,
                playedAt = now,
                result = step.state.result ?: HistoryResult.FINISHED,
                durationSec = (step.state.elapsedMs / 1000L).toInt(),
                note = draft.note,
            )
            return okRefresh(*playRefreshSources(ctx.gameId), message = step.message)
        }
        return okRefresh(*playRefreshSources(ctx.gameId), message = step.message)
    }

    private fun lanTap(
        storage: PluginStorage,
        ctx: PlayContext,
        engine: PlayFunGameEngine,
        params: Map<String, String>,
        now: Long,
    ): PluginActionResult {
        val session = ctx.session ?: return failure("未找到联机房间")
        if (session.phase != PlayFunLan.PHASE_PLAYING || session.matchFinished) {
            return failure("对局已结束")
        }
        val beforeSteps = ctx.state.steps
        val step = engine.handleTap(ctx.state, params, now)
        if (!step.changed) {
            return step.message?.let(::failure) ?: PluginActionResult.Success
        }
        PlayFunStore.saveActive(storage, PlayFunStore.LAN_GAME_ID, step.state)
        val moved = step.state.steps > beforeSteps
        val token = if (moved) engine.lastMoveToken(step.state) else null
        if (step.state.finished) {
            PlayFunLan.finalizeTurnBasedMatch(
                storage = storage,
                session = session,
                state = step.state,
                result = step.state.result ?: HistoryResult.FINISHED,
                reason = PlayFunLan.REASON_MOVE,
                nowMillis = now,
            )
            if (token != null) {
                PlayFunLan.sendMessage(
                    session,
                    PlayFunLan.PeerMessage(
                        type = PlayFunLan.MSG_MOVE,
                        gameId = session.gameId,
                        move = token,
                    ),
                )
            }
            return okRefresh(*playRefreshSources(ctx.gameId), SOURCE_LOBBY, message = step.message)
        }
        if (token != null) {
            PlayFunLan.sendMessage(
                session,
                PlayFunLan.PeerMessage(
                    type = PlayFunLan.MSG_MOVE,
                    gameId = session.gameId,
                    move = token,
                ),
            )
        }
        return okRefresh(*playRefreshSources(ctx.gameId), message = step.message)
    }

    /** 蜘蛛纸牌 / 《涂黑档案》软木证据墙：拖拽落位。 */
    private fun playDrop(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val ctx = resolvePlay(storage, params) ?: return failure("没有进行中的对局")
        if (ctx.state.finished) return failure("对局已结束")
        val engine = GameCatalog.engine(ctx.gameId) ?: return failure("玩法引擎不可用")
        val now = now()
        val dropAction = if (ctx.gameId == GameCatalog.ID_REDACTED) {
            RedactedGameEngine.ACTION_DROP
        } else {
            SpiderSolitaireEngine.ACTION_DROP
        }
        val step = engine.handleAction(ctx.state, dropAction, params, now)
        if (!step.changed) {
            return step.message?.let(::failure) ?: PluginActionResult.Success
        }
        val saveKey = if (ctx.mode == GameMode.LAN_2P) {
            PlayFunStore.LAN_GAME_ID
        } else {
            engine.singleActiveKey(step.state.boardSize)
        }
        PlayFunStore.saveActive(storage, saveKey, step.state)
        if (step.state.finished) {
            val draft = engine.summarizeForHistory(step.state, "")
            PlayFunStore.addHistory(
                storage = storage,
                draft = draft,
                playedAt = now,
                result = step.state.result ?: HistoryResult.WIN,
                durationSec = (step.state.elapsedMs / 1000L).toInt(),
                note = draft.note,
            )
            return okRefresh(*playRefreshSources(ctx.gameId), message = step.message)
        }
        return okRefresh(*playRefreshSources(ctx.gameId), message = step.message)
    }

    /** 扫雷：切换翻开 / 插旗模式。 */
    private fun playToggleFlag(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val ctx = resolvePlay(storage, context.request.params) ?: return failure("没有进行中的对局")
        val engine = GameCatalog.engine(ctx.gameId) ?: return failure("玩法引擎不可用")
        val step = engine.handleAction(ctx.state, MinesweeperEngine.ACTION_TOGGLE_FLAG, emptyMap(), now())
        if (!step.changed) return step.message?.let(::failure) ?: PluginActionResult.Success
        PlayFunStore.saveActive(storage, engine.singleActiveKey(step.state.boardSize), step.state)
        return okRefresh(SOURCE_PLAY, message = step.message)
    }

    /** 蜘蛛纸牌：从发牌堆给 8 列各发一张明牌。 */
    private fun playDeal(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val ctx = resolvePlay(storage, context.request.params) ?: return failure("没有进行中的对局")
        val engine = GameCatalog.engine(ctx.gameId) ?: return failure("玩法引擎不可用")
        val now = now()
        val step = engine.handleAction(ctx.state, SpiderSolitaireEngine.ACTION_DEAL, emptyMap(), now)
        if (!step.changed) return step.message?.let(::failure) ?: PluginActionResult.Success
        PlayFunStore.saveActive(storage, engine.singleActiveKey(step.state.boardSize), step.state)
        if (step.state.finished) {
            val draft = engine.summarizeForHistory(step.state, "")
            PlayFunStore.addHistory(
                storage = storage,
                draft = draft,
                playedAt = now,
                result = step.state.result ?: HistoryResult.WIN,
                durationSec = (step.state.elapsedMs / 1000L).toInt(),
                note = draft.note,
            )
        }
        return okRefresh(SOURCE_PLAY, message = step.message)
    }

    private fun playUndo(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val ctx = resolvePlay(storage, context.request.params) ?: return failure("没有进行中的对局")
        if (ctx.mode == GameMode.LAN_2P) return failure("联机模式不支持撤销")
        val engine = GameCatalog.engine(ctx.gameId) ?: return failure("玩法引擎不可用")
        val step = engine.handleAction(ctx.state, PLAYFUN_ACTION_UNDO, emptyMap(), now())
        if (!step.changed) return failure(step.message ?: "没有可撤销的操作")
        PlayFunStore.saveActive(storage, engine.singleActiveKey(step.state.boardSize), step.state)
        return okRefresh(SOURCE_PLAY)
    }

    private fun playRestart(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val ctx = resolvePlay(storage, context.request.params) ?: return failure("没有进行中的对局")
        if (ctx.mode == GameMode.LAN_2P) return failure("联机模式请结束本局后重新创建房间")
        val engine = GameCatalog.engine(ctx.gameId) ?: return failure("玩法引擎不可用")
        val side = engine.sanitizeBoardSize(ctx.state.boardSize)
        val state = engine.startNew(
            PlayFunRuntime.seedGenerator(),
            now(),
            playFunOptions(ctx.mode, side, localSide = 0),
        )
        PlayFunStore.saveActive(storage, engine.singleActiveKey(side), state)
        return okRefresh(*playRefreshSources(ctx.gameId), message = "已重新开始（${engine.boardLabel(side)}）")
    }

    /** 高频实时联机帧发送：不读不写存储，直接透传到局域网 WebSocket，返回 Success 且不触发本地重绘。 */
    private fun playRtSend(context: PluginActionContext): PluginActionResult {
        val params = context.request.params
        val gameId = params["gameId"].orEmpty().trim()
        val frame = params["frame"].orEmpty()
        if (frame.isNotBlank()) {
            PlayFunLan.sendRealtimeFrame(gameId, frame)
        }
        return PluginActionResult.Success
    }

    /** 实时 Canvas 类游戏（如桌上冰球）对局结束后上报结算并写入历史记录。 */
    private fun playFinishLocal(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val gameId = GameCatalog.normalizeId(params["gameId"].orEmpty()).ifBlank { resolveGameId(storage, params) }
        val definition = GameCatalog.find(gameId) ?: return failure("未知游戏：$gameId")
        val engine = GameCatalog.engine(gameId) ?: return failure("玩法引擎不可用")
        val mode = when (params["mode"].orEmpty()) {
            "local", "local_2p", GameMode.LOCAL_2P.name -> GameMode.LOCAL_2P
            else -> GameMode.SINGLE
        }
        val result = when (params["result"].orEmpty().uppercase()) {
            "WIN" -> HistoryResult.WIN
            "LOSE" -> HistoryResult.LOSE
            else -> HistoryResult.FINISHED
        }
        val score = params["score"]?.toIntOrNull() ?: 0
        val opponentScore = params["opponentScore"]?.toIntOrNull()
        val steps = params["steps"]?.toIntOrNull() ?: 0
        val durationSec = params["durationSec"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val note = params["note"].orEmpty()
        val boardSize = params["boardSize"]?.toIntOrNull() ?: engine.sanitizeBoardSize(0)
        val draft = HistoryDraft(
            gameId = definition.id,
            mode = mode,
            category = definition.category,
            result = result,
            score = score,
            maxTile = opponentScore ?: 0,
            steps = steps,
            durationSec = durationSec,
            note = note,
            boardSize = boardSize,
            statsKey = engine.detailStatsKey(boardSize),
        )
        PlayFunStore.addHistory(
            storage = storage,
            draft = draft,
            playedAt = now(),
            result = result,
            opponentName = if (mode == GameMode.LOCAL_2P) "同屏对手" else "AI",
            opponentScore = opponentScore,
            durationSec = durationSec,
            note = note,
        )
        return okRefresh(SOURCE_PLAY, SOURCE_HISTORY)
    }

    /** 桌上冰球：在舞台内切换同屏双人/单人 AI、赛制分数与 AI 难度。 */
    private fun airHockeyConfig(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val engine = GameCatalog.engine(GameCatalog.ID_AIRHOCKEY) ?: return failure("玩法引擎不可用")
        val key = engine.singleActiveKey(0)
        val current = PlayFunStore.loadActive(storage, key) ?: engine.startNew(
            PlayFunRuntime.seedGenerator(),
            now(),
            playFunOptions(GameMode.LOCAL_2P, AirHockeyEngine.DEFAULT_TARGET_SCORE, 0),
        )
        val step = engine.handleAction(current, AirHockeyEngine.ACTION_CONFIG, params, now())
        if (!step.changed) return PluginActionResult.Success
        PlayFunStore.saveActive(storage, key, step.state)
        return okRefresh(SOURCE_PLAY)
    }

    /** 《涂黑档案》：单人模式下切换案件卷宗并开始新侦查。 */
    /** 《涂黑档案》：单人模式下切换案件卷宗并开始新侦查（支持从档案馆封面拆封直接进入证据墙）。 */
    private fun redactedSelectCase(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val caseId = params["caseId"].orEmpty().ifBlank { params["redacted_case"].orEmpty() }.trim()
        val navigateToPlay = params["navigateToPlay"] == "true"
        val engine = GameCatalog.engine(GameCatalog.ID_REDACTED) ?: return failure("玩法引擎不可用")
        val ctx = resolvePlay(storage, params)
        if (ctx != null && ctx.mode == GameMode.LAN_2P) {
            return failure("双人合作期间不可中途切换案卷")
        }
        val selected = RedactedCaseLibrary.find(caseId)
        val now = now()
        val fresh = engine.startNew(
            seed = now,
            nowMillis = now,
            options = mapOf(
                PLAYFUN_OPTION_MODE to GameMode.SINGLE.name,
                "caseId" to selected.id,
            ),
        )
        PlayFunStore.saveActive(storage, engine.singleActiveKey(fresh.boardSize), fresh)
        rememberGame(storage, GameCatalog.ID_REDACTED)
        return if (navigateToPlay) {
            PluginActionResult.Navigate(
                pageId = "redacted_play",
                params = mapOf("gameId" to GameCatalog.ID_REDACTED),
            )
        } else {
            okRefresh(
                *playRefreshSources(GameCatalog.ID_REDACTED),
                message = "已拆封 ${selected.code}《${selected.title}》",
            )
        }
    }

    /** 机密档案馆：展示 4 份牛皮纸机密档案袋封面，点击拆封进入软木证据墙。 */
    private fun loadRedactedCases(context: PluginPageDataContext): PluginDataResult {
        val storage = storageOrNull(context) ?: return storageError()
        val ctx = resolvePlay(storage, context.request.params + mapOf("gameId" to GameCatalog.ID_REDACTED))
        val engine = GameCatalog.engine(GameCatalog.ID_REDACTED) as? RedactedGameEngine
        val activeCaseId = if (ctx != null && engine != null) engine.decodeBoard(ctx.state).caseId else null
        val solvedNotes = PlayFunStore.loadHistory(storage)
            .filter { GameCatalog.normalizeId(it.gameId) == GameCatalog.ID_REDACTED && it.result == HistoryResult.WIN }
            .map { it.note }

        val items = RedactedCaseLibrary.cases.map { c ->
            val solved = solvedNotes.any { it.contains(c.code) || it.contains(c.title) }
            val isActive = c.id == activeCaseId
            PluginDataItem(
                id = c.id,
                title = "${c.code} · ${c.title}",
                subtitle = c.subtitle,
                coverAsset = c.coverAsset,
                badge = when {
                    isActive -> "正在侦查"
                    solved -> "已结案"
                    else -> "绝密待查"
                },
                tone = when {
                    isActive -> PluginDataTone.NEGATIVE
                    solved -> PluginDataTone.POSITIVE
                    else -> PluginDataTone.NEUTRAL
                },
                footer = "${c.suspects.size} 名嫌疑人 · ${c.clues.size} 份涂黑笔录 · 点击拆封",
                titleMaxLines = 2,
                subtitleMaxLines = 2,
                clickAction = PluginAction.Host(
                    actionId = ACTION_REDACTED_CASE,
                    params = mapOf(
                        "gameId" to GameCatalog.ID_REDACTED,
                        "caseId" to c.id,
                        "navigateToPlay" to "true",
                    ),
                ),
            )
        }
        return PluginDataResult(items = items)
    }

    /** 3D 机密卷宗翻页阅读器数据源。 */
    private fun loadRedactedDossier(context: PluginPageDataContext): PluginDataResult {
        val storage = storageOrNull(context) ?: return storageError()
        val ctx = resolvePlay(storage, context.request.params + mapOf("gameId" to GameCatalog.ID_REDACTED))
            ?: return PluginDataResult(emptyTitle = "暂无卷宗", emptyMessage = "请先从档案馆拆封一宗案件。")
        val engine = GameCatalog.engine(GameCatalog.ID_REDACTED) as? RedactedGameEngine
            ?: return PluginDataResult(emptyTitle = "引擎不可用", isError = true)
        return PluginDataResult(book = engine.buildDossierBook(ctx.state))
    }

    /** 离线沙箱 WebStage 一站式结构化快照数据源（符合宿主所有字段长度校验）。 */
    private fun loadRedactedSnapshot(context: PluginPageDataContext): PluginDataResult {
        val storage = storageOrNull(context) ?: return storageError()
        val ctx = resolvePlay(storage, context.request.params + mapOf("gameId" to GameCatalog.ID_REDACTED))
            ?: return PluginDataResult(emptyTitle = "暂无卷宗", emptyMessage = "请从大厅进入《涂黑档案》。")
        val engine = GameCatalog.engine(GameCatalog.ID_REDACTED) as? RedactedGameEngine
            ?: return PluginDataResult(emptyTitle = "引擎不可用", isError = true)
        val board = engine.decodeBoard(ctx.state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        val revealedSet = board.revealedIds.toSet()
        val provenSet = board.provenContradictionIds.toSet()
        val implicatedIds = engine.provenContradictions(caseData, provenSet)
            .map { it.implicatesSuspectId }
            .toSet()
        val solvedNotes = PlayFunStore.loadHistory(storage)
            .filter { GameCatalog.normalizeId(it.gameId) == GameCatalog.ID_REDACTED && it.result == HistoryResult.WIN }
            .map { it.note }

        val items = ArrayList<PluginDataItem>()
        RedactedCaseLibrary.cases.forEach { c ->
            val solved = solvedNotes.any { it.contains(c.code) || it.contains(c.title) }
            items += PluginDataItem(
                id = "case:${c.id}",
                title = "${c.code} · ${c.title}",
                subtitle = c.subtitle,
                coverAsset = c.coverAsset,
                badge = when {
                    c.id == caseData.id -> "正在侦查"
                    solved -> "已结案"
                    else -> "绝密待查"
                },
                footer = "${c.suspects.size} 名嫌疑人 · ${c.clues.size} 份笔录",
            )
        }
        caseData.timeline.forEachIndexed { idx, line ->
            items += PluginDataItem(id = "timeline:$idx", title = line)
        }
        caseData.suspects.forEach { s ->
            val badge = when {
                ctx.state.finished && s.id == caseData.culpritId -> "本案真凶"
                ctx.state.finished && s.id == board.accusedSuspectId -> "已指认"
                s.id in implicatedIds -> "谎言击穿"
                else -> "嫌疑人"
            }
            items += PluginDataItem(
                id = "suspect:${s.id}",
                title = s.name,
                subtitle = s.alibiSummary,
                footer = s.role,
                badge = badge,
                leadingArtAsset = s.portraitAsset,
            )
        }
        caseData.clues.forEach { clue ->
            val revealed = clue.id in revealedSet || ctx.state.finished
            val viewable = engine.canViewClueContent(ctx.state, board, clue)
            val faxShared = clue.id in board.sharedClueIds
            val canReveal = !ctx.state.finished && !revealed &&
                (ctx.mode == GameMode.SINGLE || clue.ownerSide == ctx.state.localSide)
            val ownerLabel = if (clue.ownerSide == 0) "探员 A" else "探员 B"
            val status = when {
                viewable -> "revealed"
                revealed -> "partner_revealed"
                canReveal -> "sealed"
                else -> "locked"
            }
            items += PluginDataItem(
                id = "clue:${clue.id}",
                title = "${clue.code}|${clue.source}|${clue.ownerSide}|${if (faxShared) "1" else "0"}",
                subtitle = when {
                    viewable -> clue.text
                    revealed -> "【双盲加密】$ownerLabel 已拆封检视，请口头比对细节，或由搭档加密传真共享。"
                    else -> clue.redactedHint
                },
                badge = status,
                leadingText = if (clue.isEvidence) "evidence" else "testimony",
                footer = when {
                    viewable && faxShared -> "📠 已加密传真共享"
                    viewable -> board.filedBy[clue.id]?.let { "由 $it 拆封" } ?: "公开档案"
                    revealed -> "🔒 $ownerLabel 已阅 · 口头核对"
                    canReveal -> "轻触拆封黑条"
                    else -> "仅限 $ownerLabel 拆封"
                },
            )
        }
        caseData.methodOptions.forEach { opt ->
            items += PluginDataItem(
                id = "method:${opt.id}",
                title = opt.label,
            )
        }
        caseData.motiveOptions.forEach { opt ->
            items += PluginDataItem(
                id = "motive:${opt.id}",
                title = opt.label,
            )
        }
        caseData.contradictions.forEach { c ->
            val proven = c.id in provenSet
            if (proven || ctx.state.finished) {
                items += PluginDataItem(
                    id = "conflict:${c.id}",
                    title = c.title,
                    subtitle = c.explanation,
                    footer = c.confrontationLine,
                    badge = if (proven) "proven" else "missed",
                    leadingText = "${c.clueA}|${c.clueB}|${c.implicatesSuspectId}",
                )
            }
        }

        return PluginDataResult(
            items = items,
            motionBoard = engine.renderBoard(ctx.state, ""),
            fieldValues = mapOf(
                "caseId" to caseData.id,
                "caseCode" to caseData.code,
                "caseTitle" to caseData.title,
                "caseSubtitle" to caseData.subtitle,
                "briefing" to caseData.briefing,
                "mode" to ctx.mode.name,
                "localSide" to ctx.state.localSide.toString(),
                "credits" to board.credits.toString(),
                "score" to ctx.state.score.toString(),
                "finished" to ctx.state.finished.toString(),
                "result" to (ctx.state.result?.name ?: ""),
                "grade" to engine.detectiveGrade(ctx.state, board),
                "culpritId" to if (ctx.state.finished) caseData.culpritId else "",
                "accusedSuspectId" to (board.accusedSuspectId ?: ""),
                "accusedMethodId" to (board.accusedMethodId ?: ""),
                "accusedMotiveId" to (board.accusedMotiveId ?: ""),
                "correctMethodId" to if (ctx.state.finished) caseData.correctMethodId else "",
                "correctMotiveId" to if (ctx.state.finished) caseData.correctMotiveId else "",
                "selectedClueId" to (board.selectedClueId ?: ""),
                "pingedClueId" to (board.pingedClueId ?: ""),
                "pingedBySide" to (board.pingedBySide?.toString() ?: ""),
                "faxUsed" to board.sharedClueIds.size.toString(),
                "faxLimit" to RedactedBoardState.MAX_FAX_SHARES.toString(),
                "sharedClueIds" to board.sharedClueIds.joinToString(","),
                "lastConfrontation" to board.lastConfrontation,
                "truthSummary" to if (ctx.state.finished) caseData.truthSummary else "",
                "revealedCount" to board.revealedIds.size.toString(),
                "totalClues" to caseData.clues.size.toString(),
                "provenCount" to board.provenContradictionIds.size.toString(),
                "totalConflicts" to caseData.contradictions.size.toString(),
            ),
        )
    }

    private fun loadRedactedBrief(context: PluginPageDataContext): PluginDataResult {
        val storage = storageOrNull(context) ?: return storageError()
        val ctx = resolvePlay(storage, context.request.params + mapOf("gameId" to GameCatalog.ID_REDACTED))
            ?: return PluginDataResult(emptyTitle = "暂无卷宗", emptyMessage = "请从大厅进入《涂黑档案》。")
        val engine = GameCatalog.engine(GameCatalog.ID_REDACTED) as? RedactedGameEngine
            ?: return PluginDataResult(emptyTitle = "引擎不可用", isError = true)
        val board = engine.decodeBoard(ctx.state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        val provenList = engine.provenContradictions(caseData, board.provenContradictionIds.toSet())
        val items = ArrayList<PluginDataItem>()

        if (ctx.state.finished) {
            val won = ctx.state.result == HistoryResult.WIN
            val grade = engine.detectiveGrade(ctx.state, board)
            val accusedName = caseData.suspects.firstOrNull { it.id == board.accusedSuspectId }?.name.orEmpty()
            items += PluginDataItem(
                id = "verdict-${caseData.id}",
                title = if (won) "结案通报：$grade（${ctx.state.score} 分）" else "结案通报：指认失误（指认了 $accusedName）",
                subtitle = caseData.truthSummary,
                leadingArtAsset = RedactedCaseLibrary.ART_STAMP_CLOSED,
                badge = if (won) "CASE CLOSED" else "结案复盘",
                tone = if (won) PluginDataTone.POSITIVE else PluginDataTone.NEGATIVE,
                footer = "可点击上方「翻阅 3D 机密卷宗」查看完整结案档案",
                titleMaxLines = 2,
                subtitleMaxLines = 8,
                roomy = true,
            )
        }

        // 若证据墙上当前锁定了一条线索，优先在案台展示其完整笔录全文！
        val selectedClue = board.selectedClueId?.let { id -> caseData.clues.firstOrNull { it.id == id } }
        if (selectedClue != null && (selectedClue.id in board.revealedIds || ctx.state.finished)) {
            val filer = board.filedBy[selectedClue.id]
            items += PluginDataItem(
                id = "inspect-${selectedClue.id}",
                title = "📌 正在查阅：${selectedClue.code} · ${selectedClue.source}",
                subtitle = selectedClue.text,
                leadingArtAsset = RedactedCaseLibrary.ART_STAMP_SECRET,
                badge = if (selectedClue.isEvidence) "物证全文" else "口供全文",
                footer = buildString {
                    if (filer != null) append("由「$filer」拆封归档") else append("已公开档案")
                    if (!ctx.state.finished) append(" · 再点软木墙另一张已拆封档案即可拉红线举证")
                },
                tone = PluginDataTone.NEUTRAL,
                titleMaxLines = 2,
                subtitleMaxLines = 8,
                roomy = true,
            )
        }

        if (board.lastConfrontation.isNotBlank() && !ctx.state.finished) {
            val isHit = board.lastConfrontation.startsWith("⚡")
            items += PluginDataItem(
                id = "confront-${board.revision}",
                title = if (isHit) "当庭质证 · 谎言击穿" else "举证记录",
                subtitle = board.lastConfrontation,
                leadingArtAsset = if (isHit) RedactedCaseLibrary.ART_STAMP_BUSTED else RedactedCaseLibrary.ART_STAMP_SECRET,
                badge = if (isHit) "红线成立" else "需再核查",
                tone = if (isHit) PluginDataTone.NEGATIVE else PluginDataTone.NEUTRAL,
                titleMaxLines = 2,
                subtitleMaxLines = 6,
                roomy = true,
            )
        }

        items += PluginDataItem(
            id = "brief-${caseData.id}",
            title = "${caseData.code}《${caseData.title}》",
            subtitle = caseData.briefing,
            leadingArtAsset = caseData.coverAsset,
            badge = caseData.subtitle,
            footer = if (ctx.mode == GameMode.LAN_2P) {
                val myTag = if (ctx.state.localSide == 0) "探员 A（A 系列）" else "探员 B（B 系列）"
                "双人非对称合作 · 你是 $myTag · 点击顶部「3D 卷宗」可看时间线"
            } else {
                "拆封黑条 → 软木墙点选两张冲突档案拉红线举证 → 指认真凶"
            },
            titleMaxLines = 2,
            subtitleMaxLines = 6,
            roomy = true,
        )

        provenList.forEach { conflict ->
            val targetName = caseData.suspects.firstOrNull { it.id == conflict.implicatesSuspectId }?.name.orEmpty()
            items += PluginDataItem(
                id = "conflict-${conflict.id}",
                title = "⚡ 已击破谎言：${conflict.title}",
                subtitle = conflict.explanation,
                leadingArtAsset = RedactedCaseLibrary.ART_STAMP_BUSTED,
                badge = if (targetName.isNotBlank()) "直指 $targetName" else "红线成立",
                tone = PluginDataTone.NEGATIVE,
                titleMaxLines = 2,
                subtitleMaxLines = 5,
                roomy = true,
            )
        }

        return PluginDataResult(
            items = items,
            metrics = engine.renderMetrics(ctx.state, ""),
            fieldValues = mapOf("redacted_case" to caseData.id),
        )
    }

    private fun loadRedactedClues(context: PluginPageDataContext): PluginDataResult {
        val storage = storageOrNull(context) ?: return storageError()
        val ctx = resolvePlay(storage, context.request.params + mapOf("gameId" to GameCatalog.ID_REDACTED))
            ?: return PluginDataResult(emptyTitle = "暂无档案", emptyMessage = "请先开启一宗案件。")
        val engine = GameCatalog.engine(GameCatalog.ID_REDACTED) as? RedactedGameEngine
            ?: return PluginDataResult(emptyTitle = "引擎不可用", isError = true)
        val board = engine.decodeBoard(ctx.state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        val revealedSet = board.revealedIds.toSet()
        val bustedClueIds = engine.provenContradictions(caseData, board.provenContradictionIds.toSet())
            .flatMap { listOf(it.clueA, it.clueB) }
            .toSet()

        val items = caseData.clues.map { clue ->
            val revealed = clue.id in revealedSet || ctx.state.finished
            val viewable = engine.canViewClueContent(ctx.state, board, clue)
            val isBusted = clue.id in bustedClueIds
            val isSelected = !ctx.state.finished && board.selectedClueId == clue.id
            val canReveal = !ctx.state.finished && !revealed &&
                (ctx.mode == GameMode.SINGLE || clue.ownerSide == ctx.state.localSide)
            val ownerLabel = if (clue.ownerSide == 0) "探员 A" else "探员 B"
            if (revealed) {
                val filer = board.filedBy[clue.id]
                PluginDataItem(
                    id = clue.id,
                    title = "${clue.code} · ${clue.source}",
                    subtitle = if (viewable) {
                        clue.text
                    } else {
                        "【双盲加密】$ownerLabel 已拆封检视，请通过口头比对细节，或由搭档加密传真共享。"
                    },
                    leadingArtAsset = if (isBusted) RedactedCaseLibrary.ART_STAMP_BUSTED else RedactedCaseLibrary.ART_STAMP_SECRET,
                    badge = when {
                        isSelected -> "已锁定"
                        isBusted -> "红线击破"
                        !viewable -> "搭档已阅"
                        else -> "已拆封"
                    },
                    footer = buildString {
                        if (!viewable) {
                            append("🔒 双盲隔离 · 可点击参与跨探员红线举证")
                        } else {
                            if (filer != null) append("由「$filer」拆封归档") else append("结案公开档案")
                            if (!ctx.state.finished) append(" · 点击可参与红线举证")
                        }
                    },
                    tone = if (isBusted) PluginDataTone.NEGATIVE else PluginDataTone.NEUTRAL,
                    titleMaxLines = 2,
                    subtitleMaxLines = 6,
                    roomy = true,
                    clickAction = if (!ctx.state.finished) {
                        PluginAction.Host(
                            actionId = ACTION_PLAY_TAP,
                            params = mapOf("gameId" to GameCatalog.ID_REDACTED, "clueId" to clue.id),
                        )
                    } else {
                        null
                    },
                )
            } else if (canReveal) {
                PluginDataItem(
                    id = clue.id,
                    title = "${clue.code} · ████████████",
                    subtitle = "【机密涂黑】${clue.redactedHint}（点此拆封归档上墙）",
                    leadingArtAsset = RedactedCaseLibrary.ART_CARD_SEALED,
                    badge = "待拆封",
                    footer = if (ctx.mode == GameMode.LAN_2P) "你的专属权限（$ownerLabel）" else "点击拆封黑条",
                    titleMaxLines = 2,
                    subtitleMaxLines = 3,
                    roomy = true,
                    clickAction = PluginAction.Host(
                        actionId = ACTION_PLAY_TAP,
                        params = mapOf("gameId" to GameCatalog.ID_REDACTED, "clueId" to clue.id),
                    ),
                )
            } else {
                PluginDataItem(
                    id = clue.id,
                    title = "${clue.code} · ████████████",
                    subtitle = "【权限锁定】仅限 $ownerLabel 拆封，等待搭档归档同步",
                    leadingArtAsset = RedactedCaseLibrary.ART_CARD_SEALED,
                    badge = "搭档权限",
                    footer = clue.redactedHint,
                    completed = true,
                    titleMaxLines = 2,
                    subtitleMaxLines = 3,
                    roomy = true,
                )
            }
        }
        return PluginDataResult(items = items)
    }

    private fun loadRedactedSuspects(context: PluginPageDataContext): PluginDataResult {
        val storage = storageOrNull(context) ?: return storageError()
        val ctx = resolvePlay(storage, context.request.params + mapOf("gameId" to GameCatalog.ID_REDACTED))
            ?: return PluginDataResult(emptyTitle = "暂无嫌疑人")
        val engine = GameCatalog.engine(GameCatalog.ID_REDACTED) as? RedactedGameEngine
            ?: return PluginDataResult(emptyTitle = "引擎不可用", isError = true)
        val board = engine.decodeBoard(ctx.state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        val implicatedIds = engine.provenContradictions(caseData, board.provenContradictionIds.toSet())
            .map { it.implicatesSuspectId }
            .toSet()

        val items = caseData.suspects.map { suspect ->
            val isCulprit = ctx.state.finished && suspect.id == caseData.culpritId
            val isAccused = ctx.state.finished && suspect.id == board.accusedSuspectId
            val suspected = !ctx.state.finished && suspect.id in implicatedIds
            val accuseAction = if (!ctx.state.finished) {
                PluginAction.Host(
                    actionId = ACTION_PLAY_TAP,
                    params = mapOf("gameId" to GameCatalog.ID_REDACTED, "suspectId" to suspect.id),
                    confirm = PluginConfirmDialog(
                        title = "发起结案指控：${suspect.name}",
                        message = "已击破 ${board.provenContradictionIds.size}/${caseData.contradictions.size} 处逻辑矛盾。确定将「${suspect.name}（${suspect.role}）」指认为本案真凶并立即结案吗？",
                        confirmLabel = "当庭指认",
                        cancelLabel = "继续调查",
                    ),
                )
            } else {
                null
            }
            PluginDataItem(
                id = suspect.id,
                title = "${suspect.name} · ${suspect.role}",
                subtitle = suspect.alibiSummary,
                leadingArtAsset = suspect.portraitAsset,
                badge = when {
                    isCulprit -> "本案真凶"
                    isAccused -> "已指认"
                    suspected -> "谎言击穿"
                    else -> "嫌疑人"
                },
                tone = when {
                    isCulprit || suspected -> PluginDataTone.NEGATIVE
                    else -> PluginDataTone.NEUTRAL
                },
                footer = if (!ctx.state.finished) "点击档案照发起最终指认" else "",
                titleMaxLines = 2,
                subtitleMaxLines = 3,
                clickAction = accuseAction,
            )
        }
        return PluginDataResult(items = items)
    }

    /**
     * 对局设置页的「结束本局」：设置页不带对局参数，只能按当前真实上下文判断——
     * 联机对局进行中 / 联机房间已结束待关闭时优先结束联机会话；否则结束当前规格的单人存档。
     */
    private fun playOptionsEnd(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val session = PlayFunStore.loadLanSession(storage)
        if (session != null && session.phase != PlayFunLan.PHASE_LOBBY) {
            endLanSession(storage, session, now())
            return Navigate("hub")
        }
        return playEnd(context)
    }

    private fun playEnd(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val now = now()
        // 对局设置页（顶栏 ⚙️）不带对局参数：联机对局进行中时优先结束联机会话，
        // 避免误把同规格的单人存档结束掉。
        val params = context.request.params
        val lanSession = PlayFunStore.loadLanSession(storage)
        if (params["mode"] != "single" && lanSession?.phase == PlayFunLan.PHASE_PLAYING) {
            endLanSession(storage, lanSession, now)
            return Navigate("hub")
        }
        val ctx = resolvePlay(storage, params) ?: return Navigate("hub")
        if (ctx.mode == GameMode.LAN_2P) {
            ctx.session?.let { endLanSession(storage, it, now) }
            return Navigate("hub")
        }
        val engine = GameCatalog.engine(ctx.gameId)
        val key = engine?.singleActiveKey(ctx.state.boardSize)
            ?: PlayFunStore.singleActiveKey(ctx.state.boardSize)
        if (!ctx.state.finished) {
            val finished = ctx.state.copy(
                finished = true,
                result = HistoryResult.FINISHED,
                elapsedMs = accumulateElapsedMs(ctx.state, now),
                lastActiveAt = now,
            )
            if (engine != null) {
                val draft = engine.summarizeForHistory(finished, "")
                PlayFunStore.addHistory(
                    storage = storage,
                    draft = draft,
                    playedAt = now,
                    result = HistoryResult.FINISHED,
                    durationSec = (finished.elapsedMs / 1000L).toInt(),
                    note = "主动结束",
                )
            }
        }
        PlayFunStore.deleteActive(storage, key)
        return Navigate("hub")
    }

    private fun loadPlay(context: PluginPageDataContext): PluginDataResult {
        val storage = storageOrNull(context) ?: return storageError()
        val params = context.request.params
        val ctx = resolvePlay(storage, params)
            ?: return PluginDataResult(
                emptyTitle = "暂无对局",
                emptyMessage = "请从游戏详情或联机房间开始一局。",
            )
        val engine = GameCatalog.engine(ctx.gameId)
            ?: return PluginDataResult(
                emptyTitle = "玩法不可用",
                emptyMessage = "未知游戏：${ctx.gameId}",
                isError = true,
            )
        var state = ctx.state
        var session = ctx.session
        val race = engine.lanSyncMode == LanSyncMode.RACE
        if (ctx.mode == GameMode.LAN_2P && session != null && race) {
            val (updatedSession, updatedState) = PlayFunLan.maybeTimeout(storage, session, state, now())
            session = updatedSession
            state = updatedState
        }
        val settings = PlayFunStore.loadSettings(storage)
        val rawBoard = engine.renderBoard(state, "")
        val board = rawBoard.copy(
            defaultMotion = if (settings.springMotion) PluginMotionStyle.SPRING else PluginMotionStyle.SLIDE,
            items = if (settings.mergePulse) {
                rawBoard.items
            } else {
                rawBoard.items.map { item -> item.copy(merged = false) }
            },
        )
        val metrics = ArrayList<PluginMetric>()
        if (ctx.mode == GameMode.LAN_2P && session != null && race) {
            // 2048 双人对局一行指标：我方 | 对手 | 倒计时（结束后替换为结果）。
            val opponentText = when {
                session.opponentScore > 0 || session.opponentMaxTile > 0 -> buildString {
                    append(formatScore(session.opponentScore))
                    if (session.opponentMaxTile > 0) append(" · 最大 ${session.opponentMaxTile}")
                }

                session.connected -> "已连接"
                else -> "等待"
            }
            metrics.add(PluginMetric(label = "我方", value = formatScore(state.score), tone = PluginDataTone.POSITIVE))
            metrics.add(PluginMetric(label = "对手", value = opponentText))
            val finished = state.finished || session.matchFinished
            if (finished) {
                val result = state.result ?: resultFromName(session.localResult)
                metrics.add(
                    PluginMetric(
                        label = "结果",
                        value = when (result) {
                            HistoryResult.WIN -> "胜利"
                            HistoryResult.LOSE -> "落败"
                            HistoryResult.FINISHED -> "平局"
                            null -> "已结束"
                        },
                        tone = when (result) {
                            HistoryResult.WIN -> PluginDataTone.POSITIVE
                            HistoryResult.LOSE -> PluginDataTone.NEGATIVE
                            else -> PluginDataTone.NEUTRAL
                        },
                    ),
                )
            } else {
                val elapsed = (now() - session.startedAt).coerceAtLeast(0L)
                val remaining = (TwentyFortyEightEngine.RACE_TIME_LIMIT_MS - elapsed).coerceAtLeast(0L)
                metrics.add(PluginMetric(label = "倒计时", value = formatDuration((remaining / 1000L).toInt())))
            }
        } else if (ctx.mode == GameMode.LAN_2P && session != null) {
            // 回合制棋盘联机：状态 | 步数 | 对手。
            metrics.addAll(engine.renderMetrics(state, ""))
            metrics.add(
                PluginMetric(
                    label = "对手",
                    value = session.opponentName.ifBlank {
                        if (session.connected) "已连接" else "等待对手"
                    },
                ),
            )
        } else {
            metrics.addAll(engine.renderMetrics(state, ""))
            if (race) {
                val side = TwentyFortyEightEngine.sanitizeBoardSize(state.boardSize)
                val best = engine.statsFor(PlayFunStore.loadHistory(storage), engine.detailStatsKey(side))
                    .firstOrNull { it.key == TwentyFortyEightEngine.STAT_BEST }
                    ?.value
                    ?: "-"
                metrics.add(PluginMetric(label = "本规格最高", value = best))
            } else {
                val side = engine.sanitizeBoardSize(0)
                val stats = engine.statsFor(PlayFunStore.loadHistory(storage), engine.detailStatsKey(side))
                val wins = stats.firstOrNull { it.key == BOARD_STAT_WINS }?.value?.toIntOrNull() ?: 0
                val losses = stats.firstOrNull { it.key == BOARD_STAT_LOSSES }?.value?.toIntOrNull() ?: 0
                val plays = stats.firstOrNull { it.key == BOARD_STAT_PLAYS }?.value?.toIntOrNull() ?: 0
                metrics.add(
                    PluginMetric(
                        label = "战绩",
                        value = if (plays == 0) "-" else "$wins 胜 $losses 负",
                    ),
                )
            }
        }

        // v1 降级视图：按棋盘行列把当前局面还原为文本棋盘。
        val rows = board.rows.coerceAtLeast(1)
        val cols = board.cols.coerceAtLeast(1)
        val grid = Array(rows) { arrayOfNulls<String>(cols) }
        board.items.forEach { item ->
            if (item.row in 0 until rows && item.col in 0 until cols) {
                grid[item.row][item.col] = item.label.ifBlank { "·" }
            }
        }
        val items = (0 until rows).map { row ->
            PluginDataItem(
                id = "row_$row",
                title = grid[row].joinToString("   ") { it ?: "·" },
                subtitle = if (row == 0) "文本棋盘 ${engine.boardLabel(state.boardSize)}（旧宿主降级视图）" else "",
                titleMaxLines = 1,
            )
        }
        val baseFields = engine.extraFieldValues(state, ctx.mode)
        val mergedFields = if (ctx.mode == GameMode.LAN_2P) {
            baseFields + PlayFunRealtimeBus.fieldsFor(ctx.gameId)
        } else {
            baseFields
        }
        return PluginDataResult(
            metrics = metrics,
            motionBoard = board,
            items = items,
            fieldValues = mergedFields,
            emptyTitle = "暂无对局",
            emptyMessage = "请从游戏详情或联机房间开始一局。",
        )
    }

    // ---------------------------------------------------------------------
    // 对局设置（对局页顶栏 ⚙️ 进入）
    // ---------------------------------------------------------------------

    private fun loadPlayOptions(context: PluginPageDataContext): PluginDataResult {
        val storage = storageOrNull(context) ?: return storageError()
        val settings = PlayFunStore.loadSettings(storage)
        val side = TwentyFortyEightEngine.sanitizeBoardSize(settings.boardSize)
        val lanSession = PlayFunStore.loadLanSession(storage)?.takeIf { it.phase == PlayFunLan.PHASE_PLAYING }
        val definition = GameCatalog.find(GameCatalog.ID_2048)
        val engine = GameCatalog.engine(GameCatalog.ID_2048)
        val records = PlayFunStore.loadHistory(storage).filter { it.gameId == GameCatalog.ID_2048 }
        val best = engine?.statsFor(records, TwentyFortyEightEngine.statsKey(side))
            ?.firstOrNull { it.key == TwentyFortyEightEngine.STAT_BEST }
            ?.value
            ?: "-"
        val metrics = listOf(
            PluginMetric(label = "当前模式", value = if (lanSession != null) "双人热点" else "单人"),
            PluginMetric(label = "棋盘规格", value = boardSizeLabel(side)),
            PluginMetric(label = "本规格最高", value = best, tone = PluginDataTone.POSITIVE),
        )
        val items = ArrayList<PluginDataItem>()
        if (definition != null) {
            items.add(
                PluginDataItem(
                    id = "rules",
                    title = "玩法规则",
                    subtitle = definition.rules,
                    leadingText = "📖",
                    subtitleMaxLines = 8,
                    roomy = true,
                ),
            )
        }
        if (lanSession != null) {
            items.add(
                PluginDataItem(
                    id = "lan_hint",
                    title = "联机对局进行中（${boardSizeLabel(lanSession.boardSize)}）",
                    subtitle = "房间棋盘规格由房主在创建房间时选定；结束本局或离开房间请使用下方按钮或返回联机房间。",
                    leadingText = "📡",
                ),
            )
        }
        return PluginDataResult(
            metrics = metrics,
            items = items,
            fieldValues = mapOf("board_size" to boardSizeValue(side)),
            emptyTitle = "暂无对局",
            emptyMessage = "请从游戏详情开始一局。",
        )
    }

    // ---------------------------------------------------------------------
    // 棋盘游戏对局设置（对局页顶栏 ⚙️ 进入）
    // ---------------------------------------------------------------------

    private data class BoardOptionsContext(
        val gameId: String,
        val mode: GameMode,
        val state: GameStateEnvelope,
        val session: LanSession?,
    )

    /** 棋盘设置页上下文：优先显式 gameId，其次进行中/已结束的联机会话，最后最近的单人存档。 */
    private fun resolveBoardOptionsContext(
        storage: PluginStorage,
        preferredGameId: String? = null,
    ): BoardOptionsContext? {
        val preferred = preferredGameId?.takeIf { it.isNotBlank() }?.let(GameCatalog::normalizeId)
        val session = PlayFunStore.loadLanSession(storage)
        if (session != null && session.phase != PlayFunLan.PHASE_LOBBY) {
            val engine = GameCatalog.engine(session.gameId)
            val matchesPreferred = preferred == null || session.gameId == preferred
            if (matchesPreferred && engine?.lanSyncMode == LanSyncMode.TURN_BASED) {
                val state = PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID)
                if (state != null) return BoardOptionsContext(session.gameId, GameMode.LAN_2P, state, session)
            }
        }
        if (preferred != null && preferred in GameCatalog.TAP_SINGLE_GAME_IDS) {
            val engine = GameCatalog.engine(preferred)
            if (engine != null) {
                val side = engine.sanitizeBoardSize(0)
                val state = PlayFunStore.loadActive(storage, engine.singleActiveKey(side))
                if (state != null) return BoardOptionsContext(preferred, GameMode.SINGLE, state, null)
            }
        }
        var best: BoardOptionsContext? = null
        for (gameId in GameCatalog.TAP_SINGLE_GAME_IDS) {
            val engine = GameCatalog.engine(gameId) ?: continue
            val side = engine.sanitizeBoardSize(0)
            val state = PlayFunStore.loadActive(storage, engine.singleActiveKey(side)) ?: continue
            if (best == null || state.startedAt > best.state.startedAt) {
                best = BoardOptionsContext(gameId, GameMode.SINGLE, state, null)
            }
        }
        return best
    }

    private fun loadBoardOptions(context: PluginPageDataContext): PluginDataResult {
        val storage = storageOrNull(context) ?: return storageError()
        val ctx = resolveBoardOptionsContext(storage, context.request.params["gameId"])
            ?: return PluginDataResult(emptyTitle = "暂无对局", emptyMessage = "请从游戏详情开始一局。")
        val engine = GameCatalog.engine(ctx.gameId)
        val definition = GameCatalog.find(ctx.gameId)
        val engineMetrics = engine?.renderMetrics(ctx.state, "").orEmpty()
        // 宿主指标上限为 PluginDataLimits.MAX_METRICS（5），优先保留引擎前 3 项核心状态再附「游戏」「模式」。
        val metrics = ArrayList<PluginMetric>(PluginDataLimits.MAX_METRICS)
        metrics.addAll(engineMetrics.take((PluginDataLimits.MAX_METRICS - 2).coerceAtLeast(0)))
        metrics.add(PluginMetric(label = "游戏", value = definition?.name ?: ctx.gameId))
        metrics.add(
            PluginMetric(
                label = "模式",
                value = when {
                    ctx.mode == GameMode.LAN_2P -> "双人热点"
                    ctx.gameId == GameCatalog.ID_REDACTED -> "单人探案"
                    else -> "人机对战"
                },
            ),
        )
        val items = ArrayList<PluginDataItem>()
        if (definition != null) {
            items.add(
                PluginDataItem(
                    id = "rules",
                    title = "玩法规则",
                    subtitle = definition.rules,
                    leadingText = "📖",
                    subtitleMaxLines = 8,
                    roomy = true,
                ),
            )
        }
        items.add(
            PluginDataItem(
                id = "hint",
                title = if (ctx.state.finished) {
                    "本局已结束"
                } else {
                    "对局进行中（${engine?.boardLabel(ctx.state.boardSize).orEmpty()}）"
                },
                subtitle = "结束本局会写入历史记录；联机对局结束时还会离开房间并通知对手。",
                leadingText = "⚙️",
            ),
        )
        return PluginDataResult(
            metrics = metrics,
            items = items,
            emptyTitle = "暂无对局",
            emptyMessage = "请从游戏详情开始一局。",
        )
    }

    private fun boardOptionsEnd(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val now = now()
        val session = PlayFunStore.loadLanSession(storage)
        if (session != null && session.phase != PlayFunLan.PHASE_LOBBY &&
            GameCatalog.engine(session.gameId)?.lanSyncMode == LanSyncMode.TURN_BASED
        ) {
            endLanSession(storage, session, now)
            return Navigate("hub")
        }
        val ctx = resolveBoardOptionsContext(storage) ?: return Navigate("hub")
        if (ctx.mode == GameMode.LAN_2P) {
            ctx.session?.let { endLanSession(storage, it, now) }
            return Navigate("hub")
        }
        val engine = GameCatalog.engine(ctx.gameId)
        if (!ctx.state.finished && engine != null) {
            val finished = ctx.state.copy(
                finished = true,
                result = HistoryResult.FINISHED,
                elapsedMs = accumulateElapsedMs(ctx.state, now),
                lastActiveAt = now,
            )
            val draft = engine.summarizeForHistory(finished, "")
            PlayFunStore.addHistory(
                storage = storage,
                draft = draft,
                playedAt = now,
                result = HistoryResult.FINISHED,
                durationSec = (finished.elapsedMs / 1000L).toInt(),
                note = "主动结束",
            )
        }
        engine?.let { PlayFunStore.deleteActive(storage, it.singleActiveKey(ctx.state.boardSize)) }
        return Navigate("hub")
    }

    private fun boardOpenLobby(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val ctx = resolveBoardOptionsContext(storage)
        val gameId = ctx?.gameId ?: PlayFunStore.loadSettings(storage).lastGameId
        if (GameCatalog.find(gameId)?.supportsLan != true) return failure("该游戏不支持联机")
        rememberGame(storage, gameId)
        return Navigate("lobby", mapOf("gameId" to gameId, "role" to "host"))
    }

    private fun boardBackPlay(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val lan = PlayFunStore.loadLanSession(storage)
        if (lan != null && lan.phase != PlayFunLan.PHASE_LOBBY &&
            PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID) != null
        ) {
            return Navigate(playPageId(lan.gameId), mapOf("gameId" to lan.gameId, "mode" to "lan"))
        }
        val ctx = resolveBoardOptionsContext(storage) ?: return Navigate("hub")
        return Navigate(
            playPageId(ctx.gameId),
            mapOf("gameId" to ctx.gameId, "mode" to "single"),
        )
    }

    // ---------------------------------------------------------------------
    // 历史记录
    // ---------------------------------------------------------------------

    private fun historyFilter(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val current = PlayFunStore.loadSettings(storage)
        val mode = params["filter_history_mode"].orEmpty()
            .takeIf { it in setOf("all", "single", "local", "lan") } ?: current.historyMode
        val gameRaw = params["filter_history_game"].orEmpty()
        val game = when {
            gameRaw == "all" -> "all"
            GameCatalog.find(gameRaw) != null -> GameCatalog.normalizeId(gameRaw)
            else -> current.historyGame
        }
        PlayFunStore.saveSettings(storage, current.copy(historyMode = mode, historyGame = game))
        return okRefresh(SOURCE_HISTORY)
    }

    private fun historyReplay(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val gameId = GameCatalog.normalizeId(params["gameId"].orEmpty())
        val definition = GameCatalog.find(gameId) ?: return failure("未知游戏：$gameId")
        val engine = GameCatalog.engine(gameId) ?: return failure("玩法引擎不可用")
        val mode = params["mode"].orEmpty()
        val wantLan = mode == GameMode.LAN_2P.name || (mode.isBlank() && !definition.supportsSingle)
        if (wantLan) {
            rememberGame(storage, gameId)
            return Navigate("lobby", mapOf("gameId" to gameId, "role" to "host"))
        }
        val settings = PlayFunStore.loadSettings(storage)
        val side = if (engine.hasBoardSizeOption) {
            TwentyFortyEightEngine.sanitizeBoardSize(
                TwentyFortyEightEngine.parseBoardSize(params["side"])
                    ?: params["side"]?.toIntOrNull()
                    ?: settings.boardSize,
            )
        } else {
            engine.sanitizeBoardSize(0)
        }
        if (engine.hasBoardSizeOption && settings.boardSize != side) {
            PlayFunStore.saveSettings(storage, settings.copy(boardSize = side))
        }
        rememberGame(storage, gameId)
        val wantLocal = mode == GameMode.LOCAL_2P.name && definition.supportsLocal2P
        val replayMode = if (wantLocal) GameMode.LOCAL_2P else GameMode.SINGLE
        val state = engine.startNew(
            PlayFunRuntime.seedGenerator(),
            now(),
            playFunOptions(replayMode, side, localSide = 0),
        )
        PlayFunStore.saveActive(storage, engine.singleActiveKey(side), state)
        val navParams = buildMap {
            put("gameId", gameId)
            put("mode", if (replayMode == GameMode.LOCAL_2P) "local" else "single")
            if (engine.hasBoardSizeOption) put("side", side.toString())
        }
        return Navigate(playPageId(gameId), navParams)
    }

    private fun historyDelete(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val id = context.request.params["id"].orEmpty().trim()
        if (id.isBlank()) return failure("缺少记录 id")
        return if (PlayFunStore.deleteHistory(storage, id)) {
            okRefresh(SOURCE_HISTORY, message = "已删除记录")
        } else {
            failure("记录不存在或已删除")
        }
    }

    private fun historyItem(record: HistoryRecord, withActions: Boolean = true): PluginDataItem {
        val engine = GameCatalog.engine(record.gameId)
        val gameName = GameCatalog.find(record.gameId)?.name ?: record.gameId
        val race = record.gameId == GameCatalog.ID_2048
        val side = engine?.sanitizeBoardSize(record.boardSize) ?: record.boardSize
        val boardText = engine?.boardLabel(side) ?: boardSizeLabel(side)
        val mode = when (record.mode) {
            GameMode.LAN_2P -> "双人热点"
            GameMode.LOCAL_2P -> "同屏双人"
            GameMode.SINGLE -> "单人"
        }
        val resultLabel = resultText(record.result)
        val meta = if (race) {
            val scoreLine = if (record.mode == GameMode.LAN_2P) {
                "我方 ${formatScore(record.score)} vs ${record.opponentName.ifBlank { "对手" }} " +
                    (record.opponentScore?.let(::formatScore) ?: "-")
            } else {
                "得分 ${formatScore(record.score)} · 最大 ${record.maxTile}"
            }
            buildString {
                append(resultLabel)
                append(" · ")
                append(scoreLine)
                append('\n')
                append(formatDateTime(record.playedAt))
                append(" · ")
                append(formatDuration(record.durationSec))
                append(" · ")
                append(record.steps)
                append(" 步")
                if (record.note.isNotBlank()) {
                    append(" · ")
                    append(record.note)
                }
            }
        } else {
            buildString {
                append(resultLabel)
                if (record.mode == GameMode.LAN_2P) {
                    append(" · 对手 ")
                    append(record.opponentName.ifBlank { "对手" })
                }
                append(" · 共 ")
                append(record.steps)
                append(" 步")
                if (record.note.isNotBlank()) {
                    append(" · ")
                    append(record.note)
                }
                append('\n')
                append(formatDateTime(record.playedAt))
                append(" · ")
                append(formatDuration(record.durationSec))
            }
        }
        val actions = if (!withActions) {
            emptyList()
        } else {
            listOf(
                PluginDataAction(
                    label = "再来一局",
                    action = PluginAction.Host(
                        ACTION_HISTORY_REPLAY,
                        mapOf(
                            "gameId" to record.gameId,
                            "mode" to record.mode.name,
                            "side" to record.boardSize.toString(),
                        ),
                    ),
                ),
                PluginDataAction(
                    label = "删除记录",
                    action = PluginAction.Host(
                        ACTION_HISTORY_DELETE,
                        mapOf("id" to record.id),
                        confirm = PluginConfirmDialog(
                            title = "删除记录",
                            message = "删除这条对局记录？删除后无法恢复。",
                            confirmLabel = "删除",
                            cancelLabel = "取消",
                        ),
                    ),
                ),
            )
        }
        return PluginDataItem(
            id = record.id,
            title = "$gameName · $boardText · $mode",
            subtitle = meta,
            trailing = resultLabel,
            badge = mode,
            subtitleMaxLines = 3,
            tone = when (record.result) {
                HistoryResult.WIN -> PluginDataTone.POSITIVE
                HistoryResult.LOSE -> PluginDataTone.NEGATIVE
                HistoryResult.FINISHED -> PluginDataTone.NEUTRAL
            },
            clickAction = PluginAction.Navigate(
                detailPageId(record.gameId),
                mapOf("gameId" to record.gameId),
            ),
            actions = actions,
        )
    }

    private fun loadHistory(context: PluginPageDataContext): PluginDataResult {
        val storage = storageOrNull(context) ?: return storageError()
        val settings = PlayFunStore.loadSettings(storage)
        val all = PlayFunStore.loadHistory(storage)
        val totalSeconds = all.sumOf { it.durationSec }
        val lanCount = all.count { it.mode == GameMode.LAN_2P }
        val wins = all.count { it.mode == GameMode.LAN_2P && it.result == HistoryResult.WIN }
        val metrics = listOf(
            PluginMetric(label = "总场次", value = all.size.toString()),
            PluginMetric(
                label = "胜率",
                value = if (lanCount > 0) "${wins * 100 / lanCount}%" else "-",
            ),
            PluginMetric(label = "总时长", value = formatDuration(totalSeconds)),
        )
        val gameFilter = if (settings.historyGame == "all") {
            "all"
        } else {
            GameCatalog.normalizeId(settings.historyGame)
        }
        val filtered = all.filter { record ->
            val modeMatch = when (settings.historyMode) {
                "single" -> record.mode == GameMode.SINGLE
                "local" -> record.mode == GameMode.LOCAL_2P
                "lan" -> record.mode == GameMode.LAN_2P
                else -> true
            }
            val gameMatch = gameFilter == "all" || record.gameId == gameFilter
            modeMatch && gameMatch
        }
        val items = filtered.take(MAX_HISTORY_ITEMS).map { historyItem(it) }
        return PluginDataResult(
            metrics = metrics,
            items = items,
            emptyTitle = if (all.isEmpty()) "还没有对局记录" else "没有符合条件的记录",
            emptyMessage = if (all.isEmpty()) {
                "完成一局游戏后，结果会保存在这里。"
            } else {
                "换个筛选条件试试。"
            },
        )
    }

    // ---------------------------------------------------------------------
    // 设置
    // ---------------------------------------------------------------------

    private fun settingsSave(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val current = PlayFunStore.loadSettings(storage)
        val nickname = params["nickname"]?.trim().orEmpty()
            .ifBlank { current.nickname }
            .take(12)
        val mergePulse = params["anim_merge_pulse"]?.toBooleanStrictOrNull() ?: current.mergePulse
        val springMotion = params["anim_spring"]?.toBooleanStrictOrNull() ?: current.springMotion
        PlayFunStore.saveSettings(
            storage,
            current.copy(
                nickname = nickname.ifBlank { "玩家" },
                mergePulse = mergePulse,
                springMotion = springMotion,
            ),
        )
        return okRefresh(SOURCE_SETTINGS, message = "设置已保存")
    }

    private fun settingsClearHistory(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        PlayFunStore.clearHistory(storage)
        return okRefresh(SOURCE_SETTINGS, message = "历史记录已清空")
    }

    private fun loadSettings(context: PluginPageDataContext): PluginDataResult {
        val storage = storageOrNull(context) ?: return storageError()
        val settings = PlayFunStore.loadSettings(storage)
        val metrics = listOf(
            PluginMetric(label = "玩家昵称", value = settings.nickname),
            PluginMetric(label = "合并脉冲", value = if (settings.mergePulse) "开启" else "关闭"),
            PluginMetric(label = "弹性位移", value = if (settings.springMotion) "开启" else "关闭"),
        )
        return PluginDataResult(
            metrics = metrics,
            fieldValues = mapOf(
                "nickname" to settings.nickname,
                "anim_merge_pulse" to settings.mergePulse.toString(),
                "anim_spring" to settings.springMotion.toString(),
            ),
        )
    }

    private const val MAX_HISTORY_ITEMS = 100
}
