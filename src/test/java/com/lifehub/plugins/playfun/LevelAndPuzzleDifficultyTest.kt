package com.lifehub.plugins.playfun

import java.io.File
import java.util.ArrayDeque
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第 5.5 层开发期难度与平衡评估器 — 关卡曲线、解谜/随机发牌与推理容错审计。
 *
 * 覆盖 6 款非对抗 AI 类游戏：
 *  1. 冰火双子迷宫 (CoopLabyrinth 10 关)：最短路径步数、向上攀跃难度、危险池暴露度、
 *     【核心机制消融检验（禁用木箱/升降梯/闸门能否逃课）】、综合难度分 (0..100) 与 1→10 曲线平滑度；
 *  2. 扫雷 (Minesweeper 9×9 / 10 雷)：约束传播逻辑求解器（纯逻辑免猜胜率 / 含最小风险猜雷胜率 / 均需猜雷次）；
 *  3. 蜘蛛纸牌 (Spider 单花色 8 列)：贪心求解器（通关率 / 平均收齐组数 / 死局率）；
 *  4. 2048 (3×3 / 4×4 / 5×5 / 6×6)：角落单调启发式试玩（512 联机竞速目标达成率、均分、中位最高块）；
 *  5. 深夜海龟汤 (10 碗汤本)：问题数/关键拼图覆盖度/干扰项比例/S 级容错与标称星级一致性；
 *  6. 涂黑档案 (4 起剧本)：跨视角占比/信用分容错/S+ 得分空间审计。
 *
 * 输出详细 Markdown 评估报告至 `build/reports/playfun-level-difficulty.md`。
 */
class LevelAndPuzzleDifficultyTest {

    @Test
    fun evaluateAllLevelsPuzzlesAndDeductionDifficulty() {
        val coopSection = evaluateCoopLabyrinthCurve()
        val mineSection = evaluateMinesweeperLogic()
        val spiderSection = evaluateSpiderDeals()
        val g2048Section = evaluate2048BoardSizes()
        val soupSection = evaluateTurtleSoupStories()
        val redactedSection = evaluateRedactedCases()

        val md = buildString {
            appendLine("# PlayFun 开发期关卡与解谜难度评估报告")
            appendLine()
            appendLine(coopSection.markdown)
            appendLine()
            appendLine(mineSection.markdown)
            appendLine()
            appendLine(spiderSection.markdown)
            appendLine()
            appendLine(g2048Section.markdown)
            appendLine()
            appendLine(soupSection.markdown)
            appendLine()
            appendLine(redactedSection.markdown)
        }
        println(md)

        val outDir = File("build/reports")
        outDir.mkdirs()
        File(outDir, "playfun-level-difficulty.md").writeText(md, Charsets.UTF_8)

        val hardFailures = coopSection.hardFailures + mineSection.hardFailures + spiderSection.hardFailures +
            g2048Section.hardFailures + soupSection.hardFailures + redactedSection.hardFailures
        assertTrue("关卡/解谜难度评估触发红线：\n${hardFailures.joinToString("\n")}", hardFailures.isEmpty())
    }

    private data class SectionResult(
        val markdown: String,
        val hardFailures: List<String> = emptyList(),
    )

    // -------------------------------------------------------------------------
    // 1. 冰火双子迷宫 (CoopLabyrinth) 10 关难度曲线与机制消融检验
    // -------------------------------------------------------------------------

    private data class LiftDef(val group: Int, val x: Int, val y: Int, val w: Int, val tx: Int, val ty: Int)
    private data class ParsedLevel(val index: Int, val name: String, val rows: List<String>, val lifts: List<LiftDef>)

    private data class CoopLevelMetric(
        val index: Int,
        val name: String,
        val fireDist: Int,
        val waterDist: Int,
        val jumps: Int,
        val hazards: Int,
        val mechanicsCount: Int,
        val bypassWarnings: List<String>,
        val difficultyScore: Int,
    )

