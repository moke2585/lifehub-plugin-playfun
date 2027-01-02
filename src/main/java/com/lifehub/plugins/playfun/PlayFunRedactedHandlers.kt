package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginAction
import com.lifehub.pluginapi.PluginActionContext
import com.lifehub.pluginapi.PluginActionResult
import com.lifehub.pluginapi.PluginConfirmDialog
import com.lifehub.pluginapi.PluginDataItem
import com.lifehub.pluginapi.PluginDataResult
import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginPageDataContext

/** 《涂黑档案》：单人模式下切换案件卷宗并开始新侦查（支持从档案馆封面拆封直接进入证据墙）。 */
internal fun PlayFunPlugin.redactedSelectCase(context: PluginActionContext): PluginActionResult {
    val storage = storageOrNull(context) ?: return failure("需要存储授权")
    val params = context.request.params
    val caseId = params["caseId"].orEmpty().ifBlank { params["redacted_case"].orEmpty() }.trim()
    val navigateToPlay = params["navigateToPlay"] == "true"
    val engine = GameCatalog.engine(GameCatalog.ID_REDACTED) ?: return failure("玩法引擎不可用")
    val ctx = resolvePlay(storage, params)
    if (ctx != null && ctx.mode == GameMode.LAN_2P) {
        return failure("双人合作期间不可中途切换案卷")
    }
    val selected = RedactedCaseLibrary.find(caseId)
    val now = now()
    val fresh = engine.startNew(
        seed = now,
        nowMillis = now,
        options = mapOf(
            PLAYFUN_OPTION_MODE to GameMode.SINGLE.name,
            "caseId" to selected.id,
        ),
    )
    PlayFunStore.saveActive(storage, engine.singleActiveKey(fresh.boardSize), fresh)
    rememberGame(storage, GameCatalog.ID_REDACTED)
    return if (navigateToPlay) {
        PluginActionResult.Navigate(
            pageId = "redacted_play",
            params = mapOf("gameId" to GameCatalog.ID_REDACTED),
        )
    } else {
        okRefresh(
            *playRefreshSources(GameCatalog.ID_REDACTED),
            message = "已拆封 ${selected.code}《${selected.title}》",
        )
    }
}

/** 机密档案馆：展示 4 份牛皮纸机密档案袋封面，点击拆封进入软木证据墙。 */
internal fun PlayFunPlugin.loadRedactedCases(context: PluginPageDataContext): PluginDataResult {
    val storage = storageOrNull(context) ?: return storageError()
    val ctx = resolvePlay(storage, context.request.params + mapOf("gameId" to GameCatalog.ID_REDACTED))
    val engine = GameCatalog.engine(GameCatalog.ID_REDACTED) as? RedactedGameEngine
    val activeCaseId = if (ctx != null && engine != null) engine.decodeBoard(ctx.state).caseId else null
    val solvedNotes = PlayFunStore.loadHistory(storage)
        .filter { GameCatalog.normalizeId(it.gameId) == GameCatalog.ID_REDACTED && it.result == HistoryResult.WIN }
        .map { it.note }

    val items = RedactedCaseLibrary.cases.map { c ->
        val solved = solvedNotes.any { it.contains(c.code) || it.contains(c.title) }
        val isActive = c.id == activeCaseId
        PluginDataItem(
            id = c.id,
            title = "${c.code} · ${c.title}",
            subtitle = c.subtitle,
            coverAsset = c.coverAsset,
            badge = when {
                isActive -> "正在侦查"
                solved -> "已结案"
                else -> "绝密待查"
            },
            tone = when {
                isActive -> PluginDataTone.NEGATIVE
                solved -> PluginDataTone.POSITIVE
                else -> PluginDataTone.NEUTRAL
            },
            footer = "${c.suspects.size} 名嫌疑人 · ${c.clues.size} 份涂黑笔录 · 点击拆封",
            titleMaxLines = 2,
            subtitleMaxLines = 2,
            clickAction = PluginAction.Host(
                actionId = ACTION_REDACTED_CASE,
                params = mapOf(
                    "gameId" to GameCatalog.ID_REDACTED,
                    "caseId" to c.id,
                    "navigateToPlay" to "true",
                ),
            ),
        )
    }
    return PluginDataResult(items = items)
}

