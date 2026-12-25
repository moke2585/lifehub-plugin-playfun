package com.lifehub.plugins.playfun

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 房间二维码内容：`lifehub://playfun/join?host=10.142.8.240&port=46471&game=2048&size=5x5`。
 *
 * 只承载加入房间所需的最小信息（热点/局域网地址、端口、游戏与可选的棋盘规格）；
 * `size` 仅 2048 这类可选择棋盘规格的游戏携带，棋盘游戏（象棋/五子棋）规格固定、不带 size。
 * 扫描后仍走与手动输入完全相同的加入握手与校验。
 */
object PlayFunQrCode {
    const val SCHEME = "lifehub"
    const val HOST = "playfun"
    const val PATH = "/join"
    private const val PREFIX = "$SCHEME://$HOST$PATH"

    data class JoinTarget(
        val host: String,
        val port: Int,
        val gameId: String,
        val boardSize: Int?,
    )

    fun encode(
        host: String,
        port: Int,
        gameId: String = GameCatalog.ID_2048,
        boardSize: Int? = null,
    ): String {
        val safeHost = host.trim()
        val encodedHost = URLEncoder.encode(safeHost, "UTF-8").replace("+", "%20")
        val safeGame = URLEncoder.encode(GameCatalog.normalizeId(gameId), "UTF-8")
        val sizeSuffix = boardSize?.let {
            val side = TwentyFortyEightEngine.sanitizeBoardSize(it)
            "&size=${side}x$side"
        }.orEmpty()
        return "$PREFIX?host=$encodedHost&port=$port&game=$safeGame$sizeSuffix"
    }

    fun parse(payload: String?): JoinTarget? {
        val raw = payload?.trim().orEmpty()
        if (!raw.startsWith(PREFIX)) return null
        val query = raw.substring(PREFIX.length).removePrefix("?").substringBefore('#')
        if (query.isBlank()) return null
        val params = query.split('&').mapNotNull { part ->
            val index = part.indexOf('=')
            if (index <= 0) return@mapNotNull null
            decode(part.substring(0, index)) to decode(part.substring(index + 1))
        }.toMap()
        val host = params["host"].orEmpty().trim()
        if (host.isBlank() || host.any { it.isWhitespace() || it == '/' || it == '\\' }) return null
        val port = params["port"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val gameId = GameCatalog.normalizeId(params["game"].orEmpty().ifBlank { GameCatalog.ID_2048 })
        val definition = GameCatalog.find(gameId) ?: return null
        if (!definition.supportsLan) return null
        val boardSize = params["size"]?.let { TwentyFortyEightEngine.parseBoardSize(it) }
        return JoinTarget(host = host, port = port, gameId = gameId, boardSize = boardSize)
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}
