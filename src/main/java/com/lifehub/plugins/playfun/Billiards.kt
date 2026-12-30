package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 复古桌球（标准 8 球）核心引擎。
 *
 * 物理模拟在全屏 60fps Canvas 舞台执行（120Hz 子步弹性碰撞 + 库边反弹 + 袋口吸力 + 智能几何 AI），
 * 每杆球静止后通过 `commit` token 持久化盘面并通过热点联机同步给对手，保证双端 100% 零漂移一致。
 */
class BilliardsEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class BallState(
        val id: Int, // 0 = 母球, 1..7 = 全色, 8 = 黑八, 9..15 = 花色
        val x: Float,
        val y: Float,
        val pocketed: Boolean = false,
    )

    @Serializable
    data class ShotVector(
        val angle: Float = 0f,
        val power: Float = 0f,
        val cueX: Float = CUE_START_X,
        val cueY: Float = CUE_START_Y,
    )

    @Serializable
    data class CommitPayload(
        val balls: List<BallState>,
        val turn: Int,
        val p0Group: Int,
        val p1Group: Int,
        val ballInHand: Boolean,
        val breakDone: Boolean,
        val outcome: Int,
        val shot: ShotVector? = null,
        val event: String = "",
    )

    @Serializable
    data class Board(
        val balls: List<BallState> = emptyList(),
        val turn: Int = 0, // 0 = 先手(玩家1/房主), 1 = 后手(玩家2/AI/客机)
        val p0Group: Int = GROUP_NONE,
        val p1Group: Int = GROUP_NONE,
        val ballInHand: Boolean = false,
        val breakDone: Boolean = false,
        val outcome: Int = -1, // -1 进行中 / 0 先手胜 / 1 后手胜
        val revision: Int = 0,
        val lastToken: String = "",
        val lastShot: ShotVector? = null,
        val lastEvent: String = "拖动台面瞄准，下拉右侧球杆蓄力开球",
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = 8

    override fun boardLabel(boardSize: Int): String = "标准 8 球"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val board = Board(
            balls = buildInitialRack(seed),
            turn = 0,
            lastEvent = "拖动台面瞄准，下拉球杆蓄力开球",
        )
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = 8,
            localSide = localSide,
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
        if (action == PLAYFUN_ACTION_UNDO) return handleUndo(state, nowMillis)
        if (action == PLAYFUN_ACTION_TAP) return handleCommit(state, params, nowMillis)
        return GameStepResult(state, changed = false)
    }

    private fun handleUndo(state: GameStateEnvelope, nowMillis: Long): GameStepResult {
        if (state.mode == GameMode.LAN_2P) {
            return GameStepResult(state, changed = false, message = "双人热点模式不支持悔杆")
        }
        val prevJson = state.undoJson ?: return GameStepResult(state, changed = false, message = "没有可撤销的出杆")
        val prev = runCatching { playFunJson.decodeFromString<Board>(prevJson) }.getOrNull()
            ?: return GameStepResult(state, changed = false)
        return GameStepResult(
            state = state.copy(
                finished = prev.outcome >= 0,
                result = outcomeResult(prev.outcome, state.localSide),
                steps = (state.steps - 1).coerceAtLeast(0),
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(prev.copy(revision = prev.revision + 1, lastShot = null)),
                undoJson = null,
            ),
            changed = true,
        )
    }

    private fun handleCommit(
        state: GameStateEnvelope,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        if (board.outcome >= 0) return GameStepResult(state, changed = false)
        if (params["kind"] != "commit") return GameStepResult(state, changed = false)

        val actor = params["actor"].orEmpty()
        if (state.mode == GameMode.LAN_2P && board.turn != state.localSide) {
            return GameStepResult(state, changed = false, message = "请等待对手击球")
        }
        if (state.mode == GameMode.SINGLE && board.turn == 1 && actor != "ai") {
            return GameStepResult(state, changed = false)
        }

        val token = params["payload"].orEmpty()
        val next = applyCommitToken(board, token) ?: return GameStepResult(state, changed = false)
        val saveUndo = if (state.mode == GameMode.SINGLE && board.turn == 1) {
            state.undoJson
        } else {
            playFunJson.encodeToString(board)
        }
        val finished = next.outcome >= 0
        val result = outcomeResult(next.outcome, state.localSide)
        return GameStepResult(
            state = state.copy(
                score = countPocketedForSide(next, 0),
                maxTile = countPocketedForSide(next, 1),
                steps = state.steps + 1,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                finished = finished,
                result = result,
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(next),
                undoJson = saveUndo,
            ),
            changed = true,
        )
    }

    override fun applyRemoteMove(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        if (board.outcome >= 0) return GameStepResult(state, changed = false)
        val next = applyCommitToken(board, token) ?: return GameStepResult(state, changed = false)
        val finished = next.outcome >= 0
        return GameStepResult(
            state = state.copy(
                score = countPocketedForSide(next, 0),
                maxTile = countPocketedForSide(next, 1),
                steps = state.steps + 1,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                finished = finished,
                result = outcomeResult(next.outcome, state.localSide),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(next),
                undoJson = null,
            ),
            changed = true,
        )
    }

    override fun lastMoveToken(state: GameStateEnvelope): String = decodeBoard(state).lastToken

    override fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData {
        val board = decodeBoard(state)
        return PluginMotionBoardData(
            rows = 1,
            cols = 1,
            revision = board.revision,
            locked = board.outcome >= 0,
            subtitle = board.lastEvent,
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        val turnLabel = when {
            board.outcome == 0 -> "玩家 1 胜"
            board.outcome == 1 -> if (state.mode == GameMode.SINGLE) "AI 胜" else "玩家 2 胜"
            board.turn == 0 -> "玩家 1 击球"
            state.mode == GameMode.SINGLE -> "AI 瞄准中"
            else -> "玩家 2 击球"
        }
        return listOf(
            PluginMetric(label = "回合", value = turnLabel),
            PluginMetric(label = "杆数", value = state.steps.toString()),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        return mapOf(
            "billiardsState" to playFunJson.encodeToString(board),
            "billiardsMode" to mode.name.lowercase(),
            "billiardsLocalSide" to state.localSide.toString(),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val p0 = countPocketedForSide(board, 0)
        val p1 = countPocketedForSide(board, 1)
        val note = when (state.mode) {
            GameMode.SINGLE -> "单人 AI · 进袋 $p0:$p1"
            GameMode.LOCAL_2P -> "同屏双人 · 进袋 $p0:$p1"
            GameMode.LAN_2P -> "热点联机 · 进袋 $p0:$p1"
        }
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: outcomeResult(board.outcome, state.localSide) ?: HistoryResult.FINISHED,
            score = p0,
            maxTile = p1,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = note,
            boardSize = 8,
            statsKey = STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id }
        val wins = scoped.count { it.result == HistoryResult.WIN }
        val losses = scoped.count { it.result == HistoryResult.LOSE }
        return listOf(
            PlayFunStat(BOARD_STAT_WINS, "胜局", wins.toString(), PluginDataTone.POSITIVE),
            PlayFunStat(BOARD_STAT_LOSSES, "负局", losses.toString()),
            PlayFunStat(BOARD_STAT_PLAYS, "总场次", scoped.size.toString()),
        )
    }

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }
            .getOrElse { Board(balls = buildInitialRack(state.seed)) }

    private fun applyCommitToken(board: Board, token: String): Board? {
        if (token.isBlank()) return null
        val payload = runCatching { playFunJson.decodeFromString<CommitPayload>(token) }.getOrNull()
            ?: return null
        if (payload.balls.size != 16) return null
        val ids = payload.balls.map { it.id }.toSet()
        if (ids.size != 16 || !ids.containsAll((0..15).toList())) return null
        val cleanBalls = payload.balls.map { b ->
            b.copy(
                x = b.x.coerceIn(BALL_R, TABLE_W - BALL_R),
                y = b.y.coerceIn(BALL_R, TABLE_H - BALL_R),
            )
        }
        return board.copy(
            balls = cleanBalls,
            turn = payload.turn.coerceIn(0, 1),
            p0Group = payload.p0Group.coerceIn(0, 2),
            p1Group = payload.p1Group.coerceIn(0, 2),
            ballInHand = payload.ballInHand,
            breakDone = payload.breakDone,
            outcome = payload.outcome.coerceIn(-1, 1),
            revision = board.revision + 1,
            lastToken = token,
            lastShot = payload.shot,
            lastEvent = payload.event.ifBlank { board.lastEvent },
        )
    }

    private fun outcomeResult(outcome: Int, localSide: Int): HistoryResult? = when (outcome) {
        0 -> if (localSide == 0) HistoryResult.WIN else HistoryResult.LOSE
        1 -> if (localSide == 1) HistoryResult.WIN else HistoryResult.LOSE
        else -> null
    }

    private fun countPocketedForSide(board: Board, side: Int): Int {
        val group = if (side == 0) board.p0Group else board.p1Group
        return when (group) {
            GROUP_SOLIDS -> board.balls.count { it.id in 1..7 && it.pocketed }
            GROUP_STRIPES -> board.balls.count { it.id in 9..15 && it.pocketed }
            else -> 0
        }
    }

    companion object {
        const val TABLE_W = 920f
        const val TABLE_H = 460f
        const val BALL_R = 13.5f
        const val CUE_START_X = 230f
        const val CUE_START_Y = 230f
        const val RACK_APEX_X = 664f
        const val RACK_APEX_Y = 230f

        const val GROUP_NONE = 0
        const val GROUP_SOLIDS = 1
        const val GROUP_STRIPES = 2
        const val STATS_KEY = "billiards"

        /**
         * 标准 8 球三角开球阵型：
         * - 8 号黑球严格位于第 3 排正中（索引 4）；
         * - 第 5 排左右底角（索引 10 与 14）一实一花；
         * - 其余 12 颗球按 seed 确定性随机排布。
         */
        fun buildInitialRack(seed: Long): List<BallState> {
            val rng = Random(seed)
            val solids = (1..7).toMutableList().shuffled(rng).toMutableList()
            val stripes = (9..15).toMutableList().shuffled(rng).toMutableList()
            val cornerSolid = solids.removeAt(0)
            val cornerStripe = stripes.removeAt(0)
            val pool = (solids + stripes).shuffled(rng).toMutableList()

            val rackIds = IntArray(15)
            rackIds[4] = 8
            if (rng.nextBoolean()) {
                rackIds[10] = cornerSolid
                rackIds[14] = cornerStripe
            } else {
                rackIds[10] = cornerStripe
                rackIds[14] = cornerSolid
            }
            var pi = 0
            for (i in 0 until 15) {
                if (rackIds[i] == 0) rackIds[i] = pool[pi++]
            }

            val result = mutableListOf(BallState(id = 0, x = CUE_START_X, y = CUE_START_Y, pocketed = false))
            val gap = BALL_R * 2f + 0.6f
            val dx = gap * (sqrt(3f) / 2f)
            var idx = 0
            for (row in 0 until 5) {
                val x = RACK_APEX_X + row * dx
                val startY = RACK_APEX_Y - (row * gap) / 2f
                for (col in 0..row) {
                    val y = startY + col * gap
                    result += BallState(id = rackIds[idx++], x = x, y = y, pocketed = false)
                }
            }
            return result
        }
    }
}