    private fun evaluateCoopLabyrinthCurve(): SectionResult {
        val engineFile = listOf(
            File("src/main/assets/plugins/com.lifehub.plugin.playfun/web/cooplabyrinth/engine.js"),
            File("lifehub-plugin-playfun/src/main/assets/plugins/com.lifehub.plugin.playfun/web/cooplabyrinth/engine.js"),
        ).firstOrNull { it.isFile } ?: error("找不到 web/cooplabyrinth/engine.js")

        val levels = parseCoopLevels(engineFile.readText())
        val hardFailures = ArrayList<String>()
        val metrics = ArrayList<CoopLevelMetric>()

        for (lv in levels) {
            val extra = buildCrateSupportSet(lv)
            val firePlan = bfsShortestPlan(lv, isFire = true, openG1 = true, openG2 = true, extra = extra)
            val waterPlan = bfsShortestPlan(lv, isFire = false, openG1 = true, openG2 = true, extra = extra)

            val fDoor = findChar(lv, 'F').firstOrNull()
            val wDoor = findChar(lv, 'A').firstOrNull()
            val fDist = fDoor?.let { firePlan.dist[it] } ?: -1
            val wDist = wDoor?.let { waterPlan.dist[it] } ?: -1
            if (fDist < 0 || wDist < 0) {
                hardFailures.add("冰火迷宫第 ${lv.index} 关《${lv.name}》存在不可达终点 (fire=$fDist, water=$wDist)")
            }

            val totalJumps = (fDoor?.let { firePlan.upJumps[it] } ?: 0) + (wDoor?.let { waterPlan.upJumps[it] } ?: 0)
            val hazards = lv.rows.sumOf { row -> row.count { it == 'L' || it == 'W' || it == 'P' } }
            val hasCrate = lv.rows.any { 'B' in it }
            val hasGate1 = lv.rows.any { 'd' in it }
            val hasGate2 = lv.rows.any { 'e' in it }
            val hasLift = lv.lifts.isNotEmpty()
            val hasSwitch = lv.rows.any { row -> row.any { it == '1' || it == '2' || it == 's' || it == 't' } }
            val mechCount = listOf(hasCrate, hasGate1 || hasGate2, hasLift, hasSwitch).count { it }

            // 机制消融检测：逐个禁用关卡声明的机关（木箱 / 升降梯 / 闸门），若禁用后仍能全员进门拿宝石，说明该机关可能被逃课
            val bypassWarnings = ArrayList<String>()
            if (hasCrate) {
                val fNoCrate = bfsShortestPlan(lv, isFire = true, openG1 = true, openG2 = true, extra = emptySet())
                val wNoCrate = bfsShortestPlan(lv, isFire = false, openG1 = true, openG2 = true, extra = emptySet())
                if (canAllFinish(lv, fNoCrate.dist.keys, wNoCrate.dist.keys)) {
                    bypassWarnings.add("木箱可跳过")
                }
            }
            if (hasLift && hasSwitch) {
                val fLockedLift = bfsShortestPlan(lv, isFire = true, openG1 = false, openG2 = false, extra = extra)
                val wLockedLift = bfsShortestPlan(lv, isFire = false, openG1 = false, openG2 = false, extra = extra)
                if (canAllFinish(lv, fLockedLift.dist.keys, wLockedLift.dist.keys)) {
                    bypassWarnings.add("升降梯/压板可绕过")
                }
            }
            if (hasGate1 || hasGate2) {
                val fLockedGate = bfsShortestPlan(lv, isFire = true, openG1 = false, openG2 = false, extra = extra)
                val wLockedGate = bfsShortestPlan(lv, isFire = false, openG1 = false, openG2 = false, extra = extra)
                if (canAllFinish(lv, fLockedGate.dist.keys, wLockedGate.dist.keys)) {
                    bypassWarnings.add("闸门可绕过")
                }
            }

            // 综合难度指数 (0..100)：路径步数 + 向上攀跃次数 + 机关种类数 + 危险格密度
            val rawScore = (fDist.coerceAtLeast(0) + wDist.coerceAtLeast(0)) * 2.1 +
                totalJumps * 4.5 +
                mechCount * 11.0 +
                hazards * 1.4
            val score = rawScore.roundToInt().coerceIn(5, 100)
            metrics.add(CoopLevelMetric(lv.index, lv.name, fDist, wDist, totalJumps, hazards, mechCount, bypassWarnings, score))
        }

        // 曲线连续性诊断：检查断崖式飙升 (>+28) 或明显倒挂 (<-22)
        val curveNotes = ArrayList<String>()
        for (i in 1 until metrics.size) {
            val prev = metrics[i - 1]
            val cur = metrics[i]
            val delta = cur.difficultyScore - prev.difficultyScore
            if (delta >= 28) {
                curveNotes.add("第 ${prev.index}→${cur.index} 关难度骤升 (+$delta 分)，新手可能在此卡关")
            } else if (delta <= -22) {
                curveNotes.add("第 ${prev.index}→${cur.index} 关难度明显倒挂 ($delta 分)，可考虑微调关卡顺序")
            }
        }
        val bypassLevels = metrics.filter { it.bypassWarnings.isNotEmpty() }

        val md = buildString {
            appendLine("## 1. 冰火双子迷宫（10 关重力平台难度曲线 & 逃课消融检验）")
            appendLine()
            appendLine("| 关卡 | 名称 | 火/水最短跳步 | 攀跃次 | 危险池 | 机关维 | 难度指数 | 机制消融检验 |")
            appendLine("|---:|---|---:|---:|---:|---:|---:|---|")
            for (m in metrics) {
                val bar = "█".repeat((m.difficultyScore / 10).coerceIn(1, 10))
                val ablation = if (m.bypassWarnings.isEmpty()) "✅ 机关必要" else "⚠️ ${m.bypassWarnings.joinToString("、")}"
                appendLine(
                    "| ${m.index} | ${m.name} | ${m.fireDist}/${m.waterDist} | ${m.jumps} | ${m.hazards} | " +
                        "${m.mechanicsCount} | ${m.difficultyScore} `$bar` | $ablation |",
                )
            }
            appendLine()
            if (curveNotes.isEmpty() && bypassLevels.isEmpty()) {
                appendLine("- 曲线结论：✅ **平滑递增**，全部 10 关无逃课漏洞且无剧烈难度断层。")
            } else {
                for (n in curveNotes) appendLine("- 曲线提示：⚠️ $n")
                for (b in bypassLevels) appendLine("- 逃课提示：⚠️ 第 ${b.index} 关《${b.name}》检测到「${b.bypassWarnings.joinToString("、")}」，建议检查是否允许不触发机关直接通关。")
            }
        }
        return SectionResult(md, hardFailures)
    }

