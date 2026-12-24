package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginMotionLayout
import com.lifehub.pluginapi.PluginMotionShape
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TwentyFortyEightEngineTest {

    private val classic = TwentyFortyEightEngine(GameCatalog.definitions.first { it.id == GameCatalog.ID_2048 })

    @Test
    fun startNewIsDeterministicForSameSeedAndSpawnsTwoTiles() {
        val first = classic.startNew(seed = 2026L, nowMillis = 1_000L)
        val second = classic.startNew(seed = 2026L, nowMillis = 1_000L)
        val other = classic.startNew(seed = 2027L, nowMillis = 1_000L)

        assertEquals(first.boardJson, second.boardJson)
        val board = classic.decodeBoard(first)
        assertEquals(2, board.tiles.size)
        assertEquals(2, board.tiles.map { it.id }.toSet().size)
        assertTrue(board.tiles.all { it.spawned })
        assertTrue(board.tiles.all { it.value == 2 || it.value == 4 })
        assertEquals(board.tiles.maxOf { it.value }, first.maxTile)
        // 不同 seed 允许偶合，但至少状态格式与约束一致
        assertNotNull(classic.decodeBoard(other))
    }

    @Test
    fun swipeLeftMergesTilesAndMarksMergedAndSpawned() {
        val state = stateOf(
            tiles = listOf(
                Tile(1, 2, 0, 0),
                Tile(2, 2, 0, 1),
                Tile(3, 4, 1, 0),
            ),
            spawnCount = 3,
            revision = 2,
        )

        val result = classic.handleAction(
            state,
            TwentyFortyEightEngine.ACTION_SWIPE,
            mapOf("direction" to "left"),
            nowMillis = 1_500L,
        )

        assertTrue(result.changed)
        val next = result.state
        assertEquals(4, next.score)
        assertEquals(1, next.steps)
        assertEquals(4, next.maxTile)
        assertEquals(1_500L - next.startedAt, next.elapsedMs)
        val board = classic.decodeBoard(next)
        val merged = board.tiles.single { it.merged }
        // 合并保留靠边缘的目标块 id，数值翻倍并落在目标格
        assertEquals(1, merged.id)
        assertEquals(4, merged.value)
        assertEquals(0, merged.row)
        assertEquals(0, merged.col)
        val spawned = board.tiles.single { it.spawned }
        assertTrue(spawned.value == 2 || spawned.value == 4)
        assertEquals(4, board.spawnCount)
        assertEquals(3, board.revision)
        // 两次滑动合计：原 3 块合并掉 1 块 + 新生成 1 块 = 3 块
        assertEquals(3, board.tiles.size)
        assertNotNull(next.undoJson)
    }

    @Test
    fun doubleMergeDoesNotChainInSingleMove() {
        val state = stateOf(
            tiles = listOf(
                Tile(1, 2, 0, 0),
                Tile(2, 2, 0, 1),
                Tile(3, 4, 0, 2),
            ),
            spawnCount = 3,
            revision = 0,
        )

        val result = classic.handleAction(
            state,
            TwentyFortyEightEngine.ACTION_SWIPE,
            mapOf("direction" to "left"),
            nowMillis = 2_000L,
        )

        val rowTiles = result.state.let(classic::decodeBoard).tiles
            .filter { it.row == 0 }
            .sortedBy { it.col }
        // [2,2,4] 只合并前两个为 4，不能连续合成 8
        assertEquals(listOf(4, 4), rowTiles.filter { !it.spawned }.map { it.value }.sorted())
        assertEquals(4, result.state.score)
        assertTrue(rowTiles.count { it.merged } == 1)
    }

    @Test
    fun swipeRightAndVerticalDirectionsWork() {
        val state = stateOf(
            tiles = listOf(
                Tile(1, 2, 0, 0),
                Tile(2, 2, 0, 1),
                Tile(3, 2, 2, 2),
                Tile(4, 2, 3, 2),
            ),
            spawnCount = 4,
            revision = 0,
        )

        val right = classic.handleAction(
            state,
            TwentyFortyEightEngine.ACTION_SWIPE,
            mapOf("direction" to "right"),
            nowMillis = 3_000L,
        )
        val rightBoard = classic.decodeBoard(right.state)
        val mergedRight = rightBoard.tiles.single { it.merged }
        assertEquals(3, mergedRight.col)
        assertEquals(0, mergedRight.row)

        val up = classic.handleAction(
            state,
            TwentyFortyEightEngine.ACTION_SWIPE,
            mapOf("direction" to "up"),
            nowMillis = 3_000L,
        )
        val upBoard = classic.decodeBoard(up.state)
        val mergedUp = upBoard.tiles.single { it.merged }
        // 向上滑动后合并块落在最上方（第 0 行），列保持不变
        assertEquals(0, mergedUp.row)
        assertEquals(2, mergedUp.col)
    }

    @Test
    fun noOpSwipeKeepsStateAndDoesNotSpawn() {
        val state = stateOf(
            tiles = listOf(
                Tile(1, 2, 0, 0),
                Tile(2, 4, 1, 0),
            ),
            spawnCount = 2,
            revision = 1,
        )

        val result = classic.handleAction(
            state,
            TwentyFortyEightEngine.ACTION_SWIPE,
            mapOf("direction" to "left"),
            nowMillis = 4_000L,
        )

        assertFalse(result.changed)
        assertEquals(state, result.state)
        assertEquals(0, result.state.steps)
        assertFalse(result.state.finished)
        assertNotNull(
            classic.handleAction(state, TwentyFortyEightEngine.ACTION_SWIPE, mapOf("direction" to "diagonal"), 4_000L)
                .message,
        )
    }

    @Test
    fun undoRestoresPreviousBoardOnceAndKeepsMotionRevisionMovingForward() {
        val start = stateOf(
            tiles = listOf(
                Tile(1, 2, 0, 0),
                Tile(2, 2, 0, 1),
            ),
            spawnCount = 2,
            revision = 0,
        )
        val moved = classic.handleAction(
            start,
            TwentyFortyEightEngine.ACTION_SWIPE,
            mapOf("direction" to "left"),
            nowMillis = 5_000L,
        ).state
        val movedBoard = classic.decodeBoard(moved)

        val undone = classic.handleAction(
            moved,
            TwentyFortyEightEngine.ACTION_UNDO,
            emptyMap(),
            nowMillis = 5_200L,
        )

        assertTrue(undone.changed)
        assertEquals(0, undone.state.score)
        assertEquals(0, undone.state.steps)
        assertNull(undone.state.undoJson)
        val restored = classic.decodeBoard(undone.state)
        assertEquals(setOf(1 to 2, 2 to 2), restored.tiles.map { it.id to it.value }.toSet())
        assertTrue(restored.tiles.none { it.merged || it.spawned })
        // 撤销后 revision 仍向前推进，保证宿主动画能识别为新一轮状态变化
        assertEquals(movedBoard.revision + 1, restored.revision)

        val secondUndo = classic.handleAction(undone.state, TwentyFortyEightEngine.ACTION_UNDO, emptyMap(), 5_300L)
        assertFalse(secondUndo.changed)
        assertNotNull(secondUndo.message)
    }

    @Test
    fun boardAndMetricsExposeMotionBoardContract() {
        val state = stateOf(
            tiles = listOf(
                Tile(1, 2, 0, 0, spawned = true),
                Tile(2, 512, 1, 1, merged = true),
                Tile(3, 2048, 3, 3),
            ),
            spawnCount = 3,
            revision = 4,
        )

        val board = classic.renderBoard(state, "viewer")

        assertEquals(PluginMotionLayout.GRID, board.layout)
        assertEquals(4, board.rows)
        assertEquals(4, board.cols)
        assertEquals(4, board.revision)
        val tiles = board.items.associateBy { it.id }
        assertTrue(tiles.getValue("tile-1").spawned)
        assertTrue(tiles.getValue("tile-2").merged)
        assertEquals(2, tiles.getValue("tile-2").zIndex)
        assertEquals("2048", tiles.getValue("tile-3").label)
        assertEquals(10, tiles.getValue("tile-3").level)
        assertEquals(8, tiles.getValue("tile-2").level)
        assertEquals(0, tiles.getValue("tile-1").level)
        assertTrue(board.items.all { it.shape == PluginMotionShape.ROUNDED_RECT })
        assertTrue(board.items.all { !it.interactive })

        val metrics = classic.renderMetrics(state, "viewer")
        assertEquals(listOf("分数", "步数", "最高块"), metrics.map { it.label })
        assertEquals("2048", metrics.last().value)
    }

    @Test
    fun historyDraftUsesFinishedResultAndDuration() {
        val state = stateOf(
            tiles = listOf(Tile(1, 32, 0, 0)),
            spawnCount = 10,
            revision = 9,
        ).copy(
            score = 1_280,
            steps = 45,
            elapsedMs = 138_000L,
            finished = true,
            result = HistoryResult.FINISHED,
        )

        val draft = classic.summarizeForHistory(state, "")

        assertEquals(GameCatalog.ID_2048, draft.gameId)
        assertEquals(GameMode.SINGLE, draft.mode)
        assertEquals(HistoryResult.FINISHED, draft.result)
        assertEquals(1_280, draft.score)
        assertEquals(32, draft.maxTile)
        assertEquals(45, draft.steps)
        assertEquals(138, draft.durationSec)
    }

    private fun stateOf(
        tiles: List<Tile>,
        spawnCount: Int,
        revision: Int,
    ): GameStateEnvelope = GameStateEnvelope(
        gameId = GameCatalog.ID_2048,
        mode = GameMode.SINGLE,
        seed = 42L,
        startedAt = 100L,
        maxTile = tiles.maxOfOrNull { it.value } ?: 0,
        boardJson = playFunJson.encodeToString(BoardState(tiles, spawnCount, revision)),
    )
}
