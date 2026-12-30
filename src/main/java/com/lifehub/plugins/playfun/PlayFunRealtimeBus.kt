package com.lifehub.plugins.playfun

import java.util.concurrent.atomic.AtomicLong

/**
 * 纯内存低延迟局域网实时帧总线（零 PluginStorage 磁盘读写）。
 *
 * 用于《灰烬地牢》与《余烬守夜》的双机同房实时合作联机：
 * - WebStage 通过 `play_rt_send` 直接向局域网 WebSocket 发送紧凑帧；
 * - 对端收到 `MSG_RT` 后只更新此内存槽位并触发 `SOURCE_PLAY` 刷新，不写数据库；
 * - 自动按 440 字符切片到 `rt_0..rt_3`（单帧上限 1,760 字符），严格满足宿主单字段长度限制。
 */
internal object PlayFunRealtimeBus {
    const val MAX_FRAME_CHARS = 1760
    private const val CHUNK_CHARS = 440

    private val seqCounter = AtomicLong(0L)

    @Volatile
    private var latestGameId: String = ""

    @Volatile
    private var latestPayload: String = ""

    @Volatile
    private var latestSeq: Long = 0L

    fun publishIncoming(gameId: String, payload: String) {
        val clean = payload.take(MAX_FRAME_CHARS)
        latestGameId = gameId
        latestPayload = clean
        latestSeq = seqCounter.incrementAndGet()
    }

    fun clear() {
        latestGameId = ""
        latestPayload = ""
        latestSeq = 0L
    }

    fun fieldsFor(gameId: String): Map<String, String> {
        val seq = latestSeq
        val payload = latestPayload
        if (seq <= 0L || payload.isEmpty() || (latestGameId.isNotEmpty() && latestGameId != gameId)) {
            return mapOf("rt_seq" to "0", "rt_n" to "0")
        }
        val chunks = payload.chunked(CHUNK_CHARS)
        val out = LinkedHashMap<String, String>(chunks.size + 2)
        out["rt_seq"] = seq.toString()
        out["rt_n"] = chunks.size.toString()
        chunks.forEachIndexed { idx, part ->
            out["rt_$idx"] = part
        }
        return out
    }
}