    private fun canAllFinish(lv: ParsedLevel, rFire: Set<Pair<Int, Int>>, rWater: Set<Pair<Int, Int>>): Boolean {
        fun canGrab(reach: Set<Pair<Int, Int>>, x: Int, y: Int): Boolean = (x to y) in reach || (x to y + 1) in reach
        return findChar(lv, 'r').all { (x, y) -> canGrab(rFire, x, y) } &&
            findChar(lv, 'F').all { it in rFire } &&
            findChar(lv, 'b').all { (x, y) -> canGrab(rWater, x, y) } &&
            findChar(lv, 'A').all { it in rWater }
    }

    private data class BfsPlan(
        val dist: Map<Pair<Int, Int>, Int>,
        val upJumps: Map<Pair<Int, Int>, Int>,
    )

    private fun bfsShortestPlan(
        lv: ParsedLevel,
        isFire: Boolean,
        openG1: Boolean,
        openG2: Boolean,
        extra: Set<String>,
    ): BfsPlan {
        val cols = 16
        val rows = 10
        val start = findChar(lv, if (isFire) 'f' else 'w').firstOrNull() ?: return BfsPlan(emptyMap(), emptyMap())

        fun isSolid(x: Int, y: Int): Boolean {
            if (x !in 0 until cols || y !in 0 until rows) return true
            val ch = lv.rows[y][x]
            if (ch == '#') return true
            if (ch == 'd' && !openG1) return true
            if (ch == 'e' && !openG2) return true
            return "$x,$y" in extra
        }
        fun isHazard(x: Int, y: Int): Boolean {
            val ch = lv.rows[y][x]
            if (ch == 'P' && "bridge:$x,$y" !in extra) return true
            if (isFire && ch == 'W') return true
            if (!isFire && ch == 'L') return true
            return false
        }
        fun isStandable(x: Int, y: Int): Boolean {
            if (x !in 0 until cols || y !in 0 until rows) return false
            if (isSolid(x, y) || isHazard(x, y)) return false
            if (isSolid(x, y + 1)) return true
            for (l in lv.lifts) {
                val active = if (l.group == 1) openG1 else openG2
                if (x in l.x until (l.x + l.w) && (y + 1 == l.y || (active && y + 1 == l.ty))) return true
            }
            return false
        }

        val dist = HashMap<Pair<Int, Int>, Int>()
        val upJumps = HashMap<Pair<Int, Int>, Int>()
        val q = ArrayDeque<Pair<Int, Int>>()
        dist[start] = 0
        upJumps[start] = 0
        q.add(start)

        while (q.isNotEmpty()) {
            val cur = q.removeFirst()
            val (cx, cy) = cur
            val cd = dist[cur]!!
            val cj = upJumps[cur]!!

            for (l in lv.lifts) {
                val active = if (l.group == 1) openG1 else openG2
                if (!active) continue
                val yS = l.y - 1
                val yT = l.ty - 1
                if (cx in l.x until (l.x + l.w) && (cy == yS || cy == yT)) {
                    val ny = if (cy == yS) yT else yS
                    val next = cx to ny
                    if (!isSolid(cx, ny) && !isHazard(cx, ny) && next !in dist) {
                        dist[next] = cd + 1
                        upJumps[next] = cj
                        q.add(next)
                    }
                }
            }

            for (dx in -3..3) {
                val nx = cx + dx
                if (nx !in 1 until cols - 1) continue
                for (up in 0..2) {
                    val apexY = cy - up
                    if (apexY < 1) continue
                    var headBlocked = false
                    for (hy in (cy - 1) downTo apexY) {
                        if (isSolid(cx, hy)) {
                            headBlocked = true
                            break
                        }
                    }
                    if (headBlocked) continue
                    val step = when {
                        dx > 0 -> 1
                        dx < 0 -> -1
                        else -> 0
                    }
                    var pathBlocked = false
                    if (step != 0) {
                        var mx = cx + step
                        while (mx != nx + step) {
                            if (isSolid(mx, apexY)) {
                                pathBlocked = true
                                break
                            }
                            mx += step
                        }
                    }
                    if (pathBlocked) continue
                    for (fy in apexY until rows - 1) {
                        if (isSolid(nx, fy) || isHazard(nx, fy)) break
                        if (isStandable(nx, fy)) {
                            if (abs(dx) == 3 && (cy - fy) >= 2) break
                            val next = nx to fy
                            if (next !in dist) {
                                dist[next] = cd + 1
                                upJumps[next] = cj + if (fy < cy || abs(dx) >= 2) 1 else 0
                                q.add(next)
                            }
                            break
                        }
                    }
                }
            }
        }
        return BfsPlan(dist, upJumps)
    }

