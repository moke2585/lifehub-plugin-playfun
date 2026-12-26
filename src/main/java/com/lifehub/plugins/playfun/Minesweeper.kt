package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import com.lifehub.pluginapi.PluginMotionItem
import com.lifehub.pluginapi.PluginMotionLayout
import com.lifehub.pluginapi.PluginMotionShape
import com.lifehub.pluginapi.PluginMotionStyle
import com.lifehub.pluginapi.PluginMotionTone
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

internal const val MINESWEEPER_SIZE = 9
internal const val MINESWEEPER_CELLS = MINESWEEPER_SIZE * MINESWEEPER_SIZE
internal const val MINESWEEPER_MINES = 10
internal const val MINESWEEPER_STATS_KEY = "minesweeper_9x9"
internal val MINESWEEPER_EMPTY_GRID = ".".repeat(MINESWEEPER_CELLS)

/**
 * 扫雷盘面：
 * - `mines`：81 格字符串（`*` 地雷 / `.` 安全），首次点击前全为 `.`，首击后布雷并保证首击 3×3 邻域无雷；
 * - `marks`：81 格字符串（`.` 未翻开 / `O` 已翻开 / `F` 已插旗）；
 * - `flagMode`：true 时点击格子为插旗/取消插旗，false 时点击格子为翻开（点已翻开数字触发快速扫雷）；
 * - `explodedCell`：踩中地雷的格子索引；`-1` 表示未踩雷；
 * - `outcome`：`-1` 进行中 / `0` 胜利 / `1` 踩雷失败。
 */
@Serializable
internal data class MinesweeperBoardState(
    val mines: String = MINESWEEPER_EMPTY_GRID,
    val marks: String = MINESWEEPER_EMPTY_GRID,
    val generated: Boolean = false,
    val flagMode: Boolean = false,
    val explodedCell: Int = -1,
    val outcome: Int = -1,
    val revision: Int = 0,
)

/**
 * 《扫雷》玩法引擎：9×9 棋盘 10 颗雷，支持首击安全、BFS 空白连片展开、
 * 翻开/插旗模式切换、点已翻数字自动清周边（Chording）与 1 步撤销。
 */
