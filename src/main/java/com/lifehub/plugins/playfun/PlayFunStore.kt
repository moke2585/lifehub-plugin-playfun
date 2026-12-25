package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginStorage
import java.util.UUID
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * 插件集合读写封装：设置、历史记录与未完成对局分别落在独立集合，
 * 复用宿主备份快照的集合语义，不自定义数据库表。
 *
 * 单人 2048 的未完成对局按规格（`2048_3x3` / `2048_4x4` / `2048_5x5` / `2048_6x6`）
 * 分开存放，互不覆盖；历史记录带 `statsKey`，最高分也按规格独立统计。
 */
internal object PlayFunStore {
    const val COLLECTION_SETTINGS = "settings"
    const val COLLECTION_HISTORY = "history"
    const val COLLECTION_ACTIVE = "active_sessions"

    const val SETTINGS_ID = "default"
    const val LAN_SESSION_ID = "lan_current"
    const val LAN_GAME_ID = "lan_game"

    fun loadSettings(storage: PluginStorage): PlayFunSettings {
        val record = storage.get(COLLECTION_SETTINGS, SETTINGS_ID) ?: return PlayFunSettings()
        return runCatching { playFunJson.decodeFromString<PlayFunSettings>(record.payload) }
            .getOrDefault(PlayFunSettings())
            .let {
                it.copy(
                    boardSize = TwentyFortyEightEngine.sanitizeBoardSize(it.boardSize),
                    lastGameId = GameCatalog.find(it.lastGameId)?.id ?: GameCatalog.ID_2048,
                )
            }
    }

    fun saveSettings(storage: PluginStorage, settings: PlayFunSettings): PlayFunSettings {
        val payload = playFunJson.encodeToString(settings)
        val existing = storage.get(COLLECTION_SETTINGS, SETTINGS_ID)
        if (existing == null) {
            storage.insert(COLLECTION_SETTINGS, payload, SETTINGS_ID)
        } else {
            storage.update(COLLECTION_SETTINGS, SETTINGS_ID, payload)
        }
        return settings
    }

    fun loadHistory(storage: PluginStorage): List<HistoryRecord> {
        val records = ArrayList<HistoryRecord>()
        var offset = 0
        while (true) {
            val page = storage.list(COLLECTION_HISTORY, PAGE_SIZE, offset)
            page.forEach { record ->
                runCatching { playFunJson.decodeFromString<HistoryRecord>(record.payload) }
                    .getOrNull()
                    ?.normalized()
                    ?.let { records.add(it) }
            }
            if (page.size < PAGE_SIZE) break
            offset += page.size
        }
        return records.sortedWith(
            compareByDescending<HistoryRecord> { it.playedAt }.thenByDescending { it.id },
        )
    }

    /** 兼容旧记录：`2048_race` 归并到 `2048`，并按游戏引擎补齐 boardSize 与 statsKey。 */
    private fun HistoryRecord.normalized(): HistoryRecord {
        val normalizedId = GameCatalog.normalizeId(gameId)
        val engine = GameCatalog.engine(normalizedId)
        val side = engine?.sanitizeBoardSize(boardSize) ?: boardSize
        val key = statsKey.ifBlank { engine?.detailStatsKey(side) ?: "" }
        return if (normalizedId == gameId && side == boardSize && key == statsKey) {
            this
        } else {
            copy(gameId = normalizedId, boardSize = side, statsKey = key)
        }
    }

    fun addHistory(
        storage: PluginStorage,
        draft: HistoryDraft,
        playedAt: Long,
        result: HistoryResult = draft.result,
        opponentName: String = "",
        opponentScore: Int? = null,
        durationSec: Int = draft.durationSec,
        note: String = draft.note,
    ): HistoryRecord {
        val gameId = GameCatalog.normalizeId(draft.gameId)
        val engine = GameCatalog.engine(gameId)
        val side = engine?.sanitizeBoardSize(draft.boardSize) ?: draft.boardSize
        val key = draft.statsKey.ifBlank { engine?.detailStatsKey(side) ?: "" }
        val record = HistoryRecord(
            id = UUID.randomUUID().toString(),
            gameId = gameId,
            mode = draft.mode,
            category = draft.category,
            result = result,
            score = draft.score,
            maxTile = draft.maxTile,
            steps = draft.steps,
            durationSec = durationSec.coerceAtLeast(0),
            opponentName = opponentName.take(24),
            opponentScore = opponentScore,
            playedAt = playedAt,
            note = note.take(80),
            boardSize = side,
            statsKey = key,
        )
        storage.insert(COLLECTION_HISTORY, playFunJson.encodeToString(record), record.id)
        return record
    }

