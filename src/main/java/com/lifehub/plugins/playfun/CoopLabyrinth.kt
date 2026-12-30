package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 冰火双子迷宫（Fire & Water Co-op Labyrinth）引擎。
 *
 * 10 关手工打磨的双人协作机关神殿：
 * - 火娃（红）无惧岩浆但怕深水，水娃（蓝）无惧深水但怕岩浆，毒沼双方均不可触碰；
 * - 支持踩压板联动开关门、推动石箱永久压住机关或填平毒沼搭桥；
 * - 支持同屏双摇杆协作（LOCAL_2P）与单人一键切换双控（SINGLE）。
 */
class CoopLabyrinthEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class Board(
        val playMode: String = MODE_LOCAL_2P,
        val revision: Int = 0,
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.RACE

    override fun sanitizeBoardSize(value: Int): Int = TOTAL_LEVELS

    override fun boardLabel(boardSize: Int): String = "$TOTAL_LEVELS 关协作神殿"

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
            boardSize = TOTAL_LEVELS,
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
            subtitle = if (board.playMode == MODE_SINGLE) "单人双控 · 切换冰火双子协作闯关" else "同屏双人协作 · 配合踩机关推石箱抵达神殿门",
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        return listOf(
            PluginMetric(
                label = "模式",
                value = if (board.playMode == MODE_SINGLE) "单人双控" else "同屏协作",
            ),
            PluginMetric(label = "关卡", value = "共 $TOTAL_LEVELS 关"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        return mapOf("coop_mode" to board.playMode)
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft = HistoryDraft(
        gameId = definition.id,
        mode = state.mode,
        category = definition.category,
        result = state.result ?: HistoryResult.WIN,
        score = state.score,
        maxTile = TOTAL_LEVELS,
        steps = state.steps,
        durationSec = (state.elapsedMs / 1000L).toInt(),
        note = "冰火双子迷宫通关",
        boardSize = TOTAL_LEVELS,
        statsKey = STATS_KEY,
    )

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id }
        val cleared = scoped.count { it.result == HistoryResult.WIN }
        val bestLevel = scoped.maxOfOrNull { it.score } ?: 0
        return listOf(
            PlayFunStat(BOARD_STAT_WINS, "通关次数", cleared.toString(), PluginDataTone.POSITIVE),
            PlayFunStat("best_level", "最高抵达", if (bestLevel > 0) "第 $bestLevel 关" else "-"),
            PlayFunStat(BOARD_STAT_PLAYS, "总挑战", scoped.size.toString()),
        )
    }

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    companion object {
        const val MODE_SINGLE = "single"
        const val MODE_LOCAL_2P = "local_2p"
        const val TOTAL_LEVELS = 10
        const val STATS_KEY = "cooplabyrinth"
    }
}
