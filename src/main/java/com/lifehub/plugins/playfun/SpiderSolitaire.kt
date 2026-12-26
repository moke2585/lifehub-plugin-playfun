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

internal const val SPIDER_COLS = 8
internal const val SPIDER_RUNS_TOTAL = 8
internal const val SPIDER_CARDS_TOTAL = SPIDER_RUNS_TOTAL * 13
internal const val SPIDER_STATS_KEY = "spider_1suit"

/** 单张蜘蛛纸牌（稳定 id 驱动宿主 motionBoard 补间飞牌）。 */
@Serializable
internal data class SpiderCard(
    val id: Int,
    /** 1 = A, 2..10, 11 = J, 12 = Q, 13 = K。 */
    val rank: Int,
    val faceUp: Boolean = false,
)

@Serializable
internal data class SpiderBoardState(
    val columns: List<List<SpiderCard>> = List(SPIDER_COLS) { emptyList() },
    val stock: List<SpiderCard> = emptyList(),
    val completedRuns: Int = 0,
    val selectedCol: Int = -1,
    val selectedIdx: Int = -1,
    /** -1 进行中 / 0 胜利。 */
    val outcome: Int = -1,
    val revision: Int = 0,
)

/**
 * 《蜘蛛纸牌》玩法引擎（经典单花色 ♠ 8 列版，共 104 张牌）：
 * - 初始 8 列各发 6 张（5 暗 1 明，共 48 张），发牌堆 56 张（7 轮 × 8 张）；
 * - 点选连续递减明牌段再点目标列即可移牌，凑齐 K→A 自动收牌，收齐 8 组获胜；
 * - 使用宿主 NORMALIZED 动效舞台渲染纵向叠牌与飞牌动画，并支持 1 步撤销。
 */
