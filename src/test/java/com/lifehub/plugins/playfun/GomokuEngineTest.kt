package com.lifehub.plugins.playfun

import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GomokuEngineTest {

    private val engine = GomokuEngine(GameCatalog.definitions.first { it.id == GameCatalog.ID_GOMOKU })
    private val now = 1_700_000_000_000L

    @Test
    fun definitionAndEmptyBoard() {
        assertEquals(GameCatalog.ID_GOMOKU, engine.definition.id)
        assertEquals(GameCategory.BOARD, engine.definition.category)
        assertEquals(LanSyncMode.TURN_BASED, engine.lanSyncMode)
        assertFalse(engine.hasBoardSizeOption)
        assertEquals("12×12", engine.boardLabel(12))
        assertEquals("gomoku_12x12", engine.detailStatsKey(12))
        assertEquals("gomoku", engine.singleActiveKey(12))

        val state = engine.startNew(seed = 9L, nowMillis = now, options = playFunOptions(GameMode.SINGLE, 12, 0))
        val board = engine.decodeBoard(state)!!
        assertEquals(GOMOKU_CELLS, board.cells.length)
        assertEquals(0, board.cells.count { it != '.' })
        assertEquals(0, board.turn)
        assertEquals(-1, board.outcome)
        val stage = engine.renderBoard(state, "")
        assertEquals(12, stage.rows)
        assertEquals(12, stage.cols)
        assertTrue(stage.items.isEmpty())
    }

    @Test
    fun singlePlacementAutoRepliesAndCanBeUndone() {
        val start = engine.startNew(seed = 21L, nowMillis = now, options = playFunOptions(GameMode.SINGLE, 12, 0))
        val step = engine.handleAction(start, PLAYFUN_ACTION_TAP, mapOf("row" to "5", "col" to "5"), now)
        assertTrue(step.changed)
        assertFalse(step.state.finished)
        assertEquals(2, step.state.steps)
        val board = engine.decodeBoard(step.state)!!
        assertEquals(0, board.turn)
        assertEquals('X', board.cells[5 * 12 + 5])
        assertEquals(1, board.cells.count { it == 'X' })
        assertEquals(1, board.cells.count { it == 'O' })
        assertTrue(board.lastCell != 5 * 12 + 5)

        // 已落子格不能重复落子
        val occupied = engine.handleAction(step.state, PLAYFUN_ACTION_TAP, mapOf("row" to "5", "col" to "5"), now)
        assertFalse(occupied.changed)
        assertEquals("这里已经有棋子了", occupied.message)

        val undone = engine.handleAction(step.state, PLAYFUN_ACTION_UNDO, emptyMap(), now + 100)
        assertTrue(undone.changed)
        assertEquals(0, undone.state.steps)
        assertEquals(0, engine.decodeBoard(undone.state)!!.cells.count { it != '.' })
    }

    @Test
    fun stonesUseHighContrastArtAssetsAndLastMoveMarker() {
        val state = stateWith(
            stones = listOf(stone(3, 3, 'X'), stone(3, 4, 'O')),
            turn = 0,
        ).let {
            val board = engine.decodeBoard(it)!!.copy(lastCell = 3 * 12 + 4)
            it.copy(boardJson = playFunJson.encodeToString(board))
        }
        val boardData = engine.renderBoard(state, "")
        assertEquals(GomokuEngine.BOARD_ASSET, boardData.backgroundAsset)
        val items = boardData.items.associateBy { it.id }
        assertEquals("art/gomoku_black.png", items["s${3 * 12 + 3}"]?.artAsset)
        assertEquals("art/gomoku_white_last.png", items["s${3 * 12 + 4}"]?.artAsset)
        assertEquals(10, items["s${3 * 12 + 4}"]?.level)
    }

    @Test
    fun horizontalVerticalAndDiagonalFiveWin() {
        // 横向：黑 X 在 (4,2) 等 5 子，落 (4,6) 连成五
        val horizontal = stateWith(
            stones = listOf(
                stone(4, 2, 'X'), stone(4, 3, 'X'), stone(4, 4, 'X'), stone(4, 5, 'X'),
            ),
            turn = 0,
        )
        val h = engine.handleAction(horizontal, PLAYFUN_ACTION_TAP, mapOf("row" to "4", "col" to "6"), now)
        assertTrue(h.state.finished)
        assertEquals(HistoryResult.WIN, h.state.result)
        val hBoard = engine.decodeBoard(h.state)!!
        assertEquals(0, hBoard.outcome)
        assertEquals(5, hBoard.winCells.size)
        assertEquals("五子连珠，获胜！", h.message)
        val winItems = engine.renderBoard(h.state, "").items.filter { it.level == 12 }
        assertEquals(5, winItems.size)
        assertTrue(winItems.all { it.tone.name == "POSITIVE" })
        assertTrue(winItems.all { it.artAsset == "art/gomoku_black_win.png" })
        val draft = engine.summarizeForHistory(h.state, "")
        assertEquals("五子连珠", draft.note)
        assertEquals("gomoku_12x12", draft.statsKey)
        assertEquals(HistoryResult.WIN, draft.result)

        // 纵向：白 O 在 (2,8)..(5,8)，落 (6,8) 连成五（客户端视角 localSide=1，轮白）
        val vertical = stateWith(
            stones = listOf(
                stone(2, 8, 'O'), stone(3, 8, 'O'), stone(4, 8, 'O'), stone(5, 8, 'O'),
            ),
            turn = 1,
            mode = GameMode.LAN_2P,
            localSide = 1,
        )
        val v = engine.handleAction(vertical, PLAYFUN_ACTION_TAP, mapOf("row" to "6", "col" to "8"), now)
        assertTrue(v.state.finished)
        assertEquals(HistoryResult.WIN, v.state.result)

        // 斜向：黑 X 在主对角线 (1,1)..(4,4)，落 (5,5) 连成五
        val diagonal = stateWith(
            stones = listOf(
                stone(1, 1, 'X'), stone(2, 2, 'X'), stone(3, 3, 'X'), stone(4, 4, 'X'),
            ),
            turn = 0,
        )
        val d = engine.handleAction(diagonal, PLAYFUN_ACTION_TAP, mapOf("row" to "5", "col" to "5"), now)
        assertTrue(d.state.finished)
        assertEquals(HistoryResult.WIN, d.state.result)
        assertEquals(5, engine.decodeBoard(d.state)!!.winCells.size)

        // 反斜向：黑 X 在 (2,8)..(5,5)，落 (6,4)
        val anti = stateWith(
            stones = listOf(
                stone(2, 8, 'X'), stone(3, 7, 'X'), stone(4, 6, 'X'), stone(5, 5, 'X'),
            ),
            turn = 0,
        )
        val a = engine.handleAction(anti, PLAYFUN_ACTION_TAP, mapOf("row" to "6", "col" to "4"), now)
        assertTrue(a.state.finished)
        assertEquals(HistoryResult.WIN, a.state.result)
    }

    @Test
    fun overlineSixAlsoWins() {
        val valid = stateWith(
            stones = listOf(
                stone(7, 1, 'X'), stone(7, 2, 'X'), stone(7, 3, 'X'), stone(7, 4, 'X'), stone(7, 5, 'X'),
            ),
            turn = 0,
        )
        val six = engine.handleAction(valid, PLAYFUN_ACTION_TAP, mapOf("row" to "7", "col" to "6"), now)
        assertTrue(six.state.finished)
        assertEquals(6, engine.decodeBoard(six.state)!!.winCells.size)

        val cells = CharArray(GOMOKU_CELLS) { '.' }
        for (col in 1..6) cells[7 * 12 + col] = 'X'
        assertEquals(6, GomokuEngine.findWinLine(cells, 7 * 12 + 3, 0).size)
    }

    @Test
    fun aiTakesImmediateWinAndBlocksOpponentFour() {
        // AI（白 O）已有四连 (8,4)..(8,7)，玩家黑 X 在远处落子；AI 应直接连五获胜 → 玩家判负
        val winForAi = stateWith(
            stones = listOf(
                stone(8, 4, 'O'), stone(8, 5, 'O'), stone(8, 6, 'O'), stone(8, 7, 'O'),
            ),
            turn = 0,
        )
        val lost = engine.handleAction(winForAi, PLAYFUN_ACTION_TAP, mapOf("row" to "0", "col" to "0"), now)
        assertTrue(lost.state.finished)
        assertEquals(HistoryResult.LOSE, lost.state.result)
        val lostBoard = engine.decodeBoard(lost.state)!!
        assertEquals(1, lostBoard.outcome)
        assertTrue(lostBoard.winCells.size >= 5)
        assertTrue(lostBoard.cells[8 * 12 + 3] == 'O' || lostBoard.cells[8 * 12 + 8] == 'O')

        // 玩家黑 X 已有四连 (9,2)..(9,5)，但玩家误落远处 (0,0)；AI 必须堵在 (9,1) 或 (9,6)
        val block = stateWith(
            stones = listOf(
                stone(9, 2, 'X'), stone(9, 3, 'X'), stone(9, 4, 'X'), stone(9, 5, 'X'),
            ),
            turn = 0,
        )
        val blocked = engine.handleAction(block, PLAYFUN_ACTION_TAP, mapOf("row" to "0", "col" to "0"), now)
        assertFalse(blocked.state.finished)
        val blockedBoard = engine.decodeBoard(blocked.state)!!
        val left = blockedBoard.cells[9 * 12 + 1]
        val right = blockedBoard.cells[9 * 12 + 6]
        assertTrue("AI 应堵在四连端点，实际 left=$left right=$right", left == 'O' || right == 'O')
        assertEquals(HistoryResult.LOSE, engine.summarizeForHistory(lost.state, "").result)
    }

    @Test
    fun remoteMoveReplayPerspectiveAndValidation() {
        // 客户端（localSide=1，执白）收到房主（执黑）落子，黑连成五 → 客户端判负
        val clientState = stateWith(
            stones = listOf(
                stone(3, 1, 'X'), stone(3, 2, 'X'), stone(3, 3, 'X'), stone(3, 4, 'X'),
            ),
            turn = 0,
            mode = GameMode.LAN_2P,
            localSide = 1,
        )
        val remote = engine.applyRemoteMove(clientState, "3,5", now + 1_000)
        assertTrue(remote.changed)
        assertTrue(remote.state.finished)
        assertEquals(HistoryResult.LOSE, remote.state.result)
        assertEquals(1, remote.state.steps)
        assertEquals("对手连成五子，落败", remote.message)
        assertEquals("对手五子连珠", engine.summarizeForHistory(remote.state, "").note)

        // 本地回合时拒绝对手落子指令；非法 token 拒绝
        val localTurn = stateWith(stones = emptyList(), turn = 0, mode = GameMode.LAN_2P, localSide = 0)
        assertFalse(engine.applyRemoteMove(localTurn, "5,5", now).changed)
        val opponentTurn = stateWith(stones = emptyList(), turn = 1, mode = GameMode.LAN_2P, localSide = 0)
        assertFalse(engine.applyRemoteMove(opponentTurn, "bad", now).changed)
        assertFalse(engine.applyRemoteMove(opponentTurn, "12,0", now).changed)
        // 对手落子成功并切回本地回合
        val applied = engine.applyRemoteMove(opponentTurn, "5,6", now + 10)
        assertTrue(applied.changed)
        assertEquals(0, engine.decodeBoard(applied.state)!!.turn)
        assertEquals("5,6", engine.lastMoveToken(applied.state))
        assertNotNull(applied.state.boardJson)
    }

    @Test
    fun statsForCountsWinsLossesAndPlays() {
        val records = listOf(
            record(HistoryResult.WIN),
            record(HistoryResult.LOSE),
            record(HistoryResult.FINISHED),
        )
        val stats = engine.statsFor(records, "gomoku_12x12")
        assertEquals(listOf("胜局", "负局", "游玩次数"), stats.map { it.label })
        assertEquals(listOf("1", "1", "3"), stats.map { it.value })
        val metrics = engine.renderMetrics(
            stateWith(stones = emptyList(), turn = 0),
            "",
        )
        assertEquals(listOf("状态", "步数"), metrics.map { it.label })
        assertEquals("轮到你", metrics.first().value)
    }

    // ------------------------------------------------------------------

    private fun record(result: HistoryResult) = HistoryRecord(
        id = "r-${result.name}",
        gameId = GameCatalog.ID_GOMOKU,
        mode = GameMode.SINGLE,
        category = GameCategory.BOARD,
        result = result,
        score = 0,
        maxTile = 0,
        steps = 12,
        durationSec = 40,
        playedAt = now,
        boardSize = 12,
        statsKey = "gomoku_12x12",
    )

    private fun stone(row: Int, col: Int, ch: Char): Pair<Int, Char> = (row * GOMOKU_SIZE + col) to ch

    private fun stateWith(
        stones: List<Pair<Int, Char>>,
        turn: Int,
        mode: GameMode = GameMode.SINGLE,
        localSide: Int = 0,
    ): GameStateEnvelope {
        val arr = CharArray(GOMOKU_CELLS) { '.' }
        stones.forEach { (index, ch) -> arr[index] = ch }
        val board = GomokuBoardState(cells = arr.concatToString(), turn = turn)
        return GameStateEnvelope(
            gameId = GameCatalog.ID_GOMOKU,
            mode = mode,
            seed = 13L,
            startedAt = now - 5_000L,
            boardJson = playFunJson.encodeToString(board),
            boardSize = GOMOKU_SIZE,
            localSide = localSide,
        )
    }
}
