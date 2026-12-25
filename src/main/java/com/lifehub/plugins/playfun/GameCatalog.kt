package com.lifehub.plugins.playfun

/** 大厅目录与玩法引擎注册表：新增游戏只需在此登记定义与引擎。 */
object GameCatalog {
    const val ID_2048 = "2048"

    /**
     * 旧版本把双人竞速拆成独立 gameId（`2048_race`）。
     * 现在一款游戏只保留一个 id，读取历史/筛选时统一归一化到 [ID_2048]。
     */
    const val LEGACY_ID_2048_RACE = "2048_race"

    val definitions: List<GameDefinition> = listOf(
        GameDefinition(
            id = ID_2048,
            name = "2048",
            icon = "🔢",
            modes = setOf(GameMode.SINGLE, GameMode.LAN_2P),
            category = GameCategory.PUZZLE,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "滑动合并相同数字，挑战更高分。支持单人 · 双人热点",
            rules = "每次向上下左右滑动，所有方块向该方向移动并合并相邻的相同数字；每次有效滑动后生成一个新块（2 或 4）。没有可移动的方块时本局结束，分数来自合并所得数字之和。支持 3×3 / 4×4 / 5×5 / 6×6 棋盘与 1 步撤销，各规格的存档与最高分独立保存。双人热点：房主选定棋盘规格并创建房间，对手输入 IP 与端口加入；双方使用相同棋盘规格与随机序列，先合出 512 者获胜，否则 3 分钟限时按总分结算。",
        ),
    )

    /** 把历史数据中的旧 gameId 归一化为当前目录 id。 */
    fun normalizeId(id: String): String = if (id == LEGACY_ID_2048_RACE) ID_2048 else id

    private val engines: Map<String, PlayFunGameEngine> by lazy {
        mapOf(ID_2048 to TwentyFortyEightEngine(definitions.first { it.id == ID_2048 }))
    }

    fun find(id: String): GameDefinition? = definitions.firstOrNull { it.id == normalizeId(id) }

    fun engine(id: String): PlayFunGameEngine? = engines[normalizeId(id)]
}