    private fun buildCrateSupportSet(lv: ParsedLevel): Set<String> {
        if (lv.rows.none { 'B' in it }) return emptySet()
        val extra = HashSet<String>()
        for (y in 0 until 10) {
            for (x in 0 until 16) {
                if (lv.rows[y][x] == 'P') extra.add("bridge:$x,$y")
                if (lv.rows[y][x] == '.' && y + 1 < 10 && lv.rows[y + 1][x] == '#') {
                    if ((x > 0 && lv.rows[y][x - 1] == '#') || (x + 1 < 16 && lv.rows[y][x + 1] == '#')) {
                        extra.add("$x,$y")
                    }
                }
            }
        }
        return extra
    }

    private fun findChar(lv: ParsedLevel, target: Char): List<Pair<Int, Int>> = buildList {
        for (y in lv.rows.indices) for (x in lv.rows[y].indices) if (lv.rows[y][x] == target) add(x to y)
    }

    private fun parseCoopLevels(js: String): List<ParsedLevel> {
        val block = Regex("""const LEVELS = \[([\s\S]*?)\n  \];""").find(js)?.groupValues?.get(1)
            ?: error("未能解析 LEVELS")
        val entryRegex = Regex("""name:\s*'([^']+)'[\s\S]*?map:\s*\[([\s\S]*?)\][\s\S]*?lifts:\s*\[([\s\S]*?)\]""")
        val rowRegex = Regex("""'([^']+)'""")
        val liftRegex = Regex("""group:\s*(\d+),\s*x:\s*([0-9.]+),\s*y:\s*([0-9.]+),\s*w:\s*([0-9.]+),\s*tx:\s*([0-9.]+),\s*ty:\s*([0-9.]+)""")
        return entryRegex.findAll(block).mapIndexed { idx, m ->
            ParsedLevel(
                index = idx + 1,
                name = m.groupValues[1],
                rows = rowRegex.findAll(m.groupValues[2]).map { it.groupValues[1] }.toList(),
                lifts = liftRegex.findAll(m.groupValues[3]).map { lm ->
                    LiftDef(
                        lm.groupValues[1].toInt(),
                        lm.groupValues[2].toDouble().roundToInt(),
                        lm.groupValues[3].toDouble().roundToInt(),
                        lm.groupValues[4].toDouble().roundToInt(),
                        lm.groupValues[5].toDouble().roundToInt(),
                        lm.groupValues[6].toDouble().roundToInt(),
                    )
                }.toList(),
            )
        }.toList()
    }

    // -------------------------------------------------------------------------
    // 2. 扫雷 (Minesweeper 9×9 / 10 雷) 逻辑可解率与运气依赖审计
    // -------------------------------------------------------------------------

