package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginAction
import com.lifehub.pluginapi.PluginActionContext
import com.lifehub.pluginapi.PluginActionResult
import com.lifehub.pluginapi.PluginDataItem
import com.lifehub.pluginapi.PluginDataResult
import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginPageDataContext
import com.lifehub.pluginapi.PluginQrCodeData
import com.lifehub.pluginapi.PluginQrScanContract
import com.lifehub.pluginapi.PluginStorage

internal fun PlayFunPlugin.lobbyCreate(context: PluginActionContext): PluginActionResult {
    val storage = storageOrNull(context) ?: return failure("需要存储授权")
    val params = context.request.params
    val session = PlayFunStore.loadLanSession(storage)
    val gameId = resolveGameId(storage, params, session)
    val definition = GameCatalog.find(gameId) ?: return failure("未知游戏：$gameId")
    if (!definition.supportsLan) return failure("该游戏不支持联机")
    val engine = GameCatalog.engine(gameId)
    val settings = PlayFunStore.loadSettings(storage)
    val side = if (engine?.hasBoardSizeOption == true) {
        TwentyFortyEightEngine.sanitizeBoardSize(
            TwentyFortyEightEngine.parseBoardSize(params["board_size"]) ?: settings.boardSize,
        )
    } else {
        engine?.sanitizeBoardSize(0) ?: 0
    }
    return try {
        val status = PlayFunLan.bridge().startHost(gameId.take(40))
        PlayFunStore.clearLanSession(storage)
        if (engine?.hasBoardSizeOption == true && settings.boardSize != side) {
            PlayFunStore.saveSettings(storage, settings.copy(boardSize = side))
        }
        rememberGame(storage, gameId)
        PlayFunStore.saveLanSession(
            storage,
            LanSession(
                role = PlayFunLan.ROLE_HOST,
                gameId = gameId,
                phase = PlayFunLan.PHASE_LOBBY,
                port = status.port,
                addresses = status.addresses,
                lastError = status.lastError.orEmpty(),
                boardSize = side,
            ),
        )
        okRefresh(SOURCE_LOBBY, message = "房间已创建：端口 ${status.port}")
    } catch (error: Exception) {
        failure(error.message ?: "创建房间失败")
    }
}

internal fun PlayFunPlugin.lobbyJoin(context: PluginActionContext): PluginActionResult {
    val storage = storageOrNull(context) ?: return failure("需要存储授权")
    val params = context.request.params
    val host = params["host"].orEmpty().trim()
    if (host.isBlank()) return failure("请填写房主 IP 地址")
    val portText = params["port"].orEmpty().trim()
    val port = portText.toIntOrNull() ?: return failure("端口必须是数字，例如 19090")
    val session = PlayFunStore.loadLanSession(storage)
    val gameId = resolveGameId(storage, params, session)
    val definition = GameCatalog.find(gameId) ?: return failure("未知游戏：$gameId")
    if (!definition.supportsLan) return failure("该游戏不支持联机")
    val engine = GameCatalog.engine(gameId)

    var settings = PlayFunStore.loadSettings(storage)
    val token = settings.playerToken.ifBlank {
        "guest-" + (1000..9999).random()
    }
    if (token != settings.playerToken) {
        settings = PlayFunStore.saveSettings(storage, settings.copy(playerToken = token))
    }
    val side = if (engine?.hasBoardSizeOption == true) {
        TwentyFortyEightEngine.sanitizeBoardSize(settings.boardSize)
    } else {
        engine?.sanitizeBoardSize(0) ?: 0
    }
    return try {
        PlayFunLan.bridge().join(host, port, token)
        PlayFunStore.clearLanSession(storage)
        rememberGame(storage, gameId)
        PlayFunStore.saveLanSession(
            storage,
            LanSession(
                role = PlayFunLan.ROLE_CLIENT,
                gameId = gameId,
                phase = PlayFunLan.PHASE_LOBBY,
                host = host,
                port = port,
                playerToken = token,
                boardSize = side,
            ),
        )
        okRefresh(SOURCE_LOBBY, message = "正在加入 $host:$port")
    } catch (error: Exception) {
        failure(error.message ?: "加入房间失败")
    }
}

/** 请求宿主打开内置扫码页；旧宿主没有扫码能力时提示手动输入。 */
internal fun PlayFunPlugin.lobbyScan(context: PluginActionContext): PluginActionResult {
    if (!PlayFunRuntime.qrScanSupported()) {
        return failure("当前 LifeHub 版本不支持扫码加入，请手动输入房主 IP 与端口")
    }
    return PluginActionResult.RequestQrScan(
        onResultActionId = ACTION_LOBBY_SCAN_RESULT,
        title = "扫码加入房间",
        hint = "将房主屏幕上的房间二维码放入取景框",
    )
}

