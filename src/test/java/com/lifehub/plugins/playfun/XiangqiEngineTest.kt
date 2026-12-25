package com.lifehub.plugins.playfun

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XiangqiEngineTest {

    private val engine = XiangqiEngine(GameCatalog.definitions.first { it.id == GameCatalog.ID_XIANGQI })
    private val now = 1_700_000_000_000L

    // ------------------------------------------------------------------
    // 目录与初始局面
    // ------------------------------------------------------------------

    @Test
    fun definitionAndInitialBoard() {
        assertEquals(GameCatalog.ID_XIANGQI, engine.definition.id)
        assertEquals(GameMode.SINGLE, engine.definition.defaultMode)
        assertTrue(engine.definition.supportsSingle)
        assertTrue(engine.definition.supportsLan)
        assertEquals(GameCategory.BOARD, engine.definition.category)
        assertEquals(LanSyncMode.TURN_BASED, engine.lanSyncMode)
        assertFalse(engine.hasBoardSizeOption)
        assertEquals("9×10", engine.boardLabel(10))
        assertEquals("xiangqi", engine.detailStatsKey(10))
        assertEquals("xiangqi", engine.singleActiveKey(10))

        assertEquals(90, XIANGQI_INITIAL_CELLS.length)
        assertEquals(32, XIANGQI_INITIAL_CELLS.count { it != '.' })
        assertEquals(90, XIANGQI_INITIAL_IDS.size)
        assertEquals(32, XIANGQI_INITIAL_IDS.count { it > 0 })
        assertEquals(32, XIANGQI_INITIAL_IDS.filter { it > 0 }.toSet().size)

        val state = engine.startNew(seed = 7L, nowMillis = now, options = playFunOptions(GameMode.SINGLE, 10, 0))
        val board = engine.decodeBoard(state)!!
        assertEquals(XIANGQI_INITIAL_CELLS, board.cells)
        assertEquals(0, board.turn)
        assertFalse(state.finished)
    }

    // ------------------------------------------------------------------
    // 棋子走法规则
    // ------------------------------------------------------------------

    @Test
    fun pawnMovesForwardOnlyBeforeRiverAndSidewaysAfterCrossing() {
        val kings = listOf(idx(9, 4) to 'K', idx(0, 3) to 'k')
        // 未过河：红兵在 (6,4) 只能向前到 (5,4)
        val beforeRiver = cells(kings + (idx(6, 4) to 'P'))
        val before = engine.legalMovesForTest(beforeRiver, 0).map { it % 100 }.toSet()
        assertTrue(idx(5, 4) in before)
        assertFalse(idx(6, 3) in before)
        assertFalse(idx(6, 5) in before)

        // 已过河（红方行号 <= 4）：可前进 + 左右横走
        val crossed = cells(kings + (idx(4, 4) to 'P'))
        val after = engine.legalMovesForTest(crossed, 0).map { it % 100 }.toSet()
        assertTrue(idx(3, 4) in after)
        assertTrue(idx(4, 3) in after)
        assertTrue(idx(4, 5) in after)
    }

    @Test
    fun horseLegBlockedAndElephantCannotCrossRiver() {
        val kings = listOf(idx(9, 4) to 'K', idx(0, 3) to 'k')
        // 马在 (5,4)，蹩马腿格 (4,4)
        val horseBlocked = cells(kings + (idx(5, 4) to 'N') + (idx(4, 4) to 'P'))
        assertFalse(idx(3, 3) in dests(horseBlocked, 0))
        val horseOpen = cells(kings + (idx(5, 4) to 'N'))
        assertTrue(idx(3, 3) in dests(horseOpen, 0))
        assertTrue(idx(3, 5) in dests(horseOpen, 0))

        // 象在 (5,2)（己方河界上），不能过河到 (3,0)/(3,4)，只能走 (7,0)/(7,4)
        val elephant = cells(kings + (idx(5, 2) to 'B'))
        val elephantDests = dests(elephant, 0)
        assertTrue(idx(7, 0) in elephantDests)
        assertTrue(idx(7, 4) in elephantDests)
        assertFalse(idx(3, 0) in elephantDests)
        assertFalse(idx(3, 4) in elephantDests)
    }

    @Test
    fun cannonNeedsExactlyOneScreenToCapture() {
        val base = listOf(
            idx(9, 3) to 'K',
            idx(0, 5) to 'k',
            idx(5, 0) to 'C',
            idx(5, 4) to 'r',
        )
        // 无炮架：不能吃，但可走到空位 (5,1)
        val noScreen = dests(cells(base), 0)
        assertFalse(idx(5, 4) in noScreen)
        assertTrue(idx(5, 1) in noScreen)

        // 一个炮架：可以隔子吃 (5,4)
        val oneScreen = dests(cells(base + (idx(5, 2) to 'P')), 0)
        assertTrue(idx(5, 4) in oneScreen)

        // 两个炮架：不能吃
        val twoScreens = dests(cells(base + (idx(5, 2) to 'P') + (idx(5, 3) to 'P')), 0)
        assertFalse(idx(5, 4) in twoScreens)
    }

    @Test
    fun kingsCannotFaceEachOtherAfterMove() {
        val base = cells(
            listOf(
                idx(8, 4) to 'K',
                idx(0, 4) to 'k',
                idx(5, 4) to 'R',
            ),
        )
        val moves = dests(base, 0)
        // 车横走会露出飞将，非法；沿同列移动仍挡在将帅之间，合法。
        assertFalse(idx(5, 5) in moves)
        assertTrue(idx(4, 4) in moves)
    }

    @Test
    fun inCheckOnlyKingEscapesAreLegal() {
        // 红帅在 (9,4)，黑车在 (0,4) 同列将军（中间无子），黑将在 (0,3) 不照面
        val checked = cells(
            listOf(
                idx(9, 4) to 'K',
                idx(0, 4) to 'r',
                idx(0, 3) to 'k',
            ),
        )
        val moves = engine.legalMovesForTest(checked, 0)
        assertTrue(moves.isNotEmpty())
        assertTrue(moves.all { it / 100 == idx(9, 4) })
        val dests = moves.map { it % 100 }.toSet()
        // (9,3) 与黑将同列会形成飞将，(8,4) 仍在黑车同列，均非法；只剩 (9,5)。
        assertEquals(setOf(idx(9, 5)), dests)
    }

    // ------------------------------------------------------------------
    // 对局交互：选中 → 走子 → AI 回应 / 将死 / 撤销
    // ------------------------------------------------------------------

    @Test
    fun selectMoveCheckmateFinishesAndRecordsWin() {
        // 红双车绝杀：黑将 (0,4)；红车 (1,8) 控第 1 行，另一红车 (2,0) 走到 (0,0) 控第 0 行。
        // 红帅 (9,4) 与黑将同列，放红兵 (5,4) 挡住避免飞将。
        val boardCells = cells(
            listOf(
                idx(0, 4) to 'k',
                idx(1, 8) to 'R',
                idx(2, 0) to 'R',
                idx(9, 4) to 'K',
                idx(5, 4) to 'P',
            ),
        )
        val initial = stateOf(boardCells, turn = 0)
        val select = engine.handleAction(initial, PLAYFUN_ACTION_TAP, mapOf("row" to "2", "col" to "0"), now)
        assertTrue(select.changed)
        assertEquals(0, select.state.steps)
        val selected = engine.decodeBoard(select.state)!!
        assertEquals(idx(2, 0), selected.selected)

        val stage = engine.renderBoard(select.state, "")
        val selectedItem = stage.items.single { it.subLabel == "已选" }
        assertEquals("已选", selectedItem.subLabel)
        assertTrue(stage.items.any { it.id.startsWith("hint-") })

        val move = engine.handleAction(select.state, PLAYFUN_ACTION_TAP, mapOf("row" to "0", "col" to "0"), now + 1_000)
        assertTrue(move.changed)
        assertTrue(move.state.finished)
        assertEquals(HistoryResult.WIN, move.state.result)
        assertEquals(1, move.state.steps)
        assertEquals("将死对手，获胜！", move.message)
        val board = engine.decodeBoard(move.state)!!
        assertEquals(0, board.outcome)
        assertEquals(1, board.turn)
        assertEquals('R', board.cells[idx(0, 0)])

        val draft = engine.summarizeForHistory(move.state, "")
        assertEquals(GameCatalog.ID_XIANGQI, draft.gameId)
        assertEquals(HistoryResult.WIN, draft.result)
        assertEquals("将死对手", draft.note)
        assertEquals("xiangqi", draft.statsKey)
        assertEquals(1, draft.steps)

        val metrics = engine.renderMetrics(move.state, "")
        assertEquals(listOf("状态", "步数"), metrics.map { it.label })
        assertEquals("胜利", metrics.first().value)
        assertEquals("1", metrics.last().value)
    }

    @Test
    fun illegalTapReportsMessageAndKeepsSelection() {
        val state = stateOf(XIANGQI_INITIAL_CELLS, turn = 0)
        val emptyTap = engine.handleAction(state, PLAYFUN_ACTION_TAP, mapOf("row" to "5", "col" to "0"), now)
        assertFalse(emptyTap.changed)
        assertEquals("请先选择要走的棋子", emptyTap.message)

        // 选中红车 (9,0)，试图直接穿过红兵吃黑卒 (3,0)：非法
        val select = engine.handleAction(state, PLAYFUN_ACTION_TAP, mapOf("row" to "9", "col" to "0"), now)
        assertTrue(select.changed)
        val blocked = engine.handleAction(select.state, PLAYFUN_ACTION_TAP, mapOf("row" to "3", "col" to "0"), now)
        assertFalse(blocked.changed)
        assertEquals("这个棋子不能走到这里", blocked.message)
        assertEquals(idx(9, 0), engine.decodeBoard(blocked.state)!!.selected)
    }

    @Test
    fun singlePlayerAiRespondsAndUndoRevertsBothMoves() {
        val start = engine.startNew(seed = 42L, nowMillis = now, options = playFunOptions(GameMode.SINGLE, 10, 0))
        val select = engine.handleAction(start, PLAYFUN_ACTION_TAP, mapOf("row" to "6", "col" to "0"), now)
        assertTrue(select.changed)
        val moved = engine.handleAction(
            select.state,
            PLAYFUN_ACTION_TAP,
            mapOf("row" to "5", "col" to "0"),
            now + 500,
        )
        assertTrue(moved.changed)
        assertFalse(moved.state.finished)
        assertEquals(2, moved.state.steps)
        val afterBoard = engine.decodeBoard(moved.state)!!
        assertEquals(0, afterBoard.turn)
        assertEquals('P', afterBoard.cells[idx(5, 0)])
        // 黑方 AI 已走一步（可能吃子）：黑子数量不变，红子最多少一枚
        assertEquals(16, afterBoard.cells.count { it in 'a'..'z' })
        assertTrue(afterBoard.cells.count { it in 'A'..'Z' } in 15..16)
        assertNotNull(moved.state.undoJson)

        val undone = engine.handleAction(moved.state, PLAYFUN_ACTION_UNDO, emptyMap(), now + 1_000)
        assertTrue(undone.changed)
        assertFalse(undone.state.finished)
        assertEquals(0, undone.state.steps)
        assertNull(undone.state.undoJson)
        assertEquals(XIANGQI_INITIAL_CELLS, engine.decodeBoard(undone.state)!!.cells)
        val metrics = engine.renderMetrics(undone.state, "")
        assertEquals("轮到你", metrics.first().value)
    }

    @Test
    fun tapDuringOpponentTurnIsRejected() {
        val state = stateOf(XIANGQI_INITIAL_CELLS, turn = 1, mode = GameMode.LAN_2P, localSide = 0)
        val result = engine.handleAction(state, PLAYFUN_ACTION_TAP, mapOf("row" to "9", "col" to "0"), now)
        assertFalse(result.changed)
        assertEquals("还没轮到你走棋", result.message)
    }

    // ------------------------------------------------------------------
    // 回合制联机：token 重放与本地视角结果
    // ------------------------------------------------------------------

    @Test
    fun lastMoveTokenEncodesMoveAndRemoteReplayLosesForClient() {
        // 与将死用例同局面：黑方（客户端 localSide=1）等待红方（对手）走子
        val boardCells = cells(
            listOf(
                idx(0, 4) to 'k',
                idx(1, 8) to 'R',
                idx(2, 0) to 'R',
                idx(9, 4) to 'K',
                idx(5, 4) to 'P',
            ),
        )
        val hostState = stateOf(boardCells, turn = 0, mode = GameMode.LAN_2P, localSide = 0)
        val select = engine.handleAction(hostState, PLAYFUN_ACTION_TAP, mapOf("row" to "2", "col" to "0"), now)
        val moved = engine.handleAction(
            select.state,
            PLAYFUN_ACTION_TAP,
            mapOf("row" to "0", "col" to "0"),
            now + 1_000,
        )
        assertTrue(moved.state.finished)
        val token = engine.lastMoveToken(moved.state)
        assertEquals("2,0,0,0", token)

        // 客户端本地重放同一 token：局面一致，结果为本机视角落败
        val clientState = stateOf(boardCells, turn = 0, mode = GameMode.LAN_2P, localSide = 1)
        val remote = engine.applyRemoteMove(clientState, token!!, now + 1_500)
        assertTrue(remote.changed)
        assertTrue(remote.state.finished)
        assertEquals(HistoryResult.LOSE, remote.state.result)
        assertEquals(1, remote.state.steps)
        assertEquals("被对手将死，落败", remote.message)
        assertEquals(engine.decodeBoard(moved.state)!!.cells, engine.decodeBoard(remote.state)!!.cells)
        val metrics = engine.renderMetrics(remote.state, "")
        assertEquals("落败", metrics.first().value)

        // 非对手回合 / 非法 token 拒绝
        val localTurn = stateOf(XIANGQI_INITIAL_CELLS, turn = 0, mode = GameMode.LAN_2P, localSide = 0)
        assertFalse(engine.applyRemoteMove(localTurn, "0,0,1,0", now).changed)
        val opponentTurn = stateOf(XIANGQI_INITIAL_CELLS, turn = 1, mode = GameMode.LAN_2P, localSide = 0)
        assertFalse(engine.applyRemoteMove(opponentTurn, "bad", now).changed)
        assertFalse(engine.applyRemoteMove(opponentTurn, "0,0,9,0", now).changed)
    }

    @Test
    fun renderBoardUsesPieceAssetsLastMoveAndCheckAlert() {
        val boardCells = cells(
            listOf(
                idx(0, 4) to 'k',
                idx(5, 4) to 'R',
                idx(9, 4) to 'K',
            ),
        )
        val state = stateOf(boardCells, turn = 1, mode = GameMode.LAN_2P, localSide = 1).let {
            val board = engine.decodeBoard(it)!!.copy(lastFrom = idx(7, 4), lastTo = idx(5, 4))
            it.copy(boardJson = encodeXiangqiBoard(board))
        }
        val boardData = engine.renderBoard(state, "")
        assertEquals(XiangqiEngine.BOARD_ASSET, boardData.backgroundAsset)
        val items = boardData.items
        val byId = items.associateBy { it.id }
        assertTrue(byId.containsKey("last-from"))
        assertEquals(idx(7, 4) / XIANGQI_COLS, byId["last-from"]?.row)
        assertEquals(idx(7, 4) % XIANGQI_COLS, byId["last-from"]?.col)

        val king = items.first { it.label == "将" }
        assertEquals("art/xq_b_k.png", king.artAsset)
        assertEquals("将军", king.subLabel)
        assertEquals(12, king.level)
        assertEquals("NEGATIVE", king.tone.name)

        val rook = items.first { it.label == "车" }
        assertEquals("art/xq_r_r.png", rook.artAsset)
        assertEquals(10, rook.level)
        assertEquals("SECONDARY", rook.tone.name)
    }

    @Test
    fun statsForCountsWinsLossesAndPlaysAcrossModes() {
        val records = listOf(
            record(HistoryResult.WIN, GameMode.SINGLE),
            record(HistoryResult.WIN, GameMode.LAN_2P),
            record(HistoryResult.LOSE, GameMode.SINGLE),
            record(HistoryResult.FINISHED, GameMode.SINGLE),
            HistoryRecord(
                id = "other",
                gameId = GameCatalog.ID_2048,
                mode = GameMode.SINGLE,
                category = GameCategory.PUZZLE,
                result = HistoryResult.WIN,
                score = 100,
                maxTile = 16,
                steps = 10,
                durationSec = 30,
                playedAt = now,
                boardSize = 4,
                statsKey = "2048_4x4",
            ),
            record(HistoryResult.WIN, GameMode.SINGLE).copy(statsKey = "2048_4x4"),
        )
        val stats = engine.statsFor(records, "xiangqi")
        assertEquals(listOf("胜局", "负局", "游玩次数"), stats.map { it.label })
        assertEquals(listOf("2", "1", "4"), stats.map { it.value })
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------

    private fun record(result: HistoryResult, mode: GameMode) = HistoryRecord(
        id = "r-${result.name}-${mode.name}",
        gameId = GameCatalog.ID_XIANGQI,
        mode = mode,
        category = GameCategory.BOARD,
        result = result,
        score = 0,
        maxTile = 0,
        steps = 20,
        durationSec = 90,
        playedAt = now,
        boardSize = 10,
        statsKey = "xiangqi",
    )

    private fun idx(row: Int, col: Int): Int = row * XIANGQI_COLS + col

    private fun cells(pieces: List<Pair<Int, Char>>): String {
        val arr = CharArray(XIANGQI_CELLS) { '.' }
        pieces.forEach { (index, piece) -> arr[index] = piece }
        return arr.concatToString()
    }

    private fun idsFor(board: String): List<Int> {
        var next = 1
        return board.map { ch -> if (ch == '.') 0 else next++ }
    }

    private fun stateOf(
        boardCells: String,
        turn: Int,
        mode: GameMode = GameMode.SINGLE,
        localSide: Int = 0,
    ): GameStateEnvelope {
        val board = XiangqiBoardState(cells = boardCells, ids = idsFor(boardCells), turn = turn)
        return GameStateEnvelope(
            gameId = GameCatalog.ID_XIANGQI,
            mode = mode,
            seed = 7L,
            startedAt = now - 10_000L,
            boardJson = playFunJson.encodeToString(board),
            boardSize = XIANGQI_ROWS,
            localSide = localSide,
        )
    }

    private fun dests(boardCells: String, side: Int): Set<Int> =
        engine.legalMovesForTest(boardCells, side).map { it % 100 }.toSet()
}
