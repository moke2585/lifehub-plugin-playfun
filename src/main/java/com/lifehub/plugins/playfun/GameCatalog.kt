package com.lifehub.plugins.playfun

/** 大厅目录与玩法引擎注册表：新增游戏只需在此登记定义与引擎。 */
object GameCatalog {
    const val ID_2048 = "2048"
    const val ID_2048_RACE = "2048_race"

    val definitions: List<GameDefinition> = listOf(
        GameDefinition(
            id = ID_2048,
            name = "2048",
            icon = "🔢",
            mode = GameMode.SINGLE,
            category = GameCategory.PUZZLE,
            minPlayers = 1,
            maxPlayers = 1,
            summary = "滑动合并相同数字，挑战更高分。",
            rules = "每次向上下左右滑动，所有方块向该方向移动并合并相邻的相同数字；每次有效滑动后生成一个新块（2 或 4）。没有可移动的方块时本局结束，分数来自合并所得数字之和。支持 1 步撤销与自动保存进度。",
        ),
        GameDefinition(
            id = ID_2048_RACE,
            name = "2048 竞速",
            icon = "⚡",
            mode = GameMode.LAN_2P,
            category = GameCategory.PUZZLE,
            minPlayers = 2,
            maxPlayers = 2,
            summary = "同一随机序列，先合出 512 或限时总分高者胜。",
            rules = "双人热点联机：房主创建房间后，与对手连接同一热点或局域网并输入 IP 与端口加入。双方使用相同随机序列开局，各自在本地 4×4 棋盘上滑动；每次有效滑动同步分数、最高块与完成状态。先合出 512 者立即获胜；双方都未达成时，3 分钟限时结束按总分高者获胜。",
        ),
    )

    private val engines: Map<String, PlayFunGameEngine> by lazy {
        mapOf(
            ID_2048 to TwentyFortyEightEngine(definitions[0]),
            ID_2048_RACE to TwentyFortyEightEngine(definitions[1]),
        )
    }

    fun find(id: String): GameDefinition? = definitions.firstOrNull { it.id == id }

    fun engine(id: String): PlayFunGameEngine? = engines[id]
}
