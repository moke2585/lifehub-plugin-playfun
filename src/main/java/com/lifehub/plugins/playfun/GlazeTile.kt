package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 琉璃花砖（Azul 花砖物语 2 人规则）核心引擎。
 *
 * 规则：
 * - 5 色烤釉花砖各 20 块（共 100 块），每轮填充 5 座工坊圆盘（每盘 4 块）并在中央池放置「先手陶徽」。
 * - 轮流从任一工坊圆盘或中央池拿走【同色全部花砖】：
 *   - 从工坊圆盘拿取时，该盘其余不同色花砖落入中央池；
 *   - 首个从中央池拿砖的玩家兼得「先手陶徽」（下轮先手，但占 1 格地板扣 1 分）。
 * - 拿到花砖必须放入己方 1–5 号备砖行之一（同色且对应墙面该行尚未贴过此色），超出容量或无法放置的砖落入地板扣分槽（-1/-1/-2/-2/-2/-3/-3）。
 * - 所有工坊与中央池清空后自动上墙计分（横向/纵向连片加分），若任一方拼满至少 1 条完整横行则触发终局附加奖分（完整横行 +2、完整纵列 +7、同色集齐 5 块 +10），高分胜！
 */
class GlazeTileEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class PlayerBoard(
        val score: Int = 0,
        val patternColors: List<Int> = List(5) { -1 },
        val patternCounts: List<Int> = List(5) { 0 },
        /** 5×5 墙面状态：'.' 未贴 / '#' 已贴（颜色由经典对角阵 col=(row+color)%5 唯一决定） */
        val wall: String = EMPTY_WALL,
        /** 地板扣分槽：存花色 0..4 或 -1（先手陶徽） */
        val floor: List<Int> = emptyList(),
    )

    @Serializable
    data class Board(
        val round: Int = 1,
        val factories: List<List<Int>> = List(FACTORY_COUNT) { emptyList() },
        val center: List<Int> = emptyList(),
        val bag: List<Int> = emptyList(),
        val lid: List<Int> = emptyList(),
        val p0: PlayerBoard = PlayerBoard(),
        val p1: PlayerBoard = PlayerBoard(),
        val turn: Int = 0,
        val nextFirstPlayer: Int = 0,
        val seed: Long = 1L,
        val rngStep: Int = 0,
        /** -1 进行中 / 0 先手胜 / 1 后手胜 / 2 平局 */
        val outcome: Int = -1,
        val revision: Int = 0,
        val lastToken: String = "",
        val lastEvent: String = "第 1 轮：点选工坊圆盘中的一种花砖，再点右侧备砖行铺入",
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = 5

    override fun boardLabel(boardSize: Int): String = "5×5 花砖墙"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val initBag = buildList {
            for (c in 0 until COLOR_COUNT) repeat(TILES_PER_COLOR) { add(c) }
        }.shuffled(Random(seed))
        val initial = dealRound(
            Board(
                round = 1,
                bag = initBag,
                turn = 0,
                nextFirstPlayer = 0,
                seed = seed,
                rngStep = 1,
            ),
        )
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = 5,
            localSide = localSide,
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(initial),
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
            return GameStepResult(state, changed = false, message = "双人热点模式不支持撤销")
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
            return GameStepResult(state, changed = false, message = "请等待对手选砖")
        }

        if (params["kind"] != "take") return GameStepResult(state, changed = false)
        val source = params["source"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        val color = params["color"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        val row = params["row"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        val token = "take:$source,$color,$row"

        val undoSnapshot = playFunJson.encodeToString(board)
        var next = applyToken(board, token)
            ?: return GameStepResult(state, changed = false, message = "该备砖行不可放置此色花砖")
        var nextSteps = state.steps + 1

        if (state.mode == GameMode.SINGLE) {
            var guard = 0
            while (next.outcome < 0 && next.turn == 1 && guard++ < 6) {
                val aiToken = chooseAiToken(next) ?: break
                next = applyToken(next, aiToken) ?: break
                nextSteps += 1
            }
        }

        return GameStepResult(
            state = state.copy(
                score = next.p0.score,
                maxTile = next.p1.score,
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
                score = next.p0.score,
                maxTile = next.p1.score,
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
            rows = 5,
            cols = 5,
            revision = board.revision,
            locked = board.outcome >= 0,
            subtitle = board.lastEvent,
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        return listOf(
            PluginMetric(label = "得分", value = "${board.p0.score} : ${board.p1.score}"),
            PluginMetric(label = "轮次", value = "第 ${board.round} 轮"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        return mapOf(
            "glazetileState" to playFunJson.encodeToString(board),
            "glazetileMode" to mode.name.lowercase(),
            "glazetileLocalSide" to state.localSide.toString(),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val note = when (state.mode) {
            GameMode.SINGLE -> "单人 AI · 得分 ${board.p0.score}:${board.p1.score}"
            GameMode.LOCAL_2P -> "同屏双人 · 得分 ${board.p0.score}:${board.p1.score}"
            GameMode.LAN_2P -> "热点联机 · 得分 ${board.p0.score}:${board.p1.score}"
        }
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: outcomeResult(board.outcome, state.localSide) ?: HistoryResult.FINISHED,
            score = board.p0.score,
            maxTile = board.p1.score,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = note,
            boardSize = 5,
            statsKey = STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id }
        val wins = scoped.count { it.result == HistoryResult.WIN }
        val best = scoped.maxOfOrNull { it.score } ?: 0
        return listOf(
            PlayFunStat(BOARD_STAT_WINS, "胜局", wins.toString(), PluginDataTone.POSITIVE),
            PlayFunStat("best_score", "最高分", best.toString()),
            PlayFunStat(BOARD_STAT_PLAYS, "总场次", scoped.size.toString()),
        )
    }

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    fun canPlaceOnRow(pb: PlayerBoard, color: Int, row: Int): Boolean {
        if (row == -1) return true
        if (row !in 0..4 || color !in 0 until COLOR_COUNT) return false
        val wallCol = wallColFor(row, color)
        if (pb.wall[row * 5 + wallCol] == '#') return false
        val existingColor = pb.patternColors[row]
        val existingCount = pb.patternCounts[row]
        if (existingCount >= row + 1) return false
        return existingColor == -1 || existingColor == color
    }

    fun applyToken(board: Board, token: String): Board? {
        if (board.outcome >= 0 || !token.startsWith("take:")) return null
        val parts = token.removePrefix("take:").split(",")
        if (parts.size != 3) return null
        val source = parts[0].toIntOrNull() ?: return null
        val color = parts[1].toIntOrNull() ?: return null
        val row = parts[2].toIntOrNull() ?: return null
        if (color !in 0 until COLOR_COUNT || row !in -1..4) return null

        val side = board.turn
        val pb = if (side == 0) board.p0 else board.p1
        if (!canPlaceOnRow(pb, color, row)) return null

        val nextFactories = board.factories.map { it.toMutableList() }.toMutableList()
        val nextCenter = board.center.toMutableList()
        var nextFirst = board.nextFirstPlayer
        var gotFirstToken = false
        val takenCount: Int

        if (source in 0 until FACTORY_COUNT) {
            val fac = nextFactories[source]
            takenCount = fac.count { it == color }
            if (takenCount == 0) return null
            val leftovers = fac.filter { it != color }
            nextFactories[source] = mutableListOf()
            nextCenter.addAll(leftovers)
        } else if (source == -1) {
            takenCount = nextCenter.count { it == color }
            if (takenCount == 0) return null
            nextCenter.removeAll { it == color }
            if (FIRST_PLAYER_TOKEN in nextCenter) {
                nextCenter.remove(FIRST_PLAYER_TOKEN)
                gotFirstToken = true
                nextFirst = side
            }
        } else {
            return null
        }

        val pColors = pb.patternColors.toMutableList()
        val pCounts = pb.patternCounts.toMutableList()
        val floor = pb.floor.toMutableList()
        val lid = board.lid.toMutableList()

        if (gotFirstToken) {
            if (floor.size < FLOOR_PENALTIES.size) floor += FIRST_PLAYER_TOKEN
        }

        if (row == -1) {
            repeat(takenCount) {
                if (floor.size < FLOOR_PENALTIES.size) floor += color else lid += color
            }
        } else {
            val cap = row + 1
            val space = cap - pCounts[row]
            val placed = minOf(space, takenCount)
            val overflow = takenCount - placed
            pColors[row] = color
            pCounts[row] = pCounts[row] + placed
            repeat(overflow) {
                if (floor.size < FLOOR_PENALTIES.size) floor += color else lid += color
            }
        }

        val updatedPb = pb.copy(patternColors = pColors, patternCounts = pCounts, floor = floor)
        val sideName = if (side == 0) "玩家 1" else "玩家 2"
        val rowLabel = if (row == -1) "地板区" else "第 ${row + 1} 行"
        var next = board.copy(
            factories = nextFactories.map { it.toList() },
            center = nextCenter.toList(),
            lid = lid.toList(),
            p0 = if (side == 0) updatedPb else board.p0,
            p1 = if (side == 1) updatedPb else board.p1,
            nextFirstPlayer = nextFirst,
            turn = 1 - side,
            revision = board.revision + 1,
            lastToken = token,
            lastEvent = "$sideName 取走 $takenCount 块${COLOR_NAMES[color]}砖铺入$rowLabel",
        )

        // 若所有工坊与中央池已空（仅剩或不含先手陶徽），立即执行本轮上墙计分！
        val tilesRemain = next.factories.any { it.isNotEmpty() } || next.center.any { it >= 0 }
        if (!tilesRemain) {
            next = scoreRoundAndAdvance(next)
        }
        return next
    }

    private fun scoreRoundAndAdvance(board: Board): Board {
        val lid = board.lid.toMutableList()
        val (p0Scored, p0Gain) = resolveWallTiling(board.p0, lid)
        val (p1Scored, p1Gain) = resolveWallTiling(board.p1, lid)

        val endTriggered = hasCompleteRow(p0Scored.wall) || hasCompleteRow(p1Scored.wall)
        if (endTriggered) {
            val b0 = endGameBonus(p0Scored.wall)
            val b1 = endGameBonus(p1Scored.wall)
            val f0 = p0Scored.copy(score = p0Scored.score + b0)
            val f1 = p1Scored.copy(score = p1Scored.score + b1)
            val outcome = when {
                f0.score > f1.score -> 0
                f1.score > f0.score -> 1
                countCompleteRows(f0.wall) > countCompleteRows(f1.wall) -> 0
                countCompleteRows(f1.wall) > countCompleteRows(f0.wall) -> 1
                else -> 2
            }
            val winText = when (outcome) {
                0 -> "终局结算！玩家 1 以 ${f0.score}:${f1.score} 胜出（附加奖分 +$b0 / +$b1）"
                1 -> "终局结算！玩家 2 以 ${f1.score}:${f0.score} 胜出（附加奖分 +$b0 / +$b1）"
                else -> "终局结算！双方 ${f0.score}:${f1.score} 战平"
            }
            return board.copy(
                p0 = f0,
                p1 = f1,
                lid = lid,
                outcome = outcome,
                lastEvent = winText,
            )
        }

        val nextBoard = dealRound(
            board.copy(
                round = board.round + 1,
                p0 = p0Scored,
                p1 = p1Scored,
                lid = lid,
                turn = board.nextFirstPlayer,
                rngStep = board.rngStep + 1,
            ),
        )
        return nextBoard.copy(
            lastEvent = "第 ${board.round} 轮上墙计分（${formatDelta(p0Gain)} / ${formatDelta(p1Gain)}）· 第 ${nextBoard.round} 轮开始",
        )
    }

    private fun resolveWallTiling(pb: PlayerBoard, lid: MutableList<Int>): Pair<PlayerBoard, Int> {
        val wallChars = pb.wall.toCharArray()
        val pColors = pb.patternColors.toMutableList()
        val pCounts = pb.patternCounts.toMutableList()
        var delta = 0

        for (r in 0..4) {
            val cap = r + 1
            if (pCounts[r] == cap && pColors[r] in 0 until COLOR_COUNT) {
                val color = pColors[r]
                val col = wallColFor(r, color)
                wallChars[r * 5 + col] = '#'
                delta += scoreTilePlacement(wallChars, r, col)
                repeat(cap - 1) { lid += color }
                pColors[r] = -1
                pCounts[r] = 0
            }
        }

        var penalty = 0
        pb.floor.forEachIndexed { idx, tile ->
            if (idx < FLOOR_PENALTIES.size) penalty += FLOOR_PENALTIES[idx]
            if (tile >= 0) lid += tile
        }
        val nextScore = (pb.score + delta - penalty).coerceAtLeast(0)
        return pb.copy(
            score = nextScore,
            patternColors = pColors,
            patternCounts = pCounts,
            wall = String(wallChars),
            floor = emptyList(),
        ) to (nextScore - pb.score)
    }

    private fun scoreTilePlacement(wall: CharArray, r: Int, c: Int): Int {
        var h = 1
        var cc = c - 1
        while (cc >= 0 && wall[r * 5 + cc] == '#') { h++; cc-- }
        cc = c + 1
        while (cc < 5 && wall[r * 5 + cc] == '#') { h++; cc++ }

        var v = 1
        var rr = r - 1
        while (rr >= 0 && wall[rr * 5 + c] == '#') { v++; rr-- }
        rr = r + 1
        while (rr < 5 && wall[rr * 5 + c] == '#') { v++; rr++ }

        return if (h == 1 && v == 1) 1 else (if (h > 1) h else 0) + (if (v > 1) v else 0)
    }

    private fun dealRound(board: Board): Board {
        val bag = board.bag.toMutableList()
        val lid = board.lid.toMutableList()
        val rng = Random(board.seed xor (board.rngStep.toLong() * 0x61C8864680B583EBL))
        val factories = List(FACTORY_COUNT) {
            val pile = mutableListOf<Int>()
            repeat(TILES_PER_FACTORY) {
                if (bag.isEmpty() && lid.isNotEmpty()) {
                    bag.addAll(lid.shuffled(rng))
                    lid.clear()
                }
                if (bag.isNotEmpty()) pile += bag.removeAt(0)
            }
            pile.sorted()
        }
        return board.copy(
            factories = factories,
            center = listOf(FIRST_PLAYER_TOKEN),
            bag = bag,
            lid = lid,
        )
    }

    // ---- 智能单人 AI：权衡即时凑满、邻接连片加分、避免地板溢出 ----
    private fun chooseAiToken(board: Board): String? {
        if (board.outcome >= 0 || board.turn != 1) return null
        val pb = board.p1
        var bestToken: String? = null
        var bestScore = Int.MIN_VALUE

        val sources = (0 until FACTORY_COUNT).toList() + (-1)
        for (src in sources) {
            val pile = if (src == -1) board.center else board.factories[src]
            val colors = pile.filter { it >= 0 }.distinct()
            for (color in colors) {
                val count = pile.count { it == color }
                val firstPenalty = if (src == -1 && FIRST_PLAYER_TOKEN in board.center) -1 else 0
                for (row in -1..4) {
                    if (!canPlaceOnRow(pb, color, row)) continue
                    val tok = "take:$src,$color,$row"
                    val eval = if (row == -1) {
                        -count * 28 + firstPenalty * 6
                    } else {
                        val cap = row + 1
                        val existing = pb.patternCounts[row]
                        val space = cap - existing
                        val placed = minOf(space, count)
                        val overflow = count - placed
                        val col = wallColFor(row, color)
                        val adj = estimateAdjacency(pb.wall, row, col)
                        val completesRow = existing + placed == cap
                        var s = placed * 18 - overflow * 32 + firstPenalty * 4
                        if (completesRow) s += 40 + adj * 14
                        else if (existing > 0) s += 16 + adj * 6
                        // 偏好中列（更容易连片）
                        s += (2 - kotlin.math.abs(col - 2)) * 5
                        s
                    }
                    if (eval > bestScore) {
                        bestScore = eval
                        bestToken = tok
                    }
                }
            }
        }
        return bestToken
    }

    private fun estimateAdjacency(wall: String, r: Int, c: Int): Int {
        val chars = wall.toCharArray()
        chars[r * 5 + c] = '#'
        return scoreTilePlacement(chars, r, c)
    }

    private fun formatDelta(d: Int): String = if (d >= 0) "+$d" else "$d"

    private fun outcomeResult(outcome: Int, localSide: Int): HistoryResult? = when (outcome) {
        0 -> if (localSide == 0) HistoryResult.WIN else HistoryResult.LOSE
        1 -> if (localSide == 1) HistoryResult.WIN else HistoryResult.LOSE
        2 -> HistoryResult.FINISHED
        else -> null
    }

    companion object {
        const val FACTORY_COUNT = 5
        const val TILES_PER_FACTORY = 4
        const val COLOR_COUNT = 5
        const val TILES_PER_COLOR = 20
        const val FIRST_PLAYER_TOKEN = -1
        const val STATS_KEY = "glazetile"
        val EMPTY_WALL = ".".repeat(25)
        val FLOOR_PENALTIES = listOf(1, 1, 2, 2, 2, 3, 3)
        val COLOR_NAMES = listOf("青花", "琉璃黄", "丹砂红", "墨玉", "天青")

        fun wallColFor(row: Int, color: Int): Int = (row + color) % 5
        fun wallColorAt(row: Int, col: Int): Int = (col - row + 5) % 5

        fun hasCompleteRow(wall: String): Boolean = (0..4).any { r -> (0..4).all { c -> wall[r * 5 + c] == '#' } }
        fun countCompleteRows(wall: String): Int = (0..4).count { r -> (0..4).all { c -> wall[r * 5 + c] == '#' } }

        fun endGameBonus(wall: String): Int {
            val rows = countCompleteRows(wall)
            val cols = (0..4).count { c -> (0..4).all { r -> wall[r * 5 + c] == '#' } }
            val colors = (0 until COLOR_COUNT).count { color ->
                (0..4).all { r -> wall[r * 5 + wallColFor(r, color)] == '#' }
            }
            return rows * 2 + cols * 7 + colors * 10
        }
    }
}
