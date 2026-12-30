package com.lifehub.plugins.playfun

import com.lifehub.app.plugin.runtime.dataSourceKey
import com.lifehub.app.plugins.testing.FakePluginStorage
import com.lifehub.pluginapi.PluginActionContext
import com.lifehub.pluginapi.PluginActionRequest
import com.lifehub.pluginapi.PluginDataLimits
import com.lifehub.pluginapi.PluginDataResult
import com.lifehub.pluginapi.PluginPageDataContext
import com.lifehub.pluginapi.PluginPageDataRequest
import java.io.File
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 8 款新双人游戏的真实对局快照校验与 Fixture 导出测试：
 * - 验证每款游戏开局与中盘 `play_state` 均满足宿主运行期协议限额（单字段 <= 500 字符、<= 64 字段）；
 * - 设置 `-Dlifehub.exportFixturesDir=<dir>` 时，将真实对局 JSON 导出给电脑端 WebStage 模拟器试玩。
 */
class PlayFunFixtureExportTest {

    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    @Test
    fun verifyAndOptionallyExportNewTwoPlayerGameFixtures() {
        val outDirPath = (
            System.getProperty("lifehub.exportFixturesDir")
                ?: System.getenv("LIFEHUB_EXPORT_FIXTURES_DIR")
            )?.trim().orEmpty()
        val outDir = outDirPath.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }

        val games = listOf(
            "airhockey" to GameMode.LOCAL_2P,
            "quoridor" to GameMode.LOCAL_2P,
            "battleship" to GameMode.SINGLE,
            "othello" to GameMode.LOCAL_2P,
            "patchwork" to GameMode.LOCAL_2P,
            "codenames" to GameMode.LOCAL_2P,
            "duelarena" to GameMode.LOCAL_2P,
            "cooplabyrinth" to GameMode.LOCAL_2P,
        )

        val prevClock = PlayFunRuntime.clock
        val prevSeed = PlayFunRuntime.seedGenerator
        var now = 1_760_000_000_000L
        PlayFunRuntime.clock = { now += 1_000L; now }
        PlayFunRuntime.seedGenerator = { 20261229L }

        try {
            for ((gameId, mode) in games) {
                val storage = FakePluginStorage()
                val actions = PlayFunPlugin.actionHandlers
                val dataSources = PlayFunPlugin.dataHandlers

                fun act(actionId: String, params: Map<String, String>) {
                    val handler = requireNotNull(actions[actionId]) { "缺少动作 $actionId" }
                    handler.handle(
                        PluginActionContext(
                            request = PluginActionRequest(
                                pluginId = PlayFunPlugin.PLUGIN_ID,
                                pageId = "${gameId}_play",
                                actionId = actionId,
                                params = params,
                            ),
                            storage = storage,
                        ),
                    )
                }

                fun loadPlayState(): PluginDataResult {
                    val handler = requireNotNull(
                        dataSources[dataSourceKey(PlayFunPlugin.PLUGIN_ID, PlayFunPlugin.SOURCE_PLAY)],
                    )
                    return handler.load(
                        PluginPageDataContext(
                            request = PluginPageDataRequest(
                                pluginId = PlayFunPlugin.PLUGIN_ID,
                                pageId = "${gameId}_play",
                                sourceId = PlayFunPlugin.SOURCE_PLAY,
                                params = mapOf("gameId" to gameId),
                            ),
                            storage = storage,
                        ),
                    )
                }

                act(
                    PlayFunPlugin.ACTION_GAME_START,
                    mapOf("gameId" to gameId, "mode" to mode.name),
                )

                // 为 5 款策略游戏真实执行中盘交互，让电脑试玩能看到真实棋子/墙/舰队/拼布/词卡
                when (gameId) {
                    "quoridor" -> {
                        act(PlayFunPlugin.ACTION_PLAY_TAP, mapOf("gameId" to gameId, "op" to "move", "row" to "7", "col" to "4"))
                        act(PlayFunPlugin.ACTION_PLAY_TAP, mapOf("gameId" to gameId, "op" to "wall", "orient" to "H", "row" to "6", "col" to "4"))
                    }
                    "battleship" -> {
                        // 自动随机布阵并开战，然后试射两炮
                        act(PlayFunPlugin.ACTION_PLAY_TAP, mapOf("gameId" to gameId, "op" to "auto"))
                        act(PlayFunPlugin.ACTION_PLAY_TAP, mapOf("gameId" to gameId, "op" to "confirm"))
                        act(PlayFunPlugin.ACTION_PLAY_TAP, mapOf("gameId" to gameId, "op" to "fire", "row" to "4", "col" to "4"))
                        act(PlayFunPlugin.ACTION_PLAY_TAP, mapOf("gameId" to gameId, "op" to "fire", "row" to "2", "col" to "7"))
                    }
                    "othello" -> {
                        act(PlayFunPlugin.ACTION_PLAY_TAP, mapOf("gameId" to gameId, "row" to "2", "col" to "3"))
                        act(PlayFunPlugin.ACTION_PLAY_TAP, mapOf("gameId" to gameId, "row" to "2", "col" to "2"))
                    }
                    "patchwork" -> {
                        act(PlayFunPlugin.ACTION_PLAY_TAP, mapOf("gameId" to gameId, "op" to "advance"))
                    }
                    "codenames" -> {
                        act(PlayFunPlugin.ACTION_PLAY_TAP, mapOf("gameId" to gameId, "op" to "reveal", "index" to "0"))
                    }
                }

                val snapshot = loadPlayState()
                assertFalse("$gameId play_state 不应为错误态", snapshot.isError)
                assertTrue(
                    "$gameId fieldValues 数量超限: ${snapshot.fieldValues.size}",
                    snapshot.fieldValues.size <= PluginDataLimits.MAX_FIELD_VALUES,
                )
                snapshot.fieldValues.forEach { (k, v) ->
                    assertTrue(
                        "$gameId fieldValues[$k] 长度 ${v.length} 超过 500 字符上限",
                        v.length <= PluginDataLimits.MAX_TEXT_LENGTH,
                    )
                }

                if (outDir != null) {
                    File(outDir, "$gameId.json").writeText(prettyJson.encodeToString(snapshot), Charsets.UTF_8)
                }
            }
        } finally {
            PlayFunRuntime.clock = prevClock
            PlayFunRuntime.seedGenerator = prevSeed
        }
    }
}
