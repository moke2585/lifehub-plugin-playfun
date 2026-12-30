package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 《灰烬地牢》（Ashcrypt）引擎。
 *
 * 2D 俯视角「轻类魂 × 随机房间地牢」动作肉鸽：
 * - 3 大主题地牢层（枯骨地窖 → 熔炉回廊 → 灰烬王座），每层串联战斗房、宝箱房、祭坛属性房、篝火补给房与守层 Boss 房；
 * - 精力条翻滚无敌帧（完美闪避触发短子弹时间）、攻击前摇红光预警、顿帧打击感；
 * - 6 把特色武器（双武器槽一键切换）、8 种遗物属性、原素红药瓶（篝火补充）；
 * - 支持单人闯关（可开关 AI 伴灵骑士）、同屏双人合作与**双人热点同房实时合作联机（房主权威 + 纯内存高频帧同步）**。
 */
class AshcryptEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class Board(
        val playMode: String = MODE_SINGLE,
        val roomsCleared: Int = 0,
        val kills: Int = 0,
        val floorReached: Int = 1,
        val revision: Int = 0,
        val lastToken: String = "",
        val lastEvent: String = "轻类魂 2D 地牢闯关 · 翻滚破招、捡装讨伐灰烬之王",
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = TOTAL_FLOORS

    override fun boardLabel(boardSize: Int): String = "$TOTAL_FLOORS 层随机地牢"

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
            GameMode.LAN_2P -> if (localSide == 0) {
                "双机实时联机 · 你是房主（绯红骑士），与搭档同房并肩讨伐灰烬之王！"
            } else {
                "双机实时联机 · 你是搭档（蔚蓝游侠），全屏操控与房主同房协作闯关！"
            }
            GameMode.LOCAL_2P -> "同屏双人地牢合作 · 翻滚破招、捡装讨伐灰烬之王"
            GameMode.SINGLE -> "轻类魂 2D 地牢闯关 · 翻滚无敌帧、双武器与原素药瓶"
        }
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = TOTAL_FLOORS,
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
            if (token.isNotBlank()) return applyToken(state, token, nowMillis)
        }
        return GameStepResult(state, changed = false)
    }

    override fun applyRemoteMove(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
    ): GameStepResult = applyToken(state, token.trim(), nowMillis)

    override fun lastMoveToken(state: GameStateEnvelope): String? =
        decodeBoard(state).lastToken.takeIf { it.isNotBlank() }

    private fun applyToken(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        // finish:<WIN|LOSE>:<roomsCleared>:<kills>:<floorReached>
        if (!token.startsWith("finish:")) return GameStepResult(state, changed = false)
        val parts = token.removePrefix("finish:").split(":")
        val res = if (parts.getOrNull(0).equals("WIN", ignoreCase = true)) HistoryResult.WIN else HistoryResult.LOSE
        val rooms = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 99) ?: 0
        val kills = parts.getOrNull(2)?.toIntOrNull()?.coerceIn(0, 9999) ?: 0
        val floor = parts.getOrNull(3)?.toIntOrNull()?.coerceIn(1, TOTAL_FLOORS) ?: 1
        val board = decodeBoard(state)
        val msg = if (res == HistoryResult.WIN) {
            "双人同房联机通关全部 $TOTAL_FLOORS 层灰烬地牢！共击杀 $kills 敌"
        } else {
            "双人联机止步第 $floor 层 · 清理 $rooms 间石室 · 击杀 $kills 敌"
        }
        val nextBoard = board.copy(
            roomsCleared = rooms,
            kills = kills,
            floorReached = floor,
            revision = board.revision + 1,
            lastToken = token,
            lastEvent = msg,
        )
        return GameStepResult(
            state = state.copy(
                steps = state.steps + 1,
                score = rooms,
                maxTile = floor,
                finished = true,
                result = res,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(nextBoard),
            ),
            changed = true,
            message = msg,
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
        return listOf(
            PluginMetric(
                label = "模式",
                value = when (state.mode) {
                    GameMode.LAN_2P -> "双机联机合作"
                    GameMode.LOCAL_2P -> "同屏合作"
                    GameMode.SINGLE -> "单人闯关"
                },
            ),
            PluginMetric(label = "地牢", value = "第 ${board.floorReached}/$TOTAL_FLOORS 层"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        return mapOf(
            "ac_mode" to board.playMode,
            "ac_side" to state.localSide.toString(),
            "ac_seed" to state.seed.toString(),
            "ac_done" to if (state.finished) "1" else "0",
            "ac_res" to (state.result?.name ?: ""),
            "ac_event" to board.lastEvent.take(400),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val note = if (state.mode == GameMode.LAN_2P) {
            board.lastEvent
        } else {
            "灰烬地牢探险"
        }
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: HistoryResult.FINISHED,
            score = state.score,
            maxTile = TOTAL_FLOORS,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = note,
            boardSize = TOTAL_FLOORS,
            statsKey = STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id }
        val cleared = scoped.count { it.result == HistoryResult.WIN }
        val bestRooms = scoped.maxOfOrNull { it.score } ?: 0
        return listOf(
            PlayFunStat(BOARD_STAT_WINS, "通关次数", cleared.toString(), PluginDataTone.POSITIVE),
            PlayFunStat("best_rooms", "最深推进", if (bestRooms > 0) "$bestRooms 间" else "-"),
            PlayFunStat(BOARD_STAT_PLAYS, "总探险", scoped.size.toString()),
        )
    }

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    companion object {
        const val MODE_SINGLE = "single"
        const val MODE_LOCAL_2P = "local_2p"
        const val MODE_LAN_2P = "lan_2p"
        const val TOTAL_FLOORS = 3
        const val STATS_KEY = "ashcrypt"
    }
}
