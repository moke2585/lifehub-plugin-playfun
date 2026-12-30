package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 宝石播棋（Mancala / Kalah 6+1 经典规则）核心引擎。
 *
 * 布局（14 格逆时针环）：
 * - 索引 0..5：先手（下方，红玛瑙阵营）从左到右 6 个小槽；索引 6：先手大宝库（右侧）。
 * - 索引 7..12：后手（上方，青玉阵营）从右到左 6 个小槽；索引 13：后手大宝库（左侧）。
 *
 * 规则：
 * - 每槽初始 4 颗宝石（共 48 颗）。轮到己方时任选一个非空己方小槽，抓起其中全部宝石逆时针逐槽各放 1 颗，跳过对手宝库。
 * - 【末粒连走】：最后一颗宝石恰好落入己方大宝库时，立即获得额外一次行动机会！
 * - 【空槽截胡】：最后一颗宝石落入己方原本为空的小槽，且对面小槽（`12 - lastIdx`）非空时，将这两槽所有宝石一并收入己方宝库！
 * - 【终局扫尾】：当任意一方 6 个小槽全部清空，另一方将自己小槽内剩余宝石全部收入己方宝库，宝库宝石多者胜！
 */
class MancalaEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class Board(
        /** 14 格宝石数量：0..5=P0小槽，6=P0宝库，7..12=P1小槽，13=P1宝库 */
        val pits: List<Int> = INITIAL_PITS,
        /** 当前执方：0 先手（下）/ 1 后手（上） */
        val turn: Int = 0,
        /** -1 进行中 / 0 先手胜 / 1 后手胜 / 2 平局 */
        val outcome: Int = -1,
        val revision: Int = 0,
        val seed: Long = 1L,
        val rngStep: Int = 0,
        /** 最近一步落笔的小槽索引（供前端播撒动画高亮） */
        val lastPit: Int = -1,
        /** 最近一步最后一颗落点（供前端连走/截胡特效） */
        val lastEnd: Int = -1,
        /** 最近一步截胡颗数 */
        val lastCaptured: Int = 0,
        /** 最近一步是否触发额外连走 */
        val lastExtra: Boolean = false,
        val lastToken: String = "",
        val lastEvent: String = "点击下方任意非空木槽逆时针播撒宝石，末粒进宝库可连走！",
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = 6

    override fun boardLabel(boardSize: Int): String = "6+1 凹槽 · 48 宝石"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val board = Board(
            pits = INITIAL_PITS,
            turn = 0,
            seed = seed,
            lastEvent = when (mode) {
                GameMode.SINGLE -> "执下方先手：点选任意木槽播撒，末粒落入右侧宝库可连走！"
                GameMode.LOCAL_2P -> "同屏双人：下方红玛瑙先手，上方青玉后手，轮流播撒宝石"
                GameMode.LAN_2P -> if (localSide == 0) "你执下方先手，请选一槽开始播撒" else "房主执下方先手，请等待对手播撒"
            },
        )
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = 6,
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
        PLAYFUN_ACTION_TAP -> handleSow(state, params, nowMillis)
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
                score = prev.pits[P0_STORE],
                maxTile = prev.pits[P1_STORE],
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

    private fun handleSow(
        state: GameStateEnvelope,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        if (board.outcome >= 0) return GameStepResult(state, changed = false)
        if (state.mode == GameMode.SINGLE && board.turn != 0) return GameStepResult(state, changed = false)
        if (state.mode == GameMode.LAN_2P && board.turn != state.localSide) {
            return GameStepResult(state, changed = false, message = "请等待对手播撒")
        }

        if (params["kind"] != "sow") return GameStepResult(state, changed = false)
        val pit = params["pit"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        val token = "sow:$pit"

        val undoSnapshot = playFunJson.encodeToString(board)
        var next = applyToken(board, token) ?: return GameStepResult(state, changed = false, message = "请选择己方有宝石的凹槽")
        var nextSteps = state.steps + 1

        if (state.mode == GameMode.SINGLE) {
            var guard = 0
            while (next.outcome < 0 && next.turn == 1 && guard++ < 12) {
                val aiPit = chooseAiPit(next) ?: break
                next = applyToken(next, "sow:$aiPit") ?: break
                nextSteps += 1
            }
        }

        return GameStepResult(
            state = state.copy(
                score = next.pits[P0_STORE],
                maxTile = next.pits[P1_STORE],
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
                score = next.pits[P0_STORE],
                maxTile = next.pits[P1_STORE],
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
            rows = 2,
            cols = 6,
            revision = board.revision,
            locked = board.outcome >= 0,
            subtitle = board.lastEvent,
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        return listOf(
            PluginMetric(label = "宝库", value = "${board.pits[P0_STORE]} : ${board.pits[P1_STORE]}"),
            PluginMetric(label = "回合", value = if (board.outcome >= 0) "已结束" else if (board.turn == 0) "红玛瑙" else "青玉"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        return mapOf(
            "mancalaState" to playFunJson.encodeToString(board),
            "mancalaMode" to mode.name.lowercase(),
            "mancalaLocalSide" to state.localSide.toString(),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val p0 = board.pits[P0_STORE]
        val p1 = board.pits[P1_STORE]
        val note = when (state.mode) {
            GameMode.SINGLE -> "单人 AI · 宝库 $p0:$p1"
            GameMode.LOCAL_2P -> "同屏双人 · 宝库 $p0:$p1"
            GameMode.LAN_2P -> "热点联机 · 宝库 $p0:$p1"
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
            boardSize = 6,
            statsKey = STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id }
        val wins = scoped.count { it.result == HistoryResult.WIN }
        val best = scoped.maxOfOrNull { it.score } ?: 0
        return listOf(
            PlayFunStat(BOARD_STAT_WINS, "胜局", wins.toString(), PluginDataTone.POSITIVE),
            PlayFunStat("best_store", "单局最高", "$best 颗"),
            PlayFunStat(BOARD_STAT_PLAYS, "总场次", scoped.size.toString()),
        )
    }

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    fun legalPits(board: Board, side: Int = board.turn): List<Int> {
        val range = if (side == 0) 0..5 else 7..12
        return range.filter { board.pits[it] > 0 }
    }

    fun applyToken(board: Board, token: String): Board? {
        if (board.outcome >= 0 || !token.startsWith("sow:")) return null
        val pit = token.removePrefix("sow:").toIntOrNull() ?: return null
        val side = board.turn
        val validRange = if (side == 0) 0..5 else 7..12
        if (pit !in validRange) return null
        val count = board.pits[pit]
        if (count <= 0) return null

        val pits = board.pits.toMutableList()
        pits[pit] = 0
        val ownStore = if (side == 0) P0_STORE else P1_STORE
        val oppStore = if (side == 0) P1_STORE else P0_STORE

        var idx = pit
        var rem = count
        while (rem > 0) {
            idx = (idx + 1) % TOTAL_PITS
            if (idx == oppStore) continue
            pits[idx] += 1
            rem -= 1
        }

        val lastEnd = idx
        var extraTurn = (lastEnd == ownStore)
        var captured = 0

        // 空槽截胡：末粒落在己方原本为空的小槽，且对面非空
        if (!extraTurn && lastEnd in validRange && pits[lastEnd] == 1) {
            val opposite = 12 - lastEnd
            if (pits[opposite] > 0) {
                captured = pits[opposite] + 1
                pits[ownStore] += captured
                pits[lastEnd] = 0
                pits[opposite] = 0
            }
        }

        // 终局检查：任一方 6 个小槽全空时，另一方扫尾归库
        val p0Empty = (0..5).all { pits[it] == 0 }
        val p1Empty = (7..12).all { pits[it] == 0 }
        var outcome = -1
        if (p0Empty || p1Empty) {
            for (i in 0..5) {
                pits[P0_STORE] += pits[i]
                pits[i] = 0
            }
            for (i in 7..12) {
                pits[P1_STORE] += pits[i]
                pits[i] = 0
            }
            outcome = when {
                pits[P0_STORE] > pits[P1_STORE] -> 0
                pits[P1_STORE] > pits[P0_STORE] -> 1
                else -> 2
            }
            extraTurn = false
        }

        val nextTurn = if (outcome >= 0 || extraTurn) side else 1 - side
        val actorName = if (side == 0) "红玛瑙" else "青玉"
        val pitLabel = if (side == 0) "下 ${pit + 1} 槽" else "上 ${13 - pit} 槽"
        val event = when {
            outcome == 0 -> "终局扫尾！红玛瑙 ${pits[P0_STORE]} : ${pits[P1_STORE]} 获胜！"
            outcome == 1 -> "终局扫尾！青玉 ${pits[P1_STORE]} : ${pits[P0_STORE]} 获胜！"
            outcome == 2 -> "终局扫尾！双方 ${pits[P0_STORE]} : ${pits[P1_STORE]} 握手言和"
            captured > 0 -> "$actorName 播撒 $pitLabel，精准截胡对面共收 $captured 颗宝石！"
            extraTurn -> "$actorName 播撒 $pitLabel，末粒入库触发额外连走！"
            else -> "$actorName 从 $pitLabel 播撒了 $count 颗宝石"
        }

        return board.copy(
            pits = pits.toList(),
            turn = nextTurn,
            outcome = outcome,
            revision = board.revision + 1,
            rngStep = board.rngStep + 1,
            lastPit = pit,
            lastEnd = lastEnd,
            lastCaptured = captured,
            lastExtra = extraTurn,
            lastToken = token,
            lastEvent = event,
        )
    }

    /**
     * 均衡型 2 层前瞻 AI：懂得「末粒入库连走」「空槽截胡」「防对手截胡」，
     * 同时引入适度拟人波动避免变成令休闲玩家绝望的 6 层冷血算法。
     */
    private fun chooseAiPit(board: Board): Int? {
        val legal = legalPits(board, 1)
        if (legal.isEmpty()) return null
        if (legal.size == 1) return legal.first()
        val rng = Random(board.seed * 733L + board.rngStep * 97L + 13L)

        var bestPit = legal.first()
        var bestScore = Double.NEGATIVE_INFINITY
        for (pit in legal) {
            val after = applyToken(board, "sow:$pit") ?: continue
            var sc = evaluateForP1(after)
            if (after.outcome < 0) {
                if (after.turn == 1) {
                    // 连走奖励：再看一步最优连招
                    val follow = legalPits(after, 1).maxOfOrNull { p2 ->
                        applyToken(after, "sow:$p2")?.let { evaluateForP1(it) } ?: -999.0
                    } ?: sc
                    sc = sc * 0.45 + follow * 0.55 + 2.2
                } else {
                    // 看对手一步最狠反击（适度折扣 0.55，留给人类策略反制空间）
                    val worstReply = legalPits(after, 0).minOfOrNull { op ->
                        applyToken(after, "sow:$op")?.let { evaluateForP1(it) } ?: 999.0
                    } ?: sc
                    sc = sc * 0.55 + worstReply * 0.45
                }
            }
            // 适度拟人波动（防 100% 冷血碾压新手，保持 45%~75% 休闲健康对抗区）
            sc += rng.nextDouble() * 6.8
            if (sc > bestScore) {
                bestScore = sc
                bestPit = pit
            }
        }
        return bestPit
    }

    private fun evaluateForP1(b: Board): Double {
        if (b.outcome == 1) return 100.0 + (b.pits[P1_STORE] - b.pits[P0_STORE])
        if (b.outcome == 0) return -100.0 + (b.pits[P1_STORE] - b.pits[P0_STORE])
        val storeDiff = (b.pits[P1_STORE] - b.pits[P0_STORE]) * 3.0
        val sideDiff = ((7..12).sumOf { b.pits[it] } - (0..5).sumOf { b.pits[it] }) * 0.45
        val captureBonus = b.lastCaptured * if (b.turn == 0) 0.8 else 0.0
        return storeDiff + sideDiff + captureBonus
    }

    private fun outcomeResult(outcome: Int, localSide: Int): HistoryResult? = when {
        outcome < 0 -> null
        outcome == 2 -> HistoryResult.FINISHED
        outcome == localSide -> HistoryResult.WIN
        else -> HistoryResult.LOSE
    }

    companion object {
        const val STATS_KEY = "mancala_6"
        const val P0_STORE = 6
        const val P1_STORE = 13
        const val TOTAL_PITS = 14
        val INITIAL_PITS: List<Int> = listOf(4, 4, 4, 4, 4, 4, 0, 4, 4, 4, 4, 4, 4, 0)
    }
}
