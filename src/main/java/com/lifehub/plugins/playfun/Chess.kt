package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlin.math.abs
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 《国际象棋（Chess）》核心玩法引擎。
 *
 * 棋盘编码（64 格，row 0 = 第 8 行黑底，row 7 = 第 1 行白底；col 0 = a 列，col 7 = h 列）：
 * - 大写白方（side = 0，先手）：P 兵 / N 马 / B 象 / R 车 / Q 后 / K 王
 * - 小写黑方（side = 1，后手）：p 兵 / n 马 / b 象 / r 车 / q 后 / k 王
 * - `.` 为空格
 *
 * 完整 FIDE 规则：
 * - 王车易位（短易位 K/k、长易位 Q/q：检查易位权、路径空位、王未受将且途经/落点不受攻击）
 * - 吃过路兵（En Passant）
 * - 兵底线升变（支持 Q / R / B / N，默认 Q）
 * - 严格合法走法过滤（不得使己方王暴露于将军之下）
 * - 将死（Checkmate）、逼和（Stalemate）、子力不足和棋（Insufficient Material）、50 回合和棋
 * - 三档可调 Alpha-Beta AI（休闲 / 标准 / 进阶），以及单人 / 同屏双人 / 双人热点联机（仅同步走法 token）
 */
class ChessEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class Board(
        val cells: String = INITIAL_CELLS,
        /** 0 白方（先手）/ 1 黑方（后手） */
        val turn: Int = 0,
        /** 剩余易位权子集："KQkq" */
        val castling: String = "KQkq",
        /** 可吃过路兵目标格索引（0..63），-1 表示无 */
        val epSquare: Int = -1,
        /** 50 回合规则计数（半回合，达到 100 判和） */
        val halfMoveClock: Int = 0,
        /** 回合编号（从 1 开始，黑方走完 +1） */
        val fullMoveNumber: Int = 1,
        /** 单人 AI 难度：0 休闲 / 1 标准 / 2 进阶 */
        val aiLevel: Int = 1,
        /** -1 进行中 / 0 白胜 / 1 黑胜 / 2 和棋 */
        val outcome: Int = -1,
        /** "" | "checkmate" | "stalemate" | "insufficient" | "fifty_move" */
        val endReason: String = "",
        /** 当前执方是否正被将军 */
        val inCheck: Boolean = false,
        val lastFrom: Int = -1,
        val lastTo: Int = -1,
        val lastPromo: String = "",
        val lastToken: String = "",
        val lastSan: String = "",
        /** 白方吃掉的黑子（小写） */
        val capturedByWhite: String = "",
        /** 黑方吃掉的白子（大写） */
        val capturedByBlack: String = "",
        val revision: Int = 0,
        val seed: Long = 1L,
        val rngStep: Int = 0,
        val lastEvent: String = "白方先行：点击棋子查看合法落点，支持易位、过路兵与底线升变",
    )

    data class Move(
        val from: Int,
        val to: Int,
        val promo: Char? = null,
    ) {
        fun toToken(): String = if (promo != null) {
            "$from,$to,${promo.lowercaseChar()}"
        } else {
            "$from,$to"
        }
    }

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = 8

    override fun boardLabel(boardSize: Int): String = "8×8 标准棋盘"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val aiLevel = options["aiLevel"]?.toIntOrNull()?.coerceIn(0, 2) ?: 1
        val board = Board(
            seed = seed,
            aiLevel = aiLevel,
            lastEvent = when (mode) {
                GameMode.SINGLE -> "执白先行：点选棋子走子，可随时在顶栏切换 AI 难度"
                GameMode.LOCAL_2P -> "同屏双人：白方先手、黑方后手，支持翻转棋盘视角"
                GameMode.LAN_2P -> if (localSide == 0) "你执白先手，请走出开局第一步" else "你执黑后手，请等待白方走子"
            },
        )
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = 8,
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
    ): GameStepResult = when (action) {
        PLAYFUN_ACTION_UNDO -> handleUndo(state, nowMillis)
        PLAYFUN_ACTION_TAP -> processTap(state, params, nowMillis)
        else -> GameStepResult(state, changed = false)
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
                score = materialScore(prev.cells, 0),
                maxTile = materialScore(prev.cells, 1),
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

    private fun processTap(
        state: GameStateEnvelope,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        val board = decodeBoard(state)
        when (params["kind"]) {
            "level" -> {
                if (state.mode != GameMode.SINGLE) return GameStepResult(state, changed = false)
                val lv = params["level"]?.toIntOrNull()?.coerceIn(0, 2) ?: return GameStepResult(state, changed = false)
                if (lv == board.aiLevel) return GameStepResult(state, changed = false)
                val label = AI_LEVEL_LABELS[lv]
                val updated = board.copy(
                    aiLevel = lv,
                    revision = board.revision + 1,
                    lastEvent = "AI 难度已切换为「$label」",
                )
                return GameStepResult(
                    state = state.copy(
                        lastActiveAt = nowMillis,
                        boardJson = playFunJson.encodeToString(updated),
                    ),
                    changed = true,
                )
            }
            "move" -> {
                if (state.finished || board.outcome >= 0) return GameStepResult(state, changed = false)
                if (state.mode == GameMode.SINGLE && board.turn != 0) return GameStepResult(state, changed = false)
                if (state.mode == GameMode.LAN_2P && board.turn != state.localSide) {
                    return GameStepResult(state, changed = false, message = "请等待对手走子")
                }
                val from = params["from"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
                val to = params["to"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
                val promoRaw = params["promo"]?.trim()?.lowercase()?.firstOrNull()
                val token = if (promoRaw != null && promoRaw in PROMO_CHARS) {
                    "$from,$to,$promoRaw"
                } else {
                    "$from,$to"
                }
                val undoSnapshot = playFunJson.encodeToString(board)
                var next = applyToken(board, token)
                    ?: return GameStepResult(state, changed = false, message = "该步走法不合法")
                var nextSteps = state.steps + 1

                if (state.mode == GameMode.SINGLE && next.outcome < 0 && next.turn == 1) {
                    val aiMove = chooseAiMove(next)
                    if (aiMove != null) {
                        val afterAi = applyMove(next, aiMove)
                        if (afterAi != null) {
                            next = afterAi
                            nextSteps += 1
                        }
                    }
                }

                return GameStepResult(
                    state = state.copy(
                        score = materialScore(next.cells, 0),
                        maxTile = materialScore(next.cells, 1),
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
            else -> return GameStepResult(state, changed = false)
        }
    }

    override fun applyRemoteMove(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        if (board.outcome >= 0) return GameStepResult(state, changed = false)
        val expectedActor = 1 - state.localSide
        if (board.turn != expectedActor) return GameStepResult(state, changed = false, message = "当前不是对手回合")
        val next = applyToken(board, token) ?: return GameStepResult(state, changed = false, message = "对手走法无效")
        return GameStepResult(
            state = state.copy(
                score = materialScore(next.cells, 0),
                maxTile = materialScore(next.cells, 1),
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
            rows = 8,
            cols = 8,
            revision = board.revision,
            locked = board.outcome >= 0,
            subtitle = board.lastEvent,
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        val wMat = materialScore(board.cells, 0)
        val bMat = materialScore(board.cells, 1)
        val turnStr = when {
            board.outcome == 0 -> "白方胜"
            board.outcome == 1 -> "黑方胜"
            board.outcome == 2 -> "和棋"
            board.turn == 0 -> if (board.inCheck) "白方(被将)" else "白方回合"
            else -> if (board.inCheck) "黑方(被将)" else "黑方回合"
        }
        return listOf(
            PluginMetric(label = "子力", value = "$wMat : $bMat"),
            PluginMetric(label = "回合", value = "第 ${board.fullMoveNumber} 回合 · $turnStr"),
        )
    }

    /**
     * 拆分为紧凑短字段，确保每项严格 ≤ 300 字符（宿主 fieldValues 单项上限 500 字符）。
     */
    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val b = decodeBoard(state)
        val meta = buildString {
            append("{\"t\":").append(b.turn)
            append(",\"c\":\"").append(b.castling)
            append("\",\"ep\":").append(b.epSquare)
            append(",\"hm\":").append(b.halfMoveClock)
            append(",\"fm\":").append(b.fullMoveNumber)
            append(",\"lv\":").append(b.aiLevel)
            append(",\"o\":").append(b.outcome)
            append(",\"er\":\"").append(b.endReason)
            append("\",\"chk\":").append(if (b.inCheck) 1 else 0)
            append(",\"lf\":").append(b.lastFrom)
            append(",\"lt\":").append(b.lastTo)
            append(",\"san\":\"").append(b.lastSan)
            append("\",\"cw\":\"").append(b.capturedByWhite)
            append("\",\"cb\":\"").append(b.capturedByBlack)
            append("\",\"rev\":").append(b.revision)
            append(",\"m\":\"").append(mode.name.lowercase())
            append("\",\"ls\":").append(state.localSide)
            append(",\"u\":").append(if (state.undoJson != null && mode != GameMode.LAN_2P) 1 else 0)
            append("}")
        }
        return mapOf(
            "chessBoard" to b.cells,
            "chessMeta" to meta,
            "chessEvent" to b.lastEvent.take(180),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val b = decodeBoard(state)
        val wMat = materialScore(b.cells, 0)
        val bMat = materialScore(b.cells, 1)
        val modeTag = when (state.mode) {
            GameMode.SINGLE -> "单人 ${AI_LEVEL_LABELS[b.aiLevel.coerceIn(0, 2)]}AI"
            GameMode.LOCAL_2P -> "同屏双人"
            GameMode.LAN_2P -> "热点联机"
        }
        val reasonTag = when (b.endReason) {
            "checkmate" -> "将死"
            "stalemate" -> "逼和"
            "insufficient" -> "子力不足和棋"
            "fifty_move" -> "50 回合和棋"
            else -> "终局"
        }
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: outcomeResult(b.outcome, state.localSide) ?: HistoryResult.FINISHED,
            score = wMat,
            maxTile = b.fullMoveNumber,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = "$modeTag · $reasonTag · 子力 $wMat:$bMat",
            boardSize = 8,
            statsKey = STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id }
        val wins = scoped.count { it.result == HistoryResult.WIN }
        val draws = scoped.count { it.result == HistoryResult.FINISHED }
        return listOf(
            PlayFunStat(BOARD_STAT_WINS, "胜局", wins.toString(), PluginDataTone.POSITIVE),
            PlayFunStat("chess_draws", "和棋", draws.toString()),
            PlayFunStat(BOARD_STAT_PLAYS, "总场次", scoped.size.toString()),
        )
    }

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    // =========================================================================
    // 规则引擎：走法生成、将军判定、易位、过路兵、升变、终局判定
    // =========================================================================

    fun parseToken(token: String): Move? {
        val parts = token.split(',')
        if (parts.size !in 2..3) return null
        val from = parts[0].trim().toIntOrNull() ?: return null
        val to = parts[1].trim().toIntOrNull() ?: return null
        if (from !in 0..63 || to !in 0..63) return null
        val promo = parts.getOrNull(2)?.trim()?.lowercase()?.firstOrNull()
        if (promo != null && promo !in PROMO_CHARS) return null
        return Move(from, to, promo)
    }

    fun applyToken(board: Board, token: String): Board? {
        val parsed = parseToken(token) ?: return null
        val legal = generateLegalMoves(board)
        val matched = legal.firstOrNull { m ->
            m.from == parsed.from && m.to == parsed.to &&
                (m.promo == null && parsed.promo == null ||
                    m.promo != null && (parsed.promo == m.promo || (parsed.promo == null && m.promo == 'q')))
        } ?: return null
        return applyMove(board, matched)
    }

    fun generateLegalMoves(board: Board): List<Move> {
        if (board.outcome >= 0) return emptyList()
        return generateLegalMovesRaw(board.cells.toCharArray(), board.turn, board.castling, board.epSquare)
    }

    fun applyMove(board: Board, move: Move): Board? {
        if (board.outcome >= 0) return null
        val chars = board.cells.toCharArray()
        val side = board.turn
        val piece = chars[move.from]
        if (piece == '.' || sideOf(piece) != side) return null

        val type = piece.uppercaseChar()
        val fromR = move.from / 8
        val fromC = move.from % 8
        val toR = move.to / 8
        val toC = move.to % 8

        var captured: Char = chars[move.to]
        var isEnPassant = false
        var isCastleKing = false
        var isCastleQueen = false

        // 吃过路兵
        if (type == 'P' && move.to == board.epSquare && captured == '.') {
            isEnPassant = true
            val capIdx = fromR * 8 + toC
            captured = chars[capIdx]
            chars[capIdx] = '.'
        }

        // 王车易位
        if (type == 'K' && abs(toC - fromC) == 2) {
            if (toC == 6) {
                isCastleKing = true
                chars[fromR * 8 + 5] = chars[fromR * 8 + 7]
                chars[fromR * 8 + 7] = '.'
            } else if (toC == 2) {
                isCastleQueen = true
                chars[fromR * 8 + 3] = chars[fromR * 8 + 0]
                chars[fromR * 8 + 0] = '.'
            }
        }

        // 移动与升变
        chars[move.from] = '.'
        val placed = if (type == 'P' && (toR == 0 || toR == 7)) {
            val p = (move.promo ?: 'q').lowercaseChar()
            if (side == 0) p.uppercaseChar() else p
        } else {
            piece
        }
        chars[move.to] = placed

        // 安全防线：己方王不可被将军
        if (isKingInCheck(chars, side)) return null

        // 更新过路兵目标格
        val nextEp = if (type == 'P' && abs(toR - fromR) == 2) {
            ((fromR + toR) / 2) * 8 + fromC
        } else {
            -1
        }

        // 更新易位权
        val nextCastling = updateCastling(board.castling, move.from, move.to)

        // 更新半回合计数（动兵或吃子清零）
        val nextHalfMove = if (type == 'P' || captured != '.') 0 else board.halfMoveClock + 1
        val nextFullMove = if (side == 1) board.fullMoveNumber + 1 else board.fullMoveNumber
        val nextTurn = 1 - side

        // 更新被吃子列表（按价值降序）
        val nextCapW = if (side == 0 && captured != '.') {
            sortCaptured(board.capturedByWhite + captured)
        } else board.capturedByWhite
        val nextCapB = if (side == 1 && captured != '.') {
            sortCaptured(board.capturedByBlack + captured)
        } else board.capturedByBlack

        // 检查下一执方的将军与终局状态
        val nextInCheck = isKingInCheck(chars, nextTurn)
        val nextLegal = generateLegalMovesRaw(chars, nextTurn, nextCastling, nextEp)

        var outcome = -1
        var endReason = ""
        if (nextLegal.isEmpty()) {
            if (nextInCheck) {
                outcome = side
                endReason = "checkmate"
            } else {
                outcome = 2
                endReason = "stalemate"
            }
        } else if (isInsufficientMaterial(chars)) {
            outcome = 2
            endReason = "insufficient"
        } else if (nextHalfMove >= 100) {
            outcome = 2
            endReason = "fifty_move"
        }

        val san = buildMoveNotation(piece, move, captured != '.', isCastleKing, isCastleQueen, nextInCheck, outcome == side)
        val sideName = if (side == 0) "白方" else "黑方"
        val oppName = if (side == 0) "黑方" else "白方"
        val event = when {
            endReason == "checkmate" -> "将死！$sideName 走出 $san 赢得本局！"
            endReason == "stalemate" -> "逼和！$oppName 无子可动且未被将军，握手言和"
            endReason == "insufficient" -> "子力不足，双方自动判和"
            endReason == "fifty_move" -> "50 回合无吃子无动兵，按规则判和"
            isCastleKing -> "$sideName 完成王翼短易位（O-O）" + if (nextInCheck) "，将军！" else ""
            isCastleQueen -> "$sideName 完成翼长易位（O-O-O）" + if (nextInCheck) "，将军！" else ""
            isEnPassant -> "$sideName 吃过路兵 $san" + if (nextInCheck) "，将军！" else ""
            move.promo != null -> "$sideName 兵升变为${pieceNameZh(placed)}（$san）" + if (nextInCheck) "，将军！" else ""
            nextInCheck -> "$sideName $san — 将军！"
            captured != '.' -> "$sideName ${pieceNameZh(piece)}吃${pieceNameZh(captured)}（$san）"
            else -> "$sideName ${pieceNameZh(piece)} $san"
        }

        return board.copy(
            cells = String(chars),
            turn = nextTurn,
            castling = nextCastling,
            epSquare = nextEp,
            halfMoveClock = nextHalfMove,
            fullMoveNumber = nextFullMove,
            outcome = outcome,
            endReason = endReason,
            inCheck = nextInCheck,
            lastFrom = move.from,
            lastTo = move.to,
            lastPromo = move.promo?.toString() ?: "",
            lastToken = move.toToken(),
            lastSan = san,
            capturedByWhite = nextCapW,
            capturedByBlack = nextCapB,
            revision = board.revision + 1,
            rngStep = board.rngStep + 1,
            lastEvent = event,
        )
    }

    // =========================================================================
    // Alpha-Beta AI（休闲 / 标准 / 进阶三档可调）
    // =========================================================================

    fun chooseAiMove(board: Board): Move? {
        val legal = generateLegalMoves(board)
        if (legal.isEmpty()) return null
        if (legal.size == 1) return legal.first()

        val rng = Random(board.seed * 1103L + board.rngStep * 131L + board.aiLevel * 17L + 7L)
        val level = board.aiLevel.coerceIn(0, 2)
        val chars = board.cells.toCharArray()
        val side = board.turn

        // 吃子排序（MVV-LVA）提升剪枝速度
        val ordered = orderMoves(chars, legal)

        // 休闲档：1-ply + 轻度静态防送大子 + 较大拟人噪声（适合新手轻松体验）
        if (level == 0) {
            var bestMove = ordered.first()
            var bestScore = Int.MIN_VALUE
            for (m in ordered) {
                val snap = makeRaw(chars, m, side, board.castling, board.epSquare)
                val base = -quiesce(snap.chars, 1 - side, snap.castling, snap.ep, -INF, INF, 2)
                val noise = rng.nextInt(-115, 116)
                val sc = base + noise
                if (sc > bestScore) {
                    bestScore = sc
                    bestMove = m
                }
            }
            return bestMove
        }

        // 标准档（2-ply + 静态吃子 + 安全宽窗拟人噪声）与进阶档（3-ply + 静态吃子 + 零噪声）
        val depth = if (level == 2) 3 else 2
        val qDepth = if (level == 2) 4 else 2
        val noiseAmp = if (level == 2) 0 else 42

        var bestMove = ordered.first()
        var bestScore = Int.MIN_VALUE
        var bestRaw = -INF
        val beta = INF

        for (m in ordered) {
            val snap = makeRaw(chars, m, side, board.castling, board.epSquare)
            // 关键：为避免被剪枝的低界步加上噪声反超最优步，alpha 留出 2*noiseAmp+1 安全宽窗
            val searchAlpha = if (bestRaw <= -INF + 2000) -INF else (bestRaw - noiseAmp * 2 - 1)
            val rawScore = -negamax(snap.chars, 1 - side, snap.castling, snap.ep, depth - 1, -beta, -searchAlpha, qDepth)
            if (rawScore <= searchAlpha) continue
            if (rawScore > bestRaw) {
                bestRaw = rawScore
            }
            val jitter = if (noiseAmp > 0) rng.nextInt(-noiseAmp, noiseAmp + 1) else 0
            val score = rawScore + jitter
            if (score > bestScore) {
                bestScore = score
                bestMove = m
            }
        }
        return bestMove
    }

    private fun negamax(
        chars: CharArray,
        side: Int,
        castling: String,
        ep: Int,
        depth: Int,
        alphaInit: Int,
        beta: Int,
        qDepth: Int,
    ): Int {
        val legal = generateLegalMovesRaw(chars, side, castling, ep)
        if (legal.isEmpty()) {
            return if (isKingInCheck(chars, side)) -MATE_SCORE - depth * 10 else 0
        }
        if (depth <= 0) {
            return quiesce(chars, side, castling, ep, alphaInit, beta, qDepth)
        }
        var alpha = alphaInit
        val ordered = orderMoves(chars, legal)
        for (m in ordered) {
            val snap = makeRaw(chars, m, side, castling, ep)
            val score = -negamax(snap.chars, 1 - side, snap.castling, snap.ep, depth - 1, -beta, -alpha, qDepth)
            if (score >= beta) return beta
            if (score > alpha) alpha = score
        }
        return alpha
    }

    /** 静态搜索：仅延伸吃子与升变着法，消除地平线送子效应。 */
    private fun quiesce(
        chars: CharArray,
        side: Int,
        castling: String,
        ep: Int,
        alphaInit: Int,
        beta: Int,
        qDepth: Int,
    ): Int {
        val standPat = evaluateRaw(chars, side)
        if (qDepth <= 0) return standPat
        var alpha = alphaInit
        if (standPat >= beta) return beta
        if (standPat > alpha) alpha = standPat

        val captures = generateLegalMovesRaw(chars, side, castling, ep)
            .filter { chars[it.to] != '.' || it.promo != null }
        if (captures.isEmpty()) return alpha
        val ordered = orderMoves(chars, captures)
        for (m in ordered) {
            val snap = makeRaw(chars, m, side, castling, ep)
            val score = -quiesce(snap.chars, 1 - side, snap.castling, snap.ep, -beta, -alpha, qDepth - 1)
            if (score >= beta) return beta
            if (score > alpha) alpha = score
        }
        return alpha
    }

    private fun orderMoves(chars: CharArray, moves: List<Move>): List<Move> {
        if (moves.size <= 1) return moves
        return moves.sortedByDescending { m ->
            var s = 0
            val victim = chars[m.to]
            if (victim != '.') {
                s += pieceVal(victim) * 10 - pieceVal(chars[m.from])
            }
            if (m.promo != null) {
                s += pieceVal(m.promo) * 8
            }
            s
        }
    }

    private fun evaluateRaw(chars: CharArray, perspective: Int): Int {
        var score = 0
        for (i in 0 until 64) {
            val ch = chars[i]
            if (ch == '.') continue
            val isWhite = ch.isUpperCase()
            val t = ch.uppercaseChar()
            val r = i / 8
            val c = i % 8
            val pstRow = if (isWhite) r else (7 - r)
            val pstIdx = pstRow * 8 + c
            val v = pieceVal(t) + pstBonus(t, pstIdx)
            score += if (isWhite) v else -v
        }
        return if (perspective == 0) score else -score
    }

    private data class RawSnap(val chars: CharArray, val castling: String, val ep: Int)

    private fun makeRaw(chars: CharArray, move: Move, side: Int, castling: String, ep: Int): RawSnap {
        val next = chars.copyOf()
        val piece = next[move.from]
        val type = piece.uppercaseChar()
        val fromR = move.from / 8
        val fromC = move.from % 8
        val toR = move.to / 8
        val toC = move.to % 8

        if (type == 'P' && move.to == ep && next[move.to] == '.') {
            next[fromR * 8 + toC] = '.'
        }
        if (type == 'K' && abs(toC - fromC) == 2) {
            if (toC == 6) {
                next[fromR * 8 + 5] = next[fromR * 8 + 7]
                next[fromR * 8 + 7] = '.'
            } else if (toC == 2) {
                next[fromR * 8 + 3] = next[fromR * 8 + 0]
                next[fromR * 8 + 0] = '.'
            }
        }
        next[move.from] = '.'
        next[move.to] = if (type == 'P' && (toR == 0 || toR == 7)) {
            val p = (move.promo ?: 'q').lowercaseChar()
            if (side == 0) p.uppercaseChar() else p
        } else {
            piece
        }
        val nextEp = if (type == 'P' && abs(toR - fromR) == 2) {
            ((fromR + toR) / 2) * 8 + fromC
        } else -1
        return RawSnap(next, updateCastling(castling, move.from, move.to), nextEp)
    }

    // =========================================================================
    // 底层着法生成与攻击检测（无额外对象开销）
    // =========================================================================

    private fun generateLegalMovesRaw(
        chars: CharArray,
        side: Int,
        castling: String,
        epSquare: Int,
    ): List<Move> {
        val pseudo = ArrayList<Move>(48)
        for (i in 0 until 64) {
            val ch = chars[i]
            if (ch == '.' || sideOf(ch) != side) continue
            val r = i / 8
            val c = i % 8
            when (ch.uppercaseChar()) {
                'P' -> genPawn(chars, side, i, r, c, epSquare, pseudo)
                'N' -> genStep(chars, side, i, r, c, KNIGHT_DIRS, pseudo)
                'B' -> genSlide(chars, side, i, r, c, BISHOP_DIRS, pseudo)
                'R' -> genSlide(chars, side, i, r, c, ROOK_DIRS, pseudo)
                'Q' -> genSlide(chars, side, i, r, c, QUEEN_DIRS, pseudo)
                'K' -> {
                    genStep(chars, side, i, r, c, QUEEN_DIRS, pseudo)
                    genCastling(chars, side, castling, pseudo)
                }
            }
        }
        val legal = ArrayList<Move>(pseudo.size)
        for (m in pseudo) {
            val snap = makeRaw(chars, m, side, castling, epSquare)
            if (!isKingInCheck(snap.chars, side)) {
                legal.add(m)
            }
        }
        return legal
    }

    private fun genPawn(
        chars: CharArray,
        side: Int,
        from: Int,
        r: Int,
        c: Int,
        epSquare: Int,
        out: MutableList<Move>,
    ) {
        val dir = if (side == 0) -1 else 1
        val startRow = if (side == 0) 6 else 1
        val promoRow = if (side == 0) 0 else 7

        val nr = r + dir
        if (nr in 0..7) {
            val fwd = nr * 8 + c
            if (chars[fwd] == '.') {
                if (nr == promoRow) {
                    for (p in PROMO_CHARS) out.add(Move(from, fwd, p))
                } else {
                    out.add(Move(from, fwd))
                    if (r == startRow) {
                        val fwd2 = (r + dir * 2) * 8 + c
                        if (chars[fwd2] == '.') {
                            out.add(Move(from, fwd2))
                        }
                    }
                }
            }
            // 斜吃与过路兵
            for (dc in intArrayOf(-1, 1)) {
                val nc = c + dc
                if (nc !in 0..7) continue
                val capIdx = nr * 8 + nc
                val target = chars[capIdx]
                if ((target != '.' && sideOf(target) == 1 - side) || capIdx == epSquare) {
                    if (nr == promoRow) {
                        for (p in PROMO_CHARS) out.add(Move(from, capIdx, p))
                    } else {
                        out.add(Move(from, capIdx))
                    }
                }
            }
        }
    }

    private fun genStep(
        chars: CharArray,
        side: Int,
        from: Int,
        r: Int,
        c: Int,
        dirs: Array<IntArray>,
        out: MutableList<Move>,
    ) {
        for (d in dirs) {
            val nr = r + d[0]
            val nc = c + d[1]
            if (nr !in 0..7 || nc !in 0..7) continue
            val to = nr * 8 + nc
            val target = chars[to]
            if (target == '.' || sideOf(target) != side) {
                out.add(Move(from, to))
            }
        }
    }

    private fun genSlide(
        chars: CharArray,
        side: Int,
        from: Int,
        r: Int,
        c: Int,
        dirs: Array<IntArray>,
        out: MutableList<Move>,
    ) {
        for (d in dirs) {
            var nr = r + d[0]
            var nc = c + d[1]
            while (nr in 0..7 && nc in 0..7) {
                val to = nr * 8 + nc
                val target = chars[to]
                if (target == '.') {
                    out.add(Move(from, to))
                } else {
                    if (sideOf(target) != side) out.add(Move(from, to))
                    break
                }
                nr += d[0]
                nc += d[1]
            }
        }
    }

    private fun genCastling(
        chars: CharArray,
        side: Int,
        castling: String,
        out: MutableList<Move>,
    ) {
        val enemy = 1 - side
        if (side == 0) {
            if (chars[60] != 'K') return
            if (isSquareAttacked(chars, 60, enemy)) return
            if ('K' in castling && chars[63] == 'R' && chars[61] == '.' && chars[62] == '.' &&
                !isSquareAttacked(chars, 61, enemy) && !isSquareAttacked(chars, 62, enemy)
            ) {
                out.add(Move(60, 62))
            }
            if ('Q' in castling && chars[56] == 'R' && chars[57] == '.' && chars[58] == '.' && chars[59] == '.' &&
                !isSquareAttacked(chars, 59, enemy) && !isSquareAttacked(chars, 58, enemy)
            ) {
                out.add(Move(60, 58))
            }
        } else {
            if (chars[4] != 'k') return
            if (isSquareAttacked(chars, 4, enemy)) return
            if ('k' in castling && chars[7] == 'r' && chars[5] == '.' && chars[6] == '.' &&
                !isSquareAttacked(chars, 5, enemy) && !isSquareAttacked(chars, 6, enemy)
            ) {
                out.add(Move(4, 6))
            }
            if ('q' in castling && chars[0] == 'r' && chars[1] == '.' && chars[2] == '.' && chars[3] == '.' &&
                !isSquareAttacked(chars, 3, enemy) && !isSquareAttacked(chars, 2, enemy)
            ) {
                out.add(Move(4, 2))
            }
        }
    }

    fun isKingInCheck(chars: CharArray, side: Int): Boolean {
        val kingChar = if (side == 0) 'K' else 'k'
        val kingIdx = chars.indexOf(kingChar)
        if (kingIdx < 0) return true
        return isSquareAttacked(chars, kingIdx, 1 - side)
    }

    fun isSquareAttacked(chars: CharArray, sq: Int, bySide: Int): Boolean {
        val r = sq / 8
        val c = sq % 8

        // 兵攻击：若攻击方是白方(0)，白兵来自 r+1；攻击方是黑方(1)，黑兵来自 r-1
        val pawnRow = if (bySide == 0) r + 1 else r - 1
        val pawnChar = if (bySide == 0) 'P' else 'p'
        if (pawnRow in 0..7) {
            if (c - 1 >= 0 && chars[pawnRow * 8 + c - 1] == pawnChar) return true
            if (c + 1 <= 7 && chars[pawnRow * 8 + c + 1] == pawnChar) return true
        }

        // 马攻击
        val knightChar = if (bySide == 0) 'N' else 'n'
        for (d in KNIGHT_DIRS) {
            val nr = r + d[0]
            val nc = c + d[1]
            if (nr in 0..7 && nc in 0..7 && chars[nr * 8 + nc] == knightChar) return true
        }

        // 王攻击
        val kingChar = if (bySide == 0) 'K' else 'k'
        for (d in QUEEN_DIRS) {
            val nr = r + d[0]
            val nc = c + d[1]
            if (nr in 0..7 && nc in 0..7 && chars[nr * 8 + nc] == kingChar) return true
        }

        // 象 / 后斜线攻击
        val bishopChar = if (bySide == 0) 'B' else 'b'
        val queenChar = if (bySide == 0) 'Q' else 'q'
        for (d in BISHOP_DIRS) {
            var nr = r + d[0]
            var nc = c + d[1]
            while (nr in 0..7 && nc in 0..7) {
                val ch = chars[nr * 8 + nc]
                if (ch != '.') {
                    if (ch == bishopChar || ch == queenChar) return true
                    break
                }
                nr += d[0]
                nc += d[1]
            }
        }

        // 车 / 后直线攻击
        val rookChar = if (bySide == 0) 'R' else 'r'
        for (d in ROOK_DIRS) {
            var nr = r + d[0]
            var nc = c + d[1]
            while (nr in 0..7 && nc in 0..7) {
                val ch = chars[nr * 8 + nc]
                if (ch != '.') {
                    if (ch == rookChar || ch == queenChar) return true
                    break
                }
                nr += d[0]
                nc += d[1]
            }
        }

        return false
    }

    private fun isInsufficientMaterial(chars: CharArray): Boolean {
        val wMinors = ArrayList<Pair<Char, Int>>(2)
        val bMinors = ArrayList<Pair<Char, Int>>(2)
        for (i in 0 until 64) {
            val ch = chars[i]
            if (ch == '.' || ch == 'K' || ch == 'k') continue
            when (ch) {
                'P', 'p', 'R', 'r', 'Q', 'q' -> return false
                'B', 'N' -> wMinors.add(ch to ((i / 8 + i % 8) and 1))
                'b', 'n' -> bMinors.add(ch.uppercaseChar() to ((i / 8 + i % 8) and 1))
            }
        }
        val total = wMinors.size + bMinors.size
        if (total == 0) return true // K vs K
        if (total == 1) return true // K+B vs K or K+N vs K
        // K+B vs K+B 且两象同色格
        if (wMinors.size == 1 && bMinors.size == 1 &&
            wMinors[0].first == 'B' && bMinors[0].first == 'B' &&
            wMinors[0].second == bMinors[0].second
        ) {
            return true
        }
        return false
    }

    private fun updateCastling(castling: String, from: Int, to: Int): String {
        if (castling.isEmpty()) return ""
        val sb = StringBuilder(4)
        for (c in castling) {
            val drop = when (c) {
                'K' -> from == 60 || from == 63 || to == 63
                'Q' -> from == 60 || from == 56 || to == 56
                'k' -> from == 4 || from == 7 || to == 7
                'q' -> from == 4 || from == 0 || to == 0
                else -> true
            }
            if (!drop) sb.append(c)
        }
        return sb.toString()
    }

    private fun buildMoveNotation(
        piece: Char,
        move: Move,
        isCapture: Boolean,
        castleKing: Boolean,
        castleQueen: Boolean,
        check: Boolean,
        mate: Boolean,
    ): String {
        val base = when {
            castleKing -> "O-O"
            castleQueen -> "O-O-O"
            else -> {
                val sep = if (isCapture) "×" else "→"
                val promoStr = move.promo?.let { "=${it.uppercaseChar()}" } ?: ""
                val prefix = piece.uppercaseChar().let { if (it == 'P') "" else it.toString() }
                "$prefix${sqName(move.from)}$sep${sqName(move.to)}$promoStr"
            }
        }
        return base + when {
            mate -> "#"
            check -> "+"
            else -> ""
        }
    }

    private fun outcomeResult(outcome: Int, localSide: Int): HistoryResult? = when {
        outcome < 0 -> null
        outcome == 2 -> HistoryResult.FINISHED
        outcome == localSide -> HistoryResult.WIN
        else -> HistoryResult.LOSE
    }

    companion object {
        const val STATS_KEY = "chess_8x8"
        const val INITIAL_CELLS =
            "rnbqkbnr" +
                "pppppppp" +
                "........" +
                "........" +
                "........" +
                "........" +
                "PPPPPPPP" +
                "RNBQKBNR"

        val PROMO_CHARS = charArrayOf('q', 'r', 'b', 'n')
        val AI_LEVEL_LABELS = arrayOf("休闲", "标准", "进阶")

        private const val INF = 1_000_000
        private const val MATE_SCORE = 50_000

        private val KNIGHT_DIRS = arrayOf(
            intArrayOf(-2, -1), intArrayOf(-2, 1), intArrayOf(-1, -2), intArrayOf(-1, 2),
            intArrayOf(1, -2), intArrayOf(1, 2), intArrayOf(2, -1), intArrayOf(2, 1),
        )
        private val BISHOP_DIRS = arrayOf(
            intArrayOf(-1, -1), intArrayOf(-1, 1), intArrayOf(1, -1), intArrayOf(1, 1),
        )
        private val ROOK_DIRS = arrayOf(
            intArrayOf(-1, 0), intArrayOf(1, 0), intArrayOf(0, -1), intArrayOf(0, 1),
        )
        private val QUEEN_DIRS = arrayOf(
            intArrayOf(-1, -1), intArrayOf(-1, 0), intArrayOf(-1, 1),
            intArrayOf(0, -1), intArrayOf(0, 1),
            intArrayOf(1, -1), intArrayOf(1, 0), intArrayOf(1, 1),
        )

        fun sideOf(ch: Char): Int = if (ch.isUpperCase()) 0 else 1

        fun sqName(idx: Int): String = "${'a' + (idx % 8)}${8 - (idx / 8)}"

        fun pieceNameZh(ch: Char): String = when (ch.uppercaseChar()) {
            'K' -> "王"
            'Q' -> "后"
            'R' -> "车"
            'B' -> "象"
            'N' -> "马"
            'P' -> "兵"
            else -> ""
        }

        fun materialScore(cells: String, side: Int): Int {
            var sum = 0
            for (ch in cells) {
                if (ch == '.' || sideOf(ch) != side) continue
                sum += when (ch.uppercaseChar()) {
                    'P' -> 1
                    'N', 'B' -> 3
                    'R' -> 5
                    'Q' -> 9
                    else -> 0
                }
            }
            return sum
        }

        private fun sortCaptured(s: String): String =
            s.toCharArray().sortedByDescending { pieceVal(it) }.joinToString("")

        private fun pieceVal(ch: Char): Int = when (ch.uppercaseChar()) {
            'P' -> 100
            'N' -> 320
            'B' -> 330
            'R' -> 500
            'Q' -> 900
            'K' -> 20000
            else -> 0
        }

        private val PST_PAWN = intArrayOf(
            0, 0, 0, 0, 0, 0, 0, 0,
            50, 50, 50, 50, 50, 50, 50, 50,
            10, 10, 20, 30, 30, 20, 10, 10,
            5, 5, 10, 25, 25, 10, 5, 5,
            0, 0, 0, 22, 22, 0, 0, 0,
            5, -5, -10, 0, 0, -10, -5, 5,
            5, 10, 10, -20, -20, 10, 10, 5,
            0, 0, 0, 0, 0, 0, 0, 0,
        )
        private val PST_KNIGHT = intArrayOf(
            -50, -40, -30, -30, -30, -30, -40, -50,
            -40, -20, 0, 0, 0, 0, -20, -40,
            -30, 0, 10, 15, 15, 10, 0, -30,
            -30, 5, 15, 20, 20, 15, 5, -30,
            -30, 0, 15, 20, 20, 15, 0, -30,
            -30, 5, 10, 15, 15, 10, 5, -30,
            -40, -20, 0, 5, 5, 0, -20, -40,
            -50, -40, -30, -30, -30, -30, -40, -50,
        )
        private val PST_BISHOP = intArrayOf(
            -20, -10, -10, -10, -10, -10, -10, -20,
            -10, 0, 0, 0, 0, 0, 0, -10,
            -10, 0, 5, 10, 10, 5, 0, -10,
            -10, 5, 5, 10, 10, 5, 5, -10,
            -10, 0, 10, 10, 10, 10, 0, -10,
            -10, 10, 10, 10, 10, 10, 10, -10,
            -10, 5, 0, 0, 0, 0, 5, -10,
            -20, -10, -10, -10, -10, -10, -10, -20,
        )
        private val PST_ROOK = intArrayOf(
            0, 0, 0, 0, 0, 0, 0, 0,
            5, 10, 10, 10, 10, 10, 10, 5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            0, 0, 0, 5, 5, 0, 0, 0,
        )
        private val PST_QUEEN = intArrayOf(
            -20, -10, -10, -5, -5, -10, -10, -20,
            -10, 0, 0, 0, 0, 0, 0, -10,
            -10, 0, 5, 5, 5, 5, 0, -10,
            -5, 0, 5, 5, 5, 5, 0, -5,
            0, 0, 5, 5, 5, 5, 0, -5,
            -10, 5, 5, 5, 5, 5, 0, -10,
            -10, 0, 5, 0, 0, 0, 0, -10,
            -20, -10, -10, -5, -5, -10, -10, -20,
        )
        private val PST_KING = intArrayOf(
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -20, -30, -30, -40, -40, -30, -30, -20,
            -10, -20, -20, -20, -20, -20, -20, -10,
            20, 20, 0, 0, 0, 0, 20, 20,
            20, 30, 10, 0, 0, 10, 30, 20,
        )

        private fun pstBonus(type: Char, idx: Int): Int = when (type) {
            'P' -> PST_PAWN[idx]
            'N' -> PST_KNIGHT[idx]
            'B' -> PST_BISHOP[idx]
            'R' -> PST_ROOK[idx]
            'Q' -> PST_QUEEN[idx]
            'K' -> PST_KING[idx]
            else -> 0
        }
    }
}