/** 宿主扫码回调：解析房间二维码并复用与手动输入完全相同的加入流程。 */
internal fun PlayFunPlugin.lobbyScanResult(context: PluginActionContext): PluginActionResult {
    val storage = storageOrNull(context) ?: return failure("需要存储授权")
    val payload = context.request.params[PluginQrScanContract.PARAM_PAYLOAD]
    val target = PlayFunQrCode.parse(payload)
        ?: return failure("二维码不是有效的玩趣房间码")
    val engine = GameCatalog.engine(target.gameId)
    val settings = PlayFunStore.loadSettings(storage)
    if (engine?.hasBoardSizeOption == true && target.boardSize != null &&
        settings.boardSize != target.boardSize
    ) {
        PlayFunStore.saveSettings(storage, settings.copy(boardSize = target.boardSize))
    }
    val joinParams = mapOf(
        "host" to target.host,
        "port" to target.port.toString(),
        "gameId" to target.gameId,
    )
    return lobbyJoin(context.copy(request = context.request.copy(params = joinParams)))
}

internal fun PlayFunPlugin.lobbyBoardSize(context: PluginActionContext): PluginActionResult {
    val storage = storageOrNull(context) ?: return failure("需要存储授权")
    val side = TwentyFortyEightEngine.parseBoardSize(context.request.params["board_size"])
        ?: return failure("不支持的棋盘规格")
    val session = PlayFunStore.loadLanSession(storage)
    val gameId = session?.gameId ?: PlayFunStore.loadSettings(storage).lastGameId
    val engine = GameCatalog.engine(gameId)
    if (engine != null && !engine.hasBoardSizeOption) {
        return failure("该游戏棋盘规格固定，无需切换")
    }
    if (session != null) {
        if (session.role != PlayFunLan.ROLE_HOST) {
            return failure("棋盘规格由房主选定")
        }
        if (session.phase != PlayFunLan.PHASE_LOBBY) {
            return failure("对局开始后不能修改棋盘规格")
        }
        PlayFunStore.saveLanSession(storage, session.copy(boardSize = side))
    }
    val settings = PlayFunStore.loadSettings(storage)
    if (settings.boardSize != side) {
        PlayFunStore.saveSettings(storage, settings.copy(boardSize = side))
    }
    return okRefresh(SOURCE_LOBBY, message = "棋盘规格：${boardSizeLabel(side)}")
}

internal fun PlayFunPlugin.lobbyRefresh(context: PluginActionContext): PluginActionResult {
    val storage = storageOrNull(context) ?: return failure("需要存储授权")
    val session = PlayFunStore.loadLanSession(storage) ?: return failure("当前没有联机房间")
    return try {
        val status = PlayFunLan.bridge().status()
        val peerId = status.connectedPeers.firstOrNull().orEmpty()
        val connected = if (session.role == PlayFunLan.ROLE_HOST) {
            status.connectedPeers.isNotEmpty()
        } else {
            status.active
        }
        PlayFunStore.saveLanSession(
            storage,
            session.copy(
                port = if (status.port > 0) status.port else session.port,
                addresses = if (session.role == PlayFunLan.ROLE_HOST && status.addresses.isNotEmpty()) {
                    status.addresses
                } else {
                    session.addresses
                },
                peerId = if (session.role == PlayFunLan.ROLE_HOST && peerId.isNotBlank()) {
                    peerId
                } else {
                    session.peerId
                },
                connected = connected,
                lastError = status.lastError ?: session.lastError,
            ),
        )
        okRefresh(SOURCE_LOBBY, message = "状态已刷新")
    } catch (error: Exception) {
        failure(error.message ?: "刷新联机状态失败")
    }
}

internal fun PlayFunPlugin.lobbyStart(context: PluginActionContext): PluginActionResult {
    val storage = storageOrNull(context) ?: return failure("需要存储授权")
    val session = PlayFunStore.loadLanSession(storage) ?: return failure("请先创建或加入房间")
    if (session.phase == PlayFunLan.PHASE_PLAYING) {
        return Navigate(playPageId(session.gameId), mapOf("gameId" to session.gameId, "mode" to "lan"))
    }
    if (session.phase == PlayFunLan.PHASE_FINISHED) {
        return failure("本局已结束，请重新创建房间")
    }
    if (session.role == PlayFunLan.ROLE_CLIENT) {
        return failure("等待房主开始对局，开始后再次点击进入对局")
    }
    if (!session.connected) return failure("等待对手加入房间")
    if (!session.opponentReady) return failure("等待对手准备完成")
    val engine = GameCatalog.engine(session.gameId) ?: return failure("玩法引擎不可用")
    val startedAt = now()
    val seed = PlayFunRuntime.seedGenerator()
    val side = engine.sanitizeBoardSize(session.boardSize)
    PlayFunRealtimeBus.clear()
    val state = engine.startNew(
        seed,
        startedAt,
        playFunOptions(GameMode.LAN_2P, side, localSide = 0),
    )
    PlayFunStore.saveActive(storage, PlayFunStore.LAN_GAME_ID, state)
    PlayFunStore.saveLanSession(
        storage,
        session.copy(
            phase = PlayFunLan.PHASE_PLAYING,
            seed = seed,
            startedAt = startedAt,
            boardSize = side,
            matchFinished = false,
            localResult = "",
            finishedReason = "",
            opponentScore = 0,
            opponentMaxTile = 0,
            lastError = "",
        ),
    )
    PlayFunLan.sendMessage(
        session,
        PlayFunLan.PeerMessage(
            type = PlayFunLan.MSG_START,
            gameId = session.gameId,
            seed = seed,
            startedAt = startedAt,
            boardSize = side,
        ),
    )
    return Navigate(playPageId(session.gameId), mapOf("gameId" to session.gameId, "mode" to "lan"))
}

