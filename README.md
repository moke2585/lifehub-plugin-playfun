# 玩趣（PlayFun）

LifeHub 第一方小游戏合集插件，以独立 headless APK 分发。工具/大厅/历史页由宿主 Jetpack Compose 声明式渲染，棋盘、街机物理与桌面推理玩法采用宿主 `motionBoard` 动效舞台与离线沙箱 `webStage` 渲染，插件通过 `ContentProvider` 提供 manifest、页面、action、data、`lanEvent` 与备份。

- 插件 ID / APK 包名：`com.lifehub.plugin.playfun`
- Provider authority：`com.lifehub.plugin.playfun.provider`
- 版本：`1.3.1`（`versionCode 5`） · 数据 schema 1 · `minHostVersion 17`
- 页面：**43 页**（纯 v2 单轨 `pages/*.json`）
- 能力：`ui.action`、`storage.private`、`network.lan`（仅双人热点联机调用）、`device.scan`（仅扫码加入房间时调用宿主内置扫码页）
- APK 协议 v2（支持 `lanEvent` 联机事件回调）

## 收录游戏总览（共 30 款 · 28 款支持双人游玩）

大厅按「一款游戏一张卡片」展示，支持按人数（全部 / 单人 / 同屏双人 / 双人热点）与类型筛选，筛选条件持久化；存在未完成对局时顶部展示「继续未完成」入口。

### 棋牌与桌游策略（13 款）
| 游戏 | ID | 模式 | 核心玩法亮点 |
|---|---|---|---|
| 中国象棋 | `xiangqi` | 单人 AI / 双人热点 | 9×10 楚河汉界，完整走子与将死规则、浅层搜索 AI 与回合制联机 |
| 国际象棋 | `chess` | 单人 3 档 AI / 同屏双人 / 双人热点 | 8×8 实木雕框 + Staunton 矢量棋子，完整 FIDE 易位/过路兵/四选一升变/将死与和棋判定、休闲/标准/进阶 Alpha-Beta AI |
| 五子棋 | `gomoku` | 单人 AI / 双人热点 | 12×12 星位棋盘，攻防启发式 AI 与回合制联机 |
| 步步为营 | `quoridor` | 单人 AI / 同屏双人 / 双人热点 | 9×9 胡桃木迷宫棋，BFS 最短路连通性校验与 10 块挡板博弈 |
| 黑白棋 | `othello` | 单人 AI / 同屏双人 / 双人热点 | 8×8 墨绿绒布翻转棋，角点与行动力权重 AI |
| 拼布对决 | `patchwork` | 单人 AI / 同屏双人 / 双人热点 | 7×7 手工亚麻拼布毯，时间轨落后先动与纽扣经济博弈 |
| 琉璃花砖 | `glazetile` | 单人 AI / 同屏双人 / 双人热点 | 改编自《Azul》，5 色烤釉花砖工坊拿砖互卡与 5×5 连片计分 |
| 手绘点格棋 | `dotsandboxes` | 单人 AI / 同屏双人 / 双人热点 | 4×4 / 5×5 / 6×6 手账纸笔圈地，围格连走与残局最小链牺牲 AI |
| 九线奇兵 | `battleline` | 单人 AI / 同屏双人 / 双人热点 | 改编自《Battle Line》，54 张部队牌 + 6 张战术牌争夺 9 座界碑，支持数学证明必胜夺旗 |
| 宝石播棋 | `mancala` | 单人 AI / 同屏双人 / 双人热点 | 经典 Kalah 6+1 实木宝石播棋，末粒入库连走、空槽截胡与终局扫尾，自适应横竖双盘面 |
| 快艇骰子 | `yahtzee` | 单人 AI / 同屏双人 / 双人热点 | 经典 13 项手写计分栏 + 祖母绿骰盘，锁定重掷凑顺子葫芦、上区满 63 奖 +35 与 50 分快艇 |
| 失落之城 | `lostcities` | 单人 AI / 同屏双人 / 双人热点 | 改编自《Lost Cities》，5 条探险路线 60 张牌递增出牌、投资翻倍、同屏防偷瞄交接与热点联机严格手牌隔离 |
| 宝石商途 | `splendor` | 单人 AI / 同屏双人 / 双人热点 | 改编自《璀璨宝石》，5 色宝石筹码 + 黄金百搭、54 张三阶发展卡永久折扣与 8 位贵族抢 15 声望 |

