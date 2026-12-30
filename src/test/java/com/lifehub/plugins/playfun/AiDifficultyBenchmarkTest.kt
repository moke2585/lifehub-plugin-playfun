package com.lifehub.plugins.playfun

import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第 5.5 层开发期难度与平衡评估器 — Kotlin AI 引擎三档陪练基准测试。
 *
 * 覆盖全部 10 款内置 Kotlin AI 引擎（五子棋、中国象棋、黑白棋、步步为营、铁甲海战、
 * 拼布对决、九线奇兵、琉璃花砖、手绘点格棋、秘密代号单人出题官）。
 *
 * 核心思路（解决开发阶段「AI 太难劝退 / 太水无聊」的痛点）：
 * - 对每款对抗类 AI 分别派出三档陪练机器人进行无头多局对战：
 *   1. T0 随机新手（Random）：合法着法纯随机 —— 检验 AI 下限（不应连瞎点都打不过）；
 *   2. T1 休闲玩家（Casual）：50% 基础启发式 + 50% 随机 —— 黄金标尺，模拟普通新手玩家；
 *      健康区间建议 AI 胜率落在 35%~78%（太低说明 AI 太水，太高说明 AI 对休闲玩家过于残酷）；
 *   3. T2 进阶启发（Tactical）：100% 领域启发策略 —— 检验 AI 上限（会玩的玩家是否一碰就碎）。
 * - 自动输出可读 Markdown 体检报告至 `build/reports/playfun-ai-difficulty.md` 与控制台总表，
 *   并在每款游戏后给出 `均衡 / 偏难 / 偏简单 / 节奏风险` 诊断与调参建议。
 *
 * 断言策略：
 * - 硬断言仅拦截“真缺陷”（死循环/未终局/AI 明显弱于纯随机）；
 * - 难度偏高/偏低作为诊断建议写入报告，避免调参阶段频繁误炸单测。
 */
class AiDifficultyBenchmarkTest {

    private enum class Tier { RANDOM, CASUAL, TACTICAL }

    private data class MatchupStats(
        val games: Int,
        val aiWins: Int,
        val humanWins: Int,
        val draws: Int,
        val unfinished: Int,
        val avgSteps: Double,
        val avgScoreDiff: Double = 0.0,
    ) {
        val aiWinRate: Double get() = if (games == 0) 0.0 else (aiWins * 100.0) / games
        val humanWinRate: Double get() = if (games == 0) 0.0 else (humanWins * 100.0) / games
        fun formatAiRate(): String = String.format(Locale.US, "%.0f%% (%d/%d)", aiWinRate, aiWins, games)
    }

    private data class GameVerdict(
        val gameId: String,
        val gameName: String,
        val vsRandom: MatchupStats,
        val vsCasual: MatchupStats,
        val vsTactical: MatchupStats,
        val verdict: String,
        val diagnosis: String,
    )

    @Test
    fun benchmarkAllKotlinAiEnginesAndWriteDifficultyReport() {
        val verdicts = listOf(
            benchmarkGomoku(),
            benchmarkXiangqi(),
            benchmarkOthello(),
            benchmarkQuoridor(),
            benchmarkBattleship(),
            benchmarkPatchwork(),
            benchmarkBattleLine(),
            benchmarkGlazeTile(),
            benchmarkDotsAndBoxes(),
        )
        val codenamesReport = benchmarkCodenamesSingleAi()

        val md = buildMarkdownReport(verdicts, codenamesReport)
        println(md)

        val outDir = File("build/reports")
        outDir.mkdirs()
        File(outDir, "playfun-ai-difficulty.md").writeText(md, Charsets.UTF_8)

        // 红线断言：所有对抗 AI 必须稳定完赛且显著强于纯随机（象棋因 80 回合截断按子力折算也须占优）
        val hardFailures = ArrayList<String>()
        for (v in verdicts) {
            if (v.vsRandom.unfinished > v.vsRandom.games / 2 && v.gameId != GameCatalog.ID_XIANGQI) {
                hardFailures.add("${v.gameName}: Random 组存在过多未完赛对局 (${v.vsRandom.unfinished}/${v.vsRandom.games})")
            }
            if (v.vsRandom.aiWinRate < 55.0) {
                hardFailures.add("${v.gameName}: AI 对纯随机胜率过低 (${v.vsRandom.formatAiRate()})，疑似 AI 逻辑失效")
            }
        }
        assertTrue("AI 难度基准红线失败：\n${hardFailures.joinToString("\n")}", hardFailures.isEmpty())
    }

    // -------------------------------------------------------------------------
    // 1. 五子棋 (Gomoku 12×12)
    // -------------------------------------------------------------------------

    private fun benchmarkGomoku(): GameVerdict {
        val engine = GameCatalog.engine(GameCatalog.ID_GOMOKU) as GomokuEngine
        val r = runGomokuTier(engine, Tier.RANDOM, games = 12)
        val c = runGomokuTier(engine, Tier.CASUAL, games = 12)
        val t = runGomokuTier(engine, Tier.TACTICAL, games = 12)
        return classifyCompetitive(GameCatalog.ID_GOMOKU, "五子棋 (12×12)", r, c, t)
    }

    private fun runGomokuTier(engine: GomokuEngine, tier: Tier, games: Int): MatchupStats {
        var aiWins = 0
        var humanWins = 0
        var draws = 0
        var unfinished = 0
        var totalSteps = 0
        for (seed in 1..games) {
            val rng = Random(seed * 1009L + tier.ordinal * 37L)
            var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
            var guard = 0
            while (!state.finished && guard++ < 90) {
                val b = engine.decodeBoard(state)!!
                val empties = (0 until GOMOKU_CELLS).filter { b.cells[it] == '.' }
                if (empties.isEmpty()) break
                val pick = when (tier) {
                    Tier.RANDOM -> empties[rng.nextInt(empties.size)]
                    Tier.CASUAL -> if (rng.nextBoolean()) pickTacticalGomoku(b.cells, empties, rng) else pickNearGomoku(b.cells, empties, rng)
                    Tier.TACTICAL -> pickTacticalGomoku(b.cells, empties, rng)
                }
                val step = engine.handleAction(
                    state,
                    PLAYFUN_ACTION_TAP,
                    mapOf("row" to (pick / GOMOKU_SIZE).toString(), "col" to (pick % GOMOKU_SIZE).toString()),
                    1_000L + guard * 500L,
                )
                assertTrue("五子棋合法落子应生效", step.changed)
                state = step.state
            }
            if (!state.finished) {
                unfinished++
            } else {
                when (engine.decodeBoard(state)?.outcome) {
                    0 -> humanWins++
                    1 -> aiWins++
                    else -> draws++
                }
            }
            totalSteps += state.steps
        }
        return MatchupStats(games, aiWins, humanWins, draws, unfinished, totalSteps.toDouble() / games)
    }

