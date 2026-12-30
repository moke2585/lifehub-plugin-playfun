package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 桌上冰球（Air Hockey）引擎：
 * 60fps 多点触控物理引擎运行在全屏 HTML5 Canvas 舞台，本引擎负责模式（同屏双人 / 单人 AI）、
 * 局数与难度偏好、历史战绩汇总与统计展示。
 */
class AirHockeyEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class Board(
        val playMode: String = MODE_LOCAL_2P,
        val targetScore: Int = DEFAULT_TARGET_SCORE,
        val aiLevel: Int = 2,
        val p1Score: Int = 0,
        val p2Score: Int = 0,
        val winner: Int = -1,
        val revision: Int = 0,
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.RACE

    override fun sanitizeBoardSize(value: Int): Int = DEFAULT_TARGET_SCORE

    override fun boardLabel(boardSize: Int): String = "${DEFAULT_TARGET_SCORE} 分制"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.LOCAL_2P)
        val playMode = if (mode == GameMode.SINGLE) MODE_SINGLE else MODE_LOCAL_2P
        val target = options["targetScore"]?.toIntOrNull()?.takeIf { it in TARGET_SCORES } ?: DEFAULT_TARGET_SCORE
        val aiLevel = options["aiLevel"]?.toIntOrNull()?.coerceIn(1, 3) ?: 2
        val board = Board(
            playMode = playMode,
            targetScore = target,
            aiLevel = aiLevel,
        )
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = target,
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
    ): GameStepResult {
        val board = decodeBoard(state)
        if (action == ACTION_CONFIG) {
            val nextMode = params["playMode"]?.takeIf { it == MODE_SINGLE || it == MODE_LOCAL_2P } ?: board.playMode
            val nextTarget = params["targetScore"]?.toIntOrNull()?.takeIf { it in TARGET_SCORES } ?: board.targetScore
            val nextAi = params["aiLevel"]?.toIntOrNull()?.coerceIn(1, 3) ?: board.aiLevel
            val updated = board.copy(
                playMode = nextMode,
                targetScore = nextTarget,
                aiLevel = nextAi,
                p1Score = 0,
                p2Score = 0,
                winner = -1,
                revision = board.revision + 1,
            )
            val envMode = if (nextMode == MODE_SINGLE) GameMode.SINGLE else GameMode.LOCAL_2P
            return GameStepResult(
                state = state.copy(
                    mode = envMode,
                    boardSize = nextTarget,
                    finished = false,
                    result = null,
                    boardJson = playFunJson.encodeToString(updated),
                    lastActiveAt = nowMillis,
                ),
                changed = true,
            )
        }
        return GameStepResult(state, changed = false)
    }

    override fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData {
        val board = decodeBoard(state)
        val modeDesc = if (board.playMode == MODE_SINGLE) {
            val aiLabel = when (board.aiLevel) {
                1 -> "新手 AI"
                3 -> "大师 AI"
                else -> "街机 AI"
            }
            "单人挑战 · $aiLabel · ${board.targetScore} 分制"
        } else {
            "同屏面对面双人 · 平放桌面各守一端 · ${board.targetScore} 分制"
        }
        return PluginMotionBoardData(
            rows = 1,
            cols = 1,
            revision = board.revision,
            locked = false,
            subtitle = modeDesc,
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
            PluginMetric(label = "赛制", value = "${board.targetScore} 分制"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        return mapOf(
            "airhockeyState" to playFunJson.encodeToString(board),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val note = if (board.playMode == MODE_SINGLE) {
            "单人 AI · ${board.p1Score}:${board.p2Score}"
        } else {
            "同屏双人 · 蓝方 ${board.p1Score}:${board.p2Score} 红方"
        }
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: HistoryResult.FINISHED,
            score = state.score,
            maxTile = board.targetScore,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = note,
            boardSize = board.targetScore,
            statsKey = STATS_KEY,
        )
    }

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
        const val ACTION_CONFIG = "config"
        const val DEFAULT_TARGET_SCORE = 7
        val TARGET_SCORES = setOf(5, 7, 11)
        const val STATS_KEY = "airhockey"
    }
}
