package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 拼布对决（Patchwork 风格双人策略拼图）核心引擎。
 *
 * 规则：
 * - 双方各持 7×7 拼布毯（49 格）与 5 枚初始纽扣，共享一条 0..36 的时间轨（每 6 格设一个「纽扣结算点」）。
 * - 永远由时间轨上**落后的玩家**行动（落后较多时可连续行动多回合）；同格时由先到达者行动。
 * - 每回合二选一：
 *   1. 「前进领扣（adv）」：前进到对手前方 1 格（或终点 36），每走 1 格得 1 枚纽扣，跨过结算点额外结算毯面纽扣收入。
 *   2. 「选购布片（buy）」：从游标前方 3 块布片中任选 1 块支付纽扣，旋转/翻转后严丝合缝铺入己方 7×7 拼布毯，并按布片耗时推进时间轨。
 * - 双方均抵达时间轨终点 36 结算：最终得分 = 剩余纽扣 - 2 × 空位格数（拼满 ≥ 38 格额外奖励 +5 分）。
 */
class PatchworkEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    data class PatchDef(
        val id: Int,
        val code: Char,
        val cost: Int,
        val time: Int,
        val income: Int,
        val cells: List<Pair<Int, Int>>,
    )

    @Serializable
    data class Board(
        /** 剩余市场布片 id 环形列表 */
        val market: List<Int> = emptyList(),
        val marker: Int = 0,
        /** 7×7 拼布毯：'.' 空，'A'..'X' 布片代号 */
        val g0: String = EMPTY_QUILT,
        val g1: String = EMPTY_QUILT,
        val p0Pos: Int = 0,
        val p1Pos: Int = 0,
        val p0Btn: Int = INITIAL_BUTTONS,
        val p1Btn: Int = INITIAL_BUTTONS,
        val p0Inc: Int = 0,
        val p1Inc: Int = 0,
        val turn: Int = 0,
        /** -1 未结束 / 0 先手胜 / 1 后手胜 / 2 和棋 */
        val outcome: Int = -1,
        val revision: Int = 0,
        val lastToken: String = "",
        val lastEvent: String = "选择布片铺入拼布毯，或前进领取纽扣",
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = QUILT_SIZE

    override fun boardLabel(boardSize: Int): String = "${QUILT_SIZE}×${QUILT_SIZE}"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val rng = Random(seed)
        val shuffled = PATCHES.map { it.id }.shuffled(rng)
        val board = Board(market = shuffled, marker = 0, turn = 0)
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = QUILT_SIZE,
            localSide = localSide,
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(board),
        )
    }

    override fun handleAction(
        state: GameStateEnvelope,
        action: String,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        if (action == PLAYFUN_ACTION_UNDO) return handleUndo(state, nowMillis)
        if (action == PLAYFUN_ACTION_TAP) return handlePlay(state, params, nowMillis)
        return GameStepResult(state, changed = false)
    }

    private fun handleUndo(state: GameStateEnvelope, nowMillis: Long): GameStepResult {
        if (state.mode == GameMode.LAN_2P) {
            return GameStepResult(state, changed = false, message = "双人热点模式不支持悔棋")
        }
        val prevJson = state.undoJson ?: return GameStepResult(state, changed = false, message = "没有可撤销的步骤")
        val prev = runCatching { playFunJson.decodeFromString<Board>(prevJson) }.getOrNull()
            ?: return GameStepResult(state, changed = false)
        return GameStepResult(
            state = state.copy(
                finished = prev.outcome >= 0,
                result = outcomeResult(prev.outcome, state.localSide),
                steps = (state.steps - 1).coerceAtLeast(0),
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(prev.copy(revision = prev.revision + 1)),
                undoJson = null,
            ),
            changed = true,
        )
    }

    private fun handlePlay(
        state: GameStateEnvelope,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        if (board.outcome >= 0) return GameStepResult(state, changed = false)
        if (state.mode == GameMode.SINGLE && board.turn != 0) return GameStepResult(state, changed = false)
        if (state.mode == GameMode.LAN_2P && board.turn != state.localSide) {
            return GameStepResult(state, changed = false, message = "请等待对手行动")
        }

        val kind = params["kind"].orEmpty()
        val token = when (kind) {
            "adv" -> "adv"
            "buy" -> {
                val slot = params["slot"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
                val rot = params["rot"]?.toIntOrNull()?.mod(4) ?: 0
                val flip = if (params["flip"] == "1" || params["flip"] == "true") 1 else 0
                val r = params["row"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
                val c = params["col"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
                "buy:$slot,$rot,$flip,$r,$c"
            }
            else -> return GameStepResult(state, changed = false)
        }

        val undoSnapshot = playFunJson.encodeToString(board)
        var next = applyToken(board, token)
            ?: return GameStepResult(
                state,
                changed = false,
                message = if (kind == "buy") "纽扣不足或此处放不下该布片" else "无法前进",
            )
        var nextSteps = state.steps + 1

        // 单人模式：AI 可能因为时间轨落后连续行动多步
        if (state.mode == GameMode.SINGLE) {
            var guard = 0
            while (next.outcome < 0 && next.turn == 1 && guard++ < 10) {
                val aiToken = chooseAiMove(next)
                next = applyToken(next, aiToken) ?: break
                nextSteps += 1
            }
        }

        val finished = next.outcome >= 0
        val result = outcomeResult(next.outcome, state.localSide)
        val s0 = computeScore(next.g0, next.p0Btn)
        val s1 = computeScore(next.g1, next.p1Btn)
        return GameStepResult(
            state = state.copy(
                finished = finished,
                result = result,
                score = if (state.localSide == 0) s0 else s1,
                steps = nextSteps,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(next),
                undoJson = if (state.mode == GameMode.LAN_2P) null else undoSnapshot,
            ),
            changed = true,
            message = when {
                finished && next.outcome == 2 -> "平局（$s0 : $s1）"
                finished && state.mode == GameMode.LOCAL_2P ->
                    if (next.outcome == 0) "暖陶方获胜（$s0 : $s1）" else "靛蓝方获胜（$s1 : $s0）"
                finished && result == HistoryResult.WIN -> "拼布大师获胜！（$s0 : $s1）"
                finished && result == HistoryResult.LOSE -> "对手得分更高（$s0 : $s1）"
                else -> null
            },
        )
    }

    override fun lastMoveToken(state: GameStateEnvelope): String? =
        decodeBoard(state).lastToken.takeIf { it.isNotBlank() }

    override fun applyRemoteMove(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        if (board.turn == state.localSide) return GameStepResult(state, changed = false)
        val next = applyToken(board, token) ?: return GameStepResult(state, changed = false)
        val finished = next.outcome >= 0
        val result = outcomeResult(next.outcome, state.localSide)
        val s0 = computeScore(next.g0, next.p0Btn)
        val s1 = computeScore(next.g1, next.p1Btn)
        return GameStepResult(
            state = state.copy(
                finished = finished,
                result = result,
                score = if (state.localSide == 0) s0 else s1,
                steps = state.steps + 1,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(next),
            ),
            changed = true,
        )
    }

    fun applyToken(board: Board, token: String): Board? {
        if (board.outcome >= 0) return null
        val actor = board.turn
        val actorName = if (actor == 0) "暖陶方" else "靛蓝方"

        if (token == "adv") {
            val myPos = if (actor == 0) board.p0Pos else board.p1Pos
            val opPos = if (actor == 0) board.p1Pos else board.p0Pos
            val newPos = (opPos + 1).coerceAtMost(TRACK_END).coerceAtLeast((myPos + 1).coerceAtMost(TRACK_END))
            val stepsMoved = (newPos - myPos).coerceAtLeast(0)
            val myInc = if (actor == 0) board.p0Inc else board.p1Inc
            val crossed = countCheckpointsCrossed(myPos, newPos)
            val gained = stepsMoved + crossed * myInc
            val next = if (actor == 0) {
                board.copy(p0Pos = newPos, p0Btn = board.p0Btn + gained)
            } else {
                board.copy(p1Pos = newPos, p1Btn = board.p1Btn + gained)
            }
            return finalizeTurn(next, actor, token, "$actorName 前进 $stepsMoved 格，获得 $gained 枚纽扣")
        }

        if (token.startsWith("buy:")) {
            val parts = token.removePrefix("buy:").split(",")
            if (parts.size != 5) return null
            val slot = parts[0].toIntOrNull() ?: return null
            val rot = parts[1].toIntOrNull()?.mod(4) ?: return null
            val flip = parts[2] == "1"
            val r = parts[3].toIntOrNull() ?: return null
            val c = parts[4].toIntOrNull() ?: return null

            if (slot !in 0..2 || slot >= board.market.size) return null
            val idx = (board.marker + slot) % board.market.size
            val patchId = board.market[idx]
            val patch = PATCH_MAP[patchId] ?: return null
            val myBtn = if (actor == 0) board.p0Btn else board.p1Btn
            if (myBtn < patch.cost) return null

            val myGrid = if (actor == 0) board.g0 else board.g1
            val transformed = transformCells(patch.cells, rot, flip)
            if (!canPlace(myGrid, transformed, r, c)) return null

            val chars = myGrid.toCharArray()
            for ((dr, dc) in transformed) {
                chars[(r + dr) * QUILT_SIZE + (c + dc)] = patch.code
            }
            val newGrid = String(chars)
            val newMarket = board.market.toMutableList().apply { removeAt(idx) }
            val newMarker = if (newMarket.isEmpty()) 0 else idx % newMarket.size

            val myPos = if (actor == 0) board.p0Pos else board.p1Pos
            val newPos = (myPos + patch.time).coerceAtMost(TRACK_END)
            val newInc = (if (actor == 0) board.p0Inc else board.p1Inc) + patch.income
            val crossed = countCheckpointsCrossed(myPos, newPos)
            val newBtn = myBtn - patch.cost + crossed * newInc

            val next = if (actor == 0) {
                board.copy(
                    market = newMarket,
                    marker = newMarker,
                    g0 = newGrid,
                    p0Pos = newPos,
                    p0Btn = newBtn,
                    p0Inc = newInc,
                )
            } else {
                board.copy(
                    market = newMarket,
                    marker = newMarker,
                    g1 = newGrid,
                    p1Pos = newPos,
                    p1Btn = newBtn,
                    p1Inc = newInc,
                )
            }
            return finalizeTurn(
                next,
                actor,
                token,
                "$actorName 购入布片（-${patch.cost}扣 / +${patch.time}时）",
            )
        }
        return null
    }

    private fun finalizeTurn(next: Board, actor: Int, token: String, event: String): Board {
        val bothDone = next.p0Pos >= TRACK_END && next.p1Pos >= TRACK_END
        val outcome = if (bothDone) {
            val s0 = computeScore(next.g0, next.p0Btn)
            val s1 = computeScore(next.g1, next.p1Btn)
            when {
                s0 > s1 -> 0
                s1 > s0 -> 1
                else -> 2
            }
        } else {
            -1
        }
        val nextTurn = when {
            bothDone -> actor
            next.p0Pos < next.p1Pos -> 0
            next.p1Pos < next.p0Pos -> 1
            else -> 1 - actor
        }
        return next.copy(
            turn = nextTurn,
            outcome = outcome,
            revision = next.revision + 1,
            lastToken = token,
            lastEvent = event,
        )
    }

    private fun countCheckpointsCrossed(oldPos: Int, newPos: Int): Int =
        CHECKPOINTS.count { cp -> cp in (oldPos + 1)..newPos }

    fun computeScore(grid: String, buttons: Int): Int {
        val empty = grid.count { it == '.' }
        val filled = QUILT_SIZE * QUILT_SIZE - empty
        val bonus = if (filled >= 38) 5 else 0
        return buttons - empty * 2 + bonus
    }

    fun transformCells(cells: List<Pair<Int, Int>>, rot: Int, flip: Boolean): List<Pair<Int, Int>> {
        var cur = cells.map { (r, c) -> if (flip) r to -c else r to c }
        repeat(rot.mod(4)) {
            cur = cur.map { (r, c) -> c to -r }
        }
        val minR = cur.minOf { it.first }
        val minC = cur.minOf { it.second }
        return cur.map { (r, c) -> (r - minR) to (c - minC) }
    }

    fun canPlace(grid: String, cells: List<Pair<Int, Int>>, baseR: Int, baseC: Int): Boolean {
        for ((dr, dc) in cells) {
            val nr = baseR + dr
            val nc = baseC + dc
            if (nr !in 0 until QUILT_SIZE || nc !in 0 until QUILT_SIZE) return false
            if (grid[nr * QUILT_SIZE + nc] != '.') return false
        }
        return true
    }

    private fun chooseAiMove(board: Board): String {
        val remCheckpoints = CHECKPOINTS.count { it > board.p1Pos }
        var bestToken = "adv"
        val advSteps = ((board.p0Pos + 1).coerceAtMost(TRACK_END) - board.p1Pos).coerceAtLeast(1)
        var bestValue = advSteps.toDouble() + countCheckpointsCrossed(board.p1Pos, (board.p0Pos + 1).coerceAtMost(TRACK_END)) * board.p1Inc

        val avail = minOf(3, board.market.size)
        for (slot in 0 until avail) {
            val patch = PATCH_MAP[board.market[(board.marker + slot) % board.market.size]] ?: continue
            if (patch.cost > board.p1Btn) continue
            // 为该布片寻找最优摆放位置
            var placed: Pair<Int, Int>? = null
            var bestRot = 0
            var bestCompact = Int.MIN_VALUE
            for (rot in 0..3) {
                val shape = transformCells(patch.cells, rot, false)
                for (r in 0 until QUILT_SIZE) {
                    for (c in 0 until QUILT_SIZE) {
                        if (!canPlace(board.g1, shape, r, c)) continue
                        // 紧凑度：紧贴边缘与已有布片得分更高，减少孤立空洞
                        var neighbors = 0
                        for ((dr, dc) in shape) {
                            val nr = r + dr
                            val nc = c + dc
                            if (nr == 0 || nr == QUILT_SIZE - 1) neighbors++
                            if (nc == 0 || nc == QUILT_SIZE - 1) neighbors++
                            if (nr > 0 && board.g1[(nr - 1) * QUILT_SIZE + nc] != '.') neighbors += 2
                            if (nr < QUILT_SIZE - 1 && board.g1[(nr + 1) * QUILT_SIZE + nc] != '.') neighbors += 2
                            if (nc > 0 && board.g1[nr * QUILT_SIZE + nc - 1] != '.') neighbors += 2
                            if (nc < QUILT_SIZE - 1 && board.g1[nr * QUILT_SIZE + nc + 1] != '.') neighbors += 2
                        }
                        if (neighbors > bestCompact) {
                            bestCompact = neighbors
                            placed = r to c
                            bestRot = rot
                        }
                    }
                }
            }
            if (placed != null) {
                val value = patch.cells.size * 2.4 + patch.income * remCheckpoints * 1.15 -
                    patch.cost * 0.95 - patch.time * 0.65 + bestCompact * 0.05
                if (value > bestValue) {
                    bestValue = value
                    bestToken = "buy:$slot,$bestRot,0,${placed.first},${placed.second}"
                }
            }
        }
        return bestToken
    }

    override fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData {
        val board = decodeBoard(state)
        return PluginMotionBoardData(
            rows = QUILT_SIZE,
            cols = QUILT_SIZE,
            revision = board.revision,
            locked = state.finished || (state.mode == GameMode.LAN_2P && board.turn != state.localSide),
            subtitle = board.lastEvent,
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        val s0 = computeScore(board.g0, board.p0Btn)
        val s1 = computeScore(board.g1, board.p1Btn)
        val status = if (state.mode == GameMode.LOCAL_2P) {
            when (board.outcome) {
                0 -> "暖陶胜"
                1 -> "靛蓝胜"
                2 -> "和棋"
                else -> if (board.turn == 0) "暖陶回合" else "靛蓝回合"
            }
        } else {
            boardStatusText(board.turn, state.localSide, state.result)
        }
        val tone = when (state.result) {
            HistoryResult.WIN -> PluginDataTone.POSITIVE
            HistoryResult.LOSE -> PluginDataTone.NEGATIVE
            else -> PluginDataTone.NEUTRAL
        }
        return listOf(
            PluginMetric(label = "状态", value = status, tone = tone),
            PluginMetric(label = "分差", value = "$s0 : $s1"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        val s0 = computeScore(board.g0, board.p0Btn)
        val s1 = computeScore(board.g1, board.p1Btn)
        val canUndo = mode != GameMode.LAN_2P && state.undoJson != null
        val availCount = minOf(3, board.market.size)
        val nextIds = (0 until availCount).map { slot ->
            board.market[(board.marker + slot) % board.market.size]
        }
        return mapOf(
            "pw_meta" to "${board.turn},${state.localSide},${mode.name},${board.outcome}," +
                "${board.revision},${board.p0Pos},${board.p1Pos},${board.p0Btn},${board.p1Btn}," +
                "${board.p0Inc},${board.p1Inc},$s0,$s1,${if (canUndo) 1 else 0}",
            "pw_g0" to board.g0,
            "pw_g1" to board.g1,
            "pw_market" to "${nextIds.joinToString(",")}|${board.market.size}",
            "pw_event" to board.lastEvent,
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val s0 = computeScore(board.g0, board.p0Btn)
        val s1 = computeScore(board.g1, board.p1Btn)
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: HistoryResult.FINISHED,
            score = if (state.localSide == 0) s0 else s1,
            maxTile = if (state.localSide == 0) board.p0Btn else board.p1Btn,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = "暖陶 $s0 分 vs 靛蓝 $s1 分",
            boardSize = QUILT_SIZE,
            statsKey = STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> =
        boardStatsFor(records, definition.id, STATS_KEY)

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    companion object {
        const val QUILT_SIZE = 7
        const val TRACK_END = 36
        const val INITIAL_BUTTONS = 5
        const val STATS_KEY = "patchwork_7x7"
        val CHECKPOINTS = listOf(6, 12, 18, 24, 30, 36)
        val EMPTY_QUILT: String = ".".repeat(QUILT_SIZE * QUILT_SIZE)

        // 24 块精心平衡的手工多格布片（与前端 PATCH_DEFS 一一对应）
        val PATCHES: List<PatchDef> = listOf(
            PatchDef(0, 'A', 1, 1, 0, listOf(0 to 0, 0 to 1)),
            PatchDef(1, 'B', 2, 1, 0, listOf(0 to 0, 0 to 1, 1 to 0)),
            PatchDef(2, 'C', 2, 2, 1, listOf(0 to 0, 0 to 1, 0 to 2)),
            PatchDef(3, 'D', 3, 2, 1, listOf(0 to 0, 0 to 1, 1 to 0, 1 to 1)),
            PatchDef(4, 'E', 2, 2, 0, listOf(0 to 0, 0 to 1, 0 to 2, 1 to 1)),
            PatchDef(5, 'F', 3, 2, 1, listOf(0 to 0, 0 to 1, 1 to 1, 1 to 2)),
            PatchDef(6, 'G', 3, 3, 1, listOf(0 to 0, 1 to 0, 2 to 0, 2 to 1)),
            PatchDef(7, 'H', 4, 2, 1, listOf(0 to 0, 0 to 1, 0 to 2, 0 to 3)),
            PatchDef(8, 'I', 4, 3, 2, listOf(0 to 0, 0 to 1, 1 to 0, 1 to 1, 2 to 0)),
            PatchDef(9, 'J', 5, 3, 2, listOf(0 to 1, 1 to 0, 1 to 1, 1 to 2, 2 to 1)),
            PatchDef(10, 'K', 3, 3, 1, listOf(0 to 0, 0 to 1, 0 to 2, 1 to 0, 1 to 2)),
            PatchDef(11, 'L', 4, 4, 2, listOf(0 to 0, 1 to 0, 1 to 1, 2 to 1, 2 to 2)),
            PatchDef(12, 'M', 5, 4, 2, listOf(0 to 0, 0 to 1, 0 to 2, 1 to 0, 2 to 0)),
            PatchDef(13, 'N', 6, 4, 3, listOf(0 to 0, 0 to 1, 0 to 2, 1 to 0, 1 to 1, 1 to 2)),
            PatchDef(14, 'O', 1, 2, 0, listOf(0 to 0, 0 to 1, 1 to 1)),
            PatchDef(15, 'P', 2, 3, 1, listOf(0 to 0, 0 to 1, 0 to 2, 1 to 2)),
            PatchDef(16, 'Q', 3, 1, 0, listOf(0 to 0, 1 to 0, 1 to 1, 2 to 1)),
            PatchDef(17, 'R', 4, 3, 1, listOf(0 to 0, 0 to 1, 0 to 2, 1 to 1, 2 to 1)),
            PatchDef(18, 'S', 5, 2, 2, listOf(0 to 0, 0 to 1, 1 to 1, 2 to 1, 2 to 2)),
            PatchDef(19, 'T', 2, 1, 0, listOf(0 to 0, 1 to 0)),
            PatchDef(20, 'U', 3, 2, 1, listOf(0 to 0, 0 to 1, 1 to 0, 1 to 1, 1 to 2)),
            PatchDef(21, 'V', 4, 3, 2, listOf(0 to 0, 0 to 1, 0 to 2, 0 to 3, 1 to 1)),
            PatchDef(22, 'W', 6, 3, 3, listOf(0 to 0, 0 to 1, 1 to 0, 1 to 1, 1 to 2, 2 to 1)),
            PatchDef(23, 'X', 2, 2, 1, listOf(0 to 0, 0 to 1, 1 to 1, 2 to 1)),
        )
        val PATCH_MAP: Map<Int, PatchDef> = PATCHES.associateBy { it.id }
    }
}
