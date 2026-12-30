package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginLanEventRequest
import com.lifehub.pluginapi.PluginLanEventResponse
import com.lifehub.pluginapi.PluginLanEventTypes
import com.lifehub.pluginapi.PluginLanOutbound
import com.lifehub.pluginapi.PluginLanRoles
import com.lifehub.pluginapi.PluginStorage
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 双人热点房间与竞速对局状态机。
 *
 * 只通过宿主 network.lan 收发 JSON 小消息：hello/welcome 交换昵称、start 同步 seed 与开局时间、
 * progress 同步分数/最高块/完成状态；不传输完整棋盘，也不引入第三方网络依赖。
 */
object PlayFunLan {
    const val ROLE_HOST = PluginLanRoles.HOST
    const val ROLE_CLIENT = PluginLanRoles.CLIENT

    const val PHASE_LOBBY = "lobby"
    const val PHASE_PLAYING = "playing"
    const val PHASE_FINISHED = "finished"

    const val MSG_HELLO = "hello"
    const val MSG_WELCOME = "welcome"
    const val MSG_START = "start"
    const val MSG_PROGRESS = "progress"
    const val MSG_MOVE = "move"
    /** 高频实时联机帧（纯内存转发，不落盘 PluginStorage）：用于双机同房肉鸽合作。 */
    const val MSG_RT = "rt"

    const val REASON_TARGET = "target"
    const val REASON_TIMEOUT = "timeout"
    const val REASON_BLOCKED = "blocked"
    const val REASON_END = "end"
    const val REASON_OPPONENT_LEFT = "opponent_left"
    const val REASON_MOVE = "move"

    @Serializable
    data class PeerMessage(
        val type: String,
        val name: String = "",
        val gameId: String = "",
        val seed: Long = 0L,
        val startedAt: Long = 0L,
        val score: Int = 0,
        val maxTile: Int = 0,
        val finished: Boolean = false,
        val reason: String = "",
        /** 房主选定的棋盘规格边长；start / welcome 消息携带，客户端据此使用同一 n×n 盘面。 */
        val boardSize: Int = TwentyFortyEightEngine.DEFAULT_BOARD_SIZE,
        /** 回合制棋盘联机（象棋/五子棋）的移动 token，例如 `r1,c1,r2,c2` 或 `r,c`。 */
        val move: String = "",
    )

    fun bridge(): PlayFunLanBridge = PlayFunRuntime.lan ?: NoOpPlayFunLanBridge

    fun encode(message: PeerMessage): String = playFunJson.encodeToString(message)

    fun sendMessage(session: LanSession, message: PeerMessage) {
        runCatching { bridge().send(null, encode(message)) }
    }

    /** 零磁盘写入发送实时帧：不读不写 PluginStorage，直接走宿主的局域网 WebSocket 发送。 */
    fun sendRealtimeFrame(gameId: String, frame: String) {
        val clean = frame.take(PlayFunRealtimeBus.MAX_FRAME_CHARS)
        if (clean.isBlank()) return
        runCatching {
            bridge().send(
                null,
                encode(PeerMessage(type = MSG_RT, gameId = gameId, move = clean)),
            )
        }
    }

    fun sendProgress(session: LanSession, state: GameStateEnvelope, finished: Boolean, reason: String) {
        sendMessage(
            session,
            PeerMessage(
                type = MSG_PROGRESS,
                score = state.score,
                maxTile = state.maxTile,
                finished = finished,
                reason = reason,
            ),
        )
    }