/** 3D 机密卷宗翻页阅读器数据源。 */
internal fun PlayFunPlugin.loadRedactedDossier(context: PluginPageDataContext): PluginDataResult {
    val storage = storageOrNull(context) ?: return storageError()
    val ctx = resolvePlay(storage, context.request.params + mapOf("gameId" to GameCatalog.ID_REDACTED))
        ?: return PluginDataResult(emptyTitle = "暂无卷宗", emptyMessage = "请先从档案馆拆封一宗案件。")
    val engine = GameCatalog.engine(GameCatalog.ID_REDACTED) as? RedactedGameEngine
        ?: return PluginDataResult(emptyTitle = "引擎不可用", isError = true)
    return PluginDataResult(book = engine.buildDossierBook(ctx.state))
}

/** 离线沙箱 WebStage 一站式结构化快照数据源（符合宿主所有字段长度校验）。 */
internal fun PlayFunPlugin.loadRedactedSnapshot(context: PluginPageDataContext): PluginDataResult {
    val storage = storageOrNull(context) ?: return storageError()
    val ctx = resolvePlay(storage, context.request.params + mapOf("gameId" to GameCatalog.ID_REDACTED))
        ?: return PluginDataResult(emptyTitle = "暂无卷宗", emptyMessage = "请从大厅进入《涂黑档案》。")
    val engine = GameCatalog.engine(GameCatalog.ID_REDACTED) as? RedactedGameEngine
        ?: return PluginDataResult(emptyTitle = "引擎不可用", isError = true)
    val board = engine.decodeBoard(ctx.state)
    val caseData = RedactedCaseLibrary.find(board.caseId)
    val revealedSet = board.revealedIds.toSet()
    val provenSet = board.provenContradictionIds.toSet()
    val implicatedIds = engine.provenContradictions(caseData, provenSet)
        .map { it.implicatesSuspectId }
        .toSet()
    val solvedNotes = PlayFunStore.loadHistory(storage)
        .filter { GameCatalog.normalizeId(it.gameId) == GameCatalog.ID_REDACTED && it.result == HistoryResult.WIN }
        .map { it.note }

    val items = ArrayList<PluginDataItem>()
    RedactedCaseLibrary.cases.forEach { c ->
        val solved = solvedNotes.any { it.contains(c.code) || it.contains(c.title) }
        items += PluginDataItem(
            id = "case:${c.id}",
            title = "${c.code} · ${c.title}",
            subtitle = c.subtitle,
            coverAsset = c.coverAsset,
            badge = when {
                c.id == caseData.id -> "正在侦查"
                solved -> "已结案"
                else -> "绝密待查"
            },
            footer = "${c.suspects.size} 名嫌疑人 · ${c.clues.size} 份笔录",
        )
    }
    caseData.timeline.forEachIndexed { idx, line ->
        items += PluginDataItem(id = "timeline:$idx", title = line)
    }
    caseData.suspects.forEach { s ->
        val badge = when {
            ctx.state.finished && s.id == caseData.culpritId -> "本案真凶"
            ctx.state.finished && s.id == board.accusedSuspectId -> "已指认"
            s.id in implicatedIds -> "谎言击穿"
            else -> "嫌疑人"
        }
        items += PluginDataItem(
            id = "suspect:${s.id}",
            title = s.name,
            subtitle = s.alibiSummary,
            footer = s.role,
            badge = badge,
            leadingArtAsset = s.portraitAsset,
        )
    }
    caseData.clues.forEach { clue ->
        val revealed = clue.id in revealedSet || ctx.state.finished
        val viewable = engine.canViewClueContent(ctx.state, board, clue)
        val faxShared = clue.id in board.sharedClueIds
        val canReveal = !ctx.state.finished && !revealed &&
            (ctx.mode == GameMode.SINGLE || clue.ownerSide == ctx.state.localSide)
        val ownerLabel = if (clue.ownerSide == 0) "探员 A" else "探员 B"
        val status = when {
            viewable -> "revealed"
            revealed -> "partner_revealed"
            canReveal -> "sealed"
            else -> "locked"
        }
        items += PluginDataItem(
            id = "clue:${clue.id}",
            title = "${clue.code}|${clue.source}|${clue.ownerSide}|${if (faxShared) "1" else "0"}",
            subtitle = when {
                viewable -> clue.text
                revealed -> "【双盲加密】$ownerLabel 已拆封检视，请口头比对细节，或由搭档加密传真共享。"
                else -> clue.redactedHint
            },
            badge = status,
            leadingText = if (clue.isEvidence) "evidence" else "testimony",
            footer = when {
                viewable && faxShared -> "📠 已加密传真共享"
                viewable -> board.filedBy[clue.id]?.let { "由 $it 拆封" } ?: "公开档案"
                revealed -> "🔒 $ownerLabel 已阅 · 口头核对"
                canReveal -> "轻触拆封黑条"
                else -> "仅限 $ownerLabel 拆封"
            },
        )
    }
    caseData.methodOptions.forEach { opt ->
        items += PluginDataItem(
            id = "method:${opt.id}",
            title = opt.label,
        )
    }
    caseData.motiveOptions.forEach { opt ->
        items += PluginDataItem(
            id = "motive:${opt.id}",
            title = opt.label,
        )
    }
    caseData.contradictions.forEach { c ->
        val proven = c.id in provenSet
        if (proven || ctx.state.finished) {
            items += PluginDataItem(
                id = "conflict:${c.id}",
                title = c.title,
                subtitle = c.explanation,
                footer = c.confrontationLine,
                badge = if (proven) "proven" else "missed",
                leadingText = "${c.clueA}|${c.clueB}|${c.implicatesSuspectId}",
            )
        }
    }

    return PluginDataResult(
        items = items,
        motionBoard = engine.renderBoard(ctx.state, ""),
        fieldValues = mapOf(
            "caseId" to caseData.id,
            "caseCode" to caseData.code,
            "caseTitle" to caseData.title,
            "caseSubtitle" to caseData.subtitle,
            "briefing" to caseData.briefing,
            "mode" to ctx.mode.name,
            "localSide" to ctx.state.localSide.toString(),
            "credits" to board.credits.toString(),
            "score" to ctx.state.score.toString(),
            "finished" to ctx.state.finished.toString(),
            "result" to (ctx.state.result?.name ?: ""),
            "grade" to engine.detectiveGrade(ctx.state, board),
            "culpritId" to if (ctx.state.finished) caseData.culpritId else "",
            "accusedSuspectId" to (board.accusedSuspectId ?: ""),
            "accusedMethodId" to (board.accusedMethodId ?: ""),
            "accusedMotiveId" to (board.accusedMotiveId ?: ""),
            "correctMethodId" to if (ctx.state.finished) caseData.correctMethodId else "",
            "correctMotiveId" to if (ctx.state.finished) caseData.correctMotiveId else "",
            "selectedClueId" to (board.selectedClueId ?: ""),
            "pingedClueId" to (board.pingedClueId ?: ""),
            "pingedBySide" to (board.pingedBySide?.toString() ?: ""),
            "faxUsed" to board.sharedClueIds.size.toString(),
            "faxLimit" to RedactedBoardState.MAX_FAX_SHARES.toString(),
            "sharedClueIds" to board.sharedClueIds.joinToString(","),
            "lastConfrontation" to board.lastConfrontation,
            "truthSummary" to if (ctx.state.finished) caseData.truthSummary else "",
            "revealedCount" to board.revealedIds.size.toString(),
            "totalClues" to caseData.clues.size.toString(),
            "provenCount" to board.provenContradictionIds.size.toString(),
            "totalConflicts" to caseData.contradictions.size.toString(),
        ),
    )
}

