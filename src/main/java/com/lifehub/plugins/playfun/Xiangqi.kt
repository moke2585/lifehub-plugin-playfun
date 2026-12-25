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

internal const val XIANGQI_ROWS = 10
internal const val XIANGQI_COLS = 9
internal const val XIANGQI_CELLS = XIANGQI_ROWS * XIANGQI_COLS
internal const val XIANGQI_STATS_KEY = "xiangqi"

/**
 * 初始局面（90 格，第 0 行黑方底线、第 9 行红方底线）：
 * 大写为红方（K 帅 / A 仕 / B 相 / N 马 / R 车 / C 炮 / P 兵），小写为黑方，`.` 为空格。
 */
internal const val XIANGQI_INITIAL_CELLS =
    "rnbakabnr" +
        "........." +
        ".c.....c." +
        "p.p.p.p.p" +
        "........." +
        "........." +
        "P.P.P.P.P" +
        ".C.....C." +
        "........." +
        "RNBAKABNR"

internal val XIANGQI_INITIAL_IDS: List<Int> = run {
    var nextId = 1
    XIANGQI_INITIAL_CELLS.map { ch -> if (ch == '.') 0 else nextId++ }
}

/** 中国象棋盘面：cells 为 90 格棋子字符串，ids 与格子一一对应（0 为空），用于让宿主跟踪同一棋子的位移动画。 */
@Serializable
internal data class XiangqiBoardState(
    val cells: String = XIANGQI_INITIAL_CELLS,
    val ids: List<Int> = XIANGQI_INITIAL_IDS,
    /** 0 红方（先手）/ 1 黑方（后手）。 */
    val turn: Int = 0,
    /** 当前选中格索引；-1 表示未选中。 */
    val selected: Int = -1,
    val lastFrom: Int = -1,
    val lastTo: Int = -1,
    /** -1 进行中；0 红胜；1 黑胜；2 和棋（象棋不存在无子和棋，保留编码）。 */
    val outcome: Int = -1,
    val revision: Int = 0,
)

/**
 * 《中国象棋》玩法引擎：完整走子规则（马腿 / 象眼 / 炮架 / 过河兵 / 九宫 / 飞将 / 将军）、
 * 单人人机对战（浅层搜索 AI）与双人热点回合制联机。
 *
 * 联机只同步每一步的移动 token（`fromRow,fromCol,toRow,toCol`），双方使用同一局面与同一 token 重放，
 * 不传输棋盘；选中高亮属于本地表现，不进入同步。
 */
