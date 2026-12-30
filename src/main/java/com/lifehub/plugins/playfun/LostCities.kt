package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 失落之城（Lost Cities 2 人经典探险卡牌桌游）核心引擎。
 *
 * 规则：
 * - 5 条探险路线（0雪山 / 1雨林 / 2沙漠 / 3火山 / 4深海），共 60 张牌（每色 3 张投资卡 `0` + 9 张数字卡 `2..10`）。
 * - 双方初始各持 8 张手牌，剩余 44 张为摸牌堆；每回合分为两步：
 *   1. 出牌阶段（`play`）：将手牌中 1 张牌打出到对应颜色己方探险列（必须递增，投资卡只能放在数字卡之前），或弃置到中央对应颜色弃牌堆；
 *   2. 摸牌阶段（`draw`）：从摸牌堆顶摸 1 张牌，或捡取任意非空中央弃牌堆顶牌（不可立即捡回刚弃出的同色牌）。
 * - 计分：未开启路线得 0 分；已开启路线得分 = `(数字之和 - 20) × (1 + 投资卡数) + (牌数 ≥ 8 ? 20 : 0)`。
 * - 摸牌堆抽空即终局结算，总分高者胜！
 */
class LostCitiesEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class Board(
        val h0: List<String> = emptyList(),
        val h1: List<String> = emptyList(),
        /** 双方各自 5 条探险路线已出牌（存点数 0=投资, 2..10） */
        val e0: List<List<Int>> = List(SUIT_COUNT) { emptyList() },
        val e1: List<List<Int>> = List(SUIT_COUNT) { emptyList() },
        /** 中央 5 个颜色弃牌堆（末尾为顶牌） */
        val discards: List<List<Int>> = List(SUIT_COUNT) { emptyList() },
        val deck: List<String> = emptyList(),
        val turn: Int = 0,
        /** "play" 出牌 / "draw" 摸牌 */
        val phase: String = PHASE_PLAY,
        /** 本回合刚弃牌的颜色（0..4，不可在同回合捡回）；未弃牌为 -1 */
        val justDiscarded: Int = -1,
        /** -1 进行中 / 0 先手胜 / 1 后手胜 / 2 平局 */
        val outcome: Int = -1,
        val revision: Int = 0,
        val seed: Long = 1L,
        val rngStep: Int = 0,
        val lastToken: String = "",
        val lastEvent: String = "选中一张手牌出发探险或投入弃牌堆，开启路线需先扣 20 分成本！",
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = SUIT_COUNT

    override fun boardLabel(boardSize: Int): String = "5 条路线 · 60 张牌"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val fullDeck = buildDeck().shuffled(Random(seed))
        val h0 = sortHand(fullDeck.subList(0, HAND_SIZE))
        val h1 = sortHand(fullDeck.subList(HAND_SIZE, HAND_SIZE * 2))
        val remDeck = fullDeck.subList(HAND_SIZE * 2, fullDeck.size)
        val board = Board(
            h0 = h0,
            h1 = h1,
            deck = remDeck,
            turn = 0,
            phase = PHASE_PLAY,
            seed = seed,
            lastEvent = when (mode) {
                GameMode.SINGLE -> "先手出牌：选一张手牌开启探险或弃牌，再摸牌补满 8 张"
                GameMode.LOCAL_2P -> "同屏双人：玩家 1 先手出牌，轮流交接手牌探索 5 条秘境"
                GameMode.LAN_2P -> if (localSide == 0) "你执先手，请选一张手牌出牌或弃牌" else "房主先手，请等待对手行动"
            },
        )
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = SUIT_COUNT,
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
            return GameStepResult(state, changed = false, message = "双人热点模式不支持悔牌")
        }
        val prevJson = state.undoJson ?: return GameStepResult(state, changed = false, message = "没有可撤销的步骤")
        val prev = runCatching { playFunJson.decodeFromString<Board>(prevJson) }.getOrNull()
            ?: return GameStepResult(state, changed = false)
        return GameStepResult(
            state = state.copy(
                score = totalScore(prev.e0),
                maxTile = totalScore(prev.e1),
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
            "play" -> "play:${params["card"].orEmpty()}"
            "disc" -> "disc:${params["card"].orEmpty()}"
            "draw" -> "draw:${params["src"].orEmpty()}"
            else -> return GameStepResult(state, changed = false)
        }

        val undoSnapshot = playFunJson.encodeToString(board)
        var next = applyToken(board, token) ?: return GameStepResult(state, changed = false, message = "该牌无法这样打出（路线点数必须递增）")
        var nextSteps = state.steps + 1

        if (state.mode == GameMode.SINGLE) {
            var guard = 0
            while (next.outcome < 0 && next.turn == 1 && guard++ < 4) {
                val aiTok = chooseAiToken(next) ?: break
                next = applyToken(next, aiTok) ?: break
                nextSteps += 1
            }
        }

        return GameStepResult(
            state = state.copy(
                score = totalScore(next.e0),
                maxTile = totalScore(next.e1),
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
                score = totalScore(next.e0),
                maxTile = totalScore(next.e1),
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
            cols = SUIT_COUNT,
            revision = board.revision,
            locked = board.outcome >= 0,
            subtitle = board.lastEvent,
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        return listOf(
            PluginMetric(label = "得分", value = "${totalScore(board.e0)} : ${totalScore(board.e1)}"),
            PluginMetric(label = "余牌", value = "${board.deck.size} 张"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val b = decodeBoard(state)
        // 严格防泄露：LAN 仅发本机手牌；SINGLE 仅发 P0 手牌；LOCAL_2P 仅发当前执方手牌
        val visibleHand = when (mode) {
            GameMode.SINGLE -> b.h0
            GameMode.LAN_2P -> if (state.localSide == 0) b.h0 else b.h1
            GameMode.LOCAL_2P -> if (b.turn == 0) b.h0 else b.h1
        }
        val meta = listOf(
            b.turn,
            b.phase,
            b.deck.size,
            b.justDiscarded,
            b.outcome,
            b.revision,
            mode.name.lowercase(),
            state.localSide,
            totalScore(b.e0),
            totalScore(b.e1),
        ).joinToString(",")
        val e0Str = b.e0.joinToString(";") { it.joinToString(",") }
        val e1Str = b.e1.joinToString(";") { it.joinToString(",") }
        // 每色弃牌堆编码：count:topVal（无则为 空）
        val discStr = b.discards.joinToString(";") { pile ->
            if (pile.isEmpty()) "" else "${pile.size}:${pile.last()}"
        }
        return mapOf(
            "lc_meta" to meta,
            "lc_e0" to e0Str,
            "lc_e1" to e1Str,
            "lc_disc" to discStr,
            "lc_hand" to visibleHand.joinToString(","),
            "lc_event" to b.lastEvent.take(180),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val b = decodeBoard(state)
        val s0 = totalScore(b.e0)
        val s1 = totalScore(b.e1)
        val note = when (state.mode) {
            GameMode.SINGLE -> "单人 AI · 探险分 $s0:$s1"
            GameMode.LOCAL_2P -> "同屏双人 · 探险分 $s0:$s1"
            GameMode.LAN_2P -> "热点联机 · 探险分 $s0:$s1"
        }
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: outcomeResult(b.outcome, state.localSide) ?: HistoryResult.FINISHED,
            score = s0,
            maxTile = s1,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = note,
            boardSize = SUIT_COUNT,
            statsKey = STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id }
        val wins = scoped.count { it.result == HistoryResult.WIN }
        val best = scoped.maxOfOrNull { it.score } ?: 0
        return listOf(
            PlayFunStat(BOARD_STAT_WINS, "胜局", wins.toString(), PluginDataTone.POSITIVE),
            PlayFunStat("best_score", "最高探险分", best.toString()),
            PlayFunStat(BOARD_STAT_PLAYS, "总场次", scoped.size.toString()),
        )
    }

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    fun canPlayToExpedition(exp: List<Int>, value: Int): Boolean {
        if (exp.isEmpty()) return true
        val top = exp.last()
        return if (value == 0) top == 0 else value > top
    }

    fun applyToken(board: Board, token: String): Board? {
        if (board.outcome >= 0) return null
        val side = board.turn
        val actor = if (side == 0) "探险家 1" else "探险家 2"

        if (token.startsWith("play:") || token.startsWith("disc:")) {
            if (board.phase != PHASE_PLAY) return null
            val isPlay = token.startsWith("play:")
            val card = token.substringAfter(":")
            val parsed = parseCard(card) ?: return null
            val (suit, value) = parsed
            val hand = (if (side == 0) board.h0 else board.h1).toMutableList()
            val idx = hand.indexOf(card)
            if (idx < 0) return null
            hand.removeAt(idx)

            val myExps = (if (side == 0) board.e0 else board.e1).map { it.toMutableList() }.toMutableList()
            val nextDisc = board.discards.map { it.toMutableList() }.toMutableList()
            var justDisc = -1
            val cardLabel = "${SUIT_NAMES[suit]}${if (value == 0) "投资" else value.toString()}"

            val event = if (isPlay) {
                if (!canPlayToExpedition(myExps[suit], value)) return null
                myExps[suit].add(value)
                "$actor 将「$cardLabel」派出远征，请摸 1 张牌"
            } else {
                nextDisc[suit].add(value)
                justDisc = suit
                "$actor 弃置「$cardLabel」至中央弃牌堆，请摸 1 张牌"
            }

            return board.copy(
                h0 = if (side == 0) sortHand(hand) else board.h0,
                h1 = if (side == 1) sortHand(hand) else board.h1,
                e0 = if (side == 0) myExps.map { it.toList() } else board.e0,
                e1 = if (side == 1) myExps.map { it.toList() } else board.e1,
                discards = nextDisc.map { it.toList() },
                phase = PHASE_DRAW,
                justDiscarded = justDisc,
                revision = board.revision + 1,
                rngStep = board.rngStep + 1,
                lastToken = token,
                lastEvent = event,
            )
        }

        if (token.startsWith("draw:")) {
            if (board.phase != PHASE_DRAW) return null
            val src = token.removePrefix("draw:")
            val hand = (if (side == 0) board.h0 else board.h1).toMutableList()
            val nextDeck = board.deck.toMutableList()
            val nextDisc = board.discards.map { it.toMutableList() }.toMutableList()
            val drawNote: String

            if (src == "deck") {
                if (nextDeck.isEmpty()) return null
                val drawn = nextDeck.removeAt(0)
                hand.add(drawn)
                drawNote = "$actor 从牌堆摸了一张牌"
            } else {
                val suit = src.toIntOrNull() ?: return null
                if (suit !in 0 until SUIT_COUNT || suit == board.justDiscarded) return null
                if (nextDisc[suit].isEmpty()) return null
                val valDrawn = nextDisc[suit].removeAt(nextDisc[suit].lastIndex)
                hand.add("$suit:$valDrawn")
                drawNote = "$actor 从${SUIT_NAMES[suit]}弃牌堆捡回了「${if (valDrawn == 0) "投资卡" else valDrawn.toString()}」"
            }

            val nextE0 = board.e0
            val nextE1 = board.e1
            val ended = nextDeck.isEmpty()
            val outcome = if (ended) {
                val s0 = totalScore(nextE0)
                val s1 = totalScore(nextE1)
                when {
                    s0 > s1 -> 0
                    s1 > s0 -> 1
                    else -> 2
                }
            } else {
                -1
            }

            val finalEvent = if (ended) {
                val s0 = totalScore(nextE0)
                val s1 = totalScore(nextE1)
                when (outcome) {
                    0 -> "牌堆摸空！探险家 1 以 $s0 : $s1 赢得远征！"
                    1 -> "牌堆摸空！探险家 2 以 $s1 : $s0 赢得远征！"
                    else -> "牌堆摸空！双方以 $s0 分平局收官！"
                }
            } else {
                "$drawNote，轮到${if (side == 0) "探险家 2" else "探险家 1"}出牌"
            }

            return board.copy(
                h0 = if (side == 0) sortHand(hand) else board.h0,
                h1 = if (side == 1) sortHand(hand) else board.h1,
                discards = nextDisc.map { it.toList() },
                deck = nextDeck.toList(),
                turn = if (ended) side else 1 - side,
                phase = PHASE_PLAY,
                justDiscarded = -1,
                outcome = outcome,
                revision = board.revision + 1,
                rngStep = board.rngStep + 1,
                lastToken = token,
                lastEvent = finalEvent,
            )
        }

        return null
    }

    /** 均衡策略 AI：权衡开线成本、投资卡翻倍收益、弃牌防喂对手，带适度拟人容错。 */
    private fun chooseAiToken(board: Board): String? {
        val rng = Random(board.seed * 829L + board.rngStep * 67L)
        if (board.phase == PHASE_DRAW) {
            // 若某色弃牌堆顶牌能直接无缝接在己方已开路线上且点数跨度不大，优先捡回！
            var bestSuit = -1
            var bestGain = 3.5
            for (suit in 0 until SUIT_COUNT) {
                if (suit == board.justDiscarded || board.discards[suit].isEmpty()) continue
                val top = board.discards[suit].last()
                val myExp = board.e1[suit]
                if (myExp.isNotEmpty() && canPlayToExpedition(myExp, top)) {
                    val mult = 1 + myExp.count { it == 0 }
                    val gain = (if (top == 0) 5.0 else top.toDouble() * mult) - (if (board.deck.size < 8 && top < 5) 4.0 else 0.0)
                    if (gain > bestGain) {
                        bestGain = gain
                        bestSuit = suit
                    }
                }
            }
            return if (bestSuit >= 0) "draw:$bestSuit" else "draw:deck"
        }

        val hand = board.h1
        if (hand.isEmpty()) return null
        val deckRem = board.deck.size
        var bestTok = "disc:${hand.first()}"
        var bestScore = Double.NEGATIVE_INFINITY

        for (card in hand.distinct()) {
            val (suit, value) = parseCard(card) ?: continue
            val myExp = board.e1[suit]
            val oppExp = board.e0[suit]
            val sameSuitInHand = hand.mapNotNull { parseCard(it) }.filter { it.first == suit }

            // 1. 评估打出到探险列
            if (canPlayToExpedition(myExp, value)) {
                val sc = if (myExp.isNotEmpty()) {
                    val mult = 1 + myExp.count { it == 0 }
                    val lastVal = myExp.last()
                    val gapPenalty = if (value > 0 && lastVal > 0) (value - lastVal - 1) * 2.2 else 0.0
                    val valueGain = if (value == 0) 6.5 else value * mult * 1.15
                    valueGain - gapPenalty + 12.0
                } else {
                    // 开新路线：看同色手牌潜力 + 余牌是否充裕
                    val handSum = sameSuitInHand.sumOf { it.second }
                    val hasWager = sameSuitInHand.any { it.second == 0 }
                    val needed = if (deckRem >= 22) 13 else if (deckRem >= 12) 17 else 21
                    if (handSum >= needed && (value == 0 || value <= 6)) {
                        (handSum - needed) * 1.4 + (if (value == 0 && handSum >= 18) 6.0 else (8 - value) * 1.2) + 8.0
                    } else {
                        -12.0 - (if (value == 0 && !hasWager) 4.0 else 0.0)
                    }
                } + rng.nextDouble() * 3.6
                if (sc > bestScore) {
                    bestScore = sc
                    bestTok = "play:$card"
                }
            }

            // 2. 评估弃置到中央弃牌堆
            val deadCard = myExp.isNotEmpty() && !canPlayToExpedition(myExp, value)
            val feedsOpp = oppExp.isNotEmpty() && canPlayToExpedition(oppExp, value)
            var discSc = if (deadCard) 14.0 else 1.5
            if (feedsOpp) discSc -= (if (value == 0) 7.0 else value * 1.35)
            if (myExp.isNotEmpty() && canPlayToExpedition(myExp, value)) discSc -= (value * 1.1 + 4.0)
            discSc -= value * 0.35
            discSc += rng.nextDouble() * 3.6
            if (discSc > bestScore) {
                bestScore = discSc
                bestTok = "disc:$card"
            }
        }
        return bestTok
    }

    private fun outcomeResult(outcome: Int, localSide: Int): HistoryResult? = when {
        outcome < 0 -> null
        outcome == 2 -> HistoryResult.FINISHED
        outcome == localSide -> HistoryResult.WIN
        else -> HistoryResult.LOSE
    }

    companion object {
        const val STATS_KEY = "lostcities_5"
        const val SUIT_COUNT = 5
        const val HAND_SIZE = 8
        const val PHASE_PLAY = "play"
        const val PHASE_DRAW = "draw"

        val SUIT_NAMES: List<String> = listOf("雪山", "雨林", "沙漠", "火山", "深海")

        fun buildDeck(): List<String> = buildList(60) {
            for (s in 0 until SUIT_COUNT) {
                repeat(3) { add("$s:0") }
                for (v in 2..10) add("$s:$v")
            }
        }

        fun parseCard(card: String): Pair<Int, Int>? {
            val p = card.split(":")
            if (p.size != 2) return null
            val s = p[0].toIntOrNull() ?: return null
            val v = p[1].toIntOrNull() ?: return null
            if (s !in 0 until SUIT_COUNT || (v != 0 && v !in 2..10)) return null
            return s to v
        }

        fun sortHand(cards: List<String>): List<String> = cards.sortedBy {
            val p = parseCard(it)
            if (p == null) 999 else p.first * 20 + p.second
        }

        fun expeditionScore(cards: List<Int>): Int {
            if (cards.isEmpty()) return 0
            val wagers = cards.count { it == 0 }
            val numSum = cards.sumOf { if (it > 0) it else 0 }
            val base = (numSum - 20) * (1 + wagers)
            val bonus = if (cards.size >= 8) 20 else 0
            return base + bonus
        }

        fun totalScore(exps: List<List<Int>>): Int = exps.sumOf { expeditionScore(it) }
    }
}