internal fun PlayFunPlugin.loadRedactedBrief(context: PluginPageDataContext): PluginDataResult {
    val storage = storageOrNull(context) ?: return storageError()
    val ctx = resolvePlay(storage, context.request.params + mapOf("gameId" to GameCatalog.ID_REDACTED))
        ?: return PluginDataResult(emptyTitle = "暂无卷宗", emptyMessage = "请从大厅进入《涂黑档案》。")
    val engine = GameCatalog.engine(GameCatalog.ID_REDACTED) as? RedactedGameEngine
        ?: return PluginDataResult(emptyTitle = "引擎不可用", isError = true)
    val board = engine.decodeBoard(ctx.state)
    val caseData = RedactedCaseLibrary.find(board.caseId)
    val provenList = engine.provenContradictions(caseData, board.provenContradictionIds.toSet())
    val items = ArrayList<PluginDataItem>()

    if (ctx.state.finished) {
        val won = ctx.state.result == HistoryResult.WIN
        val grade = engine.detectiveGrade(ctx.state, board)
        val accusedName = caseData.suspects.firstOrNull { it.id == board.accusedSuspectId }?.name.orEmpty()
        items += PluginDataItem(
            id = "verdict-${caseData.id}",
            title = if (won) "结案通报：$grade（${ctx.state.score} 分）" else "结案通报：指认失误（指认了 $accusedName）",
            subtitle = caseData.truthSummary,
            leadingArtAsset = RedactedCaseLibrary.ART_STAMP_CLOSED,
            badge = if (won) "CASE CLOSED" else "结案复盘",
            tone = if (won) PluginDataTone.POSITIVE else PluginDataTone.NEGATIVE,
            footer = "可点击上方「翻阅 3D 机密卷宗」查看完整结案档案",
            titleMaxLines = 2,
            subtitleMaxLines = 8,
            roomy = true,
        )
    }

    // 若证据墙上当前锁定了一条线索，优先在案台展示其完整笔录全文！
    val selectedClue = board.selectedClueId?.let { id -> caseData.clues.firstOrNull { it.id == id } }
    if (selectedClue != null && (selectedClue.id in board.revealedIds || ctx.state.finished)) {
        val filer = board.filedBy[selectedClue.id]
        items += PluginDataItem(
            id = "inspect-${selectedClue.id}",
            title = "📌 正在查阅：${selectedClue.code} · ${selectedClue.source}",
            subtitle = selectedClue.text,
            leadingArtAsset = RedactedCaseLibrary.ART_STAMP_SECRET,
            badge = if (selectedClue.isEvidence) "物证全文" else "口供全文",
            footer = buildString {
                if (filer != null) append("由「$filer」拆封归档") else append("已公开档案")
                if (!ctx.state.finished) append(" · 再点软木墙另一张已拆封档案即可拉红线举证")
            },
            tone = PluginDataTone.NEUTRAL,
            titleMaxLines = 2,
            subtitleMaxLines = 8,
            roomy = true,
        )
    }

    if (board.lastConfrontation.isNotBlank() && !ctx.state.finished) {
        val isHit = board.lastConfrontation.startsWith("⚡")
        items += PluginDataItem(
            id = "confront-${board.revision}",
            title = if (isHit) "当庭质证 · 谎言击穿" else "举证记录",
            subtitle = board.lastConfrontation,
            leadingArtAsset = if (isHit) RedactedCaseLibrary.ART_STAMP_BUSTED else RedactedCaseLibrary.ART_STAMP_SECRET,
            badge = if (isHit) "红线成立" else "需再核查",
            tone = if (isHit) PluginDataTone.NEGATIVE else PluginDataTone.NEUTRAL,
            titleMaxLines = 2,
            subtitleMaxLines = 6,
            roomy = true,
        )
    }

    items += PluginDataItem(
        id = "brief-${caseData.id}",
        title = "${caseData.code}《${caseData.title}》",
        subtitle = caseData.briefing,
        leadingArtAsset = caseData.coverAsset,
        badge = caseData.subtitle,
        footer = if (ctx.mode == GameMode.LAN_2P) {
            val myTag = if (ctx.state.localSide == 0) "探员 A（A 系列）" else "探员 B（B 系列）"
            "双人非对称合作 · 你是 $myTag · 点击顶部「3D 卷宗」可看时间线"
        } else {
            "拆封黑条 → 软木墙点选两张冲突档案拉红线举证 → 指认真凶"
        },
        titleMaxLines = 2,
        subtitleMaxLines = 6,
        roomy = true,
    )

    provenList.forEach { conflict ->
        val targetName = caseData.suspects.firstOrNull { it.id == conflict.implicatesSuspectId }?.name.orEmpty()
        items += PluginDataItem(
            id = "conflict-${conflict.id}",
            title = "⚡ 已击破谎言：${conflict.title}",
            subtitle = conflict.explanation,
            leadingArtAsset = RedactedCaseLibrary.ART_STAMP_BUSTED,
            badge = if (targetName.isNotBlank()) "直指 $targetName" else "红线成立",
            tone = PluginDataTone.NEGATIVE,
            titleMaxLines = 2,
            subtitleMaxLines = 5,
            roomy = true,
        )
    }

    return PluginDataResult(
        items = items,
        metrics = engine.renderMetrics(ctx.state, ""),
        fieldValues = mapOf("redacted_case" to caseData.id),
    )
}

