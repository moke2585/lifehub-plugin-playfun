package com.lifehub.plugins.playfun

import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MinesweeperAndSpiderTest {

    private val now = 1_700_000_000_000L
    private val minesweeper = GameCatalog.engine(GameCatalog.ID_MINESWEEPER) as MinesweeperEngine
    private val spider = GameCatalog.engine(GameCatalog.ID_SPIDER) as SpiderSolitaireEngine

    @Test
    fun minesweeperFirstClickIsSafeAndSupportsFlagChordingAndUndo() {
        val initial = minesweeper.startNew(seed = 101L, nowMillis = now)
        val firstTap = minesweeper.handleAction(
            initial,
            PLAYFUN_ACTION_TAP,
            mapOf("row" to "4", "col" to "4"),
            now + 500L,
        )
        assertTrue(firstTap.changed)
        assertFalse(firstTap.state.finished)
        val board = minesweeper.decodeBoard(firstTap.state)!!
        assertTrue(board.generated)
        assertEquals(MINESWEEPER_MINES, board.mines.count { it == '*' })
        // 首击 3×3 邻域无雷且必展开
        for (dr in -1..1) {
            for (dc in -1..1) {
                val idx = (4 + dr) * MINESWEEPER_SIZE + (4 + dc)
                assertTrue(board.mines[idx] != '*')
                assertEquals('O', board.marks[idx])
            }
        }

        // 切换插旗模式并给第一颗雷插旗
        val flagOn = minesweeper.handleAction(firstTap.state, MinesweeperEngine.ACTION_TOGGLE_FLAG, emptyMap(), now + 1_000L)
        assertTrue(flagOn.changed)
        assertTrue(minesweeper.decodeBoard(flagOn.state)!!.flagMode)
        val mineIdx = board.mines.indexOf('*')
        val flagged = minesweeper.handleAction(
            flagOn.state,
            PLAYFUN_ACTION_TAP,
            mapOf("row" to "${mineIdx / MINESWEEPER_SIZE}", "col" to "${mineIdx % MINESWEEPER_SIZE}"),
            now + 1_500L,
        )
        assertTrue(flagged.changed)
        assertEquals('F', minesweeper.decodeBoard(flagged.state)!!.marks[mineIdx])

        // 撤销插旗
        val undone = minesweeper.handleAction(flagged.state, PLAYFUN_ACTION_UNDO, emptyMap(), now + 2_000L)
        assertTrue(undone.changed)
        assertEquals('.', minesweeper.decodeBoard(undone.state)!!.marks[mineIdx])
    }

    @Test
    fun minesweeperDetectsWinWhenAllSafeCellsOpened() {
        val mines = CharArray(MINESWEEPER_CELLS) { '.' }
        for (i in 0 until MINESWEEPER_MINES) mines[i] = '*'
        val marks = CharArray(MINESWEEPER_CELLS) { if (it < MINESWEEPER_MINES || it == MINESWEEPER_CELLS - 1) '.' else 'O' }
        val state = minesweeper.startNew(seed = 1L, nowMillis = now).copy(
            boardJson = playFunJson.encodeToString(
                MinesweeperBoardState(
                    mines = mines.concatToString(),
                    marks = marks.concatToString(),
                    generated = true,
                ),
            ),
        )
        val win = minesweeper.handleAction(
            state,
            PLAYFUN_ACTION_TAP,
            mapOf("row" to "8", "col" to "8"),
            now + 1_000L,
        )
        assertTrue(win.state.finished)
        assertEquals(HistoryResult.WIN, win.state.result)
    }

    @Test
    fun spiderDeals104CardsMovesDescendingRunsCollectsKingToAceAndDealsStock() {
        val initial = spider.startNew(seed = 77L, nowMillis = now)
        val board = spider.decodeBoard(initial)!!
        assertEquals(SPIDER_COLS, board.columns.size)
        assertEquals(48, board.columns.sumOf { it.size })
        assertEquals(56, board.stock.size)
        assertEquals(SpiderSolitaireEngine.BOARD_ASSET, spider.renderBoard(initial, "").backgroundAsset)

        // 发一轮牌：8 列均非空，每列多 1 张明牌
        val dealt = spider.handleAction(initial, SpiderSolitaireEngine.ACTION_DEAL, emptyMap(), now + 1_000L)
        assertTrue(dealt.changed)
        val afterDeal = spider.decodeBoard(dealt.state)!!
        assertEquals(56, afterDeal.columns.sumOf { it.size })
        assertEquals(48, afterDeal.stock.size)

        // 构造凑齐 K→A 的移牌场景：列 0 为 K..2（12 张明牌），列 1 为 1 张暗牌 + 1 张 A 明牌
        val col0 = (13 downTo 2).mapIndexed { i, r -> SpiderCard(id = 100 + i, rank = r, faceUp = true) }
        val col1 = listOf(
            SpiderCard(id = 200, rank = 5, faceUp = false),
            SpiderCard(id = 201, rank = 1, faceUp = true),
        )
        val cols = MutableList(SPIDER_COLS) { emptyList<SpiderCard>() }
        cols[0] = col0
        cols[1] = col1
        val customState = initial.copy(
            boardJson = playFunJson.encodeToString(SpiderBoardState(columns = cols, stock = emptyList())),
        )
        // 选中列 1 的 A -> 放到列 0 的 2 上 -> 自动收齐 1 组并翻开列 1 的暗牌
        val selected = spider.handleAction(customState, PLAYFUN_ACTION_TAP, mapOf("col" to "1", "idx" to "1"), now + 2_000L)
        assertTrue(selected.changed)
        val moved = spider.handleAction(selected.state, PLAYFUN_ACTION_TAP, mapOf("col" to "0", "idx" to "11"), now + 2_500L)
        assertTrue(moved.changed)
        val finalBoard = spider.decodeBoard(moved.state)!!
        assertEquals(1, finalBoard.completedRuns)
        assertTrue(finalBoard.columns[0].isEmpty())
        assertEquals(1, finalBoard.columns[1].size)
        assertTrue(finalBoard.columns[1].single().faceUp)

        // 有空列时禁止发牌
        val emptyColState = moved.state.copy(
            boardJson = playFunJson.encodeToString(finalBoard.copy(stock = List(8) { SpiderCard(id = 300 + it, rank = 1) })),
        )
        val blockedDeal = spider.handleAction(emptyColState, SpiderSolitaireEngine.ACTION_DEAL, emptyMap(), now + 3_000L)
        assertFalse(blockedDeal.changed)
    }

    @Test
    fun spiderSupportsGroupDragAndDrop() {
        val now = 10_000L
        val initial = spider.startNew(seed = 2026L, nowMillis = now)
        val cols = MutableList(SPIDER_COLS) { emptyList<SpiderCard>() }
        cols[0] = listOf(
            SpiderCard(id = 1, rank = 10, faceUp = false),
            SpiderCard(id = 2, rank = 7, faceUp = true),
            SpiderCard(id = 3, rank = 6, faceUp = true),
        )
        cols[1] = listOf(
            SpiderCard(id = 4, rank = 8, faceUp = true),
        )
        val state = initial.copy(
            boardJson = playFunJson.encodeToString(SpiderBoardState(columns = cols, stock = emptyList())),
        )
        val rendered = spider.renderBoard(state, "")
        val card1 = rendered.items.first { it.id == "c1" }
        val card2 = rendered.items.first { it.id == "c2" }
        val card3 = rendered.items.first { it.id == "c3" }
        assertFalse(card1.draggable)
        assertTrue(card2.draggable)
        assertTrue(card3.draggable)
        assertEquals("col-0", card2.dragGroupId)
        assertEquals("col-0", card3.dragGroupId)

        // 拖回同列不改变状态
        val sameCol = spider.handleAction(
            state,
            SpiderSolitaireEngine.ACTION_DROP,
            mapOf("col" to "0", "idx" to "1", "targetCol" to "0"),
            now + 500L,
        )
        assertFalse(sameCol.changed)

        // 整叠拖到列 1（8 上放 7->6）成功并翻开暗牌 10
        val dropped = spider.handleAction(
            state,
            SpiderSolitaireEngine.ACTION_DROP,
            mapOf("col" to "0", "idx" to "1", "targetCol" to "1"),
            now + 1_000L,
        )
        assertTrue(dropped.changed)
        val after = spider.decodeBoard(dropped.state)!!
        assertEquals(listOf(10), after.columns[0].map { it.rank })
        assertTrue(after.columns[0].single().faceUp)
        assertEquals(listOf(8, 7, 6), after.columns[1].map { it.rank })
    }
}