### 推理解谜与情景剧本（6 款）
| 游戏 | ID | 模式 | 核心玩法亮点 |
|---|---|---|---|
| 铁甲海战 | `battleship` | 单人 AI / 双人热点 | 10×10 复古声呐海图，5 艘战舰秘密布阵、命中连击、概率热力图 AI 与双人零泄露联机 |
| 涂黑档案 | `redacted` | 单人 / 双人热点 | 8 起黑色悬疑双盲剧本杀：64 件专属可视化证物（`exhibits.js`）、双盲传真与信号灯、软木墙拉红线击破矛盾、3D 机密卷宗（`bookReader`）与三项正式起诉 |
| 深夜海龟汤 | `turtlesoup` | 单人 / 同屏双人 / 双人热点 | 20 碗经典与原创情境猜谜：午夜胡桃木书桌信笺界面、可点击高亮关键词与自由提问同义词引擎、3 块拼图与三步破汤推演；同屏防偷瞄汤底抽屉；热点联机严格在引擎层脱敏隐藏汤底，支持破汤互换汤主 |
| 你画我猜 | `drawguess` | 单人 AI / 同屏双人 / 双人热点 | 实木素描本 + 8 色水彩笔盒，120 精选中文词库与 32 幅单人 AI 逐笔矢量手绘抢答；同屏防偷瞄选词与按住偷看密封条；双人热点实时同步每一笔且猜词手端引擎层严格脱敏 |
| 秘密代号 | `codenames` | 单人 AI / 同屏双人 / 双人热点 | 5×5 双人合作非对称密钥词联推理，9 轮找出 15 名特工并避开杀手 |
| 扫雷 | `minesweeper` | 单人 | 9×9 / 10 颗地雷，首击 3×3 安全区、BFS 空白连片展开与数字快扫（Chording） |

### 益智、卡牌与平台协作（3 款）
| 游戏 | ID | 模式 | 核心玩法亮点 |
|---|---|---|---|
| 2048 | `2048` | 单人 / 双人热点 | 3×3 / 4×4 / 5×5 / 6×6 独立存档与最高分，同种子双人热点 512 竞速 / 3 分钟限时比总分 |
| 蜘蛛纸牌 | `spider` | 单人 | 单花色 ♠ 8 列 104 张，支持 60fps 整叠子栈跟手拖拽与自动收牌 |
| 冰火双子迷宫 | `cooplabyrinth` | 单人双控 / 同屏双人 | 10 关 60Hz 重力物理多层古神殿：Q 版手绘冰火精灵贴图、一键切换角色、熔岩/深水/毒沼机关、木箱垫脚与填池浮桥、拉杆升降梯 |

### 街机物理、同屏竞技与 2D 肉鸽（8 款）
| 游戏 | ID | 模式 | 核心玩法亮点 |
|---|---|---|---|
| 桌上冰球 | `airhockey` | 单人 3 档 AI / 同屏双人 | 60fps 多点触控面对面冰球台，圆弧导轨防卡角设计 + 新手 / 街机 / 大师 3 档 AI |
| 复古桌球 | `billiards` | 单人 AI / 同屏双人 / 双人热点 | 美式标准 8 球物理台球：祖母绿毛呢桌面、假想球瞄准折射引导、拉杆蓄力、全花分组与几何 AI |
| 风向炮台 | `artillery` | 单人 AI / 同屏双人 / 双人热点 | 可破坏地形海岛抛物线对轰：实时风速风向、4 种特种炮弹、炸塌陆地推敌坠海与弹道试算 AI |
| 光轨竞速 | `lightcycle` | 单人 BFS AI / 同屏双人 | 40×30 双键零误触光轨围杀 + 吞噬成长双模式，含破壁护盾、加速道具与 BFS 领地 AI |
| 双人微操合集 | `duelarena` | 单人 AI / 同屏双人 | 面对面五局三胜快节奏聚会小局：西部枪手、极速拔河、坦克弹射、抢分拍手 |
| 盲表读秒 | `blindclock` | 单人 / 同屏双人 / 双人热点 | 黄铜机械停表心算读秒：0.6s/0s 合拢双开盲闸并静音，毫秒级（0.001s）误差与 S+ 评定；支持同屏互不剧透抢停与双人热点 5 轮同靶对决 |
| 余烬守夜 | `emberstorm` | 单人 / 同屏双人 / 双人热点 | 2D XY 平面弹幕生存肉鸽：定制手绘遗迹石板纹理，6 主动 + 6 被动 + 3 金色超武进化 + 60s 巨像弹幕 Boss，支持同屏合作/比存活与双机同房实时合作联机 |
| 灰烬地牢 | `ashcrypt` | 单人 / 同屏双人 / 双人热点 | 2D 俯视角轻类魂随机地牢肉鸽：3 大主题层、红光前摇预警、精力条翻滚无敌帧与完美闪避子弹时间、6 武器/8 遗物/原素瓶，支持独狼、AI 伴灵、同屏双人与双机同房实时合作打 Boss |

