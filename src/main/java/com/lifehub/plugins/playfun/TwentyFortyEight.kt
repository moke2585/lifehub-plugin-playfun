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

/** 《2048》棋盘上的一个数字块；id 在一局内稳定自增，供宿主 motionBoard 跟踪补间。 */
@Serializable
internal data class Tile(
    val id: Int,
    val value: Int,
    val row: Int,
    val col: Int,
    val spawned: Boolean = false,
    val merged: Boolean = false,
)

@Serializable
internal data class BoardState(
    val tiles: List<Tile> = emptyList(),
    val spawnCount: Int = 0,
    val revision: Int = 0,
)

@Serializable
internal data class UndoSnapshot(
    val boardJson: String,
    val score: Int,
    val maxTile: Int,
    val steps: Int,
)

/**
 * 《2048》玩法引擎；经典单人与双人竞速共用同一内核。
 *
 * 随机序列只由 `seed` 与 `spawnCount` 推导，双方使用同一 seed 时新块数值序列一致，
 * 同时无需在局面中持久化 RNG 内部状态。
 */
class TwentyFortyEightEngine(
    override val definition: GameDefinition,
) : PlayFunGameEngine {

    private enum class Direction { LEFT, RIGHT, UP, DOWN }

    private data class SlideOutcome(
        val tiles: List<Tile>,
        val gained: Int,
        val moved: Boolean,
    )

    override fun startNew(seed: Long, nowMillis: Long): GameStateEnvelope {
        val first = addSpawn(BoardState(), seed)
        val second = addSpawn(first, seed)
        val maxTile = second.tiles.maxOfOrNull { it.value } ?: 0
        return GameStateEnvelope(
            gameId = definition.id,
            mode = definition.mode,
            seed = seed,
            startedAt = nowMillis,
            maxTile = maxTile,
            boardJson = encodeBoard(second),
        )
    }

    override fun handleAction(
        state: GameStateEnvelope,
        action: String,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) {
            return GameStepResult(state, changed = false, message = "对局已结束")
        }
        return when (action) {
            ACTION_SWIPE -> swipe(state, params["direction"].orEmpty(), nowMillis)
            ACTION_UNDO -> undo(state, nowMillis)
            else -> GameStepResult(state, changed = false, message = "不支持的操作：$action")
        }
    }

    override fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData {
        val board = decodeBoard(state)
        val items = board.tiles
            .sortedBy { it.id }
            .map { tile ->
                val level = levelFor(tile.value)
                PluginMotionItem(
                    id = "tile-${tile.id}",
                    row = tile.row,
                    col = tile.col,
                    shape = PluginMotionShape.ROUNDED_RECT,
                    label = tile.value.toString(),
                    tone = toneFor(level),
                    level = level,
                    zIndex = if (tile.merged || tile.spawned) 2 else 0,
                    spawned = tile.spawned,
                    merged = tile.merged,
                    interactive = false,
                )
            }
        return PluginMotionBoardData(
            layout = PluginMotionLayout.GRID,
            rows = BOARD_SIDE,
            cols = BOARD_SIDE,
            items = items,
            subtitle = if (definition.mode == GameMode.LAN_2P) {
                "先合出 ${RACE_TARGET_TILE} 获胜（限时 3 分钟）"
            } else {
                "4×4 棋盘 · 滑动合并相同数字"
            },
            revision = board.revision,
            defaultMotion = PluginMotionStyle.SLIDE,
            defaultDurationMs = 150,
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> = listOf(
        PluginMetric(label = "分数", value = state.score.toString(), tone = PluginDataTone.POSITIVE),
        PluginMetric(label = "步数", value = state.steps.toString()),
        PluginMetric(label = "最高块", value = state.maxTile.toString()),
    )

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft = HistoryDraft(
        gameId = definition.id,
        mode = definition.mode,
        category = definition.category,
        result = state.result ?: HistoryResult.FINISHED,
        score = state.score,
        maxTile = state.maxTile,
        steps = state.steps,
        durationSec = (state.elapsedMs / 1000L).toInt().coerceAtLeast(0),
        note = "",
    )

    /** 合并所得的新块数值等级：2→0、4→1…2048→10，钳制到宿主 level 上限 12。 */
    internal fun levelFor(value: Int): Int {
        if (value < 2) return 0
        var exponent = 0
        var current = value
        while (current > 1) {
            current = current shr 1
            exponent += 1
        }
        return (exponent - 1).coerceIn(0, 12)
    }

    private fun toneFor(level: Int): PluginMotionTone = when {
        level >= 9 -> PluginMotionTone.POSITIVE
        level >= 5 -> PluginMotionTone.TERTIARY
        level >= 2 -> PluginMotionTone.SECONDARY
        else -> PluginMotionTone.PRIMARY
    }

    private fun swipe(state: GameStateEnvelope, directionRaw: String, nowMillis: Long): GameStepResult {
        val direction = when (directionRaw.lowercase()) {
            "left" -> Direction.LEFT
            "right" -> Direction.RIGHT
            "up" -> Direction.UP
            "down" -> Direction.DOWN
            else -> return GameStepResult(state, changed = false, message = "方向不合法：$directionRaw")
        }
        val board = decodeBoard(state)
        val outcome = slide(board, direction)
        if (!outcome.moved) return GameStepResult(state, changed = false)

        val undo = UndoSnapshot(
            boardJson = state.boardJson,
            score = state.score,
            maxTile = state.maxTile,
            steps = state.steps,
        )
        val afterSpawn = addSpawn(
            BoardState(
                tiles = outcome.tiles,
                spawnCount = board.spawnCount,
                revision = board.revision + 1,
            ),
            state.seed,
        )
        val newScore = state.score + outcome.gained
        val newSteps = state.steps + 1
        val newMax = maxOf(state.maxTile, afterSpawn.tiles.maxOfOrNull { it.value } ?: 0)
        val locked = !hasLegalMove(afterSpawn.tiles)
        val next = state.copy(
            finished = locked,
            result = if (locked) HistoryResult.FINISHED else null,
            score = newScore,
            maxTile = newMax,
            steps = newSteps,
            elapsedMs = (nowMillis - state.startedAt).coerceAtLeast(0),
            boardJson = encodeBoard(afterSpawn),
            undoJson = playFunJson.encodeToString(undo),
        )
        return GameStepResult(next, changed = true)
    }

    private fun undo(state: GameStateEnvelope, nowMillis: Long): GameStepResult {
        val raw = state.undoJson ?: return GameStepResult(state, changed = false, message = "没有可撤销的操作")
        val snapshot = runCatching { playFunJson.decodeFromString<UndoSnapshot>(raw) }.getOrNull()
            ?: return GameStepResult(state, changed = false, message = "撤销记录已失效")
        val currentBoard = decodeBoard(state)
        val restored = decodeBoardJson(snapshot.boardJson).let { board ->
            // 撤销只回退一步：清掉旧标记并推进 revision，让宿主把方块平滑移回原位。
            board.copy(
                tiles = board.tiles.map { it.copy(spawned = false, merged = false) },
                revision = currentBoard.revision + 1,
            )
        }
        val next = state.copy(
            finished = false,
            result = null,
            score = snapshot.score,
            maxTile = snapshot.maxTile,
            steps = snapshot.steps,
            elapsedMs = (nowMillis - state.startedAt).coerceAtLeast(0),
            boardJson = encodeBoard(restored),
            undoJson = null,
        )
        return GameStepResult(next, changed = true)
    }

    private fun slide(board: BoardState, direction: Direction): SlideOutcome {
        val normalized = board.tiles.map { it.copy(spawned = false, merged = false) }
        val result = ArrayList<Tile>(normalized.size)
        var gained = 0
        for (line in 0 until BOARD_SIDE) {
            val ordered = normalized
                .filter { lineOf(it, direction) == line }
                .sortedBy { coordFromEdge(it, direction) }
            val merged = ArrayList<Tile>(BOARD_SIDE)
            for (tile in ordered) {
                val last = merged.lastOrNull()
                if (last != null && last.value == tile.value && !last.merged) {
                    val newValue = last.value * 2
                    merged[merged.lastIndex] = last.copy(value = newValue, merged = true)
                    gained += newValue
                } else {
                    merged.add(tile.copy(merged = false, spawned = false))
                }
            }
            merged.forEachIndexed { index, tile ->
                val (row, col) = positionOf(direction, line, index)
                result.add(tile.copy(row = row, col = col))
            }
        }
        val moved = result.size != normalized.size || result.any { next ->
            val old = normalized.firstOrNull { it.id == next.id }
            old == null || old.row != next.row || old.col != next.col || old.value != next.value
        }
        return SlideOutcome(
            tiles = if (moved) result else normalized,
            gained = gained,
            moved = moved,
        )
    }

    private fun lineOf(tile: Tile, direction: Direction): Int =
        if (direction == Direction.LEFT || direction == Direction.RIGHT) tile.row else tile.col

    private fun coordFromEdge(tile: Tile, direction: Direction): Int = when (direction) {
        Direction.LEFT -> tile.col
        Direction.RIGHT -> BOARD_SIDE - 1 - tile.col
        Direction.UP -> tile.row
        Direction.DOWN -> BOARD_SIDE - 1 - tile.row
    }

    private fun positionOf(direction: Direction, line: Int, indexFromEdge: Int): Pair<Int, Int> =
        when (direction) {
            Direction.LEFT -> line to indexFromEdge
            Direction.RIGHT -> line to (BOARD_SIDE - 1 - indexFromEdge)
            Direction.UP -> indexFromEdge to line
            Direction.DOWN -> (BOARD_SIDE - 1 - indexFromEdge) to line
        }

    private fun addSpawn(board: BoardState, seed: Long): BoardState {
        if (board.tiles.size >= BOARD_SIDE * BOARD_SIDE) return board
        val occupied = board.tiles.map { it.row to it.col }.toSet()
        val empty = ArrayList<Pair<Int, Int>>(BOARD_SIDE * BOARD_SIDE - board.tiles.size)
        for (row in 0 until BOARD_SIDE) {
            for (col in 0 until BOARD_SIDE) {
                if ((row to col) !in occupied) empty.add(row to col)
            }
        }
        if (empty.isEmpty()) return board
        val rng = Random(
            seed * 6364136223846793005L + (board.spawnCount + 1).toLong() * 1442695040888963407L,
        )
        val value = if (rng.nextInt(10) == 0) 4 else 2
        val position = empty[rng.nextInt(empty.size)]
        val nextId = (board.tiles.maxOfOrNull { it.id } ?: 0) + 1
        return board.copy(
            tiles = board.tiles +
                Tile(
                    id = nextId,
                    value = value,
                    row = position.first,
                    col = position.second,
                    spawned = true,
                ),
            spawnCount = board.spawnCount + 1,
        )
    }

    private fun hasLegalMove(tiles: List<Tile>): Boolean {
        if (tiles.size < BOARD_SIDE * BOARD_SIDE) return true
        val grid = Array(BOARD_SIDE) { arrayOfNulls<Tile>(BOARD_SIDE) }
        tiles.forEach { grid[it.row][it.col] = it }
        for (row in 0 until BOARD_SIDE) {
            for (col in 0 until BOARD_SIDE) {
                val value = grid[row][col]?.value ?: return true
                if (row + 1 < BOARD_SIDE && grid[row + 1][col]?.value == value) return true
                if (col + 1 < BOARD_SIDE && grid[row][col + 1]?.value == value) return true
            }
        }
        return false
    }

    internal fun decodeBoard(state: GameStateEnvelope): BoardState = decodeBoardJson(state.boardJson)

    private fun decodeBoardJson(raw: String): BoardState =
        runCatching { playFunJson.decodeFromString<BoardState>(raw) }.getOrDefault(BoardState())

    private fun encodeBoard(board: BoardState): String = playFunJson.encodeToString(board)

    companion object {
        const val ACTION_SWIPE = "swipe"
        const val ACTION_UNDO = "undo"
        const val BOARD_SIDE = 4
        const val RACE_TARGET_TILE = 512
        const val RACE_TIME_LIMIT_MS = 180_000L
    }
}
