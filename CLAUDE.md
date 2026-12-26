# CLAUDE.md — 玩趣插件

本文件供 AI 助手快速理解本仓库。开始前同时阅读 `README.md` 与宿主 [CLAUDE.md](https://github.com/moke2585/lifehub/blob/main/CLAUDE.md)。

## 项目定位

LifeHub 第一方小游戏合集插件，以独立 headless APK 分发。宿主渲染声明式页面与 `motionBoard` 动效舞台，插件通过 `ContentProvider` 提供 manifest、页面、action、data、`lanEvent` 与备份。

- 插件 ID / APK 包名：`com.lifehub.plugin.playfun`
- Provider authority：`com.lifehub.plugin.playfun.provider`
- 版本 1.2.0（versionCode 3），数据 schema 1
- 页面 15（纯 v2 单轨 `pages/*.json`）：`hub` / `game_detail` / `board_detail` / `single_detail` / `lobby` / `play` / `play_options` / `xiangqi_play` / `gomoku_play` / `minesweeper_play` / `spider_play` / `redacted_play` / `board_options` / `history` / `settings`
- 能力：`ui.action`、`storage.private`、`device.scan`、`network.lan`
- APK 协议 v2（`lanEvent` 为可选回调方法）

## 模块与关键文件

| 路径 | 作用 |
|---|---|
| `build.gradle.kts` | `:plugins:playfun` 共享库（Kotlin / Android library） |
| `src/main/java/com/lifehub/plugins/playfun/GameModels.kt` | 玩法枚举、`GameDefinition`、`HistoryRecord`、`GameStateEnvelope`、设置 / 房间模型与 LAN 桥接接口 |
| `src/main/java/com/lifehub/plugins/playfun/GameCatalog.kt` | 大厅目录与引擎注册表 |
| `src/main/java/com/lifehub/plugins/playfun/TwentyFortyEight.kt` | 共享 2048 内核（稳定方块 id、合并标记、1 步撤销、确定性随机序列） |
| `src/main/java/com/lifehub/plugins/playfun/Xiangqi.kt` | 中国象棋引擎（完整走子规则、将军 / 将死判定、浅层 AI、撤销、回合制联机 token） |
| `src/main/java/com/lifehub/plugins/playfun/Gomoku.kt` | 五子棋引擎（12×12 落子、五连判定、攻防启发式 AI、撤销、回合制联机 token） |
| `src/main/java/com/lifehub/plugins/playfun/Minesweeper.kt` | 扫雷引擎（9×9 排雷、首击安全 BFS、插旗切换、数字快扫与撤销） |
| `src/main/java/com/lifehub/plugins/playfun/SpiderSolitaire.kt` | 蜘蛛纸牌引擎（8 列 104 张单花色 ♠、扑克牌贴图、整叠子栈拖拽与自动收牌） |
| `src/main/java/com/lifehub/plugins/playfun/RedactedGame.kt` | 《涂黑档案》剧本杀引擎（4 宗手工案卷、黑条解密归档、自动矛盾标红、双人非对称权限同步） |
| `src/main/java/com/lifehub/plugins/playfun/PlayFunStore.kt` | `settings` / `history` / `active_sessions` 集合读写 |
| `src/main/java/com/lifehub/plugins/playfun/PlayFunLan.kt` | 双人热点房间与竞速状态机（hello / welcome / start / progress，超时与掉线结算） |
| `src/main/java/com/lifehub/plugins/playfun/PlayFunPlugin.kt` | `PluginModule` 入口、action handler 与数据源 |
| `src/main/assets/plugins/com.lifehub.plugin.playfun/manifest.json` | manifest 与 15 个纯 v2 单轨页面声明 |
| `src/main/assets/plugins/com.lifehub.plugin.playfun/pages/*.json` | 声明式页面唯一源文件（`schemaVersion: 2`） |
| `src/test/java/com/lifehub/plugins/playfun/` | 引擎、插件流程、LAN 与包自检测试 |
| `apk/src/main/java/com/lifehub/plugin/playfun/apk/PlayFunApkProvider.kt` | provider 方法分发（含 `lanEvent`） |
| `apk/src/main/java/com/lifehub/plugin/playfun/apk/ContentResolverLanBridge.kt` | 通过宿主 ContentProvider 调用 `lanHostStart` / `lanClientJoin` / `lanSend` 等 |
| `apk/src/main/java/com/lifehub/plugin/playfun/apk/PlayFunApkStorage.kt` | 插件自有 SQLite + 快照导入导出 |

## 数据模型要点

- `GameStateEnvelope.boardJson` 存引擎私有棋盘（2048 为 `BoardState(tiles, spawnCount, revision)`；象棋为 `XiangqiBoardState(cells, ids, turn, selected, lastFrom, lastTo, outcome, revision)`；五子棋为 `GomokuBoardState(cells, turn, lastCell, winCells, outcome, revision)`）；`undoJson` 存一步撤销快照；`localSide` 记录本机执方（0 先手 / 1 后手）。
- 2048 方块 / 象棋棋子 id 一局内稳定；合并 / 吃子后目标元素沿用原 id 并标 `merged=true`，新生成元素标 `spawned=true`；`revision` 每次变化递增（选中、撤销也递增）驱动宿主动画。
- `GameCatalog.definitions` 是唯一游戏目录；当前注册 `2048`、`中国象棋`、`五子棋`，均同时支持 `SINGLE` 与 `LAN_2P`；新增游戏实现 `PlayFunGameEngine` 并登记。
- `PlayFunRuntime.lan` 由 APK provider 注入 `ContentResolverLanBridge`；单测替换为内存桥接。`PlayFunRuntime.clock` / `seedGenerator` 供确定性测试。

## 联机协议（宿主 network.lan 之上）

- 客户端连上后发送 `hello{name}`；房主收到后回复 `welcome{name}` 并记录对手 / 准备状态；房主连接事件也会发 `welcome`；`welcome` / `start` 携带棋盘规格或游戏 id。
- 房主开始对局生成 seed 并发送 `start{gameId, seed, startedAt, boardSize}`；客户端落盘 `active_sessions/lan_game`（回合制棋盘游戏 `localSide=1`）后进入对应 `*_play` 页。
- 2048（`RACE`）：每次有效滑动发送 `progress{score, maxTile, finished, reason}`；`reason` 取 `target`（先合出 512）/ `timeout`（3 分钟总分）/ `blocked`（棋盘锁死）/ `end`（主动结束）/ `opponent_left`（对手掉线）。收到对手 `finished=true`：`timeout` 按总分判胜平负；`blocked` / `end` 判我方胜；其余（目标达成）判我方负。
- 象棋 / 五子棋（`TURN_BASED`）：每次有效走子 / 落子发送 `move{move}`（象棋 `r1,c1,r2,c2`，五子棋 `r,c`）；对手 `applyRemoteMove` 重放同一 token 并在本地判定胜负，双方各自按本机视角写历史（不走 `progress`、不限时、联机不可撤销）。对手掉线 / 房主结束房间时未完成一方判胜。

## 页面结构（纯 v2 单轨）

- 所有页面统一采用 `schemaVersion: 2` 单轨，直接编辑 `pages/*.json` 即可，不再维护 `pages-v2/` 与 `x-v1` 覆盖块。
- 修改页面后运行 `.\gradlew.bat testDebugUnitTest` 校验 manifest、schema、动作引用与资源预算。

## 构建与测试

```powershell
.\gradlew.bat testDebugUnitTest      # 单元测试 + 包自检
.\gradlew.bat :plugins:playfun-apk:assembleDebug
```

## 约定与陷阱

- 不要在插件里引入宿主 Compose、市场、备份管理器或第三方网络库。
- 不要直接读写其他插件或宿主数据库；一切走 `PluginStorage`。
- `network.lan` 只在联机房间 / 对局动作中调用；单人游戏与历史不依赖该能力。
- 时间一律存毫秒时间戳；历史时长存秒。
- 不在日志或错误文案中打印完整棋盘或敏感信息。

## 提交格式

```text
[feat]: 新增 2048 单人玩法
[fix]: 修复竞速超时结算比分
[docs]: 更新联机协议说明
```
