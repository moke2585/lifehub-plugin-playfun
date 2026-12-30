package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 《余烬守夜》（Emberstorm Survivors）核心引擎。
 *
 * 2D XY 平面弹幕生存肉鸽：
 * - [GameMode.SINGLE]：单人弹幕生存，自动武器 + 拾取经验晶石升级三选一 + 6 种武器 / 6 种被动 / 3 种超武进化 + 精英弹幕 Boss；
 * - [GameMode.LOCAL_2P]：支持「同屏双人合作（倒地靠近读条复活）」与「同屏双人比存活时间」一键切换；
 * - [GameMode.LAN_2P]：双人热点同种子生存竞速——双方共享同一随机种子波次与卡池，实时同步存活秒数/等级/血量，活得更久者胜！
 */
class EmberstormEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class PlayerStatus(
        val surviveSec: Int = 0,
        val kills: Int = 0,
        val level: Int = 1,
        val hpPct: Int = 100,
        val dead: Boolean = false,
    )

    @Serializable
    data class Board(
        val playMode: String = MODE_SINGLE,
        val p0: PlayerStatus = PlayerStatus(),
        val p1: PlayerStatus = PlayerStatus(),
        val revision: Int = 0,
        val lastToken: String = "",
        val lastEvent: String = "拖动摇杆走位，拾取经验晶石升级技能抵御弹幕狂潮",
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = 3

    override fun boardLabel(boardSize: Int): String = "3 波 Boss · 弹幕生存"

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
        val welcome = when (mode) {
            GameMode.SINGLE -> "守夜开始：灵活走位闪避弹幕，升级构筑你的专属超武！"
            GameMode.LOCAL_2P -> "同屏双人：支持合作互救或比拼存活时间"
            GameMode.LAN_2P -> "双人热点生存赛：相同怪潮种子，坚持活得更久的一方获胜！"
        }
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = 3,
            localSide = localSide,
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(Board(playMode = playMode, lastEvent = welcome)),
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
        val actorSide = if (state.mode == GameMode.LAN_2P) {
            if (isRemote) 1 - state.localSide else state.localSide
        } else {
            0
        }

        // coop_done:<survSec>:<kills>:<level> — 双机实时合作结算
        if (token.startsWith("coop_done:")) {
            val parts = token.removePrefix("coop_done:").split(":")
            val survSec = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 7200) ?: 0
            val kills = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 99999) ?: 0
            val level = parts.getOrNull(2)?.toIntOrNull()?.coerceIn(1, 99) ?: 1
            val res = if (survSec >= 180) HistoryResult.WIN else HistoryResult.FINISHED
            val msg = "双机实时合作守夜结算：坚持 ${survSec}s · 共击杀 $kills 怪 · Lv.$level"
            val doneStatus = PlayerStatus(surviveSec = survSec, kills = kills, level = level, hpPct = 0, dead = true)
            val finalBoard = board.copy(
                p0 = doneStatus,
                p1 = doneStatus,
                revision = board.revision + 1,
                lastToken = token,
                lastEvent = msg,
            )
            return GameStepResult(
                state = state.copy(
                    steps = state.steps + 1,
                    score = survSec,
                    maxTile = kills,
                    finished = true,
                    result = res,
                    elapsedMs = accumulateElapsedMs(state, nowMillis),
                    lastActiveAt = nowMillis,
                    boardJson = playFunJson.encodeToString(finalBoard),
                ),
                changed = true,
                message = msg,
            )
        }

        // hb:<survSec>:<kills>:<level>:<hpPct>  或  dead:<survSec>:<kills>:<level>
        val isDeadToken = token.startsWith("dead:")
        val isHbToken = token.startsWith("hb:")
        if (!isDeadToken && !isHbToken) return GameStepResult(state, changed = false)

        val parts = token.substringAfter(":").split(":")
        val survSec = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 7200) ?: return GameStepResult(state, changed = false)
        val kills = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 99999) ?: 0
        val level = parts.getOrNull(2)?.toIntOrNull()?.coerceIn(1, 99) ?: 1
        val hpPct = if (isDeadToken) 0 else (parts.getOrNull(3)?.toIntOrNull()?.coerceIn(0, 100) ?: 100)

        val updatedPlayer = PlayerStatus(
            surviveSec = survSec,
            kills = kills,
            level = level,
            hpPct = hpPct,
            dead = isDeadToken,
        )
        val nextP0 = if (actorSide == 0) updatedPlayer else board.p0
        val nextP1 = if (actorSide == 1) updatedPlayer else board.p1

        val elapsed = accumulateElapsedMs(state, nowMillis)
        val myStatus = if (state.localSide == 0) nextP0 else nextP1
        val oppStatus = if (state.localSide == 0) nextP1 else nextP0

        // 胜负判定：双方都阵亡，或一方已阵亡且另一方存活秒数已经严格反超
        val resolved = (nextP0.dead && nextP1.dead) ||
            (nextP0.dead && !nextP1.dead && nextP1.surviveSec > nextP0.surviveSec) ||
            (nextP1.dead && !nextP0.dead && nextP0.surviveSec > nextP1.surviveSec)

        if (state.mode == GameMode.LAN_2P && resolved) {
            val result = when {
                myStatus.surviveSec > oppStatus.surviveSec -> HistoryResult.WIN
                myStatus.surviveSec < oppStatus.surviveSec -> HistoryResult.LOSE
                myStatus.kills > oppStatus.kills -> HistoryResult.WIN
                myStatus.kills < oppStatus.kills -> HistoryResult.LOSE
                else -> HistoryResult.FINISHED
            }
            val msg = "生存赛结算：我方 ${myStatus.surviveSec}s（${myStatus.kills} 杀）vs 对手 ${oppStatus.surviveSec}s（${oppStatus.kills} 杀）"
            val finalBoard = board.copy(
                p0 = nextP0,
                p1 = nextP1,
                revision = board.revision + 1,
                lastToken = token,
                lastEvent = msg,
            )
            return GameStepResult(
                state = state.copy(
                    steps = state.steps + 1,
                    score = myStatus.surviveSec,
                    maxTile = oppStatus.surviveSec,
                    finished = true,
                    result = result,
                    elapsedMs = elapsed,
                    lastActiveAt = nowMillis,
                    boardJson = playFunJson.encodeToString(finalBoard),
                ),
                changed = true,
                message = msg,
            )
        }

        val event = when {
            isDeadToken && actorSide == state.localSide -> "你已倒下（存活 ${survSec}s），等待对手战况揭晓…"
            isDeadToken -> "对手已倒下（存活 ${survSec}s）！只要撑过 ${survSec}s 即刻获胜！"
            else -> "对手存活 ${oppStatus.surviveSec}s · Lv.${oppStatus.level} · 血量 ${oppStatus.hpPct}%"
        }
        val nextBoard = board.copy(
            p0 = nextP0,
            p1 = nextP1,
            revision = board.revision + 1,
            lastToken = token,
            lastEvent = event,
        )
        return GameStepResult(
            state = state.copy(
                steps = state.steps + 1,
                score = myStatus.surviveSec,
                elapsedMs = elapsed,
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(nextBoard),
            ),
            changed = true,
        )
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
        val my = if (state.localSide == 0) board.p0 else board.p1
        return listOf(
            PluginMetric(
                label = "模式",
                value = when (state.mode) {
                    GameMode.SINGLE -> "单人生存"
                    GameMode.LOCAL_2P -> "同屏双人"
                    GameMode.LAN_2P -> "热点竞速"
                },
            ),
            PluginMetric(label = "存活", value = "${my.surviveSec} 秒"),
            PluginMetric(label = "等级", value = "Lv.${my.level}"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        val meta = listOf(
            mode.name,
            state.localSide,
            state.seed,
            if (state.finished) 1 else 0,
            board.p0.surviveSec,
            board.p0.kills,
            board.p0.level,
            board.p0.hpPct,
            if (board.p0.dead) 1 else 0,
            board.p1.surviveSec,
            board.p1.kills,
            board.p1.level,
            board.p1.hpPct,
            if (board.p1.dead) 1 else 0,
            board.revision,
        ).joinToString("|")
        return mapOf(
            "es_mode" to board.playMode,
            "es_meta" to meta,
            "es_event" to board.lastEvent.take(440),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft = HistoryDraft(
        gameId = definition.id,
        mode = state.mode,
        category = definition.category,
        result = state.result ?: HistoryResult.FINISHED,
        score = state.score,
        maxTile = state.maxTile,
        steps = state.steps,
        durationSec = (state.elapsedMs / 1000L).toInt().coerceAtLeast(state.score),
        note = "余烬守夜 · 存活 ${state.score} 秒",
        boardSize = 3,
        statsKey = STATS_KEY,
    )

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id }
        val bestSec = scoped.maxOfOrNull { it.score } ?: 0
        val wins = scoped.count { it.result == HistoryResult.WIN }
        return listOf(
            PlayFunStat(
                "best_survive",
                "最长存活",
                if (bestSec > 0) "${bestSec / 60}分${bestSec % 60}秒" else "-",
                PluginDataTone.POSITIVE,
            ),
            PlayFunStat(BOARD_STAT_WINS, "通关/胜局", wins.toString()),
            PlayFunStat(BOARD_STAT_PLAYS, "总场次", scoped.size.toString()),
        )
    }

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    companion object {
        const val MODE_SINGLE = "single"
        const val MODE_LOCAL_2P = "local_2p"
        const val MODE_LAN_2P = "lan_2p"
        const val STATS_KEY = "emberstorm"
    }
}