    private fun pickNearGomoku(cells: String, empties: List<Int>, rng: Random): Int {
        val occupied = (0 until GOMOKU_CELLS).filter { cells[it] != '.' }
        if (occupied.isEmpty()) return (GOMOKU_SIZE / 2) * GOMOKU_SIZE + GOMOKU_SIZE / 2
        val near = empties.filter { e ->
            val r = e / GOMOKU_SIZE
            val c = e % GOMOKU_SIZE
            occupied.any { o -> abs(o / GOMOKU_SIZE - r) <= 2 && abs(o % GOMOKU_SIZE - c) <= 2 }
        }
        val pool = if (near.isNotEmpty()) near else empties
        return pool[rng.nextInt(pool.size)]
    }

    private fun pickTacticalGomoku(cells: String, empties: List<Int>, rng: Random): Int {
        if (empties.size == GOMOKU_CELLS) return (GOMOKU_SIZE / 2) * GOMOKU_SIZE + GOMOKU_SIZE / 2
        val arr = cells.toCharArray()
        val dirs = arrayOf(intArrayOf(0, 1), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(1, -1))
        fun lineScore(idx: Int, stone: Char): Int {
            val r0 = idx / GOMOKU_SIZE
            val c0 = idx % GOMOKU_SIZE
            var total = 0
            for ((dr, dc) in dirs) {
                var cnt = 1
                var open = 0
                var r = r0 + dr
                var c = c0 + dc
                while (r in 0 until GOMOKU_SIZE && c in 0 until GOMOKU_SIZE && arr[r * GOMOKU_SIZE + c] == stone) {
                    cnt++; r += dr; c += dc
                }
                if (r in 0 until GOMOKU_SIZE && c in 0 until GOMOKU_SIZE && arr[r * GOMOKU_SIZE + c] == '.') open++
                r = r0 - dr; c = c0 - dc
                while (r in 0 until GOMOKU_SIZE && c in 0 until GOMOKU_SIZE && arr[r * GOMOKU_SIZE + c] == stone) {
                    cnt++; r -= dr; c -= dc
                }
                if (r in 0 until GOMOKU_SIZE && c in 0 until GOMOKU_SIZE && arr[r * GOMOKU_SIZE + c] == '.') open++
                total += when {
                    cnt >= 5 -> 200_000
                    cnt == 4 && open == 2 -> 25_000
                    cnt == 4 && open == 1 -> 5_000
                    cnt == 3 && open == 2 -> 4_000
                    cnt == 3 && open == 1 -> 450
                    cnt == 2 && open == 2 -> 300
                    else -> cnt * 15
                }
            }
            return total
        }
        var bestIdx = empties.first()
        var bestScore = Int.MIN_VALUE
        for (idx in empties) {
            val atk = lineScore(idx, 'X')
            val def = lineScore(idx, 'O')
            val center = 12 - abs(idx / GOMOKU_SIZE - 5) - abs(idx % GOMOKU_SIZE - 5)
            val sc = atk + (def * 9) / 10 + center * 4 + rng.nextInt(5)
            if (sc > bestScore) {
                bestScore = sc
                bestIdx = idx
            }
        }
        return bestIdx
    }

    // -------------------------------------------------------------------------
    // 2. 中国象棋 (Xiangqi 9×10)
    // -------------------------------------------------------------------------

    private fun benchmarkXiangqi(): GameVerdict {
        val engine = GameCatalog.engine(GameCatalog.ID_XIANGQI) as XiangqiEngine
        val r = runXiangqiTier(engine, Tier.RANDOM, games = 6)
        val c = runXiangqiTier(engine, Tier.CASUAL, games = 6)
        val t = runXiangqiTier(engine, Tier.TACTICAL, games = 6)
        return classifyCompetitive(GameCatalog.ID_XIANGQI, "中国象棋 (9×10)", r, c, t)
    }

    private fun runXiangqiTier(engine: XiangqiEngine, tier: Tier, games: Int): MatchupStats {
        var aiWins = 0
        var humanWins = 0
        var draws = 0
        var unfinished = 0
        var totalSteps = 0
        var totalMatDiff = 0.0
        for (seed in 1..games) {
            val rng = Random(seed * 2027L + tier.ordinal * 53L)
            var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
            var guard = 0
            while (!state.finished && guard++ < 45) {
                val b = playFunJson.decodeFromString<XiangqiBoardState>(state.boardJson)
                val moves = engine.legalMovesFrom(b.cells, 0)
                if (moves.isEmpty()) break
                val move = when (tier) {
                    Tier.RANDOM -> moves[rng.nextInt(moves.size)]
                    Tier.CASUAL -> if (rng.nextBoolean()) pickTacticalXiangqi(b.cells, moves, rng) else moves[rng.nextInt(moves.size)]
                    Tier.TACTICAL -> pickTacticalXiangqi(b.cells, moves, rng)
                }
                val from = move / 100
                val to = move % 100
                val s1 = engine.handleAction(
                    state,
                    PLAYFUN_ACTION_TAP,
                    mapOf("row" to (from / XIANGQI_COLS).toString(), "col" to (from % XIANGQI_COLS).toString()),
                    1_000L + guard * 500L,
                )
                val s2 = engine.handleAction(
                    s1.state,
                    PLAYFUN_ACTION_TAP,
                    mapOf("row" to (to / XIANGQI_COLS).toString(), "col" to (to % XIANGQI_COLS).toString()),
                    1_200L + guard * 500L,
                )
                assertTrue("象棋合法走子应生效", s2.changed)
                state = s2.state
            }
            val end = playFunJson.decodeFromString<XiangqiBoardState>(state.boardJson)
            val matDiff = xiangqiMaterialDiff(end.cells) // AI(黑) - 玩家(红)
            totalMatDiff += matDiff
            if (state.finished) {
                when (end.outcome) {
                    0 -> humanWins++
                    1 -> aiWins++
                    else -> draws++
                }
            } else {
                unfinished++
                // 未在 45 回合将死时按子力净差判定优势方（>=300 分视为优势胜）
                when {
                    matDiff >= 300 -> aiWins++
                    matDiff <= -300 -> humanWins++
                    else -> draws++
                }
            }
            totalSteps += state.steps
        }
        return MatchupStats(games, aiWins, humanWins, draws, unfinished, totalSteps.toDouble() / games, totalMatDiff / games)
    }

