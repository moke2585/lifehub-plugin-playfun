package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.HostLanSendResult
import com.lifehub.pluginapi.HostLanStatusResult
import com.lifehub.pluginapi.PluginLanEventRequest
import com.lifehub.pluginapi.PluginLanEventResponse
import com.lifehub.pluginapi.PluginLanOutbound
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal val playFunJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

enum class GameMode { SINGLE, LAN_2P }

enum class GameCategory { PUZZLE, DEDUCTION, BOARD, CARD }

data class GameDefinition(
    val id: String,
    val name: String,
    val icon: String,
    val mode: GameMode,
    val category: GameCategory,
    val minPlayers: Int,
    val maxPlayers: Int,
    val summary: String,
    val rules: String,
)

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
)

data class GameStepResult(
    val state: GameStateEnvelope,
    val changed: Boolean,
    val message: String? = null,
)

/**
 * 玩法引擎统一契约：目录与玩法解耦，新增游戏只需实现本接口并注册进 [GameCatalog]。
 */
interface PlayFunGameEngine {
    val definition: GameDefinition

    fun startNew(seed: Long, nowMillis: Long): GameStateEnvelope

    fun handleAction(
        state: GameStateEnvelope,
        action: String,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult

    fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData

    fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric>

    fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft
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
