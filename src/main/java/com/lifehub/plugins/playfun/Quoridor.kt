package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import com.lifehub.pluginapi.PluginMotionItem
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 步步为营（Quoridor）核心引擎。
 *
 * 规则：
 * - 9×9 棋盘，先手（0 号，象牙白）从底边 (8, 4) 出发目标第 0 行；后手（1 号，墨玉青）从顶边 (0, 4) 出发目标第 8 行。
 * - 每人拥有 10 块长度为 2 格的实木挡板，每回合可选择「移动棋子」或「放置挡板」。
 * - 移动支持正交走 1 格、面对面越过对手直跳、直跳受阻时斜跳绕过。
 * - 放置挡板不可重叠、不可十字交叉，且放置后双方均必须至少保留一条到达目标底线的连通路径（BFS 严格校验）。
 * - 支持单人 AI（BFS 路径差 + 关键挡板封堵）、同屏双人（LOCAL_2P）与局域网双机（LAN_2P）。
 */
class QuoridorEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class Wall(
        val r: Int,
        val c: Int,
        /** "H" 横向（阻断 (r,c)-(r+1,c) 与 (r,c+1)-(r+1,c+1)）或 "V" 纵向（阻断 (r,c)-(r,c+1) 与 (r+1,c)-(r+1,c+1)） */
        val o: String,
    )

    @Serializable
    data class Board(
        val p0Row: Int = 8,
        val p0Col: Int = 4,
        val p1Row: Int = 0,
        val p1Col: Int = 4,
        val p0Walls: Int = INITIAL_WALLS,
        val p1Walls: Int = INITIAL_WALLS,
        val walls: List<Wall> = emptyList(),
        val turn: Int = 0,
        /** -1 未结束 / 0 先手胜 / 1 后手胜 */
        val outcome: Int = -1,
        val revision: Int = 0,
        val lastToken: String = "",
        val lastSummary: String = "",
    )

    @Serializable
    data class WebSnapshot(
        val p0Row: Int,
        val p0Col: Int,
        val p1Row: Int,
        val p1Col: Int,
        val p0Walls: Int,
        val p1Walls: Int,
        val walls: List<Wall>,
        val validMoves: List<List<Int>>,
        val turn: Int,
        val localSide: Int,
        val mode: String,
        val outcome: Int,
        val revision: Int,
        val lastToken: String,
        val lastSummary: String,
        val canUndo: Boolean,
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = BOARD_SIZE

    override fun boardLabel(boardSize: Int): String = "${BOARD_SIZE}×${BOARD_SIZE}"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val board = Board()
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = BOARD_SIZE,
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
        if (action == PLAYFUN_ACTION_TAP) return handleMoveOrWall(state, params, nowMillis)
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

    private fun handleMoveOrWall(
        state: GameStateEnvelope,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        if (board.outcome >= 0) return GameStepResult(state, changed = false)

        // 单人模式只允许玩家（0 号）操作；局域网模式只允许当前执方操作；同屏双人双方均可操作
        if (state.mode == GameMode.SINGLE && board.turn != 0) {
            return GameStepResult(state, changed = false)
        }
        if (state.mode == GameMode.LAN_2P && board.turn != state.localSide) {
            return GameStepResult(state, changed = false, message = "请等待对手行动")
        }

        val kind = params["kind"].orEmpty()
        val token = when (kind) {
            "wall" -> {
                val r = params["row"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
                val c = params["col"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
                val o = params["o"]?.uppercase()?.takeIf { it == "H" || it == "V" }
                    ?: return GameStepResult(state, changed = false)
                "w:$o:$r,$c"
            }
            else -> {
                val r = params["row"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
                val c = params["col"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
                "m:$r,$c"
            }
        }

        val undoSnapshot = playFunJson.encodeToString(board)
        val applied = applyToken(board, token)
            ?: return GameStepResult(
                state,
                changed = false,
                message = if (kind == "wall") "此处无法放板（不可重叠或完全封死通路）" else "只能移动到高亮的可达格子",
            )

        var nextBoard = applied
        var nextSteps = state.steps + 1
        val elapsed = accumulateElapsedMs(state, nowMillis)

        // 单人模式：玩家行动完若未结束，立即执行 AI 回合
        if (state.mode == GameMode.SINGLE && nextBoard.outcome < 0 && nextBoard.turn == 1) {
            val aiToken = chooseAiMove(nextBoard, Random(state.seed xor (nextSteps * 7919L)))
            if (aiToken != null) {
                applyToken(nextBoard, aiToken)?.let { afterAi ->
                    nextBoard = afterAi
                    nextSteps += 1
                }
            }
        }

        val result = outcomeResult(nextBoard.outcome, state.localSide)
        val finished = nextBoard.outcome >= 0
        val nextState = state.copy(
            finished = finished,
            result = result,
            steps = nextSteps,
            elapsedMs = elapsed,
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(nextBoard),
            undoJson = if (state.mode == GameMode.LAN_2P) null else undoSnapshot,
        )
        return GameStepResult(
            state = nextState,
            changed = true,
            message = when {
                finished && state.mode == GameMode.LOCAL_2P ->
                    if (nextBoard.outcome == 0) "象牙白率先抵达底线，获胜！" else "墨玉青率先抵达底线，获胜！"
                finished && result == HistoryResult.WIN -> "恭喜抵达目标底线，获胜！"
                finished && result == HistoryResult.LOSE -> "对手率先抵达底线"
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
        val nextBoard = applyToken(board, token) ?: return GameStepResult(state, changed = false)
        val finished = nextBoard.outcome >= 0
        val result = outcomeResult(nextBoard.outcome, state.localSide)
        return GameStepResult(
            state = state.copy(
                finished = finished,
                result = result,
                steps = state.steps + 1,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(nextBoard),
            ),
            changed = true,
        )
    }

    override fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData {
        val board = decodeBoard(state)
        val subtitle = when {
            board.outcome == 0 -> if (state.mode == GameMode.LOCAL_2P) "象牙白获胜！" else if (state.localSide == 0) "你已抵达底线，胜利！" else "对手抵达底线"
            board.outcome == 1 -> if (state.mode == GameMode.LOCAL_2P) "墨玉青获胜！" else if (state.localSide == 1) "你已抵达底线，胜利！" else "对手抵达底线"
            state.mode == GameMode.LOCAL_2P ->
                if (board.turn == 0) "同屏双人 · 象牙白回合（向上前进）" else "同屏双人 · 墨玉青回合（向下前进）"
            state.mode == GameMode.LAN_2P ->
                if (board.turn == state.localSide) "双人热点 · 轮到你行动" else "双人热点 · 等待对手行动"
            else ->
                if (board.turn == 0) "人机对战 · 轮到你（向上抵达顶行）" else "AI 思考中…"
        }
        val items = listOf(
            PluginMotionItem(id = "p0", row = board.p0Row, col = board.p0Col, label = "白"),
            PluginMotionItem(id = "p1", row = board.p1Row, col = board.p1Col, label = "青"),
        )
        return PluginMotionBoardData(
            rows = BOARD_SIZE,
            cols = BOARD_SIZE,
            revision = board.revision,
            locked = state.finished || (state.mode == GameMode.LAN_2P && board.turn != state.localSide),
            subtitle = subtitle,
            items = items,
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        val status = if (state.mode == GameMode.LOCAL_2P) {
            when (board.outcome) {
                0 -> "白方胜"
                1 -> "青方胜"
                else -> if (board.turn == 0) "白方回合" else "青方回合"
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
            PluginMetric(label = "步数", value = state.steps.toString()),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        val canInteract = !state.finished && (
            mode == GameMode.LOCAL_2P ||
                (mode == GameMode.SINGLE && board.turn == 0) ||
                (mode == GameMode.LAN_2P && board.turn == state.localSide)
            )
        val moves = if (canInteract) validPawnMoves(board, board.turn) else emptySet()
        val canUndo = mode != GameMode.LAN_2P && state.undoJson != null
        return mapOf(
            "qr_meta" to "${board.p0Row},${board.p0Col},${board.p1Row},${board.p1Col}," +
                "${board.p0Walls},${board.p1Walls},${board.turn},${state.localSide}," +
                "${mode.name},${board.outcome},${board.revision},${if (canUndo) 1 else 0}",
            "qr_walls" to board.walls.joinToString(";") { "${it.o}${it.r},${it.c}" },
            "qr_moves" to moves.joinToString(";") { "${it.first},${it.second}" },
            "qr_last" to board.lastToken,
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val note = when {
            state.mode == GameMode.LOCAL_2P && board.outcome == 0 -> "同屏双人 · 象牙白胜（${state.steps} 步）"
            state.mode == GameMode.LOCAL_2P && board.outcome == 1 -> "同屏双人 · 墨玉青胜（${state.steps} 步）"
            board.outcome >= 0 -> "共 ${state.steps} 步 · 余板 ${board.p0Walls}/${board.p1Walls}"
            else -> "提前结束 · ${state.steps} 步"
        }
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: HistoryResult.FINISHED,
            score = state.steps,
            maxTile = 0,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = note,
            boardSize = BOARD_SIZE,
            statsKey = STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> =
        boardStatsFor(records, definition.id, STATS_KEY)

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    // -------------------------------------------------------------------------
    // 核心规则：走子 / 跳子 / 放板 / BFS 连通性校验
    // -------------------------------------------------------------------------

    fun applyToken(board: Board, token: String): Board? {
        if (board.outcome >= 0) return null
        if (token.startsWith("m:")) {
            val parts = token.removePrefix("m:").split(",")
            if (parts.size != 2) return null
            val r = parts[0].toIntOrNull() ?: return null
            val c = parts[1].toIntOrNull() ?: return null
            val legal = validPawnMoves(board, board.turn)
            if ((r to c) !in legal) return null
            val next = if (board.turn == 0) {
                board.copy(p0Row = r, p0Col = c)
            } else {
                board.copy(p1Row = r, p1Col = c)
            }
            val outcome = when {
                next.p0Row == 0 -> 0
                next.p1Row == BOARD_SIZE - 1 -> 1
                else -> -1
            }
            val actor = if (board.turn == 0) "象牙白" else "墨玉青"
            return next.copy(
                turn = 1 - board.turn,
                outcome = outcome,
                revision = board.revision + 1,
                lastToken = token,
                lastSummary = "$actor 移至 (${r + 1}, ${c + 1})",
            )
        }
        if (token.startsWith("w:")) {
            val parts = token.removePrefix("w:").split(":")
            if (parts.size != 2) return null
            val o = parts[0]
            val coords = parts[1].split(",")
            if (coords.size != 2) return null
            val r = coords[0].toIntOrNull() ?: return null
            val c = coords[1].toIntOrNull() ?: return null
            val wall = Wall(r, c, o)
            if (!canPlaceWall(board, board.turn, wall)) return null
            val nextWalls = board.walls + wall
            val actor = if (board.turn == 0) "象牙白" else "墨玉青"
            val dirName = if (o == "H") "横板" else "竖板"
            return board.copy(
                p0Walls = if (board.turn == 0) board.p0Walls - 1 else board.p0Walls,
                p1Walls = if (board.turn == 1) board.p1Walls - 1 else board.p1Walls,
                walls = nextWalls,
                turn = 1 - board.turn,
                revision = board.revision + 1,
                lastToken = token,
                lastSummary = "$actor 置入$dirName",
            )
        }
        return null
    }

    fun isBlockedBetween(walls: List<Wall>, r1: Int, c1: Int, r2: Int, c2: Int): Boolean {
        if (r2 !in 0 until BOARD_SIZE || c2 !in 0 until BOARD_SIZE) return true
        if (abs(r1 - r2) + abs(c1 - c2) != 1) return true
        return if (r1 != r2) {
            // 竖向跨行移动，检查横向墙 H
            val minR = minOf(r1, r2)
            walls.any { it.o == "H" && it.r == minR && (it.c == c1 || it.c == c1 - 1) }
        } else {
            // 横向跨列移动，检查纵向墙 V
            val minC = minOf(c1, c2)
            walls.any { it.o == "V" && it.c == minC && (it.r == r1 || it.r == r1 - 1) }
        }
    }

    fun validPawnMoves(board: Board, side: Int): Set<Pair<Int, Int>> {
        val myR = if (side == 0) board.p0Row else board.p1Row
        val myC = if (side == 0) board.p0Col else board.p1Col
        val opR = if (side == 0) board.p1Row else board.p0Row
        val opC = if (side == 0) board.p1Col else board.p0Col
        val moves = LinkedHashSet<Pair<Int, Int>>()
        val dirs = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
        for ((dr, dc) in dirs) {
            val nr = myR + dr
            val nc = myC + dc
            if (isBlockedBetween(board.walls, myR, myC, nr, nc)) continue
            if (nr == opR && nc == opC) {
                // 面对面：尝试直跳
                val jr = opR + dr
                val jc = opC + dc
                if (!isBlockedBetween(board.walls, opR, opC, jr, jc)) {
                    moves.add(jr to jc)
                } else {
                    // 直跳受阻：允许斜跳绕过对手两侧
                    val sideDirs = if (dr != 0) arrayOf(0 to -1, 0 to 1) else arrayOf(-1 to 0, 1 to 0)
                    for ((sdr, sdc) in sideDirs) {
                        val sr = opR + sdr
                        val sc = opC + sdc
                        if (!isBlockedBetween(board.walls, opR, opC, sr, sc)) {
                            moves.add(sr to sc)
                        }
                    }
                }
            } else {
                moves.add(nr to nc)
            }
        }
        return moves
    }

    fun canPlaceWall(board: Board, side: Int, wall: Wall): Boolean {
        val remaining = if (side == 0) board.p0Walls else board.p1Walls
        if (remaining <= 0) return false
        if (wall.r !in 0 until BOARD_SIZE - 1 || wall.c !in 0 until BOARD_SIZE - 1) return false
        if (wall.o != "H" && wall.o != "V") return false
        // 冲突检测：同中心不可交叉、同向不可部分重叠
        for (w in board.walls) {
            if (w.r == wall.r && w.c == wall.c) return false
            if (w.o == wall.o) {
                if (w.o == "H" && w.r == wall.r && abs(w.c - wall.c) <= 1) return false
                if (w.o == "V" && w.c == wall.c && abs(w.r - wall.r) <= 1) return false
            }
        }
        // BFS 严格保证双方都能到达目标底线
        val trialWalls = board.walls + wall
        return shortestPathDistance(trialWalls, board.p0Row, board.p0Col, 0) >= 0 &&
            shortestPathDistance(trialWalls, board.p1Row, board.p1Col, BOARD_SIZE - 1) >= 0
    }

    fun shortestPathDistance(walls: List<Wall>, startR: Int, startC: Int, goalRow: Int): Int {
        if (startR == goalRow) return 0
        val dist = Array(BOARD_SIZE) { IntArray(BOARD_SIZE) { -1 } }
        val q = ArrayDeque<Int>()
        dist[startR][startC] = 0
        q.add(startR * BOARD_SIZE + startC)
        val dirs = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
        while (q.isNotEmpty()) {
            val cur = q.removeFirst()
            val r = cur / BOARD_SIZE
            val c = cur % BOARD_SIZE
            val d = dist[r][c]
            for ((dr, dc) in dirs) {
                val nr = r + dr
                val nc = c + dc
                if (nr in 0 until BOARD_SIZE && nc in 0 until BOARD_SIZE &&
                    dist[nr][nc] == -1 &&
                    !isBlockedBetween(walls, r, c, nr, nc)
                ) {
                    if (nr == goalRow) return d + 1
                    dist[nr][nc] = d + 1
                    q.add(nr * BOARD_SIZE + nc)
                }
            }
        }
        return -1
    }

    // -------------------------------------------------------------------------
    // AI：BFS 路径优势 + 关键挡板封堵
    // -------------------------------------------------------------------------

    private fun chooseAiMove(board: Board, random: Random): String? {
        val aiMoves = validPawnMoves(board, 1)
        // 1. 若一步即可抵达终点，直接获胜
        aiMoves.firstOrNull { it.first == BOARD_SIZE - 1 }?.let { (r, c) ->
            return "m:$r,$c"
        }

        val curMyDist = shortestPathDistance(board.walls, board.p1Row, board.p1Col, BOARD_SIZE - 1)
        val curOpDist = shortestPathDistance(board.walls, board.p0Row, board.p0Col, 0)

        var bestToken: String? = null
        var bestScore = Int.MIN_VALUE

        // 2. 评估所有合法走子
        for ((r, c) in aiMoves) {
            val nextDist = shortestPathDistance(board.walls, r, c, BOARD_SIZE - 1)
            val score = (curOpDist - nextDist) * 14 + (BOARD_SIZE - 1 - nextDist) * 3 + random.nextInt(3)
            if (score > bestScore) {
                bestScore = score
                bestToken = "m:$r,$c"
            }
        }

        // 3. 若对手距离更近且 AI 有余板，在对手周围评估高质量挡板
        if (board.p1Walls > 0 && (curOpDist <= curMyDist + 1 || curOpDist <= 4)) {
            val candidates = LinkedHashSet<Wall>()
            for (dr in -1..1) {
                for (dc in -1..1) {
                    val wr = (board.p0Row + dr).coerceIn(0, BOARD_SIZE - 2)
                    val wc = (board.p0Col + dc).coerceIn(0, BOARD_SIZE - 2)
                    candidates.add(Wall(wr, wc, "H"))
                    candidates.add(Wall(wr, wc, "V"))
                }
            }
            for (w in candidates) {
                if (!canPlaceWall(board, 1, w)) continue
                val trialWalls = board.walls + w
                val newOpDist = shortestPathDistance(trialWalls, board.p0Row, board.p0Col, 0)
                val newMyDist = shortestPathDistance(trialWalls, board.p1Row, board.p1Col, BOARD_SIZE - 1)
                val opGain = newOpDist - curOpDist
                val myLoss = newMyDist - curMyDist
                if (opGain > myLoss && opGain >= 1) {
                    // 挡板需要消耗有限资源，只有净收益 >= 2 或对手即将获胜时优先放板
                    val wallBonus = if (curOpDist <= 3) 10 else 0
                    val score = (newOpDist - newMyDist) * 14 + (opGain - myLoss) * 8 + wallBonus - 12 + random.nextInt(3)
                    if (score > bestScore) {
                        bestScore = score
                        bestToken = "w:${w.o}:${w.r},${w.c}"
                    }
                }
            }
        }
        return bestToken
    }

    companion object {
        const val BOARD_SIZE = 9
        const val INITIAL_WALLS = 10
        const val STATS_KEY = "quoridor_9x9"
    }
}