    private fun xiangqiPieceVal(ch: Char): Int = when (ch.uppercaseChar()) {
        'K' -> 10_000
        'R' -> 900
        'C' -> 450
        'N' -> 400
        'B', 'A' -> 200
        'P' -> 120
        else -> 0
    }

    private fun xiangqiMaterialDiff(cells: String): Int {
        var red = 0
        var black = 0
        for (ch in cells) {
            if (ch == '.') continue
            if (ch.isUpperCase()) red += xiangqiPieceVal(ch) else black += xiangqiPieceVal(ch)
        }
        return black - red
    }

    private fun pickTacticalXiangqi(cells: String, moves: List<Int>, rng: Random): Int {
        var best = moves.first()
        var bestScore = Int.MIN_VALUE
        for (m in moves) {
            val from = m / 100
            val to = m % 100
            val target = cells[to]
            val mover = cells[from]
            val capture = xiangqiPieceVal(target)
            val advance = (from / XIANGQI_COLS - to / XIANGQI_COLS) * 12
            val center = (4 - abs(to % XIANGQI_COLS - 4)) * 8
            val rookBonus = if (mover == 'R' && to / XIANGQI_COLS <= 5) 20 else 0
            val sc = capture * 4 + advance + center + rookBonus + rng.nextInt(15)
            if (sc > bestScore) {
                bestScore = sc
                best = m
            }
        }
        return best
    }

    // -------------------------------------------------------------------------
    // 3. 黑白棋 (Othello 8×8)
    // -------------------------------------------------------------------------

    private fun benchmarkOthello(): GameVerdict {
        val engine = GameCatalog.engine(GameCatalog.ID_OTHELLO) as OthelloEngine
        val r = runOthelloTier(engine, Tier.RANDOM, games = 18)
        val c = runOthelloTier(engine, Tier.CASUAL, games = 18)
        val t = runOthelloTier(engine, Tier.TACTICAL, games = 18)
        return classifyCompetitive(GameCatalog.ID_OTHELLO, "黑白棋 (8×8)", r, c, t)
    }

    private fun runOthelloTier(engine: OthelloEngine, tier: Tier, games: Int): MatchupStats {
        val weights = intArrayOf(
            120, -25, 20, 5, 5, 20, -25, 120,
            -25, -45, -5, -5, -5, -5, -45, -25,
            20, -5, 12, 3, 3, 12, -5, 20,
            5, -5, 3, 1, 1, 3, -5, 5,
            5, -5, 3, 1, 1, 3, -5, 5,
            20, -5, 12, 3, 3, 12, -5, 20,
            -25, -45, -5, -5, -5, -5, -45, -25,
            120, -25, 20, 5, 5, 20, -25, 120,
        )
        var aiWins = 0
        var humanWins = 0
        var draws = 0
        var unfinished = 0
        var totalSteps = 0
        for (seed in 1..games) {
            val rng = Random(seed * 3011L + tier.ordinal * 29L)
            var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
            var guard = 0
            while (!state.finished && guard++ < 120) {
                val b = engine.decodeBoard(state)
                val moves = engine.legalMoves(b.grid, 0)
                if (moves.isEmpty()) break
                val (row, col) = when (tier) {
                    Tier.RANDOM -> moves[rng.nextInt(moves.size)]
                    Tier.CASUAL -> if (rng.nextBoolean()) {
                        moves.maxByOrNull { (r, c) -> weights[r * 8 + c] + rng.nextInt(8) }!!
                    } else {
                        moves[rng.nextInt(moves.size)]
                    }
                    Tier.TACTICAL -> moves.maxByOrNull { (r, c) -> weights[r * 8 + c] + rng.nextInt(4) }!!
                }
                state = engine.handleAction(
                    state,
                    PLAYFUN_ACTION_TAP,
                    mapOf("row" to row.toString(), "col" to col.toString()),
                    1_000L + guard * 400L,
                ).state
            }
            if (!state.finished) unfinished++ else when (engine.decodeBoard(state).outcome) {
                0 -> humanWins++
                1 -> aiWins++
                else -> draws++
            }
            totalSteps += state.steps
        }
        return MatchupStats(games, aiWins, humanWins, draws, unfinished, totalSteps.toDouble() / games)
    }

    // -------------------------------------------------------------------------
    // 4. 步步为营 (Quoridor 9×9)
    // -------------------------------------------------------------------------

    private fun benchmarkQuoridor(): GameVerdict {
        val engine = GameCatalog.engine(GameCatalog.ID_QUORIDOR) as QuoridorEngine
        val r = runQuoridorTier(engine, Tier.RANDOM, games = 10)
        val c = runQuoridorTier(engine, Tier.CASUAL, games = 10)
        val t = runQuoridorTier(engine, Tier.TACTICAL, games = 10)
        return classifyCompetitive(GameCatalog.ID_QUORIDOR, "步步为营 (9×9)", r, c, t)
    }

    private fun runQuoridorTier(engine: QuoridorEngine, tier: Tier, games: Int): MatchupStats {
        var aiWins = 0
        var humanWins = 0
        var draws = 0
        var unfinished = 0
        var totalSteps = 0
        for (seed in 1..games) {
            val rng = Random(seed * 4019L + tier.ordinal * 41L)
            var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
            var guard = 0
            while (!state.finished && guard++ < 130) {
                val b = engine.decodeBoard(state)
                val moves = engine.validPawnMoves(b, 0).toList()
                if (moves.isEmpty()) break
                val params = when (tier) {
                    Tier.RANDOM -> {
                        val pick = moves[rng.nextInt(moves.size)]
                        mapOf("kind" to "move", "row" to pick.first.toString(), "col" to pick.second.toString())
                    }
                    Tier.CASUAL -> {
                        val pick = if (rng.nextInt(10) < 6) {
                            moves.minByOrNull { (r, c) -> engine.shortestPathDistance(b.walls, r, c, 0) }!!
                        } else {
                            moves[rng.nextInt(moves.size)]
                        }
                        mapOf("kind" to "move", "row" to pick.first.toString(), "col" to pick.second.toString())
                    }
                    Tier.TACTICAL -> pickTacticalQuoridor(engine, b, moves)
                }
                val step = engine.handleAction(state, PLAYFUN_ACTION_TAP, params, 1_000L + guard * 400L)
                assertTrue("步步为营合法动作应生效", step.changed)
                state = step.state
            }
            if (!state.finished) unfinished++ else when (engine.decodeBoard(state).outcome) {
                0 -> humanWins++
                1 -> aiWins++
                else -> draws++
            }
            totalSteps += state.steps
        }
        return MatchupStats(games, aiWins, humanWins, draws, unfinished, totalSteps.toDouble() / games)
    }

