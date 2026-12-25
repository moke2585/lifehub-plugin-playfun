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
    const val ACTION_PLAY_UNDO = PREFIX + "play_undo"
    const val ACTION_PLAY_RESTART = PREFIX + "play_restart"
    const val ACTION_PLAY_END = PREFIX + "play_end"
    const val ACTION_PLAY_OPTIONS_END = PREFIX + "play_options_end"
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
        ACTION_PLAY_UNDO to PluginActionHandler(::playUndo),
        ACTION_PLAY_RESTART to PluginActionHandler(::playRestart),
        ACTION_PLAY_END to PluginActionHandler(::playEnd),
        ACTION_PLAY_OPTIONS_END to PluginActionHandler(::playOptionsEnd),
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
        GameMode.LAN_2P -> "双人热点"
    }

    private fun modeBadge(mode: GameMode): String = when (mode) {
        GameMode.SINGLE -> "单人"
        GameMode.LAN_2P -> "双人"
    }

    private fun definitionModeLabel(definition: GameDefinition): String = when {
        definition.supportsSingle && definition.supportsLan -> "单人 / 双人热点"
        definition.supportsSingle -> "单人"
        else -> "双人热点"
    }

    private fun categoryLabel(category: GameCategory): String = when (category) {
        GameCategory.PUZZLE -> "益智"
        GameCategory.DEDUCTION -> "推理"
        GameCategory.BOARD -> "棋盘"
        GameCategory.CARD -> "卡牌"
    }

    private fun categoryValue(category: GameCategory): String = when (category) {
        GameCategory.PUZZLE -> "puzzle"
        GameCategory.DEDUCTION -> "deduction"
        GameCategory.BOARD -> "board"
        GameCategory.CARD -> "card"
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

    // ---------------------------------------------------------------------
    // 大厅
    // ---------------------------------------------------------------------

    private fun hubFilter(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val current = PlayFunStore.loadSettings(storage)
        val players = params["filter_players"].orEmpty()
            .takeIf { it in setOf("all", "single", "lan") } ?: current.hubPlayers
        val category = params["filter_category"].orEmpty()
            .takeIf { it in setOf("all", "puzzle", "deduction", "board", "card") } ?: current.hubCategory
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
                return Navigate("play", mapOf("gameId" to lan.gameId, "mode" to "lan"))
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
        val unfinished = TwentyFortyEightEngine.BOARD_SIZES.mapNotNull { side ->
            PlayFunStore.loadSingleActive(storage, side)
                ?.takeIf { !it.finished }
                ?.let { side to it }
        }.sortedByDescending { it.second.startedAt }
        val picked = unfinished.firstOrNull() ?: return failure("暂无未完成的对局")
        val side = picked.first
        val settings = PlayFunStore.loadSettings(storage)
        if (settings.boardSize != side) {
            PlayFunStore.saveSettings(storage, settings.copy(boardSize = side))
        }
        return Navigate(
            "play",
            mapOf(
                "gameId" to GameCatalog.ID_2048,
                "mode" to "single",
                "side" to side.toString(),
            ),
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
                    title = "${definition.icon} ${definition.name}",
                    subtitle = definition.summary,
                    leadingText = definition.icon,
                    badge = "${definition.playerBadge} · ${categoryLabel(definition.category)}",
                    footer = "已玩 ${records.size} 局",
                    clickAction = PluginAction.Navigate(
                        "game_detail",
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

    /** 未完成对局入口卡片：联机房间/对局优先，其次单人各规格存档中最近开始的一局。 */
    private fun resumeItem(storage: PluginStorage): PluginDataItem? {
        val lan = PlayFunStore.loadLanSession(storage)
        if (lan != null && (lan.phase == PlayFunLan.PHASE_PLAYING || lan.phase == PlayFunLan.PHASE_LOBBY)) {
            val gameName = GameCatalog.find(lan.gameId)?.name ?: lan.gameId
            val playing = lan.phase == PlayFunLan.PHASE_PLAYING
            return PluginDataItem(
                id = "resume_lan",
                title = if (playing) "继续未完成 · $gameName" else "回到联机房间 · $gameName",
                subtitle = if (playing) {
                    "双人热点对局进行中 · ${boardSizeLabel(lan.boardSize)}"
                } else {
                    "房间已创建，等待对手加入或准备开始 · ${boardSizeLabel(lan.boardSize)}"
                },
                leadingText = "⏯",
                trailing = "继续",
                badge = "未完成",
                tone = PluginDataTone.POSITIVE,
                clickAction = PluginAction.Host(ACTION_HUB_RESUME),
            )
        }
        val resumes = TwentyFortyEightEngine.BOARD_SIZES.mapNotNull { side ->
            PlayFunStore.loadSingleActive(storage, side)
                ?.takeIf { !it.finished }
                ?.let { side to it }
        }.sortedByDescending { it.second.startedAt }
        val (side, state) = resumes.firstOrNull() ?: return null
        return PluginDataItem(
            id = "resume_${GameCatalog.ID_2048}",
            title = "继续未完成 · 2048（${boardSizeLabel(side)}）",
            subtitle = "分数 ${formatScore(state.score)} · 最高块 ${state.maxTile} · 已走 ${state.steps} 步",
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
        val gameId = GameCatalog.normalizeId(params["gameId"].orEmpty().ifBlank { GameCatalog.ID_2048 })
        val definition = GameCatalog.find(gameId) ?: return failure("未知游戏：$gameId")
        if (!definition.supportsSingle) {
            return failure("该游戏仅支持双人热点，请创建或加入房间")
        }
        val engine = GameCatalog.engine(gameId) ?: return failure("玩法引擎不可用")
        val settings = PlayFunStore.loadSettings(storage)
        val side = TwentyFortyEightEngine.sanitizeBoardSize(
            TwentyFortyEightEngine.parseBoardSize(params["board_size"])
                ?: params["side"]?.toIntOrNull()
                ?: settings.boardSize,
        )
        if (settings.boardSize != side) {
            PlayFunStore.saveSettings(storage, settings.copy(boardSize = side))
        }
        val key = PlayFunStore.singleActiveKey(side)
        val existing = PlayFunStore.loadSingleActive(storage, side)
        if (existing == null || existing.finished) {
            val state = engine.startNew(
                PlayFunRuntime.seedGenerator(),
                now(),
                mapOf(
                    TwentyFortyEightEngine.OPTION_BOARD_SIZE to side.toString(),
                    TwentyFortyEightEngine.OPTION_MODE to GameMode.SINGLE.name,
                ),
            )
            PlayFunStore.saveActive(storage, key, state)
        }
        return Navigate(
            "play",
            mapOf(
                "gameId" to gameId,
                "mode" to "single",
                "side" to side.toString(),
            ),
        )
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
        val gameId = GameCatalog.normalizeId(
            context.request.params["gameId"].orEmpty().ifBlank { GameCatalog.ID_2048 },
        )
        val definition = GameCatalog.find(gameId) ?: return failure("未知游戏：$gameId")
        if (!definition.supportsLan) {
            return failure("该游戏为单人游戏，无需联机")
        }
        return Navigate(
            "lobby",
            mapOf("gameId" to gameId, "role" to if (host) "host" else "join"),
        )
    }

    private fun loadDetail(context: PluginPageDataContext): PluginDataResult {
        val storage = storageOrNull(context) ?: return storageError()
        val gameId = GameCatalog.normalizeId(
            context.request.params["gameId"].orEmpty().ifBlank { GameCatalog.ID_2048 },
        )
        val definition = GameCatalog.find(gameId)
            ?: return PluginDataResult(
                emptyTitle = "未找到游戏",
                emptyMessage = "请返回大厅重新选择游戏。",
            )
        val settings = PlayFunStore.loadSettings(storage)
        val side = TwentyFortyEightEngine.sanitizeBoardSize(settings.boardSize)
        val allRecords = PlayFunStore.loadHistory(storage).filter { it.gameId == definition.id }
        val engine = GameCatalog.engine(gameId)
        val stats = engine?.statsFor(allRecords, TwentyFortyEightEngine.statsKey(side)).orEmpty()
        val metrics = stats.map { stat ->
            PluginMetric(
                label = stat.label,
                value = stat.value,
                tone = if (stat.key == TwentyFortyEightEngine.STAT_BEST) {
                    PluginDataTone.POSITIVE
                } else {
                    PluginDataTone.NEUTRAL
                },
            )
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
        if (allRecords.isEmpty()) {
            items.add(
                PluginDataItem(
                    id = "no_record",
                    title = "还没有对局记录",
                    subtitle = "选择棋盘规格后点击「单人开局」，或创建热点房邀请对手来一局。",
                    leadingText = "🎮",
                ),
            )
        } else {
            items.add(
                PluginDataItem(
                    id = "recent_header",
                    title = "最近 3 局",
                    subtitle = "当前查看 ${boardSizeLabel(side)} 的专属成绩；各规格最高分独立统计",
                ),
            )
            allRecords.take(3).forEach { record ->
                items.add(historyItem(record, withActions = false))
            }
        }
        return PluginDataResult(
            metrics = metrics,
            items = items,
            fieldValues = mapOf("board_size" to boardSizeValue(side)),
        )
    }

    // ---------------------------------------------------------------------
    // 联机房间
    // ---------------------------------------------------------------------

    private fun lobbyCreate(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val session = PlayFunStore.loadLanSession(storage)
        val gameId = GameCatalog.normalizeId(
            params["gameId"].orEmpty()
                .ifBlank { session?.gameId.orEmpty() }
                .ifBlank { GameCatalog.ID_2048 },
        )
        val definition = GameCatalog.find(gameId) ?: return failure("未知游戏：$gameId")
        if (!definition.supportsLan) return failure("该游戏不支持联机")
        val settings = PlayFunStore.loadSettings(storage)
        val side = TwentyFortyEightEngine.sanitizeBoardSize(
            TwentyFortyEightEngine.parseBoardSize(params["board_size"]) ?: settings.boardSize,
        )
        return try {
            val status = PlayFunLan.bridge().startHost(gameId.take(40))
            PlayFunStore.clearLanSession(storage)
            if (settings.boardSize != side) {
                PlayFunStore.saveSettings(storage, settings.copy(boardSize = side))
            }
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
        val gameId = GameCatalog.normalizeId(
            params["gameId"].orEmpty()
                .ifBlank { session?.gameId.orEmpty() }
                .ifBlank { GameCatalog.ID_2048 },
        )
        val definition = GameCatalog.find(gameId) ?: return failure("未知游戏：$gameId")
        if (!definition.supportsLan) return failure("该游戏不支持联机")

        var settings = PlayFunStore.loadSettings(storage)
        val token = settings.playerToken.ifBlank {
            "guest-" + (1000..9999).random()
        }
        if (token != settings.playerToken) {
            settings = PlayFunStore.saveSettings(storage, settings.copy(playerToken = token))
        }
        return try {
            PlayFunLan.bridge().join(host, port, token)
            PlayFunStore.clearLanSession(storage)
            PlayFunStore.saveLanSession(
                storage,
                LanSession(
                    role = PlayFunLan.ROLE_CLIENT,
                    gameId = gameId,
                    phase = PlayFunLan.PHASE_LOBBY,
                    host = host,
                    port = port,
                    playerToken = token,
                    boardSize = settings.boardSize,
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
        val settings = PlayFunStore.loadSettings(storage)
        val side = target.boardSize ?: settings.boardSize
        if (settings.boardSize != side) {
            PlayFunStore.saveSettings(storage, settings.copy(boardSize = side))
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
            return Navigate("play", mapOf("gameId" to session.gameId, "mode" to "lan"))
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
        val side = TwentyFortyEightEngine.sanitizeBoardSize(session.boardSize)
        val state = engine.startNew(
            seed,
            startedAt,
            mapOf(
                TwentyFortyEightEngine.OPTION_BOARD_SIZE to side.toString(),
                TwentyFortyEightEngine.OPTION_MODE to GameMode.LAN_2P.name,
            ),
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
        return Navigate("play", mapOf("gameId" to session.gameId, "mode" to "lan"))
    }

    private fun lobbyLeave(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val session = PlayFunStore.loadLanSession(storage)
        if (session != null) {
            endLanSession(storage, session, now())
        }
        return okRefresh(SOURCE_LOBBY, message = "已离开房间")
    }

    /** 结束当前联机会话：进行中的对局按主动结束记为负并通知对手，然后停止/离开宿主会话。 */
    private fun endLanSession(storage: PluginStorage, session: LanSession, nowMillis: Long) {
        if (session.phase == PlayFunLan.PHASE_PLAYING && !session.matchFinished) {
            val state = PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID)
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
        val settings = PlayFunStore.loadSettings(storage)
        val session = PlayFunStore.loadLanSession(storage)
        val gameId = GameCatalog.normalizeId(
            session?.gameId ?: params["gameId"].orEmpty().ifBlank { GameCatalog.ID_2048 },
        )
        val definition = GameCatalog.find(gameId)
        val metrics = ArrayList<PluginMetric>()
        val items = ArrayList<PluginDataItem>()

        if (session == null) {
            val side = TwentyFortyEightEngine.sanitizeBoardSize(settings.boardSize)
            metrics.add(PluginMetric(label = "状态", value = "未创建房间"))
            metrics.add(PluginMetric(label = "游戏", value = definition?.name ?: "-"))
            metrics.add(PluginMetric(label = "规格", value = boardSizeLabel(side)))
            metrics.add(PluginMetric(label = "房间地址", value = "-"))
            items.add(
                PluginDataItem(
                    id = "hint_host",
                    title = "我要当房主",
                    subtitle = "先选好棋盘规格并点击「创建房间」，再把显示的 IP 与端口告诉对手。",
                    leadingText = "🏠",
                ),
            )
            items.add(
                PluginDataItem(
                    id = "hint_join",
                    title = "我要加入",
                    subtitle = "与房主连接同一热点/局域网，输入房主 IP 与端口后点击「加入房间」，棋盘规格由房主同步。",
                    leadingText = "🔗",
                ),
            )
            return PluginDataResult(
                metrics = metrics,
                items = items,
                fieldValues = mapOf("board_size" to boardSizeValue(side)),
                emptyTitle = "尚未创建房间",
                emptyMessage = "点击「创建房间」，或输入 IP 与端口加入。",
            )
        }

        val side = TwentyFortyEightEngine.sanitizeBoardSize(session.boardSize)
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
                    boardSize = side,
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
        metrics.add(PluginMetric(label = "规格", value = boardSizeLabel(side)))
        metrics.add(PluginMetric(label = "对手", value = opponentText))

        items.add(
            PluginDataItem(
                id = "room",
                title = "游戏：${definition?.name ?: session.gameId} · ${boardSizeLabel(side)}",
                subtitle = "房间地址 $addressText · 棋盘 ${boardSizeLabel(side)}",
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
                    "让对手连接同一热点并在其设备输入上面的 IP 与端口；对手准备完成后即可开始对局。"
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
                        "play",
                        mapOf("gameId" to session.gameId, "mode" to "lan"),
                    ),
                ),
            )
        }
        return PluginDataResult(
            metrics = metrics,
            items = items,
            qrCode = roomQr,
            fieldValues = mapOf("board_size" to boardSizeValue(side)),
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
        val gameIdRaw = GameCatalog.normalizeId(params["gameId"].orEmpty())
        val wantLan = modeRaw == "lan"
        if (wantLan) {
            val session = PlayFunStore.loadLanSession(storage) ?: return null
            val state = PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID) ?: return null
            return PlayContext(session.gameId, GameMode.LAN_2P, state, session)
        }
        val gameId = gameIdRaw.ifBlank { GameCatalog.ID_2048 }
            .takeIf { GameCatalog.find(it)?.supportsSingle == true }
            ?: GameCatalog.ID_2048
        val settings = PlayFunStore.loadSettings(storage)
        val side = TwentyFortyEightEngine.sanitizeBoardSize(
            params["side"]?.toIntOrNull()
                ?: TwentyFortyEightEngine.parseBoardSize(params["board_size"])
                ?: settings.boardSize,
        )
        val state = PlayFunStore.loadSingleActive(storage, side) ?: return null
        return PlayContext(gameId, GameMode.SINGLE, state, null)
    }

    private fun playSwipe(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val ctx = resolvePlay(storage, params) ?: return failure("没有进行中的对局")
        if (ctx.state.finished) return failure("对局已结束")
        val direction = params["direction"].orEmpty()
        val engine = GameCatalog.engine(ctx.gameId) ?: return failure("玩法引擎不可用")
        val now = now()
        return when (ctx.mode) {
            GameMode.SINGLE -> singleSwipe(storage, ctx.gameId, engine, ctx.state, direction, now)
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
        val key = PlayFunStore.singleActiveKey(step.state.boardSize)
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
        }
        return okRefresh(SOURCE_PLAY)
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

    private fun playUndo(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val ctx = resolvePlay(storage, context.request.params) ?: return failure("没有进行中的对局")
        if (ctx.mode == GameMode.LAN_2P) return failure("联机模式不支持撤销")
        val engine = GameCatalog.engine(ctx.gameId) ?: return failure("玩法引擎不可用")
        val step = engine.handleAction(ctx.state, TwentyFortyEightEngine.ACTION_UNDO, emptyMap(), now())
        if (!step.changed) return failure(step.message ?: "没有可撤销的操作")
        PlayFunStore.saveActive(storage, PlayFunStore.singleActiveKey(step.state.boardSize), step.state)
        return okRefresh(SOURCE_PLAY)
    }

    private fun playRestart(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val ctx = resolvePlay(storage, context.request.params) ?: return failure("没有进行中的对局")
        if (ctx.mode == GameMode.LAN_2P) return failure("联机模式请结束本局后重新创建房间")
        val engine = GameCatalog.engine(ctx.gameId) ?: return failure("玩法引擎不可用")
        val side = TwentyFortyEightEngine.sanitizeBoardSize(ctx.state.boardSize)
        val state = engine.startNew(
            PlayFunRuntime.seedGenerator(),
            now(),
            mapOf(
                TwentyFortyEightEngine.OPTION_BOARD_SIZE to side.toString(),
                TwentyFortyEightEngine.OPTION_MODE to GameMode.SINGLE.name,
            ),
        )
        PlayFunStore.saveActive(storage, PlayFunStore.singleActiveKey(side), state)
        return okRefresh(SOURCE_PLAY, message = "已重新开始（${boardSizeLabel(side)}）")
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
        val key = PlayFunStore.singleActiveKey(ctx.state.boardSize)
        if (!ctx.state.finished) {
            val engine = GameCatalog.engine(ctx.gameId)
            val finished = ctx.state.copy(
                finished = true,
                result = HistoryResult.FINISHED,
                elapsedMs = (now - ctx.state.startedAt).coerceAtLeast(0L),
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
        var state = ctx.state
        var session = ctx.session
        if (ctx.mode == GameMode.LAN_2P && session != null) {
            val (updatedSession, updatedState) = PlayFunLan.maybeTimeout(storage, session, state, now())
            session = updatedSession
            state = updatedState
        }
        val engine = GameCatalog.engine(ctx.gameId)
            ?: return PluginDataResult(
                emptyTitle = "玩法不可用",
                emptyMessage = "未知游戏：${ctx.gameId}",
                isError = true,
            )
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
        val side = TwentyFortyEightEngine.sanitizeBoardSize(state.boardSize)
        val metrics = ArrayList<PluginMetric>()
        if (ctx.mode == GameMode.LAN_2P && session != null) {
            // 双人对局一行指标：我方 | 对手 | 倒计时（结束后替换为结果）。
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
        } else {
            // 单人对局一行指标：分数 | 步数 | 本规格最高。
            metrics.addAll(engine.renderMetrics(state, ""))
            val best = engine.statsFor(PlayFunStore.loadHistory(storage), TwentyFortyEightEngine.statsKey(side))
                .firstOrNull { it.key == TwentyFortyEightEngine.STAT_BEST }
                ?.value
                ?: "-"
            metrics.add(PluginMetric(label = "本规格最高", value = best))
        }

        // v1 降级视图：把 motionBoard 的方块按当前规格转成 n 行文本棋盘。
        val grid = Array(side) { arrayOfNulls<String>(side) }
        board.items.forEach { item ->
            if (item.row in 0 until side && item.col in 0 until side) {
                grid[item.row][item.col] = item.label
            }
        }
        val items = (0 until side).map { row ->
            PluginDataItem(
                id = "row_$row",
                title = grid[row].joinToString("   ") { it ?: "·" },
                subtitle = if (row == 0) "文本棋盘 ${boardSizeLabel(side)}（旧宿主降级视图）" else "",
                titleMaxLines = 1,
            )
        }
        return PluginDataResult(
            metrics = metrics,
            motionBoard = board,
            items = items,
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
    // 历史记录
    // ---------------------------------------------------------------------

    private fun historyFilter(context: PluginActionContext): PluginActionResult {
        val storage = storageOrNull(context) ?: return failure("需要存储授权")
        val params = context.request.params
        val current = PlayFunStore.loadSettings(storage)
        val mode = params["filter_history_mode"].orEmpty()
            .takeIf { it in setOf("all", "single", "lan") } ?: current.historyMode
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
        val mode = params["mode"].orEmpty()
        val side = TwentyFortyEightEngine.sanitizeBoardSize(
            TwentyFortyEightEngine.parseBoardSize(params["side"])
                ?: params["side"]?.toIntOrNull()
                ?: PlayFunStore.loadSettings(storage).boardSize,
        )
        val settings = PlayFunStore.loadSettings(storage)
        if (settings.boardSize != side) {
            PlayFunStore.saveSettings(storage, settings.copy(boardSize = side))
        }
        val wantLan = mode == GameMode.LAN_2P.name || (mode.isBlank() && !definition.supportsSingle)
        if (wantLan) {
            return Navigate("lobby", mapOf("gameId" to gameId, "role" to "host"))
        }
        val engine = GameCatalog.engine(gameId) ?: return failure("玩法引擎不可用")
        val state = engine.startNew(
            PlayFunRuntime.seedGenerator(),
            now(),
            mapOf(
                TwentyFortyEightEngine.OPTION_BOARD_SIZE to side.toString(),
                TwentyFortyEightEngine.OPTION_MODE to GameMode.SINGLE.name,
            ),
        )
        PlayFunStore.saveActive(storage, PlayFunStore.singleActiveKey(side), state)
        return Navigate(
            "play",
            mapOf(
                "gameId" to gameId,
                "mode" to "single",
                "side" to side.toString(),
            ),
        )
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
        val gameName = GameCatalog.find(record.gameId)?.name ?: record.gameId
        val side = TwentyFortyEightEngine.sanitizeBoardSize(record.boardSize)
        val mode = if (record.mode == GameMode.LAN_2P) "双人" else "单人"
        val resultLabel = resultText(record.result)
        val scoreLine = if (record.mode == GameMode.LAN_2P) {
            "我方 ${formatScore(record.score)} vs ${record.opponentName.ifBlank { "对手" }} " +
                (record.opponentScore?.let(::formatScore) ?: "-")
        } else {
            "得分 ${formatScore(record.score)} · 最大 ${record.maxTile}"
        }
        val meta = buildString {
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
                            "side" to side.toString(),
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
            title = "$gameName · ${boardSizeLabel(side)} · $mode",
            subtitle = meta,
            trailing = resultLabel,
            badge = mode,
            subtitleMaxLines = 3,
            tone = when (record.result) {
                HistoryResult.WIN -> PluginDataTone.POSITIVE
                HistoryResult.LOSE -> PluginDataTone.NEGATIVE
                HistoryResult.FINISHED -> PluginDataTone.NEUTRAL
            },
            clickAction = PluginAction.Navigate("game_detail", mapOf("gameId" to record.gameId)),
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
