package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlin.math.abs
import kotlin.random.Random

/**
 * 《盲表读秒》（Blind Chronometer）核心引擎。
 *
 * 玩法：设定目标秒数（如 3.00 秒），启动后表盘迅速合上黄铜盲闸，玩家凭内心默数按下停表键，
 * 揭晓精确到 0.001 秒（1ms）的偏差，比谁最接近目标时间！
 *
 * 三种模式：
 * - [GameMode.SINGLE]：单人挑战——支持 3s/5s/7s/10s/自定义单靶与 5 轮阶梯赛，内置标准/全盲/干扰三档难度。
 * - [GameMode.LOCAL_2P]：同屏双人面对面抢停——双方各守一端物理按压键，先后停表互不剧透，全停后同屏开闸揭晓误差，五轮决胜！
 * - [GameMode.LAN_2P]：双人热点联机——共享相同 5 轮目标秒数，各自盲按提交，双端未提交前互不可见成绩，5 轮后按胜局（平局比总误差）决胜！
 */
class BlindClockEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class RoundRecord(
        val targetMs: Int,
        /** -1 表示该方尚未提交本轮成绩 */
        val p0ActualMs: Int = -1,
        val p1ActualMs: Int = -1,
    ) {
        val bothDone: Boolean get() = p0ActualMs >= 0 && p1ActualMs >= 0
        val p0ErrMs: Int get() = if (p0ActualMs >= 0) abs(p0ActualMs - targetMs) else -1
        val p1ErrMs: Int get() = if (p1ActualMs >= 0) abs(p1ActualMs - targetMs) else -1

        /** -1 未决 / 0 房主胜 / 1 搭档胜 / 2 平手 */
        fun winner(): Int {
            if (!bothDone) return -1
            return when {
                p0ErrMs < p1ErrMs -> 0
                p1ErrMs < p0ErrMs -> 1
                else -> 2
            }
        }
    }

    @Serializable
    data class Board(
        val playMode: String = MODE_LOCAL_2P,
        val rounds: List<RoundRecord> = emptyList(),
        val currentRound: Int = 0,
        val revision: Int = 0,
        val lastToken: String = "",
        val lastEvent: String = "设定好目标秒数，合闸后凭心算按下停表键",
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = TOTAL_ROUNDS

    override fun boardLabel(boardSize: Int): String = "$TOTAL_ROUNDS 轮盲表竞准"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val playMode = when (mode) {
            GameMode.SINGLE -> MODE_SINGLE
            GameMode.LOCAL_2P -> MODE_LOCAL_2P
            GameMode.LAN_2P -> MODE_LAN_2P
        }
        val targets = generateTargets(seed)
        val rounds = targets.map { RoundRecord(targetMs = it) }
        val welcome = when (mode) {
            GameMode.SINGLE -> "选择目标时间或阶梯五轮赛，合闸后心算读秒精准停表"
            GameMode.LOCAL_2P -> "同屏双人盲按：红蓝各守一端，各自停表互不剧透，五轮决胜"
            GameMode.LAN_2P -> "双人热点 5 轮盲表赛开始！第 1 轮目标 ${formatSec(targets.first())} 秒"
        }
        val board = Board(
            playMode = playMode,
            rounds = rounds,
            currentRound = 0,
            lastEvent = welcome,
        )
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = TOTAL_ROUNDS,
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
        if (action == PLAYFUN_ACTION_TAP) {
            val token = params["token"].orEmpty().trim()
            if (token.isBlank()) return GameStepResult(state, changed = false)
            return applyToken(state, token, nowMillis, isRemote = false)
        }
        return GameStepResult(state, changed = false)
    }

    override fun applyRemoteMove(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
    ): GameStepResult = applyToken(state, token.trim(), nowMillis, isRemote = true)

    override fun lastMoveToken(state: GameStateEnvelope): String? =
        decodeBoard(state).lastToken.takeIf { it.isNotBlank() }

    private fun applyToken(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
        isRemote: Boolean,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        if (!token.startsWith("stop:")) return GameStepResult(state, changed = false)

        // stop:<roundIdx>:<actualMs>
        val parts = token.removePrefix("stop:").split(":")
        if (parts.size != 2) return GameStepResult(state, changed = false)
        val rIdx = parts[0].toIntOrNull() ?: return GameStepResult(state, changed = false)
        val actualMs = parts[1].toIntOrNull()?.coerceIn(0, 60_000) ?: return GameStepResult(state, changed = false)
        if (rIdx !in board.rounds.indices || rIdx != board.currentRound) {
            return GameStepResult(state, changed = false, message = "请按当前轮次提交成绩")
        }

        val actorSide = if (state.mode == GameMode.LAN_2P) {
            if (isRemote) 1 - state.localSide else state.localSide
        } else {
            0
        }
        val cur = board.rounds[rIdx]
        val already = if (actorSide == 0) cur.p0ActualMs >= 0 else cur.p1ActualMs >= 0
        if (already) return GameStepResult(state, changed = false, message = "本轮已锁表，等待对手停表")

        val updatedRound = if (actorSide == 0) {
            cur.copy(p0ActualMs = actualMs)
        } else {
            cur.copy(p1ActualMs = actualMs)
        }
        val nextRounds = board.rounds.toMutableList().apply { set(rIdx, updatedRound) }

        val elapsed = accumulateElapsedMs(state, nowMillis)
        if (updatedRound.bothDone) {
            val w = updatedRound.winner()
            val roundMsg = when (w) {
                0 -> "第 ${rIdx + 1} 轮揭晓：房主更准（±${updatedRound.p0ErrMs}ms vs ±${updatedRound.p1ErrMs}ms）"
                1 -> "第 ${rIdx + 1} 轮揭晓：搭档更准（±${updatedRound.p1ErrMs}ms vs ±${updatedRound.p0ErrMs}ms）"
                else -> "第 ${rIdx + 1} 轮完全打平（±${updatedRound.p0ErrMs}ms）！"
            }
            val nextIdx = rIdx + 1
            val allDone = nextIdx >= nextRounds.size
            val nextBoard = board.copy(
                rounds = nextRounds,
                currentRound = if (allDone) rIdx else nextIdx,
                revision = board.revision + 1,
                lastToken = token,
                lastEvent = roundMsg,
            )
            if (allDone) {
                val p0Wins = nextRounds.count { it.winner() == 0 }
                val p1Wins = nextRounds.count { it.winner() == 1 }
                val p0TotalErr = nextRounds.sumOf { it.p0ErrMs }
                val p1TotalErr = nextRounds.sumOf { it.p1ErrMs }
                val myWins = if (state.localSide == 0) p0Wins else p1Wins
                val oppWins = if (state.localSide == 0) p1Wins else p0Wins
                val myErr = if (state.localSide == 0) p0TotalErr else p1TotalErr
                val oppErr = if (state.localSide == 0) p1TotalErr else p0TotalErr
                val result = when {
                    myWins > oppWins -> HistoryResult.WIN
                    myWins < oppWins -> HistoryResult.LOSE
                    myErr < oppErr -> HistoryResult.WIN
                    myErr > oppErr -> HistoryResult.LOSE
                    else -> HistoryResult.FINISHED
                }
                val finalBoard = nextBoard.copy(
                    lastEvent = "5 轮盲表赛结束！胜局 $p0Wins:$p1Wins · 总误差 ${p0TotalErr}ms vs ${p1TotalErr}ms",
                )
                return GameStepResult(
                    state = state.copy(
                        steps = state.steps + 1,
                        score = myErr,
                        maxTile = oppErr,
                        finished = true,
                        result = result,
                        elapsedMs = elapsed,
                        lastActiveAt = nowMillis,
                        boardJson = playFunJson.encodeToString(finalBoard),
                    ),
                    changed = true,
                    message = finalBoard.lastEvent,
                )
            }
            return GameStepResult(
                state = state.copy(
                    steps = state.steps + 1,
                    score = nextRounds.filter { it.bothDone }.sumOf { if (state.localSide == 0) it.p0ErrMs else it.p1ErrMs },
                    elapsedMs = elapsed,
                    lastActiveAt = nowMillis,
                    boardJson = playFunJson.encodeToString(nextBoard),
                ),
                changed = true,
            )
        } else {
            val waitMsg = if (actorSide == state.localSide) {
                "第 ${rIdx + 1} 轮你已锁表（${formatSec(actualMs)}s），等待对手停表后同时开闸…"
            } else {
                "对手已完成第 ${rIdx + 1} 轮锁表（成绩保密），轮到你挑战！"
            }
            val nextBoard = board.copy(
                rounds = nextRounds,
                revision = board.revision + 1,
                lastToken = token,
                lastEvent = waitMsg,
            )
            return GameStepResult(
                state = state.copy(
                    steps = state.steps + 1,
                    elapsedMs = elapsed,
                    lastActiveAt = nowMillis,
                    boardJson = playFunJson.encodeToString(nextBoard),
                ),
                changed = true,
            )
        }
    }

    override fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData {
        val board = decodeBoard(state)
        return PluginMotionBoardData(
            rows = 1,
            cols = 1,
            revision = board.revision,
            locked = state.finished,
            subtitle = board.lastEvent,
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        val p0Wins = board.rounds.count { it.winner() == 0 }
        val p1Wins = board.rounds.count { it.winner() == 1 }
        return listOf(
            PluginMetric(
                label = "模式",
                value = when (state.mode) {
                    GameMode.SINGLE -> "单人挑战"
                    GameMode.LOCAL_2P -> "同屏抢停"
                    GameMode.LAN_2P -> "热点联机"
                },
            ),
            PluginMetric(label = "轮次", value = "${(board.currentRound + 1).coerceAtMost(board.rounds.size)} / ${board.rounds.size}"),
            PluginMetric(label = "胜局", value = "$p0Wins : $p1Wins"),
        )
    }

    /**
     * 下发给 WebStage 的状态字段：
     * 安全边界：在 LAN_2P 模式下，某轮尚未双端都提交时，绝不泄露对手的 actualMs（仅用 `-2` 表示对手已锁表）。
     */
    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        val isLan = mode == GameMode.LAN_2P
        val meta = listOf(
            mode.name,
            state.localSide,
            board.currentRound,
            board.rounds.size,
            if (state.finished) 1 else 0,
            board.revision,
        ).joinToString("|")

        val roundLines = board.rounds.joinToString(";") { r ->
            val p0Vis = when {
                !isLan || r.bothDone || state.localSide == 0 -> r.p0ActualMs
                r.p0ActualMs >= 0 -> -2 // 已锁表但保密
                else -> -1
            }
            val p1Vis = when {
                !isLan || r.bothDone || state.localSide == 1 -> r.p1ActualMs
                r.p1ActualMs >= 0 -> -2
                else -> -1
            }
            "${r.targetMs},$p0Vis,$p1Vis"
        }

        return mapOf(
            "bc_mode" to board.playMode,
            "bc_meta" to meta,
            "bc_rounds" to roundLines.take(440),
            "bc_event" to board.lastEvent.take(440),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val note = if (state.mode == GameMode.LAN_2P) {
            val p0Wins = board.rounds.count { it.winner() == 0 }
            val p1Wins = board.rounds.count { it.winner() == 1 }
            "盲表 5 轮 · 胜局 $p0Wins:$p1Wins · 我方总误差 ${state.score}ms"
        } else {
            "盲表读秒 · 误差 ${state.score}ms"
        }
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: HistoryResult.FINISHED,
            score = state.score,
            maxTile = state.maxTile,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = note,
            boardSize = TOTAL_ROUNDS,
            statsKey = STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id }
        val bestErr = scoped.filter { it.score >= 0 }.minOfOrNull { it.score }
        val wins = scoped.count { it.result == HistoryResult.WIN }
        return listOf(
            PlayFunStat(
                "best_err",
                "最佳误差",
                if (bestErr != null) "±${bestErr}ms" else "-",
                PluginDataTone.POSITIVE,
            ),
            PlayFunStat(BOARD_STAT_WINS, "胜局", wins.toString()),
            PlayFunStat(BOARD_STAT_PLAYS, "总场次", scoped.size.toString()),
        )
    }

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    companion object {
        const val MODE_SINGLE = "single"
        const val MODE_LOCAL_2P = "local_2p"
        const val MODE_LAN_2P = "lan_2p"
        const val TOTAL_ROUNDS = 5
        const val STATS_KEY = "blindclock"

        fun generateTargets(seed: Long): List<Int> {
            val rng = Random(seed xor 0x517CC1B727220A95L)
            val r1 = listOf(2500, 3000, 3500)[rng.nextInt(3)]
            val r2 = listOf(3000, 4000, 4500)[rng.nextInt(3)]
            val r3 = listOf(4500, 5000, 5500)[rng.nextInt(3)]
            val r4 = listOf(6000, 6500, 7000)[rng.nextInt(3)]
            val r5 = listOf(7500, 8000, 9000, 10000)[rng.nextInt(4)]
            return listOf(r1, r2, r3, r4, r5)
        }

        fun formatSec(ms: Int): String = String.format(java.util.Locale.US, "%.2f", ms / 1000.0)
    }
}
