package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 光轨竞速（Tron 光轮 + 贪吃蛇双模式实时街机竞技场）引擎。
 *
 * 60fps 实时光轨碰撞、护盾破壁、加速与 BFS 领地 AI 运行在全屏 Canvas 舞台，
 * 本引擎负责模式偏好、历史战绩汇总与统计展示。
 */
class LightcycleEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class Board(
        val playMode: String = MODE_LOCAL_2P,
        val ruleMode: String = RULE_TRON,
        val targetWins: Int = DEFAULT_TARGET_WINS,
        val revision: Int = 0,
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.RACE

    override fun sanitizeBoardSize(value: Int): Int = DEFAULT_TARGET_WINS

    override fun boardLabel(boardSize: Int): String = "五局三胜"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.LOCAL_2P)
        val playMode = if (mode == GameMode.SINGLE) MODE_SINGLE else MODE_LOCAL_2P
        val board = Board(playMode = playMode)
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = DEFAULT_TARGET_WINS,
            localSide = 0,
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(board),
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
            subtitle = if (board.playMode == MODE_SINGLE) "单人 BFS 领地 AI 对决" else "同屏面对面双键转向围杀",
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        return listOf(
            PluginMetric(label = "模式", value = if (board.playMode == MODE_SINGLE) "单人 AI" else "同屏双人"),
            PluginMetric(label = "赛制", value = "先胜 ${board.targetWins} 局"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        return mapOf(
            "lightcycleState" to playFunJson.encodeToString(board),
            "lightcycleMode" to mode.name.lowercase(),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft = HistoryDraft(
        gameId = definition.id,
        mode = state.mode,
        category = definition.category,
        result = state.result ?: HistoryResult.FINISHED,
        score = state.score,
        maxTile = state.maxTile,
        steps = state.steps,
        durationSec = (state.elapsedMs / 1000L).toInt(),
        note = if (state.mode == GameMode.SINGLE) "单人 AI · ${state.score}:${state.maxTile}" else "同屏双人 · ${state.score}:${state.maxTile}",
        boardSize = DEFAULT_TARGET_WINS,
        statsKey = STATS_KEY,
    )

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id }
        val wins = scoped.count { it.result == HistoryResult.WIN }
        val localCount = scoped.count { it.mode == GameMode.LOCAL_2P }
        return listOf(
            PlayFunStat(BOARD_STAT_WINS, "胜局", wins.toString(), PluginDataTone.POSITIVE),
            PlayFunStat("local_plays", "同屏对局", localCount.toString()),
            PlayFunStat(BOARD_STAT_PLAYS, "总场次", scoped.size.toString()),
        )
    }

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    companion object {
        const val MODE_SINGLE = "single"
        const val MODE_LOCAL_2P = "local_2p"
        const val RULE_TRON = "tron"
        const val RULE_SNAKE = "snake"
        const val DEFAULT_TARGET_WINS = 3
        const val STATS_KEY = "lightcycle"
    }
}
