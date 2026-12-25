package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.HostLanSendResult
import com.lifehub.pluginapi.HostLanStatusResult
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

enum class GameMode { SINGLE, LAN_2P }

enum class GameCategory { PUZZLE, DEDUCTION, BOARD, CARD }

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

    val supportsLan: Boolean get() = GameMode.LAN_2P in modes

    val defaultMode: GameMode get() = if (supportsSingle) GameMode.SINGLE else GameMode.LAN_2P

    /** 大厅徽标用的人数描述，例如 `1–2 人`。 */
    val playerBadge: String get() = "$minPlayers–$maxPlayers 人"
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
)

data class GameStepResult(
    val state: GameStateEnvelope,
    val changed: Boolean,
    val message: String? = null,
)

/** 引擎自带的通用统计项，只显示在该游戏对应的详情/对局/历史中。 */
data class PlayFunStat(
    /** 固定 key：`best` 表示当前规格个人最佳，供对局页指标复用。 */
    val key: String,
    val label: String,
    val value: String,
)

/**
 * 玩法引擎统一契约：目录与玩法解耦，新增游戏只需实现本接口并注册进 [GameCatalog]。
 *
 * 大厅只展示跨游戏通用指标；各游戏自己的成绩由 [statsFor] 输出 `label + value`，
 * 只出现在该游戏的详情页、对局页与历史记录里。
 */
interface PlayFunGameEngine {
    val definition: GameDefinition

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

    fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData

    fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric>

    fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft

    /** 该游戏在指定规格（[statsKey]）下的专属统计。 */
    fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat>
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
    /** 单人模式最近选择的棋盘规格边长（3/4/5/6）。 */
    val boardSize: Int = 4,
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
