package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMotionLayout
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
            assertTrue("每案必须包含时间线：${caseData.id}", caseData.timeline.size >= 4)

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
                assertTrue(conflict.confrontationLine.isNotBlank())
                assertTrue(conflict.implicatesSuspectId in suspectIds)
            }
        }
    }

    @Test
    fun singlePlayerRevealManualRedStringAndSolvesCase() {
        val engine = engine()
        var state = engine.startNew(
            seed = 1L,
            nowMillis = 1_000L,
            options = mapOf(
                PLAYFUN_OPTION_MODE to GameMode.SINGLE.name,
                "caseId" to RedactedCaseLibrary.CASE_CLOCKTOWER,
            ),
        )

        // 1. 拆封 c1 与 c2（不再自动剧透矛盾，而是由玩家亲手连线举证）
        val s1 = engine.handleTap(state, mapOf("clueId" to "c1"), 2_000L)
        assertTrue(s1.changed)
        state = s1.state
        assertEquals("c1", engine.decodeBoard(state).selectedClueId)

        val s2 = engine.handleTap(state, mapOf("clueId" to "c2"), 3_000L)
        assertTrue(s2.changed)
        state = s2.state
        assertEquals("c2", engine.decodeBoard(state).selectedClueId)
        assertEquals(0, engine.decodeBoard(state).provenContradictionIds.size)

        // 2. 此时已选中 c2，直接点击已拆封的 c1 -> 拉出红色毛线击破「暗房蓄电池谎言」！
        val link = engine.handleTap(state, mapOf("clueId" to "c1"), 4_000L)
        assertTrue(link.changed)
        state = link.state
        assertTrue(link.message.orEmpty().contains("红线击破"))
        assertEquals(listOf("x1"), engine.decodeBoard(state).provenContradictionIds)

        // 3. 软木证据墙渲染必须包含红色毛线 edge 与软木底图
        val boardView = engine.renderBoard(state, "")
        assertEquals(PluginMotionLayout.NORMALIZED, boardView.layout)
        assertEquals(RedactedCaseLibrary.ART_CORKBOARD, boardView.backgroundAsset)
        assertEquals(8, boardView.items.size)
        assertEquals(1, boardView.edges.size)
        assertEquals("暗房蓄电池谎言", boardView.edges.single().label)

        // 4. 拖动卡片可保存自定义坐标
        val drop = engine.handleAction(
            state,
            RedactedGameEngine.ACTION_DROP,
            mapOf("itemId" to "c1", "dropX" to "0.25", "dropY" to "0.42"),
            4_500L,
        )
        assertTrue(drop.changed)
        state = drop.state
        assertEquals(listOf(0.25f, 0.42f), engine.decodeBoard(state).cardPositions["c1"])

        // 5. 顶部指标标红红线击破数
        val metrics = engine.renderMetrics(state, "")
        val conflictMetric = metrics.first { it.label == "红线击破" }
        assertEquals(PluginDataTone.NEGATIVE, conflictMetric.tone)

        // 6. 3D 机密卷宗正常生成 5 页与牛皮纸封面
        val book = engine.buildDossierBook(state)
        assertEquals(RedactedCaseLibrary.ART_DESK, book.deskAsset)
        assertEquals(5, book.pages.size)

        // 7. 指认真凶沈砚 -> 破案成功并获得 A 级评分
        val accuse = engine.handleTap(state, mapOf("suspectId" to "s_shen"), 5_000L)
        assertTrue(accuse.changed)
        assertTrue(accuse.state.finished)
        assertEquals(HistoryResult.WIN, accuse.state.result)
        assertTrue(accuse.state.score >= 800)
    }

    @Test
    fun wrongRedStringReducesInvestigationCredits() {
        val engine = engine()
        var state = engine.startNew(
            seed = 2L,
            nowMillis = 1_000L,
            options = mapOf(
                PLAYFUN_OPTION_MODE to GameMode.SINGLE.name,
                "caseId" to RedactedCaseLibrary.CASE_CLOCKTOWER,
            ),
        )
        state = engine.handleTap(state, mapOf("clueId" to "c1"), 2_000L).state
        state = engine.handleTap(state, mapOf("clueId" to "c5"), 3_000L).state
        // c5 与 c1 不构成矛盾 -> 扣 1 点调查信用
        val miss = engine.handleTap(state, mapOf("clueId" to "c1"), 4_000L)
        assertTrue(miss.changed)
        assertEquals(2, engine.decodeBoard(miss.state).credits)
        assertEquals(0, engine.decodeBoard(miss.state).provenContradictionIds.size)
    }

    @Test
    fun lanCoopEnforcesAsymmetricPermissionsAndSyncsRedString() {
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

        // 探员 A 不能拆封属于探员 B 的 c2
        val hostDenied = engine.handleTap(hostState, mapOf("clueId" to "c2"), 2_000L)
        assertFalse(hostDenied.changed)
        assertTrue(hostDenied.message.orEmpty().contains("权限受限"))

        // 探员 A 拆封专属的 c1，并通过 moveToken 同步给探员 B
        val hostReveal = engine.handleTap(hostState, mapOf("clueId" to "c1"), 3_000L)
        assertTrue(hostReveal.changed)
        hostState = hostReveal.state
        peerState = engine.applyRemoteMove(peerState, engine.lastMoveToken(hostState)!!, 3_500L).state

        // 探员 B 拆封专属的 c2，同步回探员 A
        val peerReveal = engine.handleTap(peerState, mapOf("clueId" to "c2"), 4_000L)
        assertTrue(peerReveal.changed)
        peerState = peerReveal.state
        hostState = engine.applyRemoteMove(hostState, engine.lastMoveToken(peerState)!!, 4_500L).state

        // 探员 B 发起红线举证（此时 c2 已选中，点击 c1），再同步给探员 A -> 双方证据墙同步拉起红线！
        val peerLink = engine.handleTap(peerState, mapOf("clueId" to "c1"), 5_000L)
        assertTrue(peerLink.changed)
        peerState = peerLink.state
        hostState = engine.applyRemoteMove(hostState, engine.lastMoveToken(peerState)!!, 5_500L).state

        assertEquals(listOf("x1"), engine.decodeBoard(peerState).provenContradictionIds)
        assertEquals(listOf("x1"), engine.decodeBoard(hostState).provenContradictionIds)
        assertEquals(1, engine.renderBoard(hostState, "").edges.size)
    }
}
