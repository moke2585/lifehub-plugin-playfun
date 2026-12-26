package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactedGameTest {

    private fun engine(): RedactedGameEngine =
        GameCatalog.engine(GameCatalog.ID_REDACTED) as RedactedGameEngine

    /**
     * 离线可解性自检（Offline Solvability Linter）：
     * 验证每一宗手工打磨的案件结构完整、真凶存在、每条矛盾引用的线索均有效、
     * 真凶被至少 2 组逻辑矛盾锁定，且双人非对称权限（探员 A / 探员 B）均持有关键线索。
     */
    @Test
    fun allHandcraftedCasesPassOfflineSolvabilityLinter() {
        assertTrue("至少包含 4 宗独立案件", RedactedCaseLibrary.cases.size >= 4)
        for (caseData in RedactedCaseLibrary.cases) {
            assertEquals("每案固定 4 名嫌疑人：${caseData.id}", 4, caseData.suspects.size)
            val suspectIds = caseData.suspects.map { it.id }.toSet()
            assertTrue("真凶必须在嫌疑人列表中：${caseData.id}", caseData.culpritId in suspectIds)
            assertTrue("每案至少 8 条机密线索：${caseData.id}", caseData.clues.size >= 8)

            val clueMap = caseData.clues.associateBy { it.id }
            assertEquals("线索 id 必须唯一：${caseData.id}", caseData.clues.size, clueMap.size)

            val sideACount = caseData.clues.count { it.ownerSide == 0 }
            val sideBCount = caseData.clues.count { it.ownerSide == 1 }
            assertTrue("探员 A 必须掌握部分线索：${caseData.id}", sideACount >= 3)
            assertTrue("探员 B 必须掌握部分线索：${caseData.id}", sideBCount >= 3)

            val culpritConflicts = caseData.contradictions.filter { it.implicatesSuspectId == caseData.culpritId }
            assertTrue("真凶至少被 2 组逻辑矛盾锁定：${caseData.id}", culpritConflicts.size >= 2)
            assertTrue(
                "至少存在 1 组跨探员（非对称）逻辑矛盾：${caseData.id}",
                culpritConflicts.any { conflict ->
                    val a = clueMap[conflict.clueA]
                    val b = clueMap[conflict.clueB]
                    a != null && b != null && a.ownerSide != b.ownerSide
                },
            )
            for (conflict in caseData.contradictions) {
                assertNotNull(clueMap[conflict.clueA])
                assertNotNull(clueMap[conflict.clueB])
                assertTrue(conflict.implicatesSuspectId in suspectIds)
            }
        }
    }

    @Test
    fun singlePlayerRevealTriggersContradictionAndSolvesCase() {
        val engine = engine()
        var state = engine.startNew(
            seed = 1L,
            nowMillis = 1_000L,
            options = mapOf(
                PLAYFUN_OPTION_MODE to GameMode.SINGLE.name,
                "caseId" to RedactedCaseLibrary.CASE_CLOCKTOWER,
            ),
        )
        val caseData = RedactedCaseLibrary.find(RedactedCaseLibrary.CASE_CLOCKTOWER)

        // 解密 c1 与 c2 -> 自动触发第一组逻辑矛盾（暗房蓄电池谎言）
        val s1 = engine.handleTap(state, mapOf("clueId" to "c1"), 2_000L)
        assertTrue(s1.changed)
        state = s1.state
        assertEquals(0, engine.activeContradictions(caseData, engine.decodeBoard(state).revealedIds.toSet()).size)

        val s2 = engine.handleTap(state, mapOf("clueId" to "c2"), 3_000L)
        assertTrue(s2.changed)
        state = s2.state
        assertTrue(s2.message.orEmpty().contains("矛盾"))
        val conflicts = engine.activeContradictions(caseData, engine.decodeBoard(state).revealedIds.toSet())
        assertEquals(1, conflicts.size)
        assertEquals("s_shen", conflicts.single().implicatesSuspectId)

        // 顶部指标自动标红矛盾数
        val metrics = engine.renderMetrics(state, "")
        val conflictMetric = metrics.first { it.label == "逻辑矛盾" }
        assertEquals(PluginDataTone.NEGATIVE, conflictMetric.tone)

        // 指认真凶沈砚 -> 破案成功
        val accuse = engine.handleTap(state, mapOf("suspectId" to "s_shen"), 5_000L)
        assertTrue(accuse.changed)
        assertTrue(accuse.state.finished)
        assertEquals(HistoryResult.WIN, accuse.state.result)
        assertTrue(accuse.state.score >= 800)
    }

    @Test
    fun lanCoopEnforcesAsymmetricPermissionsAndSyncsClues() {
        val engine = engine()
        var hostState = engine.startNew(
            seed = 7L,
            nowMillis = 1_000L,
            options = mapOf(
                PLAYFUN_OPTION_MODE to GameMode.LAN_2P.name,
                PLAYFUN_OPTION_LOCAL_SIDE to "0",
                "caseId" to RedactedCaseLibrary.CASE_CLOCKTOWER,
            ),
        )
        var peerState = engine.startNew(
            seed = 7L,
            nowMillis = 1_000L,
            options = mapOf(
                PLAYFUN_OPTION_MODE to GameMode.LAN_2P.name,
                PLAYFUN_OPTION_LOCAL_SIDE to "1",
                "caseId" to RedactedCaseLibrary.CASE_CLOCKTOWER,
            ),
        )

        // 探员 A 不能解密属于探员 B 的 c2
        val hostDenied = engine.handleTap(hostState, mapOf("clueId" to "c2"), 2_000L)
        assertFalse(hostDenied.changed)
        assertTrue(hostDenied.message.orEmpty().contains("权限受限"))

        // 探员 A 解密专属的 c1，并通过 moveToken 同步给探员 B
        val hostReveal = engine.handleTap(hostState, mapOf("clueId" to "c1"), 3_000L)
        assertTrue(hostReveal.changed)
        hostState = hostReveal.state
        val tokenA = engine.lastMoveToken(hostState)!!
        val peerSynced = engine.applyRemoteMove(peerState, tokenA, 3_500L)
        assertTrue(peerSynced.changed)
        peerState = peerSynced.state

        // 探员 B 解密专属的 c2，同步回探员 A -> 双方同时触发跨档案逻辑矛盾！
        val peerReveal = engine.handleTap(peerState, mapOf("clueId" to "c2"), 4_000L)
        assertTrue(peerReveal.changed)
        peerState = peerReveal.state
        val tokenB = engine.lastMoveToken(peerState)!!
        val hostSynced = engine.applyRemoteMove(hostState, tokenB, 4_500L)
        assertTrue(hostSynced.changed)
        hostState = hostSynced.state

        val caseData = RedactedCaseLibrary.find(RedactedCaseLibrary.CASE_CLOCKTOWER)
        assertEquals(1, engine.activeContradictions(caseData, engine.decodeBoard(hostState).revealedIds.toSet()).size)
        assertEquals(1, engine.activeContradictions(caseData, engine.decodeBoard(peerState).revealedIds.toSet()).size)
    }
}
