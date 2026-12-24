package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginStorage
import java.util.UUID
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * 插件集合读写封装：设置、历史记录与未完成对局分别落在独立集合，
 * 复用宿主备份快照的集合语义，不自定义数据库表。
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
                    ?.let { records.add(it) }
            }
            if (page.size < PAGE_SIZE) break
            offset += page.size
        }
        return records.sortedWith(
            compareByDescending<HistoryRecord> { it.playedAt }.thenByDescending { it.id },
        )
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
        val record = HistoryRecord(
            id = UUID.randomUUID().toString(),
            gameId = draft.gameId,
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

    fun loadLanSession(storage: PluginStorage): LanSession? {
        val record = storage.get(COLLECTION_ACTIVE, LAN_SESSION_ID) ?: return null
        return runCatching { playFunJson.decodeFromString<LanSession>(record.payload) }.getOrNull()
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