class XiangqiEngine(
    override val definition: GameDefinition,
) : PlayFunGameEngine {

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override val hasBoardSizeOption: Boolean = false

    override fun sanitizeBoardSize(value: Int): Int = XIANGQI_ROWS

    override fun boardLabel(boardSize: Int): String = "9×10"

    override fun singleActiveKey(boardSize: Int): String = definition.id

    override fun detailStatsKey(boardSize: Int): String = XIANGQI_STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope = GameStateEnvelope(
        gameId = definition.id,
        mode = options.playFunMode(definition.defaultMode),
        seed = seed,
        startedAt = nowMillis,
        boardJson = playFunJson.encodeToString(XiangqiBoardState()),
        boardSize = XIANGQI_ROWS,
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
        val board = decodeXiangqiBoard(state.boardJson) ?: return null
        if (board.lastFrom !in 0 until XIANGQI_CELLS || board.lastTo !in 0 until XIANGQI_CELLS) return null
        return "${board.lastFrom / XIANGQI_COLS},${board.lastFrom % XIANGQI_COLS}," +
            "${board.lastTo / XIANGQI_COLS},${board.lastTo % XIANGQI_COLS}"
    }

    override fun applyRemoteMove(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false, message = "对局已结束")
        val board = decodeXiangqiBoard(state.boardJson)
            ?: return GameStepResult(state, changed = false, message = "棋盘数据无效")
        val actor = 1 - state.localSide
        if (board.turn != actor) return GameStepResult(state, changed = false, message = "当前不是对手回合")
        val parts = token.split(',').map { it.trim().toIntOrNull() }
        if (parts.size != 4 || parts.any { it == null }) {
            return GameStepResult(state, changed = false, message = "移动指令无效")
        }
        val fromRow = parts[0]!!
        val fromCol = parts[1]!!
        val toRow = parts[2]!!
        val toCol = parts[3]!!
        if (fromRow !in 0 until XIANGQI_ROWS || fromCol !in 0 until XIANGQI_COLS ||
            toRow !in 0 until XIANGQI_ROWS || toCol !in 0 until XIANGQI_COLS
        ) {
            return GameStepResult(state, changed = false, message = "移动指令越界")
        }
        val from = fromRow * XIANGQI_COLS + fromCol
        val to = toRow * XIANGQI_COLS + toCol
        if (board.cells[from] == '.' || sideOfPiece(board.cells[from]) != actor) {
            return GameStepResult(state, changed = false, message = "移动指令无效")
        }
        if (!isLegalMoveFor(board.cells.toCharArray(), from, to, actor)) {
            return GameStepResult(state, changed = false, message = "移动指令不合法")
        }
        val applied = applyMove(board, from, to)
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
        val board = decodeXiangqiBoard(state.boardJson)
            ?: XiangqiBoardState()
        val cells = board.cells
        val localSide = state.localSide.coerceIn(0, 1)
        val ongoing = board.outcome == -1 && !state.finished
        val selected = if (ongoing && board.selected in 0 until XIANGQI_CELLS && board.turn == localSide) {
            board.selected
        } else {
            -1
        }
        val targets = if (selected >= 0) {
            legalMovesFrom(cells, board.turn)
                .filter { it / 100 == selected }
                .map { it % 100 }
                .toSet()
        } else {
            emptySet()
        }
        val captureTargets = targets.filter { cells[it] != '.' }.toSet()
        val checkedKingIdx = if (ongoing && isKingInCheck(cells.toCharArray(), board.turn)) {
            findKing(cells.toCharArray(), board.turn)
        } else {
            -1
        }
        val items = ArrayList<PluginMotionItem>(38)

        // 上一步起止位置提示：起点为空格时绘制轻量虚位圆圈，方便看清 AI / 对手刚才移动的棋子。
        if (board.lastFrom in 0 until XIANGQI_CELLS &&
            cells[board.lastFrom] == '.' &&
            board.lastFrom !in targets
        ) {
            items.add(
                PluginMotionItem(
                    id = "last-from",
                    row = board.lastFrom / XIANGQI_COLS,
                    col = board.lastFrom % XIANGQI_COLS,
                    shape = PluginMotionShape.ROUNDED_RECT,
                    label = "○",
                    tone = PluginMotionTone.SECONDARY,
                    level = 4,
                    zIndex = 0,
                    interactive = true,
                ),
            )
        }

        // 空格落点提示：可点击（itemAction 同样携带 row/col），既提供落点反馈又不遮挡空格的 cellAction。
        targets.filter { cells[it] == '.' }.forEach { idx ->
            items.add(
                PluginMotionItem(
                    id = "hint-$idx",
                    row = idx / XIANGQI_COLS,
                    col = idx % XIANGQI_COLS,
                    shape = PluginMotionShape.ROUNDED_RECT,
                    label = "·",
                    tone = PluginMotionTone.POSITIVE,
                    level = 4,
                    zIndex = 1,
                    interactive = true,
                ),
            )
        }

        for (idx in 0 until XIANGQI_CELLS) {
            val ch = cells[idx]
            if (ch == '.') continue
            val side = sideOfPiece(ch)
            val pieceId = board.ids.getOrElse(idx) { 0 }.takeIf { it > 0 } ?: (idx + 1000)
            val isSelected = idx == selected
            val canCapture = idx in captureTargets
            val isLastTo = idx == board.lastTo
            val isCheckedKing = idx == checkedKingIdx
            items.add(
                PluginMotionItem(
                    id = "p$pieceId",
                    row = idx / XIANGQI_COLS,
                    col = idx % XIANGQI_COLS,
                    shape = PluginMotionShape.CIRCLE,
                    label = displayName(ch),
                    subLabel = when {
                        isSelected -> "已选"
                        canCapture -> "可吃"
                        isCheckedKing -> "将军"
                        else -> ""
                    },
                    artAsset = pieceAsset(ch),
                    tone = when {
                        isSelected -> PluginMotionTone.PRIMARY
                        canCapture || isCheckedKing -> PluginMotionTone.NEGATIVE
                        isLastTo -> PluginMotionTone.SECONDARY
                        side == 0 -> PluginMotionTone.NEGATIVE
                        else -> PluginMotionTone.NEUTRAL
                    },
                    level = when {
                        isSelected || canCapture || isCheckedKing -> 12
                        isLastTo -> 10
                        else -> 0
                    },
                    zIndex = when {
                        isSelected -> 6
                        isCheckedKing -> 5
                        canCapture -> 4
                        isLastTo -> 4
                        else -> 3
                    },
                    merged = isSelected || isCheckedKing,
                    interactive = true,
                ),
            )
        }
        return PluginMotionBoardData(
            layout = PluginMotionLayout.GRID,
            rows = XIANGQI_ROWS,
            cols = XIANGQI_COLS,
            items = items,
            subtitle = boardSubtitle(state, board, localSide),
            revision = board.revision,
            defaultMotion = PluginMotionStyle.SLIDE,
            defaultDurationMs = 220,
            backgroundAsset = BOARD_ASSET,
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeXiangqiBoard(state.boardJson) ?: XiangqiBoardState()
        val result = if (state.finished) state.result else outcomeResult(board.outcome, state.localSide)
        val status = boardStatusText(board.turn, state.localSide, result)
        return listOf(
            PluginMetric(
                label = "状态",
                value = status,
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
        val board = decodeXiangqiBoard(state.boardJson) ?: XiangqiBoardState()
        val result = state.result
            ?: outcomeResult(board.outcome, state.localSide)
            ?: HistoryResult.FINISHED
        val note = when {
            board.outcome == -1 -> ""
            board.outcome == 2 -> "和棋"
            board.outcome == state.localSide -> "将死对手"
            else -> "被对手将死"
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
            boardSize = XIANGQI_ROWS,
            statsKey = XIANGQI_STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> =
        boardStatsFor(records, definition.id, statsKey.ifBlank { XIANGQI_STATS_KEY })

    // ---------------------------------------------------------------------
    // 交互：点选 / 走子 / 撤销
    // ---------------------------------------------------------------------

    private fun tap(state: GameStateEnvelope, params: Map<String, String>, nowMillis: Long): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false, message = "对局已结束")
        val row = params["row"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        val col = params["col"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        if (row !in 0 until XIANGQI_ROWS || col !in 0 until XIANGQI_COLS) {
            return GameStepResult(state, changed = false)
        }
        val board = decodeXiangqiBoard(state.boardJson)
            ?: return GameStepResult(state, changed = false, message = "棋盘数据无效")
        val actor = state.localSide.coerceIn(0, 1)
        if (board.outcome != -1) return GameStepResult(state, changed = false, message = "对局已结束")
        if (board.turn != actor) return GameStepResult(state, changed = false, message = "还没轮到你走棋")
        val idx = row * XIANGQI_COLS + col
        val cells = board.cells.toCharArray()
        val piece = cells[idx]

        if (piece != '.' && sideOfPiece(piece) == actor) {
            val nextSelected = if (board.selected == idx) -1 else idx
            val nextBoard = board.copy(selected = nextSelected, revision = board.revision + 1)
            return GameStepResult(state.withBoard(nextBoard), changed = true)
        }
        val selected = board.selected
        if (selected !in 0 until XIANGQI_CELLS) {
            return GameStepResult(
                state,
                changed = false,
                message = if (piece == '.') "请先选择要走的棋子" else "请先选择自己的棋子",
            )
        }
        if (!isLegalMoveFor(cells, selected, idx, actor)) {
            return GameStepResult(state, changed = false, message = "这个棋子不能走到这里")
        }
        val snapshot = UndoSnapshot(
            boardJson = state.boardJson,
            score = state.score,
            maxTile = state.maxTile,
            steps = state.steps,
        )
        var current = applyMove(board, selected, idx)
        var newSteps = state.steps + 1
        if (current.outcome == -1 && state.mode == GameMode.SINGLE) {
            // 人机对战：玩家（先手）走完后由 AI 执后手回应；AI 走完若将死玩家则判定落败。
            val aiSide = 1 - actor
            val aiMove = chooseMove(current.cells, aiSide, state.seed, newSteps)
            if (aiMove != null) {
                current = applyMove(current, aiMove / 100, aiMove % 100)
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
        val current = decodeXiangqiBoard(state.boardJson) ?: XiangqiBoardState()
        val restoredRaw = decodeXiangqiBoard(snapshot.boardJson)
            ?: return GameStepResult(state, changed = false, message = "撤销记录已失效")
        val restored = restoredRaw.copy(
            selected = -1,
            lastFrom = -1,
            lastTo = -1,
            outcome = -1,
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
        outcome == 2 -> "和棋"
        outcome == localSide -> "将死对手，获胜！"
        else -> "被对手将死，落败"
    }

    private fun boardSubtitle(state: GameStateEnvelope, board: XiangqiBoardState, localSide: Int): String =
        buildString {
            append(definition.name)
            if (state.mode == GameMode.SINGLE) {
                append(" · 人机对战 · 你执红先行")
            } else {
                append(if (localSide == 0) " · 你执红方（先手）" else " · 你执黑方（后手）")
            }
            val result = if (state.finished) state.result else outcomeResult(board.outcome, localSide)
            when {
                result == HistoryResult.WIN -> append(" · 你赢了")
                result == HistoryResult.LOSE -> append(" · 你输了")
                result == HistoryResult.FINISHED -> append(" · 和棋")
                board.outcome == -1 && isKingInCheck(board.cells.toCharArray(), board.turn) -> append(" · 将军！")
                board.turn == localSide -> append(" · 轮到你走棋")
                else -> append(" · 等待对手走棋")
            }
        }

    // ---------------------------------------------------------------------
    // 棋盘规则
    // ---------------------------------------------------------------------

    private fun GameStateEnvelope.withBoard(board: XiangqiBoardState): GameStateEnvelope =
        copy(boardJson = playFunJson.encodeToString(board))

    internal fun decodeBoard(state: GameStateEnvelope): XiangqiBoardState? =
        decodeXiangqiBoard(state.boardJson)

    internal fun legalMovesForTest(cells: String, side: Int): List<Int> = legalMovesFrom(cells, side)

    private fun applyMove(board: XiangqiBoardState, from: Int, to: Int): XiangqiBoardState {
        val cells = board.cells.toCharArray()
        val ids = board.ids.toMutableList()
        cells[to] = cells[from]
        cells[from] = '.'
        ids[to] = ids.getOrElse(from) { 0 }
        ids[from] = 0
        val mover = board.turn
        val nextTurn = 1 - mover
        val nextCells = cells.concatToString()
        val outcome = if (!hasLegalMove(nextCells, nextTurn)) mover else -1
        return board.copy(
            cells = nextCells,
            ids = ids,
            turn = nextTurn,
            selected = -1,
            lastFrom = from,
            lastTo = to,
            outcome = outcome,
            revision = board.revision + 1,
        )
    }

    /** 从 [cells] 出发，[side] 方的全部合法着法；编码为 `from * 100 + to`。 */
    internal fun legalMovesFrom(cells: String, side: Int): List<Int> {
        if (cells.length != XIANGQI_CELLS) return emptyList()
        return legalMovesFrom(cells.toCharArray(), side)
    }

    /** 原地 CharArray 合法着法生成，避免搜索循环中频繁分配 String。 */
    private fun legalMovesFrom(arr: CharArray, side: Int): List<Int> {
        if (arr.size != XIANGQI_CELLS) return emptyList()
        if (findKing(arr, side) < 0) return emptyList()
        val result = ArrayList<Int>(48)
        for (move in pseudoMoves(arr, side)) {
            val from = move / 100
            val to = move % 100
            val captured = arr[to]
            arr[to] = arr[from]
            arr[from] = '.'
            val legal = !isKingInCheck(arr, side)
            arr[from] = arr[to]
            arr[to] = captured
            if (legal) result.add(move)
        }
        return result
    }

    private fun hasLegalMove(cells: String, side: Int): Boolean = legalMovesFrom(cells, side).isNotEmpty()

    private fun pseudoMoves(cells: CharArray, side: Int): List<Int> {
        val moves = ArrayList<Int>(48)
        fun add(from: Int, to: Int) {
            moves.add(from * 100 + to)
        }
        fun canLand(to: Int): Boolean = cells[to] == '.' || sideOfPiece(cells[to]) != side

        for (from in 0 until XIANGQI_CELLS) {
            val piece = cells[from]
            if (piece == '.' || sideOfPiece(piece) != side) continue
            val row = from / XIANGQI_COLS
            val col = from % XIANGQI_COLS
            when (piece.uppercaseChar()) {
                'K' -> for ((dr, dc) in ORTHO) {
                    val nr = row + dr
                    val nc = col + dc
                    if (inPalace(side, nr, nc)) {
                        val to = nr * XIANGQI_COLS + nc
                        if (canLand(to)) add(from, to)
                    }
                }

                'A' -> for ((dr, dc) in DIAGONAL) {
                    val nr = row + dr
                    val nc = col + dc
                    if (inPalace(side, nr, nc)) {
                        val to = nr * XIANGQI_COLS + nc
                        if (canLand(to)) add(from, to)
                    }
                }

                'B' -> for ((dr, dc) in DIAGONAL) {
                    val nr = row + dr * 2
                    val nc = col + dc * 2
                    if (!inBoard(nr, nc) || !ownHalf(side, nr)) continue
                    val eye = (row + dr) * XIANGQI_COLS + (col + dc)
                    if (cells[eye] != '.') continue
                    val to = nr * XIANGQI_COLS + nc
                    if (canLand(to)) add(from, to)
                }

                'N' -> for ((dr, dc) in KNIGHT) {
                    val nr = row + dr
                    val nc = col + dc
                    if (!inBoard(nr, nc)) continue
                    val legRow = if (abs(dr) == 2) row + dr / 2 else row
                    val legCol = if (abs(dc) == 2) col + dc / 2 else col
                    if (cells[legRow * XIANGQI_COLS + legCol] != '.') continue
                    val to = nr * XIANGQI_COLS + nc
                    if (canLand(to)) add(from, to)
                }

                'R' -> for ((dr, dc) in ORTHO) {
                    var nr = row + dr
                    var nc = col + dc
                    while (inBoard(nr, nc)) {
                        val to = nr * XIANGQI_COLS + nc
                        val target = cells[to]
                        if (target == '.') {
                            add(from, to)
                        } else {
                            if (sideOfPiece(target) != side) add(from, to)
                            break
                        }
                        nr += dr
                        nc += dc
                    }
                }

                'C' -> for ((dr, dc) in ORTHO) {
                    var nr = row + dr
                    var nc = col + dc
                    var screened = false
                    while (inBoard(nr, nc)) {
                        val to = nr * XIANGQI_COLS + nc
                        val target = cells[to]
                        if (!screened) {
                            if (target == '.') {
                                add(from, to)
                            } else {
                                screened = true
                            }
                        } else if (target != '.') {
                            if (sideOfPiece(target) != side) add(from, to)
                            break
                        }
                        nr += dr
                        nc += dc
                    }
                }

                'P' -> {
                    val forward = if (side == 0) -1 else 1
                    val fr = row + forward
                    if (inBoard(fr, col)) {
                        val to = fr * XIANGQI_COLS + col
                        if (canLand(to)) add(from, to)
                    }
                    if (crossedRiver(side, row)) {
                        for (dc in intArrayOf(-1, 1)) {
                            val nc = col + dc
                            if (!inBoard(row, nc)) continue
                            val to = row * XIANGQI_COLS + nc
                            if (canLand(to)) add(from, to)
                        }
                    }
                }
            }
        }
        return moves
    }

    private fun isLegalMoveFor(cells: CharArray, from: Int, to: Int, side: Int): Boolean {
        if (from !in 0 until XIANGQI_CELLS || to !in 0 until XIANGQI_CELLS) return false
        if (cells[from] == '.' || sideOfPiece(cells[from]) != side) return false
        if (cells[to] != '.' && sideOfPiece(cells[to]) == side) return false
        if (pseudoMoves(cells, side).none { it == from * 100 + to }) return false
        val captured = cells[to]
        cells[to] = cells[from]
        cells[from] = '.'
        val legal = !isKingInCheck(cells, side)
        cells[from] = cells[to]
        cells[to] = captured
        return legal
    }

    private fun isKingInCheck(cells: CharArray, side: Int): Boolean {
        val king = findKing(cells, side)
        if (king < 0) return true
        val kr = king / XIANGQI_COLS
        val kc = king % XIANGQI_COLS
        val enemy = 1 - side

        // 车 / 炮 / 飞将：沿四条正交射线扫描第一个与第二个棋子。
        for ((dr, dc) in ORTHO) {
            var r = kr + dr
            var c = kc + dc
            var screen = 0
            while (inBoard(r, c)) {
                val ch = cells[r * XIANGQI_COLS + c]
                if (ch != '.') {
                    val pieceSide = sideOfPiece(ch)
                    val type = ch.uppercaseChar()
                    if (screen == 0) {
                        if (pieceSide == enemy) {
                            if (type == 'R') return true
                            if (type == 'K') {
                                if (c == kc) return true
                                if (r == kr && abs(c - kc) == 1) return true
                            }
                        }
                        screen = 1
                    } else {
                        if (pieceSide == enemy && type == 'C') return true
                        break
                    }
                }
                r += dr
                c += dc
            }
        }

        // 马：反推可能的马位并检查马腿。
        for ((dr, dc) in KNIGHT) {
            val nr = kr + dr
            val nc = kc + dc
            if (!inBoard(nr, nc)) continue
            val ch = cells[nr * XIANGQI_COLS + nc]
            if (ch == '.' || sideOfPiece(ch) != enemy || ch.uppercaseChar() != 'N') continue
            val legRow = if (abs(dr) == 2) nr - dr / 2 else nr
            val legCol = if (abs(dc) == 2) nc - dc / 2 else nc
            if (cells[legRow * XIANGQI_COLS + legCol] == '.') return true
        }

        // 兵 / 卒：正面一格 + 过河后的左右一格。
        val pawn = if (enemy == 0) 'P' else 'p'
        val forward = if (enemy == 0) -1 else 1
        val behindRow = kr - forward
        if (inBoard(behindRow, kc) && cells[behindRow * XIANGQI_COLS + kc] == pawn) return true
        if (crossedRiver(enemy, kr)) {
            for (dc in intArrayOf(-1, 1)) {
                val pc = kc + dc
                if (inBoard(kr, pc) && cells[kr * XIANGQI_COLS + pc] == pawn) return true
            }
        }
        return false
    }

    private fun findKing(cells: CharArray, side: Int): Int {
        val king = if (side == 0) 'K' else 'k'
        for (idx in 0 until XIANGQI_CELLS) {
            if (cells[idx] == king) return idx
        }
        return -1
    }

    // ---------------------------------------------------------------------
    // 人机 AI：浅层 alpha-beta（1 层回应），吃子优先排序 + 子力/兵推进评估
    // ---------------------------------------------------------------------

    private fun chooseMove(cellsStr: String, side: Int, seed: Long, steps: Int): Int? {
        val moves = legalMovesFrom(cellsStr, side)
        if (moves.isEmpty()) return null
        val cells = cellsStr.toCharArray()
        val rng = Random(seed xor (steps * 0x9E3779B97F4A7C15UL.toLong()))
        val ordered = moves.shuffled(rng).sortedByDescending { captureGain(cells, it) }
        var bestMove = ordered.first()
        var bestScore = Int.MIN_VALUE
        for (move in ordered) {
            val from = move / 100
            val to = move % 100
            val captured = cells[to]
            cells[to] = cells[from]
            cells[from] = '.'
            val opponent = 1 - side
            val replies = legalMovesFrom(cells, opponent)
            if (replies.isEmpty()) {
                // 对手无合法着法：立即将死/困毙，直接采用。
                cells[from] = cells[to]
                cells[to] = captured
                return move
            }
            val orderedReplies = replies.sortedByDescending { captureGain(cells, it) }
            var worstReply = Int.MAX_VALUE
            for (reply in orderedReplies) {
                val rf = reply / 100
                val rt = reply % 100
                val captured2 = cells[rt]
                cells[rt] = cells[rf]
                cells[rf] = '.'
                var score = evaluate(cells, side)
                if (captured2 != '.') {
                    // 静态回吃修正：仅按对手落子价值的一半偏保守估回吃，避免盲目用高价值子硬换受保护低价值子。
                    if (isSquareAttacked(cells, rt, side)) {
                        score += (pieceValue(cells[rt]) * 0.85).toInt()
                    }
                }
                cells[rf] = cells[rt]
                cells[rt] = captured2
                if (score < worstReply) worstReply = score
                // 对手可以选到让当前着法不如已有最佳的回应的分支，剪枝剩余回应。
                if (worstReply <= bestScore) break
            }
            cells[from] = cells[to]
            cells[to] = captured
            if (worstReply > bestScore) {
                bestScore = worstReply
                bestMove = move
            }
        }
        return bestMove
    }

    /** 某格是否被 [bySide] 方任一棋子攻击（用于人机评估的静态回吃修正，不校验牵制）。 */
    private fun isSquareAttacked(cells: CharArray, idx: Int, bySide: Int): Boolean {
        val row = idx / XIANGQI_COLS
        val col = idx % XIANGQI_COLS
        for ((dr, dc) in ORTHO) {
            var r = row + dr
            var c = col + dc
            var screen = 0
            while (inBoard(r, c)) {
                val ch = cells[r * XIANGQI_COLS + c]
                if (ch != '.') {
                    val pieceSide = sideOfPiece(ch)
                    val type = ch.uppercaseChar()
                    if (screen == 0) {
                        if (pieceSide == bySide) {
                            if (type == 'R') return true
                            if (type == 'K' && (c == col || (r == row && abs(c - col) == 1))) return true
                        }
                        screen = 1
                    } else {
                        if (pieceSide == bySide && type == 'C') return true
                        break
                    }
                }
                r += dr
                c += dc
            }
        }
        for ((dr, dc) in KNIGHT) {
            val nr = row + dr
            val nc = col + dc
            if (!inBoard(nr, nc)) continue
            val ch = cells[nr * XIANGQI_COLS + nc]
            if (ch == '.' || sideOfPiece(ch) != bySide || ch.uppercaseChar() != 'N') continue
            val legRow = if (abs(dr) == 2) nr - dr / 2 else nr
            val legCol = if (abs(dc) == 2) nc - dc / 2 else nc
            if (cells[legRow * XIANGQI_COLS + legCol] == '.') return true
        }
        val pawn = if (bySide == 0) 'P' else 'p'
        val forward = if (bySide == 0) -1 else 1
        val fromRow = row - forward
        if (inBoard(fromRow, col) && cells[fromRow * XIANGQI_COLS + col] == pawn) return true
        if (crossedRiver(bySide, row)) {
            for (dc in intArrayOf(-1, 1)) {
                val pc = col + dc
                if (inBoard(row, pc) && cells[row * XIANGQI_COLS + pc] == pawn) return true
            }
        }
        val advisor = if (bySide == 0) 'A' else 'a'
        for ((dr, dc) in DIAGONAL) {
            val nr = row + dr
            val nc = col + dc
            if (inBoard(nr, nc) && cells[nr * XIANGQI_COLS + nc] == advisor) return true
        }
        val elephant = if (bySide == 0) 'B' else 'b'
        for ((dr, dc) in DIAGONAL) {
            val nr = row + dr * 2
            val nc = col + dc * 2
            if (!inBoard(nr, nc)) continue
            if (cells[nr * XIANGQI_COLS + nc] == elephant &&
                cells[(row + dr) * XIANGQI_COLS + (col + dc)] == '.'
            ) {
                return true
            }
        }
        return false
    }

    private fun captureGain(cells: CharArray, move: Int): Int = pieceValue(cells[move % 100])

    private fun pieceValue(piece: Char): Int = when (piece.uppercaseChar()) {
        'K' -> 10000
        'R' -> 900
        'C' -> 450
        'N' -> 400
        'A' -> 120
        'B' -> 120
        'P' -> 100
        else -> 0
    }

    private fun evaluate(cells: CharArray, side: Int): Int {
        var score = 0
        for (idx in 0 until XIANGQI_CELLS) {
            val ch = cells[idx]
            if (ch == '.') continue
            val pieceSide = sideOfPiece(ch)
            val row = idx / XIANGQI_COLS
            val col = idx % XIANGQI_COLS
            // 从己方视角归一化行号：0 为己方底线，9 为对方底线。
            val relRow = if (pieceSide == 0) 9 - row else row
            val centerDist = abs(col - 4)
            var value = pieceValue(ch)
            value += when (ch.uppercaseChar()) {
                'P' -> {
                    val progress = (relRow - 3).coerceAtLeast(0)
                    val crossBonus = if (relRow >= 5) 28 + (4 - centerDist) * 6 else 0
                    progress * 10 + crossBonus
                }
                'N' -> {
                    // 鼓励马跳向中路和河口，惩罚边线与底角窝心马。
                    val centerBonus = (4 - centerDist) * 8
                    val edgePenalty = if (col == 0 || col == 8) -18 else 0
                    val rankBonus = if (relRow in 2..7) 14 else 0
                    centerBonus + edgePenalty + rankBonus
                }
                'R' -> {
                    // 鼓励车出动、占肋道与巡河/深入敌阵。
                    val outBonus = if (relRow >= 1) 18 else 0
                    val fileBonus = if (col in 2..6) 10 else 0
                    val attackRank = if (relRow in 4..8) 14 else 0
                    outBonus + fileBonus + attackRank
                }
                'C' -> {
                    // 鼓励中炮与巡河炮。
                    val centerFile = if (col == 4) 22 else (4 - centerDist) * 4
                    val rankBonus = if (relRow in 2..6) 10 else 0
                    centerFile + rankBonus
                }
                'A', 'B' -> if (col == 4) 10 else 0
                else -> 0
            }
            score += if (pieceSide == side) value else -value
        }
        return score
    }

    companion object {
        const val STATS_KEY = XIANGQI_STATS_KEY
        const val BOARD_ASSET = "art/board_xiangqi.png"

        private val ORTHO = arrayOf(intArrayOf(-1, 0), intArrayOf(1, 0), intArrayOf(0, -1), intArrayOf(0, 1))
        private val DIAGONAL = arrayOf(intArrayOf(-1, -1), intArrayOf(-1, 1), intArrayOf(1, -1), intArrayOf(1, 1))
        private val KNIGHT = arrayOf(
            intArrayOf(-2, -1), intArrayOf(-2, 1), intArrayOf(2, -1), intArrayOf(2, 1),
            intArrayOf(-1, -2), intArrayOf(1, -2), intArrayOf(-1, 2), intArrayOf(1, 2),
        )

        internal fun sideOfPiece(piece: Char): Int = if (piece in 'A'..'Z') 0 else 1

        private fun inBoard(row: Int, col: Int): Boolean =
            row in 0 until XIANGQI_ROWS && col in 0 until XIANGQI_COLS

        private fun inPalace(side: Int, row: Int, col: Int): Boolean {
            if (col !in 3..5) return false
            return if (side == 0) row in 7..9 else row in 0..2
        }

        private fun ownHalf(side: Int, row: Int): Boolean = if (side == 0) row >= 5 else row <= 4

        private fun crossedRiver(side: Int, row: Int): Boolean = if (side == 0) row <= 4 else row >= 5

        internal fun pieceAsset(piece: Char): String? = when (piece) {
            'K' -> "art/xq_r_k.png"
            'A' -> "art/xq_r_a.png"
            'B' -> "art/xq_r_b.png"
            'N' -> "art/xq_r_n.png"
            'R' -> "art/xq_r_r.png"
            'C' -> "art/xq_r_c.png"
            'P' -> "art/xq_r_p.png"
            'k' -> "art/xq_b_k.png"
            'a' -> "art/xq_b_a.png"
            'b' -> "art/xq_b_b.png"
            'n' -> "art/xq_b_n.png"
            'r' -> "art/xq_b_r.png"
            'c' -> "art/xq_b_c.png"
            'p' -> "art/xq_b_p.png"
            else -> null
        }

        internal fun displayName(piece: Char): String = when (piece) {
            'K' -> "帅"
            'A' -> "仕"
            'B' -> "相"
            'N' -> "马"
            'R' -> "车"
            'C' -> "炮"
            'P' -> "兵"
            'k' -> "将"
            'a' -> "士"
            'b' -> "象"
            'n' -> "马"
            'r' -> "车"
            'c' -> "炮"
            'p' -> "卒"
            else -> ""
        }
    }
}

/** 解码并校正象棋盘面；非法数据返回 null（调用方决定错误处理或回退初始局面）。 */
internal fun decodeXiangqiBoard(raw: String): XiangqiBoardState? {
    if (raw.isBlank()) return null
    val decoded = runCatching { playFunJson.decodeFromString<XiangqiBoardState>(raw) }.getOrNull()
        ?: return null
    if (decoded.cells.length != XIANGQI_CELLS) return null
    val ids = if (decoded.ids.size == XIANGQI_CELLS) decoded.ids else {
        var nextId = 1
        decoded.cells.map { ch -> if (ch == '.') 0 else nextId++ }
    }
    return decoded.copy(
        ids = ids,
        turn = decoded.turn.coerceIn(0, 1),
        selected = decoded.selected.coerceIn(-1, XIANGQI_CELLS - 1),
        lastFrom = decoded.lastFrom.coerceIn(-1, XIANGQI_CELLS - 1),
        lastTo = decoded.lastTo.coerceIn(-1, XIANGQI_CELLS - 1),
        outcome = decoded.outcome.coerceIn(-1, 2),
        revision = decoded.revision.coerceAtLeast(0),
    )
}

internal fun encodeXiangqiBoard(board: XiangqiBoardState): String = playFunJson.encodeToString(board)
