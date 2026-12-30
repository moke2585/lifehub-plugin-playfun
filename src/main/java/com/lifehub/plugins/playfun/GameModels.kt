package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.HostLanSendResult
import com.lifehub.pluginapi.HostLanStatusResult
import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginLanEventRequest
import com.lifehub.pluginapi.PluginLanEventResponse
import com.lifehub.pluginapi.PluginLanOutbound
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import java.util.Locale
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal val playFunJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

enum class GameMode { SINGLE, LOCAL_2P, LAN_2P }

enum class GameCategory { PUZZLE, DEDUCTION, BOARD, CARD, ARCADE }

/**
 * 一款游戏的目录定义。
 *
 * 同一款游戏可以同时支持单人玩法与双人热点玩法（例如 2048）：
 * 大厅里永远只占一张卡片，模式切换收进游戏内部。
 */
data class GameDefinition(
    val id: String,
    val name: String,
    val icon: String,
    val modes: Set<GameMode>,
    val category: GameCategory,
    val minPlayers: Int,
    val maxPlayers: Int,
    val summary: String,
    val rules: String,
) {
    val supportsSingle: Boolean get() = GameMode.SINGLE in modes

    val supportsLocal2P: Boolean get() = GameMode.LOCAL_2P in modes

    val supportsLan: Boolean get() = GameMode.LAN_2P in modes

    val defaultMode: GameMode
        get() = when {
            supportsSingle -> GameMode.SINGLE
            supportsLocal2P -> GameMode.LOCAL_2P
            else -> GameMode.LAN_2P
        }

    /** 大厅徽标用的人数描述，例如 `1 人`、`1–2 人`。 */
    val playerBadge: String get() = if (minPlayers == maxPlayers) "${minPlayers} 人" else "$minPlayers–$maxPlayers 人"
}

@Serializable
enum class HistoryResult { WIN, LOSE, FINISHED }

data class HistoryDraft(
    val gameId: String,
    val mode: GameMode,
    val category: GameCategory,
    val result: HistoryResult,
    val score: Int,
    val maxTile: Int,
    val steps: Int,
    val durationSec: Int,
    val note: String = "",
    val boardSize: Int = 4,
    /** 按玩法规格隔离统计的 key，例如 `2048_4x4`；同一游戏不同规格互不影响。 */
    val statsKey: String = "",
)

@Serializable
data class HistoryRecord(
    val id: String,
    val gameId: String,
    val mode: GameMode,
    val category: GameCategory,
    val result: HistoryResult,
    val score: Int,
    val maxTile: Int,
    val steps: Int,
    val durationSec: Int,
    val opponentName: String = "",
    val opponentScore: Int? = null,
    val playedAt: Long,
    val note: String = "",
    val boardSize: Int = 4,
    val statsKey: String = "",
)

/** 一局对局的通用状态外壳；具体棋盘/牌面保存在 [boardJson]，由各游戏引擎自行编解码。 */
@Serializable
data class GameStateEnvelope(
    val gameId: String,
    val mode: GameMode,
    val seed: Long,
    val startedAt: Long,
    val finished: Boolean = false,
    val result: HistoryResult? = null,
    val score: Int = 0,
    val maxTile: Int = 0,
    val steps: Int = 0,
    val elapsedMs: Long = 0,
    val boardJson: String = "",
    val undoJson: String? = null,
    /** 棋盘规格边长（n×n）；旧存档缺失时按 4 处理。 */
    val boardSize: Int = 4,
    /** 本机执方：0 先手（单人固定为玩家、联机房主）/ 1 后手（联机加入者）；旧存档默认 0。 */
    val localSide: Int = 0,
    /** 上一次有效操作的时间戳（毫秒），用于累计活跃对局时长并避免挂机跨夜虚高。 */
    val lastActiveAt: Long = 0L,
)

/** 单步间隔上限（毫秒）：超过该间隔的跨后台/熄屏等待不计入活跃游玩时长（3 分钟兼顾棋类长考）。 */
internal const val MAX_ACTIVE_STEP_GAP_MS: Long = 180_000L

/** 按上一次活跃时间戳累加本步耗时，避免挂机 13 小时算进对局时长。 */
internal fun accumulateElapsedMs(state: GameStateEnvelope, nowMillis: Long): Long {
    val base = if (state.lastActiveAt > 0L) state.lastActiveAt else state.startedAt
    val delta = (nowMillis - base).coerceIn(0L, MAX_ACTIVE_STEP_GAP_MS)
    return (state.elapsedMs + delta).coerceAtLeast(0L)
}

data class GameStepResult(
    val state: GameStateEnvelope,
    val changed: Boolean,
    val message: String? = null,
)