internal fun PlayFunPlugin.lobbyLeave(context: PluginActionContext): PluginActionResult {
    val storage = storageOrNull(context) ?: return failure("需要存储授权")
    val session = PlayFunStore.loadLanSession(storage)
    if (session != null) {
        endLanSession(storage, session, now())
    }
    return okRefresh(SOURCE_LOBBY, message = "已离开房间")
}

/** 结束当前联机会话：进行中的对局按主动结束记为负并通知对手（回合制由对端据断线判胜），然后停止/离开宿主会话。 */
internal fun PlayFunPlugin.endLanSession(storage: PluginStorage, session: LanSession, nowMillis: Long) {
    PlayFunRealtimeBus.clear()
    if (session.phase == PlayFunLan.PHASE_PLAYING && !session.matchFinished) {
        val state = PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID)
        val engine = GameCatalog.engine(session.gameId)
        if (engine?.lanSyncMode == LanSyncMode.TURN_BASED) {
            if (state != null) {
                PlayFunLan.finalizeTurnBasedMatch(
                    storage = storage,
                    session = session,
                    state = state,
                    result = HistoryResult.LOSE,
                    reason = PlayFunLan.REASON_END,
                    nowMillis = nowMillis,
                    noteOverride = "主动结束",
                )
            }
        } else {
            val finished = state?.copy(
                finished = true,
                result = HistoryResult.LOSE,
                elapsedMs = (nowMillis - state.startedAt).coerceAtLeast(0L),
            )
            PlayFunLan.finalizeMatch(
                storage = storage,
                session = session,
                envelope = finished,
                result = HistoryResult.LOSE,
                reason = PlayFunLan.REASON_END,
                nowMillis = nowMillis,
                notifyOpponent = true,
            )
        }
    }
    runCatching {
        if (session.role == PlayFunLan.ROLE_HOST) {
            PlayFunLan.bridge().stopHost()
        } else {
            PlayFunLan.bridge().leave()
        }
    }
    PlayFunStore.clearLanSession(storage)
}

