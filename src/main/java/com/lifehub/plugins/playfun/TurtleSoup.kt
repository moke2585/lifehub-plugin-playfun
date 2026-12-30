package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlin.random.Random

/**
 * 深夜海龟汤（Turtle Soup）情境猜谜核心引擎。
 *
 * 三种模式：
 * - [GameMode.SINGLE]：单人推理模式——点选汤面高亮词解锁分层提问卡，或自由打字提问由内置同义词规则引擎即时盖章回复
 *   「是 / 否 / 无关 / 关键！」，凑齐关键拼图后通过 3 道因果还原题破译完整汤底并评定 S / A / B 级。
 * - [GameMode.LOCAL_2P]：同屏双人主持模式——汤面公开展示，汤底经防偷瞄开关隐藏供汤主查看，汤主可一键盖章记录口头问答、
 *   点亮真相拼图、发放渐进锦囊并宣布破汤揭晓。
 * - [GameMode.LAN_2P]：双人局域网联机模式——真正的信息不对称推理！汤主看到完整汤底并实时盖章回复搭档的提问；
 *   猜汤者端在引擎层彻底脱敏（未揭晓前不下发汤底），可自由输入或选用精选问题发给汤主，破汤后可互换角色开下一碗汤。
 */
class TurtleSoupEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    enum class Verdict { YES, NO, IRRELEVANT, KEY, PENDING }

    data class SoupQuestion(
        val id: String,
        val keyword: String,
        val text: String,
        val verdict: Verdict,
        val note: String,
        val milestoneIndex: Int? = null,
        val matchTerms: List<String> = emptyList(),
    )

    data class SoupQuizItem(
        val prompt: String,
        val options: List<String>,
        val correctIndex: Int,
    )

    data class SoupStory(
        val id: Int,
        val title: String,
        val genre: String,
        val difficulty: Int,
        val surface: String,
        val keywords: List<String>,
        val milestones: List<String>,
        val questions: List<SoupQuestion>,
        val hints: List<String>,
        val quiz: List<SoupQuizItem>,
        val truth: String,
    )

    @Serializable
    data class QaEntry(
        val id: Int,
        val qId: String = "",
        val text: String,
        /** YES / NO / IRRELEVANT / KEY / PENDING */
        val verdict: String,
        val note: String = "",
        val milestone: Int = -1,
    )

    @Serializable
    data class Board(
        val storyIndex: Int = 0,
        /** LAN_2P 模式下担任汤主的一方：0 房主 / 1 搭档。 */
        val hostSide: Int = 0,
        val qaLog: List<QaEntry> = emptyList(),
        val askedIds: List<String> = emptyList(),
        val milestones: List<Boolean> = listOf(false, false, false),
        val unlockedHints: Int = 0,
        val solveAttempts: Int = 0,
        /** -1 进行中 / 1 破汤成功 / 0 揭晓认输 */
        val outcome: Int = -1,
        val grade: String = "",
        val revision: Int = 0,
        val lastToken: String = "",
        val lastEvent: String = "细读汤面，点击高亮词或下方提问卡向汤主追问线索",
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = STORIES.size

    override fun boardLabel(boardSize: Int): String = "${STORIES.size} 碗精选汤本"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val storyIndex = Random(seed).nextInt(STORIES.size)
        val story = STORIES[storyIndex]
        val welcome = when (mode) {
            GameMode.SINGLE -> "第 ${storyIndex + 1} 碗《${story.title}》端上桌了，点击线索词或自由提问追寻真相"
            GameMode.LOCAL_2P -> "同屏主持模式：汤主可按住查看汤底，猜汤者口头提问后由汤主盖章记录"
            GameMode.LAN_2P -> if (localSide == 0) {
                "你是本局汤主，已为你展开汤底；等待搭档发来提问并盖章回复"
            } else {
                "你是本局猜汤者，只能看到汤面；向房主发问并拼出完整真相"
            }
        }
        val board = Board(
            storyIndex = storyIndex,
            hostSide = 0,
            lastEvent = welcome,
        )
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = STORIES.size,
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
        val token = params["itemId"]?.trim().orEmpty()
        if (token.isEmpty()) return GameStepResult(state, changed = false)
        return applyToken(state, token, nowMillis, isRemote = false)
    }

    override fun handleTap(
        state: GameStateEnvelope,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        val token = params["itemId"]?.trim().orEmpty()
        if (token.isEmpty()) return GameStepResult(state, changed = false)
        return applyToken(state, token, nowMillis, isRemote = false)
    }

    override fun applyRemoteMove(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
    ): GameStepResult {
        if (token.isBlank()) return GameStepResult(state, changed = false)
        return applyToken(state, token.trim(), nowMillis, isRemote = true)
    }

    override fun lastMoveToken(state: GameStateEnvelope): String? =
        decodeBoard(state).lastToken.takeIf { it.isNotBlank() }

    private fun applyToken(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
        isRemote: Boolean,
    ): GameStepResult {
        val board = decodeBoard(state)
        val story = storyAt(board.storyIndex)

        // 切汤 / 互换角色允许在任何时刻（包括刚破汤时由前端直接切下一碗或开局换汤）
        if (token.startsWith("story:")) {
            if (state.finished) return GameStepResult(state, changed = false, message = "本局已结束，请点击新局切换")
            val targetIdx = token.removePrefix("story:").toIntOrNull()
                ?.takeIf { it in STORIES.indices }
                ?: return GameStepResult(state, changed = false, message = "未找到该汤本")
            if (state.mode == GameMode.LAN_2P && !isRemote && state.localSide != board.hostSide) {
                return GameStepResult(state, changed = false, message = "联机模式下由汤主切换汤本")
            }
            val nextStory = STORIES[targetIdx]
            val nextBoard = Board(
                storyIndex = targetIdx,
                hostSide = board.hostSide,
                revision = board.revision + 1,
                lastToken = token,
                lastEvent = "已端上第 ${targetIdx + 1} 碗《${nextStory.title}》",
            )
            return stepOf(state, nextBoard, nowMillis)
        }

        if (token == "swap_role") {
            if (state.finished) return GameStepResult(state, changed = false)
            if (state.mode != GameMode.LAN_2P) return GameStepResult(state, changed = false)
            val nextHost = 1 - board.hostSide
            val nextIdx = (board.storyIndex + 1) % STORIES.size
            val nextStory = STORIES[nextIdx]
            val nextBoard = Board(
                storyIndex = nextIdx,
                hostSide = nextHost,
                revision = board.revision + 1,
                lastToken = token,
                lastEvent = "双方互换汤主身份，端上新汤《${nextStory.title}》",
            )
            return stepOf(state, nextBoard, nowMillis)
        }

        if (state.finished || board.outcome != -1) {
            return GameStepResult(state, changed = false, message = "本碗汤已揭晓汤底")
        }

        val isLanHost = state.mode == GameMode.LAN_2P && state.localSide == board.hostSide
        val isLanGuest = state.mode == GameMode.LAN_2P && state.localSide != board.hostSide

        return when {
            token.startsWith("ask:") -> {
                val qId = token.removePrefix("ask:").trim()
                val q = story.questions.firstOrNull { it.id == qId }
                    ?: return GameStepResult(state, changed = false, message = "无效提问编号")
                if (qId in board.askedIds) {
                    return GameStepResult(state, changed = false, message = "这个问题已经问过了")
                }
                if (state.mode == GameMode.LAN_2P && !isRemote && isLanHost) {
                    return GameStepResult(state, changed = false, message = "等待猜汤者发起提问")
                }
                val nextId = (board.qaLog.maxOfOrNull { it.id } ?: 0) + 1
                if (state.mode == GameMode.LAN_2P) {
                    // 联机模式：猜汤者发问进入待盖章状态，等待汤主回复
                    val entry = QaEntry(
                        id = nextId,
                        qId = q.id,
                        text = q.text,
                        verdict = Verdict.PENDING.name,
                        note = "",
                        milestone = q.milestoneIndex ?: -1,
                    )
                    val nextBoard = board.copy(
                        qaLog = (board.qaLog + entry).takeLast(MAX_LOG_ENTRIES),
                        askedIds = board.askedIds + q.id,
                        revision = board.revision + 1,
                        lastToken = token,
                        lastEvent = "猜汤者发问：「${q.text}」，等待汤主盖章回复",
                    )
                    stepOf(state, nextBoard, nowMillis)
                } else {
                    // 单人 / 同屏模式：立刻盖章并点亮对应关键拼图
                    val entry = QaEntry(
                        id = nextId,
                        qId = q.id,
                        text = q.text,
                        verdict = q.verdict.name,
                        note = q.note,
                        milestone = q.milestoneIndex ?: -1,
                    )
                    val nextMilestones = board.milestones.toMutableList()
                    val mIdx = q.milestoneIndex
                    val unlockedNow = mIdx != null &&
                        mIdx in nextMilestones.indices &&
                        !nextMilestones[mIdx]
                    if (unlockedNow) {
                        nextMilestones[mIdx!!] = true
                    }
                    val badgeText = verdictLabel(q.verdict.name)
                    val event = if (unlockedNow) {
                        "【$badgeText】点亮真相拼图：${story.milestones[mIdx!!]}！"
                    } else {
                        "【$badgeText】${q.note}"
                    }
                    val nextBoard = board.copy(
                        qaLog = (board.qaLog + entry).takeLast(MAX_LOG_ENTRIES),
                        askedIds = board.askedIds + q.id,
                        milestones = nextMilestones,
                        revision = board.revision + 1,
                        lastToken = token,
                        lastEvent = event,
                    )
                    stepOf(state, nextBoard, nowMillis)
                }
            }

            token.startsWith("custom:") -> {
                val rawText = token.removePrefix("custom:").trim()
                    .replace("|", " ")
                    .replace("\n", " ")
                    .take(MAX_CUSTOM_Q_LEN)
                if (rawText.length < 2) {
                    return GameStepResult(state, changed = false, message = "请输入至少 2 个字的提问")
                }
                if (state.mode == GameMode.LAN_2P && !isRemote && isLanHost) {
                    return GameStepResult(state, changed = false, message = "由猜汤者输入问题向你发问")
                }
                val nextId = (board.qaLog.maxOfOrNull { it.id } ?: 0) + 1
                if (state.mode == GameMode.SINGLE) {
                    val matched = matchCustomQuestion(story, rawText)
                    val entry = if (matched != null) {
                        QaEntry(
                            id = nextId,
                            qId = matched.id,
                            text = rawText,
                            verdict = matched.verdict.name,
                            note = matched.note,
                            milestone = matched.milestoneIndex ?: -1,
                        )
                    } else {
                        QaEntry(
                            id = nextId,
                            text = rawText,
                            verdict = Verdict.IRRELEVANT.name,
                            note = "这条方向与核心真相关系不大，可试试换个角度或点击下方线索提问卡",
                        )
                    }
                    val nextMilestones = board.milestones.toMutableList()
                    val mIdx = matched?.milestoneIndex
                    val unlockedNow = mIdx != null && mIdx in nextMilestones.indices && !nextMilestones[mIdx]
                    if (unlockedNow) nextMilestones[mIdx!!] = true
                    val nextAsked = if (matched != null && matched.id !in board.askedIds) {
                        board.askedIds + matched.id
                    } else {
                        board.askedIds
                    }
                    val event = if (unlockedNow) {
                        "【${verdictLabel(entry.verdict)}】直击核心！点亮拼图：${story.milestones[mIdx!!]}"
                    } else {
                        "【${verdictLabel(entry.verdict)}】${entry.note}"
                    }
                    val nextBoard = board.copy(
                        qaLog = (board.qaLog + entry).takeLast(MAX_LOG_ENTRIES),
                        askedIds = nextAsked,
                        milestones = nextMilestones,
                        revision = board.revision + 1,
                        lastToken = token,
                        lastEvent = event,
                    )
                    stepOf(state, nextBoard, nowMillis)
                } else {
                    // LOCAL_2P 或 LAN_2P：先记入问答墙，等待汤主盖章回复
                    val entry = QaEntry(
                        id = nextId,
                        text = rawText,
                        verdict = Verdict.PENDING.name,
                        note = "",
                    )
                    val nextBoard = board.copy(
                        qaLog = (board.qaLog + entry).takeLast(MAX_LOG_ENTRIES),
                        revision = board.revision + 1,
                        lastToken = token,
                        lastEvent = "新提问：「$rawText」，请汤主盖章回复",
                    )
                    stepOf(state, nextBoard, nowMillis)
                }
            }

            token.startsWith("stamp:") -> {
                // 同屏主持模式快捷记录口头问答：stamp:YES / stamp:NO / stamp:IRRELEVANT / stamp:KEY
                if (state.mode != GameMode.LOCAL_2P) return GameStepResult(state, changed = false)
                val verdictStr = token.removePrefix("stamp:").trim().uppercase()
                if (verdictStr !in VALID_REPLY_VERDICTS) return GameStepResult(state, changed = false)
                val nextId = (board.qaLog.maxOfOrNull { it.id } ?: 0) + 1
                // 若最新一条是 PENDING，则直接盖章到该条；否则追加一条口头提问盖章记录
                val pendingIdx = board.qaLog.indexOfLast { it.verdict == Verdict.PENDING.name }
                val nextLog = if (pendingIdx >= 0) {
                    board.qaLog.mapIndexed { idx, e ->
                        if (idx == pendingIdx) e.copy(verdict = verdictStr, note = "汤主已盖章") else e
                    }
                } else {
                    (board.qaLog + QaEntry(
                        id = nextId,
                        text = "口头第 $nextId 问",
                        verdict = verdictStr,
                        note = "汤主现场盖章",
                    )).takeLast(MAX_LOG_ENTRIES)
                }
                val nextBoard = board.copy(
                    qaLog = nextLog,
                    revision = board.revision + 1,
                    lastToken = token,
                    lastEvent = "汤主盖章：【${verdictLabel(verdictStr)}】",
                )
                stepOf(state, nextBoard, nowMillis)
            }

            token.startsWith("reply:") -> {
                // reply:<entryId>:<YES|NO|IRRELEVANT|KEY>
                if (state.mode == GameMode.LAN_2P && !isRemote && isLanGuest) {
                    return GameStepResult(state, changed = false, message = "仅汤主可以盖章回复")
                }
                val parts = token.removePrefix("reply:").split(":")
                if (parts.size != 2) return GameStepResult(state, changed = false)
                val entryId = parts[0].toIntOrNull() ?: return GameStepResult(state, changed = false)
                val verdictStr = parts[1].trim().uppercase()
                if (verdictStr !in VALID_REPLY_VERDICTS) return GameStepResult(state, changed = false)
                val idx = board.qaLog.indexOfFirst { it.id == entryId }
                if (idx < 0) return GameStepResult(state, changed = false, message = "未找到对应提问")
                val target = board.qaLog[idx]
                val refQ = target.qId.takeIf { it.isNotBlank() }
                    ?.let { id -> story.questions.firstOrNull { it.id == id } }
                val nextMilestones = board.milestones.toMutableList()
                val mIdx = refQ?.milestoneIndex ?: target.milestone.takeIf { it >= 0 }
                if (verdictStr == Verdict.KEY.name && mIdx != null && mIdx in nextMilestones.indices) {
                    nextMilestones[mIdx] = true
                }
                val updatedEntry = target.copy(
                    verdict = verdictStr,
                    note = if (verdictStr == Verdict.KEY.name) "汤主标记为关键线索！" else "汤主已回复",
                )
                val nextLog = board.qaLog.toMutableList().apply { set(idx, updatedEntry) }
                val nextBoard = board.copy(
                    qaLog = nextLog,
                    milestones = nextMilestones,
                    revision = board.revision + 1,
                    lastToken = token,
                    lastEvent = "汤主回复「${target.text.take(16)}」：【${verdictLabel(verdictStr)}】",
                )
                stepOf(state, nextBoard, nowMillis)
            }

            token.startsWith("mile:") -> {
                if (state.mode == GameMode.LAN_2P && !isRemote && isLanGuest) {
                    return GameStepResult(state, changed = false, message = "由汤主点亮真相拼图")
                }
                val mIdx = token.removePrefix("mile:").toIntOrNull()
                    ?.takeIf { it in board.milestones.indices }
                    ?: return GameStepResult(state, changed = false)
                val nextMilestones = board.milestones.toMutableList()
                nextMilestones[mIdx] = !nextMilestones[mIdx]
                val stateWord = if (nextMilestones[mIdx]) "已点亮" else "已取消"
                val nextBoard = board.copy(
                    milestones = nextMilestones,
                    revision = board.revision + 1,
                    lastToken = token,
                    lastEvent = "拼图「${story.milestones[mIdx]}」$stateWord",
                )
                stepOf(state, nextBoard, nowMillis)
            }

            token == "hint" -> {
                if (state.mode == GameMode.LAN_2P && !isRemote && isLanGuest) {
                    return GameStepResult(state, changed = false, message = "请向汤主请求发放锦囊提示")
                }
                if (board.unlockedHints >= story.hints.size) {
                    return GameStepResult(state, changed = false, message = "3 条锦囊提示已全部揭开")
                }
                val nextCount = board.unlockedHints + 1
                val nextBoard = board.copy(
                    unlockedHints = nextCount,
                    revision = board.revision + 1,
                    lastToken = token,
                    lastEvent = "开启锦囊 $nextCount/${story.hints.size}：${story.hints[nextCount - 1]}",
                )
                stepOf(state, nextBoard, nowMillis)
            }

            token.startsWith("solve:") -> {
                if (state.mode == GameMode.LAN_2P && !isRemote && isLanHost) {
                    return GameStepResult(state, changed = false, message = "由猜汤者提交真相还原")
                }
                val picks = token.removePrefix("solve:").split(",").mapNotNull { it.trim().toIntOrNull() }
                if (picks.size != story.quiz.size) {
                    return GameStepResult(state, changed = false, message = "请完整回答全部 ${story.quiz.size} 道真相还原题")
                }
                val rightCount = story.quiz.indices.count { i -> picks[i] == story.quiz[i].correctIndex }
                val nextAttempts = board.solveAttempts + 1
                if (rightCount == story.quiz.size) {
                    val finalScore = computeScore(
                        questionsAsked = board.qaLog.size,
                        hintsUsed = board.unlockedHints,
                        wrongSolves = board.solveAttempts,
                    )
                    val grade = computeGrade(finalScore)
                    val nextBoard = board.copy(
                        milestones = listOf(true, true, true),
                        solveAttempts = nextAttempts,
                        outcome = 1,
                        grade = grade,
                        revision = board.revision + 1,
                        lastToken = token,
                        lastEvent = "破汤成功！真相大白，推理评级 $grade（$finalScore 分）",
                    )
                    stepOf(
                        state = state,
                        board = nextBoard,
                        nowMillis = nowMillis,
                        finished = true,
                        result = HistoryResult.WIN,
                        score = finalScore,
                    )
                } else {
                    val nextBoard = board.copy(
                        solveAttempts = nextAttempts,
                        revision = board.revision + 1,
                        lastToken = token,
                        lastEvent = "真相还原答对 $rightCount/${story.quiz.size} 题，再多追问两条线索试试",
                    )
                    stepOf(state, nextBoard, nowMillis)
                }
            }

            token == "reveal:win" || token == "reveal:giveup" || token == "reveal" -> {
                val isWin = token == "reveal:win"
                if (state.mode == GameMode.LAN_2P && !isRemote && isLanGuest && isWin) {
                    return GameStepResult(state, changed = false, message = "仅汤主可宣布全员破译，猜汤者请用「还原真相」答题")
                }
                val finalScore = if (isWin) {
                    computeScore(
                        questionsAsked = board.qaLog.size,
                        hintsUsed = board.unlockedHints,
                        wrongSolves = board.solveAttempts,
                    )
                } else {
                    0
                }
                val grade = if (isWin) computeGrade(finalScore) else "揭晓"
                val nextBoard = board.copy(
                    milestones = if (isWin) listOf(true, true, true) else board.milestones,
                    outcome = if (isWin) 1 else 0,
                    grade = grade,
                    revision = board.revision + 1,
                    lastToken = token,
                    lastEvent = if (isWin) {
                        "全员破译！完整汤底已揭晓，评级 $grade（$finalScore 分）"
                    } else {
                        "已揭晓《${story.title}》完整汤底，下次一定能猜出来"
                    },
                )
                stepOf(
                    state = state,
                    board = nextBoard,
                    nowMillis = nowMillis,
                    finished = true,
                    result = if (isWin) HistoryResult.WIN else HistoryResult.FINISHED,
                    score = finalScore,
                )
            }

            else -> GameStepResult(state, changed = false)
        }
    }

    private fun stepOf(
        state: GameStateEnvelope,
        board: Board,
        nowMillis: Long,
        finished: Boolean = false,
        result: HistoryResult? = null,
        score: Int = state.score,
    ): GameStepResult {
        val elapsed = (nowMillis - state.startedAt).coerceAtLeast(0L)
        val unlockedCount = board.milestones.count { it }
        val nextState = state.copy(
            steps = state.steps + 1,
            score = score,
            maxTile = unlockedCount,
            finished = finished,
            result = result,
            elapsedMs = elapsed,
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(board),
        )
        return GameStepResult(nextState, changed = true, message = board.lastEvent)
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        val story = storyAt(board.storyIndex)
        val lit = board.milestones.count { it }
        return listOf(
            PluginMetric(
                label = "当前汤本",
                value = story.title,
                tone = if (board.outcome == 1) PluginDataTone.POSITIVE else PluginDataTone.NEUTRAL,
            ),
            PluginMetric(label = "关键拼图", value = "$lit / 3"),
            PluginMetric(label = "已追问", value = "${board.qaLog.size} 问"),
        )
    }

    override fun renderBoard(
        state: GameStateEnvelope,
        viewerId: String,
    ): PluginMotionBoardData {
        val board = decodeBoard(state)
        val story = storyAt(board.storyIndex)
        return PluginMotionBoardData(
            rows = 1,
            cols = 1,
            subtitle = "《${story.title}》 · ${board.lastEvent}",
            locked = state.finished,
            revision = board.revision,
        )
    }

    /**
     * 传递给 WebStage 的脱敏状态字段（严格控制每字段 < 460 字符）：
     * - 关键安全边界：LAN_2P 模式下且未结案时，猜汤者（localSide != hostSide）绝不会收到 `ts_truth`！
     */
    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        val story = storyAt(board.storyIndex)
        val canSeeTruth = when {
            state.finished || board.outcome != -1 -> true
            mode == GameMode.LOCAL_2P -> true
            mode == GameMode.LAN_2P -> state.localSide == board.hostSide
            else -> false
        }
        val role = when (mode) {
            GameMode.SINGLE -> "solo"
            GameMode.LOCAL_2P -> "local_host"
            GameMode.LAN_2P -> if (state.localSide == board.hostSide) "lan_host" else "lan_guest"
        }
        val pendingCount = board.qaLog.count { it.verdict == Verdict.PENDING.name }
        val meta = listOf(
            board.storyIndex,
            mode.name,
            role,
            board.hostSide,
            board.milestones.joinToString("") { if (it) "1" else "0" },
            board.unlockedHints,
            board.solveAttempts,
            board.outcome,
            board.grade,
            state.score,
            board.revision,
            pendingCount,
            state.steps,
        ).joinToString("|")

        val out = linkedMapOf(
            "ts_meta" to meta,
            "ts_asked" to board.askedIds.joinToString(",").take(440),
            "ts_event" to board.lastEvent.take(440),
            "ts_truth" to if (canSeeTruth) story.truth.take(460) else "",
        )

        // 按块拆分问答记录（每块 3 条，保证单字段远低于 500 字符限额）
        val recentLog = board.qaLog.takeLast(18)
        recentLog.chunked(3).forEachIndexed { chunkIdx, entries ->
            val encoded = entries.joinToString("\n") { e ->
                val cleanText = e.text.replace("|", " ").replace("\n", " ").take(46)
                val cleanNote = e.note.replace("|", " ").replace("\n", " ").take(56)
                "${e.id}|${e.qId}|${e.verdict}|${e.milestone}|$cleanText|$cleanNote"
            }
            out["ts_log_$chunkIdx"] = encoded.take(480)
        }
        out["ts_log_chunks"] = ((recentLog.size + 2) / 3).toString()
        return out
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val story = storyAt(board.storyIndex)
        val result = when {
            board.outcome == 1 -> HistoryResult.WIN
            state.result != null -> state.result
            else -> HistoryResult.FINISHED
        }
        val summaryNote = run {
            val tag = if (board.outcome == 1) "破汤 ${board.grade} 级" else "揭晓汤底"
            "《${story.title}》 · $tag · ${board.qaLog.size} 问"
        }
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = result,
            score = state.score,
            maxTile = board.milestones.count { it },
            steps = board.qaLog.size,
            durationSec = (state.elapsedMs / 1000L).toInt().coerceAtLeast(1),
            boardSize = STORIES.size,
            statsKey = STATS_KEY,
            note = summaryNote,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id }
        val solved = scoped.count { it.result == HistoryResult.WIN }
        val bestScore = scoped.maxOfOrNull { it.score } ?: 0
        return listOf(
            PlayFunStat("solved", "成功破汤", "$solved 碗"),
            PlayFunStat("best", "最高推理分", if (bestScore > 0) "$bestScore 分" else "—"),
            PlayFunStat("total", "累计品汤", "${scoped.size} 局"),
        )
    }

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrDefault(Board())

    private fun storyAt(index: Int): SoupStory = STORIES[index.coerceIn(0, STORIES.lastIndex)]

    /** 单人自由提问的语义与同义词匹配器：精准路由至最贴合的剧本问题。 */
    internal fun matchCustomQuestion(story: SoupStory, rawInput: String): SoupQuestion? {
        val normalized = rawInput.lowercase()
            .replace(Regex("[？?！!。，,、\\s“”\"'（）()]"), "")
        if (normalized.isEmpty()) return null
        var bestQ: SoupQuestion? = null
        var bestScore = 0
        for (q in story.questions) {
            var score = 0
            for (term in q.matchTerms) {
                if (term.isNotBlank() && normalized.contains(term.lowercase())) {
                    score += if (term.length >= 2) term.length * 3 else 2
                }
            }
            if (q.keyword.isNotBlank() && normalized.contains(q.keyword.lowercase())) {
                score += 2
            }
            // 同时计算与标准问题文本的二字短语重合度
            val qClean = q.text.lowercase().replace(Regex("[？?！!。，,、\\s]"), "")
            var bigramHits = 0
            if (normalized.length >= 2 && qClean.length >= 2) {
                for (i in 0 until normalized.length - 1) {
                    val bi = normalized.substring(i, i + 2)
                    if (bi !in STOP_BIGRAMS && qClean.contains(bi)) {
                        bigramHits++
                    }
                }
            }
            score += bigramHits * 2
            if (score > bestScore) {
                bestScore = score
                bestQ = q
            }
        }
        return if (bestScore >= 4) bestQ else null
    }

    companion object {
        const val STATS_KEY = "turtlesoup_10"
        private const val MAX_LOG_ENTRIES = 24
        private const val MAX_CUSTOM_Q_LEN = 48
        private val VALID_REPLY_VERDICTS = setOf("YES", "NO", "IRRELEVANT", "KEY")
        private val STOP_BIGRAMS = setOf("是不", "不是", "吗？", "什么", "有人", "这个", "那个", "因为", "所以", "是否", "有没有")

        fun computeScore(questionsAsked: Int, hintsUsed: Int, wrongSolves: Int): Int {
            val qPenalty = ((questionsAsked - 4).coerceAtLeast(0)) * 4
            val hPenalty = hintsUsed * 12
            val sPenalty = wrongSolves * 10
            return (100 - qPenalty - hPenalty - sPenalty).coerceIn(35, 100)
        }

        fun computeGrade(score: Int): String = when {
            score >= 86 -> "S"
            score >= 68 -> "A"
            else -> "B"
        }

        fun verdictLabel(verdict: String): String = when (verdict) {
            Verdict.YES.name -> "是"
            Verdict.NO.name -> "否"
            Verdict.KEY.name -> "关键！"
            Verdict.PENDING.name -> "待答"
            else -> "无关"
        }

        val STORIES: List<SoupStory> = listOf(
            // 1. 凌晨三点的电梯
            SoupStory(
                id = 0,
                title = "凌晨三点的电梯",
                genre = "悬疑反转",
                difficulty = 1,
                surface = "他住在 18 楼，每晚加班回家按下 18 楼，电梯却总会在 14 楼停一下。今天凌晨三点电梯径直升到了 18 楼，他却转身立刻报了警。",
                keywords = listOf("14 楼", "每晚停下", "径直升到", "立刻报警"),
                milestones = listOf("14 楼住着谁", "为何每晚停下", "为何今晚反常报警"),
                questions = listOf(
                    SoupQuestion("q1", "14 楼", "14 楼平时有邻居按电梯吗？", Verdict.KEY, "是的，14 楼有一位每天固定时间等电梯的邻居。", 0, listOf("14楼", "邻居", "有人按", "老人", "住户")),
                    SoupQuestion("q2", "14 楼", "14 楼的邻居是独居老人吗？", Verdict.KEY, "没错！是一位视力不好的独居老奶奶。", 0, listOf("独居", "老人", "奶奶", "老太太", "盲人", "视力")),
                    SoupQuestion("q3", "14 楼", "电梯里出现灵异或鬼怪现象吗？", Verdict.NO, "完全没有灵异成分，是真实生活推理。", null, listOf("鬼", "灵异", "闹鬼", "超自然", "恶作剧")),
                    SoupQuestion("q4", "每晚停下", "14 楼邻居每晚都会顺路出门或放东西吗？", Verdict.KEY, "是的！奶奶每晚听见电梯声，会在门外放热包子并顺手下楼丢垃圾。", 1, listOf("出门", "丢垃圾", "放东西", "包子", "送东西", "习惯")),
                    SoupQuestion("q5", "每晚停下", "电梯本身有机械故障吗？", Verdict.NO, "电梯运行完全正常，从未出过故障。", null, listOf("故障", "坏了", "电路", "维修", "按键坏")),
                    SoupQuestion("q6", "径直升到", "今晚他进楼道或经过 14 楼时察觉到了异样吗？", Verdict.KEY, "是的！他经过 14 楼时闻到了若有若无的刺鼻气味。", 2, listOf("异样", "气味", "闻到", "声音", "煤气", "燃气", "烟味")),
                    SoupQuestion("q7", "径直升到", "这起事件和燃气或煤气泄漏有关吗？", Verdict.KEY, "直击核心！正是 14 楼厨房发生了煤气泄漏。", 2, listOf("煤气", "燃气", "天然气", "泄漏", "中毒", "一氧化碳")),
                    SoupQuestion("q8", "立刻报警", "他报警是为了抓捕闯入 18 楼的小偷吗？", Verdict.NO, "不是抓小偷，18 楼家里很安全。", null, listOf("小偷", "窃贼", "入室", "抢劫", "凶手", "杀人")),
                    SoupQuestion("q9", "立刻报警", "他报警是为了救 14 楼那位邻居的命吗？", Verdict.YES, "是的，他立刻拨打 110 和 120 救人。", null, listOf("救人", "救命", "晕倒", "危险", "出事", "生病")),
                    SoupQuestion("q10", "每晚停下", "他从事什么职业与本案有关吗？", Verdict.IRRELEVANT, "职业无关，他只是普通晚归上班族。", null, listOf("职业", "工作", "公司", "加班内容")),
                ),
                hints = listOf(
                    "电梯没有故障也没有灵异——是 14 楼某个活生生的人每晚都会按电梯。",
                    "试着追问 14 楼那位独居邻居的生活习惯，以及今晚楼道里有什么气味。",
                    "今晚电梯没停说明邻居没能出门，结合厨房安全隐患想想为什么立刻报警！",
                ),
                quiz = listOf(
                    SoupQuizItem("14 楼每晚按停电梯的是谁？", listOf("调皮的小孩", "独居的视障老奶奶", "巡逻的夜班保安"), 1),
                    SoupQuizItem("为什么今天电梯径直到了 18 楼反而让他警觉？", listOf("平时雷打不动出门的奶奶今晚没出现，且楼道飘出异味", "电梯显示屏突然黑屏", "14 楼门上贴了封条"), 0),
                    SoupQuizItem("他立刻报警最终化解了什么危机？", listOf("抓获入室盗窃团伙", "抢救煤气泄漏晕倒在家的老奶奶", "修好了失控的电梯"), 1),
                ),
                truth = "14 楼住着一位视力很差的独居老奶奶，每晚听到他下班的电梯声，总会顺手按亮电梯下楼丢垃圾并给他塞一袋热包子，两人早已形成默契。今晚他刚进楼道就隐约闻到煤气味，电梯却反常地径直升到 18 楼——他瞬间明白奶奶煤气中毒晕倒没能出门，立刻报警并联系物业破门救下了奶奶。",
            ),

            // 2. 只响了一次的闹钟
            SoupStory(
                id = 1,
                title = "只响了一次的闹钟",
                genre = "温情治愈",
                difficulty = 1,
                surface = "男孩把妈妈留下的旧闹钟定在早上七点，可整整三年每天早上闹钟都没响。直到毕业那天早上七点，闹钟清脆地响了起来，男孩红着眼眶笑了。",
                keywords = listOf("旧闹钟", "三年没响", "毕业那天", "红着眼眶笑"),
                milestones = listOf("闹钟其实坏了吗", "男孩的身体状况", "毕业前夕发生了什么"),
                questions = listOf(
                    SoupQuestion("q1", "旧闹钟", "那只旧闹钟其实一直都在正常走动和响铃吗？", Verdict.KEY, "是的！这只闹钟三年来每天七点都准时响着，从未坏过。", 0, listOf("没坏", "一直响", "正常", "每天响", "电池", "坏了")),
                    SoupQuestion("q2", "旧闹钟", "有人偷偷在毕业前一天帮他修好了闹钟吗？", Verdict.NO, "没有，闹钟从头到尾都没被修过。", null, listOf("修好", "换电池", "修理", "别人动过")),
                    SoupQuestion("q3", "三年没响", "男孩是睡得太死没听见闹钟吗？", Verdict.NO, "不是贪睡，他就算醒着也听不见。", null, listOf("睡太死", "贪睡", "熬夜", "赖床")),
                    SoupQuestion("q4", "三年没响", "男孩的听力有障碍吗？", Verdict.KEY, "关键突破！男孩先天重度听障，听不见老闹钟的高频铃声。", 1, listOf("听不见", "耳聋", "听力", "听障", "聋", "助听器")),
                    SoupQuestion("q5", "毕业那天", "男孩毕业前夕做了手术或佩戴了新设备吗？", Verdict.KEY, "是的！他终于完成了人工耳蜗手术并正式开机调试。", 2, listOf("手术", "人工耳蜗", "耳蜗", "治好", "恢复听力", "医院")),
                    SoupQuestion("q6", "毕业那天", "手术费或设备是妈妈生前留给他的吗？", Verdict.YES, "是的，妈妈生前省吃俭用攒下了这笔人工耳蜗费用。", null, listOf("妈妈", "存钱", "攒钱", "遗愿", "手术费")),
                    SoupQuestion("q7", "红着眼眶笑", "闹钟响起时他以为妈妈回来了所以哭吗？", Verdict.NO, "不是误会，他是第一次真正听见妈妈留下的闹钟声，感动落泪。", null, listOf("妈妈回来", "幻觉", "噩梦")),
                    SoupQuestion("q8", "毕业那天", "毕业本身的时间节点有特殊魔法含义吗？", Verdict.IRRELEVANT, "只是手术开机康复恰好赶在毕业晨间。", null, listOf("魔法", "定时三年", "玄学", "密码")),
                    SoupQuestion("q9", "旧闹钟", "闹钟里面藏着录音或字条吗？", Verdict.NO, "只是一只普通的机械铃声老闹钟。", null, listOf("录音", "纸条", "藏着", "秘密")),
                    SoupQuestion("q10", "红着眼眶笑", "这碗汤的结局是温暖感人的吗？", Verdict.YES, "是的，是一个关于爱与重获新声的温柔故事。", null, listOf("温暖", "感人", "好结局", "开心")),
                ),
                hints = listOf(
                    "别怀疑闹钟坏了——其实这只闹钟三年来每天七点都在准时响铃！",
                    "既然闹钟每天都响，为什么男孩“觉得它整整三年都没响”？想想他的感官。",
                    "听障男孩在毕业前夕终于迎来了人工耳蜗开机，第一次听见了世界的声音。",
                ),
                quiz = listOf(
                    SoupQuizItem("这只旧闹钟在过去三年里其实处于什么状态？", listOf("电池耗尽停走了", "每天早上七点都在正常响铃", "被设置了三年后响铃"), 1),
                    SoupQuizItem("为什么男孩以前一直以为闹钟没响？", listOf("他重度听障，一直听不见高频铃声", "他每天六点半就出门了", "闹钟被放在储藏室"), 0),
                    SoupQuizItem("毕业那天他为什么突然听见了铃声？", listOf("同学帮他换了大喇叭", "他用妈妈留下的积蓄完成了人工耳蜗手术并开机", "闹钟突然恢复正常"), 1),
                ),
                truth = "男孩患有先天重度听障，老旧助听器根本听不见机械闹钟清脆的高频铃声。其实妈妈留下的旧闹钟三年来每天七点都准时响着。妈妈生前拼命为他攒下人工耳蜗手术费，毕业前夕男孩终于完成了开机调试——那天早上七点，他人生第一次听见了妈妈留下的铃声，瞬间红了眼眶。",
            ),

            // 3. 窗外的第十三只纸鹤
            SoupStory(
                id = 2,
                title = "窗外的第十三只纸鹤",
                genre = "悬疑反转",
                difficulty = 2,
                surface = "美术馆保安每晚巡逻都会清点天窗下垂挂的十二只白纸鹤。暴雨夜巡逻时，他数出天窗边多出了第十三只纸鹤，立刻悄悄反锁了展厅大门。",
                keywords = listOf("十二只纸鹤", "天窗", "第十三只", "反锁大门"),
                milestones = listOf("纸鹤的真正作用", "第十三只是什么", "为何反锁展厅"),
                questions = listOf(
                    SoupQuestion("q1", "十二只纸鹤", "这些纸鹤不只是普通装饰品吗？", Verdict.YES, "它们是艺术装置，同时也正好挂在天窗红外线区域下方。", null, listOf("装饰", "装置", "展品", "作用")),
                    SoupQuestion("q2", "天窗", "展厅里藏着不法分子或窃贼吗？", Verdict.KEY, "是的！正有一名窃贼刚从天窗潜入展厅。", 1, listOf("小偷", "窃贼", "贼", "有人", "闯入", "坏人")),
                    SoupQuestion("q3", "第十三只", "第十三只纸鹤其实是窃贼用来遮挡或伪装的东西吗？", Verdict.KEY, "关键线索！窃贼为了遮挡高处的红外警报探头，临时折了一只白纸罩伪装成纸鹤。", 0, listOf("遮挡", "伪装", "红外", "摄像头", "警报", "传感器", "监控")),
                    SoupQuestion("q4", "第十三只", "第十三只纸鹤是玻璃反光形成的错觉吗？", Verdict.NO, "不是倒影错觉，那里的确多出了一个实体纸折物。", null, listOf("倒影", "反光", "镜子", "错觉", "影子")),
                    SoupQuestion("q5", "反锁大门", "保安反锁大门是为了困住里面的窃贼吗？", Verdict.KEY, "没错！保安冷静反锁厚重展厅门，再退到值班室报警瓮中捉鳖。", 2, listOf("困住", "关住", "抓贼", "瓮中捉鳖", "报警", "逃跑")),
                    SoupQuestion("q6", "反锁大门", "保安自己是同伙吗？", Verdict.NO, "保安非常尽职机敏，绝非同伙。", null, listOf("同伙", "内鬼", "保安偷")),
                    SoupQuestion("q7", "天窗", "暴雨雷声帮窃贼掩盖了潜入动静吗？", Verdict.YES, "是的，窃贼故意选在暴雨夜撬开天窗盖声。", null, listOf("暴雨", "下雨", "雷声", "声音", "掩盖")),
                    SoupQuestion("q8", "十二只纸鹤", "十二只纸鹤代表十二个受害者吗？", Verdict.NO, "没有凶杀案，这就是纯粹的智斗防盗故事。", null, listOf("受害者", "死人", "凶杀", "尸体", "谋杀")),
                    SoupQuestion("q9", "第十三只", "窃贼离开前忘了拿走纸鹤吗？", Verdict.NO, "窃贼当时人还在展厅里伺机作案呢！", null, listOf("离开", "走了", "忘了拿")),
                    SoupQuestion("q10", "反锁大门", "这名窃贼最终被顺利抓获了吗？", Verdict.YES, "是的，警方赶到后在展厅内人赃并获。", null, listOf("抓获", "抓到", "结局", "警方")),
                ),
                hints = listOf(
                    "这并非灵异故事，也非谋杀案，而是美术馆里一场真实的防盗智斗。",
                    "为什么有人要在天窗附近多挂一只白色的“纸鹤”？想想安保探头的位置。",
                    "窃贼用白纸罩伪装成纸鹤遮挡高处传感器，却没想到保安每晚都精准数过 12 只！",
                ),
                quiz = listOf(
                    SoupQuizItem("多出来的“第十三只纸鹤”究竟是什么？", listOf("暴雨吹进来的真纸鹤", "窃贼用来遮挡高处红外探头的白色纸折罩", "玻璃窗上的倒影"), 1),
                    SoupQuizItem("保安为什么一眼就识破了异常？", listOf("他每晚巡逻都精准清点 12 只纸鹤的数量", "纸鹤颜色完全不同", "窃贼碰响了警铃"), 0),
                    SoupQuizItem("保安悄悄反锁展厅大门的用意是？", listOf("怕雨水打湿画作", "将仍在展厅内的窃贼困在里面并报警抓捕", "下班例行锁门"), 1),
                ),
                truth = "暴雨夜，一名窃贼趁雷雨声掩护从美术馆天窗潜入，为了挡住角落里的红外警报探头，他机智地折了一张白纸罩套在探头上，伪装成天窗下垂挂的白色纸鹤艺术装置。可他万万没想到，细心的保安每晚巡逻都会数一遍十二只纸鹤。数出第十三只的瞬间，保安不动声色反锁展厅大门并报警，将窃贼瓮中捉鳖。",
            ),

            // 4. 空荡的餐桌
            SoupStory(
                id = 3,
                title = "空荡的餐桌",
                genre = "温情治愈",
                difficulty = 2,
                surface = "除夕夜，老人摆好两副碗筷，对着空荡的座位聊了一整晚家常，还把一半饺子拨进对面碗里。零点钟声响起后，他笑着把那碗凉饺子装进保温盒放回冰箱。",
                keywords = listOf("两副碗筷", "对着空座聊", "零点钟声", "装盒放冰箱"),
                milestones = listOf("对面原本是谁的位置", "老人为何对着空座说话", "为何把饺子放进冰箱"),
                questions = listOf(
                    SoupQuestion("q1", "两副碗筷", "老人的家人或伴侣已经去世了吗？", Verdict.NO, "没有去世！对方健在，只是身在很远的地方。", null, listOf("去世", "死了", "亡妻", "鬼", "祭奠", "扫墓")),
                    SoupQuestion("q2", "两副碗筷", "空座位留给的是老人的孩子吗？", Verdict.KEY, "是的！那是正在外地执行长期任务的儿子（或女儿）的位置。", 0, listOf("儿子", "女儿", "孩子", "家人", "亲人")),
                    SoupQuestion("q3", "对着空座聊", "餐桌对面架着手机或录像设备吗？", Verdict.KEY, "直击核心！空座对面架着一台正在录制的相机/手机。", 1, listOf("手机", "录像", "视频", "拍摄", "相机", "屏幕", "直播")),
                    SoupQuestion("q4", "对着空座聊", "他们是在实时视频通话吗？", Verdict.NO, "不是实时通话——对方所在的地方有时差，而且除夕夜正值执勤或信号中断。", null, listOf("实时", "视频通话", "连线", "微信视频")),
                    SoupQuestion("q5", "零点钟声", "对方所处的地方和国内有明显时差或信号受限吗？", Verdict.KEY, "没错！孩子在极地科考站（或远洋航船），除夕夜无法实时连线。", 0, listOf("时差", "国外", "南极", "科考", "宇航员", "值班", "信号", "远洋")),
                    SoupQuestion("q6", "装盒放冰箱", "老人是节俭舍不得倒掉才放冰箱吗？", Verdict.NO, "不只是节俭，他留着这碗饺子另有温馨安排。", null, listOf("节俭", "浪费", "舍不得", "明天吃")),
                    SoupQuestion("q7", "装盒放冰箱", "他计划等第二天连线或对方回来时再热着一起吃吗？", Verdict.KEY, "是的！等明天早上对方换班有信号时，他会把这碗饺子热好，陪屏幕里的孩子吃一顿迟到的年夜饭。", 2, listOf("明天", "热", "一起吃", "视频时吃", "补过", "连线吃")),
                    SoupQuestion("q8", "对着空座聊", "老人患有失忆症或阿尔茨海默病吗？", Verdict.NO, "老人头脑非常清醒，充满仪式感与爱意。", null, listOf("失忆", "痴呆", "疯了", "幻觉", "精神")),
                    SoupQuestion("q9", "两副碗筷", "餐桌上的饺子有特殊馅料含义吗？", Verdict.IRRELEVANT, "只是孩子最爱吃的家常馅饺子。", null, listOf("馅", "硬币", "毒", "药")),
                    SoupQuestion("q10", "装盒放冰箱", "整件事充满了思念与双向奔赴吗？", Verdict.YES, "是的，哪怕隔着万里与时差，年味也不会缺席。", null, listOf("思念", "温暖", "感人", "团圆")),
                ),
                hints = listOf(
                    "别往悲伤或灵异方向猜——老人的亲人平安健在，只是除夕夜回不来。",
                    "老人对着空座位说话时，桌子对面其实摆着一件现代电子设备。",
                    "想想极地科考或远洋值守的时差与信号：他先录下年夜饭，明天再热好饺子隔屏同吃！",
                ),
                quiz = listOf(
                    SoupQuizItem("空座位原本是留给谁的？", listOf("已经过世的老伴", "远在极地科考/远洋执勤、无法实时连线的孩子", "迟到的邻居"), 1),
                    SoupQuizItem("老人为什么对着空座位聊了一整晚家常？", listOf("对面架着录像设备，专门录给执勤结束后的孩子看", "老人出现幻觉", "在背诵演讲稿"), 0),
                    SoupQuizItem("零点后把那碗饺子收进冰箱是为了？", listOf("第二天信号接通时热好，隔着屏幕陪孩子补吃年夜饭", "拿去喂流浪猫", "做成冰冻标本"), 0),
                ),
                truth = "老人的儿子正在南极科考站越冬，除夕夜恰逢暴风雪通信中断且存在时差。老人不愿让儿子错过年味，便摆好两副碗筷，在空座位对面架起手机录了一整晚家常和零点钟声；等天亮卫星信号接通、儿子下班吃早饭时，老人再把冰箱里这碗专属饺子热透，隔着屏幕陪儿子补上一顿热乎的团圆饭。",
            ),

            // 5. 画框里的倒影
            SoupStory(
                id = 4,
                title = "倒挂的风景画",
                genre = "密室巧思",
                difficulty = 2,
                surface = "收藏家在书房晕倒，醒来发现保险箱被盗，墙上那幅重达十公斤的风景油画竟被整个倒挂了过来。警探进门端详三秒，立刻锁定了刚离开的装裱师。",
                keywords = listOf("保险箱", "重达十公斤", "倒挂油画", "装裱师"),
                milestones = listOf("油画与密码的关系", "为何油画被倒挂", "为何锁定装裱师"),
                questions = listOf(
                    SoupQuestion("q1", "保险箱", "保险箱是被暴力撬开的吗？", Verdict.NO, "没有撬痕，小偷是直接输入正确密码打开的。", null, listOf("撬开", "暴力", "砸开", "破坏")),
                    SoupQuestion("q2", "保险箱", "保险箱的密码藏在这幅画或画框里吗？", Verdict.KEY, "直击要害！密码备忘贴纸就藏在画框背面的暗槽里。", 0, listOf("密码", "藏在画", "画框里", "背面", "提示", "数字")),
                    SoupQuestion("q3", "倒挂油画", "画里画的数字或钟楼倒过来看会变样吗？", Verdict.IRRELEVANT, "风景画本身对称性很强（雪山倒映在湖面），慌乱中很难一眼看出挂反了！", null, listOf("数字", "6809", "倒影", "钟楼", "镜像")),
                    SoupQuestion("q4", "倒挂油画", "小偷是故意倒挂油画向侦探挑衅吗？", Verdict.NO, "不是挑衅，小偷是在慌乱中不小心把画挂反了。", null, listOf("故意", "挑衅", "暗号", "留线索")),
                    SoupQuestion("q5", "倒挂油画", "画中描绘的是一幅上下几乎对称的雪山湖泊倒影图吗？", Verdict.KEY, "没错！因为湖面倒影和雪山几乎上下对称，小偷仓促挂回时没察觉挂倒了。", 1, listOf("对称", "雪山", "湖面", "水面倒影", "风景", "挂反")),
                    SoupQuestion("q6", "重达十公斤", "普通人能轻松摘下并重新挂回这幅画吗？", Verdict.KEY, "不能！这幅十公斤重的油画装有特制防盗暗扣挂钩，非专业人员根本摘不下来。", 2, listOf("摘下", "暗扣", "挂钩", "机关", "工具", "很重", "普通人")),
                    SoupQuestion("q7", "装裱师", "装裱师熟悉画框背面的防盗暗扣结构吗？", Verdict.KEY, "正是如此！只有刚刚亲手安装过这副暗锁画框的装裱师，才能在几秒内无声卸下再仓促挂回。", 2, listOf("暗锁", "熟悉", "安装", "装裱", "结构")),
                    SoupQuestion("q8", "装裱师", "油画本身被掉包成赝品了吗？", Verdict.NO, "油画仍是真迹，小偷的目标只是保险箱里的藏品。", null, listOf("赝品", "假画", "掉包", "换画")),
                    SoupQuestion("q9", "保险箱", "收藏家晕倒是因为装裱师下药吗？", Verdict.NO, "收藏家是低血糖突然晕倒，装裱师顺手起意行窃。", null, listOf("下药", "迷药", "打晕", "投毒", "谋杀")),
                    SoupQuestion("q10", "倒挂油画", "警探是靠颜料滴落方向还是签名位置发现画倒了的？", Verdict.YES, "油画右下角的画家签名跑到了左上角，一眼露馅！", null, listOf("签名", "落款", "发现", "怎么看出")),
                ),
                hints = listOf(
                    "保险箱没有任何撬痕——小偷是从画框背面找到了密码。",
                    "为什么小偷急着挂回画时会没发现挂倒了？想想什么风景画上下几乎一样。",
                    "重达十公斤且带防盗暗扣的画框，谁才能在极短时间内悄无声息地摘下又挂回去？",
                ),
                quiz = listOf(
                    SoupQuizItem("小偷为什么非要把重达十公斤的油画摘下来？", listOf("想把名画偷走", "为了查看藏在画框背面的保险箱密码", "画后面藏着保险箱"), 1),
                    SoupQuizItem("小偷挂回画时为什么没察觉自己挂倒了？", listOf("书房停电一片漆黑", "画的是上下几乎对称的雪山湖泊倒影图，慌乱中看走眼", "小偷是故意挑衅"), 1),
                    SoupQuizItem("警探凭什么瞬间锁定刚离开的装裱师？", listOf("地上掉了油画笔", "画框装有重型防盗暗扣，只有亲手安装的装裱师能迅速拆装", "装裱师指纹留在画布正中"), 1),
                ),
                truth = "收藏家习惯把保险箱密码贴在画框背面。当天装裱师上门修整完带有特制防盗暗扣的十公斤重型画框，见收藏家突发低血糖晕倒便起了贪念，凭专业手法秒拆画框拿到密码盗走藏品。慌乱挂回时，因画中雪山与湖面倒影几乎上下对称，他把画挂反了——角落倒置的画家签名与完好无损的防盗暗扣，让警探三秒就锁定了装裱师。",
            ),

            // 6. 雨夜的雨伞店
            SoupStory(
                id = 5,
                title = "雨夜的雨伞店",
                genre = "日常怪谈",
                difficulty = 2,
                surface = "暴雨倾盆，一个浑身湿透的人冲进街角老雨伞店，放着满架崭新雨伞不买，偏要花双倍价钱买走仓库里一把破了好几个洞的旧油纸伞，然后笑着走进了大雨里。",
                keywords = listOf("浑身湿透", "破洞油纸伞", "双倍价钱", "笑着进大雨"),
                milestones = listOf("买伞人的真实职业", "为何偏要破洞油纸伞", "为何愿付双倍急匆匆离开"),
                questions = listOf(
                    SoupQuestion("q1", "破洞油纸伞", "他买这把破伞是为了自己挡雨吗？", Verdict.NO, "根本不是为了遮雨，他本来就淋湿了。", null, listOf("挡雨", "遮雨", "怕湿", "自己用")),
                    SoupQuestion("q2", "破洞油纸伞", "这把破油纸伞里藏着值钱的古董或密信吗？", Verdict.NO, "伞里什么都没藏，它就是一把货真价实的破伞。", null, listOf("藏东西", "古董", "藏宝", "密信", "值钱", "文物")),
                    SoupQuestion("q3", "浑身湿透", "买伞的人是在附近拍电影或拍戏的工作人员吗？", Verdict.KEY, "直击核心！他是正在两条街外赶拍夜戏的剧组道具师！", 0, listOf("拍戏", "电影", "剧组", "道具", "演员", "拍摄", "摄影")),
                    SoupQuestion("q4", "破洞油纸伞", "剧本情节需要一把破旧漏雨的油纸伞吗？", Verdict.KEY, "没错！导演趁着难得的真暴雨临时加戏，急需一把有年代感的破洞油纸伞。", 1, listOf("剧本", "情节", "镜头", "角色", "需要破伞", "复古", "年代感")),
                    SoupQuestion("q5", "双倍价钱", "付双倍钱是因为时间紧迫、感谢老板翻仓库帮忙吗？", Verdict.KEY, "是的！暴雨随时可能停，剧组全员在雨里等着开机，双倍是给老板的加急酬谢。", 2, listOf("加急", "赶时间", "暴雨会停", "谢礼", "来不及", "急用")),
                    SoupQuestion("q6", "笑着进大雨", "他笑是因为终于救场成功、不用被导演骂了吗？", Verdict.YES, "哈哈正是！跑遍半条街终于找到完美道具，如释重负地笑着冲回片场。", null, listOf("开心", "找到", "救场", "松一口气", "完成任务")),
                    SoupQuestion("q7", "破洞油纸伞", "这把伞是他当年落在这家店的旧物吗？", Verdict.NO, "他和这家店此前毫无瓜葛。", null, listOf("以前", "旧物", "回忆", "初恋", "定情")),
                    SoupQuestion("q8", "浑身湿透", "他是个行为艺术家或网红在拍恶搞视频吗？", Verdict.NO, "是正规影视剧组的专业道具师。", null, listOf("网红", "直播", "恶搞", "艺术", "疯子")),
                    SoupQuestion("q9", "破洞油纸伞", "如果买了新伞现场剪洞不行吗？", Verdict.YES, "新伞剪出来边缘太崭新假得穿帮，老仓库里的真旧油纸伞才有沧桑质感。", null, listOf("自己剪", "做旧", "新伞剪", "穿帮")),
                    SoupQuestion("q10", "双倍价钱", "这把伞有灵异诅咒或避邪功能吗？", Verdict.NO, "完全没有超自然元素，纯属影视幕后趣事。", null, listOf("诅咒", "避邪", "灵异", "法器")),
                ),
                hints = listOf(
                    "他不要新伞、也不怕淋雨——这把伞不是拿来遮雨的，而是拿来“入镜”的！",
                    "想想什么职业的人会在暴雨夜满街狂奔，只为找一件充满年代沧桑感的破旧物件？",
                    "电影剧组趁真暴雨抢拍落魄夜戏，道具师找遍老街终于买到最真实的破油纸伞！",
                ),
                quiz = listOf(
                    SoupQuizItem("冲进雨伞店的神秘顾客真实身份是？", listOf("古董鉴定专家", "正在附近抢拍夜戏的影视剧组道具师", "雨伞店老板的旧友"), 1),
                    SoupQuizItem("为什么他放着新伞不要，偏买破了好几个洞的旧油纸伞？", listOf("伞骨里藏着藏宝图", "剧情需要一把真实沧桑的破油纸伞，新伞剪洞会穿帮", "他没带够买新伞的钱"), 1),
                    SoupQuizItem("他为什么痛快付了双倍价钱还笑着冲回大雨？", listOf("真暴雨随时会停，抢到救场道具如释重负赶回片场", "他淋雨发烧糊涂了", "老板强买强卖"), 0),
                ),
                truth = "两条街外一个年代剧剧组趁着难得的真暴雨临时加拍一场“落魄主角撑破伞独行”的重头夜戏。新伞拿剪刀剪洞在高清镜头下太假穿帮，急得满头大汗的道具师顶着大雨跑遍老街，终于在街角老店仓库淘到一把真实虫蛀泛黄的古董破油纸伞，痛快付了双倍加急酬谢费，笑着冲回片场救场。",
            ),

            // 7. 最后一张车票
            SoupStory(
                id = 6,
                title = "最后一张车票",
                genre = "悬疑反转",
                difficulty = 2,
                surface = "男子花钱买下了末班高铁的最后一张票，上车后却既不找座位也不放行李，一直死死盯着车门。发车三分钟后他长舒一口气，在下一站立刻下车回了家。",
                keywords = listOf("最后一张票", "盯着车门", "发车三分钟", "下一站回家"),
                milestones = listOf("他真正想去目的地吗", "为何抢最后一张票", "发车后为何松一口气"),
                questions = listOf(
                    SoupQuestion("q1", "最后一张票", "男子自己其实根本不想去终点站吗？", Verdict.KEY, "是的！他买票不是为了自己赶路。", 0, listOf("不想去", "不是自己坐", "不赶路", "没行李", "不想旅行")),
                    SoupQuestion("q2", "最后一张票", "他买下最后一张票是为了不让别人买到吗？", Verdict.KEY, "正中红心！他故意占住这趟末班车的最后一个名额，阻止某个人今晚离开本市！", 1, listOf("不让别人买", "阻止", "占座", "拦住", "买断", "不让上车")),
                    SoupQuestion("q3", "盯着车门", "他要拦住的人是违法嫌疑人或骗子吗？", Verdict.KEY, "是的！警方正在布控抓捕一名刚骗走老人积蓄的嫌疑人，对方企图搭末班高铁潜逃。", 1, listOf("嫌犯", "逃犯", "骗子", "小偷", "罪犯", "警察", "坏人", "通缉")),
                    SoupQuestion("q4", "盯着车门", "他在车门边是确认那个人没能混上车吗？", Verdict.KEY, "没错！他一直盯到检票停止、车门闭合、列车加速驶离站台，彻底确认对方没混进车厢。", 2, listOf("确认", "没上车", "逃跑", "关门", "混上来", "站台")),
                    SoupQuestion("q5", "最后一张票", "他想拦住的是负气离家出走的恋人或家人吗？", Verdict.NO, "不是情感纠纷，他协助阻截的是一名企图外逃的诈骗嫌犯。", null, listOf("恋人", "女朋友", "老婆", "孩子", "私奔", "挽留")),
                    SoupQuestion("q6", "发车三分钟", "发车三分钟后他收到了抓捕成功的消息或彻底放心了吗？", Verdict.YES, "是的，末班车驶离后，滞留候车室的嫌犯已被赶来的民警当场控制。", null, listOf("抓到了", "消息", "电话", "短信", "安全", "放心")),
                    SoupQuestion("q7", "下一站回家", "他是便衣民警或热心知情市民吗？", Verdict.YES, "他是协助民警蹲守车站的热心反诈志愿者/知情者（发现购票系统只剩最后一张票当机立断买下）。", null, listOf("警察", "便衣", "侦探", "志愿者", "身份")),
                    SoupQuestion("q8", "最后一张票", "列车上藏有危险品或炸弹吗？", Verdict.NO, "列车非常安全，没有任何爆炸物。", null, listOf("炸弹", "危险品", "恐怖", "劫持")),
                    SoupQuestion("q9", "下一站回家", "他坐一站车花费很贵吗？", Verdict.IRRELEVANT, "只是买了一张短途区间票就把整列车的余票锁死了，机智又划算。", null, listOf("多少钱", "贵不贵", "退款", "票价")),
                    SoupQuestion("q10", "盯着车门", "他上车是不是怕不检票进站余票被系统重新放出？", Verdict.YES, "细节满分！刷证进站上车既能盯死站台，也确保席位被牢牢占住。", null, listOf("放票", "检票", "余票", "退票")),
                ),
                hints = listOf(
                    "他连座位都不找、下一站就回家——说明他买票根本不是为了自己出行！",
                    "如果只有最后一张票，买下它就能让“另一个急着今晚出城的人”无票可买。",
                    "想想车站里的反诈/抓捕布控：锁死末班车最后一个名额，盯紧车门直到列车驶离！",
                ),
                quiz = listOf(
                    SoupQuizItem("男子买下末班高铁最后一张票的真正目的是？", listOf("体验头等舱", "买断最后余票，阻止企图潜逃出城的诈骗嫌犯上车", "帮朋友占座位"), 1),
                    SoupQuizItem("他为什么一直站在车门边不肯回座位？", listOf("确认闸机关闭、嫌疑人没有无票混进车厢", "晕车想吹风", "座位被人占了"), 0),
                    SoupQuizItem("发车三分钟后他为何长舒一口气？", listOf("列车彻底驶离本市且滞留车站的嫌犯已被警方控制", "他抢到了下一站折扣券", "手机终于有信号了"), 0),
                ),
                truth = "一名诈骗嫌犯骗走老人养老钱后企图乘末班高铁逃离本市，民警正赶往车站布控。协助追踪的热心反诈员发现这趟末班车只剩最后一张票，灵机一动立刻买下并刷证上车锁死名额，站在车门边紧盯站台确认嫌犯没混上车。发车三分钟确认列车驶离、警方在候车室顺利抓捕后，他安心在下一站下车回家。",
            ),

            // 8. 沉默的钢琴家
            SoupStory(
                id = 7,
                title = "沉默的钢琴家",
                genre = "温情治愈",
                difficulty = 3,
                surface = "世界知名钢琴家在个人独奏会上端坐琴凳，全程双手垂在身侧一音未弹，可演奏厅里却流淌出动人乐声。三分钟后曲终，全场观众含泪起立鼓掌。",
                keywords = listOf("双手未弹", "动人乐声", "三分钟", "含泪鼓掌"),
                milestones = listOf("琴声从何而来", "乐曲背后的主人", "观众为何含泪起立"),
                questions = listOf(
                    SoupQuestion("q1", "动人乐声", "钢琴家是在假弹或对口型放录音吗？", Verdict.NO, "绝非欺骗假弹——他压根没把手放到琴键上，毫不掩饰自己没有弹奏。", null, listOf("假弹", "假唱", "骗人", "放录音", "音响")),
                    SoupQuestion("q2", "动人乐声", "这架钢琴是能自己按动琴键的自动演奏钢琴吗？", Verdict.KEY, "直击核心！这是一架搭载精密记录系统的自动演奏钢琴，琴键正在自行起落。", 0, listOf("自动演奏", "自动钢琴", "自己动", "琴键自己", "智能钢琴", "纸卷")),
                    SoupQuestion("q3", "双手未弹", "钢琴家的手受伤或残疾无法弹琴了吗？", Verdict.NO, "他的双手完全健康，之前几首曲目都是他亲手弹完的。", null, listOf("受伤", "残废", "断了", "生病", "不能弹")),
                    SoupQuestion("q4", "三分钟", "这首三分钟的曲子是某位已故挚爱生前录下的吗？", Verdict.KEY, "没错！这是他因病离世的恩师（或女儿）生前留在这架记录钢琴里的最后一首未公开遗作。", 1, listOf("去世", "已故", "遗作", "老师", "恩师", "女儿", "妻子", "生前", "录下")),
                    SoupQuestion("q5", "含泪鼓掌", "观众们知道这首曲子的来历吗？", Verdict.KEY, "是的！大屏幕与节目单最后一页缓缓浮现说明：今夜最后三分钟的聚光灯，献给已逝的作曲者本人。", 2, listOf("知道", "节目单", "字幕", "大屏幕", "说明", "悼念", "致敬")),
                    SoupQuestion("q6", "动人乐声", "乐声是幕后有人藏在台下代弹的吗？", Verdict.NO, "舞台上没有第二位演奏者。", null, listOf("幕后", "代弹", "替身", "别人弹", "藏着人")),
                    SoupQuestion("q7", "双手未弹", "这是在致敬约翰·凯奇无声作品《4分33秒》吗？", Verdict.NO, "不是无声作品——琴声真实而动人地响了整整三分钟！", null, listOf("4分33秒", "无声", "行为艺术", "实验")),
                    SoupQuestion("q8", "含泪鼓掌", "钢琴家把聚光灯让给了空着的琴键吗？", Verdict.YES, "是的，他安静陪伴在侧，把最后一支独奏舞台完整还给了挚爱的遗音。", null, listOf("聚光灯", "让给", "陪伴", "舞台")),
                    SoupQuestion("q9", "三分钟", "这首曲子是整场音乐会的安可（返场）压轴曲吗？", Verdict.YES, "是的，作为返场压轴曲，给全场带来了最深的震撼与感动。", null, listOf("安可", "返场", "压轴", "最后一首")),
                    SoupQuestion("q10", "动人乐声", "钢琴本身发生故障或灵异事件了吗？", Verdict.NO, "纯粹是现代自动记录钢琴技术与真挚情感的结合。", null, listOf("灵异", "鬼弹琴", "故障")),
                ),
                hints = listOf(
                    "他双手垂在身侧毫不掩饰，观众却毫无受骗感——说明琴声来源本身就是演出的一部分。",
                    "什么样的钢琴能在无人触碰琴键的情况下，精准还原某位演奏者的每一次力度与踏板？",
                    "如果这首 3 分钟遗作来自一位再也无法登台的挚爱，他双手垂落是在把舞台让给谁？",
                ),
                quiz = listOf(
                    SoupQuizItem("台上的钢琴家没动手，动人的琴声是怎么发出来的？", listOf("幕后藏着替身演奏", "自动演奏钢琴精准回放了事先记录的琴键动作", "现场播放普通 MP3"), 1),
                    SoupQuizItem("这首三分钟曲子的真正演奏者是谁？", listOf("钢琴家已故的恩师/挚爱生前录下的未公开遗作", "人工智能即时生成", "钢琴家自己提前录好的"), 0),
                    SoupQuizItem("观众三分钟后为何集体含泪起立鼓掌？", listOf("节目单揭晓真相，被钢琴家将独奏舞台留给逝者的深情打动", "误以为演出结束了", "被音响效果震撼"), 0),
                ),
                truth = "返场压轴时，舞台换上了一架精密自动记录演奏钢琴。钢琴家双手垂落静坐一旁，琴键却自行起落，精准还原出他因病早逝的女儿（也是他最骄傲的小弟子）生前留下的最后一首三分钟未公开练习曲。当幕布与节目单亮出这段故事，他把聚光灯与独奏舞台完整献给了已逝挚爱，全场观众热泪盈眶、起立致敬。",
            ),

            // 9. 永远满电的旧手机
            SoupStory(
                id = 8,
                title = "永远满电的旧手机",
                genre = "温情治愈",
                difficulty = 3,
                surface = "外婆那部老旧按键机充一次电竟然能用整整半年，每天早上电量都稳稳显示 100%。直到某个清晨，手机突然响起低电量提示，外婆立刻红了眼眶。",
                keywords = listOf("老旧按键机", "每天 100%", "半年不断电", "红了眼眶"),
                milestones = listOf("手机电池其实如何", "谁在每天默默充电", "低电量意味着什么"),
                questions = listOf(
                    SoupQuestion("q1", "老旧按键机", "这部手机的电池其实早已老化、根本撑不了半年吗？", Verdict.KEY, "是的！这块旧电池早就不耐用了，一天不用也会掉电。", 0, listOf("老化", "电池坏", "掉电", "撑不了", "假显示", "系统bug")),
                    SoupQuestion("q2", "老旧按键机", "是手机电量显示芯片坏了所以卡在 100% 吗？", Verdict.NO, "显示很正常，它每天早上是真的充满了电。", null, listOf("显示坏", "卡住", "故障", "bug", "假电量")),
                    SoupQuestion("q3", "每天 100%", "每天都有人趁外婆睡着悄悄帮她充好电吗？", Verdict.KEY, "正中要害！有人每天清晨都会顺手替容易忘事的外婆把手机充满放回床头。", 1, listOf("有人充", "帮忙充", "悄悄", "偷偷充电", "别人充")),
                    SoupQuestion("q4", "每天 100%", "默默帮她充电的是住在附近的亲人（比如孙子或老伴）吗？", Verdict.KEY, "是的！是住隔壁楼、每天清晨出门上学/上班的孙子，总悄悄绕进门替她拔掉满电的充电器。", 1, listOf("孙子", "外孙", "老伴", "儿子", "女儿", "家人", "亲人")),
                    SoupQuestion("q5", "红了眼眶", "外婆红了眼眶是因为帮她充电的人去世了吗？", Verdict.NO, "别难过，没有生离死别！是成长与远行的不舍。", null, listOf("去世", "死了", "生病", "出事", "车祸", "住院")),
                    SoupQuestion("q6", "红了眼眶", "手机突然低电量，说明那位亲人已经离开这座城市远行了吗？", Verdict.KEY, "是的！孙子坐凌晨最早一班火车去外地上大学（开启远行），临走没忍心吵醒外婆。", 2, listOf("离开", "远行", "上大学", "搬走", "出差", "走了", "火车", "告别")),
                    SoupQuestion("q7", "半年不断电", "外婆以前知道是有人每天偷偷充电吗？", Verdict.YES, "她其实隐约知道，却一直默契地享受着这份笨拙又细心的牵挂。", null, listOf("知道", "发现", "以为", "瞒着")),
                    SoupQuestion("q8", "老旧按键机", "手机里收到了告别短信所以她才哭吗？", Verdict.NO, "哪怕还没看短信，单凭那声久违的低电量滴声，她就瞬间懂了孩子已经出发。", null, listOf("短信", "留言", "电话", "纸条")),
                    SoupQuestion("q9", "每天 100%", "手机接了无线充电桌或隐藏电线吗？", Verdict.NO, "普通老式插线充电，全靠亲人日复一日的细心。", null, listOf("无线充电", "太阳能", "隐藏电线", "黑科技")),
                    SoupQuestion("q10", "红了眼眶", "这是一个关于亲情陪伴与远行不舍的故事吗？", Verdict.YES, "是的，平淡细节里藏着最深的爱。", null, listOf("亲情", "不舍", "温暖", "感人")),
                ),
                hints = listOf(
                    "老旧手机不可能靠一块电池撑半年，但电量显示 100% 却是真的满电。",
                    "想想外婆经常忘记充电，是谁能半年如一日在每天清晨帮她充好电放回床头？",
                    "没有悲剧或意外——有一天清晨没人再替她充电了，是因为最亲近的晚辈远行求学了。",
                ),
                quiz = listOf(
                    SoupQuizItem("旧按键机为什么能整整半年每天早上都是 100% 电量？", listOf("换了特制核能电池", "亲人每天清晨悄悄替健忘的外婆充满电", "屏幕坏了一直卡在 100%"), 1),
                    SoupQuizItem("这天清晨突然响起低电量提示意味着什么？", listOf("每天替她充电的孙子已搭早班车去外地上大学远行了", "家里停电了", "充电器丢了"), 0),
                    SoupQuizItem("外婆红了眼眶的主要情绪是？", listOf("心疼买新手机的钱", "察觉孩子已启程远行，既骄傲又满怀不舍", "担心手机坏掉"), 1),
                ),
                truth = "外婆上了年纪总忘给老年机充电，电池也早已一天就耗光。住隔壁的外孙怕她联系不上家人，连续半年每天凌晨出门前都悄悄进门替她把手机充满放回床头，外婆便笑称这手机神了。那天清晨手机突然响起低电量警报，外婆瞬间明白外孙已经搭最早一班列车去外地上大学了，没忍心吵醒她——她摸着手机红了眼眶。",
            ),

            // 10. 海龟汤（经典致敬）
            SoupStory(
                id = 9,
                title = "海龟汤（经典原版）",
                genre = "经典必玩",
                difficulty = 3,
                surface = "一名久经风浪的航海家走进海边小馆，点了一碗招牌海龟汤。他刚尝了一小口，脸色瞬间惨白，放下汤匙冲出餐馆，此后终生再未踏上甲板。",
                keywords = listOf("航海家", "尝了一小口", "脸色惨白", "再未登船"),
                milestones = listOf("多年前的海上经历", "为何味道让他震惊", "当年喝的究竟是什么"),
                questions = listOf(
                    SoupQuestion("q1", "尝了一小口", "这碗海龟汤本身有毒或变质了吗？", Verdict.NO, "汤本身非常鲜美正规，毫无问题。", null, listOf("有毒", "变质", "坏了", "下毒", "难喝")),
                    SoupQuestion("q2", "尝了一小口", "是因为这碗真正的海龟汤，味道和他记忆中完全不一样吗？", Verdict.KEY, "直击要害！这口真海龟汤的味道，与他当年喝过的“海龟汤”截然不同！", 1, listOf("味道不同", "不一样", "以前喝过", "记忆", "味道")),
                    SoupQuestion("q3", "航海家", "他多年前曾遭遇船难并漂流到荒岛吗？", Verdict.KEY, "是的！几年前他所在的船队遭遇海难，他和挚友同伴漂流到了绝境荒岛。", 0, listOf("船难", "海难", "荒岛", "遇险", "漂流", "沉船")),
                    SoupQuestion("q4", "航海家", "他在船难期间曾经失明或重伤看不见东西吗？", Verdict.KEY, "没错！他在风浪中双眼暂时失明，完全依赖同伴照料。", 0, listOf("失明", "瞎了", "看不见", "受伤", "眼睛")),
                    SoupQuestion("q5", "脸色惨白", "当年在荒岛上，同伴曾喂他喝过一碗自称是“海龟汤”的救命汤吗？", Verdict.KEY, "是的！断粮绝境时，同伴端来一碗温热的汤谎称抓到了海龟，靠这碗汤他撑到了救援船抵达。", 2, listOf("同伴", "朋友", "救命", "喂他", "谎称", "以前喝")),
                    SoupQuestion("q6", "脸色惨白", "当年荒岛上其实根本没有海龟，同伴做出了巨大牺牲吗？", Verdict.KEY, "真相揭晓：荒岛寸草不生毫无海龟，同伴在绝境中编造了善意谎言，用自己最后的生机换他活了下来，而同伴自己没能撑到获救。", 2, listOf("没有海龟", "牺牲", "死了", "没活下来", "换他活", "骗他")),
                    SoupQuestion("q7", "再未登船", "餐馆老板是他当年的仇人吗？", Verdict.NO, "老板素不相识，只是照常做菜。", null, listOf("老板", "仇人", "厨师", "认识")),
                    SoupQuestion("q8", "再未登船", "他对海鲜或海龟肉严重过敏吗？", Verdict.NO, "并非过敏，冲击来自内心尘封的记忆。", null, listOf("过敏", "哮喘", "生病")),
                    SoupQuestion("q9", "航海家", "获救后他的视力恢复了吗？", Verdict.YES, "是的，获救后经治疗重见光明，后来他想重温当年救命的味道才点了这碗汤。", null, listOf("视力恢复", "治好", "复明", "看见")),
                    SoupQuestion("q10", "脸色惨白", "这是海龟汤这一游戏名称的经典由来故事吗？", Verdict.YES, "没错！这正是情境猜谜被称为「海龟汤」的起源原型。", null, listOf("由来", "起源", "经典", "名字")),
                ),
                hints = listOf(
                    "餐馆的汤完全没问题——让他崩溃的是：原来“真正的海龟汤”竟然不是记忆里的味道！",
                    "想想这位航海家几年前遭遇船难流落绝境、双眼暂时失明时，是谁给了他一碗“海龟汤”？",
                    "当年荒岛根本没有海龟，重尝真汤让他瞬间识破了挚友当年舍命保他活下去的沉重谎言。",
                ),
                quiz = listOf(
                    SoupQuizItem("航海家只尝了一口海龟汤为何脸色惨白？", listOf("汤里吃出了异物", "真海龟汤的味道与当年救命那碗“海龟汤”完全不同", "他突然想起船忘锁了"), 1),
                    SoupQuizItem("当年海难漂流绝境时，航海家处于什么状态？", listOf("双眼暂时失明，完全信任并依赖同行挚友照料", "独自一人在荒岛", "在游轮上度假"), 0),
                    SoupQuizItem("他冲出餐馆瞬间明白的沉重真相是？", listOf("餐馆卖的是假汤", "当年荒岛根本没有海龟，挚友用最后的生机与谎言换他撑到了获救", "自己对海龟过敏"), 1),
                ),
                truth = "几年前他遭遇海难漂流荒岛，风浪中双眼暂时失明。弹尽粮绝之际，同行挚友端来一碗温热的汤，笑着说抓到了海龟，硬是让他喝下撑到了救援船赶来，可挚友自己却没能挺过那个寒夜。多年后重见光明的他在海边小馆点了一碗真正的海龟汤，入口瞬间发现味道截然不同——他刹那明白当年荒岛根本没有海龟，挚友是用生命最后的谎言换自己活了下来。",
            ),

            // 11. 荒漠中的半根火柴（世界经典）
            SoupStory(
                id = 10,
                title = "荒漠中的半根火柴",
                genre = "经典必玩",
                difficulty = 3,
                surface = "探险队在无人荒漠中央发现一名坠地遇难的男子，他全身赤裸、身旁散落着零星衣物，手里却死死攥着半根折断的火柴，周围数公里内没有任何脚印或车辙。",
                keywords = listOf("无人荒漠", "全身赤裸", "半根火柴", "无脚印车辙"),
                milestones = listOf("他从哪里坠落", "为何脱光衣物", "半根火柴的含义"),
                questions = listOf(
                    SoupQuestion("q1", "无脚印车辙", "他是从高空中坠落到沙漠里的吗？", Verdict.KEY, "直击方向！地面没有任何脚印与车痕，因为他根本不是走过来的，而是从天上掉下来的！", 0, listOf("天上", "高空", "坠落", "掉下来", "飞行")),
                    SoupQuestion("q2", "无人荒漠", "他和同伴当时乘坐的是热气球吗？", Verdict.KEY, "是的！他和同伴驾驶热气球横越荒漠，途中遭遇漏气与超重危机。", 0, listOf("热气球", "气球", "飞艇", "同行", "同伴")),
                    SoupQuestion("q3", "无人荒漠", "他乘坐的是民航客机或降落伞故障吗？", Verdict.NO, "不是飞机，也不存在降落伞故障。", null, listOf("飞机", "客机", "降落伞", "跳伞")),
                    SoupQuestion("q4", "全身赤裸", "他和同伴脱掉衣物是为了减轻负重吗？", Verdict.KEY, "没错！他们先抛光了所有沙袋、行李甚至全身衣物，热气球却依旧在不断下坠。", 1, listOf("减重", "超重", "负重", "脱衣", "太重", "重量")),
                    SoupQuestion("q5", "全身赤裸", "他是被人抢劫剥光衣服后抛尸荒漠的吗？", Verdict.NO, "没有凶杀也没有抢劫，脱衣是他自愿为了求生减重。", null, listOf("抢劫", "凶杀", "谋杀", "抛尸", "被杀")),
                    SoupQuestion("q6", "半根火柴", "半根火柴是用来生火取暖或求救的吗？", Verdict.NO, "不是用来点火，它是用来做「决定」的工具。", null, listOf("点火", "生火", "取暖", "信号", "照明")),
                    SoupQuestion("q7", "半根火柴", "他们是用抽火柴（抽签）的方式决定谁跳下去的吗？", Verdict.KEY, "真相核心！为了保住热气球上其余人的性命，大家约定抽火柴决生死，抽中折断的半根短火柴者必须纵身跳下。", 2, listOf("抽签", "抽火柴", "短火柴", "赌命", "决定谁跳")),
                    SoupQuestion("q8", "半根火柴", "男子抽中了最短的那半根火柴并主动履行了约定吗？", Verdict.KEY, "是的，他抽中半根短火柴后紧攥着它跳出吊篮，让热气球重新爬升救了同伴。", 2, listOf("抽中", "牺牲", "自己跳", "救同伴", "约定")),
                    SoupQuestion("q9", "无人荒漠", "沙漠里藏着猛兽或沙尘暴吞噬了他的脚印吗？", Verdict.NO, "和猛兽无关，也不是沙尘暴掩盖脚印。", null, listOf("猛兽", "野兽", "沙尘暴", "风沙")),
                    SoupQuestion("q10", "半根火柴", "他的同伴最终靠减重脱离了险境吗？", Verdict.YES, "是的，他跳下后热气球恢复升力，同伴飞出了荒漠。", null, listOf("同伴活了", "得救", "脱离险境", "获救")),
                ),
                hints = listOf(
                    "周围连一只脚印都没有，说明他不是「走进」荒漠的——抬头看看天空！",
                    "什么交通工具一旦超重就需要大家把行李甚至身上的衣服统统扔掉？",
                    "热气球连衣服都扔光了还是太重，必须少一个人——手里的「半根火柴」正是抽签的结果！",
                ),
                quiz = listOf(
                    SoupQuizItem("为何男子周围数公里没有任何脚印或车辙？", listOf("沙尘暴吹平了所有痕迹", "他是从高空热气球上坠落到荒漠中央的", "他是被直升机空投的"), 1),
                    SoupQuizItem("他为何几乎脱光了全身衣物？", listOf("沙漠中暑神志不清", "热气球漏气下坠，众人先丢光行李和衣物试图减重", "遭匪徒洗劫"), 1),
                    SoupQuizItem("他手里紧攥着的半根火柴代表什么？", listOf("没划着的求救火柴", "众人抽火柴决定谁跳下减重，他抽中了最短的生死签", "藏着地图的记号"), 1),
                ),
                truth = "几名探险者乘热气球横越荒漠时遭遇泄漏与超重危机，眼看即将坠毁。众人先抛掉全部沙袋、装备甚至脱光衣物仍无法止住下坠，唯有牺牲一人才能保住其余人。他们折断一根火柴作为生死签，男子抽中了那半根短火柴，信守约定紧攥着它跳出吊篮，热气球随即重新拉升脱险，而他坠落荒漠中央再无脚印。",
            ),

            // 12. 熄灭的灯塔（经典反转）
            SoupStory(
                id = 11,
                title = "熄灭的灯塔",
                genre = "经典必玩",
                difficulty = 2,
                surface = "晴朗清晨，独居悬崖边的老人像往常一样翻开刚送来的晨报。看到头版新闻的瞬间他脸色惨白，疯了一样冲上顶楼拉亮大灯，随后瘫坐台阶上抱头痛哭。",
                keywords = listOf("悬崖老人", "头版新闻", "冲上顶楼开灯", "抱头痛哭"),
                milestones = listOf("老人的真实职业", "头版报道了什么事", "为何此刻疯了般开灯"),
                questions = listOf(
                    SoupQuestion("q1", "悬崖老人", "老人住的建筑是一座海边灯塔吗？", Verdict.KEY, "完全正确！老人正是守护这片暗礁海域二十年的老灯塔看守员。", 0, listOf("灯塔", "海边", "守塔", "守灯", "航标")),
                    SoupQuestion("q2", "头版新闻", "头版新闻报道的是一起昨夜发生的海难或沉船事故吗？", Verdict.KEY, "关键线索！报纸头版刊登昨夜浓雾中有船只触礁倾覆，酿成惨重事故。", 1, listOf("海难", "沉船", "触礁", "撞船", "轮船", "事故")),
                    SoupQuestion("q3", "头版新闻", "新闻里提到他的家人就在那艘出事的船上吗？", Verdict.NO, "船上没有他的亲属，让他崩溃的是事故原因。", null, listOf("家人", "儿子", "妻子", "亲人")),
                    SoupQuestion("q4", "冲上顶楼开灯", "顶楼那盏大灯是给过往船只指明暗礁航道的灯塔主灯吗？", Verdict.KEY, "是的！只要这盏大灯亮着，船长就能避开悬崖下方的致命暗礁群。", 0, listOf("主灯", "航道", "探照灯", "指路", "暗礁")),
                    SoupQuestion("q5", "冲上顶楼开灯", "老人昨晚不小心忘了开灯，或误关了灯塔电源吗？", Verdict.KEY, "直击真相！昨晚浓雾弥漫，他睡前顺手拉下客厅总闸省电，却忘了灯塔主灯也接在同一路闸上，导致整夜灯塔熄灭！", 2, listOf("忘开灯", "关灯", "断电", "总闸", "熄灭", "疏忽")),
                    SoupQuestion("q6", "冲上顶楼开灯", "有人故意破坏电路陷害这位老人吗？", Verdict.NO, "没有任何人为破坏或谋杀，全是老人一时疏忽酿成大祸。", null, listOf("破坏", "陷害", "谋杀", "凶手", "剪电线")),
                    SoupQuestion("q7", "抱头痛哭", "他在大白天冲上去开灯是因为愧疚崩溃、想弥补却为时已晚吗？", Verdict.KEY, "是的，大白天亮灯早已救不回昨夜的船，那是他陷入极度自责后的本能反应。", 2, listOf("愧疚", "自责", "后悔", "太晚", "崩溃")),
                    SoupQuestion("q8", "悬崖老人", "老人身患绝症或精神失常吗？", Verdict.NO, "他神智完全清醒，此前二十年从未出过差错。", null, listOf("精神病", "绝症", "疯了", "失忆")),
                    SoupQuestion("q9", "头版新闻", "昨夜海面天气晴朗风平浪静吗？", Verdict.NO, "昨夜其实起了漫天浓雾，船只全靠灯塔信号辨位，今晨才放晴。", null, listOf("晴朗", "大雾", "浓雾", "暴风雨")),
                    SoupQuestion("q10", "抱头痛哭", "老人随后会主动承担失职责任吗？", Verdict.YES, "是的，他抱头痛哭后主动拨打电话自首并辞去了守塔工作。", null, listOf("自首", "辞职", "负责", "报警")),
                ),
                hints = listOf(
                    "建在海边悬崖顶上、顶楼装有巨大明灯的建筑是什么？",
                    "头版新闻里出事的是一艘昨夜摸黑航行的船——它为什么会撞上悬崖暗礁？",
                    "昨夜浓雾里灯塔整晚没亮，老人看完新闻才惊觉是自己睡前误关了灯，愧疚难当！",
                ),
                quiz = listOf(
                    SoupQuizItem("悬崖边独居老人的真实身份是？", listOf("退休船长", "海边灯塔守灯人", "气象站观测员"), 1),
                    SoupQuizItem("晨报头版究竟刊登了什么消息让他脸色惨白？", listOf("灯塔即将拆除", "昨夜浓雾中灯塔熄灭，导致货轮触礁酿成海难", "他的老房子被拍卖"), 1),
                    SoupQuizItem("晴朗白天他冲上顶楼开灯并抱头痛哭的原因是？", listOf("屋里太暗看不清报纸", "惊觉昨夜自己疏忽误关了主灯酿成大祸，追悔莫及", "测试电路是否故障"), 1),
                ),
                truth = "老人是守卫暗礁海域二十年的老灯塔看守员。昨夜海面大雾弥漫，他睡前迷糊顺手拉下了总电闸，竟把塔顶主灯一同熄灭。清晨天气放晴，他在晨报头版看到昨夜因灯塔无光导致过往船只触礁倾覆的惨剧，瞬间如遭雷击——他在大白天发疯般冲上顶楼推亮主灯，却深知为时已晚，瘫在台阶上痛哭失声。",
            ),

            // 13. 酒吧里的一杯水（世界神汤）
            SoupStory(
                id = 12,
                title = "酒吧里的一杯水",
                genre = "逻辑脑洞",
                difficulty = 1,
                surface = "一个男人步履匆忙地推开深夜酒吧大门，结结巴巴地向酒保要一杯清水。酒保盯着他看了两秒，突然从吧台下抽出一把仿真猎枪朝天花板猛地一扣扳机。男人吓得僵住三秒，随后竟笑着连说谢谢转身离开了。",
                keywords = listOf("结结巴巴", "要一杯水", "突然吓唬", "笑着道谢"),
                milestones = listOf("男人为何急着要水", "酒保举枪的真正用意", "为何没喝水反倒道谢"),
                questions = listOf(
                    SoupQuestion("q1", "结结巴巴", "男人当时正在止不住地剧烈打嗝吗？", Verdict.KEY, "一针见血！男人正犯剧烈打嗝（呃逆），连要一杯水都说得断断续续！", 0, listOf("打嗝", "呃逆", "停不下来", "嗝")),
                    SoupQuestion("q2", "要一杯水", "他要清水是为了喝水压住身体某个尴尬毛病吗？", Verdict.KEY, "是的！民间常说大口喝水能止住打嗝，他就是冲进来找水止嗝的。", 0, listOf("止嗝", "喝水", "偏方", "压住", "难受")),
                    SoupQuestion("q3", "突然吓唬", "酒保是把男人错认成通缉犯或劫匪了吗？", Verdict.NO, "完全没有认错，酒保很清楚他只是普通路人。", null, listOf("通缉犯", "劫匪", "小偷", "认错", "仇人")),
                    SoupQuestion("q4", "突然吓唬", "酒保故意吓他一大跳，其实是在帮他吗？", Verdict.KEY, "没错！酒保一眼看出他打嗝难受，决定用「惊吓止嗝」的偏方直接帮他一把！", 1, listOf("帮他", "吓他", "惊吓", "治好", "偏方")),
                    SoupQuestion("q5", "笑着道谢", "被枪声猛地吓了一跳后，男人的打嗝立刻停了吗？", Verdict.KEY, "真相大白！一声巨响吓得他魂飞魄散，膈肌痉挛瞬间缓解，打嗝彻底消失！", 2, listOf("停了", "好了", "不打了", "治好了", "消失")),
                    SoupQuestion("q6", "笑着道谢", "男人没喝水就走，是因为原本的问题已经解决了吗？", Verdict.KEY, "是的！打嗝已经治好，不再需要喝水，于是他笑着向机智的酒保道谢离开。", 2, listOf("不需要水", "解决", "不用喝", "道谢")),
                    SoupQuestion("q7", "要一杯水", "这杯水里原本会被下毒吗？", Verdict.NO, "没有下毒也没有任何犯罪情节，是个超机智的幽默小故事。", null, listOf("下毒", "毒药", "暗算", "犯罪")),
                    SoupQuestion("q8", "突然吓唬", "酒保手里的是装满真子弹的致命真枪吗？", Verdict.NO, "只是用来造声势吓人的仿真/空包弹，毫无伤人意图。", null, listOf("真枪", "杀人", "开枪打死", "子弹")),
                    SoupQuestion("q9", "结结巴巴", "男人是口吃患者或喝醉酒了吗？", Verdict.NO, "他平时说话很利索，只是此刻被持续打嗝打断。", null, listOf("口吃", "结巴", "喝醉", "醉酒")),
                    SoupQuestion("q10", "笑着道谢", "男人和酒保之前彼此认识吗？", Verdict.IRRELEVANT, "两人素不相识，这并不影响酒保机智出手。", null, listOf("认识", "朋友", "熟人")),
                ),
                hints = listOf(
                    "这不是犯罪或悬疑剧——想象一下，你在什么生理小毛病发作时会「说话断断续续、急着找一杯水喝」？",
                    "除了喝水之外，生活中还有哪种广为流传的「土办法」能瞬间治好那个毛病？",
                    "喝水止打嗝，猛地吓一跳也能瞬间止打嗝！酒保用一声响帮他省了水钱！",
                ),
                quiz = listOf(
                    SoupQuizItem("男人冲进酒吧结结巴巴要清水是为了什么？", listOf("刚跑完马拉松渴坏了", "剧烈打嗝停不下来，想喝水止嗝", "想借水暗号接头"), 1),
                    SoupQuizItem("酒保突然抽出仿真枪朝天花板扣扳机的真实用意是？", listOf("以为他是来抢劫的", "故意狠狠吓他一跳，帮他治好打嗝", "店里不卖免费白开水"), 1),
                    SoupQuizItem("男人愣了三秒后为何没喝水反而笑着道谢离开？", listOf("怕挨打赶紧赔笑溜走", "惊吓瞬间治好了打嗝，不再需要喝水，由衷感谢酒保的机智", "他其实是检查消防的"), 1),
                ),
                truth = "男人突然犯了剧烈打嗝，连话都说不连贯，只好冲进路边酒吧想讨一杯清水压压嗝。机智的酒保一眼看穿他的窘境，干脆从吧台下抽出仿真猎枪朝天砰的一声狠狠吓了他一大跳。男人魂都吓飞了，顽固的打嗝竟瞬间戛然而止——他回过神来忍俊不禁，笑着向酒保道谢后心满意足地走了。",
            ),

            // 14. 空荡房间里的一滩水（密室巧思）
            SoupStory(
                id = 13,
                title = "空荡房间里的一滩水",
                genre = "密室巧思",
                difficulty = 2,
                surface = "警探推开刚清空的旧仓库，发现一份失窃的绝密胶卷盒竟被牢牢粘在四米高的天花板横梁上。仓库里四壁光秃、空无一物，既无梯子也无桌椅，只有胶卷正下方水泥地上留着一大滩清水。",
                keywords = listOf("四米横梁", "空无一物", "没有梯子", "一大滩清水"),
                milestones = listOf("藏匿者如何够到四米高", "那滩水的真实来历", "为何工具凭空消失"),
                questions = listOf(
                    SoupQuestion("q1", "一大滩清水", "地上的那滩水曾经是固态的冰块吗？", Verdict.KEY, "绝妙直觉！那滩清水正是巨大的实心方冰融化后留下的！", 1, listOf("冰", "冰块", "冻住", "融化", "化水")),
                    SoupQuestion("q2", "四米横梁", "藏匿者是站在这块大冰块上才够到四米横梁的吗？", Verdict.KEY, "没错！他从冷库拉来一块两米多高的巨型冰砖垫脚，稳稳把胶卷贴上横梁。", 0, listOf("垫脚", "踩在", "站上去", "够到", "高度")),
                    SoupQuestion("q3", "没有梯子", "藏匿者是杂技演员或使用了攀岩绳索吗？", Verdict.NO, "完全没有使用绳索，也并非特技飞檐走壁。", null, listOf("杂技", "绳索", "攀岩", "轻功", "无人机")),
                    SoupQuestion("q4", "空无一物", "藏匿者之所以用冰块而不用梯子，是为了毁灭脚手架痕迹吗？", Verdict.KEY, "是的！冰块在盛夏仓库里会随时间彻底融化，让后续搜查的人根本想不到胶卷能藏在四米高空！", 2, listOf("隐藏", "消失", "痕迹", "销毁", "不留证据")),
                    SoupQuestion("q5", "一大滩清水", "这滩水是屋顶漏雨或水管破裂造成的吗？", Verdict.NO, "屋顶完好无损，仓库内也没有给排水管道。", null, listOf("漏雨", "下雨", "水管", "漏水")),
                    SoupQuestion("q6", "四米横梁", "藏匿胶卷的人是靠他人扛在肩上递上去的吗？", Verdict.NO, "他是独自一人完成藏匿的。", null, listOf("同伙", "扛肩", "两个人", "搭人梯")),
                    SoupQuestion("q7", "空无一物", "当时仓库里的室内温度高于零度吗？", Verdict.YES, "是的，室温足够让巨型冰块在一夜之间完全化作一滩清水。", null, listOf("温度", "天气热", "夏天", "融化时间")),
                    SoupQuestion("q8", "没有梯子", "胶卷盒是被人从地面用弹弓或胶水枪射上去的吗？", Verdict.NO, "胶卷盒被仔细贴在横梁背面的盲区，必须近距离徒手粘贴。", null, listOf("弹弓", "扔上去", "射上去", "抛")),
                    SoupQuestion("q9", "一大滩清水", "这起案件涉及任何超自然或灵异力量吗？", Verdict.NO, "纯粹是经典的物理物态变化巧思！", null, listOf("鬼", "灵异", "超自然", "魔法")),
                    SoupQuestion("q10", "四米横梁", "警探正是看到地面那滩水才抬头搜查横梁的吗？", Verdict.YES, "没错，密闭干燥仓库里凭空出现一滩清水，瞬间暴露了头顶的秘密！", null, listOf("抬头", "发现", "线索", "暴露")),
                ),
                hints = listOf(
                    "空荡荡的房间里，唯一不合常理的东西就是胶卷正下方的「一大滩清水」。",
                    "想一想：什么东西既能当结实的「高台」让人踩上去，过一夜又会自己变成一滩水？",
                    "巨型方冰！藏匿者踩着冰块把胶卷贴上横梁，离开后冰块彻底融化成了水！",
                ),
                quiz = listOf(
                    SoupQuizItem("地面正下方那一大滩清水的真实前身是什么？", listOf("屋顶渗漏的雨水", "一块两米多高的巨型实心方冰", "洗刷地面的残水"), 1),
                    SoupQuizItem("藏匿者如何独自够到四米高的横梁背面？", listOf("徒手爬墙", "搬来巨型冰块垫脚站上去粘贴", "用长竹竿挑上去"), 1),
                    SoupQuizItem("为何警方破门时屋里看不到任何攀爬工具？", listOf("工具被同伙搬走了", "冰块在室温下彻夜融化，化作清水不留实物痕迹", "梯子藏在墙缝里"), 1),
                ),
                truth = "窃贼偷走绝密胶卷后想在空仓库里找个绝对盲区暂存，却怕留下梯子引人怀疑。他趁夜从冷库运来一块两米多高的工业巨冰摆在正中，稳稳踩上冰顶将胶卷粘在四米高的横梁背面，随后悄然离去。一夜过去，巨冰在室温下彻底化作一滩清水，反而成了机敏警探抬头仰望横梁的破案线索。",
            ),

            // 15. 永远提前六层下电梯（逻辑脑洞）
            SoupStory(
                id = 14,
                title = "永远提前六层下电梯",
                genre = "逻辑脑洞",
                difficulty = 1,
                surface = "他住在公寓顶层 28 楼，每天早上都直接乘电梯到一楼出门。可傍晚回家时，如果电梯里只有他一个人且今天没下雨，他总会按下 22 楼，再气喘吁吁爬六层楼梯回家；若是下雨天或电梯里有邻居，他却能直达 28 楼。",
                keywords = listOf("住 28 楼", "独自且晴天", "只按 22 楼", "下雨天直达"),
                milestones = listOf("28 楼按钮本身正常吗", "为何只够到 22 楼", "雨天靠什么按到 28 楼"),
                questions = listOf(
                    SoupQuestion("q1", "只按 22 楼", "是因为他身高不够（或坐轮椅），伸手最高只能按到 22 楼按钮吗？", Verdict.KEY, "正中靶心！他身材娇小（或是矮个子少年/袖珍人），独自伸长手臂最高也只够到 22 楼的按钮！", 1, listOf("身高", "太矮", "够不到", "个子矮", "侏儒", "小孩", "轮椅")),
                    SoupQuestion("q2", "下雨天直达", "下雨天他随身带着长柄雨伞，可以用伞尖戳到 28 楼按钮吗？", Verdict.KEY, "绝妙推理！晴天两手空空够不到 28 楼，下雨天手里拎着雨伞正好能用伞柄轻松按亮 28 楼！", 2, listOf("雨伞", "伞", "长柄伞", "戳", "工具")),
                    SoupQuestion("q3", "住 28 楼", "公寓电梯的 28 楼按钮坏了吗？", Verdict.NO, "电梯所有按钮都完好灵敏，只是位置装得太高。", null, listOf("坏了", "故障", "失灵", "停运")),
                    SoupQuestion("q4", "独自且晴天", "电梯里有邻居时，他会请个子高的邻居顺手帮按 28 楼吗？", Verdict.KEY, "是的！只要电梯里有别人，礼貌说一句「麻烦帮按一下 28 楼」就能直接到家。", 0, listOf("帮忙", "代按", "请别人", "邻居按")),
                    SoupQuestion("q5", "住 28 楼", "为什么他每天早上出门时却能直接从 28 楼坐电梯到 1 楼？", Verdict.YES, "因为「1 楼」按钮位于按键板最底端，他轻轻松松就能按到！", 0, listOf("1楼", "一楼", "最下面", "底端", "下楼")),
                    SoupQuestion("q6", "只按 22 楼", "他是因为想锻炼身体才故意爬六层楼梯的吗？", Verdict.NO, "如果为了锻炼，下雨天或有邻居时就不会直达 28 楼啦。", null, listOf("锻炼", "减肥", "健身", "习惯")),
                    SoupQuestion("q7", "独自且晴天", "他患有幽闭恐惧症害怕独自坐太久电梯吗？", Verdict.NO, "他完全不怕坐电梯，下雨天独自一人也照样直达 28 楼。", null, listOf("恐惧症", "害怕", "幽闭", "心理")),
                    SoupQuestion("q8", "下雨天直达", "下雨天他穿着增高雨靴才够到按钮吗？", Verdict.NO, "雨靴加不了几十厘米高度，靠的是手里的长条随身物品。", null, listOf("雨靴", "鞋子", "增高")),
                    SoupQuestion("q9", "只按 22 楼", "23 到 27 楼发生过什么可怕的事让他不敢停靠吗？", Verdict.NO, "没有任何灵异或危险，纯粹是按钮高度物理限制。", null, listOf("灵异", "可怕", "凶案", "鬼")),
                    SoupQuestion("q10", "住 28 楼", "如果 22 楼以上已经被人提前按亮了 28 楼，他也会直接坐上去吗？", Verdict.YES, "当然会！只要 28 楼亮着他就不用爬楼梯。", null, listOf("亮着", "提前按")),
                ),
                hints = listOf(
                    "电梯完好无损！比较一下「1 楼按钮」和「28 楼按钮」在电梯按键面板上的物理位置差异。",
                    "为什么「有别人在」和「下雨天」这两件八竿子打不着的事，都能帮他解决同一个难题？",
                    "个子太矮够不到最上面的 28 楼按钮——有别人能帮忙按，下雨天手里的长柄伞能直接捅到 28 楼！",
                ),
                quiz = listOf(
                    SoupQuizItem("为何他独自晴天回家时永远只能按 22 楼？", listOf("28 楼按钮晴天接触不良", "他身材矮小，徒手最高只够到 22 楼按钮", "他坚持晴天爬楼健身"), 1),
                    SoupQuizItem("为何每天早上出门却能轻松直达 1 楼？", listOf("早上管理员帮他按", "1 楼按钮在面板最下方，他轻松就能按到", "早上有邻居同行"), 1),
                    SoupQuizItem("下雨天即使独自坐电梯，他靠什么直达 28 楼？", listOf("雨天穿了厚底雨靴", "用手里带着的长柄雨伞捅按 28 楼按钮", "雨天物业开放语音控制"), 1),
                ),
                truth = "这位住户身材矮小（身高远低于普通成年人）。老式公寓电梯的楼层按键排成竖列，1 楼在最底端他每天下楼一伸手就够得到；但 28 楼排在最高处，他踮起脚尖最高也只按得到 22 楼。因此有邻居时他便请人代按，下雨天则靠随身携带的长柄雨伞精准戳亮 28 楼，唯有晴天独行时才不得不从 22 楼爬楼梯回家。",
            ),

            // 16. 穿出隧道的列车（经典心理反转）
            SoupStory(
                id = 15,
                title = "穿出隧道的列车",
                genre = "悬疑反转",
                difficulty = 2,
                surface = "男子独自搭夜班火车去外地求医，历经漫长治疗后终于彻底痊愈，满怀欣喜地坐上返程列车。中途列车猛地驶入一条没有亮灯的长隧道，车厢骤然陷入伸手不见五指的漆黑，他瞬间崩溃痛哭并一把拉下了紧急制动阀。",
                keywords = listOf("外地求医", "彻底痊愈", "车厢漆黑", "崩溃拉制动"),
                milestones = listOf("他治好的是什么病", "黑暗让他产生了什么误判", "为何在隧道里彻底崩溃"),
                questions = listOf(
                    SoupQuestion("q1", "外地求医", "他之前患的是导致双目失明的严重眼疾吗？", Verdict.KEY, "直击要害！他原本双目失明多年，这次去外地做复明手术终于重见光明！", 0, listOf("眼睛", "失明", "瞎", "盲人", "眼疾", "复明", "视力")),
                    SoupQuestion("q2", "车厢漆黑", "车厢突然全黑时，他以为是自己的眼睛复发再次失明了吗？", Verdict.KEY, "完全正确！老式车厢进隧道瞬间彻底断光，他根本没意识到进了隧道，以为刚治好的眼睛又瞎了！", 1, listOf("复发", "又瞎了", "再次失明", "手术失败", "以为瞎了")),
                    SoupQuestion("q3", "车厢漆黑", "隧道里发生了火灾、抢劫或恐怖袭击吗？", Verdict.NO, "车厢里平安无事，没有任何坏人或故障。", null, listOf("火灾", "抢劫", "凶手", "袭击", "停电事故")),
                    SoupQuestion("q4", "外地求医", "他治的是幽闭恐惧症或严重精神疾病吗？", Verdict.NO, "不是心理疾病，而是实打实的五官感官障碍。", null, listOf("幽闭", "精神病", "抑郁", "恐惧症")),
                    SoupQuestion("q5", "崩溃拉制动", "他拉下紧急制动阀是因为陷入巨大绝望想叫停列车求救吗？", Verdict.KEY, "是的！从重见光明的狂喜跌回“永久失明”的深渊，巨大的心理落差击垮了他，他拼命拉停列车呼救。", 2, listOf("绝望", "求救", "崩溃", "落差", "停下")),
                    SoupQuestion("q6", "彻底痊愈", "其实他的手术非常成功，视力完全没有问题吗？", Verdict.YES, "是的！当乘务员打着手电赶来、列车驶出隧道后，他才破涕为笑发现虚惊一场！", 2, listOf("成功", "没问题", "虚惊一场", "复明", "没事")),
                    SoupQuestion("q7", "车厢漆黑", "当时车厢里的应急照明恰好没开（或车厢熄灯休息）吗？", Verdict.YES, "没错，夜班卧铺车厢原本只靠窗外月光和站灯透亮，一钻进长隧道便瞬间全黑。", null, listOf("没开灯", "熄灯", "月光", "太黑")),
                    SoupQuestion("q8", "外地求医", "他是一名外科医生或列车司机吗？", Verdict.IRRELEVANT, "他的职业与本故事的反转毫无关系。", null, listOf("医生", "司机", "职业")),
                    SoupQuestion("q9", "崩溃拉制动", "其他乘客当时也什么都看不见吗？", Verdict.YES, "是的，全车厢都陷入黑暗，只是别人知道进了隧道，而刚复明的他第一反应却想到了眼睛。", null, listOf("其他乘客", "一样黑", "别人")),
                    SoupQuestion("q10", "彻底痊愈", "这场误会在驶出隧道后被解开、迎来好结局了吗？", Verdict.YES, "是的，乘务员亮起手电的一瞬，他在耀眼光芒里喜极而泣。", null, listOf("结局", "解开", "好结局", "光")),
                ),
                hints = listOf(
                    "紧盯两个关键词：「彻底痊愈」和「突然陷入伸手不见五指的漆黑」。",
                    "哪一种病在刚刚治好时，会让人对「眼前突然全黑」产生毁天灭地的恐惧？",
                    "他刚治好双目失明！列车钻入无灯隧道瞬间全黑，他误以为手术失败自己又瞎了！",
                ),
                quiz = listOf(
                    SoupQuizItem("男子去外地彻底治好的究竟是什么病？", listOf("严重幽闭恐惧症", "多年的双目失明眼疾", "重度耳聋"), 1),
                    SoupQuizItem("列车钻入黑暗隧道瞬间，他为何突然崩溃痛哭？", listOf("想起了车祸阴影", "误以为复明手术失败、双眼再次陷入永久失明", "包里的药丢了"), 1),
                    SoupQuizItem("真相揭开时的实际情况是？", listOf("他的视力完好无损，只是老式夜车进了无灯隧道导致全黑", "他的眼睛确实复发了", "全车遭遇停电故障"), 0),
                ),
                truth = "男子双目失明多年，这次专程去外地做了复明手术，拆下纱布重见光明后满心欢喜地搭夜班火车回家。夜车熄灯后原本借着窗外微弱月光还能看见轮廓，谁知列车骤然钻入漫长无灯隧道，眼前刹那漆黑一片。毫无心理防备的他瞬间误以为手术失败、自己再次失明，在巨大绝望中痛哭着拉响紧急制动阀——直到乘务员举着手电冲来，他才在光亮中破涕为笑。",
            ),

            // 17. 满地木屑的房间（经典心机神作）
            SoupStory(
                id = 16,
                title = "满地木屑的房间",
                genre = "细思极恐",
                difficulty = 3,
                surface = "马戏团因经费紧缩，宣布只留下一名个子最矮的「袖珍魔术师」。失明的小个子魔术师一直稳居全团最矮，可最终丈量前夜，他独自在屋里摸了一圈家具后竟绝望地主动交出了退团信，而他家桌椅脚边散落着一撮细木屑。",
                keywords = listOf("谁最矮留谁", "失明魔术师", "摸一圈家具", "桌椅脚木屑"),
                milestones = listOf("为何摸家具让他绝望", "细木屑是怎么来的", "背后谁动了手脚"),
                questions = listOf(
                    SoupQuestion("q1", "桌椅脚木屑", "有人偷偷溜进他家把桌椅和床腿都锯短了一截吗？", Verdict.KEY, "拍案叫绝！桌椅腿全被偷偷锯短了几厘米，角落的细木屑正是锯子留下的铁证！", 1, listOf("锯短", "锯了", "家具变矮", "锯腿", "锯子", "砍短")),
                    SoupQuestion("q2", "摸一圈家具", "失明的他摸到熟悉家具变矮，误以为是自己突然长高了吗？", Verdict.KEY, "直击要害！看不见的他每天靠家具高度感知参照，一摸桌子床沿全变低了，绝望地以为自己突然异常长高输定了！", 0, listOf("长高", "以为变高", "参照物", "错觉", "输定了")),
                    SoupQuestion("q3", "谁最矮留谁", "幕后动手的正是马戏团里与他竞争名额的另一名魔术师吗？", Verdict.KEY, "没错！那位原本比他略高的竞争对手不甘淘汰，趁他外出潜入房间锯短了所有家具，用心理战逼退了他！", 2, listOf("竞争对手", "另一个", "同行", "对手", "马戏团")),
                    SoupQuestion("q4", "失明魔术师", "他其实真的在比赛前夜身体突然长高了吗？", Verdict.NO, "成年人的身高一毫米都没变，变矮的只是他的家具。", null, listOf("真的长高", "发育", "吃药长高")),
                    SoupQuestion("q5", "桌椅脚木屑", "木屑是白蚁蛀空家具或者他自己雕刻魔术道具留下的吗？", Verdict.NO, "不是白蚁，也不是他自己动手锯的。", null, listOf("白蚁", "虫蛀", "魔术道具", "雕刻")),
                    SoupQuestion("q6", "摸一圈家具", "这起事件中有人受伤或遭到暴力威胁吗？", Verdict.NO, "没有任何暴力胁迫，全是一场极其阴毒的感官欺骗局。", null, listOf("威胁", "暴力", "打伤", "绑架", "杀害")),
                    SoupQuestion("q7", "失明魔术师", "他因为看不见，没能发现地板角落那些细木屑吗？", Verdict.YES, "是的！正因为他失明，才没发现桌脚下散落的木屑和新鲜锯痕。", null, listOf("看不见木屑", "没发现", "盲人")),
                    SoupQuestion("q8", "谁最矮留谁", "马戏团老板是这场阴谋的幕后主使吗？", Verdict.NO, "老板毫不知情，纯粹是想留下的竞争者耍的卑劣手段。", null, listOf("老板", "团长", "串通")),
                    SoupQuestion("q9", "摸一圈家具", "如果他第二天坚持去现场比身高，其实原本能赢吗？", Verdict.YES, "是的！只要他去站上尺子，他依然是最矮的那一个。", null, listOf("能赢", "本来最矮", "其实没高")),
                    SoupQuestion("q10", "桌椅脚木屑", "他退团后有人帮他发现那些木屑揭穿骗局吗？", Verdict.YES, "是的，帮他搬行李的场务看到了新鲜锯痕和木屑，真相终究水落石出。", null, listOf("揭穿", "发现真相", "后续")),
                ),
                hints = listOf(
                    "失明的人每天在家靠什么来感觉自己的「相对高度」？——熟悉到骨子里的桌子、椅子和床沿！",
                    "想想看：地板上为什么会出现「桌椅脚边的新鲜细木屑」？谁拿锯子来过？",
                    "对手偷偷锯短了他家所有家具的腿！看不见的他摸到家具齐刷刷变矮，误以为自己突然长高输定了！",
                ),
                quiz = listOf(
                    SoupQuizItem("屋里桌椅脚边散落的细木屑是如何产生的？", listOf("家具老旧生了白蚁", "竞争对手潜入房间，把所有家具腿都锯短了一截", "魔术师自己改装了道具箱"), 1),
                    SoupQuizItem("盲人魔术师摸了一圈家具后为何突然绝望？", listOf("以为家中遭贼值钱东西没了", "发觉熟悉的桌椅床沿全都变矮了，误以为自己突然长高会输掉留团名额", "发现家具坏了修不起"), 1),
                    SoupQuizItem("这场阴谋的真正幕后黑手是谁？", listOf("马戏团老板", "与他竞争唯一留团名额的另一位袖珍魔术师", "房东"), 1),
                ),
                truth = "马戏团另一名原本稍高一点的竞争者为了保住饭碗，趁失明魔术师外出排练时潜入他家，悄悄把屋里所有桌子、椅子、床架甚至门把下的木腿全锯短了几厘米。当晚盲人魔术师摸着熟悉了一辈子的家具，惊骇地发觉一切都齐刷刷变低了——看不见满地木屑的他误以为自己竟然突然长高、注定落选，心灰意冷之下提前交出了退团信。",
            ),

            // 18. 深夜的拍立得（网友高分悬疑）
            SoupStory(
                id = 17,
                title = "深夜的拍立得",
                genre = "细思极恐",
                difficulty = 2,
                surface = "独居女生睡前在床上随手拍了张拍立得翻拍发给闺蜜道晚安。闺蜜点开放大看了两秒，竟没有回复微信，而是立刻打来语音电话，用极其平常的语气让她马上下楼替自己拿趟闪送，还叮嘱「披上外套直接出门，千万别回头」。",
                keywords = listOf("拍立得自拍", "放大看两秒", "不回微信直接打电话", "别回头立刻下楼"),
                milestones = listOf("照片背景藏着什么", "为何不发文字提醒", "假借拿闪送的用意"),
                questions = listOf(
                    SoupQuestion("q1", "放大看两秒", "闺蜜在照片背景里发现了房间内藏着陌生闯入者吗？", Verdict.KEY, "脊背发凉！放大照片后，卧室衣柜门缝（或镜子反光）里赫然露出一双盯着床上的眼睛！", 0, listOf("有人", "陌生人", "闯入者", "小偷", "衣柜", "眼睛", "镜子", "藏人")),
                    SoupQuestion("q2", "不回微信直接打电话", "闺蜜不发文字消息，是怕女生尖叫或反应异常惊动屋里的危险分子吗？", Verdict.KEY, "极度冷静的机智！如果发字说「衣柜里有人」，女生惊呼回头反而会刺激对方立刻行凶！", 1, listOf("惊动", "打草惊蛇", "害怕", "尖叫", "回头", "暴露")),
                    SoupQuestion("q3", "别回头立刻下楼", "「下楼拿闪送」是闺蜜临时编造的借口，只为把她安全骗出屋子吗？", Verdict.KEY, "完全正确！用自然日常的借口让她立刻离开危险房间，同时闺蜜另一头已经同步报警！", 2, listOf("借口", "骗出去", "离开房间", "逃出来", "安全", "报警")),
                    SoupQuestion("q4", "拍立得自拍", "照片里拍到了超自然幽灵或灵异鬼影吗？", Verdict.NO, "不是灵异鬼怪，比鬼更可怕的是藏在室内的活人歹徒！", null, listOf("鬼", "幽灵", "灵异", "灵异照片")),
                    SoupQuestion("q5", "别回头立刻下楼", "楼下真的有闺蜜点给她的夜宵或闪送包裹吗？", Verdict.NO, "根本没有什么闪送，那全是紧急救命的托词。", null, listOf("真的有", "外卖", "包裹", "礼物")),
                    SoupQuestion("q6", "放大看两秒", "闺蜜是通过女生床边的落地镜或微开的衣柜门缝发现异常的吗？", Verdict.YES, "是的，拍立得强闪光灯正好打亮了昏暗衣柜门缝里藏着的那双反光眼睛。", 0, listOf("闪光灯", "反光", "门缝", "床底", "反光镜")),
                    SoupQuestion("q7", "不回微信直接打电话", "闺蜜自己和歹徒是一伙的吗？", Verdict.NO, "绝对不是！闺蜜的临场冷静救了她一命。", null, listOf("同伙", "害她", "坏人", "背叛")),
                    SoupQuestion("q8", "别回头立刻下楼", "女生听话径直走出了家门并最终平安脱险吗？", Verdict.YES, "是的！她走到保安亭后闺蜜才在电话里告诉她真相，警察随后将藏匿者当场抓获。", null, listOf("平安", "脱险", "抓获", "安全了")),
                    SoupQuestion("q9", "拍立得自拍", "女生在拍照时自己有察觉到房间里多了一个人吗？", Verdict.NO, "房间只开了床头小灯，她背对衣柜丝毫没有察觉。", null, listOf("察觉", "知道", "听见")),
                    SoupQuestion("q10", "拍立得自拍", "这件事和拍立得相纸过期或故障有关吗？", Verdict.NO, "相纸完全正常，恰恰是闪光灯拍清了暗处细节。", null, listOf("过期", "相纸", "故障")),
                ),
                hints = listOf(
                    "别往灵异方向猜——放大闺蜜看到的照片背景，想想拍立得闪光灯照亮了卧室哪处暗角？",
                    "如果屋里真的藏着危险的陌生人，直接发微信提醒「快跑，衣柜里有人」会发生什么后果？",
                    "闺蜜怕她惊呼回头打草惊蛇，故意装作淡定打电话骗她下楼拿假闪送，一举救她脱险！",
                ),
                quiz = listOf(
                    SoupQuizItem("闺蜜放大拍立得照片两秒后看到了什么？", listOf("桌上忘了关的电热毯", "闪光灯照出微开衣柜门缝里藏着一双陌生人的眼睛", "窗外有人放烟花"), 1),
                    SoupQuizItem("为何闺蜜不发微信提醒而故意打电话编造「下楼拿闪送」？", listOf("微信发不出去", "怕女生惊呼回头打草惊蛇，用日常借口稳住局势把她安全带离屋子", "想给她一个深夜惊喜"), 1),
                    SoupQuizItem("女生按照叮嘱不回头走出家门后发生了什么？", listOf("真的拿到了夜宵", "顺利撤到小区保安处脱险，闺蜜同步报了警", "发现只是自家猫"), 1),
                ),
                truth = "独居女生背对衣柜拍照时，拍立得的强闪光灯意外照亮了昏暗角落——微开的衣柜门缝里竟藏着一双盯着她的陌生眼睛！收到照片的闺蜜放大两秒瞬间毛骨悚然，但她极度冷静，深知发消息提醒极易让女生惊叫回头刺激歹徒行凶，于是直接拨通电话假装随口让她下楼拿闪送并叮嘱别回头，同时用另一部手机果断报警，成功救下闺蜜。",
            ),

            // 19. 只剩一半的蛋糕（温情治愈）
            SoupStory(
                id = 18,
                title = "只剩一半的蛋糕",
                genre = "温情治愈",
                difficulty = 1,
                surface = "十岁的小女孩过生日时，特意切下最大一块草莓蛋糕放进冰箱留给上夜班的爸爸。第二天清晨，她打开冰箱发现那块蛋糕被工整地切走了一半，最鲜红的大草莓却完好留在另一半上，餐桌边还留着一个洗净的保温饭盒。小女孩红着眼睛，默默去厨房给爸爸熬了一锅热粥。",
                keywords = listOf("留给爸爸", "切走一半", "大草莓还在", "洗净保温盒"),
                milestones = listOf("谁吃了那半块蛋糕", "为何把草莓和另一半留下", "保温饭盒透露了什么"),
                questions = listOf(
                    SoupQuestion("q1", "切走一半", "那半块蛋糕是下夜班回来的爸爸吃的吗？", Verdict.KEY, "是的！爸爸凌晨下班疲惫到家，打开冰箱看到了女儿留给他的生日蛋糕。", 0, listOf("爸爸", "父亲", "夜班回来", "回来吃")),
                    SoupQuestion("q2", "切走一半", "是家里的宠物或小偷偷吃了半块蛋糕吗？", Verdict.NO, "蛋糕切得非常工整，是爸爸亲手切开吃的。", null, listOf("猫", "狗", "宠物", "小偷", "老鼠")),
                    SoupQuestion("q3", "大草莓还在", "爸爸故意只吃没有草莓的那一半，把最好吃的草莓留给女儿早上吃吗？", Verdict.KEY, "戳中泪点！爸爸怕女儿白白省下自己最爱吃的草莓蛋糕，只吃了没有水果的素胚那一半，把大草莓整整齐齐留给她！", 1, listOf("留给女儿", "爱吃草莓", "舍不得", "让给女儿", "父爱")),
                    SoupQuestion("q4", "洗净保温盒", "爸爸凌晨回家怕吵醒女儿，自己悄悄垫了肚子又洗净饭盒天亮前就去忙了吗？", Verdict.KEY, "是的！爸爸连夜值完班回来看了女儿一眼、洗好昨天的冷饭盒，怕吵醒她睡觉，连热口饭都没敢开火便又出门奔波（或倒头睡在客厅）。", 2, listOf("怕吵醒", "没吃热饭", "心疼", "奔波", "冷饭", "辛苦")),
                    SoupQuestion("q5", "留给爸爸", "爸爸其实忘记了昨天是女儿的生日吗？", Verdict.NO, "爸爸一直记在心里，只是临时加班错过了吹蜡烛，满心愧疚。", null, listOf("忘记", "不记得", "不关心")),
                    SoupQuestion("q6", "大草莓还在", "爸爸是因为对草莓过敏才不吃草莓的吗？", Verdict.NO, "他完全不过敏，纯粹是把最好的都留给孩子。", null, listOf("过敏", "不喜欢", "讨厌草莓")),
                    SoupQuestion("q7", "洗净保温盒", "小女孩熬热粥是因为心疼爸爸通宵吃冷饭、想让他醒来/回来喝口热的吗？", Verdict.KEY, "是的！懂事的女孩读懂了那半块蛋糕与饭盒里无声的爱，决定用一锅热粥回应爸爸。", 2, listOf("心疼", "热粥", "回应", "暖胃", "懂事")),
                    SoupQuestion("q8", "切走一半", "家里发生了什么悲剧或爸爸遭遇意外了吗？", Verdict.NO, "完全没有悲剧！这是一碗双向奔赴的超温暖清汤。", null, listOf("去世", "意外", "车祸", "悲剧")),
                    SoupQuestion("q9", "大草莓还在", "蛋糕切走一半是因为放坏了爸爸削掉坏的部分吗？", Verdict.NO, "蛋糕很新鲜，爸爸特意挑了不带草莓的素胚吃。", null, listOf("发霉", "坏了", "过期")),
                    SoupQuestion("q10", "留给爸爸", "父女俩的感情非常深厚温暖吗？", Verdict.YES, "是的，彼此都在默默把最好的一切留给对方。", null, listOf("感情好", "温暖", "亲情", "感动")),
                ),
                hints = listOf(
                    "别往悬疑方向想，这是一碗满载双向奔赴的温情清汤。",
                    "想想看：为什么蛋糕被「工整切走一半」，偏偏把最诱人的那颗「大草莓」完好留在冰箱里？",
                    "爸爸凌晨下班悄悄吃了没草莓的那半，把最好的留给女儿，女儿心疼爸爸通宵辛苦便熬了热粥！",
                ),
                quiz = listOf(
                    SoupQuizItem("冰箱里的那半块蛋糕是谁工整切走吃掉的？", listOf("邻居阿姨", "凌晨刚下夜班回家的爸爸", "家里的小猫"), 1),
                    SoupQuizItem("爸爸为什么特意把带着大草莓的那一半留在冰箱里？", listOf("他对草莓严重过敏", "舍不得吃女儿最爱的草莓，只吃了素胚那一半把最好的留给她", "蛋糕太甜吃不下"), 1),
                    SoupQuizItem("小女孩看到蛋糕和洗净的饭盒后默默熬热粥是因为？", listOf("怕爸爸回来骂她", "读懂了爸爸通宵辛苦又把最好的留给自己的爱，心疼爸爸想让他喝口热的", "冰箱里没有别的食材"), 1),
                ),
                truth = "爸爸临时通宵加班错过了女儿的十岁生日。凌晨三点拖着疲惫身躯回到家，他怕开火热饭吵醒熟睡的女儿，便悄悄洗净冷饭盒，看到女儿特意留下的大块草莓蛋糕既感动又舍不得——他工整地切走没有水果的那一半垫了肚子，把顶着最大一颗红草莓的那半留回冰箱。清晨女儿看懂了这份无声的偏爱，红着眼眶默默去厨房给爸爸熬了一锅热粥。",
            ),

            // 20. 超重的空纸箱（硬核推理巧思）
            SoupStory(
                id = 19,
                title = "超重的空纸箱",
                genre = "密室巧思",
                difficulty = 3,
                surface = "高端公寓连续一周每晚都有住户门口的快递失窃，可走廊和电梯监控里从未拍到任何外人进出。老保安盯着整晚监控回放，突然注意到 7 楼一名瘦弱住户每次下楼扔超大号「空纸箱」时，电梯面板竟然都会亮起超重警报，他立刻笑着拨通了报警电话。",
                keywords = listOf("快递失窃", "无外人进出", "扔超大空纸箱", "电梯超重警报"),
                milestones = listOf("为何拍不到外人", "超大空纸箱里藏着什么", "超重警报暴露了什么"),
                questions = listOf(
                    SoupQuestion("q1", "扔超大空纸箱", "7 楼住户所谓的「空纸箱」其实根本不空，里面塞着东西吗？", Verdict.KEY, "直击破绽！一个普通瘦弱住户拎着空纸箱不可能让额定载重数百公斤的电梯报警！", 1, listOf("不空", "藏着", "里面有人", "塞满", "重物")),
                    SoupQuestion("q2", "电梯超重警报", "空纸箱里其实装满了楼内失窃的快递（甚至还藏着同伙）吗？", Verdict.KEY, "完全正确！箱子里塞满了偷来的贵重快递与沉重家电，甚至用滑轮车推着一整箱赃物，加上他自己/同伙直接让电梯触发载重告警！", 1, listOf("快递", "赃物", "偷的", "同伙", "藏人", "家电")),
                    SoupQuestion("q3", "无外人进出", "窃贼其实就是本楼 7 楼住户自己（或他用大纸箱把同伙带进了楼）吗？", Verdict.KEY, "没错！因为是本楼住户正常刷卡进出，监控里当然拍不到任何「外人」，他还故意买大号纸箱作掩护！", 0, listOf("住户自己", "内部人", "监守自盗", "带进来", "同伙")),
                    SoupQuestion("q4", "电梯超重警报", "这台公寓电梯其实早就存在严重的重量传感器故障吗？", Verdict.NO, "电梯称重非常精准——平时六七个人一起坐都不超重，偏偏他拉着一个“空纸箱”进了满员电梯就响铃。", null, listOf("故障", "坏了", "失灵", "误报")),
                    SoupQuestion("q5", "扔超大空纸箱", "他把偷来的快递伪装成「下楼扔废旧空纸箱」光明正大运出监控区吗？", Verdict.KEY, "是的！用滑板推车运走封好的大纸箱，在监控画面里看着像极了热心扔废纸箱的普通住户。", 2, listOf("伪装", "运出去", "转移", "掩护", "销赃")),
                    SoupQuestion("q6", "电梯超重警报", "保安是通过电梯里的其他乘客反应或面板超重提示发现纸箱异常沉重的吗？", Verdict.KEY, "绝佳观察！电梯里原本只站了四五个人远未满载，他推着所谓“空纸箱”一进来就立刻嘀嘀报超重，彻底露馅！", 2, listOf("发现", "超重", "露馅", "重量", "四五个人")),
                    SoupQuestion("q7", "快递失窃", "失窃的快递其实是快递员自己没派送监守自盗吗？", Verdict.NO, "快递员确实都放到了各家门口，是在深夜被人沿走廊顺走的。", null, listOf("快递员", "没送", "外卖员")),
                    SoupQuestion("q8", "无外人进出", "这起失窃案涉及楼顶索降或外墙攀爬吗？", Verdict.NO, "全无高空攀爬，全靠「最危险的监控底下当眼皮子戏法」。", null, listOf("攀爬", "翻窗", "索降", "外墙")),
                    SoupQuestion("q9", "扔超大空纸箱", "纸箱里藏着的是遇害者的尸体吗？", Verdict.NO, "只是盗窃快递案，不涉及任何命案。", null, listOf("尸体", "死人", "杀人", "凶杀")),
                    SoupQuestion("q10", "电梯超重警报", "警方随后在地下车库或 7 楼住户家中起获了全部失窃快递吗？", Verdict.YES, "是的，人赃并获，连同地下车库里正待转运的一整车“空纸箱”全被截获！", null, listOf("抓获", "人赃并获", "找到快递", "破案")),
                ),
                hints = listOf(
                    "监控拍不到任何「外人」，说明作案者一定能合法刷卡进出，或者被「藏在某个东西里」带进了楼。",
                    "紧盯那个反常的物理矛盾：一个瘦弱住户推着「空纸箱」进只有几人的电梯，怎么可能触发「超重警报」？",
                    "那根本不是空纸箱！7 楼住户借扔大纸箱作掩护，把整层偷来的沉重快递（乃至同伙）统统塞进大箱推走销赃！",
                ),
                quiz = listOf(
                    SoupQuizItem("为何走廊和电梯监控全程没拍到任何外人进出？", listOf("监控被黑客篡改了", "作案者就是 7 楼住户本人（并用大纸箱作掩护）", "窃贼从外墙爬进来的"), 1),
                    SoupQuizItem("那个所谓的「超大号空纸箱」为什么会触发电梯超重警报？", listOf("电梯传感器坏了", "箱子里根本不是空的，塞满了偷来的沉重快递与赃物", "纸箱淋雨吸水变重"), 1),
                    SoupQuizItem("7 楼住户每天拎大纸箱下楼的真实目的是什么？", listOf("勤俭节约去卖废品", "假装扔空纸箱，在监控眼皮底下把偷来的快递运往地下车库销赃", "帮邻居代扔垃圾"), 1),
                ),
                truth = "公寓失窃案的真凶正是 7 楼住户。他趁深夜走消防梯避开部分探头，把同楼层门口的快递全塞进提前网购的超大号厚纸箱里，次日再推着封好的大纸箱大摇大摆进电梯假装「下楼扔空箱」运往地下车库。没想到这晚电梯里原本只有五个人，他推着沉甸甸的「空纸箱」一进来就瞬间触发了超重警报，机敏的老保安盯着回放一眼识破了物理破绽。",
            ),
        )
    }
}