    /** 宿主 lanEvent 回调入口；任何异常都按空响应处理，避免影响宿主事件投递。 */
    fun handleEvent(
        storage: PluginStorage,
        request: PluginLanEventRequest,
        nowMillis: Long = PlayFunRuntime.clock(),
    ): PluginLanEventResponse {
        val session = PlayFunStore.loadLanSession(storage) ?: return PluginLanEventResponse()
        return runCatching {
            when (request.eventType) {
                PluginLanEventTypes.PEER_CONNECTED -> onPeerConnected(storage, session, request.peerId)
                PluginLanEventTypes.CLIENT_CONNECTED -> onClientConnected(storage, session)
                PluginLanEventTypes.PEER_MESSAGE -> onMessage(storage, session, request.payloadJson, nowMillis)
                PluginLanEventTypes.PEER_DISCONNECTED,
                PluginLanEventTypes.CLIENT_DISCONNECTED,
                -> onDisconnected(storage, session, nowMillis)

                PluginLanEventTypes.SERVER_STOPPED -> onServerStopped(storage, session, nowMillis)

                else -> PluginLanEventResponse()
            }
        }.getOrDefault(PluginLanEventResponse())
    }

    private fun onPeerConnected(
        storage: PluginStorage,
        session: LanSession,
        peerId: String,
    ): PluginLanEventResponse {
        if (session.role != ROLE_HOST) return PluginLanEventResponse()
        val settings = PlayFunStore.loadSettings(storage)
        PlayFunStore.saveLanSession(
            storage,
            session.copy(peerId = peerId, connected = true, lastError = ""),
        )
        return PluginLanEventResponse(
            outbound = listOf(
                PluginLanOutbound(
                    peerId = peerId.ifBlank { null },
                    payloadJson = encode(
                        PeerMessage(
                            type = MSG_WELCOME,
                            name = settings.nickname,
                            boardSize = session.boardSize,
                        ),
                    ),
                ),
            ),
            refreshSourceIds = listOf(PlayFunPlugin.SOURCE_LOBBY),
        )
    }

    private fun onClientConnected(
        storage: PluginStorage,
        session: LanSession,
    ): PluginLanEventResponse {
        if (session.role != ROLE_CLIENT) return PluginLanEventResponse()
        val settings = PlayFunStore.loadSettings(storage)
        PlayFunStore.saveLanSession(
            storage,
            session.copy(connected = true, lastError = ""),
        )
        // 客户端连上即视为准备就绪，并附带昵称供房主展示。
        return PluginLanEventResponse(
            outbound = listOf(
                PluginLanOutbound(
                    peerId = null,
                    payloadJson = encode(
                        PeerMessage(
                            type = MSG_HELLO,
                            name = settings.nickname,
                            boardSize = session.boardSize,
                        ),
                    ),
                ),
            ),
            refreshSourceIds = listOf(PlayFunPlugin.SOURCE_LOBBY),
        )
    }

