package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import com.lifehub.pluginapi.PluginMotionItem
import com.lifehub.pluginapi.PluginMotionLayout
import com.lifehub.pluginapi.PluginMotionShape
import com.lifehub.pluginapi.PluginMotionStyle
import com.lifehub.pluginapi.PluginMotionTone
import kotlin.math.abs
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

internal const val GOMOKU_SIZE = 12
internal const val GOMOKU_CELLS = GOMOKU_SIZE * GOMOKU_SIZE
internal const val GOMOKU_STATS_KEY = "gomoku_12x12"
internal val GOMOKU_EMPTY_CELLS: String = ".".repeat(GOMOKU_CELLS)

/**
 * 五子棋盘面：`cells` 为 144 格字符串（`.` 空 / `X` 黑先手 / `O` 白后手），
 * `winCells` 记录连成五子的格子用于高亮，`lastCell` 用于新子弹出与落点标记。
 */
@Serializable
internal data class GomokuBoardState(
    val cells: String = GOMOKU_EMPTY_CELLS,
    /** 0 黑（先手）/ 1 白（后手）。 */
    val turn: Int = 0,
    val lastCell: Int = -1,
    val winCells: List<Int> = emptyList(),
    /** -1 进行中；0 黑胜；1 白胜；2 和棋。 */
    val outcome: Int = -1,
    val revision: Int = 0,
)

/**
 * 《五子棋》玩法引擎：12×12 棋盘，落子后横/竖/斜任一方向连成五子（含长连）即胜；
 * 单人人机对战（攻防启发式 AI）与双人热点回合制联机（只同步 `row,col` 落子坐标）。
 */