internal fun PlayFunPlugin.loadLobby(context: PluginPageDataContext): PluginDataResult {
    val storage = storageOrNull(context) ?: return storageError()
    val params = context.request.params
    val session = PlayFunStore.loadLanSession(storage)
    val gameId = resolveGameId(storage, params, session)
    val definition = GameCatalog.find(gameId)
    val engine = GameCatalog.engine(gameId)
    val metrics = ArrayList<PluginMetric>()
    val items = ArrayList<PluginDataItem>()

    if (session == null) {
        val side = if (engine?.hasBoardSizeOption == true) {
            TwentyFortyEightEngine.sanitizeBoardSize(PlayFunStore.loadSettings(storage).boardSize)
        } else {
            engine?.sanitizeBoardSize(0) ?: 0
        }
        metrics.add(PluginMetric(label = "状态", value = "未创建房间"))
        metrics.add(PluginMetric(label = "游戏", value = definition?.name ?: "-"))
        metrics.add(PluginMetric(label = "规格", value = boardLabelOf(gameId, side)))
        metrics.add(PluginMetric(label = "房间地址", value = "-"))
        items.add(
            PluginDataItem(
                id = "hint_host",
                title = "我要当房主",
                subtitle = if (engine?.hasBoardSizeOption == true) {
                    "先选好棋盘规格并点击「创建房间」，再把显示的 IP 与端口告诉对手。"
                } else {
                    "点击「创建房间」，再把显示的 IP、端口（或二维码）告诉对手。"
                },
                leadingText = "🏠",
            ),
        )
        items.add(
            PluginDataItem(
                id = "hint_join",
                title = "我要加入",
                subtitle = "与房主连接同一热点/局域网，扫描房主屏幕二维码或输入 IP 与端口加入，棋盘规则由房主同步。",
                leadingText = "🔗",
            ),
        )
        return PluginDataResult(
            metrics = metrics,
            items = items,
            fieldValues = if (engine?.hasBoardSizeOption == true) {
                mapOf("board_size" to boardSizeValue(side))
            } else {
                emptyMap()
            },
            emptyTitle = "尚未创建房间",
            emptyMessage = "点击「创建房间」，或输入 IP 与端口加入。",
        )
    }

    val side = engine?.sanitizeBoardSize(session.boardSize) ?: session.boardSize
    val boardText = boardLabelOf(session.gameId, side)
    val endpoint = if (session.port > 0) ":${session.port}" else ""
    val addressText = when {
        session.role == PlayFunLan.ROLE_HOST && session.addresses.isNotEmpty() ->
            session.addresses.joinToString(" / ") + endpoint

        session.host.isNotBlank() -> session.host + endpoint
        else -> "-"
    }
    val phaseText = when (session.phase) {
        PlayFunLan.PHASE_PLAYING -> "对局进行中"
        PlayFunLan.PHASE_FINISHED -> "对局已结束：${resultText(resultFromName(session.localResult))}"
        else -> if (session.connected) "已连接，等待开始" else "等待连接"
    }
    val opponentText = when {
        session.opponentName.isNotBlank() -> session.opponentName
        session.connected -> "已连接"
        else -> "-"
    }
    val sessionEngine = GameCatalog.engine(session.gameId)
    val roomQr = if (
        session.role == PlayFunLan.ROLE_HOST &&
        session.phase == PlayFunLan.PHASE_LOBBY &&
        session.addresses.isNotEmpty() &&
        session.port > 0
    ) {
        PluginQrCodeData(
            payload = PlayFunQrCode.encode(
                host = session.addresses.first(),
                port = session.port,
                gameId = session.gameId,
                boardSize = if (sessionEngine?.hasBoardSizeOption == true) side else null,
            ),
            label = "对手扫码加入房间",
            hint = "同一热点 / 局域网下，在加入页点「扫码加入房间」扫描此二维码",
        )
    } else {
        null
    }
    metrics.add(PluginMetric(label = "状态", value = phaseText))
    metrics.add(
        PluginMetric(
            label = "角色",
            value = if (session.role == PlayFunLan.ROLE_HOST) "房主" else "加入者",
        ),
    )
    metrics.add(PluginMetric(label = "房间地址", value = addressText))
    metrics.add(PluginMetric(label = "规格", value = boardText))
    metrics.add(PluginMetric(label = "对手", value = opponentText))

    items.add(
        PluginDataItem(
            id = "room",
            title = "游戏：${definition?.name ?: session.gameId} · $boardText",
            subtitle = "房间地址 $addressText · 棋盘 $boardText",
            leadingText = definition?.icon ?: "🎮",
            badge = if (session.role == PlayFunLan.ROLE_HOST) "房主" else "加入者",
            roomy = true,
        ),
    )
    items.add(
        PluginDataItem(
            id = "guide",
            title = if (session.role == PlayFunLan.ROLE_HOST) "等待对手加入" else "等待房主开始",
            subtitle = if (session.role == PlayFunLan.ROLE_HOST) {
                "让对手连接同一热点并扫描上方二维码或输入 IP 与端口；对手准备完成后即可开始对局。"
            } else {
                "连接成功后会自动发送准备信息；房主开始对局后，这里会出现「进入对局」入口。"
            },
            leadingText = "📡",
        ),
    )
    if (session.lastError.isNotBlank()) {
        items.add(
            PluginDataItem(
                id = "error",
                title = "最近错误",
                subtitle = session.lastError,
                leadingText = "⚠️",
                tone = PluginDataTone.NEGATIVE,
            ),
        )
    }
    val lanGame = PlayFunStore.loadActive(storage, PlayFunStore.LAN_GAME_ID)
    if (lanGame != null && session.phase != PlayFunLan.PHASE_LOBBY) {
        items.add(
            PluginDataItem(
                id = "enter_game",
                title = if (lanGame.finished) "对局已结束" else "对局进行中",
                subtitle = "点击进入对局页面查看棋盘与比分",
                leadingText = "🎯",
                trailing = "进入",
                tone = PluginDataTone.POSITIVE,
                clickAction = PluginAction.Navigate(
                    playPageId(session.gameId),
                    mapOf("gameId" to session.gameId, "mode" to "lan"),
                ),
            ),
        )
    }
    return PluginDataResult(
        metrics = metrics,
        items = items,
        qrCode = roomQr,
        fieldValues = if (sessionEngine?.hasBoardSizeOption == true) {
            mapOf("board_size" to boardSizeValue(side))
        } else {
            emptyMap()
        },
    )
}