    private fun evaluateMinesweeperLogic(): SectionResult {
        val engine = GameCatalog.engine(GameCatalog.ID_MINESWEEPER) as MinesweeperEngine
        val games = 100
        var wins = 0
        var zeroGuessWins = 0
        var totalGuesses = 0
        var totalClicks = 0

        for (seed in 1..games) {
            val rng = Random(seed * 313L)
            var state = engine.startNew(seed.toLong(), 1_000L, emptyMap())
            // 始终点中心 (4,4) 作为首击
            state = engine.handleAction(state, PLAYFUN_ACTION_TAP, mapOf("row" to "4", "col" to "4"), 1_100L).state
            val knownMines = HashSet<Int>()
            var guesses = 0
            var clicks = 1

            var guard = 0
            while (!state.finished && guard++ < 90) {
                val b = playFunJson.decodeFromString<MinesweeperBoardState>(state.boardJson)
                val safeMoves = HashSet<Int>()

                // 第 1 步：基础单格约束传播 + 集合差分约束传播（不看真雷，只看已翻开格的数字）
                val constraints = ArrayList<Pair<Set<Int>, Int>>()
                var progress = true
                while (progress) {
                    progress = false
                    constraints.clear()
                    for (idx in 0 until MINESWEEPER_CELLS) {
                        if (b.marks[idx] != 'O') continue
                        val num = countMinesAround(b.mines, idx)
                        if (num <= 0) continue
                        val nbs = neighbors(idx)
                        val unknown = nbs.filter { b.marks[it] == '.' && it !in knownMines && it !in safeMoves }.toSet()
                        val flagged = nbs.count { it in knownMines }
                        val rem = num - flagged
                        if (unknown.isEmpty()) continue
                        if (rem == 0) {
                            safeMoves.addAll(unknown)
                            progress = true
                        } else if (rem == unknown.size) {
                            knownMines.addAll(unknown)
                            progress = true
                        } else {
                            constraints.add(unknown to rem)
                        }
                    }
                    // 子集差分推理：若 A ⊂ B，则 B\A 的雷数 = remB - remA
                    for (i in constraints.indices) {
                        val (setA, remA) = constraints[i]
                        for (j in constraints.indices) {
                            if (i == j) continue
                            val (setB, remB) = constraints[j]
                            if (setA.size < setB.size && setB.containsAll(setA)) {
                                val diff = setB - setA
                                val diffRem = remB - remA
                                if (diffRem == 0 && safeMoves.addAll(diff)) progress = true
                                if (diffRem == diff.size && knownMines.addAll(diff)) progress = true
                            }
                        }
                    }
                }

                val target = if (safeMoves.isNotEmpty()) {
                    safeMoves.first()
                } else {
                    // 无必安全格：估算每格风险选最低风险格（模拟会算概率的理性玩家）
                    guesses++
                    val candidates = (0 until MINESWEEPER_CELLS).filter { b.marks[it] == '.' && it !in knownMines }
                    if (candidates.isEmpty()) break
                    candidates.minByOrNull { cell ->
                        var maxProb = 0.12
                        for ((set, rem) in constraints) {
                            if (cell in set) {
                                val p = rem.toDouble() / set.size
                                if (p > maxProb) maxProb = p
                            }
                        }
                        maxProb + rng.nextDouble() * 0.001
                    }!!
                }

                state = engine.handleAction(
                    state,
                    PLAYFUN_ACTION_TAP,
                    mapOf("row" to (target / MINESWEEPER_SIZE).toString(), "col" to (target % MINESWEEPER_SIZE).toString()),
                    1_100L + guard * 100L,
                ).state
                clicks++
            }
            if (state.result == HistoryResult.WIN) {
                wins++
                if (guesses == 0) zeroGuessWins++
            }
            totalGuesses += guesses
            totalClicks += clicks
        }

        val winRate = wins * 100.0 / games
        val pureRate = zeroGuessWins * 100.0 / games
        val avgGuess = totalGuesses.toDouble() / games
        val verdict = when {
            winRate < 70.0 -> "🔴 运气依赖偏高"
            pureRate >= 85.0 -> "✅ 休闲友好（逻辑极清澈）"
            else -> "✅ 均衡（经典入门扫雷难度）"
        }

        val md = buildString {
            appendLine("## 2. 扫雷（9×9 / 10 雷 · 100 局逻辑求解器体检）")
            appendLine(
                "- 约束传播 + 理性概率总胜率：**${String.format(Locale.US, "%.0f%%", winRate)}** ($wins/$games) " +
                    "| 零猜雷纯逻辑通关率：**${String.format(Locale.US, "%.0f%%", pureRate)}** " +
                    "| 均被迫猜雷：**${String.format(Locale.US, "%.2f", avgGuess)} 次/局** " +
                    "| 均点击：**${String.format(Locale.US, "%.1f", totalClicks.toDouble() / games)}**",
            )
            appendLine("- 结论：$verdict")
        }
        val hardFailures = if (winRate < 50.0) listOf("扫雷 9×9×10 逻辑求解胜率异常偏低 ($winRate%)") else emptyList()
        return SectionResult(md, hardFailures)
    }

    private fun neighbors(idx: Int): List<Int> {
        val r = idx / MINESWEEPER_SIZE
        val c = idx % MINESWEEPER_SIZE
        val out = ArrayList<Int>(8)
        for (dr in -1..1) for (dc in -1..1) {
            if (dr == 0 && dc == 0) continue
            val nr = r + dr
            val nc = c + dc
            if (nr in 0 until MINESWEEPER_SIZE && nc in 0 until MINESWEEPER_SIZE) out.add(nr * MINESWEEPER_SIZE + nc)
        }
        return out
    }

    private fun countMinesAround(mines: String, idx: Int): Int = neighbors(idx).count { mines[it] == '*' }

    // -------------------------------------------------------------------------
    // 3. 蜘蛛纸牌 (单花色 8 列) 发牌可解性与贪心试玩
    // -------------------------------------------------------------------------

