package com.lifehub.plugins.playfun

/** 大厅目录与玩法引擎注册表：新增游戏只需在此登记定义与引擎。 */
object GameCatalog {
    const val ID_2048 = "2048"
    const val ID_XIANGQI = "xiangqi"
    const val ID_GOMOKU = "gomoku"
    const val ID_MINESWEEPER = "minesweeper"
    const val ID_SPIDER = "spider"
    const val ID_REDACTED = "redacted"
    const val ID_AIRHOCKEY = "airhockey"
    const val ID_QUORIDOR = "quoridor"
    const val ID_BATTLESHIP = "battleship"
    const val ID_OTHELLO = "othello"
    const val ID_PATCHWORK = "patchwork"
    const val ID_CODENAMES = "codenames"
    const val ID_DUELARENA = "duelarena"
    const val ID_COOPLABYRINTH = "cooplabyrinth"
    const val ID_BILLIARDS = "billiards"
    const val ID_BATTLELINE = "battleline"
    const val ID_GLAZETILE = "glazetile"
    const val ID_ARTILLERY = "artillery"
    const val ID_LIGHTCYCLE = "lightcycle"
    const val ID_DOTSANDBOXES = "dotsandboxes"
    const val ID_TURTLESOUP = "turtlesoup"
    const val ID_MANCALA = "mancala"
    const val ID_YAHTZEE = "yahtzee"
    const val ID_LOSTCITIES = "lostcities"
    const val ID_SPLENDOR = "splendor"
    const val ID_CHESS = "chess"
    const val ID_DRAWGUESS = "drawguess"
    const val ID_BLINDCLOCK = "blindclock"
    const val ID_EMBERSTORM = "emberstorm"
    const val ID_ASHCRYPT = "ashcrypt"

    /**
     * 旧版本把双人竞速拆成独立 gameId（`2048_race`）。
     * 现在一款游戏只保留一个 id，读取历史/筛选时统一归一化到 [ID_2048]。
     */
    const val LEGACY_ID_2048_RACE = "2048_race"

    /** 回合制棋盘游戏（走子/落子同步）；大厅卡片与页面路由共用。 */
    val BOARD_GAME_IDS: List<String> = listOf(
        ID_XIANGQI,
        ID_GOMOKU,
        ID_QUORIDOR,
        ID_BATTLESHIP,
        ID_OTHELLO,
        ID_PATCHWORK,
        ID_CODENAMES,
        ID_BILLIARDS,
        ID_BATTLELINE,
        ID_GLAZETILE,
        ID_ARTILLERY,
        ID_DOTSANDBOXES,
        ID_TURTLESOUP,
        ID_MANCALA,
        ID_YAHTZEE,
        ID_LOSTCITIES,
        ID_SPLENDOR,
        ID_CHESS,
        ID_DRAWGUESS,
        ID_BLINDCLOCK,
        ID_EMBERSTORM,
        ID_ASHCRYPT,
    )

    /** 全部非 2048 的点选类游戏（用于未完成存档恢复与通用对局设置页）。 */
    val TAP_SINGLE_GAME_IDS: List<String> = listOf(
        ID_XIANGQI,
        ID_GOMOKU,
        ID_MINESWEEPER,
        ID_SPIDER,
        ID_REDACTED,
        ID_QUORIDOR,
        ID_BATTLESHIP,
        ID_OTHELLO,
        ID_PATCHWORK,
        ID_CODENAMES,
        ID_BILLIARDS,
        ID_BATTLELINE,
        ID_GLAZETILE,
        ID_ARTILLERY,
        ID_DOTSANDBOXES,
        ID_TURTLESOUP,
        ID_MANCALA,
        ID_YAHTZEE,
        ID_LOSTCITIES,
        ID_SPLENDOR,
        ID_CHESS,
        ID_DRAWGUESS,
        ID_BLINDCLOCK,
        ID_EMBERSTORM,
        ID_ASHCRYPT,
    )