class SpiderSolitaireEngine(
    override val definition: GameDefinition,
) : PlayFunGameEngine {

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override val hasBoardSizeOption: Boolean = false

    override fun sanitizeBoardSize(value: Int): Int = SPIDER_COLS

    override fun boardLabel(boardSize: Int): String = "单花色 · 8列"

    override fun singleActiveKey(boardSize: Int): String = definition.id

    override fun detailStatsKey(boardSize: Int): String = SPIDER_STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val rng = Random(seed)
        val deck = ArrayList<SpiderCard>(SPIDER_CARDS_TOTAL)
        var nextId = 1
        repeat(SPIDER_RUNS_TOTAL) {
            for (rank in 1..13) {
                deck.add(SpiderCard(id = nextId++, rank = rank, faceUp = false))
            }
        }
        deck.shuffle(rng)
        val columns = MutableList(SPIDER_COLS) { ArrayList<SpiderCard>(6) }
        var cursor = 0
        for (col in 0 until SPIDER_COLS) {
            for (i in 0 until 6) {
                val card = deck[cursor++]
                columns[col].add(card.copy(faceUp = i == 5))
            }
        }
        val stock = deck.subList(cursor, deck.size).toList()
        val board = SpiderBoardState(columns = columns, stock = stock)
        return GameStateEnvelope(
            gameId = definition.id,
            mode = GameMode.SINGLE,
            seed = seed,
            startedAt = nowMillis,
            score = 500,
            boardJson = playFunJson.encodeToString(board),
            boardSize = SPIDER_COLS,
            lastActiveAt = nowMillis,
        )
    }

    override fun handleAction(
        state: GameStateEnvelope,
        action: String,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult = when (action) {
        PLAYFUN_ACTION_TAP -> tap(state, params, nowMillis)
        ACTION_DROP -> drop(state, params, nowMillis)
        ACTION_DEAL -> deal(state, nowMillis)
        PLAYFUN_ACTION_UNDO -> undo(state, nowMillis)
        else -> GameStepResult(state, changed = false, message = "不支持的操作：$action")
    }

    override fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData {
        val board = decodeSpiderBoard(state.boardJson) ?: SpiderBoardState()
        val items = ArrayList<PluginMotionItem>(112)
        val cardW = 0.116f
        val cardH = 0.127f
        val topY = 0.082f
        val maxBottomY = 0.925f

        for (col in 0 until SPIDER_COLS) {
            val x = (col + 0.5f) / SPIDER_COLS.toFloat()
            val pile = board.columns.getOrElse(col) { emptyList() }
            if (pile.isEmpty()) {
                items.add(
                    PluginMotionItem(
                        id = "slot-$col",
                        row = -1,
                        col = col,
                        x = x,
                        y = topY,
                        widthFraction = cardW,
                        heightFraction = cardH,
                        shape = PluginMotionShape.ROUNDED_RECT,
                        label = "+",
                        tone = PluginMotionTone.MUTED,
                        level = 0,
                        zIndex = 0,
                        interactive = !state.finished,
                        params = mapOf("col" to col.toString(), "slot" to "1"),
                    ),
                )
                continue
            }

            // 计算纵向步进：扑克牌左上角点数 + 右上角花色在牌顶 25% 区域，明牌步进 0.038 即可完整露出角标；列过长时自动等比压缩。
            val downCount = pile.dropLast(1).count { !it.faceUp }
            val upCount = (pile.size - 1 - downCount).coerceAtLeast(0)
            val idealDown = 0.016f
            val idealUp = 0.038f
            val idealSpan = downCount * idealDown + upCount * idealUp
            val maxSpan = (maxBottomY - topY).coerceAtLeast(0.1f)
            val scale = if (idealSpan > maxSpan && idealSpan > 0f) maxSpan / idealSpan else 1f
            val downStep = idealDown * scale
            val upStep = idealUp * scale

            var y = topY
            pile.forEachIndexed { idx, card ->
                val isSelected = board.selectedCol == col && board.selectedIdx >= 0 && idx >= board.selectedIdx
                val movable = card.faceUp && isValidDescendingRun(pile, idx)
                items.add(
                    PluginMotionItem(
                        id = "c${card.id}",
                        row = idx,
                        col = col,
                        x = x,
                        y = y.coerceIn(0.068f, 0.932f),
                        widthFraction = cardW,
                        heightFraction = cardH,
                        shape = PluginMotionShape.CARD,
                        label = if (card.faceUp) "♠${rankLabel(card.rank)}" else "·",
                        artAsset = if (card.faceUp) "art/card_s_${card.rank}.png" else CARD_BACK_ASSET,
                        tone = when {
                            isSelected -> PluginMotionTone.PRIMARY
                            !card.faceUp -> PluginMotionTone.MUTED
                            movable -> PluginMotionTone.NEUTRAL
                            else -> PluginMotionTone.SECONDARY
                        },
                        level = if (isSelected) 12 else 0,
                        zIndex = idx + 1 + if (isSelected) 30 else 0,
                        merged = isSelected && idx == board.selectedIdx,
                        interactive = !state.finished,
                        draggable = !state.finished && movable,
                        dragGroupId = if (movable) "col-$col" else null,
                        params = mapOf("col" to col.toString(), "idx" to idx.toString()),
                    ),
                )
                y += if (card.faceUp) upStep else downStep
            }
        }

        val dealsLeft = board.stock.size / SPIDER_COLS
        val subtitle = when {
            board.outcome == 0 -> "蜘蛛纸牌 · 全部 8 组收齐，恭喜通关！"
            board.selectedCol in 0 until SPIDER_COLS -> "已选中第 ${board.selectedCol + 1} 列，请点目标列落牌"
            else -> "单花色 ♠ · 已完成 ${board.completedRuns}/$SPIDER_RUNS_TOTAL 组 · 剩余发牌 $dealsLeft 轮"
        }
        return PluginMotionBoardData(
            layout = PluginMotionLayout.NORMALIZED,
            rows = 1,
            cols = SPIDER_COLS,
            items = items,
            subtitle = subtitle,
            revision = board.revision,
            defaultMotion = PluginMotionStyle.SPRING,
            defaultDurationMs = 180,
            backgroundAsset = BOARD_ASSET,
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeSpiderBoard(state.boardJson) ?: SpiderBoardState()
        val dealsLeft = board.stock.size / SPIDER_COLS
        return listOf(
            PluginMetric(
                label = "已完成",
                value = "${board.completedRuns} / $SPIDER_RUNS_TOTAL",
                tone = if (board.outcome == 0) PluginDataTone.POSITIVE else PluginDataTone.NEUTRAL,
            ),
            PluginMetric(label = "剩余发牌", value = "$dealsLeft 轮"),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeSpiderBoard(state.boardJson) ?: SpiderBoardState()
        val result = state.result ?: if (board.outcome == 0) HistoryResult.WIN else HistoryResult.FINISHED
        val note = if (board.outcome == 0) {
            "收齐全部 8 组"
        } else {
            "已完成 ${board.completedRuns}/$SPIDER_RUNS_TOTAL 组"
        }
        return HistoryDraft(
            gameId = definition.id,
            mode = GameMode.SINGLE,
            category = definition.category,
            result = result,
            score = state.score,
            maxTile = board.completedRuns,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt().coerceAtLeast(0),
            note = note,
            boardSize = SPIDER_COLS,
            statsKey = SPIDER_STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> =
        boardStatsFor(records, definition.id, statsKey.ifBlank { SPIDER_STATS_KEY })

    // ---------------------------------------------------------------------
    // 交互：选牌 / 移牌 / 发牌 / 撤销
    // ---------------------------------------------------------------------

    private fun tap(state: GameStateEnvelope, params: Map<String, String>, nowMillis: Long): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false, message = "对局已结束")
        val col = params["col"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        if (col !in 0 until SPIDER_COLS) return GameStepResult(state, changed = false)
        val board = decodeSpiderBoard(state.boardJson) ?: return GameStepResult(state, changed = false)
        val isSlot = params["slot"] == "1"
        val idx = params["idx"]?.toIntOrNull() ?: -1

        val selCol = board.selectedCol
        val selIdx = board.selectedIdx

        // 未选中任何牌：尝试选中当前点击的连续明牌段
        if (selCol !in 0 until SPIDER_COLS || selIdx < 0) {
            if (isSlot) return GameStepResult(state, changed = false, message = "请先点击要移动的明牌")
            val pile = board.columns[col]
            if (idx !in pile.indices || !pile[idx].faceUp) {
                return GameStepResult(state, changed = false, message = "暗牌不可直接移动")
            }
            if (!isValidDescendingRun(pile, idx)) {
                return GameStepResult(state, changed = false, message = "只能移动连续递减的明牌")
            }
            val nextBoard = board.copy(selectedCol = col, selectedIdx = idx, revision = board.revision + 1)
            return GameStepResult(state.copy(boardJson = playFunJson.encodeToString(nextBoard)), changed = true)
        }

        // 点击同一位置：取消选中；点击同列其他合法起点：切换选中起点
        if (col == selCol) {
            val pile = board.columns[col]
            val nextBoard = if (idx != selIdx && idx in pile.indices && pile[idx].faceUp && isValidDescendingRun(pile, idx)) {
                board.copy(selectedCol = col, selectedIdx = idx, revision = board.revision + 1)
            } else {
                board.copy(selectedCol = -1, selectedIdx = -1, revision = board.revision + 1)
            }
            return GameStepResult(state.copy(boardJson = playFunJson.encodeToString(nextBoard)), changed = true)
        }

        // 尝试移动到目标列 col
        val sourcePile = board.columns[selCol]
        if (selIdx !in sourcePile.indices || !isValidDescendingRun(sourcePile, selIdx)) {
            val cleared = board.copy(selectedCol = -1, selectedIdx = -1, revision = board.revision + 1)
            return GameStepResult(state.copy(boardJson = playFunJson.encodeToString(cleared)), changed = true)
        }
        val moving = sourcePile.subList(selIdx, sourcePile.size)
        val targetPile = board.columns[col]
        val canDrop = targetPile.isEmpty() || targetPile.last().rank == moving.first().rank + 1
        if (!canDrop) {
            // 若点击的目标牌本身是合法可移动段，顺手切换选中它，减少多余点击。
            if (!isSlot && idx in targetPile.indices && targetPile[idx].faceUp && isValidDescendingRun(targetPile, idx)) {
                val switched = board.copy(selectedCol = col, selectedIdx = idx, revision = board.revision + 1)
                return GameStepResult(state.copy(boardJson = playFunJson.encodeToString(switched)), changed = true)
            }
            return GameStepResult(state, changed = false, message = "只能放到空列或大一点的牌上")
        }

        return moveRun(state, board, selCol, selIdx, col, nowMillis)
    }

    /** 拖拽落牌：把 sourceCol[idx..] 整叠落到 targetCol。 */
    private fun drop(state: GameStateEnvelope, params: Map<String, String>, nowMillis: Long): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false, message = "对局已结束")
        val sourceCol = params["col"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        val targetCol = params["targetCol"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        val idx = (params["idx"] ?: params["row"])?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        if (sourceCol !in 0 until SPIDER_COLS || targetCol !in 0 until SPIDER_COLS) {
            return GameStepResult(state, changed = false)
        }
        val board = decodeSpiderBoard(state.boardJson) ?: return GameStepResult(state, changed = false)
        if (sourceCol == targetCol) {
            if (board.selectedCol >= 0) {
                val cleared = board.copy(selectedCol = -1, selectedIdx = -1, revision = board.revision + 1)
                return GameStepResult(state.copy(boardJson = playFunJson.encodeToString(cleared)), changed = true)
            }
            return GameStepResult(state, changed = false)
        }
        val sourcePile = board.columns[sourceCol]
        if (idx !in sourcePile.indices || !sourcePile[idx].faceUp || !isValidDescendingRun(sourcePile, idx)) {
            return GameStepResult(state, changed = false, message = "只能拖动连续递减的明牌")
        }
        val moving = sourcePile.subList(idx, sourcePile.size)
        val targetPile = board.columns[targetCol]
        val canDrop = targetPile.isEmpty() || targetPile.last().rank == moving.first().rank + 1
        if (!canDrop) {
            return GameStepResult(state, changed = false, message = "只能放到空列或大一点的牌上")
        }
        return moveRun(state, board, sourceCol, idx, targetCol, nowMillis)
    }

    private fun moveRun(
        state: GameStateEnvelope,
        board: SpiderBoardState,
        sourceCol: Int,
        sourceIdx: Int,
        targetCol: Int,
        nowMillis: Long,
    ): GameStepResult {
        val moving = board.columns[sourceCol].subList(sourceIdx, board.columns[sourceCol].size)
        val snapshot = UndoSnapshot(
            boardJson = state.boardJson,
            score = state.score,
            maxTile = state.maxTile,
            steps = state.steps,
        )
        val newColumns = board.columns.map { it.toMutableList() }.toMutableList()
        val remainingSource = newColumns[sourceCol].subList(0, sourceIdx).toMutableList()
        if (remainingSource.isNotEmpty() && !remainingSource.last().faceUp) {
            remainingSource[remainingSource.lastIndex] = remainingSource.last().copy(faceUp = true)
        }
        newColumns[sourceCol] = remainingSource
        newColumns[targetCol].addAll(moving)

        var runs = board.completedRuns
        var gained = -1 // 每移动一步 -1 分，收齐一组 +100 分
        while (collectCompletedRun(newColumns[targetCol])) {
            runs += 1
            gained += 100
        }
        val won = runs >= SPIDER_RUNS_TOTAL
        val nextBoard = board.copy(
            columns = newColumns,
            completedRuns = runs,
            selectedCol = -1,
            selectedIdx = -1,
            outcome = if (won) 0 else -1,
            revision = board.revision + 1,
        )
        val nextState = state.copy(
            finished = won,
            result = if (won) HistoryResult.WIN else null,
            score = (state.score + gained).coerceAtLeast(0),
            maxTile = runs,
            steps = state.steps + 1,
            elapsedMs = accumulateElapsedMs(state, nowMillis),
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(nextBoard),
            undoJson = playFunJson.encodeToString(snapshot),
        )
        val msg = when {
            won -> "恭喜！全部 8 组蜘蛛纸牌已收齐！"
            runs > board.completedRuns -> "收齐一组 K→A！（$runs / $SPIDER_RUNS_TOTAL）"
            else -> null
        }
        return GameStepResult(nextState, changed = true, message = msg)
    }

    private fun deal(state: GameStateEnvelope, nowMillis: Long): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false, message = "对局已结束")
        val board = decodeSpiderBoard(state.boardJson) ?: return GameStepResult(state, changed = false)
        if (board.stock.size < SPIDER_COLS) {
            return GameStepResult(state, changed = false, message = "发牌堆已发完")
        }
        if (board.columns.any { it.isEmpty() }) {
            return GameStepResult(state, changed = false, message = "有空列时不能发牌，请先移牌补空列")
        }
        val snapshot = UndoSnapshot(
            boardJson = state.boardJson,
            score = state.score,
            maxTile = state.maxTile,
            steps = state.steps,
        )
        val newColumns = board.columns.map { it.toMutableList() }.toMutableList()
        val dealt = board.stock.take(SPIDER_COLS)
        val restStock = board.stock.drop(SPIDER_COLS)
        var runs = board.completedRuns
        var bonus = 0
        for (col in 0 until SPIDER_COLS) {
            newColumns[col].add(dealt[col].copy(faceUp = true))
            while (collectCompletedRun(newColumns[col])) {
                runs += 1
                bonus += 100
            }
        }
        val won = runs >= SPIDER_RUNS_TOTAL
        val nextBoard = board.copy(
            columns = newColumns,
            stock = restStock,
            completedRuns = runs,
            selectedCol = -1,
            selectedIdx = -1,
            outcome = if (won) 0 else -1,
            revision = board.revision + 1,
        )
        val nextState = state.copy(
            finished = won,
            result = if (won) HistoryResult.WIN else null,
            score = (state.score + bonus).coerceAtLeast(0),
            maxTile = runs,
            steps = state.steps + 1,
            elapsedMs = accumulateElapsedMs(state, nowMillis),
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(nextBoard),
            undoJson = playFunJson.encodeToString(snapshot),
        )
        val dealsLeft = restStock.size / SPIDER_COLS
        val msg = if (won) "恭喜！全部 8 组蜘蛛纸牌已收齐！" else "已发一轮新牌（剩余 $dealsLeft 轮）"
        return GameStepResult(nextState, changed = true, message = msg)
    }

    private fun undo(state: GameStateEnvelope, nowMillis: Long): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false, message = "对局已结束，无法撤销")
        val raw = state.undoJson ?: return GameStepResult(state, changed = false, message = "没有可撤销的操作")
        val snapshot = runCatching { playFunJson.decodeFromString<UndoSnapshot>(raw) }.getOrNull()
            ?: return GameStepResult(state, changed = false, message = "撤销记录已失效")
        val current = decodeSpiderBoard(state.boardJson) ?: SpiderBoardState()
        val restored = decodeSpiderBoard(snapshot.boardJson)
            ?: return GameStepResult(state, changed = false, message = "撤销记录已失效")
        val nextBoard = restored.copy(
            selectedCol = -1,
            selectedIdx = -1,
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
            boardJson = playFunJson.encodeToString(nextBoard),
            undoJson = null,
        )
        return GameStepResult(next, changed = true, message = "已撤销上一步")
    }

    private fun isValidDescendingRun(pile: List<SpiderCard>, startIdx: Int): Boolean {
        if (startIdx !in pile.indices) return false
        if (!pile[startIdx].faceUp) return false
        for (i in startIdx until pile.lastIndex) {
            if (!pile[i + 1].faceUp) return false
            if (pile[i].rank != pile[i + 1].rank + 1) return false
        }
        return true
    }

    /** 检查列底是否凑齐 13 张明牌 K→A；若是则移除并翻开露出的暗牌。 */
    private fun collectCompletedRun(pile: MutableList<SpiderCard>): Boolean {
        if (pile.size < 13) return false
        val start = pile.size - 13
        for (offset in 0 until 13) {
            val card = pile[start + offset]
            if (!card.faceUp || card.rank != 13 - offset) return false
        }
        repeat(13) { pile.removeAt(pile.lastIndex) }
        if (pile.isNotEmpty() && !pile.last().faceUp) {
            pile[pile.lastIndex] = pile.last().copy(faceUp = true)
        }
        return true
    }

    private fun rankLabel(rank: Int): String = when (rank) {
        1 -> "A"
        11 -> "J"
        12 -> "Q"
        13 -> "K"
        else -> rank.toString()
    }

    internal fun decodeBoard(state: GameStateEnvelope): SpiderBoardState? =
        decodeSpiderBoard(state.boardJson)

    companion object {
        const val STATS_KEY = SPIDER_STATS_KEY
        const val ACTION_DEAL = "deal"
        const val ACTION_DROP = "drop"
        const val BOARD_ASSET = "art/board_spider.png"
        const val CARD_BACK_ASSET = "art/card_back.png"
    }
}

internal fun decodeSpiderBoard(raw: String): SpiderBoardState? {
    if (raw.isBlank()) return null
    val decoded = runCatching { playFunJson.decodeFromString<SpiderBoardState>(raw) }.getOrNull()
        ?: return null
    if (decoded.columns.size != SPIDER_COLS) return null
    return decoded.copy(
        completedRuns = decoded.completedRuns.coerceIn(0, SPIDER_RUNS_TOTAL),
        selectedCol = decoded.selectedCol.coerceIn(-1, SPIDER_COLS - 1),
        outcome = decoded.outcome.coerceIn(-1, 0),
        revision = decoded.revision.coerceAtLeast(0),
    )
}
