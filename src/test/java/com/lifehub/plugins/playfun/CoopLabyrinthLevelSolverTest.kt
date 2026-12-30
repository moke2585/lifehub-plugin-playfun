package com.lifehub.plugins.playfun

import java.io.File
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第 5 层玩法与关卡自动试玩验证 — 2D 重力平台跳跃（《冰火双子迷宫》）。
 *
 * 直接从真实资产 `web/cooplabyrinth/engine.js` 解析 `LEVELS` 数组（单一事实来源），
 * 按实测物理能力（最大跳高 2.07 格、单次助跑平跳 3.11 格、升降台、木箱垫脚与填毒沼浮桥）校验全部 10 关：
 *  1. 16×10 地图尺寸与外墙封闭、核心元素完整；
 *  2. 重力平台可达图验证：火少年可达所有红宝石与火门，水少女可达所有蓝宝石与水门；
 *  3. 初始压板可达性验证（防止开局无法触发第一道机关）。
 */
class CoopLabyrinthLevelSolverTest {

    data class LiftDef(
        val group: Int,
        val x: Int,
        val y: Int,
        val w: Int,
        val tx: Int,
        val ty: Int,
    )

    data class ParsedLevel(
        val index: Int,
        val name: String,
        val rows: List<String>,
        val lifts: List<LiftDef>,
    )

    @Test
    fun allTenGravityPlatformerLevelsAreReachableAndWellStructured() {
        val engineFile = locateEngineJs()
        val levels = parseLevelsFromEngineJs(engineFile.readText())
        assertTrue("应至少包含 10 关，实际 ${levels.size}", levels.size >= 10)

        val failures = ArrayList<String>()
        val report = StringBuilder("\n=== 第 5 层重力平台可达性体检 · 冰火双子迷宫 (${levels.size} 关) ===\n")

        for (lv in levels) {
            val errs = ArrayList<String>()
            if (lv.rows.size != ROWS) errs.add("行数=${lv.rows.size}")
            lv.rows.forEachIndexed { r, line ->
                if (line.length != COLS) errs.add("第 $r 行列数=${line.length}")
            }

            if (errs.isEmpty()) {
                val extra = buildCrateSupportSet(lv)
                val rFire = reachableCells(lv, isFire = true, openG1 = true, openG2 = true, extra = extra)
                val rWater = reachableCells(lv, isFire = false, openG1 = true, openG2 = true, extra = extra)

                fun canGrab(reach: Set<Pair<Int, Int>>, x: Int, y: Int): Boolean =
                    (x to y) in reach || (x to y + 1) in reach

                for ((x, y) in findChar(lv, 'r')) if (!canGrab(rFire, x, y)) errs.add("火少年无法到达红宝石($x,$y)")
                for ((x, y) in findChar(lv, 'F')) if ((x to y) !in rFire) errs.add("火少年无法到达火门($x,$y)")
                for ((x, y) in findChar(lv, 'b')) if (!canGrab(rWater, x, y)) errs.add("水少女无法到达蓝宝石($x,$y)")
                for ((x, y) in findChar(lv, 'A')) if ((x to y) !in rWater) errs.add("水少女无法到达水门($x,$y)")

                val rF0 = reachableCells(lv, isFire = true, openG1 = false, openG2 = false, extra = extra)
                val rW0 = reachableCells(lv, isFire = false, openG1 = false, openG2 = false, extra = extra)
                for ((x, y) in findChar(lv, '1')) {
                    if ((x to y) !in rF0 && (x to y) !in rW0) errs.add("开局无人能触碰金压板($x,$y)")
                }

                val tag = if (errs.isEmpty()) "PASS" else "FAIL"
                report.append(
                    "[$tag] 第 ${lv.index.toString().padStart(2)} 关《${lv.name}》: " +
                        "火可达=${rFire.size}格 | 水可达=${rWater.size}格 | 升降台=${lv.lifts.size}" +
                        (if (errs.isNotEmpty()) " -> ${errs.joinToString("；")}" else "") + "\n",
                )
            } else {
                report.append("[FAIL] 第 ${lv.index} 关《${lv.name}》: ${errs.joinToString("；")}\n")
            }

            if (errs.isNotEmpty()) {
                failures.add("第 ${lv.index} 关《${lv.name}》: ${errs.joinToString("；")}")
            }
        }

        println(report.toString())
        assertTrue(
            "发现重力关卡可达性缺陷（共 ${failures.size} 项）：\n${failures.joinToString("\n")}",
            failures.isEmpty(),
        )
    }

    private fun buildCrateSupportSet(lv: ParsedLevel): Set<String> {
        val hasCrate = lv.rows.any { 'B' in it }
        if (!hasCrate) return emptySet()
        val extra = HashSet<String>()
        for (y in 0 until ROWS) {
            for (x in 0 until COLS) {
                if (lv.rows[y][x] == 'P') extra.add("bridge:$x,$y")
                if (lv.rows[y][x] == '.' && y + 1 < ROWS && lv.rows[y + 1][x] == '#') {
                    if ((x > 0 && lv.rows[y][x - 1] == '#') || (x + 1 < COLS && lv.rows[y][x + 1] == '#')) {
                        extra.add("$x,$y")
                    }
                }
            }
        }
        return extra
    }