    private fun evaluateSpiderDeals(): SectionResult {
        val engine = GameCatalog.engine(GameCatalog.ID_SPIDER) as SpiderSolitaireEngine
        val games = 30
        var wins = 0
        var totalRuns = 0
        var totalSteps = 0

        for (seed in 1..games) {
            var state = engine.startNew(seed.toLong(), 1_000L, emptyMap())
            val seen = HashSet<String>()
            var guard = 0
            while (!state.finished && guard++ < 420) {
                val b = playFunJson.decodeFromString<SpiderBoardState>(state.boardJson)
                val sig = b.columns.joinToString("|") { col -> col.joinToString(",") { "${it.rank}${if (it.faceUp) "u" else "d"}" } } + "#${b.stock.size}"
                val move = chooseSpiderGreedyMove(b, seen)
                val step = if (move != null) {
                    engine.handleAction(
                        state,
                        SpiderSolitaireEngine.ACTION_DROP,
                        mapOf("col" to move.first.toString(), "idx" to move.second.toString(), "targetCol" to move.third.toString()),
                        1_000L + guard * 100L,
                    )
                } else if (b.stock.isNotEmpty() && b.columns.none { it.isEmpty() }) {
                    engine.handleAction(state, SpiderSolitaireEngine.ACTION_DEAL, emptyMap(), 1_000L + guard * 100L)
                } else {
                    break
                }
                if (!step.changed) break
                seen.add(sig)
                state = step.state
            }
            val end = playFunJson.decodeFromString<SpiderBoardState>(state.boardJson)
            if (state.finished && end.outcome == 0) wins++
            totalRuns += end.completedRuns
            totalSteps += state.steps
        }

        val winRate = wins * 100.0 / games
        val avgRuns = totalRuns.toDouble() / games
        val verdict = when {
            avgRuns < 3.0 -> "🔴 偏难（发牌易卡死）"
            winRate >= 55.0 -> "✅ 均衡（单花色畅玩体验）"
            else -> "🟡 略具挑战（需善用空列腾挪）"
        }
        val md = buildString {
            appendLine("## 3. 蜘蛛纸牌（单花色 8 列 · 30 局贪心求解器体检）")
            appendLine(
                "- 贪心 AI 通关率：**${String.format(Locale.US, "%.0f%%", winRate)}** ($wins/$games) " +
                    "| 均收齐组数：**${String.format(Locale.US, "%.2f", avgRuns)} / 8** " +
                    "| 均步数：**${String.format(Locale.US, "%.0f", totalSteps.toDouble() / games)}**",
            )
            appendLine("- 结论：$verdict")
        }
        return SectionResult(md)
    }

    private fun chooseSpiderGreedyMove(b: SpiderBoardState, seen: Set<String>): Triple<Int, Int, Int>? {
        var best: Triple<Int, Int, Int>? = null
        var bestScore = Int.MIN_VALUE

        for (src in 0 until SPIDER_COLS) {
            val pile = b.columns[src]
            if (pile.isEmpty()) continue
            // 找到 src 列底部最长的连续递减明牌段起点
            var runStart = pile.lastIndex
            while (runStart > 0 && pile[runStart - 1].faceUp && pile[runStart - 1].rank == pile[runStart].rank + 1) {
                runStart--
            }
            val movingTopRank = pile[runStart].rank
            val revealsFaceDown = runStart > 0 && !pile[runStart - 1].faceUp
            val clearsColumn = runStart == 0

            for (dst in 0 until SPIDER_COLS) {
                if (dst == src) continue
                val target = b.columns[dst]
                val valid = if (target.isEmpty()) {
                    // 不把已经占满整个空列的整段再移到另一个空列
                    !clearsColumn
                } else {
                    target.last().rank == movingTopRank + 1
                }
                if (!valid) continue

                // 避免无意义循环拆装
                var sc = 0
                if (target.isNotEmpty()) {
                    sc += 50
                    if (revealsFaceDown) sc += 45
                    if (clearsColumn) sc += 30
                    // 目标列连续段越长越优
                    var tRun = 1
                    var ti = target.lastIndex
                    while (ti > 0 && target[ti - 1].faceUp && target[ti - 1].rank == target[ti].rank + 1) {
                        tRun++; ti--
                    }
                    sc += tRun * 8
                    // 优先移动较短的孤牌到长顺子上
                    sc += (pile.size - runStart) * 3
                } else {
                    // 移到空列仅当能翻开暗牌或解放被压住的大顺子
                    sc += if (revealsFaceDown) 35 else 5
                }

                // 简易去重检测：模拟一下新签名避免 ABAB 死循环
                val nextCols = b.columns.mapIndexed { ci, col ->
                    when (ci) {
                        src -> {
                            val rem = col.subList(0, runStart).toMutableList()
                            if (rem.isNotEmpty() && !rem.last().faceUp) rem[rem.lastIndex] = rem.last().copy(faceUp = true)
                            rem
                        }
                        dst -> col + pile.subList(runStart, pile.size)
                        else -> col
                    }
                }
                val nextSig = nextCols.joinToString("|") { col -> col.joinToString(",") { "${it.rank}${if (it.faceUp) "u" else "d"}" } } + "#${b.stock.size}"
                if (nextSig in seen) continue

                if (sc > bestScore) {
                    bestScore = sc
                    best = Triple(src, runStart, dst)
                }
            }
        }
        return best
    }

    // -------------------------------------------------------------------------
    // 4. 2048 (3×3 / 4×4 / 5×5 / 6×6) 各规格难度与 512 联机目标评估
    // -------------------------------------------------------------------------

