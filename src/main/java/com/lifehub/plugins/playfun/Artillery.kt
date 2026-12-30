package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 风向炮台（抛物线可破坏地形双人对轰）核心引擎。
 *
 * 物理弹道、弹坑地形破坏、重力滑落与海面落水判定在 60fps Canvas 舞台执行；
 * 每回合结算后通过紧凑 `commit` token 持久化并在热点联机间同步（对手端先重放真实飞行与爆炸动画再对齐状态）。
 */
class ArtilleryEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class TankState(
        val x: Float,
        val hp: Int = MAX_HP,
        val angle: Float = 45f,
        val power: Float = 62f,
        /** 特种弹药余量：[三联散弹, 重炮爆破, 穿风狙击]（标准炮弹无限） */
        val ammo: List<Int> = listOf(3, 2, 2),
    )

    @Serializable
    data class ShotRecord(
        val shooter: Int = 0,
        val startX: Float = 168f,
        val angle: Float = 45f,
        val power: Float = 62f,
        val weapon: Int = 0,
        val wind: Int = 0,
    )

    @Serializable
    data class CommitPayload(
        val terrain: List<Int>,
        val t0: TankState,
        val t1: TankState,
        val turn: Int,
        val wind: Int,
        val outcome: Int,
        val shot: ShotRecord? = null,
        val event: String = "",
    )

    @Serializable
    data class Board(
        val terrain: List<Int> = emptyList(),
        val t0: TankState = TankState(x = 168f, angle = 45f),
        val t1: TankState = TankState(x = 792f, angle = 135f),
        val turn: Int = 0,
        val wind: Int = 0,
        val round: Int = 1,
        /** -1 进行中 / 0 红炮胜 / 1 蓝炮胜 / 2 同归于尽平局 */
        val outcome: Int = -1,
        val revision: Int = 0,
        val lastToken: String = "",
        val lastShot: ShotRecord? = null,
        val lastEvent: String = "拖动天空或调节角度与力度，观察风向开火轰击对手！",
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = SAMPLES

    override fun boardLabel(boardSize: Int): String = "可破坏海岛"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val rng = Random(seed)
        val initWind = rng.nextInt(-8, 9)
        val board = Board(
            terrain = buildIslandTerrain(seed),
            t0 = TankState(x = 168f, angle = 46f, power = 62f),
            t1 = TankState(x = 792f, angle = 134f, power = 62f),
            turn = 0,
            wind = initWind,
            round = 1,
            lastEvent = "第 1 回合 · 红方先手，注意风向调整仰角与炮力开火",
        )
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = SAMPLES,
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
        if (action == PLAYFUN_ACTION_TAP) return handleCommit(state, params, nowMillis)
        return GameStepResult(state, changed = false)
    }

    private fun handleUndo(state: GameStateEnvelope, nowMillis: Long): GameStepResult {
        if (state.mode == GameMode.LAN_2P) {
            return GameStepResult(state, changed = false, message = "双人热点模式不支持悔炮")
        }
        val prevJson = state.undoJson ?: return GameStepResult(state, changed = false, message = "没有可撤销的回合")
        val prev = runCatching { playFunJson.decodeFromString<Board>(prevJson) }.getOrNull()
            ?: return GameStepResult(state, changed = false)
        return GameStateEnvelope(
            gameId = state.gameId,
            mode = state.mode,
            seed = state.seed,
            startedAt = state.startedAt,
            boardSize = state.boardSize,
            localSide = state.localSide,
            score = prev.t0.hp,
            maxTile = prev.t1.hp,
            steps = (state.steps - 1).coerceAtLeast(0),
            elapsedMs = accumulateElapsedMs(state, nowMillis),
            finished = prev.outcome >= 0,
            result = outcomeResult(prev.outcome, state.localSide),
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(prev.copy(revision = prev.revision + 1, lastShot = null)),
            undoJson = null,
        ).let { GameStepResult(it, changed = true) }
    }

    private fun handleCommit(
        state: GameStateEnvelope,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        if (board.outcome >= 0) return GameStepResult(state, changed = false)
        if (params["kind"] != "commit") return GameStepResult(state, changed = false)

        val actor = params["actor"].orEmpty()
        if (state.mode == GameMode.LAN_2P && board.turn != state.localSide) {
            return GameStepResult(state, changed = false, message = "请等待对手开火")
        }
        if (state.mode == GameMode.SINGLE && board.turn == 1 && actor != "ai") {
            return GameStepResult(state, changed = false)
        }

        val token = params["payload"].orEmpty()
        val next = applyCommitToken(board, token) ?: return GameStepResult(state, changed = false)
        val saveUndo = if (state.mode == GameMode.SINGLE && board.turn == 1) {
            state.undoJson
        } else {
            playFunJson.encodeToString(board)
        }
        return GameStepResult(
            state = state.copy(
                score = next.t0.hp,
                maxTile = next.t1.hp,
                steps = state.steps + 1,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                finished = next.outcome >= 0,
                result = outcomeResult(next.outcome, state.localSide),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(next),
                undoJson = saveUndo,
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
        val next = applyCommitToken(board, token) ?: return GameStepResult(state, changed = false)
        return GameStepResult(
            state = state.copy(
                score = next.t0.hp,
                maxTile = next.t1.hp,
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
            cols = 1,
            revision = board.revision,
            locked = board.outcome >= 0,
            subtitle = board.lastEvent,
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        return listOf(
            PluginMetric(label = "耐久", value = "${board.t0.hp} : ${board.t1.hp}"),
            PluginMetric(label = "风力", value = windLabel(board.wind)),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        return mapOf(
            "artilleryState" to playFunJson.encodeToString(board),
            "artilleryMode" to mode.name.lowercase(),
            "artilleryLocalSide" to state.localSide.toString(),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val note = when (state.mode) {
            GameMode.SINGLE -> "单人 AI · 剩余耐久 ${board.t0.hp}:${board.t1.hp}"
            GameMode.LOCAL_2P -> "同屏双人 · 剩余耐久 ${board.t0.hp}:${board.t1.hp}"
            GameMode.LAN_2P -> "热点联机 · 剩余耐久 ${board.t0.hp}:${board.t1.hp}"
        }
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: outcomeResult(board.outcome, state.localSide) ?: HistoryResult.FINISHED,
            score = board.t0.hp,
            maxTile = board.t1.hp,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = note,
            boardSize = SAMPLES,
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
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }
            .getOrElse { Board(terrain = buildIslandTerrain(state.seed)) }

    private fun applyCommitToken(board: Board, token: String): Board? {
        if (token.isBlank()) return null
        val p = runCatching { playFunJson.decodeFromString<CommitPayload>(token) }.getOrNull() ?: return null
        if (p.terrain.size != SAMPLES) return null
        return board.copy(
            terrain = p.terrain.map { it.coerceIn(120, WORLD_H) },
            t0 = p.t0.copy(x = p.t0.x.coerceIn(48f, WORLD_W - 48f), hp = p.t0.hp.coerceIn(0, MAX_HP)),
            t1 = p.t1.copy(x = p.t1.x.coerceIn(48f, WORLD_W - 48f), hp = p.t1.hp.coerceIn(0, MAX_HP)),
            turn = p.turn.coerceIn(0, 1),
            wind = p.wind.coerceIn(-10, 10),
            round = board.round + 1,
            outcome = p.outcome.coerceIn(-1, 2),
            revision = board.revision + 1,
            lastToken = token,
            lastShot = p.shot,
            lastEvent = p.event.ifBlank { board.lastEvent },
        )
    }

    private fun outcomeResult(outcome: Int, localSide: Int): HistoryResult? = when (outcome) {
        0 -> if (localSide == 0) HistoryResult.WIN else HistoryResult.LOSE
        1 -> if (localSide == 1) HistoryResult.WIN else HistoryResult.LOSE
        2 -> HistoryResult.FINISHED
        else -> null
    }

    companion object {
        const val WORLD_W = 960
        const val WORLD_H = 520
        const val WATER_Y = 474
        const val SAMPLES = 160
        const val MAX_HP = 100
        const val STATS_KEY = "artillery"

        fun windLabel(wind: Int): String = when {
            wind > 0 -> "东风 →$wind"
            wind < 0 -> "西风 ←${-wind}"
            else -> "无风 0"
        }

        /** 生成平滑多起伏海岛剖面（两端入海，中央有高低丘陵掩体，保证双方开局站稳于安全高地）。 */
        fun buildIslandTerrain(seed: Long): List<Int> {
            val rng = Random(seed)
            val p1 = rng.nextDouble() * PI * 2.0
            val p2 = rng.nextDouble() * PI * 2.0
            val ridgeHeight = 45.0 + rng.nextDouble() * 48.0
            return List(SAMPLES) { i ->
                val t = i.toDouble() / (SAMPLES - 1).toDouble()
                // 岛屿包络：两端平滑浸入海水，中部抬升
                val islandMask = sin(t * PI).let { s -> s * s.coerceAtLeast(0.0) }.coerceIn(0.0, 1.0)
                val hill = sin(t * PI * 2.6 + p1) * 34.0 + sin(t * PI * 5.2 + p2) * 16.0
                val centerPeak = kotlin.math.exp(-((t - 0.5) * (t - 0.5)) / 0.035) * ridgeHeight
                val y = WATER_Y + 18.0 - islandMask * (155.0 + centerPeak + hill)
                y.roundToInt().coerceIn(195, WORLD_H - 8)
            }
        }
    }
}