/** 引擎自带的通用统计项，只显示在该游戏对应的详情/对局/历史中。 */
data class PlayFunStat(
    /** 固定 key：例如 `best`（2048 当前规格最高）、`wins` / `losses` / `plays`（棋盘游戏战绩）。 */
    val key: String,
    val label: String,
    val value: String,
    val tone: PluginDataTone = PluginDataTone.NEUTRAL,
)

/** 联机同步协议：RACE 为 2048 式分数/最高块/限时；TURN_BASED 为回合制棋盘逐步移动同步。 */
enum class LanSyncMode { RACE, TURN_BASED }

/** 引擎通用选项 key。2048 兼容使用同名常量。 */
const val PLAYFUN_OPTION_MODE = "mode"
const val PLAYFUN_OPTION_BOARD_SIZE = "boardSize"
const val PLAYFUN_OPTION_LOCAL_SIDE = "localSide"

/** 回合制棋盘通用动作：点选/落子与撤销。 */
const val PLAYFUN_ACTION_TAP = "tap"
const val PLAYFUN_ACTION_UNDO = "undo"

/** 棋盘游戏通用统计 key。 */
const val BOARD_STAT_WINS = "wins"
const val BOARD_STAT_LOSSES = "losses"
const val BOARD_STAT_PLAYS = "plays"

internal fun playFunOptions(mode: GameMode, boardSize: Int, localSide: Int): Map<String, String> = mapOf(
    PLAYFUN_OPTION_MODE to mode.name,
    PLAYFUN_OPTION_BOARD_SIZE to boardSize.toString(),
    PLAYFUN_OPTION_LOCAL_SIDE to localSide.toString(),
)

internal fun Map<String, String>.playFunMode(default: GameMode): GameMode = this[PLAYFUN_OPTION_MODE]
    ?.let { raw -> GameMode.entries.firstOrNull { it.name == raw } }
    ?: default

internal fun Map<String, String>.playFunLocalSide(): Int =
    this[PLAYFUN_OPTION_LOCAL_SIDE]?.toIntOrNull()?.coerceIn(0, 1) ?: 0

/** 胜负编号（-1 未结束 / 0 先手胜 / 1 后手胜 / 2 和棋）换算为本机视角的结果。 */
internal fun outcomeResult(outcome: Int, localSide: Int): HistoryResult? = when {
    outcome < 0 -> null
    outcome == 2 -> HistoryResult.FINISHED
    outcome == localSide -> HistoryResult.WIN
    else -> HistoryResult.LOSE
}

/** 棋盘游戏对局状态文案（对局页指标与棋盘副标题共用）。 */
internal fun boardStatusText(turn: Int, localSide: Int, result: HistoryResult?): String = when (result) {
    HistoryResult.WIN -> "胜利"
    HistoryResult.LOSE -> "落败"
    HistoryResult.FINISHED -> "和棋"
    null -> if (turn == localSide) "轮到你" else "等待对手"
}

/** 棋类游戏通用战绩统计：胜局 / 负局 / 游玩次数。 */
internal fun boardStatsFor(records: List<HistoryRecord>, gameId: String, statsKey: String): List<PlayFunStat> {
    val scoped = records.filter { it.gameId == gameId && it.statsKey == statsKey }
    val wins = scoped.count { it.result == HistoryResult.WIN }
    val losses = scoped.count { it.result == HistoryResult.LOSE }
    return listOf(
        PlayFunStat(BOARD_STAT_WINS, "胜局", wins.toString(), PluginDataTone.POSITIVE),
        PlayFunStat(BOARD_STAT_LOSSES, "负局", losses.toString(), PluginDataTone.NEGATIVE),
        PlayFunStat(BOARD_STAT_PLAYS, "游玩次数", scoped.size.toString()),
    )
}

/**
 * 玩法引擎统一契约：目录与玩法解耦，新增游戏只需实现本接口并注册进 [GameCatalog]。
 *
 * 大厅只展示跨游戏通用指标；各游戏自己的成绩由 [statsFor] 输出 `label + value`，
 * 只出现在该游戏的详情页、对局页与历史记录里。
 */
interface PlayFunGameEngine {
    val definition: GameDefinition

    /** 联机同步协议；2048 默认走 RACE，棋盘游戏覆盖为 TURN_BASED。 */
    val lanSyncMode: LanSyncMode get() = LanSyncMode.RACE

    /** 是否支持 3×3–6×6 棋盘规格切换（仅 2048）；棋盘游戏固定规格。 */
    val hasBoardSizeOption: Boolean get() = false

    /** 校验并归一化棋盘规格数值：2048 为边长（3..6），棋盘游戏为固定标记值（棋盘行数）。 */
    fun sanitizeBoardSize(value: Int): Int = value

    /** 对局/历史/大厅展示的棋盘描述，例如 `4×4`、`9×10`、`12×12`。 */
    fun boardLabel(boardSize: Int): String = "${boardSize}×${boardSize}"

    /** 单人未完成存档的 key；2048 按规格隔离，棋盘游戏按 gameId。 */
    fun singleActiveKey(boardSize: Int): String = definition.id

