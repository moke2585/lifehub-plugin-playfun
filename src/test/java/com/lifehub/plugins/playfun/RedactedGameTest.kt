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
        assertEquals("应包含 8 宗独立案件", 8, RedactedCaseLibrary.cases.size)
        val assetsRoot = java.io.File("src/main/assets/plugins/com.lifehub.plugin.playfun")
        for (caseData in RedactedCaseLibrary.cases) {
            assertTrue("封面资产必须存在：${caseData.coverAsset}", java.io.File(assetsRoot, caseData.coverAsset).exists())
            caseData.suspects.forEach { s ->
                assertTrue("嫌疑人头像必须存在：${s.portraitAsset}", java.io.File(assetsRoot, s.portraitAsset).exists())
            }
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

    @Test
    fun lanWrongLinkSyncsMissTokenAndCreditsWithoutReplayingOldToken() {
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

        // 双方分别拆封 c1 与 c3（二者无逻辑矛盾）
        hostState = engine.handleTap(hostState, mapOf("clueId" to "c1"), 2_000L).state
        peerState = engine.applyRemoteMove(peerState, engine.lastMoveToken(hostState)!!, 2_100L).state
        hostState = engine.handleTap(hostState, mapOf("clueId" to "c3"), 2_500L).state
        peerState = engine.applyRemoteMove(peerState, engine.lastMoveToken(hostState)!!, 2_600L).state

        // 探员 A 拉错红线 c1 <-> c3：必须产出 miss token，而不是残留旧的 reveal:c3
        val missStep = engine.handleAction(
            hostState,
            RedactedGameEngine.ACTION_LINK,
            mapOf("clueA" to "c1", "clueB" to "c3"),
            3_000L,
        )
        assertTrue(missStep.changed)
        hostState = missStep.state
        val missToken = engine.lastMoveToken(hostState)
        assertEquals("miss:c1+c3", missToken)
        assertEquals(RedactedBoardState.MAX_CREDITS - 1, engine.decodeBoard(hostState).credits)

        // 探员 B 应用远端 miss token 后，双方信用分与步数保持一致
        val remoteMiss = engine.applyRemoteMove(peerState, missToken!!, 3_100L)
        assertTrue(remoteMiss.changed)
        peerState = remoteMiss.state
        assertEquals(RedactedBoardState.MAX_CREDITS - 1, engine.decodeBoard(peerState).credits)
        assertEquals(hostState.steps, peerState.steps)
        assertTrue(engine.decodeBoard(peerState).lastConfrontation.contains("举证未成立"))
    }

    @Test
    fun playRefreshSourcesForRedactedIncludesSnapshotAndAllDossierSources() {
        val sources = PlayFunPlugin.playRefreshSources(GameCatalog.ID_REDACTED).toSet()
        assertTrue(PlayFunPlugin.SOURCE_PLAY in sources)
        assertTrue(PlayFunPlugin.SOURCE_REDACTED_SNAPSHOT in sources)
        assertTrue(PlayFunPlugin.SOURCE_REDACTED_BRIEF in sources)
        assertTrue(PlayFunPlugin.SOURCE_REDACTED_CLUES in sources)
        assertTrue(PlayFunPlugin.SOURCE_REDACTED_SUSPECTS in sources)
        assertTrue(PlayFunPlugin.SOURCE_REDACTED_DOSSIER in sources)
        assertTrue(PlayFunPlugin.SOURCE_REDACTED_CASES in sources)
    }

    @Test
    fun lanTrueBlindIsolationFaxLimitPingAndThreePartIndictment() {
        val engine = engine()
        val caseData = RedactedCaseLibrary.find(RedactedCaseLibrary.CASE_CLOCKTOWER)
        val clueC1 = caseData.clues.first { it.id == "c1" } // 探员 A
        val clueC2 = caseData.clues.first { it.id == "c2" } // 探员 B
        val clueC3 = caseData.clues.first { it.id == "c3" } // 探员 A

        var hostState = engine.startNew(
            seed = 9L,
            nowMillis = 1_000L,
            options = mapOf(
                PLAYFUN_OPTION_MODE to GameMode.LAN_2P.name,
                PLAYFUN_OPTION_LOCAL_SIDE to "0",
                "caseId" to RedactedCaseLibrary.CASE_CLOCKTOWER,
            ),
        )
        var peerState = engine.startNew(
            seed = 9L,
            nowMillis = 1_000L,
            options = mapOf(
                PLAYFUN_OPTION_MODE to GameMode.LAN_2P.name,
                PLAYFUN_OPTION_LOCAL_SIDE to "1",
                "caseId" to RedactedCaseLibrary.CASE_CLOCKTOWER,
            ),
        )

        // 1. 探员 A 拆封 c1 并同步给探员 B -> 真双盲：探员 A 可看，探员 B 绝对看不到内容！
        hostState = engine.handleTap(hostState, mapOf("clueId" to "c1"), 2_000L).state
        peerState = engine.applyRemoteMove(peerState, engine.lastMoveToken(hostState)!!, 2_100L).state
        assertTrue(engine.canViewClueContent(hostState, engine.decodeBoard(hostState), clueC1))
        assertFalse("真双盲模式：探员 B 未收到传真前绝不可看探员 A 的 c1 内容", engine.canViewClueContent(peerState, engine.decodeBoard(peerState), clueC1))

        // 2. 探员 B 拆封 c2 并同步给探员 A -> 探员 A 也看不到 c2 内容
        peerState = engine.handleTap(peerState, mapOf("clueId" to "c2"), 2_500L).state
        hostState = engine.applyRemoteMove(hostState, engine.lastMoveToken(peerState)!!, 2_600L).state
        assertTrue(engine.canViewClueContent(peerState, engine.decodeBoard(peerState), clueC2))
        assertFalse("真双盲模式：探员 A 绝不可看探员 B 的 c2 内容", engine.canViewClueContent(hostState, engine.decodeBoard(hostState), clueC2))

        // 3. 探员 A 发出搭档信号灯 Ping c2 -> 同步至探员 B
        val pingStep = engine.handleTap(hostState, mapOf("pingClueId" to "c2"), 3_000L)
        assertTrue(pingStep.changed)
        hostState = pingStep.state
        peerState = engine.applyRemoteMove(peerState, engine.lastMoveToken(hostState)!!, 3_100L).state
        assertEquals("c2", engine.decodeBoard(peerState).pingedClueId)
        assertEquals(0, engine.decodeBoard(peerState).pingedBySide)

        // 4. 探员 A 消耗限量加密传真共享 c1 -> 探员 B 解锁查看 c1；再传 c3 被限额拒绝
        val faxStep = engine.handleTap(hostState, mapOf("faxClueId" to "c1"), 3_500L)
        assertTrue(faxStep.changed)
        hostState = faxStep.state
        peerState = engine.applyRemoteMove(peerState, engine.lastMoveToken(hostState)!!, 3_600L).state
        assertTrue("收到加密传真后探员 B 可查看 c1", engine.canViewClueContent(peerState, engine.decodeBoard(peerState), clueC1))

        hostState = engine.handleTap(hostState, mapOf("clueId" to "c3"), 3_800L).state
        peerState = engine.applyRemoteMove(peerState, engine.lastMoveToken(hostState)!!, 3_850L).state
        val faxOverLimit = engine.handleTap(hostState, mapOf("faxClueId" to "c3"), 3_900L)
        assertFalse("每案加密传真限 1 次，超出应拒绝", faxOverLimit.changed)

        // 5. 击破两组矛盾（x1: c1+c2，x2: c3+c4）后发起三要素完整起诉 -> S+ 传奇神探 & 结案全员解锁
        peerState = engine.handleTap(peerState, mapOf("clueId" to "c4"), 4_000L).state
        hostState = engine.applyRemoteMove(hostState, engine.lastMoveToken(peerState)!!, 4_050L).state

        hostState = engine.handleAction(hostState, RedactedGameEngine.ACTION_LINK, mapOf("clueA" to "c1", "clueB" to "c2"), 4_200L).state
        peerState = engine.applyRemoteMove(peerState, engine.lastMoveToken(hostState)!!, 4_250L).state
        hostState = engine.handleAction(hostState, RedactedGameEngine.ACTION_LINK, mapOf("clueA" to "c3", "clueB" to "c4"), 4_400L).state
        peerState = engine.applyRemoteMove(peerState, engine.lastMoveToken(hostState)!!, 4_450L).state

        val indict = engine.handleTap(
            hostState,
            mapOf(
                "suspectId" to caseData.culpritId,
                "methodId" to caseData.correctMethodId,
                "motiveId" to caseData.correctMotiveId,
            ),
            5_000L,
        )
        assertTrue(indict.changed)
        hostState = indict.state
        peerState = engine.applyRemoteMove(peerState, engine.lastMoveToken(hostState)!!, 5_100L).state

        assertEquals("S+ · 传奇神探", engine.detectiveGrade(hostState, engine.decodeBoard(hostState)))
        assertEquals("S+ · 传奇神探", engine.detectiveGrade(peerState, engine.decodeBoard(peerState)))
        assertEquals(hostState.score, peerState.score)
        assertTrue("结案后双方应解锁全部档案用于复盘", engine.canViewClueContent(hostState, engine.decodeBoard(hostState), clueC2))
    }
}
