package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 九线奇兵（Battle Line / Schotten Totten 风格双人卡牌策略）核心引擎。
 *
 * 规则：
 * - 战线中央共 9 座石刻界碑，54 张部队牌（6 色 × 1..9 点）+ 6 张精选战术牌（2 统帅 / 2 迷雾 / 1 泥沼 / 1 策反）。
 * - 双方初始各持 7 张部队牌；每回合打 1 张牌到某座未占领界碑（战术牌使用数最多比对手多 1 张），可随时按公开数学证明「夺旗」，再从部队或战术牌堆补 1 张牌。
 * - 阵型强弱：同花顺 > 豹子 > 同花 > 顺子 > 散牌；同级比点数和，平点先凑满者胜（迷雾界碑纯比总点数，泥沼界碑需凑满 4 张）。
 * - 先占领【连续 3 座】或【任意 5 座】界碑者立即获胜！
 */
class BattleLineEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class FlagSlot(
        val p0: List<String> = emptyList(),
        val p1: List<String> = emptyList(),
        val fog: Boolean = false,
        val mud: Boolean = false,
        /** -1 未占领 / 0 先手占领 / 1 后手占领 */
        val owner: Int = -1,
        /** 先凑满所需张数的一方（平点决胜） */
        val firstFull: Int = -1,
    ) {
        fun requiredSize(): Int = if (mud) 4 else 3
    }

    @Serializable
    data class Board(
        val flags: List<FlagSlot> = List(FLAG_COUNT) { FlagSlot() },
        val h0: List<String> = emptyList(),
        val h1: List<String> = emptyList(),
        val troopDeck: List<String> = emptyList(),
        val tacticDeck: List<String> = emptyList(),
        val discard: List<String> = emptyList(),
        val p0Tactics: Int = 0,
        val p1Tactics: Int = 0,
        val turn: Int = 0,
        /** "play" 出牌阶段 / "draw" 抽牌阶段（仅当双牌堆均有余牌时停留在抽牌选择） */
        val phase: String = PHASE_PLAY,
        /** -1 进行中 / 0 先手胜 / 1 后手胜 / 2 平局 */
        val outcome: Int = -1,
        val revision: Int = 0,
        val lastToken: String = "",
        val lastEvent: String = "选一张手牌部署到任意界碑，争夺连续 3 座或任意 5 座界碑",
    )

    data class FormationScore(val tier: Int, val sum: Int) : Comparable<FormationScore> {
        override fun compareTo(other: FormationScore): Int =
            if (tier != other.tier) tier.compareTo(other.tier) else sum.compareTo(other.sum)

        fun label(fog: Boolean): String = if (fog) {
            "迷雾 · $sum 点"
        } else {
            val name = when (tier) {
                TIER_WEDGE -> "同花顺"
                TIER_PHALANX -> "豹子"
                TIER_BATTALION -> "同花"
                TIER_SKIRMISH -> "顺子"
                else -> "散牌"
            }
            "$name · $sum"
        }
    }

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = FLAG_COUNT

    override fun boardLabel(boardSize: Int): String = "9 座界碑"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val rng = Random(seed)
        val allTroops = buildTroopDeck().shuffled(rng)
        val allTactics = buildTacticDeck().shuffled(rng)
        val h0 = allTroops.subList(0, HAND_SIZE).sortedBy { cardSortKey(it) }
        val h1 = allTroops.subList(HAND_SIZE, HAND_SIZE * 2).sortedBy { cardSortKey(it) }
        val remainingTroops = allTroops.subList(HAND_SIZE * 2, allTroops.size)
        val board = Board(
            flags = List(FLAG_COUNT) { FlagSlot() },
            h0 = h0,
            h1 = h1,
            troopDeck = remainingTroops,
            tacticDeck = allTactics,
            turn = 0,
            phase = PHASE_PLAY,
            lastEvent = "轮到先手出牌：选一张部队牌部署到 1–9 号界碑",
        )
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = FLAG_COUNT,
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
        if (action == PLAYFUN_ACTION_TAP) return handlePlay(state, params, nowMillis)
        return GameStepResult(state, changed = false)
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
            return GameStepResult(state, changed = false, message = "请等待对手行动")
        }

        val kind = params["kind"].orEmpty()
        val token = when (kind) {
            "play" -> {
                val card = params["card"].orEmpty()
                val flag = params["flag"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
                "play:$card,$flag"
            }
            "claim" -> {
                val flag = params["flag"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
                "claim:$flag"
            }
            "draw" -> {
                val deck = params["deck"].orEmpty().takeIf { it == "troop" || it == "tactic" }
                    ?: return GameStepResult(state, changed = false)
                "draw:$deck"
            }
            else -> return GameStepResult(state, changed = false)
        }

        val undoSnapshot = playFunJson.encodeToString(board)
        var next = applyToken(board, token)
            ?: return GameStepResult(state, changed = false, message = rejectReason(board, token))
        var nextSteps = state.steps + 1

        if (state.mode == GameMode.SINGLE) {
            var guard = 0
            while (next.outcome < 0 && next.turn == 1 && guard++ < 8) {
                val aiToken = chooseAiToken(next) ?: break
                next = applyToken(next, aiToken) ?: break
                nextSteps += 1
            }
        }

        val finished = next.outcome >= 0
        return GameStepResult(
            state = state.copy(
                score = next.flags.count { it.owner == 0 },
                maxTile = next.flags.count { it.owner == 1 },
                steps = nextSteps,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                finished = finished,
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
        val finished = next.outcome >= 0
        return GameStepResult(
            state = state.copy(
                score = next.flags.count { it.owner == 0 },
                maxTile = next.flags.count { it.owner == 1 },
                steps = state.steps + 1,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                finished = finished,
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
            cols = FLAG_COUNT,
            revision = board.revision,
            locked = board.outcome >= 0,
            subtitle = board.lastEvent,
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        val p0Flags = board.flags.count { it.owner == 0 }
        val p1Flags = board.flags.count { it.owner == 1 }
        return listOf(
            PluginMetric(label = "界碑", value = "$p0Flags : $p1Flags"),
            PluginMetric(label = "余牌", value = "${board.troopDeck.size}+${board.tacticDeck.size}"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        // 联机模式下对敌方手牌做脱敏，保证真实非对称隐藏手牌！
        val sanitized = if (mode == GameMode.LAN_2P) {
            if (state.localSide == 0) {
                board.copy(h1 = List(board.h1.size) { "HIDDEN" })
            } else {
                board.copy(h0 = List(board.h0.size) { "HIDDEN" })
            }
        } else if (mode == GameMode.SINGLE) {
            board.copy(h1 = List(board.h1.size) { "HIDDEN" })
        } else {
            board
        }
        val claimable = (0 until FLAG_COUNT).filter { idx ->
            board.outcome < 0 && canClaimFlag(board, board.turn, idx)
        }
        return mapOf(
            "battlelineState" to playFunJson.encodeToString(sanitized),
            "battlelineMode" to mode.name.lowercase(),
            "battlelineLocalSide" to state.localSide.toString(),
            "battlelineClaimable" to claimable.joinToString(","),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val p0 = board.flags.count { it.owner == 0 }
        val p1 = board.flags.count { it.owner == 1 }
        val note = when (state.mode) {
            GameMode.SINGLE -> "单人 AI · 占领界碑 $p0:$p1"
            GameMode.LOCAL_2P -> "同屏双人 · 占领界碑 $p0:$p1"
            GameMode.LAN_2P -> "热点联机 · 占领界碑 $p0:$p1"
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
            boardSize = FLAG_COUNT,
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
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    private fun rejectReason(board: Board, token: String): String {
        if (token.startsWith("play:")) {
            val parts = token.removePrefix("play:").split(",")
            val card = parts.getOrNull(0).orEmpty()
            if (isTactic(card)) {
                val myT = if (board.turn == 0) board.p0Tactics else board.p1Tactics
                val oppT = if (board.turn == 0) board.p1Tactics else board.p0Tactics
                if (myT > oppT) return "战术牌使用数最多比对手多 1 张"
            }
            return "该界碑无法部署这张牌"
        }
        if (token.startsWith("claim:")) return "该界碑尚未证明必胜，暂不可夺旗"
        return "当前无法执行该操作"
    }

    fun applyToken(board: Board, token: String): Board? {
        if (board.outcome >= 0) return null
        val side = board.turn
        val sideName = if (side == 0) "红方" else "蓝方"

        if (token.startsWith("claim:")) {
            val flagIdx = token.removePrefix("claim:").toIntOrNull() ?: return null
            if (!canClaimFlag(board, side, flagIdx)) return null
            val nextFlags = board.flags.toMutableList()
            nextFlags[flagIdx] = nextFlags[flagIdx].copy(owner = side)
            val outcome = detectOutcome(nextFlags, board.h0, board.h1, board.troopDeck, board.tacticDeck)
            val ev = if (outcome >= 0) {
                "${if (outcome == 0) "红方" else "蓝方"} 攻占第 ${flagIdx + 1} 号界碑，达成胜势！"
            } else {
                "$sideName 成功夺取第 ${flagIdx + 1} 号界碑！"
            }
            return board.copy(
                flags = nextFlags,
                outcome = outcome,
                revision = board.revision + 1,
                lastToken = token,
                lastEvent = ev,
            )
        }

        if (token.startsWith("draw:")) {
            if (board.phase != PHASE_DRAW) return null
            val deckName = token.removePrefix("draw:")
            return performDraw(board, deckName, token)
        }

        if (token.startsWith("play:")) {
            if (board.phase != PHASE_PLAY) return null
            val parts = token.removePrefix("play:").split(",")
            if (parts.size != 2) return null
            val card = parts[0]
            val flagIdx = parts[1].toIntOrNull() ?: return null
            if (flagIdx !in 0 until FLAG_COUNT) return null

            val hand = if (side == 0) board.h0 else board.h1
            if (card !in hand) return null
            val flag = board.flags[flagIdx]
            if (flag.owner >= 0) return null

            var p0Tac = board.p0Tactics
            var p1Tac = board.p1Tactics
            val nextFlags = board.flags.toMutableList()
            val nextDiscard = board.discard.toMutableList()
            var eventText: String

            if (isTactic(card)) {
                val myT = if (side == 0) p0Tac else p1Tac
                val oppT = if (side == 0) p1Tac else p0Tac
                if (myT > oppT) return null
                if (side == 0) p0Tac++ else p1Tac++

                when {
                    card.startsWith("T:L") -> {
                        val myCards = if (side == 0) flag.p0 else flag.p1
                        if (myCards.size >= flag.requiredSize()) return null
                        val updated = myCards + card
                        val fullNow = updated.size >= flag.requiredSize()
                        nextFlags[flagIdx] = if (side == 0) {
                            flag.copy(p0 = updated, firstFull = if (fullNow && flag.firstFull < 0) 0 else flag.firstFull)
                        } else {
                            flag.copy(p1 = updated, firstFull = if (fullNow && flag.firstFull < 0) 1 else flag.firstFull)
                        }
                        eventText = "$sideName 将【统帅】部署到 ${flagIdx + 1} 号界碑"
                    }
                    card.startsWith("T:F") -> {
                        if (flag.fog) return null
                        nextFlags[flagIdx] = flag.copy(fog = true)
                        nextDiscard += card
                        eventText = "$sideName 在 ${flagIdx + 1} 号界碑降下【迷雾】（纯比总点数）"
                    }
                    card.startsWith("T:M") -> {
                        if (flag.mud) return null
                        nextFlags[flagIdx] = flag.copy(mud = true, firstFull = -1)
                        nextDiscard += card
                        eventText = "$sideName 在 ${flagIdx + 1} 号界碑布下【泥沼】（需凑满 4 张）"
                    }
                    card.startsWith("T:D") -> {
                        val oppCards = if (side == 0) flag.p1 else flag.p0
                        if (oppCards.isEmpty()) return null
                        // 策反：移除敌方在该界碑上威胁最大的一张牌（统帅优先，否则最高点数）
                        val removed = oppCards.maxBy { if (it.startsWith("T:L")) 100 else troopRank(it) }
                        val remain = oppCards.toMutableList().apply { remove(removed) }
                        nextFlags[flagIdx] = if (side == 0) {
                            flag.copy(p1 = remain, firstFull = if (flag.firstFull == 1) -1 else flag.firstFull)
                        } else {
                            flag.copy(p0 = remain, firstFull = if (flag.firstFull == 0) -1 else flag.firstFull)
                        }
                        nextDiscard += card
                        nextDiscard += removed
                        eventText = "$sideName 发动【策反】，瓦解了敌方在 ${flagIdx + 1} 号界碑的 ${cardDisplayName(removed)}"
                    }
                    else -> return null
                }
            } else {
                val myCards = if (side == 0) flag.p0 else flag.p1
                if (myCards.size >= flag.requiredSize()) return null
                val updated = myCards + card
                val fullNow = updated.size >= flag.requiredSize()
                nextFlags[flagIdx] = if (side == 0) {
                    flag.copy(p0 = updated, firstFull = if (fullNow && flag.firstFull < 0) 0 else flag.firstFull)
                } else {
                    flag.copy(p1 = updated, firstFull = if (fullNow && flag.firstFull < 0) 1 else flag.firstFull)
                }
                eventText = "$sideName 在 ${flagIdx + 1} 号界碑部署了 ${cardDisplayName(card)}"
            }

            // 自动结算双方均已凑满的界碑，减少机械点击
            for (i in 0 until FLAG_COUNT) {
                val f = nextFlags[i]
                if (f.owner < 0 && f.p0.size >= f.requiredSize() && f.p1.size >= f.requiredSize()) {
                    val s0 = evaluateFormation(f.p0, f.requiredSize(), f.fog)
                    val s1 = evaluateFormation(f.p1, f.requiredSize(), f.fog)
                    val w = when {
                        s0 > s1 -> 0
                        s1 > s0 -> 1
                        else -> if (f.firstFull in 0..1) f.firstFull else side
                    }
                    nextFlags[i] = f.copy(owner = w)
                    eventText += " · ${if (w == 0) "红方" else "蓝方"}攻占 ${i + 1} 号界碑"
                }
            }

            val nextHand = hand.toMutableList().apply { remove(card) }
            val nextH0 = if (side == 0) nextHand else board.h0
            val nextH1 = if (side == 1) nextHand else board.h1

            val immediateOutcome = detectOutcome(nextFlags, nextH0, nextH1, board.troopDeck, board.tacticDeck)
            val afterPlay = board.copy(
                flags = nextFlags,
                h0 = nextH0,
                h1 = nextH1,
                discard = nextDiscard,
                p0Tactics = p0Tac,
                p1Tactics = p1Tac,
                outcome = immediateOutcome,
                revision = board.revision + 1,
                lastToken = token,
                lastEvent = eventText,
            )
            if (immediateOutcome >= 0) return afterPlay

            // 如果双牌堆都还有牌，进入抽牌选择；否则自动补唯一剩余牌堆并换手
            return when {
                afterPlay.troopDeck.isNotEmpty() && afterPlay.tacticDeck.isNotEmpty() -> {
                    afterPlay.copy(phase = PHASE_DRAW, lastEvent = "$eventText · 请选择补抽 1 张部队牌或战术牌")
                }
                afterPlay.troopDeck.isNotEmpty() -> performDraw(afterPlay.copy(phase = PHASE_DRAW), "troop", token)
                afterPlay.tacticDeck.isNotEmpty() -> performDraw(afterPlay.copy(phase = PHASE_DRAW), "tactic", token)
                else -> finishTurn(afterPlay, token)
            }
        }
        return null
    }

    private fun performDraw(board: Board, deckName: String, token: String): Board? {
        val side = board.turn
        val drawn: String
        var nextTroop = board.troopDeck
        var nextTactic = board.tacticDeck
        if (deckName == "troop") {
            if (nextTroop.isEmpty()) return null
            drawn = nextTroop.first()
            nextTroop = nextTroop.drop(1)
        } else {
            if (nextTactic.isEmpty()) return null
            drawn = nextTactic.first()
            nextTactic = nextTactic.drop(1)
        }
        val nextH0 = if (side == 0) (board.h0 + drawn).sortedBy { cardSortKey(it) } else board.h0
        val nextH1 = if (side == 1) (board.h1 + drawn).sortedBy { cardSortKey(it) } else board.h1
        return finishTurn(
            board.copy(
                h0 = nextH0,
                h1 = nextH1,
                troopDeck = nextTroop,
                tacticDeck = nextTactic,
            ),
            token,
        )
    }

    private fun finishTurn(board: Board, token: String): Board {
        val nextTurn = 1 - board.turn
        val outcome = detectOutcome(board.flags, board.h0, board.h1, board.troopDeck, board.tacticDeck)
        val nextLabel = if (nextTurn == 0) "红方" else "蓝方"
        val ev = when {
            outcome == 0 -> "红方赢得本场九线对决！"
            outcome == 1 -> "蓝方赢得本场九线对决！"
            outcome == 2 -> "双方僵持战平！"
            else -> "轮到${nextLabel}行动"
        }
        return board.copy(
            turn = nextTurn,
            phase = PHASE_PLAY,
            outcome = outcome,
            revision = board.revision + 1,
            lastToken = token,
            lastEvent = ev,
        )
    }

    /**
     * 公开数学证明「是否可夺旗」：
     * 仅使用牌桌上已公开打出的牌 + 弃牌堆（不窥探对手私密手牌），计算对手在所有未公开部队牌中
     * 最乐观能拼出的极限阵型；若己方已满阵型严格更强（或同分且己方先凑满），即可立刻合法夺旗！
     */
    fun canClaimFlag(board: Board, side: Int, flagIdx: Int): Boolean {
        if (flagIdx !in 0 until FLAG_COUNT) return false
        val f = board.flags[flagIdx]
        if (f.owner >= 0) return false
        val req = f.requiredSize()
        val myCards = if (side == 0) f.p0 else f.p1
        val oppCards = if (side == 0) f.p1 else f.p0
        if (myCards.size < req) return false

        val myScore = evaluateFormation(myCards, req, f.fog)
        if (oppCards.size >= req) {
            val oppScore = evaluateFormation(oppCards, req, f.fog)
            return myScore > oppScore || (myScore == oppScore && f.firstFull == side)
        }

        val visibleTroops = mutableSetOf<String>()
        board.flags.forEach { slot ->
            slot.p0.filter { !isTactic(it) }.forEach { visibleTroops += it }
            slot.p1.filter { !isTactic(it) }.forEach { visibleTroops += it }
        }
        board.discard.filter { !isTactic(it) }.forEach { visibleTroops += it }
        val unseen = buildTroopDeck().filter { it !in visibleTroops }
        val bestOpp = maxPossibleScore(oppCards, req, f.fog, unseen)
        // 己方已经凑满，对手还未凑满，所以平点时己方先满亦占优
        return myScore >= bestOpp
    }

    private fun maxPossibleScore(
        existing: List<String>,
        req: Int,
        fog: Boolean,
        unseen: List<String>,
    ): FormationScore {
        val need = req - existing.size
        if (need <= 0) return evaluateFormation(existing, req, fog)
        if (unseen.size < need) return FormationScore(0, 0)

        // 迷雾界碑只看总点数：直接取未公开牌中最大的 need 张
        if (fog) {
            val topRanks = unseen.map { troopRank(it) }.sortedDescending().take(need)
            val baseSum = existing.sumOf { if (it.startsWith("T:L")) 9 else troopRank(it) }
            return FormationScore(TIER_HOST, baseSum + topRanks.sum())
        }

        val unseenSet = unseen.toHashSet()
        val fixedTroops = existing.filter { !isTactic(it) }
        val leaderCount = existing.count { it.startsWith("T:L") }

        // 按阵型等级从高到低检查是否存在可行组合（快速且 100% 精确）
        // 1. 同花顺（Wedge）
        var bestWedge = -1
        for (suit in 0 until SUIT_COUNT) {
            if (fixedTroops.any { troopSuit(it) != suit }) continue
            for (high in 9 downTo req) {
                val low = high - req + 1
                val neededRanks = (low..high).toMutableList()
                var ok = true
                for (c in fixedTroops) {
                    val r = troopRank(c)
                    if (!neededRanks.remove(r)) { ok = false; break }
                }
                if (!ok) continue
                val missingAvailable = neededRanks.count { "$suit:$it" in unseenSet }
                if (missingAvailable + leaderCount >= neededRanks.size) {
                    val sum = (low..high).sum()
                    if (sum > bestWedge) bestWedge = sum
                    break
                }
            }
        }
        if (bestWedge > 0) return FormationScore(TIER_WEDGE, bestWedge)

        // 2. 豹子（Phalanx）
        var bestPhalanx = -1
        for (rank in 9 downTo 1) {
            if (fixedTroops.any { troopRank(it) != rank }) continue
            val usedSuits = fixedTroops.map { troopSuit(it) }.toSet()
            val avail = (0 until SUIT_COUNT).count { it !in usedSuits && "$it:$rank" in unseenSet }
            if (avail + leaderCount >= need) {
                bestPhalanx = rank * req
                break
            }
        }
        if (bestPhalanx > 0) return FormationScore(TIER_PHALANX, bestPhalanx)

        // 3. 同花（Battalion）
        var bestFlush = -1
        for (suit in 0 until SUIT_COUNT) {
            if (fixedTroops.any { troopSuit(it) != suit }) continue
            val avail = unseen.filter { troopSuit(it) == suit }.map { troopRank(it) }.sortedDescending()
            if (avail.size >= need) {
                val sum = fixedTroops.sumOf { troopRank(it) } + leaderCount * 9 + avail.take(need).sum()
                if (sum > bestFlush) bestFlush = sum
            }
        }
        if (bestFlush > 0) return FormationScore(TIER_BATTALION, bestFlush)

        // 4. 顺子（Skirmish）
        var bestStraight = -1
        for (high in 9 downTo req) {
            val low = high - req + 1
            val neededRanks = (low..high).toMutableList()
            var ok = true
            for (c in fixedTroops) {
                val r = troopRank(c)
                if (!neededRanks.remove(r)) { ok = false; break }
            }
            if (!ok) continue
            val canFill = neededRanks.count { r -> (0 until SUIT_COUNT).any { s -> "$s:$r" in unseenSet } }
            if (canFill + leaderCount >= neededRanks.size) {
                bestStraight = (low..high).sum()
                break
            }
        }
        if (bestStraight > 0) return FormationScore(TIER_SKIRMISH, bestStraight)

        // 5. 散牌（Host）
        val topRanks = unseen.map { troopRank(it) }.sortedDescending().take(need)
        val baseSum = fixedTroops.sumOf { troopRank(it) } + leaderCount * 9
        return FormationScore(TIER_HOST, baseSum + topRanks.sum())
    }

    private fun detectOutcome(
        flags: List<FlagSlot>,
        h0: List<String>,
        h1: List<String>,
        troopDeck: List<String>,
        tacticDeck: List<String>,
    ): Int {
        for (side in 0..1) {
            if (flags.count { it.owner == side } >= 5) return side
            for (i in 0..FLAG_COUNT - 3) {
                if (flags[i].owner == side && flags[i + 1].owner == side && flags[i + 2].owner == side) return side
            }
        }
        // 极端僵局：双方无牌可打
        if (troopDeck.isEmpty() && tacticDeck.isEmpty() && h0.isEmpty() && h1.isEmpty()) {
            val p0 = flags.count { it.owner == 0 }
            val p1 = flags.count { it.owner == 1 }
            return when {
                p0 > p1 -> 0
                p1 > p0 -> 1
                else -> 2
            }
        }
        return -1
    }

    // ---- 智能单人 AI（优先夺旗 + 拼高阶阵型 + 封锁连三威胁） ----
    private fun chooseAiToken(board: Board): String? {
        if (board.outcome >= 0 || board.turn != 1) return null
        // 1. 先检查是否有已证明必胜的界碑可以直接夺旗
        for (i in 0 until FLAG_COUNT) {
            if (canClaimFlag(board, 1, i)) return "claim:$i"
        }
        if (board.phase == PHASE_DRAW) {
            val preferTactic = board.tacticDeck.isNotEmpty() && board.p1Tactics <= board.p0Tactics && board.h1.none { isTactic(it) }
            return if (preferTactic) "draw:tactic" else if (board.troopDeck.isNotEmpty()) "draw:troop" else "draw:tactic"
        }

        // 2. 评估所有合法出牌（部队牌与战术牌）
        var bestToken: String? = null
        var bestScore = Int.MIN_VALUE
        for (card in board.h1) {
            if (isTactic(card) && board.p1Tactics > board.p0Tactics) continue
            for (flagIdx in 0 until FLAG_COUNT) {
                val f = board.flags[flagIdx]
                if (f.owner >= 0) continue
                val tok = "play:$card,$flagIdx"
                val sim = applyToken(board, tok) ?: continue
                var score = 0
                if (sim.outcome == 1) score += 100000
                // 优先保护连三枢纽（2..6 号中路界碑与对手已占界碑邻位）
                val centerBonus = 12 - kotlin.math.abs(flagIdx - 4) * 2
                score += centerBonus
                if (flagIdx > 0 && board.flags[flagIdx - 1].owner == 1) score += 22
                if (flagIdx < FLAG_COUNT - 1 && board.flags[flagIdx + 1].owner == 1) score += 22
                if (flagIdx > 0 && board.flags[flagIdx - 1].owner == 0) score += 18
                if (flagIdx < FLAG_COUNT - 1 && board.flags[flagIdx + 1].owner == 0) score += 18

                val nf = sim.flags[flagIdx]
                if (nf.owner == 1) score += 420
                else if (nf.owner == 0) score -= 500
                else {
                    val myNew = nf.p1
                    if (!isTactic(card)) {
                        score += evaluatePartialSynergy(myNew, nf.fog)
                        // 避免把大牌浪费在对手已经极强的界碑上
                        if (f.p0.size >= 2 && troopRank(card) >= 7) {
                            val oppPot = evaluatePartialSynergy(f.p0, f.fog)
                            if (oppPot > 80 && myNew.size == 1) score -= 24
                        }
                    } else if (card.startsWith("T:D")) {
                        // 策反专拆对手高点数或 2 张成型的界碑
                        score += f.p0.size * 38 + (f.p0.maxOfOrNull { if (it.startsWith("T:L")) 12 else troopRank(it) } ?: 0) * 6
                    } else if (card.startsWith("T:F")) {
                        // 迷雾专破对手同色/连号小点数牌
                        val oppRanks = f.p0.filter { !isTactic(it) }.map { troopRank(it) }
                        score += if (oppRanks.size >= 2 && oppRanks.average() < 5.5) 75 else -15
                    } else if (card.startsWith("T:L")) {
                        score += if (f.p1.size >= 2) 130 else 35
                    } else {
                        score += if (f.p0.size == 2) 55 else 10
                    }
                }
                if (score > bestScore) {
                    bestScore = score
                    bestToken = tok
                }
            }
        }
        return bestToken
    }

    private fun evaluatePartialSynergy(cards: List<String>, fog: Boolean): Int {
        if (cards.isEmpty()) return 0
        if (cards.size >= 3) {
            val sc = evaluateFormation(cards, cards.size, fog)
            return sc.tier * 65 + sc.sum * 3
        }
        val troops = cards.filter { !isTactic(it) }
        val sum = troops.sumOf { troopRank(it) } + cards.count { it.startsWith("T:L") } * 8
        if (fog || cards.size == 1) return sum * 3
        val sameSuit = troops.map { troopSuit(it) }.distinct().size == 1
        val ranks = troops.map { troopRank(it) }.sorted()
        val sameRank = ranks.distinct().size == 1
        val closeRank = ranks.size == 2 && (ranks[1] - ranks[0]) in 1..2
        var bonus = sum * 3
        if (sameSuit && closeRank) bonus += 92
        else if (sameRank) bonus += 74
        else if (sameSuit) bonus += 44
        else if (closeRank) bonus += 28
        return bonus
    }

    private fun outcomeResult(outcome: Int, localSide: Int): HistoryResult? = when (outcome) {
        0 -> if (localSide == 0) HistoryResult.WIN else HistoryResult.LOSE
        1 -> if (localSide == 1) HistoryResult.WIN else HistoryResult.LOSE
        2 -> HistoryResult.FINISHED
        else -> null
    }

    companion object {
        const val FLAG_COUNT = 9
        const val SUIT_COUNT = 6
        const val HAND_SIZE = 7
        const val PHASE_PLAY = "play"
        const val PHASE_DRAW = "draw"
        const val STATS_KEY = "battleline"

        const val TIER_HOST = 1
        const val TIER_SKIRMISH = 2
        const val TIER_BATTALION = 3
        const val TIER_PHALANX = 4
        const val TIER_WEDGE = 5

        val SUIT_NAMES = listOf("朱红", "钴蓝", "翡翠", "琥珀", "绛紫", "墨铁")

        fun isTactic(card: String): Boolean = card.startsWith("T:")
        fun troopSuit(card: String): Int = card.substringBefore(':').toIntOrNull() ?: 0
        fun troopRank(card: String): Int = card.substringAfter(':').toIntOrNull() ?: 0

        fun buildTroopDeck(): List<String> = buildList {
            for (s in 0 until SUIT_COUNT) {
                for (r in 1..9) add("$s:$r")
            }
        }

        fun buildTacticDeck(): List<String> = listOf("T:L1", "T:L2", "T:F1", "T:F2", "T:M1", "T:D1")

        fun cardSortKey(card: String): Int = if (isTactic(card)) {
            1000 + card.hashCode().and(0xFF)
        } else {
            troopSuit(card) * 20 + troopRank(card)
        }

        fun cardDisplayName(card: String): String = when {
            card.startsWith("T:L") -> "统帅"
            card.startsWith("T:F") -> "迷雾"
            card.startsWith("T:M") -> "泥沼"
            card.startsWith("T:D") -> "策反"
            else -> "${SUIT_NAMES.getOrElse(troopSuit(card)) { "" }}${troopRank(card)}"
        }

        /** 计算完整阵型强弱（支持 3 张常规阵型、4 张泥沼阵型、迷雾纯点数与统帅万能替身）。 */
        fun evaluateFormation(cards: List<String>, requiredSize: Int, fog: Boolean): FormationScore {
            if (cards.isEmpty()) return FormationScore(0, 0)
            val leaders = cards.count { it.startsWith("T:L") }
            val troops = cards.filter { !isTactic(it) }
            if (fog) {
                return FormationScore(TIER_HOST, troops.sumOf { troopRank(it) } + leaders * 9)
            }
            if (leaders == 0) {
                return scoreConcrete(troops.map { troopSuit(it) to troopRank(it) }, requiredSize)
            }
            // 1 或 2 张统帅：遍历所有有效替身组合取最高分（2 张统帅仅尝试关键高值点位，毫秒内完成）
            val base = troops.map { troopSuit(it) to troopRank(it) }
            var best = FormationScore(TIER_HOST, base.sumOf { it.second } + leaders * 9)
            val candidateSuits = (base.map { it.first } + listOf(0, 1)).distinct()
            if (leaders == 1) {
                for (s in candidateSuits) {
                    for (r in 1..9) {
                        val sc = scoreConcrete(base + (s to r), requiredSize)
                        if (sc > best) best = sc
                    }
                }
            } else {
                for (s1 in candidateSuits) {
                    for (r1 in 1..9) {
                        for (s2 in candidateSuits) {
                            for (r2 in r1..9) {
                                val sc = scoreConcrete(base + (s1 to r1) + (s2 to r2), requiredSize)
                                if (sc > best) best = sc
                            }
                        }
                    }
                }
            }
            return best
        }

        private fun scoreConcrete(pairs: List<Pair<Int, Int>>, requiredSize: Int): FormationScore {
            val sum = pairs.sumOf { it.second }
            if (pairs.size < requiredSize) return FormationScore(TIER_HOST, sum)
            val sameSuit = pairs.map { it.first }.distinct().size == 1
            val sortedRanks = pairs.map { it.second }.sorted()
            val sameRank = sortedRanks.distinct().size == 1
            val consecutive = sortedRanks.zipWithNext().all { (a, b) -> b == a + 1 }
            val tier = when {
                sameSuit && consecutive -> TIER_WEDGE
                sameRank -> TIER_PHALANX
                sameSuit -> TIER_BATTALION
                consecutive -> TIER_SKIRMISH
                else -> TIER_HOST
            }
            return FormationScore(tier, sum)
        }
    }
}
