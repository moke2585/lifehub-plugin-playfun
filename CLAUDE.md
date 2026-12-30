# CLAUDE.md — 玩趣插件

本文件供 AI 助手快速理解本仓库。开始前同时阅读 `README.md`、工作区根目录 `../design.md` 与宿主 `../lifehub/CLAUDE.md`。

## 项目定位

LifeHub 第一方小游戏合集插件，以独立 headless APK 分发。大厅/详情/历史/设置采用宿主 Jetpack Compose 声明式纯 v2 页面，对局舞台按玩法分别使用 `motionBoard`（动效舞台）、`bookReader`（3D 机密卷宗）与离线沙箱 `webStage`。

- 插件 ID / APK 包名：`com.lifehub.plugin.playfun`
- Provider authority：`com.lifehub.plugin.playfun.provider`
- 版本 `1.3.1`（`versionCode 5`） · 数据 schema 1 · `minHostVersion 17`
- 页面：**43 页**（纯 v2 单轨 `pages/*.json`）
- 收录游戏：**30 款**（28 款支持同屏或热点双人）：`2048`、`xiangqi`、`gomoku`、`minesweeper`、`spider`、`redacted`、`airhockey`、`quoridor`、`battleship`、`othello`、`patchwork`、`codenames`、`duelarena`、`cooplabyrinth`、`billiards`、`battleline`、`glazetile`、`artillery`、`lightcycle`、`dotsandboxes`、`turtlesoup`、`mancala`、`yahtzee`、`lostcities`、`splendor`、`chess`、`drawguess`、`blindclock`、`emberstorm`、`ashcrypt`
- 能力：`ui.action`、`storage.private`、`device.scan`、`network.lan`
- APK 协议 v2（支持 `lanEvent` 联机回调）

## 模块与关键文件

| 路径 | 作用 |
|---|---|
| `src/main/java/com/lifehub/plugins/playfun/GameModels.kt` | 玩法枚举（`SINGLE` / `LOCAL_2P` / `LAN_2P`）、`GameDefinition`、`HistoryRecord`、`GameStateEnvelope`、LAN 桥接接口 |
| `src/main/java/com/lifehub/plugins/playfun/GameCatalog.kt` | 30 款游戏唯一目录与 `PlayFunGameEngine` 注册表 |
| `src/main/java/com/lifehub/plugins/playfun/PlayFunPlugin.kt` | `PluginModule` 入口、页面路由（`playPageId` / `detailPageId`）、动作与数据源分发 |
| `src/main/java/com/lifehub/plugins/playfun/PlayFunLan.kt` | 双人热点房间与 `RACE` / `TURN_BASED` 同步状态机 |
| `src/main/java/com/lifehub/plugins/playfun/PlayFunStore.kt` | `settings` / `history` / `active_sessions` 集合读写 |
| `src/main/java/com/lifehub/plugins/playfun/*.kt` | 26 款玩法引擎（策略棋牌、经典桌游、推理剧本杀、海龟汤、街机物理等） |
| `src/main/assets/plugins/com.lifehub.plugin.playfun/manifest.json` | manifest 与 39 个纯 v2 页面声明 |
| `src/main/assets/plugins/com.lifehub.plugin.playfun/pages/*.json` | 39 个声明式页面唯一源文件（`schemaVersion: 2`） |
| `src/main/assets/plugins/com.lifehub.plugin.playfun/web/*/` | 各游戏离线沙箱 `webStage` 舞台（含 `cooplabyrinth/engine.js`、`redacted/exhibits.js`、`turtlesoup/stories.js`、`splendor/cards.js`） |
| `src/main/assets/plugins/com.lifehub.plugin.playfun/art/` | 棋盘、棋子、材质贴图、Q 版精灵与徽章资产（须严守宿主 `PluginArtLimits`：单文件 ≤ 512 KiB、全目录 ≤ 1536 KiB） |
| `src/test/java/com/lifehub/plugins/playfun/` | 全量引擎测试、第 5 层自博弈/关卡求解/双盲审计测试、第 5.5 层 AI 与关卡难度评估器、包契约自检 |

## 架构与数据边界要点

- **单一事实来源**：`GameCatalog.definitions` 登记全部游戏；新增游戏实现 `PlayFunGameEngine` 后同步注册 `GameCatalog`、`PlayFunPlugin.playPageId`、`manifest.json`、`pages/history.json` 与对应单测。
- **非对称联机严格脱敏**：`RedactedGame`、`Codenames`、`Battleship`、`TurtleSoup`、`LostCities` 在 `extraFieldValues` / `webPayload` 中严格按 `localSide` 隔离秘密信息；前端静态脚本（如 `web/turtlesoup/stories.js`）**绝不内嵌汤底或答案**。
- **载荷限额**：`fieldValues` 单字段受 `PluginDataLimits.MAX_TEXT_LENGTH = 500` 约束，长日志需分片（如 `ts_log_0..N`）或改走 `PluginDataResult.webPayload`（上限 256 KiB UTF-8 JSON）。
- **页面结构（纯 v2 单轨）**：直接编辑 `pages/*.json`（`schemaVersion: 2`），不再维护 `pages-v2/` 与 `x-v1`。

## 构建、测试与多层级审计

```powershell
# 全量单测 + 契约校验 + 第 5 层玩法审计 + 第 5.5 层难度评估
.\gradlew.bat :testDebugUnitTest --no-daemon --max-workers=1

# 单独运行 AI / 关卡难度评估器（报告输出至 build/reports/playfun-*-difficulty.md）
.\gradlew.bat :testDebugUnitTest `
  --tests "com.lifehub.plugins.playfun.AiDifficultyBenchmarkTest" `
  --tests "com.lifehub.plugins.playfun.LevelAndPuzzleDifficultyTest" `
  --no-daemon --max-workers=1

# 构建调试 APK
.\gradlew.bat :plugins:playfun-apk:assembleDebug --no-daemon --max-workers=1
```

修改任何 `web/*/` 舞台后，务必运行宿主工具链三件套（详见 `../lifehub/tools/webstage-dev/README.md`）：
- `audit.mjs --only <game>`（手机/平板三视口功能与布局 0 Error 巡检）
- `art-audit.mjs --only <game>`（100 分制对比度 / 反 AI 味 / 材质 / 资产审计）
- `balance-audit.mjs`（5 款 JS 物理/实时 AI 平衡仿真）

## 约定与陷阱

- 不要在插件里引入宿主 Compose、市场、备份管理器或第三方网络库；`network.lan` 仅限联机房间与对局调用。
- 严格遵守根目录 `../design.md` 的反 AI 味与物理材质规范，禁止用廉价霓虹发光或大段 Emoji 替代手绘贴图/SVG。
- 时间一律存毫秒时间戳；历史时长存秒；不在日志或错误文案中打印完整棋盘或敏感内容。

## 提交格式

```text
[feat]: 新增深夜海龟汤双人非对称推理玩法
[fix]: 修复涂黑档案联机错配信用分同步
[test]: 新增全量 AI 与关卡难度评估套件
[docs]: 更新 21 款游戏目录与多层级测试文档
```
