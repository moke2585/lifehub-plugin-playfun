package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 宝石商途（Splendor 璀璨宝石 2 人经典规则）核心引擎。
 *
 * 规则：
 * - 5 色宝石（0钻石白 / 1蓝宝石 / 2祖母绿 / 3红宝石 / 4玛瑙黑）各 4 枚 + 黄金百搭（5）5 枚。
 * - 3 阶发展卡市场各明置 4 张（共 54 张平衡卡池）+ 3 张贵族板块（+3 声望，每回合自动检查拜访）。
 * - 每回合四选一：
 *   1. `take3:c1,c2,c3`（拿取 1~3 枚不同色宝石，手持总数上限 10 枚）；
 *   2. `take2:c`（该色银行余量 ≥ 4 且手持总数 ≤ 8 时拿取 2 枚同色宝石）；
 *   3. `buy:tier,slot` 或 `buyR:resIdx`（按「卡费 − 永久折扣」支付，不足部分自动以黄金百搭补齐）；
 *   4. `res:tier,slot`（预订 1 张市场卡，上限 3 张，银行有黄金且手持 <10 时获赠 1 枚黄金）。
 * - 任一方声望 ≥ 15 触发本轮补齐（若先手达标，后手仍有最后 1 回合），最终声望高者胜（同分卡少者胜）！
 */
class SplendorEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    data class CardDef(
        val id: Int,
        val tier: Int,
        val bonus: Int,
        val points: Int,
        val cost: List<Int>, // 5 色费用
    )

    data class NobleDef(
        val id: Int,
        val name: String,
        val points: Int,
        val req: List<Int>, // 5 色永久折扣门槛
    )

    @Serializable
    data class PlayerState(
        /** 6 维：0..4 五色宝石 + 5 黄金 */
        val tokens: List<Int> = listOf(0, 0, 0, 0, 0, 0),
        /** 5 维：0..4 永久宝石折扣 */
        val bonuses: List<Int> = listOf(0, 0, 0, 0, 0),
        val points: Int = 0,
        val boughtCount: Int = 0,
        val reserved: List<Int> = emptyList(),
        val nobles: List<Int> = emptyList(),
    ) {
        fun tokenSum(): Int = tokens.sum()
    }

    @Serializable
    data class Board(
        val bank: List<Int> = INITIAL_BANK,
        /** 3 阶各自明置 4 槽（-1 为空） */
        val m1: List<Int> = emptyList(),
        val m2: List<Int> = emptyList(),
        val m3: List<Int> = emptyList(),
        val d1: List<Int> = emptyList(),
        val d2: List<Int> = emptyList(),
        val d3: List<Int> = emptyList(),
        val nobles: List<Int> = emptyList(),
        val p0: PlayerState = PlayerState(),
        val p1: PlayerState = PlayerState(),
        val turn: Int = 0,
        val finalRound: Boolean = false,
        /** -1 进行中 / 0 先手胜 / 1 后手胜 / 2 平局 */
        val outcome: Int = -1,
        val revision: Int = 0,
        val seed: Long = 1L,
        val rngStep: Int = 0,
        val lastToken: String = "",
        val lastEvent: String = "拿取宝石筹码或购买发展卡累积折扣，率先达成 15 声望获胜！",
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = TARGET_POINTS

    override fun boardLabel(boardSize: Int): String = "15 声望制 · 3 阶市场"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val rng = Random(seed)
        val t1 = CARDS.filter { it.tier == 1 }.map { it.id }.shuffled(rng)
        val t2 = CARDS.filter { it.tier == 2 }.map { it.id }.shuffled(rng)
        val t3 = CARDS.filter { it.tier == 3 }.map { it.id }.shuffled(rng)
        val selectedNobles = NOBLES.map { it.id }.shuffled(rng).take(3)

        val board = Board(
            bank = INITIAL_BANK,
            m1 = t1.take(4),
            m2 = t2.take(4),
            m3 = t3.take(4),
            d1 = t1.drop(4),
            d2 = t2.drop(4),
            d3 = t3.drop(4),
            nobles = selectedNobles,
            turn = 0,
            seed = seed,
            lastEvent = when (mode) {
                GameMode.SINGLE -> "执先手：点选宝石筹码领取，或点击发展卡购买/预订，先达 15 声望胜！"
                GameMode.LOCAL_2P -> "同屏双人：商会 1 先手，比拼宝石引擎率先达成 15 声望"
                GameMode.LAN_2P -> if (localSide == 0) "你执先手，请领取宝石或购买发展卡" else "房主执先手，请等待对手操作"
            },
        )
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = TARGET_POINTS,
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
        PLAYFUN_ACTION_TAP -> handleTapMove(state, params, nowMillis)
        else -> GameStepResult(state, changed = false)
    }

    private fun handleUndo(state: GameStateEnvelope, nowMillis: Long): GameStepResult {
        if (state.mode == GameMode.LAN_2P) {
            return GameStepResult(state, changed = false, message = "双人热点模式不支持悔步")
        }
        val prevJson = state.undoJson ?: return GameStepResult(state, changed = false, message = "没有可撤销的步骤")
        val prev = runCatching { playFunJson.decodeFromString<Board>(prevJson) }.getOrNull()
            ?: return GameStepResult(state, changed = false)
        return GameStepResult(
            state = state.copy(
                score = prev.p0.points,
                maxTile = prev.p1.points,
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
            return GameStepResult(state, changed = false, message = "请等待对手行动")
        }

        val token = when (params["kind"]) {
            "take3" -> "take3:${params["colors"].orEmpty()}"
            "take2" -> "take2:${params["color"].orEmpty()}"
            "buy" -> "buy:${params["tier"].orEmpty()},${params["slot"].orEmpty()}"
            "buyR" -> "buyR:${params["idx"].orEmpty()}"
            "res" -> "res:${params["tier"].orEmpty()},${params["slot"].orEmpty()}"
            else -> return GameStepResult(state, changed = false)
        }

        val undoSnapshot = playFunJson.encodeToString(board)
        var next = applyToken(board, token) ?: return GameStepResult(state, changed = false, message = "当前资源不足或不符合拿取规则")
        var nextSteps = state.steps + 1

        if (state.mode == GameMode.SINGLE && next.outcome < 0 && next.turn == 1) {
            val aiTok = chooseAiToken(next)
            if (aiTok != null) {
                next = applyToken(next, aiTok) ?: next
                nextSteps += 1
            }
        }

        return GameStepResult(
            state = state.copy(
                score = next.p0.points,
                maxTile = next.p1.points,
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
                score = next.p0.points,
                maxTile = next.p1.points,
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
            rows = 3,
            cols = 4,
            revision = board.revision,
            locked = board.outcome >= 0,
            subtitle = board.lastEvent,
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val b = decodeBoard(state)
        return listOf(
            PluginMetric(label = "声望", value = "${b.p0.points} : ${b.p1.points}"),
            PluginMetric(label = "目标", value = "$TARGET_POINTS 分"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val b = decodeBoard(state)
        fun encodeP(p: PlayerState): String = listOf(
            p.points.toString(),
            p.tokens.joinToString(","),
            p.bonuses.joinToString(","),
            p.boughtCount.toString(),
            p.reserved.joinToString(","),
            p.nobles.joinToString(","),
        ).joinToString("|")
        return mapOf(
            "sp_meta" to "${b.turn},${b.outcome},${b.revision},${mode.name.lowercase()},${state.localSide},${if (b.finalRound) 1 else 0}",
            "sp_bank" to "${b.bank.joinToString(",")}|${b.d1.size},${b.d2.size},${b.d3.size}|${b.nobles.joinToString(",")}",
            "sp_mkt" to "${b.m1.joinToString(",")}|${b.m2.joinToString(",")}|${b.m3.joinToString(",")}",
            "sp_p0" to encodeP(b.p0),
            "sp_p1" to encodeP(b.p1),
            "sp_event" to b.lastEvent.take(180),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val b = decodeBoard(state)
        val note = when (state.mode) {
            GameMode.SINGLE -> "单人 AI · 声望 ${b.p0.points}:${b.p1.points}"
            GameMode.LOCAL_2P -> "同屏双人 · 声望 ${b.p0.points}:${b.p1.points}"
            GameMode.LAN_2P -> "热点联机 · 声望 ${b.p0.points}:${b.p1.points}"
        }
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: outcomeResult(b.outcome, state.localSide) ?: HistoryResult.FINISHED,
            score = b.p0.points,
            maxTile = b.p1.points,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = note,
            boardSize = TARGET_POINTS,
            statsKey = STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id }
        val wins = scoped.count { it.result == HistoryResult.WIN }
        val best = scoped.maxOfOrNull { it.score } ?: 0
        return listOf(
            PlayFunStat(BOARD_STAT_WINS, "胜局", wins.toString(), PluginDataTone.POSITIVE),
            PlayFunStat("best_prestige", "最高声望", "$best 分"),
            PlayFunStat(BOARD_STAT_PLAYS, "总场次", scoped.size.toString()),
        )
    }

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    fun canAfford(p: PlayerState, card: CardDef): Boolean {
        var goldNeeded = 0
        for (c in 0 until GEM_COLORS) {
            val net = (card.cost[c] - p.bonuses[c]).coerceAtLeast(0)
            if (p.tokens[c] < net) goldNeeded += (net - p.tokens[c])
        }
        return goldNeeded <= p.tokens[GOLD_IDX]
    }

    fun applyToken(board: Board, token: String): Board? {
        if (board.outcome >= 0) return null
        val side = board.turn
        val actor = if (side == 0) "商会 1" else "商会 2"
        val cur = if (side == 0) board.p0 else board.p1
        val bank = board.bank.toMutableList()
        val m1 = board.m1.toMutableList()
        val m2 = board.m2.toMutableList()
        val m3 = board.m3.toMutableList()
        val d1 = board.d1.toMutableList()
        val d2 = board.d2.toMutableList()
        val d3 = board.d3.toMutableList()
        var nextP = cur
        val eventBase: String

        when {
            token.startsWith("take3:") -> {
                val cols = token.removePrefix("take3:").split(",").mapNotNull { it.toIntOrNull() }
                if (cols.isEmpty() || cols.size > 3 || cols.distinct().size != cols.size) return null
                if (cols.any { it !in 0 until GEM_COLORS || bank[it] <= 0 }) return null
                val toks = cur.tokens.toMutableList()
                for (c in cols) {
                    bank[c] -= 1
                    toks[c] += 1
                }
                // 超出 10 枚上限时，自动将非本次拿取的富余筹码退回银行，永不发生 10 筹码死锁
                var overflow = toks.sum() - MAX_TOKENS
                while (overflow > 0) {
                    val dropColor = (0 until GEM_COLORS)
                        .filter { toks[it] > 0 && it !in cols }
                        .maxByOrNull { toks[it] }
                        ?: (0 until GEM_COLORS).filter { toks[it] > 0 }.maxByOrNull { toks[it] }
                        ?: break
                    toks[dropColor] -= 1
                    bank[dropColor] += 1
                    overflow--
                }
                nextP = cur.copy(tokens = toks)
                eventBase = "$actor 领取了 ${cols.joinToString("·") { GEM_NAMES[it] }}"
            }

            token.startsWith("take2:") -> {
                val c = token.removePrefix("take2:").toIntOrNull() ?: return null
                if (c !in 0 until GEM_COLORS || bank[c] < 4) return null
                val toks = cur.tokens.toMutableList()
                bank[c] -= 2
                toks[c] += 2
                var overflow = toks.sum() - MAX_TOKENS
                while (overflow > 0) {
                    val dropColor = (0 until GEM_COLORS)
                        .filter { toks[it] > 0 && it != c }
                        .maxByOrNull { toks[it] }
                        ?: break
                    toks[dropColor] -= 1
                    bank[dropColor] += 1
                    overflow--
                }
                nextP = cur.copy(tokens = toks)
                eventBase = "$actor 双倍领取了 2 枚${GEM_NAMES[c]}"
            }

            token.startsWith("buy:") || token.startsWith("buyR:") -> {
                val cardId: Int
                if (token.startsWith("buy:")) {
                    val parts = token.removePrefix("buy:").split(",")
                    if (parts.size != 2) return null
                    val tier = parts[0].toIntOrNull() ?: return null
                    val slot = parts[1].toIntOrNull() ?: return null
                    val row = when (tier) {
                        1 -> m1
                        2 -> m2
                        3 -> m3
                        else -> return null
                    }
                    val deck = when (tier) {
                        1 -> d1
                        2 -> d2
                        else -> d3
                    }
                    if (slot !in row.indices || row[slot] < 0) return null
                    cardId = row[slot]
                    val card = CARD_MAP[cardId] ?: return null
                    if (!canAfford(cur, card)) return null
                    row[slot] = if (deck.isNotEmpty()) deck.removeAt(0) else -1
                } else {
                    val rIdx = token.removePrefix("buyR:").toIntOrNull() ?: return null
                    if (rIdx !in cur.reserved.indices) return null
                    cardId = cur.reserved[rIdx]
                    val card = CARD_MAP[cardId] ?: return null
                    if (!canAfford(cur, card)) return null
                    val newRes = cur.reserved.toMutableList().apply { removeAt(rIdx) }
                    nextP = nextP.copy(reserved = newRes)
                }
                val card = CARD_MAP[cardId] ?: return null
                val toks = nextP.tokens.toMutableList()
                val bons = nextP.bonuses.toMutableList()
                var goldUsed = 0
                for (c in 0 until GEM_COLORS) {
                    val net = (card.cost[c] - bons[c]).coerceAtLeast(0)
                    val payGem = minOf(toks[c], net)
                    toks[c] -= payGem
                    bank[c] += payGem
                    goldUsed += (net - payGem)
                }
                toks[GOLD_IDX] -= goldUsed
                bank[GOLD_IDX] += goldUsed
                bons[card.bonus] += 1
                nextP = nextP.copy(
                    tokens = toks,
                    bonuses = bons,
                    points = nextP.points + card.points,
                    boughtCount = nextP.boughtCount + 1,
                )
                val ptTxt = if (card.points > 0) "（+${card.points}声望）" else ""
                eventBase = "$actor 购入 ${card.tier}阶${GEM_NAMES[card.bonus]}发展卡$ptTxt"
            }

            token.startsWith("res:") -> {
                if (cur.reserved.size >= MAX_RESERVED) return null
                val parts = token.removePrefix("res:").split(",")
                if (parts.size != 2) return null
                val tier = parts[0].toIntOrNull() ?: return null
                val slot = parts[1].toIntOrNull() ?: return null
                val row = when (tier) {
                    1 -> m1
                    2 -> m2
                    3 -> m3
                    else -> return null
                }
                val deck = when (tier) {
                    1 -> d1
                    2 -> d2
                    else -> d3
                }
                if (slot !in row.indices || row[slot] < 0) return null
                val cardId = row[slot]
                row[slot] = if (deck.isNotEmpty()) deck.removeAt(0) else -1
                val toks = cur.tokens.toMutableList()
                var gotGold = false
                if (bank[GOLD_IDX] > 0 && cur.tokenSum() < MAX_TOKENS) {
                    bank[GOLD_IDX] -= 1
                    toks[GOLD_IDX] += 1
                    gotGold = true
                }
                nextP = cur.copy(tokens = toks, reserved = cur.reserved + cardId)
                eventBase = "$actor 预订了 1 张 ${tier}阶发展卡" + if (gotGold) "并获赠 1 枚黄金" else ""
            }

            else -> return null
        }

        // 自动检查贵族拜访（每回合最多 1 位）
        val remNobles = board.nobles.toMutableList()
        var nobleNote = ""
        val visitId = remNobles.firstOrNull { nId ->
            val n = NOBLE_MAP[nId]
            n != null && (0 until GEM_COLORS).all { nextP.bonuses[it] >= n.req[it] }
        }
        if (visitId != null) {
            val n = NOBLE_MAP[visitId]!!
            remNobles.remove(visitId)
            nextP = nextP.copy(points = nextP.points + n.points, nobles = nextP.nobles + visitId)
            nobleNote = " · 贵族「${n.name}」来访 +${n.points}声望！"
        }

        val nextP0 = if (side == 0) nextP else board.p0
        val nextP1 = if (side == 1) nextP else board.p1
        val triggeredFinal = board.finalRound || nextP.points >= TARGET_POINTS
        // 若已触发终局且刚结束的是后手(side==1)回合，立刻结算
        var outcome = -1
        if (triggeredFinal && side == 1) {
            outcome = when {
                nextP0.points > nextP1.points -> 0
                nextP1.points > nextP0.points -> 1
                nextP0.boughtCount < nextP1.boughtCount -> 0
                nextP1.boughtCount < nextP0.boughtCount -> 1
                else -> 2
            }
        }
        val finalEvent = when {
            outcome == 0 -> "商途终局！商会 1 以 ${nextP0.points} : ${nextP1.points} 声望夺魁！"
            outcome == 1 -> "商途终局！商会 2 以 ${nextP1.points} : ${nextP0.points} 声望夺魁！"
            outcome == 2 -> "商途终局！双方 ${nextP0.points} 声望平分秋色！"
            triggeredFinal && side == 0 -> "$eventBase$nobleNote · 触发终局，商会 2 迎最后 1 回合！"
            else -> "$eventBase$nobleNote"
        }

        return board.copy(
            bank = bank.toList(),
            m1 = m1.toList(),
            m2 = m2.toList(),
            m3 = m3.toList(),
            d1 = d1.toList(),
            d2 = d2.toList(),
            d3 = d3.toList(),
            nobles = remNobles.toList(),
            p0 = nextP0,
            p1 = nextP1,
            turn = if (outcome >= 0) side else 1 - side,
            finalRound = triggeredFinal,
            outcome = outcome,
            revision = board.revision + 1,
            rngStep = board.rngStep + 1,
            lastToken = token,
            lastEvent = finalEvent,
        )
    }

    /** 均衡引擎构建 AI：优先购买高性价比/高声望卡，否则瞄准可达目标卡精准拿取筹码，带适度拟人波动。 */
    private fun chooseAiToken(board: Board): String? {
        val ai = board.p1
        val rng = Random(board.seed * 643L + board.rngStep * 71L)

        // 1. 尝试购买已预订或市场上买得起的最优卡
        val buyOptions = ArrayList<Pair<Double, String>>()
        ai.reserved.forEachIndexed { rIdx, cid ->
            val card = CARD_MAP[cid] ?: return@forEachIndexed
            if (canAfford(ai, card)) {
                buyOptions.add((card.points * 12.0 + 9.0 + nobleSynergy(board, ai, card.bonus) + rng.nextDouble() * 3.0) to "buyR:$rIdx")
            }
        }
        val markets = listOf(1 to board.m1, 2 to board.m2, 3 to board.m3)
        for ((tier, row) in markets) {
            row.forEachIndexed { slot, cid ->
                val card = CARD_MAP[cid] ?: return@forEachIndexed
                if (canAfford(ai, card)) {
                    val engineBonus = if (ai.boughtCount < 6) 6.5 else 3.0
                    val sc = card.points * 11.5 + engineBonus + nobleSynergy(board, ai, card.bonus) - card.cost.sum() * 0.2 + rng.nextDouble() * 3.5
                    buyOptions.add(sc to "buy:$tier,$slot")
                }
            }
        }
        if (buyOptions.isNotEmpty()) {
            return buyOptions.maxByOrNull { it.first }!!.second
        }

        // 2. 选一张距离最近的目标卡来引导拿取宝石
        val allVisible = markets.flatMap { (t, row) -> row.mapIndexedNotNull { s, cid -> CARD_MAP[cid]?.let { Triple(t, s, it) } } }
        val targetCard = allVisible.minByOrNull { (_, _, card) ->
            val deficit = (0 until GEM_COLORS).sumOf { c -> (card.cost[c] - ai.bonuses[c] - ai.tokens[c]).coerceAtLeast(0) }
            deficit * 2.2 - card.points * 0.85 + rng.nextDouble() * 1.4
        }

        val availColors = (0 until GEM_COLORS).filter { board.bank[it] > 0 }
        if (availColors.isNotEmpty()) {
            val ranked = availColors.sortedByDescending { c ->
                val need = targetCard?.third?.let { (it.cost[c] - ai.bonuses[c] - ai.tokens[c]).coerceAtLeast(0) } ?: 0
                need * 10.0 + nobleSynergy(board, ai, c) + rng.nextDouble() * 2.2
            }
            val topColor = ranked.first()
            val topNeed = targetCard?.third?.let { (it.cost[topColor] - ai.bonuses[topColor] - ai.tokens[topColor]).coerceAtLeast(0) } ?: 0
            if (topNeed >= 2 && board.bank[topColor] >= 4 && (ranked.size < 3 || rng.nextInt(3) == 0)) {
                return "take2:$topColor"
            }
            val take = ranked.take(minOf(3, ranked.size))
            return "take3:${take.joinToString(",")}"
        }

        // 兜底预订
        if (ai.reserved.size < MAX_RESERVED && targetCard != null) {
            return "res:${targetCard.first},${targetCard.second}"
        }
        return null
    }

    private fun nobleSynergy(board: Board, p: PlayerState, color: Int): Double {
        var bonus = 0.0
        for (nId in board.nobles) {
            val n = NOBLE_MAP[nId] ?: continue
            if (p.bonuses[color] < n.req[color]) bonus += 2.6
        }
        return bonus
    }

    private fun outcomeResult(outcome: Int, localSide: Int): HistoryResult? = when {
        outcome < 0 -> null
        outcome == 2 -> HistoryResult.FINISHED
        outcome == localSide -> HistoryResult.WIN
        else -> HistoryResult.LOSE
    }

    companion object {
        const val STATS_KEY = "splendor_15"
        const val GEM_COLORS = 5
        const val GOLD_IDX = 5
        const val MAX_TOKENS = 10
        const val MAX_RESERVED = 3
        const val TARGET_POINTS = 15

        val INITIAL_BANK: List<Int> = listOf(4, 4, 4, 4, 4, 5)
        val GEM_NAMES: List<String> = listOf("钻石", "蓝宝石", "祖母绿", "红宝石", "玛瑙", "黄金")

        /** 54 张平衡发展卡池（ID 0..53，与前端 web/splendor/cards.js 完全同源）。 */
        val CARDS: List<CardDef> = listOf(
            // Tier 1 (24 张: 0..23)
            CardDef(0, 1, 0, 0, listOf(0, 1, 1, 1, 1)),
            CardDef(1, 1, 0, 0, listOf(0, 2, 1, 0, 0)),
            CardDef(2, 1, 0, 0, listOf(0, 0, 2, 0, 2)),
            CardDef(3, 1, 0, 1, listOf(0, 0, 4, 0, 0)),
            CardDef(4, 1, 0, 0, listOf(0, 1, 2, 1, 1)),
            CardDef(5, 1, 1, 0, listOf(1, 0, 1, 1, 1)),
            CardDef(6, 1, 1, 0, listOf(1, 0, 0, 0, 2)),
            CardDef(7, 1, 1, 0, listOf(0, 0, 2, 0, 2)),
            CardDef(8, 1, 1, 1, listOf(0, 0, 0, 4, 0)),
            CardDef(9, 1, 1, 0, listOf(1, 0, 2, 2, 0)),
            CardDef(10, 1, 2, 0, listOf(1, 1, 0, 1, 1)),
            CardDef(11, 1, 2, 0, listOf(2, 1, 0, 0, 0)),
            CardDef(12, 1, 2, 0, listOf(0, 2, 0, 2, 0)),
            CardDef(13, 1, 2, 1, listOf(0, 0, 0, 0, 4)),
            CardDef(14, 1, 2, 0, listOf(1, 1, 0, 2, 1)),
            CardDef(15, 1, 3, 0, listOf(1, 1, 1, 0, 1)),
            CardDef(16, 1, 3, 0, listOf(0, 2, 1, 0, 0)),
            CardDef(17, 1, 3, 0, listOf(2, 0, 0, 2, 0)),
            CardDef(18, 1, 3, 1, listOf(4, 0, 0, 0, 0)),
            CardDef(19, 1, 3, 0, listOf(2, 1, 1, 0, 1)),
            CardDef(20, 1, 4, 0, listOf(1, 1, 1, 1, 0)),
            CardDef(21, 1, 4, 0, listOf(0, 0, 2, 1, 0)),
            CardDef(22, 1, 4, 1, listOf(0, 4, 0, 0, 0)),
            CardDef(23, 1, 4, 0, listOf(0, 2, 2, 1, 0)),

            // Tier 2 (18 张: 24..41)
            CardDef(24, 2, 0, 1, listOf(0, 0, 3, 2, 2)),
            CardDef(25, 2, 0, 2, listOf(0, 0, 1, 4, 2)),
            CardDef(26, 2, 0, 2, listOf(0, 0, 0, 5, 0)),
            CardDef(27, 2, 0, 3, listOf(6, 0, 0, 0, 0)),
            CardDef(28, 2, 1, 1, listOf(0, 2, 2, 3, 0)),
            CardDef(29, 2, 1, 2, listOf(2, 0, 0, 1, 4)),
            CardDef(30, 2, 1, 2, listOf(0, 5, 0, 0, 0)),
            CardDef(31, 2, 1, 3, listOf(0, 6, 0, 0, 0)),
            CardDef(32, 2, 2, 1, listOf(3, 0, 2, 2, 0)),
            CardDef(33, 2, 2, 2, listOf(4, 2, 0, 0, 1)),
            CardDef(34, 2, 2, 2, listOf(0, 0, 5, 0, 0)),
            CardDef(35, 2, 2, 3, listOf(0, 0, 6, 0, 0)),
            CardDef(36, 2, 3, 1, listOf(2, 0, 0, 2, 3)),
            CardDef(37, 2, 3, 2, listOf(1, 4, 2, 0, 0)),
            CardDef(38, 2, 3, 3, listOf(0, 0, 0, 6, 0)),
            CardDef(39, 2, 4, 1, listOf(3, 2, 2, 0, 0)),
            CardDef(40, 2, 4, 2, listOf(0, 1, 4, 2, 0)),
            CardDef(41, 2, 4, 3, listOf(0, 0, 0, 0, 6)),

            // Tier 3 (12 张: 42..53)
            CardDef(42, 3, 0, 3, listOf(0, 3, 3, 5, 3)),
            CardDef(43, 3, 0, 4, listOf(0, 0, 0, 0, 7)),
            CardDef(44, 3, 0, 5, listOf(3, 0, 0, 0, 7)),
            CardDef(45, 3, 1, 3, listOf(3, 0, 3, 3, 5)),
            CardDef(46, 3, 1, 4, listOf(7, 0, 0, 0, 0)),
            CardDef(47, 3, 1, 5, listOf(7, 3, 0, 0, 0)),
            CardDef(48, 3, 2, 3, listOf(5, 3, 0, 3, 3)),
            CardDef(49, 3, 2, 4, listOf(0, 7, 0, 0, 0)),
            CardDef(50, 3, 3, 4, listOf(0, 0, 7, 0, 0)),
            CardDef(51, 3, 3, 5, listOf(0, 0, 7, 3, 0)),
            CardDef(52, 3, 4, 4, listOf(0, 0, 0, 7, 0)),
            CardDef(53, 3, 4, 5, listOf(0, 0, 0, 7, 3)),
        )

        val CARD_MAP: Map<Int, CardDef> = CARDS.associateBy { it.id }

        val NOBLES: List<NobleDef> = listOf(
            NobleDef(0, "美第奇公爵", 3, listOf(4, 4, 0, 0, 0)),
            NobleDef(1, "伊莎贝拉女王", 3, listOf(0, 4, 4, 0, 0)),
            NobleDef(2, "红衣主教", 3, listOf(0, 0, 4, 4, 0)),
            NobleDef(3, "威尼斯总督", 3, listOf(0, 0, 0, 4, 4)),
            NobleDef(4, "安特卫普商王", 3, listOf(4, 0, 0, 0, 4)),
            NobleDef(5, "翡翠女爵", 3, listOf(3, 3, 3, 0, 0)),
            NobleDef(6, "黑曜石伯爵", 3, listOf(0, 0, 3, 3, 3)),
            NobleDef(7, "丝路使节", 3, listOf(3, 0, 0, 3, 3)),
        )

        val NOBLE_MAP: Map<Int, NobleDef> = NOBLES.associateBy { it.id }
    }
}
