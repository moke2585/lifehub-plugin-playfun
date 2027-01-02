package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginAction
import com.lifehub.pluginapi.PluginActionContext
import com.lifehub.pluginapi.PluginActionResult
import com.lifehub.pluginapi.PluginConfirmDialog
import com.lifehub.pluginapi.PluginDataAction
import com.lifehub.pluginapi.PluginDataItem
import com.lifehub.pluginapi.PluginDataResult
import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginPageDataContext

internal fun PlayFunPlugin.historyFilter(context: PluginActionContext): PluginActionResult {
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

internal fun PlayFunPlugin.historyReplay(context: PluginActionContext): PluginActionResult {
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

internal fun PlayFunPlugin.historyDelete(context: PluginActionContext): PluginActionResult {
    val storage = storageOrNull(context) ?: return failure("需要存储授权")
    val id = context.request.params["id"].orEmpty().trim()
    if (id.isBlank()) return failure("缺少记录 id")
    return if (PlayFunStore.deleteHistory(storage, id)) {
        okRefresh(SOURCE_HISTORY, message = "已删除记录")
    } else {
        failure("记录不存在或已删除")
    }
}

internal fun PlayFunPlugin.historyItem(record: HistoryRecord, withActions: Boolean = true): PluginDataItem {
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

internal fun PlayFunPlugin.loadHistory(context: PluginPageDataContext): PluginDataResult {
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

internal fun PlayFunPlugin.settingsSave(context: PluginActionContext): PluginActionResult {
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

internal fun PlayFunPlugin.settingsClearHistory(context: PluginActionContext): PluginActionResult {
    val storage = storageOrNull(context) ?: return failure("需要存储授权")
    PlayFunStore.clearHistory(storage)
    return okRefresh(SOURCE_SETTINGS, message = "历史记录已清空")
}

internal fun PlayFunPlugin.loadSettings(context: PluginPageDataContext): PluginDataResult {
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
