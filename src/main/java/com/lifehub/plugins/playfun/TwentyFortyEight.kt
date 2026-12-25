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
 * 《2048》玩法引擎；经典单人、双人热点共用同一内核，支持 3×3 / 4×4 / 5×5 / 6×6 棋盘。
 *
 * 随机序列只由 `seed` 与 `spawnCount` 推导，双方使用同一 seed 与同一棋盘规格时新块数值序列一致，
 * 同时无需在局面中持久化 RNG 内部状态。
 */
class TwentyFortyEightEngine(
    override val definition: GameDefinition,
) : PlayFunGameEngine {

    override val hasBoardSizeOption: Boolean = true

    override val lanSyncMode: LanSyncMode = LanSyncMode.RACE

    override fun sanitizeBoardSize(value: Int): Int = TwentyFortyEightEngine.sanitizeBoardSize(value)

    override fun singleActiveKey(boardSize: Int): String = statsKey(boardSize)

    override fun detailStatsKey(boardSize: Int): String = statsKey(boardSize)

    private enum class Direction { LEFT, RIGHT, UP, DOWN }

    private data class SlideOutcome(
        val tiles: List<Tile>,
        val gained: Int,
        val moved: Boolean,
    )

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val side = sanitizeBoardSize(options[OPTION_BOARD_SIZE]?.toIntOrNull())
        val mode = options[OPTION_MODE]
            ?.let { raw -> GameMode.entries.firstOrNull { it.name == raw } }
            ?: definition.defaultMode
        val first = addSpawn(BoardState(), seed, side)
        val second = addSpawn(first, seed, side)
        val maxTile = second.tiles.maxOfOrNull { it.value } ?: 0
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            maxTile = maxTile,
            boardJson = encodeBoard(second),
            boardSize = side,
            lastActiveAt = nowMillis,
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
        val side = sanitizeBoardSize(state.boardSize)
        val board = decodeBoard(state)
        val items = board.tiles
            .sortedBy { it.id }
            .map { tile ->
                val rawLevel = levelFor(tile.value)
                val (tone, visualLevel) = styleFor(rawLevel)
                PluginMotionItem(
                    id = "tile-${tile.id}",
                    row = tile.row,
                    col = tile.col,
                    shape = PluginMotionShape.ROUNDED_RECT,
                    label = tile.value.toString(),
                    tone = tone,
                    level = visualLevel,
                    zIndex = if (tile.merged || tile.spawned) 2 else 0,
                    spawned = tile.spawned,
                    merged = tile.merged,
                    interactive = false,
                )
            }
        val subtitle = if (state.mode == GameMode.LAN_2P) {
            "先合出 ${RACE_TARGET_TILE} 获胜 · ${side}×${side} · 最高块 ${state.maxTile}"
        } else {
            "${side}×${side} 棋盘 · 最高块 ${state.maxTile}"
        }
        return PluginMotionBoardData(
            layout = PluginMotionLayout.GRID,
            rows = side,
            cols = side,
            items = items,
            subtitle = subtitle,
            revision = board.revision,
            defaultMotion = PluginMotionStyle.SLIDE,
            defaultDurationMs = if (side <= 4) 150 else 130,
        )
    }

    /** 对局页只保留一行精简指标：分数 | 步数 | 本规格最高（由插件补齐）。 */
    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> = listOf(
        PluginMetric(label = "分数", value = state.score.toString(), tone = PluginDataTone.POSITIVE),
        PluginMetric(label = "步数", value = state.steps.toString()),
    )

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val side = sanitizeBoardSize(state.boardSize)
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: HistoryResult.FINISHED,
            score = state.score,
            maxTile = state.maxTile,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt().coerceAtLeast(0),
            note = "",
            boardSize = side,
            statsKey = statsKey(side),
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id && it.statsKey == statsKey }
        val singleRecords = scoped.filter { it.mode == GameMode.SINGLE }
        val lanRecords = scoped.filter { it.mode == GameMode.LAN_2P }
        val singleBestText = if (singleRecords.isEmpty()) {
            "-"
        } else {
            formatPlayFunScore(singleRecords.maxOf { it.score })
        }
        val lanBestText = if (lanRecords.isEmpty()) {
            "-"
        } else {
            formatPlayFunScore(lanRecords.maxOf { it.score })
        }
        return listOf(
            PlayFunStat(
                STAT_BEST,
                "本规格最高",
                singleBestText,
                PluginDataTone.POSITIVE,
            ),
            PlayFunStat(STAT_LAN_BEST, "双人最佳", lanBestText),
            PlayFunStat(STAT_PLAYS, "游玩次数", scoped.size.toString()),
        )
    }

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

    /** 拉开 2/4/8/16/32/64/128/256/512/1024/2048+ 的色阶对比度，便于扫色识别。 */
    private fun styleFor(level: Int): Pair<PluginMotionTone, Int> = when (level) {
        0 -> PluginMotionTone.NEUTRAL to 0      // 2
        1 -> PluginMotionTone.PRIMARY to 2      // 4
        2 -> PluginMotionTone.PRIMARY to 6      // 8
        3 -> PluginMotionTone.SECONDARY to 3    // 16
        4 -> PluginMotionTone.SECONDARY to 8    // 32
        5 -> PluginMotionTone.TERTIARY to 4     // 64
        6 -> PluginMotionTone.TERTIARY to 9     // 128
        7 -> PluginMotionTone.PRIMARY to 10     // 256
        8 -> PluginMotionTone.POSITIVE to 7     // 512
        9 -> PluginMotionTone.POSITIVE to 11    // 1024
        else -> PluginMotionTone.NEGATIVE to 11 // 2048+
    }

    private fun swipe(state: GameStateEnvelope, directionRaw: String, nowMillis: Long): GameStepResult {
        val direction = when (directionRaw.lowercase()) {
            "left" -> Direction.LEFT
            "right" -> Direction.RIGHT
            "up" -> Direction.UP
            "down" -> Direction.DOWN
            else -> return GameStepResult(state, changed = false, message = "方向不合法：$directionRaw")
        }
        val side = sanitizeBoardSize(state.boardSize)
        val board = decodeBoard(state)
        val outcome = slide(board, direction, side)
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
            side,
        )
        val newScore = state.score + outcome.gained
        val newSteps = state.steps + 1
        val newMax = maxOf(state.maxTile, afterSpawn.tiles.maxOfOrNull { it.value } ?: 0)
        val locked = !hasLegalMove(afterSpawn.tiles, side)
        val next = state.copy(
            finished = locked,
            result = if (locked) HistoryResult.FINISHED else null,
            score = newScore,
            maxTile = newMax,
            steps = newSteps,
            elapsedMs = accumulateElapsedMs(state, nowMillis),
            lastActiveAt = nowMillis,
            boardJson = encodeBoard(afterSpawn),
            undoJson = playFunJson.encodeToString(undo),
            boardSize = side,
        )
        val reached2048 = state.mode == GameMode.SINGLE &&
            state.maxTile < MILESTONE_TILE &&
            newMax >= MILESTONE_TILE
        val milestoneMsg = if (reached2048) "恭喜合出 $MILESTONE_TILE！可继续挑战更高分" else null
        return GameStepResult(next, changed = true, message = milestoneMsg)
    }

    private fun undo(state: GameStateEnvelope, nowMillis: Long): GameStepResult {
        val raw = state.undoJson ?: return GameStepResult(state, changed = false, message = "没有可撤销的操作")
        val snapshot = runCatching { playFunJson.decodeFromString<UndoSnapshot>(raw) }.getOrNull()
            ?: return GameStepResult(state, changed = false, message = "撤销记录已失效")
        val side = sanitizeBoardSize(state.boardSize)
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
            elapsedMs = accumulateElapsedMs(state, nowMillis),
            lastActiveAt = nowMillis,
            boardJson = encodeBoard(restored),
            undoJson = null,
            boardSize = side,
        )
        return GameStepResult(next, changed = true)
    }

    private fun slide(board: BoardState, direction: Direction, side: Int): SlideOutcome {
        val normalized = board.tiles.map { it.copy(spawned = false, merged = false) }
        val result = ArrayList<Tile>(normalized.size)
        var gained = 0
        for (line in 0 until side) {
            val ordered = normalized
                .filter { lineOf(it, direction) == line }
                .sortedBy { coordFromEdge(it, direction, side) }
            val merged = ArrayList<Tile>(side)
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
                val (row, col) = positionOf(direction, line, index, side)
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

    private fun coordFromEdge(tile: Tile, direction: Direction, side: Int): Int = when (direction) {
        Direction.LEFT -> tile.col
        Direction.RIGHT -> side - 1 - tile.col
        Direction.UP -> tile.row
        Direction.DOWN -> side - 1 - tile.row
    }

    private fun positionOf(direction: Direction, line: Int, indexFromEdge: Int, side: Int): Pair<Int, Int> =
        when (direction) {
            Direction.LEFT -> line to indexFromEdge
            Direction.RIGHT -> line to (side - 1 - indexFromEdge)
            Direction.UP -> indexFromEdge to line
            Direction.DOWN -> (side - 1 - indexFromEdge) to line
        }

    private fun addSpawn(board: BoardState, seed: Long, side: Int): BoardState {
        if (board.tiles.size >= side * side) return board
        val occupied = board.tiles.map { it.row to it.col }.toSet()
        val empty = ArrayList<Pair<Int, Int>>(side * side - board.tiles.size)
        for (row in 0 until side) {
            for (col in 0 until side) {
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

    private fun hasLegalMove(tiles: List<Tile>, side: Int): Boolean {
        if (tiles.size < side * side) return true
        val grid = Array(side) { arrayOfNulls<Tile>(side) }
        tiles.forEach { tile ->
            if (tile.row in 0 until side && tile.col in 0 until side) {
                grid[tile.row][tile.col] = tile
            }
        }
        for (row in 0 until side) {
            for (col in 0 until side) {
                val value = grid[row][col]?.value ?: return true
                if (row + 1 < side && grid[row + 1][col]?.value == value) return true
                if (col + 1 < side && grid[row][col + 1]?.value == value) return true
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

        const val OPTION_BOARD_SIZE = "boardSize"
        const val OPTION_MODE = "mode"

        const val STAT_BEST = "best"
        const val STAT_LAN_BEST = "lan_best"
        const val STAT_PLAYS = "plays"

        /** 支持的棋盘规格边长；3×3 快节奏、4×4 经典、5×5 宽松、6×6 休闲。 */
        val BOARD_SIZES: List<Int> = listOf(3, 4, 5, 6)
        const val DEFAULT_BOARD_SIZE = 4

        const val MILESTONE_TILE = 2048
        const val RACE_TARGET_TILE = 512
        const val RACE_TIME_LIMIT_MS = 180_000L

        fun sanitizeBoardSize(value: Int?): Int = value?.takeIf { it in BOARD_SIZES } ?: DEFAULT_BOARD_SIZE

        /** 规格统计 key，例如 `2048_4x4`；历史记录与按规格独立的最高分共用。 */
        fun statsKey(side: Int): String {
            val safe = sanitizeBoardSize(side)
            return "${GameCatalog.ID_2048}_${safe}x${safe}"
        }

        /** 解析 `4x4` / `4` / `4×4` 形式的棋盘规格。 */
        fun parseBoardSize(raw: String?): Int? {
            val text = raw?.trim()?.lowercase().orEmpty()
            if (text.isEmpty()) return null
            val head = text.substringBefore('x').substringBefore('×').toIntOrNull() ?: return null
            return head.takeIf { it in BOARD_SIZES }
        }
    }
}
