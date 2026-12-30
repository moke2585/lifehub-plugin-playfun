package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 秘密代号 · 双人版（Codenames Duet 风格合作词联推理）核心引擎。
 *
 * 规则：
 * - 5×5 共 25 张中文特工词卡。双方拥有**不同的非对称密钥图**（A 知道 9 个己方可见的特工词，B 知道 9 个己方可见的特工词，其中 3 个重叠，合计 15 个目标特工词；另有黑桃杀手词）。
 * - 每回合由「出题方」给出【1 个联想词 + 目标数量】线索，「猜词方」依次点击词卡：
 *   - 猜中己方密钥中的绿色特工：成功揭晓（+1/15），可继续猜或点击「结束本轮」换边；
 *   - 猜中灰白路人：消耗 1 枚回合令牌并立即换边；
 *   - 误触黑桃杀手：任务立即失败！
 * - 9 轮内合作找出全部 15 名特工即双人通关！
 * - 支持：
 *   - `LAN_2P`（双人热点）：两台手机各看各的密钥图，真非对称零泄露；
 *   - `LOCAL_2P`（同屏双人）：通过前端「交接遮屏」轮流查看各自密钥与猜词；
 *   - `SINGLE`（单人挑战）：由智能主题出题官 AI 给联想词，你负责猜词通关！
 */
class CodenamesEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    data class WordEntry(val word: String, val theme: String)

    @Serializable
    data class Board(
        /** 25 个词库下标 */
        val wordIndices: List<Int> = emptyList(),
        /** A(0) 的密钥（25 字符：'G' 特工 / 'N' 路人 / 'X' 杀手） */
        val key0: String = "",
        /** B(1) 的密钥（25 字符：'G' 特工 / 'N' 路人 / 'X' 杀手） */
        val key1: String = "",
        /** 25 字符翻开状态：'.' 未翻 / 'G' 特工 / 'N' 路人 / 'X' 杀手 */
        val revealed: String = EMPTY_25,
        /** 当前出题方：0 或 1（单人模式固定 1 为 AI 出题官，0 为玩家猜词） */
        val clueGiver: Int = 0,
        /** 阶段："CLUE" 等待出题 / "GUESS" 等待猜词 */
        val phase: String = PHASE_CLUE,
        val clueWord: String = "",
        val clueCount: Int = 0,
        val guessesThisTurn: Int = 0,
        val roundsLeft: Int = MAX_ROUNDS,
        /** -1 进行中 / 0 合作胜利 / 1 失败 */
        val outcome: Int = -1,
        val revision: Int = 0,
        val lastToken: String = "",
        val lastEvent: String = "请出题方查看己方密钥并发送线索",
    )

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = BOARD_SIZE

    override fun boardLabel(boardSize: Int): String = "${BOARD_SIZE}×${BOARD_SIZE}"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val rng = Random(seed)
        val indices = WORD_BANK.indices.shuffled(rng).take(25)

        // 生成密钥：双人保持标准 Duet 非对称密钥（15 绿 + 3 杀手）；
        // 单人模式因为 AI 仅按主题词出题，需确保 3 张黑桃杀手不与 15 名目标特工落在同一主题，避免无解赌命局
        val k0 = CharArray(25) { 'N' }
        val k1 = CharArray(25) { 'N' }
        if (mode == GameMode.SINGLE) {
            val byTheme = (0 until 25).groupBy { WORD_BANK[indices[it]].theme }
                .values
                .map { it.shuffled(rng) }
                .shuffled(rng)
            // 先从若干较小主题里挑出 3 张黑桃杀手，再将其余非杀手主题的词用于分配 15 名特工
            val killerSlots = ArrayList<Int>(3)
            val killerThemes = HashSet<String>()
            for (group in byTheme.sortedBy { it.size }) {
                if (killerSlots.size >= 3) break
                val theme = WORD_BANK[indices[group.first()]].theme
                killerThemes.add(theme)
                for (slot in group) {
                    if (killerSlots.size < 3) killerSlots.add(slot)
                }
            }
            val safePool = (0 until 25)
                .filter { it !in killerSlots && WORD_BANK[indices[it]].theme !in killerThemes }
                .shuffled(rng)
            val fallbackPool = (0 until 25)
                .filter { it !in killerSlots && it !in safePool }
                .shuffled(rng)
            val agentSlots = (safePool + fallbackPool).take(15)
            for (slot in agentSlots) {
                k1[slot] = 'G'
            }
            for (slot in killerSlots) {
                k1[slot] = 'X'
            }
        } else {
            val slots = (0 until 25).shuffled(rng)
            // 0..2: 双方共有特工 (3)
            for (i in 0..2) { k0[slots[i]] = 'G'; k1[slots[i]] = 'G' }
            // 3..8: 仅 A 密钥的特工 (6)
            for (i in 3..8) { k0[slots[i]] = 'G' }
            // 9..14: 仅 B 密钥的特工 (6)
            for (i in 9..14) { k1[slots[i]] = 'G' }
            // 15: 双方共有杀手
            k0[slots[15]] = 'X'; k1[slots[15]] = 'X'
            // 16..17: A 视角杀手，18..19: B 视角杀手
            k0[slots[16]] = 'X'; k0[slots[17]] = 'X'
            k1[slots[18]] = 'X'; k1[slots[19]] = 'X'
        }

        var board = Board(
            wordIndices = indices,
            key0 = String(k0),
            key1 = String(k1),
            clueGiver = if (mode == GameMode.SINGLE) 1 else 0,
            phase = PHASE_CLUE,
        )
        if (mode == GameMode.SINGLE) {
            board = generateAiClue(board)
        }
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = BOARD_SIZE,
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
        if (action != PLAYFUN_ACTION_TAP) return GameStepResult(state, changed = false)
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        if (board.outcome >= 0) return GameStepResult(state, changed = false)

        val kind = params["kind"].orEmpty()
        val token = when (kind) {
            "clue" -> {
                if (board.phase != PHASE_CLUE) return GameStepResult(state, changed = false)
                if (state.mode == GameMode.LAN_2P && board.clueGiver != state.localSide) {
                    return GameStepResult(state, changed = false, message = "等待搭档给出线索")
                }
                val rawWord = params["word"].orEmpty().trim().replace("|", "").replace(":", "").take(10)
                if (rawWord.isBlank()) return GameStepResult(state, changed = false, message = "请输入 1 个联想词")
                val count = params["count"]?.toIntOrNull()?.coerceIn(1, 5) ?: 1
                "clue:$rawWord:$count"
            }
            "guess" -> {
                if (board.phase != PHASE_GUESS) return GameStepResult(state, changed = false)
                val guesser = 1 - board.clueGiver
                if (state.mode == GameMode.LAN_2P && guesser != state.localSide) {
                    return GameStepResult(state, changed = false, message = "等待搭档猜词")
                }
                val idx = params["idx"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
                "guess:$idx"
            }
            "end_turn" -> {
                if (board.phase != PHASE_GUESS) return GameStepResult(state, changed = false)
                val guesser = 1 - board.clueGiver
                if (state.mode == GameMode.LAN_2P && guesser != state.localSide) {
                    return GameStepResult(state, changed = false, message = "当前由搭档行动")
                }
                "pass"
            }
            else -> return GameStepResult(state, changed = false)
        }

        var next = applyToken(board, token) ?: return GameStepResult(state, changed = false)
        if (state.mode == GameMode.SINGLE && next.outcome < 0 && next.phase == PHASE_CLUE) {
            next = generateAiClue(next.copy(clueGiver = 1))
        }

        val finished = next.outcome >= 0
        val result = when (next.outcome) {
            0 -> HistoryResult.WIN
            1 -> HistoryResult.LOSE
            else -> null
        }
        val found = countFoundAgents(next)
        return GameStepResult(
            state = state.copy(
                finished = finished,
                result = result,
                score = found,
                steps = state.steps + 1,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(next),
            ),
            changed = true,
            message = when (next.outcome) {
                0 -> "全部 15 名特工成功接头，双人通关！"
                1 -> next.lastEvent
                else -> null
            },
        )
    }

    override fun lastMoveToken(state: GameStateEnvelope): String? =
        decodeBoard(state).lastToken.takeIf { it.isNotBlank() }

    override fun applyRemoteMove(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        val next = applyToken(board, token) ?: return GameStepResult(state, changed = false)
        val finished = next.outcome >= 0
        val result = when (next.outcome) {
            0 -> HistoryResult.WIN
            1 -> HistoryResult.LOSE
            else -> null
        }
        return GameStepResult(
            state = state.copy(
                finished = finished,
                result = result,
                score = countFoundAgents(next),
                steps = state.steps + 1,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(next),
            ),
            changed = true,
        )
    }

    fun applyToken(board: Board, token: String): Board? {
        if (board.outcome >= 0) return null

        if (token.startsWith("clue:")) {
            if (board.phase != PHASE_CLUE) return null
            val rest = token.removePrefix("clue:")
            val sep = rest.lastIndexOf(':')
            if (sep <= 0) return null
            val word = rest.substring(0, sep).trim()
            val count = rest.substring(sep + 1).toIntOrNull()?.coerceIn(1, 5) ?: return null
            if (word.isBlank()) return null
            val giverName = if (board.clueGiver == 0) "特工 A" else "特工 B"
            return board.copy(
                phase = PHASE_GUESS,
                clueWord = word,
                clueCount = count,
                guessesThisTurn = 0,
                revision = board.revision + 1,
                lastToken = token,
                lastEvent = "$giverName 给出线索：【$word · $count】",
            )
        }

        if (token == "pass") {
            if (board.phase != PHASE_GUESS) return null
            val rem = board.roundsLeft - 1
            val lost = rem <= 0
            return board.copy(
                clueGiver = 1 - board.clueGiver,
                phase = PHASE_CLUE,
                clueWord = "",
                clueCount = 0,
                guessesThisTurn = 0,
                roundsLeft = rem,
                outcome = if (lost) 1 else -1,
                revision = board.revision + 1,
                lastToken = token,
                lastEvent = if (lost) "回合令牌耗尽，任务超时失败" else "主动结束本轮，交换出题方",
            )
        }

        if (token.startsWith("guess:")) {
            if (board.phase != PHASE_GUESS) return null
            val idx = token.removePrefix("guess:").toIntOrNull() ?: return null
            if (idx !in 0 until 25) return null
            val curRev = board.revealed[idx]
            // 已被永久翻开（特工/杀手/双边路人），或已被当前出题方判定过为路人，则不可再猜
            val blockedForCurrentGiver = curRev == 'G' || curRev == 'X' || curRev == 'N' ||
                (board.clueGiver == 0 && curRev == 'a') ||
                (board.clueGiver == 1 && curRev == 'b')
            if (blockedForCurrentGiver) return null

            val giverKey = if (board.clueGiver == 0) board.key0 else board.key1
            val cellType = giverKey[idx]
            val wordText = WORD_BANK[board.wordIndices[idx]].word
            val revChars = board.revealed.toCharArray()
            if (cellType == 'G' || cellType == 'X') {
                revChars[idx] = cellType
            } else {
                // 仅标记当前出题方视角为路人（'a'=A 视角路人，'b'=B 视角路人）；双边均判路人则升级为 'N'
                revChars[idx] = when {
                    board.clueGiver == 0 && curRev == 'b' -> 'N'
                    board.clueGiver == 1 && curRev == 'a' -> 'N'
                    board.clueGiver == 0 -> 'a'
                    else -> 'b'
                }
            }
            val nextRev = String(revChars)

            return when (cellType) {
                'X' -> board.copy(
                    revealed = nextRev,
                    outcome = 1,
                    revision = board.revision + 1,
                    lastToken = token,
                    lastEvent = "误触黑桃杀手【$wordText】，行动暴露！",
                )
                'G' -> {
                    val found = nextRev.count { it == 'G' }
                    val target = totalTargetAgents(board)
                    val won = found >= target
                    val guesses = board.guessesThisTurn + 1
                    board.copy(
                        revealed = nextRev,
                        guessesThisTurn = guesses,
                        outcome = if (won) 0 else -1,
                        revision = board.revision + 1,
                        lastToken = token,
                        lastEvent = if (won) "接头成功！全部 $target 名特工归位！" else "命中特工【$wordText】！（$found/$target）可继续猜或结束本轮",
                    )
                }
                else -> {
                    val rem = board.roundsLeft - 1
                    val lost = rem <= 0
                    val hintNote = if (revChars[idx] == 'a' || revChars[idx] == 'b') "（另一方视角仍可能为特工）" else ""
                    board.copy(
                        revealed = nextRev,
                        clueGiver = 1 - board.clueGiver,
                        phase = PHASE_CLUE,
                        clueWord = "",
                        clueCount = 0,
                        guessesThisTurn = 0,
                        roundsLeft = rem,
                        outcome = if (lost) 1 else -1,
                        revision = board.revision + 1,
                        lastToken = token,
                        lastEvent = if (lost) "【$wordText】是路人，回合耗尽任务失败" else "【$wordText】是路人$hintNote，消耗 1 轮并换边",
                    )
                }
            }
        }
        return null
    }

    /** 单人模式 AI 出题官：严格排雷（优先无杀手、少路人干扰的主题），避免坑杀玩家。 */
    private fun generateAiClue(board: Board): Board {
        // 单人模式里合并双方未揭晓的特工，让玩家在 9 轮内找到所有 15 名特工
        val mergedKey1 = CharArray(25) { i ->
            when {
                board.key1[i] == 'G' || board.key0[i] == 'G' -> 'G'
                board.key1[i] == 'X' -> 'X'
                else -> 'N'
            }
        }
        val hiddenTargets = (0 until 25).filter { i ->
            board.revealed[i] != 'G' && mergedKey1[i] == 'G'
        }
        if (hiddenTargets.isEmpty()) return board.copy(key1 = String(mergedKey1), outcome = 0)

        val unrevealedAll = (0 until 25).filter { i ->
            board.revealed[i] == '.' || board.revealed[i] == 'a'
        }
        val byTheme = hiddenTargets.groupBy { WORD_BANK[board.wordIndices[it]].theme }

        // 严格排雷评分：避开含未翻黑桃杀手的主题，优先高纯度、低路人干扰的主题
        val bestEntry = byTheme.entries.maxByOrNull { (theme, agents) ->
            val sameThemeUnrevealed = unrevealedAll.filter { WORD_BANK[board.wordIndices[it]].theme == theme }
            val killers = sameThemeUnrevealed.count { mergedKey1[it] == 'X' }
            val bystanders = sameThemeUnrevealed.count { mergedKey1[it] == 'N' }
            val safeBonus = if (killers == 0) 10_000 else -killers * 5_000
            val pureBonus = if (killers == 0 && bystanders == 0) 600 else 0
            safeBonus + pureBonus + agents.size * 120 - bystanders * 65
        }!!
        val themeWord = bestEntry.key
        val count = bestEntry.value.size.coerceAtMost(4)
        return board.copy(
            key1 = String(mergedKey1),
            clueGiver = 1,
            phase = PHASE_GUESS,
            clueWord = themeWord,
            clueCount = count,
            guessesThisTurn = 0,
            revision = board.revision + 1,
            lastEvent = "AI 指挥官发来加密线索：【$themeWord · $count】",
        )
    }

    fun countFoundAgents(board: Board): Int = board.revealed.count { it == 'G' }

    fun totalTargetAgents(board: Board): Int =
        (0 until 25).count { i -> board.key0.getOrNull(i) == 'G' || board.key1.getOrNull(i) == 'G' }

    override fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData {
        val board = decodeBoard(state)
        return PluginMotionBoardData(
            rows = BOARD_SIZE,
            cols = BOARD_SIZE,
            revision = board.revision,
            locked = state.finished,
            subtitle = board.lastEvent,
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        val found = countFoundAgents(board)
        val total = totalTargetAgents(board)
        val status = when (board.outcome) {
            0 -> "任务成功"
            1 -> "任务失败"
            else -> if (board.phase == PHASE_CLUE) "出题中" else "猜词中"
        }
        val tone = when (board.outcome) {
            0 -> PluginDataTone.POSITIVE
            1 -> PluginDataTone.NEGATIVE
            else -> PluginDataTone.NEUTRAL
        }
        return listOf(
            PluginMetric(label = "进度", value = "$found/$total · $status", tone = tone),
            PluginMetric(label = "余轮", value = "${board.roundsLeft} 轮"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        val found = countFoundAgents(board)
        val total = totalTargetAgents(board)
        // LAN 模式下只发送本机密钥，绝不泄露搭档密钥！
        // 同屏双人模式下当前出题方是谁，就发送谁的密钥（前端配合「遮屏交接」使用）。
        val visibleKey = when (mode) {
            GameMode.LAN_2P -> if (state.localSide == 0) board.key0 else board.key1
            GameMode.LOCAL_2P -> if (board.clueGiver == 0) board.key0 else board.key1
            GameMode.SINGLE -> if (state.finished) board.key1 else EMPTY_25
        }
        return mapOf(
            "cn_meta" to "${board.clueGiver},${state.localSide},${mode.name},${board.phase}," +
                "${board.roundsLeft},$found,$total,${board.outcome},${board.revision}",
            "cn_words" to board.wordIndices.joinToString(","),
            "cn_rev" to board.revealed,
            "cn_key" to visibleKey,
            "cn_clue" to "${board.clueWord}|${board.clueCount}|${board.guessesThisTurn}",
            "cn_event" to board.lastEvent,
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val found = countFoundAgents(board)
        val total = totalTargetAgents(board)
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: HistoryResult.FINISHED,
            score = found,
            maxTile = total,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = "接头 $found/$total 特工 · 剩余 ${board.roundsLeft} 轮",
            boardSize = BOARD_SIZE,
            statsKey = STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> =
        boardStatsFor(records, definition.id, STATS_KEY)

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    companion object {
        const val BOARD_SIZE = 5
        const val MAX_ROUNDS = 9
        const val PHASE_CLUE = "CLUE"
        const val PHASE_GUESS = "GUESS"
        const val STATS_KEY = "codenames_5x5"
        val EMPTY_25: String = ".".repeat(25)

        // 100 个精选中文词卡（按 10 大主题分组，前端同序复用）
        val WORD_BANK: List<WordEntry> = listOf(
            // 海洋与航海
            WordEntry("灯塔", "海洋"), WordEntry("珊瑚", "海洋"), WordEntry("潜艇", "海洋"), WordEntry("鲸鱼", "海洋"), WordEntry("船锚", "海洋"),
            WordEntry("海盗", "海洋"), WordEntry("珍珠", "海洋"), WordEntry("潮汐", "海洋"), WordEntry("冰山", "海洋"), WordEntry("罗盘", "海洋"),
            // 宇宙与天文
            WordEntry("流星", "宇宙"), WordEntry("黑洞", "宇宙"), WordEntry("飞船", "宇宙"), WordEntry("月球", "宇宙"), WordEntry("望远镜", "宇宙"),
            WordEntry("星座", "宇宙"), WordEntry("彗星", "宇宙"), WordEntry("宇航员", "宇宙"), WordEntry("极光", "宇宙"), WordEntry("日食", "宇宙"),
            // 美食与厨房
            WordEntry("抹茶", "美食"), WordEntry("火锅", "美食"), WordEntry("牛角包", "美食"), WordEntry("咖啡", "美食"), WordEntry("蜂蜜", "美食"),
            WordEntry("寿司", "美食"), WordEntry("辣椒", "美食"), WordEntry("奶酪", "美食"), WordEntry("烤鸭", "美食"), WordEntry("冰淇淋", "美食"),
            // 音乐与艺术
            WordEntry("钢琴", "艺术"), WordEntry("油画", "艺术"), WordEntry("小提琴", "艺术"), WordEntry("歌剧", "艺术"), WordEntry("雕塑", "艺术"),
            WordEntry("芭蕾", "艺术"), WordEntry("黑胶", "艺术"), WordEntry("交响乐", "艺术"), WordEntry("水墨", "艺术"), WordEntry("电影", "艺术"),
            // 自然与森林
            WordEntry("枫叶", "自然"), WordEntry("瀑布", "自然"), WordEntry("萤火虫", "自然"), WordEntry("竹林", "自然"), WordEntry("火山", "自然"),
            WordEntry("沙漠", "自然"), WordEntry("雪松", "自然"), WordEntry("彩虹", "自然"), WordEntry("溪流", "自然"), WordEntry("蘑菇", "自然"),
            // 谍战与侦探
            WordEntry("密码", "谍战"), WordEntry("指纹", "谍战"), WordEntry("档案", "谍战"), WordEntry("电报", "谍战"), WordEntry("面具", "谍战"),
            WordEntry("放大镜", "谍战"), WordEntry("密室", "谍战"), WordEntry("脚印", "谍战"), WordEntry("邮票", "谍战"), WordEntry("钥匙", "谍战"),
            // 古代与神话
            WordEntry("长城", "古风"), WordEntry("青铜", "古风"), WordEntry("凤凰", "古风"), WordEntry("玉佩", "古风"), WordEntry("折扇", "古风"),
            WordEntry("兵马俑", "古风"), WordEntry("灯笼", "古风"), WordEntry("宝剑", "古风"), WordEntry("古琴", "古风"), WordEntry("丝绸", "古风"),
            // 城市与交通
            WordEntry("地铁", "城市"), WordEntry("摩天轮", "城市"), WordEntry("书店", "城市"), WordEntry("桥梁", "城市"), WordEntry("钟楼", "城市"),
            WordEntry("火车", "城市"), WordEntry("机场", "城市"), WordEntry("红绿灯", "城市"), WordEntry("邮筒", "城市"), WordEntry("广场", "城市"),
            // 动物世界
            WordEntry("熊猫", "动物"), WordEntry("狐狸", "动物"), WordEntry("猫头鹰", "动物"), WordEntry("企鹅", "动物"), WordEntry("变色龙", "动物"),
            WordEntry("火烈鸟", "动物"), WordEntry("猎豹", "动物"), WordEntry("蜜蜂", "动物"), WordEntry("海豚", "动物"), WordEntry("孔雀", "动物"),
            // 科技与日常
            WordEntry("耳机", "科技"), WordEntry("芯片", "科技"), WordEntry("机器人", "科技"), WordEntry("无人机", "科技"), WordEntry("相机", "科技"),
            WordEntry("沙漏", "科技"), WordEntry("磁铁", "科技"), WordEntry("齿轮", "科技"), WordEntry("电池", "科技"), WordEntry("卫星", "科技"),
        )
    }
}