class GomokuEngine(
    override val definition: GameDefinition,
) : PlayFunGameEngine {

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override val hasBoardSizeOption: Boolean = false

    override fun sanitizeBoardSize(value: Int): Int = GOMOKU_SIZE

    override fun boardLabel(boardSize: Int): String = "12×12"

    override fun singleActiveKey(boardSize: Int): String = definition.id

    override fun detailStatsKey(boardSize: Int): String = GOMOKU_STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope = GameStateEnvelope(
        gameId = definition.id,
        mode = options.playFunMode(definition.defaultMode),
        seed = seed,
        startedAt = nowMillis,
        boardJson = playFunJson.encodeToString(GomokuBoardState()),
        boardSize = GOMOKU_SIZE,
        localSide = options.playFunLocalSide(),
        lastActiveAt = nowMillis,
    )

    override fun handleAction(
        state: GameStateEnvelope,
        action: String,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult = when (action) {
        PLAYFUN_ACTION_TAP -> tap(state, params, nowMillis)
        PLAYFUN_ACTION_UNDO -> undo(state, nowMillis)
        else -> GameStepResult(state, changed = false, message = "不支持的操作：$action")
    }

    override fun lastMoveToken(state: GameStateEnvelope): String? {
        val board = decodeGomokuBoard(state.boardJson) ?: return null
        if (board.lastCell !in 0 until GOMOKU_CELLS) return null
        return "${board.lastCell / GOMOKU_SIZE},${board.lastCell % GOMOKU_SIZE}"
    }

    override fun applyRemoteMove(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false, message = "对局已结束")
        val board = decodeGomokuBoard(state.boardJson)
            ?: return GameStepResult(state, changed = false, message = "棋盘数据无效")
        val actor = 1 - state.localSide
        if (board.outcome != -1) return GameStepResult(state, changed = false, message = "对局已结束")
        if (board.turn != actor) return GameStepResult(state, changed = false, message = "当前不是对手回合")
        val parts = token.split(',').map { it.trim().toIntOrNull() }
        if (parts.size != 2 || parts.any { it == null }) {
            return GameStepResult(state, changed = false, message = "落子指令无效")
        }
        val row = parts[0]!!
        val col = parts[1]!!
        if (row !in 0 until GOMOKU_SIZE || col !in 0 until GOMOKU_SIZE) {
            return GameStepResult(state, changed = false, message = "落子指令越界")
        }
        val idx = row * GOMOKU_SIZE + col
        if (board.cells[idx] != '.') return GameStepResult(state, changed = false, message = "这里已经有棋子了")
        val applied = place(board, idx, actor)
        val result = outcomeResult(applied.outcome, state.localSide)
        val next = state.copy(
            finished = applied.outcome != -1,
            result = result,
            steps = state.steps + 1,
            elapsedMs = accumulateElapsedMs(state, nowMillis),
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(applied),
        )
        return GameStepResult(next, changed = true, message = finishMessage(applied.outcome, state.localSide))
    }

    override fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData {
        val board = decodeGomokuBoard(state.boardJson) ?: GomokuBoardState()
        val cells = board.cells
        val localSide = state.localSide.coerceIn(0, 1)
        val winCells = board.winCells.toSet()
        val items = ArrayList<PluginMotionItem>(48)
        for (idx in 0 until GOMOKU_CELLS) {
            val ch = cells[idx]
            if (ch == '.') continue
            val side = if (ch == 'X') 0 else 1
            val won = idx in winCells
            val isLast = idx == board.lastCell
            items.add(
                PluginMotionItem(
                    id = "s$idx",
                    row = idx / GOMOKU_SIZE,
                    col = idx % GOMOKU_SIZE,
                    shape = PluginMotionShape.CIRCLE,
                    label = if (side == 0) "黑" else "白",
                    artAsset = stoneAsset(side, isLast = isLast, won = won),
                    tone = when {
                        won -> PluginMotionTone.POSITIVE
                        side == 0 -> PluginMotionTone.NEUTRAL
                        else -> PluginMotionTone.SECONDARY
                    },
                    level = when {
                        won -> 12
                        isLast -> 10
                        else -> 0
                    },
                    zIndex = when {
                        won -> 5
                        isLast -> 2
                        else -> 1
                    },
                    spawned = isLast,
                    merged = won,
                    interactive = true,
                ),
            )
        }
        return PluginMotionBoardData(
            layout = PluginMotionLayout.GRID,
            rows = GOMOKU_SIZE,
            cols = GOMOKU_SIZE,
            items = items,
            subtitle = boardSubtitle(state, board, localSide),
            revision = board.revision,
            defaultMotion = PluginMotionStyle.SPRING,
            defaultDurationMs = 160,
            backgroundAsset = BOARD_ASSET,
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeGomokuBoard(state.boardJson) ?: GomokuBoardState()
        val result = if (state.finished) state.result else outcomeResult(board.outcome, state.localSide)
        return listOf(
            PluginMetric(
                label = "状态",
                value = boardStatusText(board.turn, state.localSide, result),
                tone = when (result) {
                    HistoryResult.WIN -> PluginDataTone.POSITIVE
                    HistoryResult.LOSE -> PluginDataTone.NEGATIVE
                    else -> PluginDataTone.NEUTRAL
                },
            ),
            PluginMetric(label = "步数", value = state.steps.toString()),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeGomokuBoard(state.boardJson) ?: GomokuBoardState()
        val result = state.result
            ?: outcomeResult(board.outcome, state.localSide)
            ?: HistoryResult.FINISHED
        val note = when {
            board.outcome == -1 -> ""
            board.outcome == 2 -> "棋盘已满和棋"
            board.outcome == state.localSide -> "五子连珠"
            else -> "对手五子连珠"
        }
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = result,
            score = 0,
            maxTile = 0,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt().coerceAtLeast(0),
            note = note,
            boardSize = GOMOKU_SIZE,
            statsKey = GOMOKU_STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> =
        boardStatsFor(records, definition.id, statsKey.ifBlank { GOMOKU_STATS_KEY })

    // ---------------------------------------------------------------------
    // 交互：落子 / 撤销
    // ---------------------------------------------------------------------

    private fun tap(state: GameStateEnvelope, params: Map<String, String>, nowMillis: Long): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false, message = "对局已结束")
        val row = params["row"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        val col = params["col"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        if (row !in 0 until GOMOKU_SIZE || col !in 0 until GOMOKU_SIZE) {
            return GameStepResult(state, changed = false)
        }
        val board = decodeGomokuBoard(state.boardJson)
            ?: return GameStepResult(state, changed = false, message = "棋盘数据无效")
        val actor = state.localSide.coerceIn(0, 1)
        if (board.outcome != -1) return GameStepResult(state, changed = false, message = "对局已结束")
        if (board.turn != actor) return GameStepResult(state, changed = false, message = "还没轮到你落子")
        val idx = row * GOMOKU_SIZE + col
        if (board.cells[idx] != '.') return GameStepResult(state, changed = false, message = "这里已经有棋子了")

        val snapshot = UndoSnapshot(
            boardJson = state.boardJson,
            score = state.score,
            maxTile = state.maxTile,
            steps = state.steps,
        )
        var current = place(board, idx, actor)
        var newSteps = state.steps + 1
        if (current.outcome == -1 && state.mode == GameMode.SINGLE) {
            val aiSide = 1 - actor
            val aiCell = chooseAiMove(current.cells, aiSide, state.seed, newSteps)
            if (aiCell in 0 until GOMOKU_CELLS) {
                current = place(current, aiCell, aiSide)
                newSteps += 1
            }
        }
        val finished = current.outcome != -1
        val result = outcomeResult(current.outcome, actor)
        val next = state.copy(
            finished = finished,
            result = result,
            steps = newSteps,
            elapsedMs = accumulateElapsedMs(state, nowMillis),
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(current),
            undoJson = playFunJson.encodeToString(snapshot),
        )
        return GameStepResult(
            next,
            changed = true,
            message = finishMessage(current.outcome, actor),
        )
    }

    private fun undo(state: GameStateEnvelope, nowMillis: Long): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false, message = "对局已结束，无法撤销")
        val raw = state.undoJson ?: return GameStepResult(state, changed = false, message = "没有可撤销的操作")
        val snapshot = runCatching { playFunJson.decodeFromString<UndoSnapshot>(raw) }.getOrNull()
            ?: return GameStepResult(state, changed = false, message = "撤销记录已失效")
        val current = decodeGomokuBoard(state.boardJson) ?: GomokuBoardState()
        val restoredRaw = decodeGomokuBoard(snapshot.boardJson)
            ?: return GameStepResult(state, changed = false, message = "撤销记录已失效")
        val restored = restoredRaw.copy(
            outcome = -1,
            winCells = emptyList(),
            revision = current.revision + 1,
        )
        val next = state.copy(
            finished = false,
            result = null,
            score = snapshot.score,
            maxTile = snapshot.maxTile,
            steps = snapshot.steps,
            elapsedMs = accumulateElapsedMs(state, nowMillis),
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(restored),
            undoJson = null,
        )
        return GameStepResult(next, changed = true)
    }

    private fun finishMessage(outcome: Int, localSide: Int): String? = when {
        outcome == -1 -> null
        outcome == 2 -> "棋盘已满，和棋"
        outcome == localSide -> "五子连珠，获胜！"
        else -> "对手连成五子，落败"
    }

    private fun boardSubtitle(state: GameStateEnvelope, board: GomokuBoardState, localSide: Int): String =
        buildString {
            append(definition.name)
            append(" 12×12")
            if (state.mode == GameMode.SINGLE) {
                append(" · 人机对战 · 你执黑先行")
            } else {
                append(if (localSide == 0) " · 你执黑（先手）" else " · 你执白（后手）")
            }
            val result = if (state.finished) state.result else outcomeResult(board.outcome, localSide)
            when (result) {
                HistoryResult.WIN -> append(" · 你赢了")
                HistoryResult.LOSE -> append(" · 你输了")
                HistoryResult.FINISHED -> append(" · 和棋")
                null -> if (board.turn == localSide) append(" · 轮到你落子") else append(" · 等待对手落子")
            }
        }

    private fun place(board: GomokuBoardState, idx: Int, side: Int): GomokuBoardState {
        val cells = board.cells.toCharArray()
        cells[idx] = if (side == 0) 'X' else 'O'
        val line = findWinLine(cells, idx, side)
        val outcome = when {
            line.size >= 5 -> side
            cells.none { it == '.' } -> 2
            else -> -1
        }
        return board.copy(
            cells = cells.concatToString(),
            turn = 1 - side,
            lastCell = idx,
            winCells = line,
            outcome = outcome,
            revision = board.revision + 1,
        )
    }

    internal fun decodeBoard(state: GameStateEnvelope): GomokuBoardState? = decodeGomokuBoard(state.boardJson)

    companion object {
        const val STATS_KEY = GOMOKU_STATS_KEY
        const val BOARD_ASSET = "art/board_gomoku.png"

        internal fun stoneAsset(side: Int, isLast: Boolean, won: Boolean): String {
            val prefix = if (side == 0) "art/gomoku_black" else "art/gomoku_white"
            return when {
                won -> "${prefix}_win.png"
                isLast -> "${prefix}_last.png"
                else -> "$prefix.png"
            }
        }

        private val DIRECTIONS = arrayOf(
            intArrayOf(0, 1),
            intArrayOf(1, 0),
            intArrayOf(1, 1),
            intArrayOf(1, -1),
        )

        /** 以 [idx] 为起点在四个方向查找五连（含长连），返回连线格子；未成形返回空列表。 */
        internal fun findWinLine(cells: CharArray, idx: Int, side: Int): List<Int> {
            val stone = if (side == 0) 'X' else 'O'
            if (idx !in cells.indices || cells[idx] != stone) return emptyList()
            for ((dr, dc) in DIRECTIONS) {
                val line = ArrayList<Int>(5)
                line.add(idx)
                var r = idx / GOMOKU_SIZE + dr
                var c = idx % GOMOKU_SIZE + dc
                while (r in 0 until GOMOKU_SIZE && c in 0 until GOMOKU_SIZE && cells[r * GOMOKU_SIZE + c] == stone) {
                    line.add(r * GOMOKU_SIZE + c)
                    r += dr
                    c += dc
                }
                r = idx / GOMOKU_SIZE - dr
                c = idx % GOMOKU_SIZE - dc
                while (r in 0 until GOMOKU_SIZE && c in 0 until GOMOKU_SIZE && cells[r * GOMOKU_SIZE + c] == stone) {
                    line.add(r * GOMOKU_SIZE + c)
                    r -= dr
                    c -= dc
                }
                if (line.size >= 5) return line
            }
            return emptyList()
        }
    }

    // ---------------------------------------------------------------------
    // 人机 AI：先取胜/挡四，再按攻防形态打分（活四/冲四/活三/活二 + 中心偏好）
    // ---------------------------------------------------------------------

    private fun chooseAiMove(cellsStr: String, aiSide: Int, seed: Long, steps: Int): Int {
        val cells = cellsStr.toCharArray()
        val humanSide = 1 - aiSide
        val empties = ArrayList<Int>(GOMOKU_CELLS)
        for (idx in 0 until GOMOKU_CELLS) {
            if (cells[idx] == '.') empties.add(idx)
        }
        if (empties.isEmpty()) return -1
        if (empties.size == GOMOKU_CELLS) return (GOMOKU_SIZE / 2) * GOMOKU_SIZE + GOMOKU_SIZE / 2

        // 1) 自己能连成五子：直接获胜。
        for (idx in empties) {
            if (makesFive(cells, idx, aiSide)) return idx
        }
        // 2) 对手下一步能连成五子：必须堵（多个成五点无法全堵时堵第一个）。
        for (idx in empties) {
            if (makesFive(cells, idx, humanSide)) return idx
        }
        // 3) 启发式：周围 2 格内有棋子的空点里选攻防综合最优。
        val rng = Random(seed xor (steps * 0x9E3779B9L))
        val candidates = empties.filter { nearStone(cells, it, 2) }.ifEmpty { empties }
        val center = (GOMOKU_SIZE - 1) / 2.0
        var bestCell = candidates.first()
        var bestScore = Double.NEGATIVE_INFINITY
        for (idx in candidates) {
            val attack = scorePlacement(cells, idx, aiSide)
            val defense = scorePlacement(cells, idx, humanSide)
            val row = idx / GOMOKU_SIZE
            val col = idx % GOMOKU_SIZE
            val centerBonus = 8.0 - (abs(row - center) + abs(col - center))
            // 防守双活三/冲四活三等必杀组合时权重略高于普通进攻，避免漏防。
            val score = attack + defense * 1.05 + centerBonus + rng.nextDouble() * 0.5
            if (score > bestScore) {
                bestScore = score
                bestCell = idx
            }
        }
        return bestCell
    }

    private fun makesFive(cells: CharArray, idx: Int, side: Int): Boolean {
        if (cells[idx] != '.') return false
        val stone = if (side == 0) 'X' else 'O'
        cells[idx] = stone
        val won = findWinLine(cells, idx, side).size >= 5
        cells[idx] = '.'
        return won
    }

    private fun nearStone(cells: CharArray, idx: Int, radius: Int): Boolean {
        val row = idx / GOMOKU_SIZE
        val col = idx % GOMOKU_SIZE
        for (dr in -radius..radius) {
            for (dc in -radius..radius) {
                if (dr == 0 && dc == 0) continue
                val r = row + dr
                val c = col + dc
                if (r in 0 until GOMOKU_SIZE && c in 0 until GOMOKU_SIZE && cells[r * GOMOKU_SIZE + c] != '.') {
                    return true
                }
            }
        }
        return false
    }

    /** 假设 [side] 在 [idx] 落子，按四个方向的连子长度与开放端打分。 */
    private fun scorePlacement(cells: CharArray, idx: Int, side: Int): Double {
        val stone = if (side == 0) 'X' else 'O'
        if (cells[idx] != '.') return 0.0
        cells[idx] = stone
        var total = 0.0
        var openFourCount = 0
        var halfFourCount = 0
        var openThreeCount = 0
        val row = idx / GOMOKU_SIZE
        val col = idx % GOMOKU_SIZE
        for ((dr, dc) in DIRECTIONS) {
            var count = 1
            var openEnds = 0
            for (sign in intArrayOf(1, -1)) {
                var r = row + dr * sign
                var c = col + dc * sign
                while (r in 0 until GOMOKU_SIZE && c in 0 until GOMOKU_SIZE && cells[r * GOMOKU_SIZE + c] == stone) {
                    count += 1
                    r += dr * sign
                    c += dc * sign
                }
                if (r in 0 until GOMOKU_SIZE && c in 0 until GOMOKU_SIZE && cells[r * GOMOKU_SIZE + c] == '.') {
                    openEnds += 1
                }
            }
            if (count == 4 && openEnds == 2) openFourCount += 1
            if (count == 4 && openEnds == 1) halfFourCount += 1
            if (count == 3 && openEnds == 2) openThreeCount += 1
            total += when {
                count >= 5 -> 1_000_000.0
                count == 4 -> if (openEnds == 2) 120_000.0 else if (openEnds == 1) 14_000.0 else 0.0
                count == 3 -> if (openEnds == 2) 10_000.0 else if (openEnds == 1) 900.0 else 0.0
                count == 2 -> if (openEnds == 2) 650.0 else if (openEnds == 1) 80.0 else 0.0
                count == 1 -> if (openEnds == 2) 40.0 else 8.0
                else -> 0.0
            }
        }
        // 多方向组合杀型加分：双冲四、冲四活三、双活三。
        val totalFour = openFourCount + halfFourCount
        if (totalFour >= 2) total += 180_000.0
        else if (totalFour >= 1 && openThreeCount >= 1) total += 150_000.0
        else if (openThreeCount >= 2) total += 80_000.0
        cells[idx] = '.'
        return total
    }
}

internal fun decodeGomokuBoard(raw: String): GomokuBoardState? {
    if (raw.isBlank()) return null
    val decoded = runCatching { playFunJson.decodeFromString<GomokuBoardState>(raw) }.getOrNull()
        ?: return null
    if (decoded.cells.length != GOMOKU_CELLS) return null
    if (decoded.cells.any { it != '.' && it != 'X' && it != 'O' }) return null
    return decoded.copy(
        turn = decoded.turn.coerceIn(0, 1),
        lastCell = decoded.lastCell.coerceIn(-1, GOMOKU_CELLS - 1),
        winCells = decoded.winCells.filter { it in 0 until GOMOKU_CELLS }.take(16),
        outcome = decoded.outcome.coerceIn(-1, 2),
        revision = decoded.revision.coerceAtLeast(0),
    )
}
