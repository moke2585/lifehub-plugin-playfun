package com.lifehub.plugins.playfun

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurtleSoupTest {

    private fun engine(): TurtleSoupEngine =
        GameCatalog.engine(GameCatalog.ID_TURTLESOUP) as TurtleSoupEngine

    @Test
    fun allTwentyStoriesHaveValidStructureAndSafeLengths() {
        val stories = TurtleSoupEngine.STORIES
        assertEquals(20, stories.size)
        stories.forEachIndexed { idx, story ->
            assertEquals(idx, story.id)
            assertTrue(story.title.isNotBlank())
            assertTrue(story.surface.length >= 25)
            assertTrue("汤底长度需低于 fieldValues 500 字符上限: ${story.title}", story.truth.length <= 450)
            assertEquals(3, story.milestones.size)
            assertEquals(3, story.hints.size)
            assertEquals(3, story.quiz.size)
            assertTrue(story.questions.size >= 10)
            assertEquals(story.questions.size, story.questions.map { it.id }.distinct().size)
            story.quiz.forEach { q ->
                assertEquals(3, q.options.size)
                assertTrue(q.correctIndex in q.options.indices)
            }
            // 确保 3 个拼图都能被问题库点亮
            val reachableMilestones = story.questions.mapNotNull { it.milestoneIndex }.toSet()
            assertEquals("汤本《${story.title}》存在无法点亮的拼图", setOf(0, 1, 2), reachableMilestones)
        }
    }

    @Test
    fun singlePlayerAskCustomHintAndSolveFlow() {
        val eng = engine()
        var state = eng.startNew(seed = 1L, nowMillis = 1000L, options = playFunOptions(GameMode.SINGLE, 10, localSide = 0))
        // 切到第 0 碗《凌晨三点的电梯》
        state = eng.handleTap(state, mapOf("itemId" to "story:0"), 1100L).state

        // 1. 单人未结案时绝对不下发汤底
        val initialFields = eng.extraFieldValues(state, GameMode.SINGLE)
        assertEquals("", initialFields["ts_truth"])

        // 2. 点选关键问题，自动点亮拼图 0
        val step1 = eng.handleTap(state, mapOf("itemId" to "ask:q2"), 1200L)
        assertTrue(step1.changed)
        state = step1.state
        assertTrue(eng.decodeBoard(state).milestones[0])

        // 3. 自由打字提问命中同义词规则（煤气泄漏 -> 关键拼图 2）
        val step2 = eng.handleTap(state, mapOf("itemId" to "custom:是不是14楼发生煤气泄漏了？"), 1300L)
        assertTrue(step2.changed)
        state = step2.state
        val boardAfterCustom = eng.decodeBoard(state)
        assertTrue(boardAfterCustom.milestones[2])
        assertEquals(TurtleSoupEngine.Verdict.KEY.name, boardAfterCustom.qaLog.last().verdict)

        // 4. 解锁一条锦囊
        val stepHint = eng.handleTap(state, mapOf("itemId" to "hint"), 1400L)
        assertTrue(stepHint.changed)
        state = stepHint.state
        assertEquals(1, eng.decodeBoard(state).unlockedHints)

        // 5. 答错一题时不直接结束，记录容错次数
        val wrongSolve = eng.handleTap(state, mapOf("itemId" to "solve:0,0,1"), 1500L)
        assertTrue(wrongSolve.changed)
        assertFalse(wrongSolve.state.finished)
        state = wrongSolve.state
        assertEquals(1, eng.decodeBoard(state).solveAttempts)

        // 6. 全部答对 -> 破汤获胜并揭晓完整汤底与评级
        val rightSolve = eng.handleTap(state, mapOf("itemId" to "solve:1,0,1"), 2500L)
        assertTrue(rightSolve.changed)
        assertTrue(rightSolve.state.finished)
        assertEquals(HistoryResult.WIN, rightSolve.state.result)
        assertTrue(rightSolve.state.score >= 60)
        val solvedFields = eng.extraFieldValues(rightSolve.state, GameMode.SINGLE)
        assertTrue(solvedFields["ts_truth"].orEmpty().contains("煤气"))
        assertTrue(solvedFields.values.all { it.length <= 500 })
    }

    @Test
    fun lanModeRedactsTruthFromGuestAndSyncsHostReplies() {
        val eng = engine()
        var hostState = eng.startNew(seed = 9L, nowMillis = 1000L, options = playFunOptions(GameMode.LAN_2P, 10, localSide = 0))
        var guestState = eng.startNew(seed = 9L, nowMillis = 1000L, options = playFunOptions(GameMode.LAN_2P, 10, localSide = 1))

        // 房主切到第 1 碗《只响了一次的闹钟》并同步给搭档
        val hostSwitch = eng.handleTap(hostState, mapOf("itemId" to "story:1"), 1100L)
        assertTrue(hostSwitch.changed)
        hostState = hostSwitch.state
        val switchToken = eng.lastMoveToken(hostState)
        assertNotNull(switchToken)
        guestState = eng.applyRemoteMove(guestState, switchToken!!, 1105L).state

        // 严格信息不对称校验：房主看得到完整汤底，搭档端绝对为空！
        assertTrue(eng.extraFieldValues(hostState, GameMode.LAN_2P)["ts_truth"].orEmpty().contains("听障"))
        assertEquals("", eng.extraFieldValues(guestState, GameMode.LAN_2P)["ts_truth"])

        // 搭档发出一道自由提问 -> 进入 PENDING -> 同步给房主
        val guestAsk = eng.handleTap(guestState, mapOf("itemId" to "custom:男孩是不是听不见声音？"), 1200L)
        assertTrue(guestAsk.changed)
        guestState = guestAsk.state
        assertEquals(TurtleSoupEngine.Verdict.PENDING.name, eng.decodeBoard(guestState).qaLog.single().verdict)
        val askToken = eng.lastMoveToken(guestState)!!
        hostState = eng.applyRemoteMove(hostState, askToken, 1210L).state
        assertEquals(1, eng.decodeBoard(hostState).qaLog.size)

        // 房主盖章「关键！」 -> 同步回搭档
        val hostReply = eng.handleTap(hostState, mapOf("itemId" to "reply:1:KEY"), 1300L)
        assertTrue(hostReply.changed)
        hostState = hostReply.state
        val replyToken = eng.lastMoveToken(hostState)!!
        guestState = eng.applyRemoteMove(guestState, replyToken, 1310L).state
        assertEquals(TurtleSoupEngine.Verdict.KEY.name, eng.decodeBoard(guestState).qaLog.single().verdict)

        // 互换汤主后，搭档变成新汤主可见新汤底，原房主变成猜汤者被脱敏！
        val swapStep = eng.handleTap(hostState, mapOf("itemId" to "swap_role"), 1400L)
        assertTrue(swapStep.changed)
        hostState = swapStep.state
        guestState = eng.applyRemoteMove(guestState, eng.lastMoveToken(hostState)!!, 1410L).state
        assertEquals("", eng.extraFieldValues(hostState, GameMode.LAN_2P)["ts_truth"])
        assertTrue(eng.extraFieldValues(guestState, GameMode.LAN_2P)["ts_truth"].orEmpty().isNotBlank())

        // 新汤主宣布全员破译 -> 双方完赛且均可见汤底
        val winStep = eng.handleTap(guestState, mapOf("itemId" to "reveal:win"), 1600L)
        assertTrue(winStep.state.finished)
        guestState = winStep.state
        hostState = eng.applyRemoteMove(hostState, eng.lastMoveToken(guestState)!!, 1610L).state
        assertTrue(hostState.finished)
        assertTrue(eng.extraFieldValues(hostState, GameMode.LAN_2P)["ts_truth"].orEmpty().isNotBlank())
    }

    @Test
    fun localHostModeSupportsQuickStampingAndReveal() {
        val eng = engine()
        var state = eng.startNew(seed = 3L, nowMillis = 1000L, options = playFunOptions(GameMode.LOCAL_2P, 10, localSide = 0))
        // 同屏主持模式允许下发汤底（前端受防偷瞄遮罩保护）
        assertTrue(eng.extraFieldValues(state, GameMode.LOCAL_2P)["ts_truth"].orEmpty().isNotBlank())

        val s1 = eng.handleTap(state, mapOf("itemId" to "stamp:YES"), 1100L)
        assertTrue(s1.changed)
        state = s1.state
        assertEquals("YES", eng.decodeBoard(state).qaLog.single().verdict)

        val m1 = eng.handleTap(state, mapOf("itemId" to "mile:1"), 1200L)
        state = m1.state
        assertTrue(eng.decodeBoard(state).milestones[1])

        val end = eng.handleTap(state, mapOf("itemId" to "reveal:win"), 1500L)
        assertTrue(end.state.finished)
        assertEquals(HistoryResult.WIN, end.state.result)
    }
}
