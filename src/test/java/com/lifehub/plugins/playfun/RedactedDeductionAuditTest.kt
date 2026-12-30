package com.lifehub.plugins.playfun

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第 5 层玩法与关卡自动试玩验证 — 推理剧本杀（《涂黑档案》双盲信息流图审计）。
 *
 * 自动校验全部 4 起案件：
 *  1. 结构完整性：每案 4 嫌疑人、8 线索、3 矛盾、3 手法选项、3 动机选项，ID 无重复且引用全有效；
 *  2. 真双盲非对称强制沟通：
 *     - A/B 各自归属 4 份线索（4:4 均衡）；
 *     - 每案至少 2/3 矛盾为跨视角矛盾（clueA.ownerSide != clueB.ownerSide）；
 *     - 单独一方视角在未传真前绝不可能独揽全部 3 组矛盾的双端证据；
 *  3. 视觉证物 100% 覆盖：`web/redacted/exhibits.js` 必须为 4×8=32 条线索提供专属可视化证物；
 *  4. 端到端双人 LAN 通关仿真：从拆封 -> 传真 -> 信号灯 -> 拉红线击破全部 3 组矛盾 -> 3 项正式起诉 -> 达成 S+。
 */
class RedactedDeductionAuditTest {

    @Test
    fun allCasesPassDoubleBlindDeductionGraphAndVisualExhibitAudit() {
        val cases = RedactedCaseLibrary.cases
        assertEquals("应包含 8 起案件", 8, cases.size)

        val exhibitsFile = locateExhibitsJs()
        val exhibitsJs = exhibitsFile.readText()
        val failures = ArrayList<String>()
        val report = StringBuilder("\n=== 第 5 层剧本杀双盲信息流审计 · 涂黑档案 (${cases.size} 案) ===\n")

        for (c in cases) {
            val clueById = c.clues.associateBy { it.id }
            val suspectIds = c.suspects.map { it.id }.toSet()

            // 1. 基本结构完整性
            if (c.suspects.size != 4) failures.add("${c.id}: 嫌疑人应为 4 人，实际 ${c.suspects.size}")
            if (c.clues.size != 8) failures.add("${c.id}: 线索应为 8 条，实际 ${c.clues.size}")
            if (c.contradictions.size != 3) failures.add("${c.id}: 矛盾应为 3 组，实际 ${c.contradictions.size}")
            if (clueById.size != c.clues.size) failures.add("${c.id}: 存在重复线索 ID")
            if (c.culpritId !in suspectIds) failures.add("${c.id}: culpritId=${c.culpritId} 不在嫌疑人列表中")
            if (c.methodOptions.size < 3 || c.methodOptions.none { it.id == c.correctMethodId }) {
                failures.add("${c.id}: 手法选项配置异常")
            }
            if (c.motiveOptions.size < 3 || c.motiveOptions.none { it.id == c.correctMotiveId }) {
                failures.add("${c.id}: 动机选项配置异常")
            }

            // 2. 双盲视角均衡与跨视角强制沟通
            val sideACount = c.clues.count { it.ownerSide == 0 }
            val sideBCount = c.clues.count { it.ownerSide == 1 }
            if (sideACount != 4 || sideBCount != 4) {
                failures.add("${c.id}: A/B 线索分配不均 ($sideACount vs $sideBCount)")
            }

            var crossViewContradictions = 0
            var sideASoloSolvable = 0
            var sideBSoloSolvable = 0
            for (con in c.contradictions) {
                val a = clueById[con.clueA]
                val b = clueById[con.clueB]
                if (a == null || b == null) {
                    failures.add("${c.id}/${con.id}: 引用了不存在的线索 ${con.clueA}/${con.clueB}")
                    continue
                }
                if (con.implicatesSuspectId !in suspectIds) {
                    failures.add("${c.id}/${con.id}: implicatesSuspectId=${con.implicatesSuspectId} 无效")
                }
                if (a.ownerSide != b.ownerSide) crossViewContradictions++
                if (a.ownerSide == 0 && b.ownerSide == 0) sideASoloSolvable++
                if (a.ownerSide == 1 && b.ownerSide == 1) sideBSoloSolvable++
            }
            if (crossViewContradictions < 2) {
                failures.add("${c.id}: 跨视角矛盾不足 ($crossViewContradictions/3)，无法迫使双方口头协作")
            }
            if (sideASoloSolvable >= 3 || sideBSoloSolvable >= 3) {
                failures.add("${c.id}: 单方视角即可包揽全部矛盾，双盲失效")
            }

            // 3. 视觉证物 exhibits.js 全覆盖检查（exhibits.js 以全局唯一 clueId 为属性键）
            val missingVisuals = ArrayList<String>()
            for (clue in c.clues) {
                val pattern = Regex("""\b${Regex.escape(clue.id)}\s*:\s*\{""")
                if (!pattern.containsMatchIn(exhibitsJs)) {
                    missingVisuals.add("${c.id}:${clue.id}")
                }
            }
            if (missingVisuals.isNotEmpty()) {
                failures.add("${c.id}: exhibits.js 缺少专属视觉证物 ${missingVisuals.joinToString()}")
            }

            report.append(
                "[AUDIT] ${c.code}《${c.title}》: A/B=$sideACount/$sideBCount | " +
                    "跨视角矛盾=$crossViewContradictions/3 | 视觉证物=${8 - missingVisuals.size}/8\n",
            )
        }

        println(report.toString())
        assertTrue("涂黑档案审计失败：\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    @Test
    fun allFourCasesReachSPlusEndToEndInDoubleBlindLanSimulation() {
        val engine = GameCatalog.engine(GameCatalog.ID_REDACTED) as RedactedGameEngine
        for (c in RedactedCaseLibrary.cases) {
            var host = engine.startNew(
                100L,
                1_000L,
                mapOf(
                    PLAYFUN_OPTION_MODE to GameMode.LAN_2P.name,
                    PLAYFUN_OPTION_LOCAL_SIDE to "0",
                    "caseId" to c.id,
                ),
            )
            var guest = engine.startNew(
                100L,
                1_000L,
                mapOf(
                    PLAYFUN_OPTION_MODE to GameMode.LAN_2P.name,
                    PLAYFUN_OPTION_LOCAL_SIDE to "1",
                    "caseId" to c.id,
                ),
            )

            // 双方各自拆封归属自己的 4 条线索，并同步给对方
            for (clue in c.clues) {
                if (clue.ownerSide == 0) {
                    val step = engine.handleTap(host, mapOf("clueId" to clue.id), 2_000L)
                    assertTrue("${c.id} A 拆封 ${clue.id} 应成功", step.changed)
                    host = step.state
                    guest = engine.applyRemoteMove(guest, engine.lastMoveToken(host)!!, 2_100L).state
                } else {
                    val step = engine.handleTap(guest, mapOf("clueId" to clue.id), 2_000L)
                    assertTrue("${c.id} B 拆封 ${clue.id} 应成功", step.changed)
                    guest = step.state
                    host = engine.applyRemoteMove(host, engine.lastMoveToken(guest)!!, 2_100L).state
                }
            }

            // 确认此时双盲隔离生效：A 看不见 B 的线索全文，B 看不见 A 的线索全文
            val firstB = c.clues.first { it.ownerSide == 1 }
            val firstA = c.clues.first { it.ownerSide == 0 }
            assertFalse("${c.id} 未传真前 A 不应看见 B 的 ${firstB.id}", engine.canViewClueContent(host, engine.decodeBoard(host), firstB))
            assertFalse("${c.id} 未传真前 B 不应看见 A 的 ${firstA.id}", engine.canViewClueContent(guest, engine.decodeBoard(guest), firstA))

            // A 传真 1 条己方线索给 B
            val faxStep = engine.handleTap(host, mapOf("faxClueId" to firstA.id), 2_500L)
            assertTrue("${c.id} A 发起传真应成功", faxStep.changed)
            host = faxStep.state
            guest = engine.applyRemoteMove(guest, engine.lastMoveToken(host)!!, 2_600L).state
            assertTrue(
                "${c.id} 传真后 B 应可见 ${firstA.id}",
                engine.canViewClueContent(guest, engine.decodeBoard(guest), firstA),
            )

            // 跨盲拉红线击破全部 3 组矛盾
            for (con in c.contradictions) {
                val linkStep = engine.handleAction(
                    host,
                    RedactedGameEngine.ACTION_LINK,
                    mapOf("clueA" to con.clueA, "clueB" to con.clueB),
                    3_000L,
                )
                assertTrue("${c.id} 击破矛盾 ${con.id} 应成功", linkStep.changed)
                host = linkStep.state
                guest = engine.applyRemoteMove(guest, engine.lastMoveToken(host)!!, 3_100L).state
            }

            // 正式 3 项起诉（真凶 + 手法 + 动机）
            val accuseStep = engine.handleTap(
                host,
                mapOf(
                    "suspectId" to c.culpritId,
                    "methodId" to c.correctMethodId,
                    "motiveId" to c.correctMotiveId,
                ),
                4_000L,
            )
            assertTrue("${c.id} 正式起诉应成功", accuseStep.changed)
            host = accuseStep.state
            guest = engine.applyRemoteMove(guest, engine.lastMoveToken(host)!!, 4_100L).state

            assertTrue("${c.id} 双方均应结案", host.finished && guest.finished)
            assertEquals("${c.id} 房主应获胜", HistoryResult.WIN, host.result)
            assertEquals("${c.id} 搭档应获胜", HistoryResult.WIN, guest.result)
            assertEquals("S+ · 传奇神探", engine.detectiveGrade(host, engine.decodeBoard(host)))
            assertEquals("S+ · 传奇神探", engine.detectiveGrade(guest, engine.decodeBoard(guest)))
            assertNotNull(host.score)
            assertTrue("${c.id} 全对满分应达到 S+ 阈值(>=95)，实际 ${host.score}", host.score >= 95)
        }
    }

    private fun locateExhibitsJs(): File {
        val candidates = listOf(
            File("src/main/assets/plugins/com.lifehub.plugin.playfun/web/redacted/exhibits.js"),
            File("lifehub-plugin-playfun/src/main/assets/plugins/com.lifehub.plugin.playfun/web/redacted/exhibits.js"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("无法定位 web/redacted/exhibits.js（当前目录：${File(".").absolutePath}）")
    }
}