    fun deleteHistory(storage: PluginStorage, id: String): Boolean =
        id.isNotBlank() && storage.delete(COLLECTION_HISTORY, id)

    fun clearHistory(storage: PluginStorage) {
        val history = loadHistory(storage)
        history.forEach { storage.delete(COLLECTION_HISTORY, it.id) }
    }

    fun loadActive(storage: PluginStorage, sessionId: String): GameStateEnvelope? {
        val record = storage.get(COLLECTION_ACTIVE, sessionId) ?: return null
        return runCatching { playFunJson.decodeFromString<GameStateEnvelope>(record.payload) }.getOrNull()
    }

    fun saveActive(storage: PluginStorage, sessionId: String, state: GameStateEnvelope) {
        val payload = playFunJson.encodeToString(state)
        val existing = storage.get(COLLECTION_ACTIVE, sessionId)
        if (existing == null) {
            storage.insert(COLLECTION_ACTIVE, payload, sessionId)
        } else {
            storage.update(COLLECTION_ACTIVE, sessionId, payload)
        }
    }

    fun deleteActive(storage: PluginStorage, sessionId: String) {
        storage.delete(COLLECTION_ACTIVE, sessionId)
    }

    /** 单人存档按规格命名，例如 `2048_4x4`。 */
    fun singleActiveKey(side: Int): String = TwentyFortyEightEngine.statsKey(side)

    /**
     * 读取指定规格的单人未完成存档。
     * 旧版本把 4×4 单人存档直接存在 gameId (`2048`) 下，首次读取时迁移到 `2048_4x4`。
     */
    fun loadSingleActive(storage: PluginStorage, side: Int): GameStateEnvelope? {
        val safeSide = TwentyFortyEightEngine.sanitizeBoardSize(side)
        val key = singleActiveKey(safeSide)
        loadActive(storage, key)?.let { return it.copy(boardSize = safeSide) }
        if (safeSide != TwentyFortyEightEngine.DEFAULT_BOARD_SIZE) return null
        val legacy = loadActive(storage, GameCatalog.ID_2048) ?: return null
        val migrated = legacy.copy(
            gameId = GameCatalog.ID_2048,
            mode = GameMode.SINGLE,
            boardSize = safeSide,
        )
        saveActive(storage, key, migrated)
        deleteActive(storage, GameCatalog.ID_2048)
        return migrated
    }

    fun loadLanSession(storage: PluginStorage): LanSession? {
        val record = storage.get(COLLECTION_ACTIVE, LAN_SESSION_ID) ?: return null
        return runCatching { playFunJson.decodeFromString<LanSession>(record.payload) }
            .getOrNull()
            ?.let { session ->
                val gameId = GameCatalog.normalizeId(session.gameId)
                val engine = GameCatalog.engine(gameId)
                session.copy(
                    gameId = gameId,
                    boardSize = engine?.sanitizeBoardSize(session.boardSize) ?: session.boardSize,
                )
            }
    }

    fun saveLanSession(storage: PluginStorage, session: LanSession) {
        val payload = playFunJson.encodeToString(session)
        val existing = storage.get(COLLECTION_ACTIVE, LAN_SESSION_ID)
        if (existing == null) {
            storage.insert(COLLECTION_ACTIVE, payload, LAN_SESSION_ID)
        } else {
            storage.update(COLLECTION_ACTIVE, LAN_SESSION_ID, payload)
        }
    }

    fun clearLanSession(storage: PluginStorage) {
        storage.delete(COLLECTION_ACTIVE, LAN_SESSION_ID)
        storage.delete(COLLECTION_ACTIVE, LAN_GAME_ID)
    }

    private const val PAGE_SIZE = 200
}
