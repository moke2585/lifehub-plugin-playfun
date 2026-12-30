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

    private val engine = TwentyFortyEightEngine(GameCatalog.definitions.first { it.id == GameCatalog.ID_2048 })

    @Test
    fun catalogExposesGamesSupportingBothModes() {
        assertEquals(30, GameCatalog.definitions.size)
        assertEquals(
            listOf(
                GameCatalog.ID_2048,
                GameCatalog.ID_XIANGQI,
                GameCatalog.ID_GOMOKU,
                GameCatalog.ID_MINESWEEPER,
                GameCatalog.ID_SPIDER,
                GameCatalog.ID_REDACTED,
                GameCatalog.ID_AIRHOCKEY,
                GameCatalog.ID_QUORIDOR,
                GameCatalog.ID_BATTLESHIP,
                GameCatalog.ID_OTHELLO,
                GameCatalog.ID_PATCHWORK,
                GameCatalog.ID_CODENAMES,
                GameCatalog.ID_DUELARENA,
                GameCatalog.ID_COOPLABYRINTH,
                GameCatalog.ID_BILLIARDS,
                GameCatalog.ID_BATTLELINE,
                GameCatalog.ID_GLAZETILE,
                GameCatalog.ID_ARTILLERY,
                GameCatalog.ID_LIGHTCYCLE,
                GameCatalog.ID_DOTSANDBOXES,
                GameCatalog.ID_TURTLESOUP,
                GameCatalog.ID_MANCALA,
                GameCatalog.ID_YAHTZEE,
                GameCatalog.ID_LOSTCITIES,
                GameCatalog.ID_SPLENDOR,
                GameCatalog.ID_CHESS,
                GameCatalog.ID_DRAWGUESS,
                GameCatalog.ID_BLINDCLOCK,
                GameCatalog.ID_EMBERSTORM,
                GameCatalog.ID_ASHCRYPT,
            ),
            GameCatalog.definitions.map { it.id },
        )
        val dualModeIds = setOf(
            GameCatalog.ID_2048,
            GameCatalog.ID_XIANGQI,
            GameCatalog.ID_GOMOKU,
            GameCatalog.ID_REDACTED,
            GameCatalog.ID_QUORIDOR,
            GameCatalog.ID_BATTLESHIP,
            GameCatalog.ID_OTHELLO,
            GameCatalog.ID_PATCHWORK,
            GameCatalog.ID_CODENAMES,
            GameCatalog.ID_BILLIARDS,
            GameCatalog.ID_BATTLELINE,
            GameCatalog.ID_GLAZETILE,
            GameCatalog.ID_ARTILLERY,
            GameCatalog.ID_DOTSANDBOXES,
            GameCatalog.ID_TURTLESOUP,
            GameCatalog.ID_MANCALA,
            GameCatalog.ID_YAHTZEE,
            GameCatalog.ID_LOSTCITIES,
            GameCatalog.ID_SPLENDOR,
            GameCatalog.ID_CHESS,
            GameCatalog.ID_DRAWGUESS,
            GameCatalog.ID_BLINDCLOCK,
            GameCatalog.ID_EMBERSTORM,
            GameCatalog.ID_ASHCRYPT,
        )
        GameCatalog.definitions.forEach { definition ->
            assertTrue(definition.supportsSingle)
            if (definition.id in dualModeIds) {
                assertTrue(definition.supportsLan)
                assertEquals("1–2 人", definition.playerBadge)
            } else if (definition.supportsLocal2P) {
                assertFalse(definition.supportsLan)
                assertEquals("1–2 人", definition.playerBadge)
            } else {
                assertFalse(definition.supportsLan)
                assertEquals("1 人", definition.playerBadge)
            }
        }
        assertEquals(GameCatalog.ID_2048, GameCatalog.find(GameCatalog.LEGACY_ID_2048_RACE)?.id)
        assertEquals(GameCategory.PUZZLE, GameCatalog.find(GameCatalog.ID_2048)?.category)
        assertEquals(GameCategory.BOARD, GameCatalog.find(GameCatalog.ID_XIANGQI)?.category)
        assertEquals(GameCategory.BOARD, GameCatalog.find(GameCatalog.ID_GOMOKU)?.category)
        assertEquals(GameCategory.DEDUCTION, GameCatalog.find(GameCatalog.ID_MINESWEEPER)?.category)
        assertEquals(GameCategory.CARD, GameCatalog.find(GameCatalog.ID_SPIDER)?.category)
        assertEquals(GameCategory.DEDUCTION, GameCatalog.find(GameCatalog.ID_REDACTED)?.category)
    }

    @Test
    fun startNewIsDeterministicForSameSeedAndSpawnsTwoTiles() {
        val first = engine.startNew(seed = 2026L, nowMillis = 1_000L)
        val second = engine.startNew(seed = 2026L, nowMillis = 1_000L)
        val other = engine.startNew(seed = 2027L, nowMillis = 1_000L)

        assertEquals(first.boardJson, second.boardJson)
        assertEquals(4, first.boardSize)
        assertEquals(GameMode.SINGLE, first.mode)
        val board = engine.decodeBoard(first)
        assertEquals(2, board.tiles.size)
        assertEquals(2, board.tiles.map { it.id }.toSet().size)
        assertTrue(board.tiles.all { it.spawned })
        assertTrue(board.tiles.all { it.value == 2 || it.value == 4 })
        assertEquals(board.tiles.maxOf { it.value }, first.maxTile)
        assertNotNull(engine.decodeBoard(other))
    }

    @Test
    fun boardSizeOptionsProduceMatchingBoardAndMotionStage() {
        for (side in TwentyFortyEightEngine.BOARD_SIZES) {
            val state = engine.startNew(
                seed = 77L,
                nowMillis = 1_000L,
                options = mapOf(
                    TwentyFortyEightEngine.OPTION_BOARD_SIZE to side.toString(),
                    TwentyFortyEightEngine.OPTION_MODE to GameMode.LAN_2P.name,
                ),
            )
            assertEquals(side, state.boardSize)
            assertEquals(GameMode.LAN_2P, state.mode)
            val board = engine.decodeBoard(state)
            assertEquals(2, board.tiles.size)
            assertTrue(board.tiles.all { it.row in 0 until side && it.col in 0 until side })

            val stage = engine.renderBoard(state, "")
            assertEquals(PluginMotionLayout.GRID, stage.layout)
            assertEquals(side, stage.rows)
            assertEquals(side, stage.cols)
            assertTrue(stage.subtitle.contains("${side}×${side}"))
            assertTrue(stage.subtitle.contains("先合出 512"))
        }
        assertEquals(4, TwentyFortyEightEngine.sanitizeBoardSize(9))
        assertEquals(4, TwentyFortyEightEngine.sanitizeBoardSize(null))
        assertEquals(3, TwentyFortyEightEngine.parseBoardSize("3x3"))
        assertEquals(5, TwentyFortyEightEngine.parseBoardSize("5×5"))
        assertEquals(6, TwentyFortyEightEngine.parseBoardSize("6"))
        assertNull(TwentyFortyEightEngine.parseBoardSize("7x7"))
        assertNull(TwentyFortyEightEngine.parseBoardSize(""))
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

        val result = engine.handleAction(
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
        val board = engine.decodeBoard(next)
        val merged = board.tiles.single { it.merged }
        assertEquals(1, merged.id)
        assertEquals(4, merged.value)
        assertEquals(0, merged.row)
        assertEquals(0, merged.col)
        val spawned = board.tiles.single { it.spawned }
        assertTrue(spawned.value == 2 || spawned.value == 4)
        assertEquals(4, board.spawnCount)
        assertEquals(3, board.revision)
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

        val result = engine.handleAction(
            state,
            TwentyFortyEightEngine.ACTION_SWIPE,
            mapOf("direction" to "left"),
            nowMillis = 2_000L,
        )

        val rowTiles = result.state.let(engine::decodeBoard).tiles
            .filter { it.row == 0 }
            .sortedBy { it.col }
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

        val right = engine.handleAction(
            state,
            TwentyFortyEightEngine.ACTION_SWIPE,
            mapOf("direction" to "right"),
            nowMillis = 3_000L,
        )
        val rightBoard = engine.decodeBoard(right.state)
        val mergedRight = rightBoard.tiles.single { it.merged }
        assertEquals(3, mergedRight.col)
        assertEquals(0, mergedRight.row)

        val up = engine.handleAction(
            state,
            TwentyFortyEightEngine.ACTION_SWIPE,
            mapOf("direction" to "up"),
            nowMillis = 3_000L,
        )
        val upBoard = engine.decodeBoard(up.state)
        val mergedUp = upBoard.tiles.single { it.merged }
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

        val result = engine.handleAction(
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
            engine.handleAction(state, TwentyFortyEightEngine.ACTION_SWIPE, mapOf("direction" to "diagonal"), 4_000L)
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
        val moved = engine.handleAction(
            start,
            TwentyFortyEightEngine.ACTION_SWIPE,
            mapOf("direction" to "left"),
            nowMillis = 5_000L,
        ).state
        val movedBoard = engine.decodeBoard(moved)

        val undone = engine.handleAction(
            moved,
            TwentyFortyEightEngine.ACTION_UNDO,
            emptyMap(),
            nowMillis = 5_200L,
        )

        assertTrue(undone.changed)
        assertEquals(0, undone.state.score)
        assertEquals(0, undone.state.steps)
        assertNull(undone.state.undoJson)
        val restored = engine.decodeBoard(undone.state)
        assertEquals(setOf(1 to 2, 2 to 2), restored.tiles.map { it.id to it.value }.toSet())
        assertTrue(restored.tiles.none { it.merged || it.spawned })
        assertEquals(movedBoard.revision + 1, restored.revision)

        val secondUndo = engine.handleAction(undone.state, TwentyFortyEightEngine.ACTION_UNDO, emptyMap(), 5_300L)
        assertFalse(secondUndo.changed)
        assertNotNull(secondUndo.message)
    }

    @Test
    fun smallBoardKeepsTilesInBoundsAcrossRepeatedSwipes() {
        var state = engine.startNew(
            seed = 99L,
            nowMillis = 1_000L,
            options = mapOf(TwentyFortyEightEngine.OPTION_BOARD_SIZE to "3"),
        )
        val directions = listOf("left", "up", "right", "down")
        repeat(60) { index ->
            state = engine.handleAction(
                state,
                TwentyFortyEightEngine.ACTION_SWIPE,
                mapOf("direction" to directions[index % directions.size]),
                nowMillis = 2_000L + index * 100L,
            ).state
            val board = engine.decodeBoard(state)
            assertTrue("越界方块：$board", board.tiles.all { it.row in 0..2 && it.col in 0..2 })
            assertEquals("重复 id：$board", board.tiles.size, board.tiles.map { it.id }.toSet().size)
            assertTrue(board.tiles.size <= 9)
        }
        assertEquals(3, state.boardSize)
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

        val board = engine.renderBoard(state, "viewer")

        assertEquals(PluginMotionLayout.GRID, board.layout)
        assertEquals(4, board.rows)
        assertEquals(4, board.cols)
        assertEquals(4, board.revision)
        assertTrue(board.subtitle.contains("4×4"))
        assertTrue(board.subtitle.contains("最高块 2048"))
        val tiles = board.items.associateBy { it.id }
        assertTrue(tiles.getValue("tile-1").spawned)
        assertTrue(tiles.getValue("tile-2").merged)
        assertEquals(2, tiles.getValue("tile-2").zIndex)
        assertEquals("2048", tiles.getValue("tile-3").label)
        assertEquals(11, tiles.getValue("tile-3").level)
        assertEquals("NEGATIVE", tiles.getValue("tile-3").tone.name)
        assertEquals(7, tiles.getValue("tile-2").level)
        assertEquals("POSITIVE", tiles.getValue("tile-2").tone.name)
        assertEquals(0, tiles.getValue("tile-1").level)
        assertTrue(board.items.all { it.shape == PluginMotionShape.ROUNDED_RECT })
        assertTrue(board.items.all { !it.interactive })

        val metrics = engine.renderMetrics(state, "viewer")
        assertEquals(listOf("分数", "步数"), metrics.map { it.label })
        assertEquals("0", metrics.first().value)
        assertEquals("0", metrics.last().value)
    }

    @Test
    fun statsAreIsolatedPerBoardSize() {
        val records = listOf(
            history("2048", GameMode.SINGLE, 100, 4),
            history("2048", GameMode.SINGLE, 300, 4),
            history("2048", GameMode.LAN_2P, 200, 4),
            history("2048", GameMode.SINGLE, 900, 5),
        )

        val classic = engine.statsFor(records, TwentyFortyEightEngine.statsKey(4))
        assertEquals(listOf("本规格最高", "双人最佳", "游玩次数"), classic.map { it.label })
        assertEquals(listOf("300", "200", "3"), classic.map { it.value })

        val wide = engine.statsFor(records, TwentyFortyEightEngine.statsKey(5))
        assertEquals(listOf("900", "-", "1"), wide.map { it.value })

        val empty = engine.statsFor(records, TwentyFortyEightEngine.statsKey(3))
        assertEquals(listOf("-", "-", "0"), empty.map { it.value })
    }

    @Test
    fun historyDraftUsesFinishedResultBoardSizeAndStatsKey() {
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
            boardSize = 5,
        )

        val draft = engine.summarizeForHistory(state, "")

        assertEquals(GameCatalog.ID_2048, draft.gameId)
        assertEquals(GameMode.SINGLE, draft.mode)
        assertEquals(HistoryResult.FINISHED, draft.result)
        assertEquals(1_280, draft.score)
        assertEquals(32, draft.maxTile)
        assertEquals(45, draft.steps)
        assertEquals(138, draft.durationSec)
        assertEquals(5, draft.boardSize)
        assertEquals("2048_5x5", draft.statsKey)
    }

    private fun history(
        gameId: String,
        mode: GameMode,
        score: Int,
        side: Int,
    ): HistoryRecord = HistoryRecord(
        id = "$gameId-$mode-$score-$side",
        gameId = gameId,
        mode = mode,
        category = GameCategory.PUZZLE,
        result = HistoryResult.FINISHED,
        score = score,
        maxTile = 32,
        steps = 10,
        durationSec = 60,
        playedAt = 1_000L,
        boardSize = side,
        statsKey = TwentyFortyEightEngine.statsKey(side),
    )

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
        boardSize = 4,
    )
}
