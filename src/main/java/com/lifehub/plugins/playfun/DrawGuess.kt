package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlin.random.Random

/**
 * 《你画我猜》（Draw & Guess）核心引擎。
 *
 * 三种模式：
 * - [GameMode.SINGLE]：灵魂画师挑战——画板内置 32 幅逐笔矢量手绘，AI 一笔一画实时作画，玩家趁早抢答（选词/打字双模式）冲刺高分，也可切自由涂鸦。
 * - [GameMode.LOCAL_2P]：同屏双人画猜派对——120 词精选中文词库，防偷瞄选词抽屉 + 按住偷看密封条 + 口头秒判/打字猜词 + 6 轮轮流作画。
 * - [GameMode.LAN_2P]：双人热点非对称联机——真正两台设备实时画猜！画手端选词作画、每落一笔实时同步；猜词手端严格脱敏（绝不下发答案词），实时观看每一笔并打字猜词，6 轮换手比总分！
 */
class DrawGuessEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    data class WordItem(
        val word: String,
        val category: String,
        val hint: String,
        val difficulty: Int = 1,
        val aliases: List<String> = emptyList(),
    )

    @Serializable
    data class GuessEntry(
        val side: Int,
        val text: String,
        val hit: Boolean = false,
    )

    @Serializable
    data class Board(
        val playMode: String = MODE_LOCAL_2P,
        val totalRounds: Int = DEFAULT_ROUNDS,
        val roundIndex: Int = 0,
        /** 当前画手执方：0 房主 / 1 搭档 */
        val painterSide: Int = 0,
        /** pick / draw / reveal / done */
        val phase: String = PHASE_PICK,
        /** 本轮 3 个候选词在 WORDS 中的下标 */
        val candidateIndices: List<Int> = emptyList(),
        /** 选中的词下标（-1 表示未选） */
        val wordIndex: Int = -1,
        /** 已使用过的所有词下标，避免重复抽词 */
        val usedIndices: List<Int> = emptyList(),
        /** 当前画布笔迹（紧凑字符串，上限 48 笔） */
        val strokes: List<String> = emptyList(),
        /** 猜词记录（上限 12 条） */
        val guesses: List<GuessEntry> = emptyList(),
        val hintRevealed: Boolean = false,
        val scores: List<Int> = listOf(0, 0),
        /** 本轮结果：0 未结束 / 1 猜对 / 2 跳过或超时 */
        val roundOutcome: Int = 0,
        val roundAward: Int = 0,
        val revision: Int = 0,
        val lastToken: String = "",
        val lastEvent: String = "画手请先从 3 个候选词中挑选一题开画",
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = DEFAULT_ROUNDS

    override fun boardLabel(boardSize: Int): String = "${WORDS.size} 词画猜 · $DEFAULT_ROUNDS 轮"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.LOCAL_2P)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val playMode = when (mode) {
            GameMode.SINGLE -> MODE_SINGLE
            GameMode.LOCAL_2P -> MODE_LOCAL_2P
            GameMode.LAN_2P -> MODE_LAN_2P
        }
        val candidates = pickCandidates(seed, roundIndex = 0, used = emptyList())
        val welcome = when (mode) {
            GameMode.SINGLE -> "灵魂画师开画！趁 AI 还没画完抢先猜出答案"
            GameMode.LOCAL_2P -> "同屏画猜派对：画手点选候选词开画，猜词手猜对立刻结算"
            GameMode.LAN_2P -> if (localSide == 0) {
                "第 1 轮你是画手，先从 3 个候选词中挑 1 个开画"
            } else {
                "第 1 轮你是猜词手，等待对手选词落笔…"
            }
        }
        val board = Board(
            playMode = playMode,
            totalRounds = DEFAULT_ROUNDS,
            roundIndex = 0,
            painterSide = 0,
            phase = PHASE_PICK,
            candidateIndices = candidates,
            lastEvent = welcome,
        )
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = DEFAULT_ROUNDS,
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
        val isLan = state.mode == GameMode.LAN_2P
        val actorSide = if (isLan) {
            if (isRemote) 1 - state.localSide else state.localSide
        } else {
            board.painterSide
        }

        return when {
            token.startsWith("pick:") -> {
                if (board.phase != PHASE_PICK) return GameStepResult(state, changed = false)
                if (isLan && actorSide != board.painterSide) {
                    return GameStepResult(state, changed = false, message = "等待当前画手选词")
                }
                val slot = token.removePrefix("pick:").toIntOrNull() ?: return GameStepResult(state, changed = false)
                if (slot !in board.candidateIndices.indices) return GameStepResult(state, changed = false)
                val chosenIdx = board.candidateIndices[slot]
                val word = wordAt(chosenIdx)
                val nextBoard = board.copy(
                    phase = PHASE_DRAW,
                    wordIndex = chosenIdx,
                    usedIndices = (board.usedIndices + chosenIdx).distinct(),
                    strokes = emptyList(),
                    guesses = emptyList(),
                    hintRevealed = false,
                    roundOutcome = 0,
                    roundAward = 0,
                    revision = board.revision + 1,
                    lastToken = token,
                    lastEvent = "已选题（${word.category} · ${word.word.length} 个字），开画！",
                )
                stepOf(state, nextBoard, nowMillis)
            }

            token.startsWith("stroke:") -> {
                if (board.phase != PHASE_DRAW) return GameStepResult(state, changed = false)
                if (isLan && actorSide != board.painterSide) {
                    return GameStepResult(state, changed = false, message = "仅画手可以在画布作画")
                }
                val payload = token.removePrefix("stroke:").trim().take(MAX_STROKE_CHARS)
                if (payload.isBlank()) return GameStepResult(state, changed = false)
                val nextStrokes = (board.strokes + payload).takeLast(MAX_STROKES)
                val nextBoard = board.copy(
                    strokes = nextStrokes,
                    revision = board.revision + 1,
                    lastToken = "stroke:$payload",
                    lastEvent = "画手落笔（共 ${nextStrokes.size} 笔）",
                )
                stepOf(state, nextBoard, nowMillis)
            }

            token == "undo" -> {
                if (board.phase != PHASE_DRAW || board.strokes.isEmpty()) {
                    return GameStepResult(state, changed = false)
                }
                if (isLan && actorSide != board.painterSide) {
                    return GameStepResult(state, changed = false)
                }
                val nextBoard = board.copy(
                    strokes = board.strokes.dropLast(1),
                    revision = board.revision + 1,
                    lastToken = token,
                    lastEvent = "画手撤销了上一笔",
                )
                stepOf(state, nextBoard, nowMillis)
            }

            token == "clear" -> {
                if (board.phase != PHASE_DRAW) return GameStepResult(state, changed = false)
                if (isLan && actorSide != board.painterSide) {
                    return GameStepResult(state, changed = false)
                }
                val nextBoard = board.copy(
                    strokes = emptyList(),
                    revision = board.revision + 1,
                    lastToken = token,
                    lastEvent = "画手清空了画布",
                )
                stepOf(state, nextBoard, nowMillis)
            }

            token == "hint" -> {
                if (board.phase != PHASE_DRAW || board.hintRevealed) {
                    return GameStepResult(state, changed = false)
                }
                val word = wordAt(board.wordIndex)
                val nextBoard = board.copy(
                    hintRevealed = true,
                    revision = board.revision + 1,
                    lastToken = token,
                    lastEvent = "已揭示提示：${word.hint}",
                )
                stepOf(state, nextBoard, nowMillis)
            }

            token.startsWith("guess:") -> {
                if (board.phase != PHASE_DRAW) return GameStepResult(state, changed = false)
                if (isLan && actorSide == board.painterSide) {
                    return GameStepResult(state, changed = false, message = "画手不能替自己猜词")
                }
                val raw = token.removePrefix("guess:").trim().take(24)
                if (raw.isBlank()) return GameStepResult(state, changed = false)
                val word = wordAt(board.wordIndex)
                val hit = isWordMatch(raw, word)
                val guesserSide = 1 - board.painterSide
                val nextGuesses = (board.guesses + GuessEntry(side = guesserSide, text = raw, hit = hit))
                    .takeLast(MAX_GUESS_LOG)
                if (hit) {
                    val base = when (word.difficulty) {
                        3 -> 20
                        2 -> 15
                        else -> 12
                    }
                    val award = if (board.hintRevealed) (base - 3).coerceAtLeast(8) else base
                    val painterBonus = (award * 2) / 3
                    val nextScores = board.scores.toMutableList()
                    nextScores[guesserSide] = nextScores[guesserSide] + award
                    nextScores[board.painterSide] = nextScores[board.painterSide] + painterBonus
                    val nextBoard = board.copy(
                        phase = PHASE_REVEAL,
                        guesses = nextGuesses,
                        scores = nextScores,
                        roundOutcome = 1,
                        roundAward = award,
                        revision = board.revision + 1,
                        lastToken = "guess:$raw",
                        lastEvent = "猜中了！答案正是「${word.word}」(+${award} / +${painterBonus})",
                    )
                    stepOf(state, nextBoard, nowMillis)
                } else {
                    val nextBoard = board.copy(
                        guesses = nextGuesses,
                        revision = board.revision + 1,
                        lastToken = "guess:$raw",
                        lastEvent = "猜词「$raw」不对，再看看画布！",
                    )
                    stepOf(state, nextBoard, nowMillis)
                }
            }

            token == "skip" || token == "timeout" -> {
                if (board.phase != PHASE_DRAW) return GameStepResult(state, changed = false)
                val word = wordAt(board.wordIndex)
                val nextBoard = board.copy(
                    phase = PHASE_REVEAL,
                    roundOutcome = 2,
                    roundAward = 0,
                    revision = board.revision + 1,
                    lastToken = token,
                    lastEvent = "本轮结束，揭晓谜底：「${word.word}」",
                )
                stepOf(state, nextBoard, nowMillis)
            }

            token == "next" -> {
                if (board.phase != PHASE_REVEAL) return GameStepResult(state, changed = false)
                val nextRound = board.roundIndex + 1
                if (nextRound >= board.totalRounds) {
                    val localScore = board.scores.getOrElse(state.localSide) { 0 }
                    val otherScore = board.scores.getOrElse(1 - state.localSide) { 0 }
                    val result = when {
                        localScore > otherScore -> HistoryResult.WIN
                        localScore < otherScore -> HistoryResult.LOSE
                        else -> HistoryResult.FINISHED
                    }
                    val nextBoard = board.copy(
                        phase = PHASE_DONE,
                        revision = board.revision + 1,
                        lastToken = token,
                        lastEvent = "全部 ${board.totalRounds} 轮画猜完成！总分 ${board.scores[0]} : ${board.scores[1]}",
                    )
                    val elapsed = accumulateElapsedMs(state, nowMillis)
                    val finishedState = state.copy(
                        steps = state.steps + 1,
                        score = localScore,
                        maxTile = otherScore,
                        finished = true,
                        result = result,
                        elapsedMs = elapsed,
                        lastActiveAt = nowMillis,
                        boardJson = playFunJson.encodeToString(nextBoard),
                    )
                    GameStepResult(finishedState, changed = true, message = nextBoard.lastEvent)
                } else {
                    val nextPainter = nextRound % 2
                    val candidates = pickCandidates(state.seed, nextRound, board.usedIndices)
                    val nextBoard = board.copy(
                        roundIndex = nextRound,
                        painterSide = nextPainter,
                        phase = PHASE_PICK,
                        candidateIndices = candidates,
                        wordIndex = -1,
                        strokes = emptyList(),
                        guesses = emptyList(),
                        hintRevealed = false,
                        roundOutcome = 0,
                        roundAward = 0,
                        revision = board.revision + 1,
                        lastToken = token,
                        lastEvent = "第 ${nextRound + 1} 轮换手！请新画手选词开画",
                    )
                    stepOf(state, nextBoard, nowMillis)
                }
            }

            else -> GameStepResult(state, changed = false)
        }
    }

    private fun stepOf(
        state: GameStateEnvelope,
        nextBoard: Board,
        nowMillis: Long,
    ): GameStepResult {
        val elapsed = accumulateElapsedMs(state, nowMillis)
        val localScore = nextBoard.scores.getOrElse(state.localSide) { 0 }
        val nextState = state.copy(
            steps = state.steps + 1,
            score = localScore,
            elapsedMs = elapsed,
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(nextBoard),
        )
        return GameStepResult(nextState, changed = true)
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
        val modeText = when (state.mode) {
            GameMode.SINGLE -> "AI 作画猜词"
            GameMode.LOCAL_2P -> "同屏画猜"
            GameMode.LAN_2P -> "热点联机"
        }
        return listOf(
            PluginMetric(label = "模式", value = modeText),
            PluginMetric(label = "轮次", value = "${(board.roundIndex + 1).coerceAtMost(board.totalRounds)} / ${board.totalRounds}"),
            PluginMetric(label = "比分", value = "${board.scores.getOrElse(0) { 0 }} : ${board.scores.getOrElse(1) { 0 }}"),
        )
    }

    /**
     * 下发给 WebStage 的状态字段（单字段严格 < 460 字符）：
     * 安全边界：LAN_2P 下未揭晓（pick / draw）时，猜词手（localSide != painterSide）绝不收到答案词与候选词！
     */
    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        val isLan = mode == GameMode.LAN_2P
        val isPainter = !isLan || state.localSide == board.painterSide
        val revealed = board.phase == PHASE_REVEAL || board.phase == PHASE_DONE || state.finished
        val canSeeWord = isPainter || revealed

        val word = if (board.wordIndex in WORDS.indices) WORDS[board.wordIndex] else null
        val meta = listOf(
            mode.name,
            state.localSide,
            board.painterSide,
            board.roundIndex,
            board.totalRounds,
            board.phase,
            if (board.hintRevealed) 1 else 0,
            board.scores.getOrElse(0) { 0 },
            board.scores.getOrElse(1) { 0 },
            board.roundOutcome,
            board.roundAward,
            board.revision,
            board.strokes.size,
            word?.word?.length ?: 0,
            word?.difficulty ?: 1,
        ).joinToString("|")

        val candidatesStr = if (canSeeWord && board.phase == PHASE_PICK) {
            board.candidateIndices.joinToString(";") { idx ->
                val w = wordAt(idx)
                "${w.word},${w.category},${w.difficulty}"
            }
        } else {
            ""
        }

        val out = linkedMapOf(
            "dg_mode" to board.playMode,
            "dg_meta" to meta,
            "dg_cat" to (word?.category ?: ""),
            "dg_word" to if (canSeeWord) (word?.word ?: "") else "",
            "dg_hint" to if (canSeeWord || board.hintRevealed) (word?.hint ?: "") else "",
            "dg_cands" to candidatesStr.take(440),
            "dg_event" to board.lastEvent.take(440),
        )

        // 笔迹分块（每块 3 笔，确保单字段 < 460 字符）
        val strokeChunks = board.strokes.chunked(3)
        strokeChunks.forEachIndexed { idx, chunk ->
            out["dg_s_$idx"] = chunk.joinToString("\n").take(460)
        }
        out["dg_s_chunks"] = strokeChunks.size.toString()

        // 猜词记录（单块）
        val guessText = board.guesses.takeLast(8).joinToString("\n") { g ->
            val clean = g.text.replace("|", " ").replace("\n", " ").take(24)
            "${g.side}|${if (g.hit) 1 else 0}|$clean"
        }
        out["dg_guesses"] = guessText.take(450)
        return out
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val note = when (state.mode) {
            GameMode.SINGLE -> "灵魂画师挑战 · ${state.score} 分"
            GameMode.LOCAL_2P -> "同屏画猜 · ${board.totalRounds} 轮"
            GameMode.LAN_2P -> "双人画猜 · ${board.scores[0]}:${board.scores[1]}"
        }
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: HistoryResult.FINISHED,
            score = state.score,
            maxTile = state.maxTile,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = note,
            boardSize = DEFAULT_ROUNDS,
            statsKey = STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> {
        val scoped = records.filter { it.gameId == definition.id }
        val best = scoped.maxOfOrNull { it.score } ?: 0
        val wins = scoped.count { it.result == HistoryResult.WIN }
        return listOf(
            PlayFunStat("best_score", "最高分", if (best > 0) "$best 分" else "-", PluginDataTone.POSITIVE),
            PlayFunStat(BOARD_STAT_WINS, "胜局", wins.toString()),
            PlayFunStat(BOARD_STAT_PLAYS, "总场次", scoped.size.toString()),
        )
    }

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    companion object {
        const val MODE_SINGLE = "single"
        const val MODE_LOCAL_2P = "local_2p"
        const val MODE_LAN_2P = "lan_2p"

        const val PHASE_PICK = "pick"
        const val PHASE_DRAW = "draw"
        const val PHASE_REVEAL = "reveal"
        const val PHASE_DONE = "done"

        const val DEFAULT_ROUNDS = 6
        const val MAX_STROKES = 48
        const val MAX_STROKE_CHARS = 140
        const val MAX_GUESS_LOG = 12
        const val STATS_KEY = "drawguess"

        fun wordAt(index: Int): WordItem = WORDS[index.coerceIn(0, WORDS.lastIndex)]

        fun isWordMatch(input: String, target: WordItem): Boolean {
            val norm = normalizeText(input)
            if (norm.isEmpty()) return false
            if (norm == normalizeText(target.word)) return true
            return target.aliases.any { normalizeText(it) == norm }
        }

        private fun normalizeText(s: String): String =
            s.trim().lowercase().replace(Regex("[\\s，。！？、,.!?\"'“”‘’]+"), "")

        fun pickCandidates(seed: Long, roundIndex: Int, used: List<Int>): List<Int> {
            val rng = Random(seed xor ((roundIndex + 1).toLong() * 0x5E3779B97F4A7C15L))
            val pool = WORDS.indices.filter { it !in used }.ifEmpty { WORDS.indices.toList() }.toMutableList()
            pool.shuffle(rng)
            // 尽量保证 3 个候选词来自不同难度/类别
            val chosen = mutableListOf<Int>()
            for (idx in pool) {
                if (chosen.size >= 3) break
                if (chosen.none { WORDS[it].category == WORDS[idx].category }) {
                    chosen.add(idx)
                }
            }
            for (idx in pool) {
                if (chosen.size >= 3) break
                if (idx !in chosen) chosen.add(idx)
            }
            return chosen
        }

        /** 120 个精选中文画猜词库（易画有画面感、覆盖动物/美食/生活/自然/器物/成语场景） */
        val WORDS: List<WordItem> = listOf(
            // 动物 (24)
            WordItem("猫咪", "动物", "胡须尖耳，爱吃鱼", 1, listOf("猫", "小猫")),
            WordItem("企鹅", "动物", "黑白礼服南极走", 1),
            WordItem("长颈鹿", "动物", "脖子最长吃树叶", 1),
            WordItem("大象", "动物", "长鼻子扇风大耳朵", 1),
            WordItem("乌龟", "动物", "背着壳慢慢爬", 1, listOf("龟")),
            WordItem("蝴蝶", "动物", "对称花翅膀翩翩飞", 1),
            WordItem("螃蟹", "动物", "两把大钳子横着走", 1),
            WordItem("章鱼", "动物", "大脑袋八条触手", 1, listOf("八爪鱼")),
            WordItem("鲸鱼", "动物", "头顶会喷水的海洋巨兽", 1, listOf("鲸")),
            WordItem("恐龙", "动物", "远古巨兽，霸王龙或长脖龙", 2),
            WordItem("蜗牛", "动物", "背着螺旋小屋留银痕", 1),
            WordItem("猫头鹰", "动物", "夜间瞪大眼站在树枝上", 2),
            WordItem("刺猬", "动物", "浑身尖刺缩成一团", 2),
            WordItem("蜜蜂", "动物", "黄黑条纹采花蜜", 1),
            WordItem("水母", "动物", "海中飘荡的透明伞", 2),
            WordItem("熊猫", "动物", "黑眼圈爱啃竹子", 1, listOf("大熊猫")),
            WordItem("袋鼠", "动物", "肚皮口袋装着宝宝跳", 2),
            WordItem("火烈鸟", "动物", "粉红细长腿单脚站", 2),
            WordItem("蝙蝠", "动物", "黑夜倒挂展翅飞", 2),
            WordItem("海马", "动物", "尾巴卷曲像小马的海洋生物", 2),
            WordItem("鳄鱼", "动物", "长嘴尖牙趴在水边", 2),
            WordItem("孔雀", "动物", "开屏像一把华丽羽毛扇", 2),
            WordItem("变色龙", "动物", "卷尾吐舌能随环境换颜色", 3),
            WordItem("萤火虫", "动物", "夏夜屁股会发光的小虫", 2),

            // 美食 (20)
            WordItem("西瓜", "美食", "绿皮红瓤黑籽，夏天最甜", 1),
            WordItem("汉堡", "美食", "两片面包夹肉饼生菜", 1, listOf("汉堡包")),
            WordItem("蛋糕", "美食", "奶油插蜡烛过生日", 1, listOf("生日蛋糕")),
            WordItem("冰激凌", "美食", "甜筒上顶着冰凉奶油球", 1, listOf("冰淇淋", "雪糕")),
            WordItem("面条", "美食", "热气腾腾一碗用筷子挑", 1, listOf("拉面")),
            WordItem("披萨", "美食", "切三角拉丝的意式大饼", 1),
            WordItem("煎蛋", "美食", "蛋白包着圆圆亮黄蛋黄", 1, listOf("荷包蛋")),
            WordItem("甜甜圈", "美食", "中间有个洞的糖霜圈", 1),
            WordItem("糖葫芦", "美食", "竹签串满红山楂", 2, listOf("冰糖葫芦")),
            WordItem("包子", "美食", "白胖褶皱冒热气", 1),
            WordItem("饺子", "美食", "弯弯像元宝，过年吃", 1),
            WordItem("火锅", "美食", "鸳鸯锅咕嘟冒泡涮肉", 2),
            WordItem("咖啡杯", "美食", "带把小杯冒着热气", 1, listOf("咖啡")),
            WordItem("草莓", "美食", "红心形表面布满小籽", 1),
            WordItem("菠萝", "美食", "顶着绿叶网格黄果", 2, listOf("凤梨")),
            WordItem("寿司", "美食", "海苔卷米饭配三文鱼", 2),
            WordItem("爆米花", "美食", "条纹纸桶装着蓬松零食看电影", 2),
            WordItem("珍珠奶茶", "美食", "粗吸管杯底全是黑圆球", 2, listOf("奶茶")),
            WordItem("烤串", "美食", "铁签串肉炭火滋滋冒烟", 2, listOf("烧烤")),
            WordItem("粽子", "美食", "粽叶包成的三角形端午美食", 2),

            // 器物与交通 (24)
            WordItem("雨伞", "器物", "下雨撑开的弧形伞面", 1),
            WordItem("眼镜", "器物", "两个镜片架在鼻梁上", 1),
            WordItem("自行车", "器物", "两个轮子脚蹬链条", 1, listOf("单车")),
            WordItem("火箭", "器物", "尾喷烈焰冲向太空", 1),
            WordItem("帆船", "器物", "海上鼓起三角白帆", 1),
            WordItem("热气球", "器物", "彩色大气球下吊藤篮", 1),
            WordItem("吉他", "器物", "六根弦拨动唱歌的乐器", 1),
            WordItem("皇冠", "器物", "镶嵌宝石戴在国王头上", 1, listOf("王冠")),
            WordItem("时钟", "器物", "圆盘指针滴答走", 1, listOf("钟表", "闹钟")),
            WordItem("台灯", "器物", "书桌上照亮作业的小灯", 1),
            WordItem("照相机", "器物", "举起按快门咔嚓留影", 1, listOf("相机")),
            WordItem("钥匙", "器物", "带锯齿用来开锁", 1),
            WordItem("剪刀", "器物", "交叉双刃剪纸用", 1),
            WordItem("牙刷", "器物", "早晚挤牙膏刷牙", 1),
            WordItem("潜艇", "器物", "深海航行伸出潜望镜", 2, listOf("潜水艇")),
            WordItem("指南针", "器物", "红蓝指针永远指北", 2),
            WordItem("望远镜", "器物", "双筒举眼前看远方", 2),
            WordItem("沙漏", "器物", "细沙从上往下漏计时", 2),
            WordItem("机器人", "器物", "天线方头金属身躯", 2),
            WordItem("钢琴", "器物", "黑白琴键奏乐章", 2),
            WordItem("滑板", "器物", "四小轮踩在脚下酷炫滑行", 2),
            WordItem("放大镜", "器物", "侦探手持圆镜看细节", 2),
            WordItem("灭火器", "器物", "红色钢瓶喷泡沫灭火", 2),
            WordItem("捕梦网", "器物", "圆环织网下垂羽毛", 3),

            // 自然与建筑 (20)
            WordItem("太阳", "自然", "光芒四射的火球", 1),
            WordItem("月亮", "自然", "夜空弯弯的银钩", 1),
            WordItem("彩虹", "自然", "雨后天边七色桥", 1),
            WordItem("仙人掌", "自然", "沙漠绿柱满身刺", 1),
            WordItem("蘑菇", "自然", "林间带斑点的小伞", 1),
            WordItem("雪人", "自然", "冬天堆起戴围巾胡萝卜鼻", 1),
            WordItem("房子", "自然", "尖屋顶烟囱和窗户", 1, listOf("小屋")),
            WordItem("风车", "自然", "四片大叶片迎风旋转", 1),
            WordItem("灯塔", "自然", "海边高塔旋转光束引航", 2),
            WordItem("帐篷", "自然", "露营搭起的三角形布屋", 1),
            WordItem("火山", "自然", "山顶滚滚浓烟喷岩浆", 2),
            WordItem("瀑布", "自然", "悬崖飞流直下三千尺", 2),
            WordItem("圣诞树", "自然", "挂满彩球顶着金星的松树", 1),
            WordItem("金字塔", "自然", "埃及沙漠巨大三角锥", 2),
            WordItem("长城", "自然", "山脊蜿蜒的烽火台城墙", 2),
            WordItem("流星", "自然", "划破夜空拖着尾巴许愿", 2),
            WordItem("龙卷风", "自然", "接天连地旋转的漏斗风柱", 2),
            WordItem("向日葵", "自然", "金黄花瓣大圆盘朝太阳", 1),
            WordItem("摩天轮", "自然", "游乐园巨大旋转座舱圆环", 2),
            WordItem("孤岛", "自然", "茫茫海面一小块沙滩椰树", 2, listOf("海岛")),

            // 生活与动作 (16)
            WordItem("钓鱼", "生活", "手持鱼竿坐水边等鱼上钩", 2),
            WordItem("放风筝", "生活", "扯着长线迎风奔跑", 2, listOf("风筝")),
            WordItem("游泳", "生活", "在水里划臂打水前进", 2),
            WordItem("荡秋千", "生活", "两条绳索吊木板前后飞荡", 2, listOf("秋千")),
            WordItem("打篮球", "生活", "拍球跃起投进篮筐", 2, listOf("篮球")),
            WordItem("滑雪", "生活", "踩雪板握雪杖从雪坡冲下", 2),
            WordItem("露营", "生活", "星空下篝火旁搭帐篷", 2),
            WordItem("捉迷藏", "生活", "一人蒙眼数数另一人躲树后", 3),
            WordItem("跳绳", "生活", "甩动长绳双脚起跳", 2),
            WordItem("举重", "生活", "双手高举沉重杠铃", 2),
            WordItem("冲浪", "生活", "脚踩冲浪板乘风破浪", 2),
            WordItem("看书", "生活", "捧着翻开的书页专心阅读", 1),
            WordItem("泡温泉", "生活", "头顶毛巾泡在冒热气池里", 3, listOf("温泉")),
            WordItem("理发", "生活", "围布坐椅子用剪刀修剪头发", 2),
            WordItem("写信", "生活", "执笔在信纸上落款装信封", 2),
            WordItem("荡桨划船", "生活", "坐小舟双手划动双桨", 2, listOf("划船")),

            // 成语与脑洞 (16)
            WordItem("画蛇添足", "成语", "给蜿蜒长蛇多画了几只脚", 3),
            WordItem("井底之蛙", "成语", "青蛙蹲在圆井里仰望天空", 3),
            WordItem("守株待兔", "成语", "农夫抱树桩等兔子撞上来", 3),
            WordItem("对牛弹琴", "成语", "拨动古琴面前站着一头牛", 3),
            WordItem("掩耳盗铃", "成语", "捂住耳朵伸手去偷大钟铃", 3),
            WordItem("画龙点睛", "成语", "握毛笔给腾飞巨龙点眼珠", 3),
            WordItem("杯弓蛇影", "成语", "酒杯倒映墙上弓箭像条蛇", 3),
            WordItem("刻舟求剑", "成语", "剑落水却在船舷刻记号", 3),
            WordItem("拔苗助长", "成语", "弯腰拼命把田里秧苗往上拔", 3),
            WordItem("狐假虎威", "成语", "小狐狸昂首走在大老虎前头", 3),
            WordItem("破釜沉舟", "成语", "砸碎铁锅凿沉木船决一死战", 3),
            WordItem("一箭双雕", "成语", "弯弓放箭同时射中两只大鸟", 3),
            WordItem("鸡飞狗跳", "成语", "公鸡扑棱上天小狗乱蹦", 3),
            WordItem("鱼跃龙门", "成语", "锦鲤腾空跃过瀑布牌坊", 3),
            WordItem("水落石出", "成语", "水位下降露出河底大石头", 3),
            WordItem("鹤立鸡群", "成语", "高挑仙鹤站在一群小鸡中间", 3),
        )
    }
}