## 联机与数据

- **双人热点联机（`network.lan`）**：
  - 房主创建房间展示局域网/热点 IP 与端口及二维码（`qrCode`），对手可扫码（`device.scan`）或手输加入；
  - 2048 走 `RACE` 模式同步同种子进度；象棋、国际象棋、五子棋、步步为营、海战、黑白棋、拼布、秘密代号、涂黑档案、桌球、九线奇兵、琉璃花砖、风向炮台、点格棋、深夜海龟汤、宝石播棋、快艇骰子、失落之城、宝石商途均走 `TURN_BASED` 增量指令同步，非对称游戏（涂黑档案 / 秘密代号 / 铁甲海战 / 深夜海龟汤 / 失落之城）严格在引擎层按 `localSide` 脱敏，客户端拿不到未揭晓秘密数据。
- **数据集合（私有 SQLite `lifehub_playfun_plugin.db`，纳入宿主统一快照备份）**：
  - `settings`：昵称、动效偏好、大厅/历史筛选条件、2048 规格偏好等；
  - `history`：按对局粒度记录模式、胜负、得分/最大块、步数、时长、对手与 `statsKey`；
  - `active_sessions`：未完成单人/同屏/联机对局存档，支持退出自动保存与续玩。

## 构建、测试与多层级无头审计

本仓库独立构建（ADR-0016），通过 Maven 构件依赖宿主发布的插件 SDK（`lifehubSdkVersion`）：

```powershell
# 1. 全量单元测试 + 包契约自检 + 第 5 层自博弈/关卡/双盲审计 + 第 5.5 层 AI/关卡难度评估
.\gradlew.bat :testDebugUnitTest --no-daemon --max-workers=1

# 2. 单独运行开发期难度与平衡评估器（生成 build/reports/playfun-*-difficulty.md）
.\gradlew.bat :testDebugUnitTest `
  --tests "com.lifehub.plugins.playfun.AiDifficultyBenchmarkTest" `
  --tests "com.lifehub.plugins.playfun.LevelAndPuzzleDifficultyTest" `
  --no-daemon --max-workers=1

# 3. 构建调试 APK（产物：apk/build/outputs/apk/debug/playfun-apk-debug.apk）
.\gradlew.bat :plugins:playfun-apk:assembleDebug --no-daemon --max-workers=1
```

配合宿主仓库 `tools/webstage-dev/` 可在电脑端秒级完成 WebStage 三端巡检、美术品质与 JS 物理 AI 平衡审计（详见宿主 `tools/webstage-dev/README.md`）：

```powershell
# 三端视口自动化巡检（支持 --only turtlesoup,cooplabyrinth）
node ..\lifehub\tools\webstage-dev\audit.mjs --assets src\main\assets\plugins\com.lifehub.plugin.playfun

# 100 分制美术资源与反 AI 味品质审计
node ..\lifehub\tools\webstage-dev\art-audit.mjs --assets src\main\assets\plugins\com.lifehub.plugin.playfun

# 5 款 JS 物理/实时 AI 500× 倍速平衡仿真
node ..\lifehub\tools\webstage-dev\balance-audit.mjs --assets src\main\assets\plugins\com.lifehub.plugin.playfun --out build\reports
```

## 隐私与发布

- `network.lan` 仅用于局域网/热点双人联机，插件不声明 `INTERNET`，不向外部服务器上传数据。
- 发布前确保 `manifest.json` 的 `version` 与 `apk/build.gradle.kts` 的 `versionName` 一致并提升 `versionCode`；推送 `v*` 标签运行 `.github/workflows/release.yml` 自动构建、验签并由索引仓库扫描签名。