    private fun onMessage(
        storage: PluginStorage,
        session: LanSession,
        payloadJson: String,
        nowMillis: Long,
    ): PluginLanEventResponse {
        val message = runCatching { playFunJson.decodeFromString<PeerMessage>(payloadJson) }.getOrNull()
            ?: return PluginLanEventResponse()
        return when (message.type) {
            MSG_HELLO -> if (session.role == ROLE_HOST) {
                val settings = PlayFunStore.loadSettings(storage)
                PlayFunStore.saveLanSession(
                    storage,
                    session.copy(
                        opponentName = message.name.ifBlank { "对手" },
                        opponentReady = true,
                        connected = true,
                    ),
                )
                PluginLanEventResponse(
                    outbound = listOf(
                        PluginLanOutbound(
                            peerId = session.peerId.ifBlank { null },
                            payloadJson = encode(
                                PeerMessage(
                                    type = MSG_WELCOME,
                                    name = settings.nickname,
                                    boardSize = session.boardSize,
                                ),
                            ),
                        ),
                    ),
                    refreshSourceIds = listOf(PlayFunPlugin.SOURCE_LOBBY),
                )
            } else {
                PluginLanEventResponse()
            }

            MSG_WELCOME -> if (session.role == ROLE_CLIENT) {
                PlayFunStore.saveLanSession(
                    storage,
                    session.copy(
                        opponentName = message.name.ifBlank { "对手" },
                        opponentReady = true,
                        connected = true,
                        boardSize = sanitizeBoardSize(session.gameId, message.boardSize),
                    ),
                )
                PluginLanEventResponse(refreshSourceIds = listOf(PlayFunPlugin.SOURCE_LOBBY))
            } else {
                PluginLanEventResponse()
            }

            MSG_START -> if (session.role == ROLE_CLIENT) {
                PlayFunRealtimeBus.clear()
                val engine = GameCatalog.engine(session.gameId) ?: return PluginLanEventResponse()
                val startedAt = if (message.startedAt > 0L) message.startedAt else nowMillis
                val side = sanitizeBoardSize(session.gameId, message.boardSize)
                val state = engine.startNew(
                    message.seed,
                    startedAt,
                    playFunOptions(GameMode.LAN_2P, side, localSide = 1),
                )
                PlayFunStore.saveActive(storage, PlayFunStore.LAN_GAME_ID, state)
                PlayFunStore.saveLanSession(
                    storage,
                    session.copy(
                        phase = PHASE_PLAYING,
                        seed = message.seed,
                        startedAt = startedAt,
                        boardSize = side,
                        connected = true,
                        opponentReady = true,
                        matchFinished = false,
                        localResult = "",
                        finishedReason = "",
                        opponentScore = 0,
                        opponentMaxTile = 0,
                    ),
                )
                PluginLanEventResponse(refreshSourceIds = listOf(PlayFunPlugin.SOURCE_LOBBY))
            } else {
                PluginLanEventResponse()
            }

            MSG_PROGRESS -> onProgress(storage, session, message, nowMillis)
            MSG_MOVE -> onRemoteMove(storage, session, message, nowMillis)
            MSG_RT -> onRealtimeFrame(session, message)
            else -> PluginLanEventResponse()
        }
    }

    /** 接收对端高频实时联机帧：纯内存写入 [PlayFunRealtimeBus]，零存储 I/O，立即触发舞台刷新。 */
    private fun onRealtimeFrame(
        session: LanSession,
        message: PeerMessage,
    ): PluginLanEventResponse {
        if (session.phase != PHASE_PLAYING || session.matchFinished) return PluginLanEventResponse()
        val payload = message.move
        if (payload.isBlank()) return PluginLanEventResponse()
        val targetGame = message.gameId.ifBlank { session.gameId }
        PlayFunRealtimeBus.publishIncoming(targetGame, payload)
        return PluginLanEventResponse(refreshSourceIds = listOf(PlayFunPlugin.SOURCE_PLAY))
    }

