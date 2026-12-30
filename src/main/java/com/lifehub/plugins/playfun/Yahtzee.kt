package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 快艇骰子（Yahtzee 经典 13 项计分卡规则）核心引擎。
 *
 * 规则：
 * - 双方各有 13 项独立计分栏（上区：一点~六点，合计 ≥63 奖 +35 分；下区：三条/四条/葫芦 25/小顺 30/大顺 40/快艇 50/全选）。
 * - 每回合最多掷骰 3 次：第 1 次掷全部 5 颗骰子，后 2 次可锁定任意骰子重掷其余骰子；随时可将当前 5 骰填入任一未填计分栏。
 * - 若已成功填出 50 分快艇，后续再次掷出五同号并合法填分时额外奖励 +50 快艇加分！
 * - 所有骰子均由确定性 `(seed, rngStep)` 生成，双人热点联机只需同步极短 `roll:<holdMask>` 与 `score:<catIdx>` 指令即可 100% 同步。
 */
class YahtzeeEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class Board(
        /** 当前 5 颗骰子点数（1..6；开局/换手未掷为全 0） */
        val dice: List<Int> = listOf(0, 0, 0, 0, 0),
        /** 本回合剩余掷骰次数（3=尚未掷第1次，2/1=可重掷，0=必须选栏填分） */
        val rollsLeft: Int = 3,
        /** P0 13 项计分栏（-1 未填） */
        val s0: List<Int> = List(CAT_COUNT) { -1 },
        /** P1 13 项计分栏（-1 未填） */
        val s1: List<Int> = List(CAT_COUNT) { -1 },
        /** 额外快艇奖分 */
        val yBonus0: Int = 0,
        val yBonus1: Int = 0,
        val turn: Int = 0,
        val seed: Long = 1L,
        val rngStep: Int = 0,
        /** -1 进行中 / 0 先手胜 / 1 后手胜 / 2 平局 */
        val outcome: Int = -1,
        val revision: Int = 0,
        val lastCat: Int = -1,
        val lastToken: String = "",
        val lastEvent: String = "点击「掷骰子」开始第 1 轮，每回合最多可锁定重掷 2 次",
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = CAT_COUNT

    override fun boardLabel(boardSize: Int): String = "5 骰 · 13 项计分卡"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val board = Board(
            seed = seed,
            turn = 0,
            lastEvent = when (mode) {
                GameMode.SINGLE -> "点击「掷骰子」开始挑战，填满 13 项计分卡决胜！"
                GameMode.LOCAL_2P -> "同屏双人：玩家 1 先掷骰，13 轮总分高者获胜"
                GameMode.LAN_2P -> if (localSide == 0) "你先手掷骰，点击「掷骰子」开局" else "房主先手掷骰，请稍候"
            },
        )
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = CAT_COUNT,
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
        PLAYFUN_ACTION_UNDO -> GameStepResult(state, changed = false, message = "快艇骰子不支持撤回已掷骰子")
        PLAYFUN_ACTION_TAP -> handleTapMove(state, params, nowMillis)
        else -> GameStepResult(state, changed = false)
    }

    private fun handleTapMove(
        state: GameStateEnvelope,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        if (board.outcome >= 0) return GameStepResult(state, changed = false)
        if (state.mode == GameMode.SINGLE && board.turn != 0) return GameStepResult(state, changed = false)
        if (state.mode == GameMode.LAN_2P && board.turn != state.localSide) {
            return GameStepResult(state, changed = false, message = "请等待对手掷骰")
        }

        val token = when (params["kind"]) {
            "roll" -> {
                val mask = params["hold"].orEmpty().padEnd(5, '0').take(5)
                "roll:$mask"
            }
            "score" -> {
                val cat = params["cat"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
                "score:$cat"
            }
            else -> return GameStepResult(state, changed = false)
        }

        var next = applyToken(board, token) ?: return GameStepResult(state, changed = false)
        var nextSteps = state.steps + 1

        // 单人模式：玩家填分交出回合后，AI 完整走完自己的 1~3 掷 + 填分
        if (state.mode == GameMode.SINGLE && next.outcome < 0 && next.turn == 1) {
            next = playAiTurn(next)
            nextSteps += 1
        }

        val p0Total = totalScore(next.s0, next.yBonus0)
        val p1Total = totalScore(next.s1, next.yBonus1)
        return GameStepResult(
            state = state.copy(
                score = p0Total,
                maxTile = p1Total,
                steps = nextSteps,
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

    override fun applyRemoteMove(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        if (board.outcome >= 0) return GameStepResult(state, changed = false)
        val next = applyToken(board, token) ?: return GameStepResult(state, changed = false)
        val p0Total = totalScore(next.s0, next.yBonus0)
        val p1Total = totalScore(next.s1, next.yBonus1)
        return GameStepResult(
            state = state.copy(
                score = p0Total,
                maxTile = p1Total,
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
            rows = 1,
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
            PluginMetric(label = "总分", value = "${totalScore(board.s0, board.yBonus0)} : ${totalScore(board.s1, board.yBonus1)}"),
            PluginMetric(label = "进度", value = "${board.s0.count { it >= 0 }}/${CAT_COUNT} 轮"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        return mapOf(
            "yahtzeeState" to playFunJson.encodeToString(board),
            "yahtzeeMode" to mode.name.lowercase(),
            "yahtzeeLocalSide" to state.localSide.toString(),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val p0 = totalScore(board.s0, board.yBonus0)
        val p1 = totalScore(board.s1, board.yBonus1)
        val note = when (state.mode) {
            GameMode.SINGLE -> "单人 AI · 总分 $p0:$p1"
            GameMode.LOCAL_2P -> "同屏双人 · 总分 $p0:$p1"
            GameMode.LAN_2P -> "热点联机 · 总分 $p0:$p1"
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
            boardSize = CAT_COUNT,
            statsKey = STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id }
        val wins = scoped.count { it.result == HistoryResult.WIN }
        val best = scoped.maxOfOrNull { it.score } ?: 0
        return listOf(
            PlayFunStat(BOARD_STAT_WINS, "胜局", wins.toString(), PluginDataTone.POSITIVE),
            PlayFunStat("best_score", "最高分", "$best 分"),
            PlayFunStat(BOARD_STAT_PLAYS, "总场次", scoped.size.toString()),
        )
    }

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    fun applyToken(board: Board, token: String): Board? {
        if (board.outcome >= 0) return null
        val side = board.turn
        val actorName = if (side == 0) "玩家 1" else "玩家 2"

        if (token.startsWith("roll:")) {
            if (board.rollsLeft <= 0) return null
            val rawMask = token.removePrefix("roll:")
            if (rawMask.length != 5 || rawMask.any { it != '0' && it != '1' }) return null
            // 第 1 次掷骰必须全掷
            val effectiveMask = if (board.rollsLeft == 3) "00000" else rawMask
            val rng = Random(board.seed * 1009L + (board.rngStep + 1) * 7919L)
            val newDice = List(5) { i ->
                if (effectiveMask[i] == '1' && board.dice[i] in 1..6) {
                    board.dice[i]
                } else {
                    rng.nextInt(1, 7)
                }
            }
            val nextLeft = board.rollsLeft - 1
            val msg = if (nextLeft > 0) {
                "$actorName 掷出 [${newDice.joinToString(" ")}]，还可重掷 $nextLeft 次或直接填分"
            } else {
                "$actorName 掷出 [${newDice.joinToString(" ")}]，请选择一项计分栏落笔"
            }
            return board.copy(
                dice = newDice,
                rollsLeft = nextLeft,
                rngStep = board.rngStep + 1,
                revision = board.revision + 1,
                lastToken = "roll:$effectiveMask",
                lastEvent = msg,
            )
        }

        if (token.startsWith("score:")) {
            if (board.rollsLeft >= 3 || board.dice.any { it !in 1..6 }) return null
            val cat = token.removePrefix("score:").toIntOrNull() ?: return null
            if (cat !in 0 until CAT_COUNT) return null
            val myScores = (if (side == 0) board.s0 else board.s1).toMutableList()
            if (myScores[cat] >= 0) return null

            val pts = evaluateCategory(board.dice, cat)
            myScores[cat] = pts

            // 额外快艇奖分：已拿过 50 分快艇，且本次又掷出五同号
            var y0 = board.yBonus0
            var y1 = board.yBonus1
            var gotYBonus = false
            val isYahtzeeRoll = board.dice.distinct().size == 1
            if (isYahtzeeRoll && cat != CAT_YAHTZEE && myScores[CAT_YAHTZEE] == 50) {
                if (side == 0) y0 += 50 else y1 += 50
                gotYBonus = true
            }

            val nextS0 = if (side == 0) myScores.toList() else board.s0
            val nextS1 = if (side == 1) myScores.toList() else board.s1

            val allDone = nextS0.none { it < 0 } && nextS1.none { it < 0 }
            val outcome = if (allDone) {
                val t0 = totalScore(nextS0, y0)
                val t1 = totalScore(nextS1, y1)
                when {
                    t0 > t1 -> 0
                    t1 > t0 -> 1
                    else -> 2
                }
            } else {
                -1
            }

            val nextTurn = if (outcome >= 0) side else 1 - side
            val catName = CAT_NAMES[cat]
            val bonusTxt = if (gotYBonus) "（触发快艇加分 +50！）" else ""
            val event = when {
                outcome == 0 -> "13 轮终局！玩家 1 以 ${totalScore(nextS0, y0)} : ${totalScore(nextS1, y1)} 获胜！"
                outcome == 1 -> "13 轮终局！玩家 2 以 ${totalScore(nextS1, y1)} : ${totalScore(nextS0, y0)} 获胜！"
                outcome == 2 -> "13 轮终局！双方 ${totalScore(nextS0, y0)} 分平局！"
                else -> "$actorName 填入「$catName」得 $pts 分$bonusTxt"
            }

            return board.copy(
                dice = if (outcome >= 0) board.dice else listOf(0, 0, 0, 0, 0),
                rollsLeft = if (outcome >= 0) 0 else 3,
                s0 = nextS0,
                s1 = nextS1,
                yBonus0 = y0,
                yBonus1 = y1,
                turn = nextTurn,
                outcome = outcome,
                revision = board.revision + 1,
                lastCat = cat,
                lastToken = token,
                lastEvent = event,
            )
        }

        return null
    }

    /** 单人模式 AI：真实掷骰 1~3 次（锁定高价值组合），再按上区奖励与稀缺度选择计分栏。 */
    private fun playAiTurn(startBoard: Board): Board {
        var b = applyToken(startBoard, "roll:00000") ?: return startBoard
        val rng = Random(b.seed * 313L + b.rngStep * 53L)
        // 拟人节奏：第 1 次重掷总是执行，第 2 次有 25% 见好就收概率，使均分落在 180~195 区间
        val maxRerolls = if (rng.nextInt(4) == 0) 1 else 2
        repeat(maxRerolls) {
            if (b.rollsLeft <= 0) return@repeat
            val hold = chooseAiHoldMask(b.dice, b.s1)
            if (hold == "11111") return@repeat
            b = applyToken(b, "roll:$hold") ?: return@repeat
        }
        val bestCat = chooseAiCategory(b.dice, b.s1, rng)
        return applyToken(b, "score:$bestCat") ?: b
    }

    private fun chooseAiHoldMask(dice: List<Int>, openScores: List<Int>): String {
        val counts = IntArray(7)
        for (d in dice) counts[d]++
        // 已是快艇/大顺/葫芦且对应栏空着：直接全锁
        if (counts.any { it == 5 } && openScores[CAT_YAHTZEE] < 0) return "11111"
        if (openScores[CAT_LARGE_STR] < 0 && evaluateCategory(dice, CAT_LARGE_STR) == 40) return "11111"
        if (openScores[CAT_FULL_HOUSE] < 0 && evaluateCategory(dice, CAT_FULL_HOUSE) == 25) return "11111"

        // 若差 1 颗凑成小顺/大顺且顺子栏还空
        if (openScores[CAT_LARGE_STR] < 0 || openScores[CAT_SMALL_STR] < 0) {
            val uniq = dice.distinct().sorted()
            val bestRun = findLongestConsecutive(uniq)
            if (bestRun.size >= 4) {
                val kept = HashSet<Int>()
                return dice.map { d ->
                    if (d in bestRun && kept.add(d)) '1' else '0'
                }.joinToString("")
            }
        }

        // 否则锁定出现次数最多（并列取点数更高且上区未填）的点数
        var bestFace = 6
        var bestRank = -1
        for (face in 1..6) {
            val c = counts[face]
            if (c == 0) continue
            val upperOpenBonus = if (openScores[face - 1] < 0) 2 else 0
            val rank = c * 10 + face + upperOpenBonus
            if (rank > bestRank) {
                bestRank = rank
                bestFace = face
            }
        }
        return dice.map { if (it == bestFace) '1' else '0' }.joinToString("")
    }

    private fun chooseAiCategory(dice: List<Int>, scores: List<Int>, rng: Random): Int {
        val open = (0 until CAT_COUNT).filter { scores[it] < 0 }
        var bestCat = open.first()
        var bestVal = Double.NEGATIVE_INFINITY
        val upperSoFar = (0..5).sumOf { if (scores[it] >= 0) scores[it] else 0 }

        for (cat in open) {
            val pts = evaluateCategory(dice, cat)
            var v = pts.toDouble()
            // 上区鼓励按 3 颗基准凑满 63 分奖 +35
            if (cat in 0..5) {
                val face = cat + 1
                val par = face * 3
                v += (pts - par) * 0.55
                if (upperSoFar < 63 && upperSoFar + pts >= 63) v += 18.0
            }
            // 不轻易把 0 分浪费在快艇或大顺，优先拿低点上区垫 0
            if (pts == 0) {
                v -= when (cat) {
                    CAT_YAHTZEE -> 14.0
                    CAT_LARGE_STR -> 12.0
                    CAT_SMALL_STR -> 11.0
                    CAT_FULL_HOUSE -> 10.0
                    CAT_FOUR_KIND -> 9.0
                    CAT_THREE_KIND -> 8.0
                    CAT_CHANCE -> 15.0
                    else -> (cat + 1) * 1.4
                }
            }
            // 留一点全选备用，低分时不急着消耗全选
            if (cat == CAT_CHANCE && pts < 19) v -= 6.0
            v += rng.nextDouble() * 5.2
            if (v > bestVal) {
                bestVal = v
                bestCat = cat
            }
        }
        return bestCat
    }

    private fun findLongestConsecutive(sortedUniq: List<Int>): Set<Int> {
        if (sortedUniq.isEmpty()) return emptySet()
        var bestStart = 0
        var bestLen = 1
        var curStart = 0
        var curLen = 1
        for (i in 1 until sortedUniq.size) {
            if (sortedUniq[i] == sortedUniq[i - 1] + 1) {
                curLen++
                if (curLen > bestLen) {
                    bestLen = curLen
                    bestStart = curStart
                }
            } else {
                curStart = i
                curLen = 1
            }
        }
        return sortedUniq.subList(bestStart, bestStart + bestLen).toSet()
    }

    private fun outcomeResult(outcome: Int, localSide: Int): HistoryResult? = when {
        outcome < 0 -> null
        outcome == 2 -> HistoryResult.FINISHED
        outcome == localSide -> HistoryResult.WIN
        else -> HistoryResult.LOSE
    }

    companion object {
        const val STATS_KEY = "yahtzee_13"
        const val CAT_COUNT = 13
        const val CAT_THREE_KIND = 6
        const val CAT_FOUR_KIND = 7
        const val CAT_FULL_HOUSE = 8
        const val CAT_SMALL_STR = 9
        const val CAT_LARGE_STR = 10
        const val CAT_YAHTZEE = 11
        const val CAT_CHANCE = 12

        val CAT_NAMES: List<String> = listOf(
            "一点", "二点", "三点", "四点", "五点", "六点",
            "三条", "四条", "葫芦", "小顺", "大顺", "快艇", "全选",
        )

        fun evaluateCategory(dice: List<Int>, cat: Int): Int {
            if (dice.size != 5 || dice.any { it !in 1..6 }) return 0
            val counts = IntArray(7)
            var sum = 0
            for (d in dice) {
                counts[d]++
                sum += d
            }
            val maxC = counts.max()
            val uniq = dice.toSet()
            return when (cat) {
                in 0..5 -> counts[cat + 1] * (cat + 1)
                CAT_THREE_KIND -> if (maxC >= 3) sum else 0
                CAT_FOUR_KIND -> if (maxC >= 4) sum else 0
                CAT_FULL_HOUSE -> if ((counts.contains(3) && counts.contains(2)) || maxC == 5) 25 else 0
                CAT_SMALL_STR -> {
                    val has4 = listOf(setOf(1, 2, 3, 4), setOf(2, 3, 4, 5), setOf(3, 4, 5, 6)).any { uniq.containsAll(it) }
                    if (has4) 30 else 0
                }
                CAT_LARGE_STR -> {
                    val has5 = uniq == setOf(1, 2, 3, 4, 5) || uniq == setOf(2, 3, 4, 5, 6)
                    if (has5) 40 else 0
                }
                CAT_YAHTZEE -> if (maxC == 5) 50 else 0
                CAT_CHANCE -> sum
                else -> 0
            }
        }

        fun upperSum(scores: List<Int>): Int = (0..5).sumOf { if (scores[it] >= 0) scores[it] else 0 }

        fun upperBonus(scores: List<Int>): Int = if (upperSum(scores) >= 63) 35 else 0

        fun totalScore(scores: List<Int>, yahtzeeBonus: Int): Int =
            scores.sumOf { if (it >= 0) it else 0 } + upperBonus(scores) + yahtzeeBonus
    }
}
