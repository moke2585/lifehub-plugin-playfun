# CLAUDE.md — 玩趣插件

本文件供 AI 助手快速理解本仓库。开始前同时阅读 `README.md` 与宿主 [CLAUDE.md](https://github.com/moke2585/lifehub/blob/main/CLAUDE.md)。

## 项目定位

LifeHub 第一方小游戏合集插件，以独立 headless APK 分发。宿主渲染声明式页面与 `motionBoard` 动效舞台，插件通过 `ContentProvider` 提供 manifest、页面、action、data、`lanEvent` 与备份。

- 插件 ID / APK 包名：`com.lifehub.plugin.playfun`
- Provider authority：`com.lifehub.plugin.playfun.provider`
- 版本 1.0.0（versionCode 1），数据 schema 1
- 页面 6：`hub` / `game_detail` / `lobby` / `play` / `history` / `settings`
- 能力：`ui.action`、`storage.private`、`network.lan`
- APK 协议 v2（`lanEvent` 为可选回调方法）

## 模块与关键文件

| 路径 | 作用 |
|---|---|
| `build.gradle.kts` | `:plugins:playfun` 共享库（Kotlin / Android library） |
| `src/main/java/com/lifehub/plugins/playfun/GameModels.kt` | 玩法枚举、`GameDefinition`、`HistoryRecord`、`GameStateEnvelope`、设置 / 房间模型与 LAN 桥接接口 |
| `src/main/java/com/lifehub/plugins/playfun/GameCatalog.kt` | 大厅目录与引擎注册表 |
| `src/main/java/com/lifehub/plugins/playfun/TwentyFortyEight.kt` | 共享 2048 内核（稳定方块 id、合并标记、1 步撤销、确定性随机序列） |
| `src/main/java/com/lifehub/plugins/playfun/PlayFunStore.kt` | `settings` / `history` / `active_sessions` 集合读写 |
| `src/main/java/com/lifehub/plugins/playfun/PlayFunLan.kt` | 双人热点房间与竞速状态机（hello / welcome / start / progress，超时与掉线结算） |
| `src/main/java/com/lifehub/plugins/playfun/PlayFunPlugin.kt` | `PluginModule` 入口、22 个 action handler 与 6 个数据源 |
| `src/main/assets/plugins/com.lifehub.plugin.playfun/manifest.json` | manifest 与 6 个双轨页面声明 |
| `src/main/assets/plugins/com.lifehub.plugin.playfun/pages-v2/*.json` | 声明式页面源文件（v2） |
| `src/main/assets/plugins/com.lifehub.plugin.playfun/pages/*.json` | 由宿主 `tools/generate_v1_pages.py` 生成，不要手工编辑 |
| `src/test/java/com/lifehub/plugins/playfun/` | 引擎、插件流程、LAN 与包自检测试 |
| `apk/src/main/java/com/lifehub/plugin/playfun/apk/PlayFunApkProvider.kt` | provider 方法分发（含 `lanEvent`） |
| `apk/src/main/java/com/lifehub/plugin/playfun/apk/ContentResolverLanBridge.kt` | 通过宿主 ContentProvider 调用 `lanHostStart` / `lanClientJoin` / `lanSend` 等 |
| `apk/src/main/java/com/lifehub/plugin/playfun/apk/PlayFunApkStorage.kt` | 插件自有 SQLite + 快照导入导出 |

## 数据模型要点

- `GameStateEnvelope.boardJson` 存引擎私有棋盘（2048 为 `BoardState(tiles, spawnCount, revision)`）；`undoJson` 存一步撤销快照。
- 2048 方块 id 一局内自增稳定；合并保留目标块 id 并标 `merged=true`，新生成块标 `spawned=true`；`revision` 每次变化递增（撤销也递增）驱动宿主脉冲动画。
- `GameCatalog.definitions` 是唯一游戏目录；新增游戏实现 `PlayFunGameEngine` 并登记，不需要改页面。
- `PlayFunRuntime.lan` 由 APK provider 注入 `ContentResolverLanBridge`；单测替换为内存桥接。`PlayFunRuntime.clock` / `seedGenerator` 供确定性测试。

## 联机协议（宿主 network.lan 之上）

- 客户端连上后发送 `hello{name}`；房主收到后回复 `welcome{name}` 并记录对手 / 准备状态；房主连接事件也会发 `welcome`。
- 房主开始对局生成 seed 并发送 `start{gameId, seed, startedAt}`；客户端落盘 `active_sessions/lan_game` 后进入对局。
- 每次有效滑动发送 `progress{score, maxTile, finished, reason}`；`reason` 取 `target`（先合出 512）/ `timeout`（3 分钟总分）/ `blocked`（棋盘锁死）/ `end`（主动结束）/ `opponent_left`（对手掉线）。
- 收到对手 `finished=true`：`timeout` 按总分判胜平负；`blocked` / `end` 判我方胜；其余（目标达成）判我方负。

## 页面与双轨

- `hub` 使用 `cardList` 自动投影；`game_detail` / `lobby` / `history` 仅用 v1 兼容节点自动投影；`play`（`motionBoard`）与 `settings`（`switch`）在 v2 中附带 `x-v1` 覆盖块。
- 修改 `pages-v2/` 后，在宿主同级目录运行宿主脚本重新生成 `pages/`，再跑 `.\gradlew.bat testDebugUnitTest` 校验双轨字段 / 数据源 / 动作契约一致。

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