internal fun PlayFunPlugin.loadRedactedClues(context: PluginPageDataContext): PluginDataResult {
    val storage = storageOrNull(context) ?: return storageError()
    val ctx = resolvePlay(storage, context.request.params + mapOf("gameId" to GameCatalog.ID_REDACTED))
        ?: return PluginDataResult(emptyTitle = "暂无档案", emptyMessage = "请先开启一宗案件。")
    val engine = GameCatalog.engine(GameCatalog.ID_REDACTED) as? RedactedGameEngine
        ?: return PluginDataResult(emptyTitle = "引擎不可用", isError = true)
    val board = engine.decodeBoard(ctx.state)
    val caseData = RedactedCaseLibrary.find(board.caseId)
    val revealedSet = board.revealedIds.toSet()
    val bustedClueIds = engine.provenContradictions(caseData, board.provenContradictionIds.toSet())
        .flatMap { listOf(it.clueA, it.clueB) }
        .toSet()

    val items = caseData.clues.map { clue ->
        val revealed = clue.id in revealedSet || ctx.state.finished
        val viewable = engine.canViewClueContent(ctx.state, board, clue)
        val isBusted = clue.id in bustedClueIds
        val isSelected = !ctx.state.finished && board.selectedClueId == clue.id
        val canReveal = !ctx.state.finished && !revealed &&
            (ctx.mode == GameMode.SINGLE || clue.ownerSide == ctx.state.localSide)
        val ownerLabel = if (clue.ownerSide == 0) "探员 A" else "探员 B"
        if (revealed) {
            val filer = board.filedBy[clue.id]
            PluginDataItem(
                id = clue.id,
                title = "${clue.code} · ${clue.source}",
                subtitle = if (viewable) {
                    clue.text
                } else {
                    "【双盲加密】$ownerLabel 已拆封检视，请通过口头比对细节，或由搭档加密传真共享。"
                },
                leadingArtAsset = if (isBusted) RedactedCaseLibrary.ART_STAMP_BUSTED else RedactedCaseLibrary.ART_STAMP_SECRET,
                badge = when {
                    isSelected -> "已锁定"
                    isBusted -> "红线击破"
                    !viewable -> "搭档已阅"
                    else -> "已拆封"
                },
                footer = buildString {
                    if (!viewable) {
                        append("🔒 双盲隔离 · 可点击参与跨探员红线举证")
                    } else {
                        if (filer != null) append("由「$filer」拆封归档") else append("结案公开档案")
                        if (!ctx.state.finished) append(" · 点击可参与红线举证")
                    }
                },
                tone = if (isBusted) PluginDataTone.NEGATIVE else PluginDataTone.NEUTRAL,
                titleMaxLines = 2,
                subtitleMaxLines = 6,
                roomy = true,
                clickAction = if (!ctx.state.finished) {
                    PluginAction.Host(
                        actionId = ACTION_PLAY_TAP,
                        params = mapOf("gameId" to GameCatalog.ID_REDACTED, "clueId" to clue.id),
                    )
                } else {
                    null
                },
            )
        } else if (canReveal) {
            PluginDataItem(
                id = clue.id,
                title = "${clue.code} · ████████████",
                subtitle = "【机密涂黑】${clue.redactedHint}（点此拆封归档上墙）",
                leadingArtAsset = RedactedCaseLibrary.ART_CARD_SEALED,
                badge = "待拆封",
                footer = if (ctx.mode == GameMode.LAN_2P) "你的专属权限（$ownerLabel）" else "点击拆封黑条",
                titleMaxLines = 2,
                subtitleMaxLines = 3,
                roomy = true,
                clickAction = PluginAction.Host(
                    actionId = ACTION_PLAY_TAP,
                    params = mapOf("gameId" to GameCatalog.ID_REDACTED, "clueId" to clue.id),
                ),
            )
        } else {
            PluginDataItem(
                id = clue.id,
                title = "${clue.code} · ████████████",
                subtitle = "【权限锁定】仅限 $ownerLabel 拆封，等待搭档归档同步",
                leadingArtAsset = RedactedCaseLibrary.ART_CARD_SEALED,
                badge = "搭档权限",
                footer = clue.redactedHint,
                completed = true,
                titleMaxLines = 2,
                subtitleMaxLines = 3,
                roomy = true,
            )
        }
    }
    return PluginDataResult(items = items)
}