    private fun pickTacticalQuoridor(
        engine: QuoridorEngine,
        b: QuoridorEngine.Board,
        moves: List<Pair<Int, Int>>,
    ): Map<String, String> {
        val myDist = engine.shortestPathDistance(b.walls, b.p0Row, b.p0Col, 0)
        val oppDist = engine.shortestPathDistance(b.walls, b.p1Row, b.p1Col, QuoridorEngine.BOARD_SIZE - 1)
        // 如果对手更快且我还有墙，尝试在对手前方插一块能把对手拉远 >= 2 步且不自伤的墙
        if (b.p0Walls > 0 && oppDist <= myDist && oppDist <= 6) {
            var bestWall: QuoridorEngine.Wall? = null
            var bestGain = 1
            val rMin = (b.p1Row - 1).coerceAtLeast(0)
            val rMax = (b.p1Row + 1).coerceAtMost(QuoridorEngine.BOARD_SIZE - 2)
            val cMin = (b.p1Col - 1).coerceAtLeast(0)
            val cMax = (b.p1Col + 1).coerceAtMost(QuoridorEngine.BOARD_SIZE - 2)
            for (wr in rMin..rMax) {
                for (wc in cMin..cMax) {
                    for (o in listOf("H", "V")) {
                        val w = QuoridorEngine.Wall(wr, wc, o)
                        if (!engine.canPlaceWall(b, 0, w)) continue
                        val newWalls = b.walls + w
                        val newOpp = engine.shortestPathDistance(newWalls, b.p1Row, b.p1Col, QuoridorEngine.BOARD_SIZE - 1)
                        val newMy = engine.shortestPathDistance(newWalls, b.p0Row, b.p0Col, 0)
                        val gain = (newOpp - oppDist) - (newMy - myDist)
                        if (gain > bestGain) {
                            bestGain = gain
                            bestWall = w
                        }
                    }
                }
            }
            if (bestWall != null) {
                return mapOf("kind" to "wall", "row" to bestWall.r.toString(), "col" to bestWall.c.toString(), "o" to bestWall.o)
            }
        }
        val best = moves.minByOrNull { (r, c) -> engine.shortestPathDistance(b.walls, r, c, 0) }!!
        return mapOf("kind" to "move", "row" to best.first.toString(), "col" to best.second.toString())
    }

    // -------------------------------------------------------------------------
    // 5. 铁甲海战 (Battleship 10×10)
    // -------------------------------------------------------------------------

    private fun benchmarkBattleship(): GameVerdict {
        val engine = GameCatalog.engine(GameCatalog.ID_BATTLESHIP) as BattleshipEngine
        val r = runBattleshipTier(engine, Tier.RANDOM, games = 24)
        val c = runBattleshipTier(engine, Tier.CASUAL, games = 24)
        val t = runBattleshipTier(engine, Tier.TACTICAL, games = 24)
        return classifyCompetitive(GameCatalog.ID_BATTLESHIP, "铁甲海战 (10×10)", r, c, t)
    }

    private fun runBattleshipTier(engine: BattleshipEngine, tier: Tier, games: Int): MatchupStats {
        var aiWins = 0
        var humanWins = 0
        var unfinished = 0
        var totalSteps = 0
        for (seed in 1..games) {
            val rng = Random(seed * 5003L + tier.ordinal * 61L)
            var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
            state = engine.handleAction(state, PLAYFUN_ACTION_TAP, mapOf("kind" to "ready"), 1_500L).state
            var guard = 0
            while (!state.finished && guard++ < 180) {
                val b = engine.decodeBoard(state)
                val target = pickBattleshipShot(b.p0Shots, tier, rng) ?: break
                val step = engine.handleAction(
                    state,
                    PLAYFUN_ACTION_TAP,
                    mapOf("kind" to "fire", "row" to (target / 10).toString(), "col" to (target % 10).toString()),
                    2_000L + guard * 200L,
                )
                assertTrue("海战开火应生效", step.changed)
                state = step.state
            }
            if (!state.finished) unfinished++ else if (engine.decodeBoard(state).outcome == 1) aiWins++ else humanWins++
            totalSteps += state.steps
        }
        return MatchupStats(games, aiWins, humanWins, 0, unfinished, totalSteps.toDouble() / games)
    }