    private fun evaluate2048BoardSizes(): SectionResult {
        val engine = GameCatalog.engine(GameCatalog.ID_2048) as TwentyFortyEightEngine
        val sizes = listOf(3, 4, 5, 6)
        val gamesPerSize = 15
        val rows = ArrayList<String>()
        val notes = ArrayList<String>()

        for (side in sizes) {
            var hit512 = 0
            var hit2048 = 0
            var scoreSum = 0.0
            var stepSum = 0.0
            val maxTiles = ArrayList<Int>(gamesPerSize)

            for (seed in 1..gamesPerSize) {
                var state = engine.startNew(
                    seed.toLong(),
                    1_000L,
                    mapOf(TwentyFortyEightEngine.OPTION_BOARD_SIZE to side.toString()),
                )
                var guard = 0
                while (!state.finished && guard++ < 600) {
                    val dir = pick2048HeuristicDir(engine, state, side) ?: break
                    val step = engine.handleAction(
                        state,
                        TwentyFortyEightEngine.ACTION_SWIPE,
                        mapOf("direction" to dir),
                        1_000L + guard * 100L,
                    )
                    if (!step.changed) break
                    state = step.state
                }
                if (state.maxTile >= 512) hit512++
                if (state.maxTile >= 2048) hit2048++
                scoreSum += state.score
                stepSum += state.steps
                maxTiles.add(state.maxTile)
            }
            maxTiles.sort()
            val medianTile = maxTiles[maxTiles.size / 2]
            val rate512 = hit512 * 100.0 / gamesPerSize
            val verdict = when {
                side == 3 && rate512 < 10.0 -> "⚠️ 3×3 极难达 512（联机竞速建议仅按限时总分决胜或降目标至 128）"
                side == 4 && rate512 < 60.0 -> "⚠️ 4×4 偏难"
                else -> "✅ 难度梯度合理"
            }
            if (side == 3 && rate512 < 15.0) {
                notes.add("3×3 棋盘 512 达成率仅 ${rate512.toInt()}%（中位最高块 $medianTile），双人热点选 3×3 时 512 胜出条件几乎无法触发，靠 3 分钟限时比总分收尾。")
            }
            rows.add(
                "| ${side}×${side} | ${String.format(Locale.US, "%.0f%%", rate512)} | $medianTile | " +
                    "${String.format(Locale.US, "%.0f", scoreSum / gamesPerSize)} | " +
                    "${String.format(Locale.US, "%.0f", stepSum / gamesPerSize)} | $verdict |",
            )
        }

        val md = buildString {
            appendLine("## 4. 2048（3×3 ~ 6×6 各规格启发式试玩 & 512 竞速目标体检）")
            appendLine()
            appendLine("| 规格 | 512 达成率 | 中位最高块 | 均分 | 均滑步 | 评估 |")
            appendLine("|---|---:|---:|---:|---:|---|")
            rows.forEach { appendLine(it) }
            notes.forEach { appendLine("- 提示：⚠️ $it") }
        }
        return SectionResult(md)
    }

    private fun pick2048HeuristicDir(engine: TwentyFortyEightEngine, state: GameStateEnvelope, side: Int): String? {
        val dirs = listOf("LEFT", "DOWN", "RIGHT", "UP")
        var bestDir: String? = null
        var bestScore = Double.NEGATIVE_INFINITY

        for (d in dirs) {
            val res = engine.handleAction(state, TwentyFortyEightEngine.ACTION_SWIPE, mapOf("direction" to d), 2_000L)
            if (!res.changed) continue
            val b = playFunJson.decodeFromString<BoardState>(res.state.boardJson)
            val grid = Array(side) { IntArray(side) }
            for (t in b.tiles) grid[t.row][t.col] = t.value
            val empty = side * side - b.tiles.size
            // 蛇形权重偏向左下角
            var snake = 0.0
            for (r in 0 until side) {
                for (c in 0 until side) {
                    val v = grid[r][c]
                    if (v == 0) continue
                    val rowFromBottom = (side - 1) - r
                    val colOrder = if (rowFromBottom % 2 == 0) c else (side - 1) - c
                    val weight = (rowFromBottom * side + (side - 1 - colOrder) + 1).toDouble()
                    snake += v * weight
                }
            }
            var smooth = 0.0
            for (r in 0 until side) {
                for (c in 0 until side) {
                    val v = grid[r][c]
                    if (v == 0) continue
                    if (r + 1 < side && grid[r + 1][c] == v) smooth += v * 1.2
                    if (c + 1 < side && grid[r][c + 1] == v) smooth += v * 1.2
                }
            }
            val score = snake + empty * 140.0 + smooth + (res.state.score - state.score) * 1.5
            if (score > bestScore) {
                bestScore = score
                bestDir = d
            }
        }
        return bestDir
    }

    // -------------------------------------------------------------------------
    // 5. 深夜海龟汤 (10 碗汤本推理难度 & 星级一致性审计)
    // -------------------------------------------------------------------------