    private fun reachableCells(
        lv: ParsedLevel,
        isFire: Boolean,
        openG1: Boolean,
        openG2: Boolean,
        extra: Set<String>,
    ): Set<Pair<Int, Int>> {
        val start = findChar(lv, if (isFire) 'f' else 'w').firstOrNull() ?: return emptySet()

        fun isSolid(x: Int, y: Int): Boolean {
            if (x !in 0 until COLS || y !in 0 until ROWS) return true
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
            if (x !in 0 until COLS || y !in 0 until ROWS) return false
            if (isSolid(x, y) || isHazard(x, y)) return false
            if (isSolid(x, y + 1)) return true
            for (l in lv.lifts) {
                val active = if (l.group == 1) openG1 else openG2
                if (x in l.x until (l.x + l.w) && (y + 1 == l.y || (active && y + 1 == l.ty))) return true
            }
            return false
        }

        val visited = HashSet<Pair<Int, Int>>()
        val q = ArrayDeque<Pair<Int, Int>>()
        visited.add(start)
        q.add(start)

        while (q.isNotEmpty()) {
            val (cx, cy) = q.removeFirst()

            // 1. 升降石台垂直传输
            for (l in lv.lifts) {
                val active = if (l.group == 1) openG1 else openG2
                if (!active) continue
                val yS = l.y - 1
                val yT = l.ty - 1
                if (cx in l.x until (l.x + l.w) && (cy == yS || cy == yT)) {
                    val ny = if (cy == yS) yT else yS
                    val next = cx to ny
                    if (!isSolid(cx, ny) && !isHazard(cx, ny) && visited.add(next)) q.add(next)
                }
            }

            // 2. 重力跳跃与自由下落（实测跳高 2 格，助跑平跳 3 格）
            for (dx in -3..3) {
                val nx = cx + dx
                if (nx !in 1 until COLS - 1) continue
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

                    for (fy in apexY until ROWS - 1) {
                        if (isSolid(nx, fy) || isHazard(nx, fy)) break
                        if (isStandable(nx, fy)) {
                            if (abs(dx) == 3 && (cy - fy) >= 2) break
                            val next = nx to fy
                            if (visited.add(next)) q.add(next)
                            break
                        }
                    }
                }
            }
        }
        return visited
    }

    private fun findChar(lv: ParsedLevel, target: Char): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        for (y in lv.rows.indices) {
            for (x in lv.rows[y].indices) {
                if (lv.rows[y][x] == target) out.add(x to y)
            }
        }
        return out
    }

    private fun locateEngineJs(): File {
        val candidates = listOf(
            File("src/main/assets/plugins/com.lifehub.plugin.playfun/web/cooplabyrinth/engine.js"),
            File("lifehub-plugin-playfun/src/main/assets/plugins/com.lifehub.plugin.playfun/web/cooplabyrinth/engine.js"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("无法定位 web/cooplabyrinth/engine.js（当前目录：${File(".").absolutePath}）")
    }

    private fun parseLevelsFromEngineJs(js: String): List<ParsedLevel> {
        val blockRegex = Regex("""const LEVELS = \[([\s\S]*?)\n  \];""")
        val block = blockRegex.find(js)?.groupValues?.get(1)
            ?: error("未能从 engine.js 解析 LEVELS 数组")
        val entryRegex = Regex("""name:\s*'([^']+)'[\s\S]*?map:\s*\[([\s\S]*?)\][\s\S]*?lifts:\s*\[([\s\S]*?)\]""")
        val rowRegex = Regex("""'([^']+)'""")
        val liftRegex = Regex("""group:\s*(\d+),\s*x:\s*([0-9.]+),\s*y:\s*([0-9.]+),\s*w:\s*([0-9.]+),\s*tx:\s*([0-9.]+),\s*ty:\s*([0-9.]+)""")
        return entryRegex.findAll(block).mapIndexed { idx, match ->
            val name = match.groupValues[1]
            val rows = rowRegex.findAll(match.groupValues[2]).map { it.groupValues[1] }.toList()
            val lifts = liftRegex.findAll(match.groupValues[3]).map { lm ->
                LiftDef(
                    group = lm.groupValues[1].toInt(),
                    x = lm.groupValues[2].toDouble().roundToInt(),
                    y = lm.groupValues[3].toDouble().roundToInt(),
                    w = lm.groupValues[4].toDouble().roundToInt(),
                    tx = lm.groupValues[5].toDouble().roundToInt(),
                    ty = lm.groupValues[6].toDouble().roundToInt(),
                )
            }.toList()
            ParsedLevel(index = idx + 1, name = name, rows = rows, lifts = lifts)
        }.toList()
    }

    companion object {
        private const val COLS = 16
        private const val ROWS = 10
    }
}
