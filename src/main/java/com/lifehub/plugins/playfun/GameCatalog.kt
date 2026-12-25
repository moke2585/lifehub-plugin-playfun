package com.lifehub.plugins.playfun

/** 大厅目录与玩法引擎注册表：新增游戏只需在此登记定义与引擎。 */
object GameCatalog {
    const val ID_2048 = "2048"
    const val ID_XIANGQI = "xiangqi"
    const val ID_GOMOKU = "gomoku"

    /**
     * 旧版本把双人竞速拆成独立 gameId（`2048_race`）。
     * 现在一款游戏只保留一个 id，读取历史/筛选时统一归一化到 [ID_2048]。
     */
    const val LEGACY_ID_2048_RACE = "2048_race"

    /** 回合制棋盘游戏（走子/落子同步）；大厅卡片与页面路由共用。 */
    val BOARD_GAME_IDS: List<String> = listOf(ID_XIANGQI, ID_GOMOKU)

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
        GameDefinition(
            id = ID_XIANGQI,
            name = "中国象棋",
            icon = "♟️",
            modes = setOf(GameMode.SINGLE, GameMode.LAN_2P),
            category = GameCategory.BOARD,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "马走日、象走田，将帅不照面。支持人机对战 · 双人热点",
            rules = "红方先行：点选自己的棋子，再点空格或对方棋子所在格即可走子或吃子。马走日（蹩马腿）、象走田（塞象眼且不过河）、炮隔一子吃子、兵过河后可横走，帅仕限九宫且将帅不可照面。被将军时必须应将；将死或无子可动的一方判负。单人模式与 AI 对战（你执红先行），双人热点由房主执红先手、对手执黑后手，每步自动同步；支持撤销与退出自动存档。",
        ),
        GameDefinition(
            id = ID_GOMOKU,
            name = "五子棋",
            icon = "⚫",
            modes = setOf(GameMode.SINGLE, GameMode.LAN_2P),
            category = GameCategory.BOARD,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "黑先白后，先连成五子获胜。支持人机对战 · 双人热点",
            rules = "12×12 棋盘，黑方（先手）先行：点击任意空格落子，双方轮流落子。横、竖、斜任意方向先连成五子（含长连）的一方获胜；棋盘下满未分胜负记为和棋。单人模式与 AI 对战（你执黑先行），双人热点由房主执黑先手、对手执白后手，每步自动同步；支持撤销与退出自动存档。",
        ),
    )

    /** 把历史数据中的旧 gameId 归一化为当前目录 id。 */
    fun normalizeId(id: String): String = if (id == LEGACY_ID_2048_RACE) ID_2048 else id

    private val engines: Map<String, PlayFunGameEngine> by lazy {
        mapOf(
            ID_2048 to TwentyFortyEightEngine(definitions.first { it.id == ID_2048 }),
            ID_XIANGQI to XiangqiEngine(definitions.first { it.id == ID_XIANGQI }),
            ID_GOMOKU to GomokuEngine(definitions.first { it.id == ID_GOMOKU }),
        )
    }

    fun find(id: String): GameDefinition? = definitions.firstOrNull { it.id == normalizeId(id) }

    fun engine(id: String): PlayFunGameEngine? = engines[normalizeId(id)]
}