    val definitions: List<GameDefinition> = listOf(
        GameDefinition(
            id = ID_2048,
            name = "2048",
            icon = "🔢",
            modes = setOf(GameMode.SINGLE, GameMode.LAN_2P),
            category = GameCategory.PUZZLE,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "滑动合并数字，多规格挑战更高分",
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
            summary = "马走日、象走田，经典楚河汉界对弈",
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
            summary = "黑先白后，横竖斜先连五子获胜",
            rules = "12×12 棋盘，黑方（先手）先行：点击任意空格落子，双方轮流落子。横、竖、斜任意方向先连成五子（含长连）的一方获胜；棋盘下满未分胜负记为和棋。单人模式与 AI 对战（你执黑先行），双人热点由房主执黑先手、对手执白后手，每步自动同步；支持撤销与退出自动存档。",
        ),
        GameDefinition(
            id = ID_MINESWEEPER,
            name = "扫雷",
            icon = "💣",
            modes = setOf(GameMode.SINGLE),
            category = GameCategory.DEDUCTION,
            minPlayers = 1,
            maxPlayers = 1,
            summary = "经典 9×9 排雷，首击安全与数字快扫",
            rules = "9×9 棋盘共埋藏 10 颗地雷，首次点击必为安全区并自动展开空白。点击底部「切换插旗」可在翻开与插旗模式间切换；翻开模式下点击已翻开的数字，若周围已插旗数等于该数字，会自动翻开周边其余格子。排完所有安全格即获胜，支持 1 步撤销。",
        ),
        GameDefinition(
            id = ID_SPIDER,
            name = "蜘蛛纸牌",
            icon = "🃏",
            modes = setOf(GameMode.SINGLE),
            category = GameCategory.CARD,
            minPlayers = 1,
            maxPlayers = 1,
            summary = "经典单花色 ♠ 叠牌，收齐 8 组通关",
            rules = "单花色（♠）8 列共 104 张牌，初始每列 5 暗 1 明，发牌堆共 7 轮。点击连续递减的明牌段选中，再点空列或点数大 1 的牌列即可移牌；凑齐 K 到 A（13 张）自动收走，收齐全部 8 组获胜。有空列时不可发牌，支持 1 步撤销。",
        ),
        GameDefinition(
            id = ID_REDACTED,
            name = "涂黑档案",
            icon = "🕵️",
            modes = setOf(GameMode.SINGLE, GameMode.LAN_2P),
            category = GameCategory.DEDUCTION,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "非对称情报剧本杀：解密黑条、标红矛盾、指认真凶",
            rules = "纯手工打磨的黑色悬疑卷宗，共收录 8 起独立案件（含 64 份专属视觉化图纸/光谱/曲线证物）。档案关键信息最初被黑条涂黑，点击可解密并归档到共享证据板；一旦两条互相冲突的证词或物证同时上墙，拉出红线即可击破谎言直指真凶！单人模式下解密越少得分越高；双人热点合作模式下，房主（探员 A）与搭档（探员 B）拥有互斥的档案解密权限，任何一方无法独自看全线索，必须互通归档、合作揪出真凶。",
        ),
        GameDefinition(
            id = ID_AIRHOCKEY,
            name = "桌上冰球",
            icon = "🏒",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P),
            category = GameCategory.ARCADE,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "同屏面对面物理击球，60fps 复古街机台对抗",
            rules = "将手机或平板平放桌面，蓝红双方各守一端球门，支持真正多点触控同时抽射！拖动击球器撞击冰球将其射入对方球门得分，率先拿到赛制分数（5 / 7 / 11 分）即获胜。除同屏双人外，还支持单人挑战新手 / 街机 / 大师三档 AI。",
        ),
        GameDefinition(
            id = ID_QUORIDOR,
            name = "步步为营",
            icon = "🧱",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.BOARD,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "9×9 实木迷宫棋：移动或插板封路，先抵底线胜",
            rules = "现代经典双人抽象棋：9×9 棋盘上，象牙白（先手）与墨玉青（后手）各持 10 块实木挡板，目标率先走到对方底线。每回合二选一：① 移动棋子 1 格（面对面可直接越过对手，受阻时可斜跳）；② 在格缝放一块长 2 格的横/竖挡板拖慢对手，但绝不能将任一方的通路完全封死。支持单人 AI、同屏双人与双人热点联机。",
        ),
        GameDefinition(
            id = ID_BATTLESHIP,
            name = "铁甲海战",
            icon = "⚓",
            modes = setOf(GameMode.SINGLE, GameMode.LAN_2P),
            category = GameCategory.DEDUCTION,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "10×10 复古雷达海图：秘密布阵、炮击连击、全歼舰队",
            rules = "双方各拥有 5 艘经典战舰（航母 5 格、战列舰 4 格、巡洋舰 3 格、潜艇 3 格、驱逐舰 2 格）。开局先在己方海图秘密排布舰队（支持点选旋转与随机布阵），双方就绪后轮流向敌方雷达格开火：命中舰体可获得连击继续开炮，落水则换手，率先击沉敌方全部 5 艘战舰获胜！单人配备概率热力图 AI，双人热点全程隐藏各自舰队。",
        ),
        GameDefinition(
            id = ID_OTHELLO,
            name = "黑白棋",
            icon = "⚪",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.BOARD,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "8×8 墨绿绒布翻转棋：夹击翻面、角点博弈一键逆转",
            rules = "8×8 棋盘，黑方先手。每次落子必须在横、竖、斜至少一个方向夹住对手的棋子，被夹住的棋子将瞬间翻转为己方颜色；若无合法落点则自动让手。棋盘下满或双方均无路可走时，棋子总数多者获胜。支持单人权重 AI、同屏双人与双人热点联机。",
        ),
        GameDefinition(
            id = ID_PATCHWORK,
            name = "拼布对决",
            icon = "🧵",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.BOARD,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "7×7 手工拼布策略桌游：时间轨博弈与纽扣经济",
            rules = "双人经典现代桌游！双方各有 7×7 拼布毯与 5 枚纽扣，永远由时间轨上落后的玩家行动（可连续行动）。每回合可选择「选购前方 3 块布片之一铺入毯面」或「前进到对手前方领取纽扣」；跨过时间轨上的纽扣结算点可获得毯面纽扣收入。双方抵达终点后，以「剩余纽扣 − 2×空位格数（拼满 38 格 +5）」决胜！",
        ),
        GameDefinition(
            id = ID_CODENAMES,
            name = "秘密代号",
            icon = "🗂️",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.DEDUCTION,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "5×5 双人合作词联推理：非对称密钥、9 轮接头 15 特工",
            rules = "双人默契合作神作！25 张中文词卡上暗藏 15 名绿色特工与致命黑桃杀手，双方持有不同的非对称密钥图。轮流由一方给出「1 个联想词 + 数量」提示搭档翻牌，9 轮内合作找出全部 15 名特工即通关，误触杀手立即失败！双人热点两台手机各看各的密钥，同屏双人配备遮屏交接，单人模式由主题 AI 指挥官出题。",
        ),
        GameDefinition(
            id = ID_DUELARENA,
            name = "双人微操合集",
            icon = "⚡",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P),
            category = GameCategory.ARCADE,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "同屏面对面五局三胜：西部枪手、拔河、弹射坦克、抢分拍手",
            rules = "聚会破冰神器！将手机或平板平放桌面，红蓝双方各占一端，支持五局三胜轮换赛或自由任选 4 款 20 秒快节奏微操小局：① 西部枪手（绿灯响铃抢按，抢跑判负）；② 极速拔河（疯狂连点把红结拉过己方线）；③ 坦克弹射（墙面反弹炮弹击中对手）；④ 抢分拍手（抢拍金奖章避开炸弹）。支持同屏双人与单人 AI。",
        ),
        GameDefinition(
            id = ID_COOPLABYRINTH,
            name = "冰火双子迷宫",
            icon = "🔥",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P),
            category = GameCategory.PUZZLE,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "10 关重力平台协作神殿：冰火跳跃、拉杆升降梯、推箱垫脚",
            rules = "经典横版重力平台双人闯关！火娃无惧岩浆但怕深水，水娃无惧深水但怕岩浆，毒沼双方均不可触碰。两人需在多层神殿中跳跃攀登，配合拨动拉杆、踩住压板升起升降梯、推动木箱垫脚或填池搭桥，收齐宝石并同时抵达各自神殿门即通关！共 10 关手工机关，支持单人一键切人双控与同屏双人协作。",
        ),
        GameDefinition(
            id = ID_BILLIARDS,
            name = "复古桌球",
            icon = "🎱",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.ARCADE,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "标准 8 球物理台球：祖母绿毛呢、拉杆蓄力、全花分组与黑 8 绝杀",
            rules = "标准美式 8 球桌球！拖动台面任意位置精确旋转瞄准线（含假想球与目标球折射引导），下拉专用蓄力杆控制击球力度并松手出杆（拖回 0% 可取消出杆）。开球后首次合法进单色球即锁定全色（1–7）或花色（9–15），连续进己方球可连杆；母球摔袋或错碰目标球判犯规，对手获得可自由摆位的白球。清完本组 7 球后再合法打进 8 号黑球获胜！支持单人几何 AI、同屏双人与双人热点联机。",
        ),
        GameDefinition(
            id = ID_BATTLELINE,
            name = "九线奇兵",
            icon = "🚩",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.CARD,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "双人纯卡牌策略神作：6 色阵型争夺 9 座界碑，先占连三或任意五座胜",
            rules = "改编自双人卡牌经典《战线 Battle Line》！战线中央排列 9 座石刻界碑，含 54 张部队牌（6 色 × 1–9 点）与 6 张战术牌（统帅/迷雾/泥沼/策反）。双方初始各持 7 张手牌，每回合打 1 张牌部署到任意未占界碑，并可从部队或战术牌堆补 1 张牌（战术牌使用数最多比对手多 1 张）。阵型强弱：同花顺 > 豹子 > 同花 > 顺子 > 散牌（同级比点数和，平点先凑满者胜）；一旦根据公开牌面数学证明必胜即可立即夺旗，率先占领【连续 3 座】或【任意 5 座】界碑获胜！",
        ),
        GameDefinition(
            id = ID_GLAZETILE,
            name = "琉璃花砖",
            icon = "🔷",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.BOARD,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "葡萄牙烤釉花砖策略桌游：工坊拿砖互卡、5×5 连片计分",
            rules = "改编自德式策略神作《花砖物语 Azul》！5 色烤釉瓷砖共 100 块，每轮摆上 5 座工坊圆盘（每盘 4 块）。双方轮流从任一工坊或中央池取走【同色全部花砖】（圆盘余砖落入中央池，首取中央池获下轮先手但占 1 格地板扣 1 分），铺入己方 1–5 号备砖行之一，放不下的落入地板区扣分。每轮清空后满行自动贴上 5×5 花砖墙并按横纵连片计分；任一方完成 1 条完整横行即触发终局奖分（每横行 +2、每纵列 +7、同色集齐 5 块 +10），总分高者获胜！",
        ),
        GameDefinition(
            id = ID_ARTILLERY,
            name = "风向炮台",
            icon = "🎯",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.ARCADE,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "可破坏海岛抛物线对轰：实时风速、4 种特种炮弹、炸塌地形推敌入海",
            rules = "经典回合制海岛炮兵对轰！每回合海风风向与风力随机变化，双方可消耗少量燃料左右微调阵地，拖动天空或滑动仪表盘调节炮管仰角与炮力，选择【标准弹（无限）/ 三联散弹（空中分裂）/ 重炮爆破（超大弹坑）/ 穿风狙击（抗风 75%）】开火！炮弹会真实炸出圆形弹坑破坏海岛地形，将对手耐久归零或炸塌脚下陆地使其坠海即获胜！",
        ),
        GameDefinition(
            id = ID_LIGHTCYCLE,
            name = "光轨竞速",
            icon = "🏎️",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P),
            category = GameCategory.ARCADE,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "同屏面对面街机围杀：双键零误触转向、破壁护盾与吞噬双模式",
            rules = "20 秒一局的面对面肾上腺素对抗！双方仅需「左转 / 右转」两个超大街机按键控制光轮行驶，不断留下实体灯管光轨围堵切死对手！支持【光轨围杀（无限长尾迹）】与【吞噬成长（吃能量果拉长尾迹）】双模式，场地随机刷新「破壁护盾」（撞穿敌方光轨一次）与「加速冲刺」，五局三胜决出胜者；单人模式配备 BFS 领地评估 AI。",
        ),
        GameDefinition(
            id = ID_DOTSANDBOXES,
            name = "手绘点格棋",
            icon = "✏️",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.BOARD,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "手账纸笔圈地博弈：画边围格奖励连走，支持 4×4 / 5×5 / 6×6",
            rules = "经典纸笔桌游《点格棋》！在手账方格点阵上，红蓝双方轮流在相邻两点间画一条钢笔边线。每围成一个完整方格（画上第 4 条边）即用蜡笔斜线占领该格并【立即获得额外连走机会】；中后期可巧妙喂出短链诱敌深入，再一口气收割整条长链！支持 4×4 / 5×5 / 6×6 规格，单人 AI 懂得安全边与最短链牺牲策略。",
        ),
        GameDefinition(
            id = ID_TURTLESOUP,
            name = "深夜海龟汤",
            icon = "🍲",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.DEDUCTION,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "20 碗经典与原创情境猜谜：线索追问、印章盖章与双人非对称联机主持",
            rules = "经典情境推理游戏《海龟汤》！内置 20 碗逻辑严密、反转惊艳的精选汤本（涵盖荒漠半根火柴、灯塔、酒吧一杯水、冰块密室等经典神作与悬疑/温情/密室/细思极恐高分脑洞）。单人模式可点击汤面高亮关键词追问或自由打字提问，点亮 3 块真相拼图后通过三步推演还原汤底并获评 S/A/B 级；同屏双人模式内置防偷瞄汤底抽屉与快捷橡皮印章；双人热点联机实现真正的信息不对称——汤主看汤底实时盖章回复，猜汤者端完全脱敏看不到汤底，破汤后可一键互换汤主！",
        ),
        GameDefinition(
            id = ID_MANCALA,
            name = "宝石播棋",
            icon = "💎",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.BOARD,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "经典实木宝石播棋：逆时针播撒玛瑙，末粒入库连走、空槽截胡",
            rules = "人类最古老的双人策略桌游《播棋（Kalah 6+1）》！胡桃木棋盘两侧各 6 个凹槽与 2 座大宝库，初始每槽 4 颗宝石（共 48 颗）。轮到己方时任选一非空凹槽，捧起其中全部宝石逆时针逐槽播撒 1 颗（跳过对手宝库）：若末粒落入己方宝库，立即获得【额外连走】；若末粒落入己方空槽且对面非空，直接【截胡】两槽全部宝石收入宝库！任一方 6 槽清空即扫尾结算，宝库宝石多者胜。",
        ),
        GameDefinition(
            id = ID_YAHTZEE,
            name = "快艇骰子",
            icon = "🎲",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.BOARD,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "经典 13 项桌面骰子博弈：锁定重掷凑顺子葫芦，冲刺 50 分快艇",
            rules = "风靡全球的经典桌游《快艇骰子（Yahtzee）》！双方各有 13 项手写计分栏：上区（一点~六点，合计满 63 分奖 +35）与下区（三条、四条、葫芦 25、小顺 30、大顺 40、快艇 50、全选）。每回合最多掷骰 3 次，每次可自由锁定任意象牙骰子重掷其余骰子，随后选一项未填栏位落笔；13 轮结束后总分高者获胜！支持单人 AI、同屏双人与确定性同步双人热点联机。",
        ),
        GameDefinition(
            id = ID_LOSTCITIES,
            name = "失落之城",
            icon = "🗺️",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.CARD,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "经典双人探险卡牌神作：5 条路线递增出牌、投资翻倍与弃牌博弈",
            rules = "改编自 Reiner Knizia 双人卡牌经典《失落之城（Lost Cities）》！5 条探险路线（雪山/雨林/沙漠/火山/深海）共 60 张牌（每色 3 张投资卡 + 2–10 数字卡）。双方各持 8 张手牌，每回合先打 1 张牌到己方路线（必须递增，投资卡仅可放最前）或弃入中央弃牌堆，再从牌堆或任意中央弃牌堆（非刚弃颜色）摸 1 张牌。开启路线即扣 20 分成本，靠投资卡翻倍与 8 牌 +20 奖励冲高分，摸空牌堆结算！",
        ),
        GameDefinition(
            id = ID_SPLENDOR,
            name = "宝石商途",
            icon = "👑",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.BOARD,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "经典德式引擎构筑桌游：5 色宝石筹码、3 阶发展卡折扣与贵族抢分",
            rules = "改编自现代桌游经典《璀璨宝石（Splendor）》2 人规则！每回合四选一：① 拿取 1–3 枚不同色宝石；② 拿取 2 枚同色宝石（该色银行余量 ≥4）；③ 支付「卡费 − 永久折扣」购入发展卡（黄金百搭可补缺）；④ 预订发展卡并领 1 枚黄金。永久折扣达标将自动吸引 +3 声望贵族来访，率先达成 15 声望并完成本轮后总声望高者夺魁！",
        ),
        GameDefinition(
            id = ID_CHESS,
            name = "国际象棋",
            icon = "♞",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.BOARD,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "8×8 实木经典国际象棋：完整易位、过路兵、升变与三档 AI",
            rules = "标准 8×8 国际象棋，白方先行！点选己方棋子即可高亮所有合法落点与可吃目标。完整实现 FIDE 规则：王车短/长易位、吃过路兵、兵抵底线自由升变（后/车/象/马），以及将军提示、将死、逼和、子力不足与 50 回合和棋判定。单人模式提供「休闲 / 标准 / 进阶」三档 Alpha-Beta AI，同屏双人支持随时翻转棋盘，双人热点实时同步每步着法。",
        ),
        GameDefinition(
            id = ID_DRAWGUESS,
            name = "你画我猜",
            icon = "🎨",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.DEDUCTION,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "实木素描本画猜派对：120 词库、AI 逐笔作画与双人热点实时同步笔迹",
            rules = "经典画猜派对游戏！内置 120 个精选中文词（动物/美食/器物/自然/生活/成语）与 8 色水彩素描板。单人模式支持「AI 逐笔手绘考眼力」（32 幅逐笔矢量手绘，越早抢答分越高）与自由涂鸦；同屏双人配备防偷瞄选词抽屉、按住偷看密封条与口头/打字双通道猜词；双人热点联机实现真正双机实时你画我猜——画手每落一笔即时同步到搭档画布，猜词手端彻底脱敏看不到答案词！",
        ),
        GameDefinition(
            id = ID_BLINDCLOCK,
            name = "盲表读秒",
            icon = "⏱️",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.ARCADE,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "黄铜机械盲表心算挑战：合闸读秒按停，毫秒级误差定胜负",
            rules = "极致上头的时间感挑战！选定目标时间（如 3.00 秒、5.00 秒、自定义或 5 轮阶梯），启动后机械黄铜盲闸迅速合拢并静音，玩家凭内心默数按下停表键，揭晓精确至 0.001 秒（1ms）的偏差！单人提供标准(0.6s合闸)/全盲(0s)/节奏干扰三档；同屏双人各守一端物理按压键，先后停表互不剧透，均停表后同步开闸亮出双针决胜；双人热点 5 轮同靶对决！",
        ),
        GameDefinition(
            id = ID_EMBERSTORM,
            name = "余烬守夜",
            icon = "🔥",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.ARCADE,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "2D 弹幕生存肉鸽：三选一超武进化，支持同屏双人与双机实时合作联机",
            rules = "2D XY 平面弹幕生存肉鸽！拖动摇杆 360° 灵活走位躲避弹幕，搭配带无敌帧的冲刺闪避；击杀怪潮拾取经验晶石，升级三选一构筑 6 种主动武器 + 6 种被动强化与 3 种金色【超武进化】（千刃风暴 / 太阳圣环 / 天罚雷域），每 60 秒迎战弹幕巨像 Boss！同屏双人支持「合作互救」与「比存活时间」；双人热点支持两台设备各自全屏、同场实时合作清怪并互救打 Boss！",
        ),
        GameDefinition(
            id = ID_ASHCRYPT,
            name = "灰烬地牢",
            icon = "⚔️",
            modes = setOf(GameMode.SINGLE, GameMode.LOCAL_2P, GameMode.LAN_2P),
            category = GameCategory.ARCADE,
            minPlayers = 1,
            maxPlayers = 2,
            summary = "2D 轻类魂地牢闯关肉鸽：精力翻滚、6 把武器捡装，支持同屏与双机同房实时联机",
            rules = "2D 俯视角轻类魂随机地牢闯关！深入 3 大主题地牢层（枯骨地窖 → 熔炉回廊 → 灰烬王座），每层串联战斗房、武器宝库、余烬篝火与守层 Boss。观察敌人红光前摇，把握精力条翻滚躲招（完美闪避触发短子弹时间与必暴反击！）；探索拾取 6 把手感迥异的武器（双武器槽一键切换）、8 种强力遗物与原素红药瓶！支持独狼、携 AI 伴灵、同屏双人与双人热点同房实时合作打 Boss！",
        ),
    )

    /** 把历史数据中的旧 gameId 归一化为当前目录 id。 */
    fun normalizeId(id: String): String = if (id == LEGACY_ID_2048_RACE) ID_2048 else id

    private val engines: Map<String, PlayFunGameEngine> by lazy {
        mapOf(
            ID_2048 to TwentyFortyEightEngine(definitions.first { it.id == ID_2048 }),
            ID_XIANGQI to XiangqiEngine(definitions.first { it.id == ID_XIANGQI }),
            ID_GOMOKU to GomokuEngine(definitions.first { it.id == ID_GOMOKU }),
            ID_MINESWEEPER to MinesweeperEngine(definitions.first { it.id == ID_MINESWEEPER }),
            ID_SPIDER to SpiderSolitaireEngine(definitions.first { it.id == ID_SPIDER }),
            ID_REDACTED to RedactedGameEngine(definitions.first { it.id == ID_REDACTED }),
            ID_AIRHOCKEY to AirHockeyEngine(definitions.first { it.id == ID_AIRHOCKEY }),
            ID_QUORIDOR to QuoridorEngine(definitions.first { it.id == ID_QUORIDOR }),
            ID_BATTLESHIP to BattleshipEngine(definitions.first { it.id == ID_BATTLESHIP }),
            ID_OTHELLO to OthelloEngine(definitions.first { it.id == ID_OTHELLO }),
            ID_PATCHWORK to PatchworkEngine(definitions.first { it.id == ID_PATCHWORK }),
            ID_CODENAMES to CodenamesEngine(definitions.first { it.id == ID_CODENAMES }),
            ID_DUELARENA to DuelArenaEngine(definitions.first { it.id == ID_DUELARENA }),
            ID_COOPLABYRINTH to CoopLabyrinthEngine(definitions.first { it.id == ID_COOPLABYRINTH }),
            ID_BILLIARDS to BilliardsEngine(definitions.first { it.id == ID_BILLIARDS }),
            ID_BATTLELINE to BattleLineEngine(definitions.first { it.id == ID_BATTLELINE }),
            ID_GLAZETILE to GlazeTileEngine(definitions.first { it.id == ID_GLAZETILE }),
            ID_ARTILLERY to ArtilleryEngine(definitions.first { it.id == ID_ARTILLERY }),
            ID_LIGHTCYCLE to LightcycleEngine(definitions.first { it.id == ID_LIGHTCYCLE }),
            ID_DOTSANDBOXES to DotsAndBoxesEngine(definitions.first { it.id == ID_DOTSANDBOXES }),
            ID_TURTLESOUP to TurtleSoupEngine(definitions.first { it.id == ID_TURTLESOUP }),
            ID_MANCALA to MancalaEngine(definitions.first { it.id == ID_MANCALA }),
            ID_YAHTZEE to YahtzeeEngine(definitions.first { it.id == ID_YAHTZEE }),
            ID_LOSTCITIES to LostCitiesEngine(definitions.first { it.id == ID_LOSTCITIES }),
            ID_SPLENDOR to SplendorEngine(definitions.first { it.id == ID_SPLENDOR }),
            ID_CHESS to ChessEngine(definitions.first { it.id == ID_CHESS }),
            ID_DRAWGUESS to DrawGuessEngine(definitions.first { it.id == ID_DRAWGUESS }),
            ID_BLINDCLOCK to BlindClockEngine(definitions.first { it.id == ID_BLINDCLOCK }),
            ID_EMBERSTORM to EmberstormEngine(definitions.first { it.id == ID_EMBERSTORM }),
            ID_ASHCRYPT to AshcryptEngine(definitions.first { it.id == ID_ASHCRYPT }),
        )
    }

    fun find(id: String): GameDefinition? = definitions.firstOrNull { it.id == normalizeId(id) }

    fun engine(id: String): PlayFunGameEngine? = engines[normalizeId(id)]
}