    /** 回合制棋盘联机：接收对手落子/走子 token 并在本地重放，保持双方局面一致。 */
    private fun onRemoteMove(
        storage: PluginStorage,
        session: LanSession,
        message: PeerMessage,
        nowMillis: Long,
    ): PluginLanEventResponse {
        if (session.phase != PHASE_PLAYING || session.matchFinished) return PluginLanEventResponse()
        val engine = GameCatalog.engine(session.gameId) ?: return PluginLanEventResponse()
        if (engine.lanSyncMode != LanSyncMode.TURN_BASED) return PluginLanEventResponse()
        val state = PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID) ?: return PluginLanEventResponse()
        val step = engine.applyRemoteMove(state, message.move, nowMillis)
        if (!step.changed) return PluginLanEventResponse()
        PlayFunStore.saveActive(storage, PlayFunStore.LAN_GAME_ID, step.state)
        val refreshIds = PlayFunPlugin.playRefreshSources(session.gameId).toList()
        if (step.state.finished) {
            finalizeTurnBasedMatch(
                storage = storage,
                session = session,
                state = step.state,
                result = step.state.result ?: HistoryResult.FINISHED,
                reason = REASON_MOVE,
                nowMillis = nowMillis,
            )
            return PluginLanEventResponse(
                refreshSourceIds = listOf(PlayFunPlugin.SOURCE_LOBBY) + refreshIds,
            )
        }
        return PluginLanEventResponse(refreshSourceIds = refreshIds)
    }

    /** 回合制棋盘联机结算：按本机视角写入历史、结束房间状态；双方各自根据同一局面的本地结果落库。 */
    fun finalizeTurnBasedMatch(
        storage: PluginStorage,
        session: LanSession,
        state: GameStateEnvelope,
        result: HistoryResult,
        reason: String,
        nowMillis: Long,
        noteOverride: String = "",
    ): Pair<LanSession, GameStateEnvelope> {
        val engine = GameCatalog.engine(session.gameId)
        val startedAt = session.startedAt.takeIf { it > 0L }
            ?: state.startedAt.takeIf { it > 0L }
            ?: nowMillis
        val durationMs = (nowMillis - startedAt).coerceAtLeast(0L)
        val durationSec = (durationMs / 1000L).toInt()
        val finished = state.copy(finished = true, result = result, elapsedMs = durationMs)
        val draft = engine?.summarizeForHistory(finished, "") ?: HistoryDraft(
            gameId = session.gameId,
            mode = GameMode.LAN_2P,
            category = GameCatalog.find(session.gameId)?.category ?: GameCategory.BOARD,
            result = result,
            score = state.score,
            maxTile = state.maxTile,
            steps = state.steps,
            durationSec = durationSec,
            boardSize = state.boardSize,
            statsKey = engine?.detailStatsKey(state.boardSize) ?: "",
        )
        val note = noteOverride.ifBlank { draft.note.ifBlank { reasonNote(reason) } }
        PlayFunStore.addHistory(
            storage = storage,
            draft = draft,
            playedAt = nowMillis,
            result = result,
            opponentName = session.opponentName.ifBlank { "对手" },
            opponentScore = null,
            durationSec = durationSec,
            note = note,
        )
        PlayFunStore.saveActive(storage, PlayFunStore.LAN_GAME_ID, finished)
        val updated = session.copy(
            phase = PHASE_FINISHED,
            matchFinished = true,
            localResult = result.name,
            finishedReason = reason,
        )
        PlayFunStore.saveLanSession(storage, updated)
        return updated to finished
    }

    private fun onServerStopped(
        storage: PluginStorage,
        session: LanSession,
        nowMillis: Long,
    ): PluginLanEventResponse {
        if (session.role == ROLE_HOST) {
            PlayFunStore.clearLanSession(storage)
            return PluginLanEventResponse(
                refreshSourceIds = listOf(PlayFunPlugin.SOURCE_LOBBY, PlayFunPlugin.SOURCE_PLAY),
            )
        }
        val engine = GameCatalog.engine(session.gameId)
        if (engine?.lanSyncMode == LanSyncMode.TURN_BASED &&
            session.phase == PHASE_PLAYING &&
            !session.matchFinished
        ) {
            val state = PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID)
            if (state != null) {
                finalizeTurnBasedMatch(
                    storage = storage,
                    session = session.copy(connected = false, opponentReady = false),
                    state = state,
                    result = HistoryResult.WIN,
                    reason = REASON_OPPONENT_LEFT,
                    nowMillis = nowMillis,
                    noteOverride = "房主已结束房间",
                )
            }
        }
        return PluginLanEventResponse(
            refreshSourceIds = listOf(PlayFunPlugin.SOURCE_LOBBY, PlayFunPlugin.SOURCE_PLAY),
        )
    }

    private fun sanitizeBoardSize(gameId: String, raw: Int): Int =
        GameCatalog.engine(gameId)?.sanitizeBoardSize(raw) ?: raw

    private fun onProgress(
        storage: PluginStorage,
        session: LanSession,
        message: PeerMessage,
        nowMillis: Long,
    ): PluginLanEventResponse {
        // progress 分数协议仅用于 2048 竞速；回合制棋盘通过 move 同步，不处理分数进度。
        val progressEngine = GameCatalog.engine(session.gameId)
        if (progressEngine != null && progressEngine.lanSyncMode != LanSyncMode.RACE) {
            return PluginLanEventResponse()
        }
        val updated = session.copy(
            opponentScore = message.score.coerceAtLeast(0),
            opponentMaxTile = message.maxTile.coerceAtLeast(0),
        )
        if (message.finished && updated.phase == PHASE_PLAYING && !updated.matchFinished) {
            val state = PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID)
            val result = when (message.reason) {
                REASON_TIMEOUT -> when {
                    state == null -> HistoryResult.LOSE
                    state.score > message.score -> HistoryResult.WIN
                    state.score < message.score -> HistoryResult.LOSE
                    else -> HistoryResult.FINISHED
                }

                // 对手率先达成目标或主动结束 → 我方判负；对手棋盘锁死或主动退出 → 我方获胜。
                REASON_BLOCKED, REASON_END -> HistoryResult.WIN
                else -> HistoryResult.LOSE
            }
            finalizeMatch(
                storage = storage,
                session = updated,
                envelope = state,
                result = result,
                reason = message.reason.ifBlank { REASON_TARGET },
                nowMillis = nowMillis,
                notifyOpponent = false,
            )
            return PluginLanEventResponse(
                refreshSourceIds = listOf(PlayFunPlugin.SOURCE_LOBBY, PlayFunPlugin.SOURCE_PLAY),
            )
        }
        PlayFunStore.saveLanSession(storage, updated)
        return PluginLanEventResponse(
            refreshSourceIds = if (updated.phase == PHASE_PLAYING) {
                listOf(PlayFunPlugin.SOURCE_LOBBY, PlayFunPlugin.SOURCE_PLAY)
            } else {
                listOf(PlayFunPlugin.SOURCE_LOBBY)
            },
        )
    }

    private fun onDisconnected(
        storage: PluginStorage,
        session: LanSession,
        nowMillis: Long,
    ): PluginLanEventResponse {
        val updated = session.copy(connected = false, opponentReady = false)
        if (session.phase == PHASE_PLAYING && !session.matchFinished) {
            val state = PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID)
            val engine = GameCatalog.engine(session.gameId)
            if (engine?.lanSyncMode == LanSyncMode.TURN_BASED) {
                if (state != null) {
                    finalizeTurnBasedMatch(
                        storage = storage,
                        session = updated,
                        state = state,
                        result = HistoryResult.WIN,
                        reason = REASON_OPPONENT_LEFT,
                        nowMillis = nowMillis,
                        noteOverride = "对手已断开",
                    )
                } else {
                    PlayFunStore.saveLanSession(storage, updated)
                }
                return PluginLanEventResponse(
                    refreshSourceIds = listOf(PlayFunPlugin.SOURCE_LOBBY, PlayFunPlugin.SOURCE_PLAY),
                )
            }
            finalizeMatch(
                storage = storage,
                session = updated,
                envelope = state,
                result = HistoryResult.WIN,
                reason = REASON_OPPONENT_LEFT,
                nowMillis = nowMillis,
                notifyOpponent = false,
            )
            return PluginLanEventResponse(
                refreshSourceIds = listOf(PlayFunPlugin.SOURCE_LOBBY, PlayFunPlugin.SOURCE_PLAY),
            )
        }
        PlayFunStore.saveLanSession(
            storage,
            updated.copy(
                lastError = if (session.phase == PHASE_LOBBY) "连接已断开" else session.lastError,
            ),
        )
        return PluginLanEventResponse(refreshSourceIds = listOf(PlayFunPlugin.SOURCE_LOBBY))
    }

    /**
     * 竞速结算：写入历史记录、把本地局面标记为已结束，并在需要时通知对手。
     * 返回更新后的房间状态与结束后的局面。
     */
    fun finalizeMatch(
        storage: PluginStorage,
        session: LanSession,
        envelope: GameStateEnvelope?,
        result: HistoryResult,
        reason: String,
        nowMillis: Long,
        notifyOpponent: Boolean,
    ): Pair<LanSession, GameStateEnvelope?> {
        val engine = GameCatalog.engine(session.gameId)
        val side = TwentyFortyEightEngine.sanitizeBoardSize(session.boardSize)
        val base = envelope ?: engine?.startNew(
            session.seed,
            session.startedAt.takeIf { it > 0L } ?: nowMillis,
            mapOf(
                TwentyFortyEightEngine.OPTION_BOARD_SIZE to side.toString(),
                TwentyFortyEightEngine.OPTION_MODE to GameMode.LAN_2P.name,
            ),
        )
        val startedAt = session.startedAt.takeIf { it > 0L } ?: base?.startedAt ?: nowMillis
        val durationMs = (nowMillis - startedAt).coerceAtLeast(0L)
        val durationSec = (durationMs / 1000L).toInt()
        val finished = base?.copy(
            finished = true,
            result = result,
            elapsedMs = durationMs,
        )
        val draftBase = if (engine != null && base != null) {
            engine.summarizeForHistory(base, "")
        } else {
            HistoryDraft(
                gameId = session.gameId,
                mode = GameMode.LAN_2P,
                category = GameCatalog.find(session.gameId)?.category ?: GameCategory.PUZZLE,
                result = result,
                score = base?.score ?: 0,
                maxTile = base?.maxTile ?: 0,
                steps = base?.steps ?: 0,
                durationSec = durationSec,
                boardSize = side,
                statsKey = TwentyFortyEightEngine.statsKey(side),
            )
        }
        PlayFunStore.addHistory(
            storage = storage,
            draft = draftBase,
            playedAt = nowMillis,
            result = result,
            opponentName = session.opponentName.ifBlank { "对手" },
            opponentScore = session.opponentScore,
            durationSec = durationSec,
            note = reasonNote(reason),
        )
        if (finished != null) {
            PlayFunStore.saveActive(storage, PlayFunStore.LAN_GAME_ID, finished)
        }
        val updated = session.copy(
            phase = PHASE_FINISHED,
            matchFinished = true,
            localResult = result.name,
            finishedReason = reason,
        )
        PlayFunStore.saveLanSession(storage, updated)
        if (notifyOpponent && session.connected && finished != null) {
            sendProgress(updated, finished, finished = true, reason = reason)
        }
        return updated to finished
    }

    /** 3 分钟限时检查；超时按总分结算，平局记为 FINISHED。 */
    fun maybeTimeout(
        storage: PluginStorage,
        session: LanSession,
        state: GameStateEnvelope,
        nowMillis: Long,
    ): Pair<LanSession, GameStateEnvelope> {
        val limit = TwentyFortyEightEngine.RACE_TIME_LIMIT_MS
        if (session.phase != PHASE_PLAYING || session.matchFinished || session.startedAt <= 0L) {
            return session to state
        }
        if (nowMillis - session.startedAt < limit) return session to state
        val result = when {
            state.score > session.opponentScore -> HistoryResult.WIN
            state.score < session.opponentScore -> HistoryResult.LOSE
            else -> HistoryResult.FINISHED
        }
        val (updatedSession, updatedState) = finalizeMatch(
            storage = storage,
            session = session,
            envelope = state,
            result = result,
            reason = REASON_TIMEOUT,
            nowMillis = nowMillis,
            notifyOpponent = true,
        )
        return updatedSession to (updatedState ?: state)
    }

    fun reasonNote(reason: String): String = when (reason) {
        REASON_TARGET -> "率先合出 512"
        REASON_TIMEOUT -> "限时结束比总分"
        REASON_BLOCKED -> "棋盘无法继续移动"
        REASON_END -> "主动结束"
        REASON_OPPONENT_LEFT -> "对手已断开"
        REASON_MOVE -> ""
        else -> ""
    }
}