    /** 详情页/单人统计使用的 statsKey。 */
    fun detailStatsKey(boardSize: Int): String

    fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String> = emptyMap(),
    ): GameStateEnvelope

    fun handleAction(
        state: GameStateEnvelope,
        action: String,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult

    /** 棋盘点击（motionBoard 的 itemAction / cellAction）；params 含 row、col。 */
    fun handleTap(
        state: GameStateEnvelope,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult = handleAction(state, PLAYFUN_ACTION_TAP, params, nowMillis)

    /** 回合制联机：本局上一步可重放的移动 token；无移动时返回 null。 */
    fun lastMoveToken(state: GameStateEnvelope): String? = null

    /** 回合制联机：应用对手发来的移动 token；非法或非对手回合时 changed=false。 */
    fun applyRemoteMove(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
    ): GameStepResult = GameStepResult(state, changed = false)

    fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData

    fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric>

    fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft

    /** 该游戏在指定规格（[statsKey]）下的专属统计。 */
    fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat>

    /** 供 WebStage 消费的结构化扩展字段（如步步为营墙面、海战棋舰队雷达等）。 */
    fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> = emptyMap()
}

@Serializable
data class PlayFunSettings(
    val nickname: String = "玩家",
    val mergePulse: Boolean = true,
    val springMotion: Boolean = true,
    val hubPlayers: String = "all",
    val hubCategory: String = "all",
    val historyMode: String = "all",
    val historyGame: String = "all",
    val playerToken: String = "",
    /** 单人 2048 最近选择的棋盘规格边长（3/4/5/6）。 */
    val boardSize: Int = 4,
    /** 最近进入的游戏 id（详情/设置/大厅缺省上下文，只用已注册游戏 id）。 */
    val lastGameId: String = "2048",
)

/** 双人热点房间与对局状态（存于 active_sessions/lan_current）。 */
@Serializable
data class LanSession(
    val role: String,
    val gameId: String,
    val phase: String = "lobby",
    val port: Int = 0,
    val addresses: List<String> = emptyList(),
    val host: String = "",
    val playerToken: String = "",
    val peerId: String = "",
    val connected: Boolean = false,
    val opponentName: String = "",
    val opponentReady: Boolean = false,
    val seed: Long = 0,
    val startedAt: Long = 0,
    val opponentScore: Int = 0,
    val opponentMaxTile: Int = 0,
    val matchFinished: Boolean = false,
    val localResult: String = "",
    val finishedReason: String = "",
    val lastError: String = "",
    /** 房主选定的棋盘规格边长；开局时通过 start 消息同步给客户端。 */
    val boardSize: Int = 4,
)

/** 宿主 network.lan 的跨模块桥接接口；测试可注入内存实现。 */
interface PlayFunLanBridge {
    fun startHost(roomName: String): HostLanStatusResult

    fun stopHost(): HostLanStatusResult

    fun join(host: String, port: Int, playerToken: String?): HostLanStatusResult

    fun leave(): HostLanStatusResult

    fun send(peerId: String?, payloadJson: String): HostLanSendResult

    fun status(): HostLanStatusResult
}

object PlayFunRuntime {
    @Volatile
    var lan: PlayFunLanBridge? = null

    /** 宿主是否支持内置扫码页；由 APK Provider 启动时探测 HostApiProvider 注入。 */
    var qrScanSupported: () -> Boolean = { false }

    var clock: () -> Long = System::currentTimeMillis

    var seedGenerator: () -> Long = { Random.nextLong() }
}

/** 不对应真实玩法的空实现，便于未注入桥接时给出友好错误。 */
internal object NoOpPlayFunLanBridge : PlayFunLanBridge {
    override fun startHost(roomName: String): HostLanStatusResult = error("未接入宿主局域网能力")
    override fun stopHost(): HostLanStatusResult = error("未接入宿主局域网能力")
    override fun join(host: String, port: Int, playerToken: String?): HostLanStatusResult = error("未接入宿主局域网能力")
    override fun leave(): HostLanStatusResult = error("未接入宿主局域网能力")
    override fun send(peerId: String?, payloadJson: String): HostLanSendResult = error("未接入宿主局域网能力")
    override fun status(): HostLanStatusResult = error("未接入宿主局域网能力")
}

/** 宿主投递的联机事件与插件出站响应的轻量包装，便于单元测试。 */
internal data class LanBridgeEvent(
    val request: PluginLanEventRequest,
    val response: PluginLanEventResponse,
) {
    fun outboundPayloads(): List<String> = response.outbound.map(PluginLanOutbound::payloadJson)
}

internal fun formatPlayFunScore(score: Int): String = String.format(Locale.US, "%,d", score)

internal fun formatPlayFunScoreOrDash(score: Int): String =
    if (score > 0) formatPlayFunScore(score) else "-"