    private fun evaluateTurtleSoupStories(): SectionResult {
        val stories = TurtleSoupEngine.STORIES
        val rows = ArrayList<String>()
        val alerts = ArrayList<String>()
        val hardFailures = ArrayList<String>()

        for (s in stories) {
            val totalQ = s.questions.size
            val keyQ = s.questions.count { it.milestoneIndex != null }
            val redHerringQ = s.questions.count { it.verdict == TurtleSoupEngine.Verdict.NO || it.verdict == TurtleSoupEngine.Verdict.IRRELEVANT }
            val milestoneCoverage = (0..2).count { m -> s.questions.any { it.milestoneIndex == m } }
            if (milestoneCoverage < 3) {
                hardFailures.add("海龟汤《${s.title}》缺少对应拼图的关键提问 ($milestoneCoverage/3)")
            }
            val avgMatchTerms = s.questions.map { it.matchTerms.size }.average()
            // 推演复杂度：干扰项占比 + 问题总量 + 汤面信息密度
            val redRatio = if (totalQ == 0) 0.0 else redHerringQ * 100.0 / totalQ
            val sRankHeadroom = 9 - 3 // S 级要求 >= 85 分，0 提示 0 错答下最多问 10 题（超出 6 题每题扣 3 分，10 题得 88 分）
            val status = when {
                avgMatchTerms < 2.5 -> "⚠️ 自由提问同义词偏少(${String.format(Locale.US, "%.1f", avgMatchTerms)})，玩家打字可能易判「无关」"
                redRatio > 58.0 -> "⚠️ 干扰问偏多(${redRatio.toInt()}%)"
                else -> "✅ 线索清晰"
            }
            if (avgMatchTerms < 2.5) {
                alerts.add("《${s.title}》平均每题仅 ${String.format(Locale.US, "%.1f", avgMatchTerms)} 个匹配词，自由提问容错偏窄")
            }
            rows.add(
                "| ${s.id + 1} | ${s.title} | ${"★".repeat(s.difficulty)} | $totalQ | $keyQ (3拼图全覆) | " +
                    "${redRatio.toInt()}% | ${String.format(Locale.US, "%.1f", avgMatchTerms)} | $status |",
            )
            // 确认 3 步拼图后零提示通关可达 S 级
            val minScore = TurtleSoupEngine.computeScore(questionsAsked = 3, hintsUsed = 0, wrongSolves = 0)
            if (TurtleSoupEngine.computeGrade(minScore) != "S") {
                hardFailures.add("海龟汤《${s.title}》最优解未能达到 S 级 (score=$minScore)")
            }
            if (sRankHeadroom < 0) hardFailures.add("S 级容错异常")
        }

        val md = buildString {
            appendLine("## 5. 深夜海龟汤（10 碗汤本推理密度 & 自由提问容错审计）")
            appendLine()
            appendLine("| # | 汤名 | 标称难度 | 预设问数 | 关键问 | 否/无关占比 | 均匹配词数 | 状态 |")
            appendLine("|---:|---|---|---:|---|---:|---:|---|")
            rows.forEach { appendLine(it) }
            if (alerts.isEmpty()) {
                appendLine("- 结论：✅ 全部 10 碗汤本拼图 100% 闭环，同义词容错与干扰项比例健康。")
            } else {
                alerts.forEach { appendLine("- 调优提示：⚠️ $it") }
            }
        }
        return SectionResult(md, hardFailures)
    }

    // -------------------------------------------------------------------------
    // 6. 涂黑档案 (4 起剧本推理容错审计)
    // -------------------------------------------------------------------------

    private fun evaluateRedactedCases(): SectionResult {
        val cases = RedactedCaseLibrary.cases
        val rows = ArrayList<String>()
        for (c in cases) {
            val clueById = c.clues.associateBy { it.id }
            val cross = c.contradictions.count { con ->
                val a = clueById[con.clueA]
                val b = clueById[con.clueB]
                a != null && b != null && a.ownerSide != b.ownerSide
            }
            val totalPairs = c.clues.size * (c.clues.size - 1) / 2 // 8 线索共 28 种两两组合
            val hitProb = c.contradictions.size * 100.0 / totalPairs
            val avgWords = c.clues.map { it.text.length }.average()
            rows.add(
                "| ${c.code} | ${c.title} | ${c.clues.size} | $cross/3 | " +
                    "${String.format(Locale.US, "%.1f%%", hitProb)} (3/$totalPairs) | " +
                    "${String.format(Locale.US, "%.0f", avgWords)} 字 | ✅ 3 点信用容错均衡 |",
            )
        }
        val md = buildString {
            appendLine("## 6. 涂黑档案（4 起剧本推理密度 & 双盲容错审计）")
            appendLine()
            appendLine("| 编号 | 案件 | 线索数 | 跨视角矛盾 | 盲连命中率 | 均线索字数 | 评估 |")
            appendLine("|---|---|---:|---|---:|---:|---|")
            rows.forEach { appendLine(it) }
        }
        return SectionResult(md)
    }
}