internal fun PlayFunPlugin.loadRedactedSuspects(context: PluginPageDataContext): PluginDataResult {
    val storage = storageOrNull(context) ?: return storageError()
    val ctx = resolvePlay(storage, context.request.params + mapOf("gameId" to GameCatalog.ID_REDACTED))
        ?: return PluginDataResult(emptyTitle = "暂无嫌疑人")
    val engine = GameCatalog.engine(GameCatalog.ID_REDACTED) as? RedactedGameEngine
        ?: return PluginDataResult(emptyTitle = "引擎不可用", isError = true)
    val board = engine.decodeBoard(ctx.state)
    val caseData = RedactedCaseLibrary.find(board.caseId)
    val implicatedIds = engine.provenContradictions(caseData, board.provenContradictionIds.toSet())
        .map { it.implicatesSuspectId }
        .toSet()

    val items = caseData.suspects.map { suspect ->
        val isCulprit = ctx.state.finished && suspect.id == caseData.culpritId
        val isAccused = ctx.state.finished && suspect.id == board.accusedSuspectId
        val suspected = !ctx.state.finished && suspect.id in implicatedIds
        val accuseAction = if (!ctx.state.finished) {
            PluginAction.Host(
                actionId = ACTION_PLAY_TAP,
                params = mapOf("gameId" to GameCatalog.ID_REDACTED, "suspectId" to suspect.id),
                confirm = PluginConfirmDialog(
                    title = "发起结案指控：${suspect.name}",
                    message = "已击破 ${board.provenContradictionIds.size}/${caseData.contradictions.size} 处逻辑矛盾。确定将「${suspect.name}（${suspect.role}）」指认为本案真凶并立即结案吗？",
                    confirmLabel = "当庭指认",
                    cancelLabel = "继续调查",
                ),
            )
        } else {
            null
        }
        PluginDataItem(
            id = suspect.id,
            title = "${suspect.name} · ${suspect.role}",
            subtitle = suspect.alibiSummary,
            leadingArtAsset = suspect.portraitAsset,
            badge = when {
                isCulprit -> "本案真凶"
                isAccused -> "已指认"
                suspected -> "谎言击穿"
                else -> "嫌疑人"
            },
            tone = when {
                isCulprit || suspected -> PluginDataTone.NEGATIVE
                else -> PluginDataTone.NEUTRAL
            },
            footer = if (!ctx.state.finished) "点击档案照发起最终指认" else "",
            titleMaxLines = 2,
            subtitleMaxLines = 3,
            clickAction = accuseAction,
        )
    }
    return PluginDataResult(items = items)
}
