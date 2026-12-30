package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 手绘点格棋（Dots & Boxes）核心引擎。
 *
 * 规则：
 * - 支持 4×4 / 5×5 / 6×6 方格点阵，双方轮流在相邻两点间画一条边。
 * - 每围成一个完整方格（画上第 4 条边）即占领该格并【立即获得额外连走机会】，可连续收割长链！
 * - 全部方格占满时，占格多的一方获胜。
 * - 单人 AI 掌握「优先收满 3 边格 → 优先安全边 → 残局最小链牺牲」经典策略。
 */
class DotsAndBoxesEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class Board(
        val size: Int = DEFAULT_SIZE,
        /** 横边：(size+1) 行 × size 列，'.' 空 / '0' 红 / '1' 蓝 */
        val hEdges: String = ".".repeat((DEFAULT_SIZE + 1) * DEFAULT_SIZE),
        /** 竖边：size 行 × (size+1) 列，'.' 空 / '0' 红 / '1' 蓝 */
        val vEdges: String = ".".repeat(DEFAULT_SIZE * (DEFAULT_SIZE + 1)),
        /** 方格归属：size × size，'.' 未占 / '0' 红 / '1' 蓝 */
        val boxes: String = ".".repeat(DEFAULT_SIZE * DEFAULT_SIZE),
        val turn: Int = 0,
        /** -1 进行中 / 0 红方胜 / 1 蓝方胜 / 2 平局 */
        val outcome: Int = -1,
        val revision: Int = 0,
        val lastEdge: String = "",
        val lastToken: String = "",
        val lastEvent: String = "点击任意相邻两点间的虚线落笔，围成方格可连走！",
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = value.takeIf { it in VALID_SIZES } ?: DEFAULT_SIZE

    override fun boardLabel(boardSize: Int): String = "${sanitizeBoardSize(boardSize)}×${sanitizeBoardSize(boardSize)}"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val size = sanitizeBoardSize(options["boardSize"]?.toIntOrNull() ?: DEFAULT_SIZE)
        val board = emptyBoard(size)
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = size,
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
        if (action == PLAYFUN_ACTION_TAP) return handleEdgePlay(state, params, nowMillis)
        return GameStepResult(state, changed = false)
    }

    private fun handleUndo(state: GameStateEnvelope, nowMillis: Long): GameStepResult {
        if (state.mode == GameMode.LAN_2P) {
            return GameStepResult(state, changed = false, message = "双人热点模式不支持悔笔")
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

    private fun handleEdgePlay(
        state: GameStateEnvelope,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        val board = decodeBoard(state)
        val kind = params["kind"].orEmpty()
        if (kind == "resize") {
            if (state.mode == GameMode.LAN_2P) return GameStepResult(state, changed = false)
            val nextSize = sanitizeBoardSize(params["size"]?.toIntOrNull() ?: DEFAULT_SIZE)
            val fresh = emptyBoard(nextSize).copy(revision = board.revision + 1)
            return GameStepResult(
                state = state.copy(
                    boardSize = nextSize,
                    score = 0,
                    maxTile = 0,
                    steps = 0,
                    finished = false,
                    result = null,
                    lastActiveAt = nowMillis,
                    boardJson = playFunJson.encodeToString(fresh),
                    undoJson = null,
                ),
                changed = true,
            )
        }

        if (state.finished || board.outcome >= 0) return GameStepResult(state, changed = false)
        if (state.mode == GameMode.SINGLE && board.turn != 0) return GameStepResult(state, changed = false)
        if (state.mode == GameMode.LAN_2P && board.turn != state.localSide) {
            return GameStepResult(state, changed = false, message = "请等待对手画线")
        }
        if (kind != "edge") return GameStepResult(state, changed = false)

        val ori = params["ori"].orEmpty().takeIf { it == "h" || it == "v" } ?: return GameStepResult(state, changed = false)
        val r = params["r"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        val c = params["c"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        val token = "edge:$ori,$r,$c"

        val undoSnapshot = playFunJson.encodeToString(board)
        var next = applyToken(board, token) ?: return GameStepResult(state, changed = false)
        var nextSteps = state.steps + 1

        // 单人模式：AI 可能因为连走吃格连续画多条边
        if (state.mode == GameMode.SINGLE) {
            var guard = 0
            while (next.outcome < 0 && next.turn == 1 && guard++ < 80) {
                val aiToken = chooseAiToken(next) ?: break
                next = applyToken(next, aiToken) ?: break
                nextSteps += 1
            }
        }

        return GameStepResult(
            state = state.copy(
                score = next.boxes.count { it == '0' },
                maxTile = next.boxes.count { it == '1' },
                steps = nextSteps,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                finished = next.outcome >= 0,
                result = outcomeResult(next.outcome, state.localSide),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(next),
                undoJson = if (state.mode == GameMode.LAN_2P) null else undoSnapshot,
            ),
            changed = true,
        )
    }

    override fun applyRemoteMove(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        if (board.outcome >= 0) return GameStepResult(state, changed = false)
        val next = applyToken(board, token) ?: return GameStepResult(state, changed = false)
        return GameStepResult(
            state = state.copy(
                score = next.boxes.count { it == '0' },
                maxTile = next.boxes.count { it == '1' },
                steps = state.steps + 1,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                finished = next.outcome >= 0,
                result = outcomeResult(next.outcome, state.localSide),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(next),
                undoJson = null,
            ),
            changed = true,
        )
    }

    override fun lastMoveToken(state: GameStateEnvelope): String = decodeBoard(state).lastToken

    override fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData {
        val board = decodeBoard(state)
        return PluginMotionBoardData(
            rows = board.size,
            cols = board.size,
            revision = board.revision,
            locked = board.outcome >= 0,
            subtitle = board.lastEvent,
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        return listOf(
            PluginMetric(label = "占格", value = "${board.boxes.count { it == '0' }} : ${board.boxes.count { it == '1' }}"),
            PluginMetric(label = "规格", value = "${board.size}×${board.size}"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        return mapOf(
            "dotsState" to playFunJson.encodeToString(board),
            "dotsMode" to mode.name.lowercase(),
            "dotsLocalSide" to state.localSide.toString(),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val p0 = board.boxes.count { it == '0' }
        val p1 = board.boxes.count { it == '1' }
        val note = when (state.mode) {
            GameMode.SINGLE -> "单人 AI · ${board.size}×${board.size} · 占格 $p0:$p1"
            GameMode.LOCAL_2P -> "同屏双人 · ${board.size}×${board.size} · 占格 $p0:$p1"
            GameMode.LAN_2P -> "热点联机 · ${board.size}×${board.size} · 占格 $p0:$p1"
        }
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: outcomeResult(board.outcome, state.localSide) ?: HistoryResult.FINISHED,
            score = p0,
            maxTile = p1,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = note,
            boardSize = board.size,
            statsKey = STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id }
        val wins = scoped.count { it.result == HistoryResult.WIN }
        val losses = scoped.count { it.result == HistoryResult.LOSE }
        return listOf(
            PlayFunStat(BOARD_STAT_WINS, "胜局", wins.toString(), PluginDataTone.POSITIVE),
            PlayFunStat(BOARD_STAT_LOSSES, "负局", losses.toString()),
            PlayFunStat(BOARD_STAT_PLAYS, "总场次", scoped.size.toString()),
        )
    }

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }
            .getOrElse { emptyBoard(sanitizeBoardSize(state.boardSize)) }

    fun applyToken(board: Board, token: String): Board? {
        if (board.outcome >= 0 || !token.startsWith("edge:")) return null
        val parts = token.removePrefix("edge:").split(",")
        if (parts.size != 3) return null
        val ori = parts[0]
        val r = parts[1].toIntOrNull() ?: return null
        val c = parts[2].toIntOrNull() ?: return null
        val n = board.size
        val side = board.turn
        val mark = if (side == 0) '0' else '1'

        val hArr = board.hEdges.toCharArray()
        val vArr = board.vEdges.toCharArray()
        val bArr = board.boxes.toCharArray()

        if (ori == "h") {
            if (r !in 0..n || c !in 0 until n) return null
            val idx = r * n + c
            if (hArr[idx] != '.') return null
            hArr[idx] = mark
        } else if (ori == "v") {
            if (r !in 0 until n || c !in 0..n) return null
            val idx = r * (n + 1) + c
            if (vArr[idx] != '.') return null
            vArr[idx] = mark
        } else {
            return null
        }

        var gained = 0
        for (br in 0 until n) {
            for (bc in 0 until n) {
                if (bArr[br * n + bc] == '.' && countBoxSides(n, hArr, vArr, br, bc) == 4) {
                    bArr[br * n + bc] = mark
                    gained++
                }
            }
        }

        val nextBoxes = String(bArr)
        val p0Count = nextBoxes.count { it == '0' }
        val p1Count = nextBoxes.count { it == '1' }
        val allFilled = p0Count + p1Count == n * n
        val outcome = if (!allFilled) -1 else when {
            p0Count > p1Count -> 0
            p1Count > p0Count -> 1
            else -> 2
        }
        val nextTurn = if (gained > 0 && outcome < 0) side else 1 - side
        val sideName = if (side == 0) "红笔" else "蓝笔"
        val ev = when {
            outcome == 0 -> "收官！红笔以 $p0Count:$p1Count 圈地获胜！"
            outcome == 1 -> "收官！蓝笔以 $p1Count:$p0Count 圈地获胜！"
            outcome == 2 -> "收官！双方 $p0Count:$p1Count 平分秋色！"
            gained > 0 -> "${sideName}圈下 $gained 格！获得连走机会"
            else -> "轮到${if (nextTurn == 0) "红笔" else "蓝笔"}画线"
        }

        return board.copy(
            hEdges = String(hArr),
            vEdges = String(vArr),
            boxes = nextBoxes,
            turn = nextTurn,
            outcome = outcome,
            revision = board.revision + 1,
            lastEdge = "$ori,$r,$c",
            lastToken = token,
            lastEvent = ev,
        )
    }

    // ---- 经典点格棋策略 AI：收满格 → 安全边 → 最小链牺牲 ----
    private fun chooseAiToken(board: Board): String? {
        if (board.outcome >= 0) return null
        val n = board.size
        val hArr = board.hEdges.toCharArray()
        val vArr = board.vEdges.toCharArray()
        val moves = mutableListOf<Triple<String, Int, Int>>()
        for (r in 0..n) for (c in 0 until n) if (hArr[r * n + c] == '.') moves += Triple("h", r, c)
        for (r in 0 until n) for (c in 0..n) if (vArr[r * (n + 1) + c] == '.') moves += Triple("v", r, c)
        if (moves.isEmpty()) return null

        // 1. 优先找能立即围成方格（+2 优先于 +1）的边
        var bestCapture: String? = null
        var maxGain = 0
        val safeMoves = mutableListOf<String>()

        for ((ori, r, c) in moves) {
            val adj = adjacentBoxes(n, ori, r, c)
            val sidesList = adj.map { (br, bc) -> countBoxSides(n, hArr, vArr, br, bc) }
            val gain = sidesList.count { it == 3 }
            val tok = "edge:$ori,$r,$c"
            if (gain > maxGain) {
                maxGain = gain
                bestCapture = tok
            }
            if (gain == 0 && sidesList.none { it == 2 }) {
                safeMoves += tok
            }
        }
        if (bestCapture != null) return bestCapture

        // 2. 存在不送格的安全边：优先选择中间区域安全边
        if (safeMoves.isNotEmpty()) {
            return safeMoves[board.revision % safeMoves.size]
        }

        // 3. 残局链式博弈：模拟对手在每条送分边后能连吃多少格，牺牲最短链！
        var bestSacrifice = "edge:${moves.first().first},${moves.first().second},${moves.first().third}"
        var minOppChain = Int.MAX_VALUE
        for ((ori, r, c) in moves) {
            val tok = "edge:$ori,$r,$c"
            val after = applyToken(board, tok) ?: continue
            val oppChain = estimateForcedChain(after)
            if (oppChain < minOppChain) {
                minOppChain = oppChain
                bestSacrifice = tok
            }
        }
        return bestSacrifice
    }

    private fun estimateForcedChain(board: Board): Int {
        val n = board.size
        val hArr = board.hEdges.toCharArray()
        val vArr = board.vEdges.toCharArray()
        var captured = 0
        var progress = true
        while (progress) {
            progress = false
            for (r in 0 until n) {
                for (c in 0 until n) {
                    if (countBoxSides(n, hArr, vArr, r, c) == 3) {
                        fillMissingSide(n, hArr, vArr, r, c)
                        captured++
                        progress = true
                    }
                }
            }
        }
        return captured
    }

    private fun fillMissingSide(n: Int, h: CharArray, v: CharArray, r: Int, c: Int) {
        if (h[r * n + c] == '.') { h[r * n + c] = 'x'; return }
        if (h[(r + 1) * n + c] == '.') { h[(r + 1) * n + c] = 'x'; return }
        if (v[r * (n + 1) + c] == '.') { v[r * (n + 1) + c] = 'x'; return }
        if (v[r * (n + 1) + c + 1] == '.') { v[r * (n + 1) + c + 1] = 'x'; return }
    }

    private fun adjacentBoxes(n: Int, ori: String, r: Int, c: Int): List<Pair<Int, Int>> = buildList {
        if (ori == "h") {
            if (r > 0) add(r - 1 to c)
            if (r < n) add(r to c)
        } else {
            if (c > 0) add(r to c - 1)
            if (c < n) add(r to c)
        }
    }

    private fun countBoxSides(n: Int, h: CharArray, v: CharArray, r: Int, c: Int): Int {
        var cnt = 0
        if (h[r * n + c] != '.') cnt++
        if (h[(r + 1) * n + c] != '.') cnt++
        if (v[r * (n + 1) + c] != '.') cnt++
        if (v[r * (n + 1) + c + 1] != '.') cnt++
        return cnt
    }

    private fun outcomeResult(outcome: Int, localSide: Int): HistoryResult? = when (outcome) {
        0 -> if (localSide == 0) HistoryResult.WIN else HistoryResult.LOSE
        1 -> if (localSide == 1) HistoryResult.WIN else HistoryResult.LOSE
        2 -> HistoryResult.FINISHED
        else -> null
    }

    companion object {
        const val DEFAULT_SIZE = 4
        val VALID_SIZES = setOf(4, 5, 6)
        const val STATS_KEY = "dotsandboxes"

        fun emptyBoard(size: Int): Board = Board(
            size = size,
            hEdges = ".".repeat((size + 1) * size),
            vEdges = ".".repeat(size * (size + 1)),
            boxes = ".".repeat(size * size),
        )
    }
}