    private fun pickBattleshipShot(shots: List<BattleshipEngine.Shot>, tier: Tier, rng: Random): Int? {
        val shotMap = HashMap<Int, Boolean>(shots.size * 2)
        for (s in shots) shotMap[s.row * 10 + s.col] = s.hit
        val unshot = (0 until 100).filter { it !in shotMap }
        if (unshot.isEmpty()) return null
        if (tier == Tier.RANDOM) return unshot[rng.nextInt(unshot.size)]

        // 寻找命中点的相邻未开火格（模拟人类打中后沿十字追击）
        val huntTargets = ArrayList<Int>()
        for (s in shots) {
            if (s.hit) {
                for ((dr, dc) in listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)) {
                    val nr = s.row + dr
                    val nc = s.col + dc
                    val key = nr * 10 + nc
                    if (nr in 0..9 && nc in 0..9 && key !in shotMap) {
                        huntTargets.add(key)
                    }
                }
            }
        }
        if (huntTargets.isNotEmpty() && (tier == Tier.TACTICAL || rng.nextInt(10) < 7)) {
            return huntTargets[rng.nextInt(huntTargets.size)]
        }
        if (tier == Tier.TACTICAL) {
            // 奇偶棋盘格搜索（最短舰长 2 格，奇偶格覆盖率 100%）
            val parity = unshot.filter { (it / 10 + it % 10) % 2 == 0 }
            if (parity.isNotEmpty()) return parity[rng.nextInt(parity.size)]
        }
        return unshot[rng.nextInt(unshot.size)]
    }

    // -------------------------------------------------------------------------
    // 6. 拼布对决 (Patchwork 7×7)
    // -------------------------------------------------------------------------

    private fun benchmarkPatchwork(): GameVerdict {
        val engine = GameCatalog.engine(GameCatalog.ID_PATCHWORK) as PatchworkEngine
        val r = runPatchworkTier(engine, Tier.RANDOM, games = 20)
        val c = runPatchworkTier(engine, Tier.CASUAL, games = 20)
        val t = runPatchworkTier(engine, Tier.TACTICAL, games = 20)
        return classifyCompetitive(GameCatalog.ID_PATCHWORK, "拼布对决 (7×7)", r, c, t)
    }

    private fun runPatchworkTier(engine: PatchworkEngine, tier: Tier, games: Int): MatchupStats {
        var aiWins = 0
        var humanWins = 0
        var draws = 0
        var unfinished = 0
        var totalSteps = 0
        for (seed in 1..games) {
            val rng = Random(seed * 6007L + tier.ordinal * 73L)
            var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
            var guard = 0
            while (!state.finished && guard++ < 120) {
                val b = engine.decodeBoard(state)
                val params = pickPatchworkMove(engine, b, tier, rng)
                val step = engine.handleAction(state, PLAYFUN_ACTION_TAP, params, 1_000L + guard * 400L)
                assertTrue("拼布合法操作应生效", step.changed)
                state = step.state
            }
            if (!state.finished) unfinished++ else when (engine.decodeBoard(state).outcome) {
                0 -> humanWins++
                1 -> aiWins++
                else -> draws++
            }
            totalSteps += state.steps
        }
        return MatchupStats(games, aiWins, humanWins, draws, unfinished, totalSteps.toDouble() / games)
    }

    private fun pickPatchworkMove(
        engine: PatchworkEngine,
        b: PatchworkEngine.Board,
        tier: Tier,
        rng: Random,
    ): Map<String, String> {
        val avail = minOf(3, b.market.size)
        val options = ArrayList<Pair<Double, Map<String, String>>>()
        val remIncomes = listOf(5, 11, 17, 23, 29, 35).count { it > b.p0Pos }
        for (slot in 0 until avail) {
            val patch = PatchworkEngine.PATCH_MAP[b.market[(b.marker + slot) % b.market.size]] ?: continue
            if (patch.cost > b.p0Btn) continue
            for (rot in 0..3) {
                val cells = engine.transformCells(patch.cells, rot, false)
                var placed: Pair<Int, Int>? = null
                var bestTouch = -1
                for (r in 0 until PatchworkEngine.QUILT_SIZE) {
                    for (c in 0 until PatchworkEngine.QUILT_SIZE) {
                        if (!engine.canPlace(b.g0, cells, r, c)) continue
                        if (tier == Tier.RANDOM) {
                            placed = r to c
                            break
                        }
                        var touch = 0
                        for ((dr, dc) in cells) {
                            val nr = r + dr
                            val nc = c + dc
                            for ((ar, ac) in listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)) {
                                val rr = nr + ar
                                val cc = nc + ac
                                if (rr !in 0 until PatchworkEngine.QUILT_SIZE ||
                                    cc !in 0 until PatchworkEngine.QUILT_SIZE ||
                                    b.g0[rr * PatchworkEngine.QUILT_SIZE + cc] != '.'
                                ) {
                                    touch++
                                }
                            }
                        }
                        if (touch > bestTouch) {
                            bestTouch = touch
                            placed = r to c
                        }
                    }
                    if (tier == Tier.RANDOM && placed != null) break
                }
                if (placed != null) {
                    val value = patch.cells.size * 2.2 + patch.income * remIncomes * 1.15 - patch.cost - patch.time * 0.65 + bestTouch * 0.15
                    options.add(
                        value to mapOf(
                            "kind" to "buy",
                            "slot" to slot.toString(),
                            "rot" to rot.toString(),
                            "flip" to "0",
                            "row" to placed.first.toString(),
                            "col" to placed.second.toString(),
                        ),
                    )
                }
            }
        }
        if (options.isEmpty()) return mapOf("kind" to "adv")
        return when (tier) {
            Tier.RANDOM -> if (rng.nextInt(4) == 0) mapOf("kind" to "adv") else options[rng.nextInt(options.size)].second
            Tier.CASUAL -> if (rng.nextBoolean()) options.maxByOrNull { it.first }!!.second else options[rng.nextInt(options.size)].second
            Tier.TACTICAL -> {
                val best = options.maxByOrNull { it.first }!!
                if (best.first < -1.5) mapOf("kind" to "adv") else best.second
            }
        }
    }

    // -------------------------------------------------------------------------
    // 7. 九线奇兵 (Battle Line)
    // -------------------------------------------------------------------------

    private fun benchmarkBattleLine(): GameVerdict {
        val engine = GameCatalog.engine(GameCatalog.ID_BATTLELINE) as BattleLineEngine
        val r = runBattleLineTier(engine, Tier.RANDOM, games = 20)
        val c = runBattleLineTier(engine, Tier.CASUAL, games = 20)
        val t = runBattleLineTier(engine, Tier.TACTICAL, games = 20)
        return classifyCompetitive(GameCatalog.ID_BATTLELINE, "九线奇兵 (BattleLine)", r, c, t)
    }

    private fun runBattleLineTier(engine: BattleLineEngine, tier: Tier, games: Int): MatchupStats {
        var aiWins = 0
        var humanWins = 0
        var draws = 0
        var unfinished = 0
        var totalSteps = 0
        for (seed in 1..games) {
            val rng = Random(seed * 7001L + tier.ordinal * 83L)
            var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
            var guard = 0
            while (!state.finished && guard++ < 180) {
                val b = engine.decodeBoard(state)
                // 优先收割所有可证明必胜的界碑（Casual 也经常记得夺旗，Tactical 100% 夺旗）
                val claimable = (0 until BattleLineEngine.FLAG_COUNT).firstOrNull { engine.canClaimFlag(b, 0, it) }
                if (claimable != null && (tier != Tier.RANDOM || rng.nextBoolean())) {
                    val step = engine.handleAction(
                        state,
                        PLAYFUN_ACTION_TAP,
                        mapOf("kind" to "claim", "flag" to claimable.toString()),
                        1_000L + guard * 200L,
                    )
                    if (step.changed) {
                        state = step.state
                        continue
                    }
                }
                val params = if (b.phase == BattleLineEngine.PHASE_DRAW) {
                    val deck = when {
                        b.troopDeck.isEmpty() -> "tactic"
                        b.tacticDeck.isEmpty() -> "troop"
                        tier == Tier.TACTICAL && b.p0Tactics <= b.p1Tactics && b.h0.none { it.startsWith("T:") } -> "tactic"
                        else -> "troop"
                    }
                    mapOf("kind" to "draw", "deck" to deck)
                } else {
                    pickBattleLinePlay(engine, b, tier, rng) ?: break
                }
                val step = engine.handleAction(state, PLAYFUN_ACTION_TAP, params, 1_000L + guard * 200L)
                if (!step.changed) break
                state = step.state
            }
            if (!state.finished) unfinished++ else when (engine.decodeBoard(state).outcome) {
                0 -> humanWins++
                1 -> aiWins++
                else -> draws++
            }
            totalSteps += state.steps
        }
        return MatchupStats(games, aiWins, humanWins, draws, unfinished, totalSteps.toDouble() / games)
    }

    private fun pickBattleLinePlay(
        engine: BattleLineEngine,
        b: BattleLineEngine.Board,
        tier: Tier,
        rng: Random,
    ): Map<String, String>? {
        val legal = ArrayList<Pair<Double, Map<String, String>>>()
        for (card in b.h0) {
            for (f in 0 until BattleLineEngine.FLAG_COUNT) {
                val tok = "play:$card,$f"
                if (engine.applyToken(b, tok) == null) continue
                val slot = b.flags[f]
                var score = 0.0
                if (!card.startsWith("T:")) {
                    val parts = card.split(":")
                    val color = parts[0]
                    val rank = parts[1].toIntOrNull() ?: 5
                    score += rank * 1.4
                    // 同色或同点或连号协同加分
                    for (existing in slot.p0) {
                        if (existing.startsWith("T:")) continue
                        val ep = existing.split(":")
                        val er = ep[1].toIntOrNull() ?: 5
                        if (ep[0] == color) score += 8.0
                        if (er == rank) score += 9.0
                        if (abs(er - rank) == 1) score += 6.0
                        if (ep[0] == color && abs(er - rank) <= 2) score += 10.0
                    }
                    // 对手已经放了高点牌时稍微避让或针对
                    if (slot.p1.isNotEmpty() && slot.p0.isEmpty() && rank >= 7) score += 3.0
                    // 优先向已占界碑相邻位置扩展（凑连续 3 座）
                    if ((f > 0 && b.flags[f - 1].owner == 0) || (f < 8 && b.flags[f + 1].owner == 0)) score += 6.5
                } else {
                    score += if (card.startsWith("T:L")) 14.0 else 4.0
                }
                legal.add(score to mapOf("kind" to "play", "card" to card, "flag" to f.toString()))
            }
        }
        if (legal.isEmpty()) return null
        return when (tier) {
            Tier.RANDOM -> legal[rng.nextInt(legal.size)].second
            Tier.CASUAL -> if (rng.nextBoolean()) legal.maxByOrNull { it.first }!!.second else legal[rng.nextInt(legal.size)].second
            Tier.TACTICAL -> legal.maxByOrNull { it.first + rng.nextDouble() * 0.5 }!!.second
        }
    }

    // -------------------------------------------------------------------------
    // 8. 琉璃花砖 (GlazeTile / Azul)
    // -------------------------------------------------------------------------

    private fun benchmarkGlazeTile(): GameVerdict {
        val engine = GameCatalog.engine(GameCatalog.ID_GLAZETILE) as GlazeTileEngine
        val r = runGlazeTileTier(engine, Tier.RANDOM, games = 20)
        val c = runGlazeTileTier(engine, Tier.CASUAL, games = 20)
        val t = runGlazeTileTier(engine, Tier.TACTICAL, games = 20)
        return classifyCompetitive(GameCatalog.ID_GLAZETILE, "琉璃花砖 (Azul)", r, c, t)
    }

    private fun runGlazeTileTier(engine: GlazeTileEngine, tier: Tier, games: Int): MatchupStats {
        var aiWins = 0
        var humanWins = 0
        var draws = 0
        var unfinished = 0
        var totalSteps = 0
        var scoreDiffSum = 0.0
        for (seed in 1..games) {
            val rng = Random(seed * 8009L + tier.ordinal * 97L)
            var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
            var guard = 0
            while (!state.finished && guard++ < 150) {
                val b = engine.decodeBoard(state)
                val params = pickGlazeTileMove(engine, b, tier, rng) ?: break
                val step = engine.handleAction(state, PLAYFUN_ACTION_TAP, params, 1_000L + guard * 300L)
                assertTrue("花砖合法取砖应生效", step.changed)
                state = step.state
            }
            val end = engine.decodeBoard(state)
            scoreDiffSum += (end.p1.score - end.p0.score)
            if (!state.finished) unfinished++ else when (end.outcome) {
                0 -> humanWins++
                1 -> aiWins++
                else -> draws++
            }
            totalSteps += state.steps
        }
        return MatchupStats(games, aiWins, humanWins, draws, unfinished, totalSteps.toDouble() / games, scoreDiffSum / games)
    }

    private fun pickGlazeTileMove(
        engine: GlazeTileEngine,
        b: GlazeTileEngine.Board,
        tier: Tier,
        rng: Random,
    ): Map<String, String>? {
        val sources = ArrayList<Triple<Int, Int, Int>>() // source, color, count
        b.factories.forEachIndexed { fIdx, tiles ->
            tiles.distinct().forEach { col -> sources.add(Triple(fIdx, col, tiles.count { it == col })) }
        }
        b.center.filter { it >= 0 }.distinct().forEach { col ->
            sources.add(Triple(-1, col, b.center.count { it == col }))
        }
        val candidates = ArrayList<Pair<Double, Map<String, String>>>()
        val pb = b.p0
        for ((src, col, cnt) in sources) {
            for (row in -1..4) {
                if (!engine.canPlaceOnRow(pb, col, row)) continue
                val sc = if (row == -1) {
                    -cnt * 4.0
                } else {
                    val space = (row + 1) - pb.patternCounts[row]
                    val placed = minOf(space, cnt)
                    val overflow = cnt - placed
                    val completes = if (pb.patternCounts[row] + placed == row + 1) 8.0 else 0.0
                    val firstPen = if (src == -1 && -1 in b.center) -1.5 else 0.0
                    placed * 3.5 + completes - overflow * 4.5 + firstPen - (space - placed) * 0.6
                }
                candidates.add(
                    sc to mapOf(
                        "kind" to "take",
                        "source" to src.toString(),
                        "color" to col.toString(),
                        "row" to row.toString(),
                    ),
                )
            }
        }
        if (candidates.isEmpty()) return null
        return when (tier) {
            Tier.RANDOM -> candidates[rng.nextInt(candidates.size)].second
            Tier.CASUAL -> if (rng.nextBoolean()) candidates.maxByOrNull { it.first }!!.second else candidates[rng.nextInt(candidates.size)].second
            Tier.TACTICAL -> candidates.maxByOrNull { it.first + rng.nextDouble() * 0.2 }!!.second
        }
    }

    // -------------------------------------------------------------------------
    // 9. 手绘点格棋 (Dots & Boxes 4×4)
    // -------------------------------------------------------------------------

    private fun benchmarkDotsAndBoxes(): GameVerdict {
        val engine = GameCatalog.engine(GameCatalog.ID_DOTSANDBOXES) as DotsAndBoxesEngine
        val r = runDotsTier(engine, Tier.RANDOM, games = 20)
        val c = runDotsTier(engine, Tier.CASUAL, games = 20)
        val t = runDotsTier(engine, Tier.TACTICAL, games = 20)
        return classifyCompetitive(GameCatalog.ID_DOTSANDBOXES, "手绘点格棋 (4×4)", r, c, t)
    }

    private fun runDotsTier(engine: DotsAndBoxesEngine, tier: Tier, games: Int): MatchupStats {
        var aiWins = 0
        var humanWins = 0
        var draws = 0
        var unfinished = 0
        var totalSteps = 0
        for (seed in 1..games) {
            val rng = Random(seed * 9001L + tier.ordinal * 101L)
            var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE", "boardSize" to "4"))
            var guard = 0
            while (!state.finished && guard++ < 80) {
                val b = engine.decodeBoard(state)
                val params = pickDotsMove(b, tier, rng) ?: break
                val step = engine.handleAction(state, PLAYFUN_ACTION_TAP, params, 1_000L + guard * 200L)
                assertTrue("点格棋合法画线应生效", step.changed)
                state = step.state
            }
            if (!state.finished) unfinished++ else when (engine.decodeBoard(state).outcome) {
                0 -> humanWins++
                1 -> aiWins++
                else -> draws++
            }
            totalSteps += state.steps
        }
        return MatchupStats(games, aiWins, humanWins, draws, unfinished, totalSteps.toDouble() / games)
    }

    private fun pickDotsMove(b: DotsAndBoxesEngine.Board, tier: Tier, rng: Random): Map<String, String>? {
        val n = b.size
        fun boxSides(br: Int, bc: Int): Int {
            var cnt = 0
            if (b.hEdges[br * n + bc] != '.') cnt++
            if (b.hEdges[(br + 1) * n + bc] != '.') cnt++
            if (b.vEdges[br * (n + 1) + bc] != '.') cnt++
            if (b.vEdges[br * (n + 1) + bc + 1] != '.') cnt++
            return cnt
        }
        val edges = ArrayList<Triple<String, Int, Int>>()
        for (r in 0..n) for (c in 0 until n) if (b.hEdges[r * n + c] == '.') edges.add(Triple("h", r, c))
        for (r in 0 until n) for (c in 0..n) if (b.vEdges[r * (n + 1) + c] == '.') edges.add(Triple("v", r, c))
        if (edges.isEmpty()) return null

        fun toParams(e: Triple<String, Int, Int>) = mapOf("kind" to "edge", "ori" to e.first, "r" to e.second.toString(), "c" to e.third.toString())
        if (tier == Tier.RANDOM) return toParams(edges[rng.nextInt(edges.size)])

        val capture = ArrayList<Triple<String, Int, Int>>()
        val safe = ArrayList<Triple<String, Int, Int>>()
        val risky = ArrayList<Triple<String, Int, Int>>()
        for (e in edges) {
            val adj = ArrayList<Pair<Int, Int>>()
            if (e.first == "h") {
                if (e.second > 0) adj.add(e.second - 1 to e.third)
                if (e.second < n) adj.add(e.second to e.third)
            } else {
                if (e.third > 0) adj.add(e.second to e.third - 1)
                if (e.third < n) adj.add(e.second to e.third)
            }
            val counts = adj.map { (br, bc) -> boxSides(br, bc) }
            when {
                counts.any { it == 3 } -> capture.add(e)
                counts.none { it == 2 } -> safe.add(e)
                else -> risky.add(e)
            }
        }
        if (tier == Tier.CASUAL) {
            if (capture.isNotEmpty() && rng.nextInt(10) < 8) return toParams(capture[rng.nextInt(capture.size)])
            if (safe.isNotEmpty() && rng.nextBoolean()) return toParams(safe[rng.nextInt(safe.size)])
            return toParams(edges[rng.nextInt(edges.size)])
        }
        val pool = when {
            capture.isNotEmpty() -> capture
            safe.isNotEmpty() -> safe
            else -> risky
        }
        return toParams(pool[rng.nextInt(pool.size)])
    }

    // -------------------------------------------------------------------------
    // 10. 秘密代号单人模式（AI 出题官难度评估）
    // -------------------------------------------------------------------------

    private data class CodenamesAiReport(
        val carefulWinRate: Double,
        val casualWinRate: Double,
        val avgClueCount: Double,
        val avgTurnsUsed: Double,
        val assassinFailRate: Double,
        val verdict: String,
        val diagnosis: String,
    )

    private fun benchmarkCodenamesSingleAi(): CodenamesAiReport {
        val engine = GameCatalog.engine(GameCatalog.ID_CODENAMES) as CodenamesEngine
        fun runProfile(games: Int, mistakePct: Int): Triple<Int, Int, Pair<Double, Double>> {
            var wins = 0
            var assassinFails = 0
            var clueSum = 0.0
            var clueN = 0
            var turnSum = 0.0
            for (seed in 1..games) {
                val rng = Random(seed * 9973L + mistakePct * 17L)
                var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
                var guard = 0
                var lastRound = -1
                while (!state.finished && guard++ < 80) {
                    val b = engine.decodeBoard(state)
                    if (b.roundsLeft != lastRound) {
                        clueSum += b.clueCount
                        clueN++
                        lastRound = b.roundsLeft
                    }
                    val themeMatches = (0 until 25).filter { i ->
                        b.revealed[i] == '.' && CodenamesEngine.WORD_BANK[b.wordIndices[i]].theme == b.clueWord
                    }
                    val others = (0 until 25).filter { i ->
                        b.revealed[i] == '.' && CodenamesEngine.WORD_BANK[b.wordIndices[i]].theme != b.clueWord
                    }
                    val pick = if (b.guessesThisTurn < b.clueCount) {
                        if (mistakePct > 0 && others.isNotEmpty() && rng.nextInt(100) < mistakePct) {
                            others[rng.nextInt(others.size)]
                        } else {
                            themeMatches.firstOrNull()
                        }
                    } else {
                        null
                    }
                    val params = if (pick != null) mapOf("kind" to "guess", "idx" to pick.toString()) else mapOf("kind" to "end_turn")
                    state = engine.handleAction(state, PLAYFUN_ACTION_TAP, params, 2_000L + guard * 200L).state
                }
                val end = engine.decodeBoard(state)
                if (end.outcome == 0) wins++
                if (end.outcome == 1 && end.revealed.contains('X')) assassinFails++
                turnSum += (9 - end.roundsLeft).coerceAtLeast(1)
            }
            return Triple(wins, assassinFails, (clueSum / clueN.coerceAtLeast(1)) to (turnSum / games))
        }

        val games = 40
        val (carefulWins, carefulAssassins, carefulMeta) = runProfile(games, mistakePct = 0)
        val (casualWins, _, _) = runProfile(games, mistakePct = 22)
        val carefulRate = carefulWins * 100.0 / games
        val casualRate = casualWins * 100.0 / games
        val assassinRate = carefulAssassins * 100.0 / games

        val (verdict, diag) = when {
            carefulRate < 45.0 -> "🔴 偏难" to "即使 100% 精准按主题猜词通关率仅 ${carefulRate.toInt()}%（均出题 ${String.format(Locale.US, "%.1f", carefulMeta.first)} 词/轮，误触杀手率 ${assassinRate.toInt()}%），9 轮找 15 特工容错偏紧，建议放宽轮数或避开与杀手同主题的线索。"
            carefulRate > 92.0 && casualRate > 75.0 -> "🟡 偏简单" to "休闲误猜 22% 仍高达 ${casualRate.toInt()}% 通关，单人模式略轻松。"
            else -> "✅ 均衡" to "精准玩家通关率 ${carefulRate.toInt()}%，休闲玩家 ${casualRate.toInt()}%，节奏健康。"
        }
        return CodenamesAiReport(carefulRate, casualRate, carefulMeta.first, carefulMeta.second, assassinRate, verdict, diag)
    }

    // -------------------------------------------------------------------------
    // 综合评级与 Markdown 报告生成
    // -------------------------------------------------------------------------

    private fun classifyCompetitive(
        gameId: String,
        gameName: String,
        r: MatchupStats,
        c: MatchupStats,
        t: MatchupStats,
    ): GameVerdict {
        val (verdict, diag) = when {
            r.aiWinRate < 65.0 -> "🟡 偏简单" to "对纯随机仅 ${r.formatAiRate()}，AI 存在明显漏洞或策略权重过弱。"
            c.aiWinRate > 82.0 && t.aiWinRate >= 70.0 -> "🔴 偏难" to "对休闲玩家胜率高达 ${c.formatAiRate()}、对进阶也达 ${t.formatAiRate()}，普通玩家单人体验容易受挫，建议加入适度随机容错或分级难度。"
            c.aiWinRate > 85.0 -> "🟠 对新手偏难" to "对休闲玩家胜率 ${c.formatAiRate()}（容易压制新手），但对进阶玩家 ${t.formatAiRate()} 仍有博弈空间。"
            c.aiWinRate < 30.0 -> "🟡 偏简单" to "休闲玩家已能轻易压制 AI（AI 仅胜 ${c.formatAiRate()}，对进阶 ${t.formatAiRate()}），建议补强关键启发式。"
            t.aiWinRate < 15.0 -> "🟡 上限偏软" to "对休闲玩家表现合适（${c.formatAiRate()}），但面对进阶启发几乎被碾压（${t.formatAiRate()}）。"
            r.avgSteps > 95.0 && gameId != GameCatalog.ID_BATTLESHIP -> "🟠 节奏偏慢" to "均步 ${String.format(Locale.US, "%.0f", r.avgSteps)} 偏长，建议检查残局收敛速度。"
            else -> "✅ 均衡" to "下限稳健（对随机 ${r.formatAiRate()}）、休闲区有来有回（${c.formatAiRate()}）、对进阶具备对抗性（${t.formatAiRate()}）。"
        }
        return GameVerdict(gameId, gameName, r, c, t, verdict, diag)
    }

    private fun buildMarkdownReport(
        verdicts: List<GameVerdict>,
        codenames: CodenamesAiReport,
    ): String = buildString {
        appendLine("# PlayFun 开发期 AI 难度与平衡评估报告")
        appendLine()
        appendLine("> 判准：T0 随机检验下限（应 ≥ 70%）；T1 休闲玩家检验新手体验（健康区 35%~78%）；T2 进阶启发检验策略上限。")
        appendLine()
        appendLine("| 游戏 | T0 随机 (AI胜率) | T1 休闲 (AI胜率) | T2 进阶 (AI胜率) | 休闲均步 | 评估结论 | 诊断与调优建议 |")
        appendLine("|---|---|---|---|---:|---|---|")
        for (v in verdicts) {
            appendLine(
                "| ${v.gameName} | ${v.vsRandom.formatAiRate()} | ${v.vsCasual.formatAiRate()} | " +
                    "${v.vsTactical.formatAiRate()} | ${String.format(Locale.US, "%.1f", v.vsCasual.avgSteps)} | " +
                    "${v.verdict} | ${v.diagnosis} |",
            )
        }
        appendLine()
        appendLine("## 合作出题官评估 · 秘密代号 (Codenames 单人 AI)")
        appendLine(
            "- 精准按主题猜词通关率：**${String.format(Locale.US, "%.0f%%", codenames.carefulWinRate)}** " +
                "| 休闲（22% 误猜）通关率：**${String.format(Locale.US, "%.0f%%", codenames.casualWinRate)}** " +
                "| 均出题词数：**${String.format(Locale.US, "%.2f", codenames.avgClueCount)}** " +
                "| 误触杀手率：**${String.format(Locale.US, "%.0f%%", codenames.assassinFailRate)}**",
        )
        appendLine("- 结论：${codenames.verdict} — ${codenames.diagnosis}")
    }
}