class MinesweeperEngine(
    override val definition: GameDefinition,
) : PlayFunGameEngine {

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override val hasBoardSizeOption: Boolean = false

    override fun sanitizeBoardSize(value: Int): Int = MINESWEEPER_SIZE

    override fun boardLabel(boardSize: Int): String = "9×9"

    override fun singleActiveKey(boardSize: Int): String = definition.id

    override fun detailStatsKey(boardSize: Int): String = MINESWEEPER_STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope = GameStateEnvelope(
        gameId = definition.id,
        mode = GameMode.SINGLE,
        seed = seed,
        startedAt = nowMillis,
        boardJson = playFunJson.encodeToString(MinesweeperBoardState()),
        boardSize = MINESWEEPER_SIZE,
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
        ACTION_TOGGLE_FLAG -> toggleFlagMode(state)
        else -> GameStepResult(state, changed = false, message = "不支持的操作：$action")
    }

    override fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData {
        val board = decodeMinesweeperBoard(state.boardJson) ?: MinesweeperBoardState()
        val mines = board.mines
        val marks = board.marks
        val items = ArrayList<PluginMotionItem>(MINESWEEPER_CELLS)

        for (idx in 0 until MINESWEEPER_CELLS) {
            val row = idx / MINESWEEPER_SIZE
            val col = idx % MINESWEEPER_SIZE
            val mark = marks[idx]
            val isMine = mines[idx] == '*'

            if (board.outcome == 1 && isMine) {
                val exploded = idx == board.explodedCell
                items.add(
                    PluginMotionItem(
                        id = "c$idx",
                        row = row,
                        col = col,
                        shape = PluginMotionShape.ROUNDED_RECT,
                        label = "💣",
                        tone = PluginMotionTone.NEGATIVE,
                        level = if (exploded) 12 else 6,
                        zIndex = if (exploded) 4 else 2,
                        merged = exploded,
                        interactive = false,
                    ),
                )
                continue
            }

            when (mark) {
                '.' -> {
                    val autoFlag = board.outcome == 0 && isMine
                    items.add(
                        PluginMotionItem(
                            id = "c$idx",
                            row = row,
                            col = col,
                            shape = PluginMotionShape.ROUNDED_RECT,
                            label = if (autoFlag) "🚩" else "",
                            tone = if (autoFlag) PluginMotionTone.POSITIVE else PluginMotionTone.PRIMARY,
                            level = if (autoFlag) 6 else 2,
                            zIndex = 1,
                            interactive = !state.finished,
                        ),
                    )
                }

                'F' -> {
                    val wrongFlag = board.outcome == 1 && !isMine
                    items.add(
                        PluginMotionItem(
                            id = "c$idx",
                            row = row,
                            col = col,
                            shape = PluginMotionShape.ROUNDED_RECT,
                            label = if (wrongFlag) "✕" else "🚩",
                            tone = if (wrongFlag) PluginMotionTone.NEGATIVE else PluginMotionTone.TERTIARY,
                            level = if (wrongFlag) 8 else 6,
                            zIndex = 2,
                            interactive = !state.finished,
                        ),
                    )
                }

                'O' -> {
                    val count = adjacentMines(mines, idx)
                    if (count > 0) {
                        val (tone, level) = numberStyle(count)
                        items.add(
                            PluginMotionItem(
                                id = "c$idx",
                                row = row,
                                col = col,
                                shape = PluginMotionShape.ROUNDED_RECT,
                                label = count.toString(),
                                tone = tone,
                                level = level,
                                zIndex = 0,
                                interactive = !state.finished,
                            ),
                        )
                    }
                }
            }
        }

        val subtitle = buildString {
            append("扫雷 9×9 · ")
            append(MINESWEEPER_MINES)
            append(" 颗雷 · ")
            when (board.outcome) {
                0 -> append("全部排雷成功！")
                1 -> append("踩到地雷了")
                else -> append(if (board.flagMode) "插旗模式（点击标雷）" else "翻开模式（点数字可快扫）")
            }
        }
        return PluginMotionBoardData(
            layout = PluginMotionLayout.GRID,
            rows = MINESWEEPER_SIZE,
            cols = MINESWEEPER_SIZE,
            items = items,
            subtitle = subtitle,
            revision = board.revision,
            defaultMotion = PluginMotionStyle.FADE_SCALE,
            defaultDurationMs = 120,
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeMinesweeperBoard(state.boardJson) ?: MinesweeperBoardState()
        val flags = board.marks.count { it == 'F' }
        val remaining = MINESWEEPER_MINES - flags
        val statusText = when (board.outcome) {
            0 -> "胜利"
            1 -> "踩雷"
            else -> if (board.flagMode) "插旗" else "翻开"
        }
        val statusTone = when (board.outcome) {
            0 -> PluginDataTone.POSITIVE
            1 -> PluginDataTone.NEGATIVE
            else -> if (board.flagMode) PluginDataTone.NEUTRAL else PluginDataTone.POSITIVE
        }
        return listOf(
            PluginMetric(label = "模式", value = statusText, tone = statusTone),
            PluginMetric(label = "剩余雷", value = remaining.toString()),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeMinesweeperBoard(state.boardJson) ?: MinesweeperBoardState()
        val result = state.result ?: when (board.outcome) {
            0 -> HistoryResult.WIN
            1 -> HistoryResult.LOSE
            else -> HistoryResult.FINISHED
        }
        val note = when (board.outcome) {
            0 -> "成功排完 $MINESWEEPER_MINES 颗雷"
            1 -> "踩到地雷"
            else -> ""
        }
        return HistoryDraft(
            gameId = definition.id,
            mode = GameMode.SINGLE,
            category = definition.category,
            result = result,
            score = 0,
            maxTile = 0,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt().coerceAtLeast(0),
            note = note,
            boardSize = MINESWEEPER_SIZE,
            statsKey = MINESWEEPER_STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> =
        boardStatsFor(records, definition.id, statsKey.ifBlank { MINESWEEPER_STATS_KEY })

    // ---------------------------------------------------------------------
    // 交互逻辑
    // ---------------------------------------------------------------------

    private fun toggleFlagMode(state: GameStateEnvelope): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false, message = "对局已结束")
        val board = decodeMinesweeperBoard(state.boardJson) ?: MinesweeperBoardState()
        val toggled = board.copy(flagMode = !board.flagMode, revision = board.revision + 1)
        val msg = if (toggled.flagMode) "已切换为插旗模式 🚩" else "已切换为翻开模式 ⛏️"
        return GameStepResult(
            state = state.copy(boardJson = playFunJson.encodeToString(toggled)),
            changed = true,
            message = msg,
        )
    }

    private fun tap(state: GameStateEnvelope, params: Map<String, String>, nowMillis: Long): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false, message = "对局已结束")
        val row = params["row"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        val col = params["col"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        if (row !in 0 until MINESWEEPER_SIZE || col !in 0 until MINESWEEPER_SIZE) {
            return GameStepResult(state, changed = false)
        }
        var board = decodeMinesweeperBoard(state.boardJson) ?: MinesweeperBoardState()
        if (board.outcome != -1) return GameStepResult(state, changed = false, message = "对局已结束")
        val idx = row * MINESWEEPER_SIZE + col
        val snapshot = UndoSnapshot(
            boardJson = state.boardJson,
            score = state.score,
            maxTile = state.maxTile,
            steps = state.steps,
        )

        if (board.flagMode) {
            val marks = board.marks.toCharArray()
            when (marks[idx]) {
                '.' -> marks[idx] = 'F'
                'F' -> marks[idx] = '.'
                else -> return GameStepResult(state, changed = false)
            }
            val nextBoard = board.copy(marks = marks.concatToString(), revision = board.revision + 1)
            val nextState = state.copy(
                steps = state.steps + 1,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(nextBoard),
                undoJson = playFunJson.encodeToString(snapshot),
            )
            return GameStepResult(nextState, changed = true)
        }

        // 翻开模式：点已插旗格无效；点已翻开数字格触发快速扫雷（Chording）。
        if (board.marks[idx] == 'F') return GameStepResult(state, changed = false, message = "已插旗，切到插旗模式可取消")
        if (!board.generated) {
            board = board.copy(
                mines = generateMines(state.seed, safeIdx = idx),
                generated = true,
            )
        }
        val marks = board.marks.toCharArray()
        val toReveal = ArrayList<Int>()
        if (marks[idx] == 'O') {
            val needed = adjacentMines(board.mines, idx)
            if (needed <= 0) return GameStepResult(state, changed = false)
            val neighbors = neighborsOf(idx)
            val flagged = neighbors.count { marks[it] == 'F' }
            if (flagged != needed) return GameStepResult(state, changed = false)
            neighbors.filter { marks[it] == '.' }.forEach { toReveal.add(it) }
            if (toReveal.isEmpty()) return GameStepResult(state, changed = false)
        } else {
            toReveal.add(idx)
        }

        var exploded = -1
        for (target in toReveal) {
            if (board.mines[target] == '*') {
                exploded = target
                marks[target] = 'O'
                break
            }
            floodReveal(board.mines, marks, target)
        }

        val outcome = when {
            exploded >= 0 -> 1
            isCleared(board.mines, marks) -> 0
            else -> -1
        }
        val nextBoard = board.copy(
            marks = marks.concatToString(),
            explodedCell = exploded,
            outcome = outcome,
            revision = board.revision + 1,
        )
        val result = when (outcome) {
            0 -> HistoryResult.WIN
            1 -> HistoryResult.LOSE
            else -> null
        }
        val nextState = state.copy(
            finished = outcome != -1,
            result = result,
            steps = state.steps + 1,
            elapsedMs = accumulateElapsedMs(state, nowMillis),
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(nextBoard),
            undoJson = playFunJson.encodeToString(snapshot),
        )
        val msg = when (outcome) {
            0 -> "恭喜！全部排雷成功！"
            1 -> "踩到地雷了，可点击撤销或重开"
            else -> null
        }
        return GameStepResult(nextState, changed = true, message = msg)
    }

    private fun undo(state: GameStateEnvelope, nowMillis: Long): GameStepResult {
        val raw = state.undoJson ?: return GameStepResult(state, changed = false, message = "没有可撤销的操作")
        val snapshot = runCatching { playFunJson.decodeFromString<UndoSnapshot>(raw) }.getOrNull()
            ?: return GameStepResult(state, changed = false, message = "撤销记录已失效")
        val current = decodeMinesweeperBoard(state.boardJson) ?: MinesweeperBoardState()
        val restored = decodeMinesweeperBoard(snapshot.boardJson)
            ?: return GameStepResult(state, changed = false, message = "撤销记录已失效")
        val nextBoard = restored.copy(
            explodedCell = -1,
            outcome = -1,
            revision = current.revision + 1,
        )
        val next = state.copy(
            finished = false,
            result = null,
            steps = snapshot.steps,
            elapsedMs = accumulateElapsedMs(state, nowMillis),
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(nextBoard),
            undoJson = null,
        )
        return GameStepResult(next, changed = true, message = "已撤销上一步")
    }

    // ---------------------------------------------------------------------
    // 布雷与展开算法
    // ---------------------------------------------------------------------

    private fun generateMines(seed: Long, safeIdx: Int): String {
        val safeSet = HashSet<Int>(9)
        safeSet.add(safeIdx)
        neighborsOf(safeIdx).forEach { safeSet.add(it) }
        val pool = (0 until MINESWEEPER_CELLS).filter { it !in safeSet }.toMutableList()
        val rng = Random(seed xor (safeIdx * 0x9E3779B9L))
        pool.shuffle(rng)
        val grid = CharArray(MINESWEEPER_CELLS) { '.' }
        pool.take(MINESWEEPER_MINES).forEach { grid[it] = '*' }
        return grid.concatToString()
    }

    private fun floodReveal(mines: String, marks: CharArray, startIdx: Int) {
        val queue = ArrayDeque<Int>()
        if (marks[startIdx] != '.') return
        marks[startIdx] = 'O'
        queue.addLast(startIdx)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (adjacentMines(mines, cur) > 0) continue
            for (n in neighborsOf(cur)) {
                if (marks[n] == '.' && mines[n] != '*') {
                    marks[n] = 'O'
                    queue.addLast(n)
                }
            }
        }
    }

    private fun isCleared(mines: String, marks: CharArray): Boolean {
        for (idx in 0 until MINESWEEPER_CELLS) {
            if (mines[idx] != '*' && marks[idx] != 'O') return false
        }
        return true
    }

    private fun adjacentMines(mines: String, idx: Int): Int =
        neighborsOf(idx).count { mines[it] == '*' }

    private fun neighborsOf(idx: Int): List<Int> {
        val r = idx / MINESWEEPER_SIZE
        val c = idx % MINESWEEPER_SIZE
        val list = ArrayList<Int>(8)
        for (dr in -1..1) {
            for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue
                val nr = r + dr
                val nc = c + dc
                if (nr in 0 until MINESWEEPER_SIZE && nc in 0 until MINESWEEPER_SIZE) {
                    list.add(nr * MINESWEEPER_SIZE + nc)
                }
            }
        }
        return list
    }

    private fun numberStyle(count: Int): Pair<PluginMotionTone, Int> = when (count) {
        1 -> PluginMotionTone.PRIMARY to 0
        2 -> PluginMotionTone.POSITIVE to 2
        3 -> PluginMotionTone.TERTIARY to 4
        else -> PluginMotionTone.NEGATIVE to 6
    }

    internal fun decodeBoard(state: GameStateEnvelope): MinesweeperBoardState? =
        decodeMinesweeperBoard(state.boardJson)

    companion object {
        const val STATS_KEY = MINESWEEPER_STATS_KEY
        const val ACTION_TOGGLE_FLAG = "toggle_flag"
    }
}

internal fun decodeMinesweeperBoard(raw: String): MinesweeperBoardState? {
    if (raw.isBlank()) return null
    val decoded = runCatching { playFunJson.decodeFromString<MinesweeperBoardState>(raw) }.getOrNull()
        ?: return null
    if (decoded.mines.length != MINESWEEPER_CELLS || decoded.marks.length != MINESWEEPER_CELLS) return null
    return decoded.copy(
        explodedCell = decoded.explodedCell.coerceIn(-1, MINESWEEPER_CELLS - 1),
        outcome = decoded.outcome.coerceIn(-1, 1),
        revision = decoded.revision.coerceAtLeast(0),
    )
}
