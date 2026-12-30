package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 黑白棋 / 翻转棋（Othello / Reversi）核心引擎。
 *
 * 规则：
 * - 8×8 棋盘，黑方（0）先手，白方（1）后手；初始中心四格交错摆放。
 * - 落子必须在横/竖/斜至少一个方向夹住对手棋子，并将被夹棋子全部翻转。
 * - 若当前执方无合法落点则自动让手；双方均无合法落点或棋盘下满时按棋子总数判胜负（相同为和棋）。
 * - 单人 AI 结合位置权重表（角点优先、避开星位/C位）与行动力评分；支持同屏双人与局域网双机同步。
 */
class OthelloEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class Board(
        /** 64 字符：'.' 空 / 'B' 黑 / 'W' 白 */
        val grid: String = INITIAL_GRID,
        val turn: Int = 0,
        /** -1 未结束 / 0 黑胜 / 1 白胜 / 2 和棋 */
        val outcome: Int = -1,
        val revision: Int = 0,
        val lastRow: Int = -1,
        val lastCol: Int = -1,
        val lastFlipped: List<Int> = emptyList(),
        val lastToken: String = "",
        val passNote: String = "",
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = BOARD_SIZE

    override fun boardLabel(boardSize: Int): String = "${BOARD_SIZE}×${BOARD_SIZE}"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = BOARD_SIZE,
            localSide = localSide,
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(Board()),
        )
    }

    override fun handleAction(
        state: GameStateEnvelope,
        action: String,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        if (action == PLAYFUN_ACTION_UNDO) return handleUndo(state, nowMillis)
        if (action == PLAYFUN_ACTION_TAP) return handleMove(state, params, nowMillis)
        return GameStepResult(state, changed = false)
    }

    private fun handleUndo(state: GameStateEnvelope, nowMillis: Long): GameStepResult {
        if (state.mode == GameMode.LAN_2P) {
            return GameStepResult(state, changed = false, message = "双人热点模式不支持悔棋")
        }
        val prevJson = state.undoJson ?: return GameStepResult(state, changed = false, message = "没有可撤销的步骤")
        val prev = runCatching { playFunJson.decodeFromString<Board>(prevJson) }.getOrNull()
            ?: return GameStepResult(state, changed = false)
        return GameStepResult(
            state = state.copy(
                finished = prev.outcome >= 0,
                result = outcomeResult(prev.outcome, state.localSide),
                steps = (state.steps - 1).coerceAtLeast(0),
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(prev.copy(revision = prev.revision + 1)),
                undoJson = null,
            ),
            changed = true,
        )
    }

    private fun handleMove(
        state: GameStateEnvelope,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        if (board.outcome >= 0) return GameStepResult(state, changed = false)
        if (state.mode == GameMode.SINGLE && board.turn != 0) return GameStepResult(state, changed = false)
        if (state.mode == GameMode.LAN_2P && board.turn != state.localSide) {
            return GameStepResult(state, changed = false, message = "请等待对手落子")
        }

        val r = params["row"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        val c = params["col"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        val undoSnapshot = playFunJson.encodeToString(board)

        var next = applyMove(board, r, c)
            ?: return GameStepResult(state, changed = false, message = "只能落在可翻转对手棋子的高亮格")
        var nextSteps = state.steps + 1

        // 单人模式：若轮到 AI（包括玩家被迫让手后 AI 连续落子），自动执行
        if (state.mode == GameMode.SINGLE) {
            var guard = 0
            while (next.outcome < 0 && next.turn == 1 && guard++ < 8) {
                val aiMove = chooseAiMove(next, Random(state.seed xor (nextSteps * 4099L))) ?: break
                next = applyMove(next, aiMove.first, aiMove.second) ?: break
                nextSteps += 1
            }
        }

        val finished = next.outcome >= 0
        val result = outcomeResult(next.outcome, state.localSide)
        val (bCnt, wCnt) = countDiscs(next.grid)
        return GameStepResult(
            state = state.copy(
                finished = finished,
                result = result,
                score = if (state.localSide == 0) bCnt else wCnt,
                steps = nextSteps,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(next),
                undoJson = if (state.mode == GameMode.LAN_2P) null else undoSnapshot,
            ),
            changed = true,
            message = when {
                finished && next.outcome == 2 -> "平局（黑 $bCnt : 白 $wCnt）"
                finished && state.mode == GameMode.LOCAL_2P ->
                    if (next.outcome == 0) "黑方获胜（$bCnt : $wCnt）" else "白方获胜（$wCnt : $bCnt）"
                finished && result == HistoryResult.WIN -> "胜利（黑 $bCnt : 白 $wCnt）"
                finished && result == HistoryResult.LOSE -> "落败（黑 $bCnt : 白 $wCnt）"
                else -> null
            },
        )
    }

    override fun lastMoveToken(state: GameStateEnvelope): String? =
        decodeBoard(state).lastToken.takeIf { it.isNotBlank() }

    override fun applyRemoteMove(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        if (board.turn == state.localSide) return GameStepResult(state, changed = false)
        val parts = token.split(",")
        if (parts.size != 2) return GameStepResult(state, changed = false)
        val r = parts[0].toIntOrNull() ?: return GameStepResult(state, changed = false)
        val c = parts[1].toIntOrNull() ?: return GameStepResult(state, changed = false)
        val next = applyMove(board, r, c) ?: return GameStepResult(state, changed = false)
        val finished = next.outcome >= 0
        val result = outcomeResult(next.outcome, state.localSide)
        val (bCnt, wCnt) = countDiscs(next.grid)
        return GameStepResult(
            state = state.copy(
                finished = finished,
                result = result,
                score = if (state.localSide == 0) bCnt else wCnt,
                steps = state.steps + 1,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(next),
            ),
            changed = true,
        )
    }

    fun applyMove(board: Board, r: Int, c: Int): Board? {
        if (board.outcome >= 0) return null
        val flips = flippedCells(board.grid, board.turn, r, c)
        if (flips.isEmpty()) return null

        val myChar = if (board.turn == 0) 'B' else 'W'
        val chars = board.grid.toCharArray()
        chars[r * BOARD_SIZE + c] = myChar
        for (idx in flips) chars[idx] = myChar
        val nextGrid = String(chars)

        val opp = 1 - board.turn
        val oppMoves = legalMoves(nextGrid, opp)
        val myMoves = legalMoves(nextGrid, board.turn)

        val nextTurn: Int
        val outcome: Int
        val passNote: String
        when {
            oppMoves.isNotEmpty() -> {
                nextTurn = opp
                outcome = -1
                passNote = ""
            }
            myMoves.isNotEmpty() -> {
                nextTurn = board.turn
                outcome = -1
                passNote = if (opp == 0) "黑方无处可落，白方继续！" else "白方无处可落，黑方继续！"
            }
            else -> {
                nextTurn = board.turn
                val (bCnt, wCnt) = countDiscs(nextGrid)
                outcome = when {
                    bCnt > wCnt -> 0
                    wCnt > bCnt -> 1
                    else -> 2
                }
                passNote = "双方均无合法落点，终局结算"
            }
        }
        return board.copy(
            grid = nextGrid,
            turn = nextTurn,
            outcome = outcome,
            revision = board.revision + 1,
            lastRow = r,
            lastCol = c,
            lastFlipped = flips,
            lastToken = "$r,$c",
            passNote = passNote,
        )
    }

    fun flippedCells(grid: String, side: Int, r: Int, c: Int): List<Int> {
        if (r !in 0 until BOARD_SIZE || c !in 0 until BOARD_SIZE) return emptyList()
        if (grid[r * BOARD_SIZE + c] != '.') return emptyList()
        val myChar = if (side == 0) 'B' else 'W'
        val oppChar = if (side == 0) 'W' else 'B'
        val result = ArrayList<Int>()
        for (dr in -1..1) {
            for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue
                val line = ArrayList<Int>()
                var nr = r + dr
                var nc = c + dc
                while (nr in 0 until BOARD_SIZE && nc in 0 until BOARD_SIZE) {
                    val ch = grid[nr * BOARD_SIZE + nc]
                    if (ch == oppChar) {
                        line.add(nr * BOARD_SIZE + nc)
                        nr += dr
                        nc += dc
                    } else if (ch == myChar) {
                        result.addAll(line)
                        break
                    } else {
                        break
                    }
                }
            }
        }
        return result
    }

    fun legalMoves(grid: String, side: Int): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        for (r in 0 until BOARD_SIZE) {
            for (c in 0 until BOARD_SIZE) {
                if (flippedCells(grid, side, r, c).isNotEmpty()) out.add(r to c)
            }
        }
        return out
    }

    fun countDiscs(grid: String): Pair<Int, Int> {
        var b = 0
        var w = 0
        for (ch in grid) {
            if (ch == 'B') b++ else if (ch == 'W') w++
        }
        return b to w
    }

    private fun chooseAiMove(board: Board, random: Random): Pair<Int, Int>? {
        val moves = legalMoves(board.grid, 1)
        if (moves.isEmpty()) return null
        val emptyCount = board.grid.count { it == '.' }
        var bestMove = moves.first()
        var bestScore = Int.MIN_VALUE
        for ((r, c) in moves) {
            val next = applyMove(board, r, c) ?: continue
            val (bCnt, wCnt) = countDiscs(next.grid)
            val posScore = WEIGHTS[r][c]
            val mobScore = (legalMoves(next.grid, 1).size - legalMoves(next.grid, 0).size) * 6
            val discScore = if (emptyCount <= 12) (wCnt - bCnt) * 10 else (wCnt - bCnt)
            val total = posScore + mobScore + discScore + random.nextInt(4)
            if (total > bestScore) {
                bestScore = total
                bestMove = r to c
            }
        }
        return bestMove
    }

    override fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData {
        val board = decodeBoard(state)
        val (bCnt, wCnt) = countDiscs(board.grid)
        val subtitle = when {
            board.outcome == 2 -> "平局 · 黑 $bCnt : 白 $wCnt"
            board.outcome == 0 -> "黑方胜 · 黑 $bCnt : 白 $wCnt"
            board.outcome == 1 -> "白方胜 · 白 $wCnt : 黑 $bCnt"
            board.passNote.isNotBlank() -> board.passNote
            state.mode == GameMode.LOCAL_2P ->
                if (board.turn == 0) "同屏双人 · 轮到黑方落子" else "同屏双人 · 轮到白方落子"
            state.mode == GameMode.LAN_2P ->
                if (board.turn == state.localSide) "双人热点 · 轮到你落子" else "双人热点 · 等待对手落子"
            else -> "人机对战 · 你执黑先行"
        }
        return PluginMotionBoardData(
            rows = BOARD_SIZE,
            cols = BOARD_SIZE,
            revision = board.revision,
            locked = state.finished || (state.mode == GameMode.LAN_2P && board.turn != state.localSide),
            subtitle = subtitle,
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        val (bCnt, wCnt) = countDiscs(board.grid)
        val status = if (state.mode == GameMode.LOCAL_2P) {
            when (board.outcome) {
                0 -> "黑方胜"
                1 -> "白方胜"
                2 -> "和棋"
                else -> if (board.turn == 0) "黑方回合" else "白方回合"
            }
        } else {
            boardStatusText(board.turn, state.localSide, state.result)
        }
        val tone = when (state.result) {
            HistoryResult.WIN -> PluginDataTone.POSITIVE
            HistoryResult.LOSE -> PluginDataTone.NEGATIVE
            else -> PluginDataTone.NEUTRAL
        }
        return listOf(
            PluginMetric(label = "状态", value = status, tone = tone),
            PluginMetric(label = "比分", value = "黑$bCnt : 白$wCnt"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        val (bCnt, wCnt) = countDiscs(board.grid)
        val canInteract = !state.finished && (
            mode == GameMode.LOCAL_2P ||
                (mode == GameMode.SINGLE && board.turn == 0) ||
                (mode == GameMode.LAN_2P && board.turn == state.localSide)
            )
        val valid = if (canInteract) legalMoves(board.grid, board.turn) else emptyList()
        val canUndo = mode != GameMode.LAN_2P && state.undoJson != null
        return mapOf(
            "ot_meta" to "${board.turn},${state.localSide},${mode.name},${board.outcome}," +
                "${board.revision},$bCnt,$wCnt,${if (canUndo) 1 else 0}",
            "ot_grid" to board.grid,
            "ot_valid" to valid.joinToString(";") { "${it.first},${it.second}" },
            "ot_flipped" to board.lastFlipped.joinToString(";") { "${it / BOARD_SIZE},${it % BOARD_SIZE}" },
            "ot_last" to if (board.lastRow >= 0) "${board.lastRow},${board.lastCol}" else "",
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val (bCnt, wCnt) = countDiscs(board.grid)
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: HistoryResult.FINISHED,
            score = bCnt,
            maxTile = wCnt,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = "黑 $bCnt : 白 $wCnt",
            boardSize = BOARD_SIZE,
            statsKey = STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> =
        boardStatsFor(records, definition.id, STATS_KEY)

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    companion object {
        const val BOARD_SIZE = 8
        const val STATS_KEY = "othello_8x8"

        val INITIAL_GRID: String = buildString {
            for (r in 0 until 8) {
                for (c in 0 until 8) {
                    append(
                        when {
                            (r == 3 && c == 3) || (r == 4 && c == 4) -> 'W'
                            (r == 3 && c == 4) || (r == 4 && c == 3) -> 'B'
                            else -> '.'
                        },
                    )
                }
            }
        }

        private val WEIGHTS = arrayOf(
            intArrayOf(120, -20, 20, 5, 5, 20, -20, 120),
            intArrayOf(-20, -40, -5, -5, -5, -5, -40, -20),
            intArrayOf(20, -5, 15, 3, 3, 15, -5, 20),
            intArrayOf(5, -5, 3, 3, 3, 3, -5, 5),
            intArrayOf(5, -5, 3, 3, 3, 3, -5, 5),
            intArrayOf(20, -5, 15, 3, 3, 15, -5, 20),
            intArrayOf(-20, -40, -5, -5, -5, -5, -40, -20),
            intArrayOf(120, -20, 20, 5, 5, 20, -20, 120),
        )
    }
}
