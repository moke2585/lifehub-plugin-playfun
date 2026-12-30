package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 双人微操合集 · 桌游角斗场（Duel Arena）引擎。
 *
 * 内置 4 款 20 秒快节奏同屏面对面微操小局（西部枪手、极速拔河、坦克弹射、抢分拍手），
 * 支持五局三胜锦标赛模式或任选单局，支持同屏双人（LOCAL_2P）与单人挑战 AI（SINGLE）。
 */
class DuelArenaEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class Board(
        val playMode: String = MODE_LOCAL_2P,
        val revision: Int = 0,
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.RACE

    override fun sanitizeBoardSize(value: Int): Int = 4

    override fun boardLabel(boardSize: Int): String = "4 款微操 · 五局三胜"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.LOCAL_2P)
        val playMode = if (mode == GameMode.SINGLE) MODE_SINGLE else MODE_LOCAL_2P
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = 4,
            localSide = 0,
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(Board(playMode = playMode)),
        )
    }

    override fun handleAction(
        state: GameStateEnvelope,
        action: String,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult = GameStepResult(state, changed = false)

    override fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData {
        val board = decodeBoard(state)
        return PluginMotionBoardData(
            rows = 1,
            cols = 1,
            revision = board.revision,
            locked = false,
            subtitle = if (board.playMode == MODE_SINGLE) "单人挑战 AI · 4 款快节奏微操" else "同屏面对面 · 五局三胜角斗场",
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        return listOf(
            PluginMetric(
                label = "模式",
                value = if (board.playMode == MODE_SINGLE) "单人 AI" else "同屏双人",
            ),
            PluginMetric(label = "赛制", value = "五局三胜"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        return mapOf("duel_mode" to board.playMode)
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft = HistoryDraft(
        gameId = definition.id,
        mode = state.mode,
        category = definition.category,
        result = state.result ?: HistoryResult.FINISHED,
        score = state.score,
        maxTile = 3,
        steps = state.steps,
        durationSec = (state.elapsedMs / 1000L).toInt(),
        note = "双人微操角斗场",
        boardSize = 4,
        statsKey = STATS_KEY,
    )

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id }
        val wins = scoped.count { it.result == HistoryResult.WIN }
        val localCount = scoped.count { it.mode == GameMode.LOCAL_2P }
        return listOf(
            PlayFunStat(BOARD_STAT_WINS, "胜局", wins.toString(), PluginDataTone.POSITIVE),
            PlayFunStat("local_plays", "同屏对决", localCount.toString()),
            PlayFunStat(BOARD_STAT_PLAYS, "总场次", scoped.size.toString()),
        )
    }

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    companion object {
        const val MODE_SINGLE = "single"
        const val MODE_LOCAL_2P = "local_2p"
        const val STATS_KEY = "duelarena"
    }
}
