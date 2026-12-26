# 玩趣（PlayFun）

LifeHub 第一方小游戏合集插件，以独立 headless APK 分发。宿主渲染声明式页面与动效舞台，插件通过 `ContentProvider` 提供 manifest、页面、action、data、lanEvent 与备份。

- 插件 ID / APK 包名：`com.lifehub.plugin.playfun`
- Provider authority：`com.lifehub.plugin.playfun.provider`
- 版本 1.2.0（versionCode 3），数据 schema 1
- 页面 15（纯 v2 单轨 `pages/*.json`）：`hub` / `game_detail` / `board_detail` / `single_detail` / `lobby` / `play` / `play_options` / `xiangqi_play` / `gomoku_play` / `minesweeper_play` / `spider_play` / `redacted_play` / `board_options` / `history` / `settings`
- 能力：`ui.action`、`storage.private`、`network.lan`（仅双人联机调用）、`device.scan`（仅扫码加入房间时调用宿主内置扫码页）
- APK 协议 v2（支持 `lanEvent` 联机事件回调）

## 功能

- **大厅**：一款游戏只占一张卡片，共收录 **6 款游戏**（`2048` 益智、`中国象棋` / `五子棋` 棋盘、`扫雷` / `涂黑档案` 推理、`蜘蛛纸牌` 卡牌）；顶部只放跨游戏通用指标（玩过 X 款 / 总场次 X 局 / 最近玩）；按人数（全部 / 单人 / 双人热点）与类型筛选，筛选条件持久化并局部刷新；存在未完成对局时在列表顶部显示「继续未完成」入口。
- **2048 详情页**（`game_detail`）：玩法规则、人数与类型徽标、棋盘规格选择（3×3 / 4×4 / 5×5 / 6×6，各规格存档与最高分独立）、当前规格的「本规格最高 / 双人最佳 / 游玩次数」、最近 3 局记录；提供「单人开局」「双人热点 · 创建房间 / 加入房间」。
- **棋盘游戏详情页**（`board_detail`）：象棋 / 五子棋共用；玩法规则、人数与类型徽标、该游戏专属统计（胜局 / 负局 / 游玩次数）、最近 3 局记录；提供「单人开局（人机对战）」「双人热点 · 创建房间 / 加入房间」。
- **2048 对局页**（`play`，紧凑一屏）：顶栏只有 ⚙️ 规格与设置、📜 历史记录两个图标；棋盘上方固定 1 行 3 项指标（单人：分数 / 步数 / 本规格最高；双人：我方 / 对手 / 倒计时，结束后替换为结果）；中间 `motionBoard` 主舞台（四向滑动）；下方单行 3 个等宽按钮（撤销 / 重开 / 联机）。结束本局、规则说明、联机离开等低频操作收进顶栏设置页或确认弹窗。
- **棋盘对局页**（`xiangqi_play` / `gomoku_play`，紧凑一屏）：1 行 3 项指标（单人：状态 / 步数 / 战绩；双人：状态 / 步数 / 对手）；中间 `motionBoard` 棋盘，棋子 / 落点用稳定 id 与 `itemAction` / `cellAction` 点选（中国象棋先选子再点目标格，显示「已选 / 可吃」与合法落点提示；五子棋点空位落子）；下方单行 `[撤销][重开][联机]`；顶栏 ⚙️ 进入 `board_options`。
- **规格与设置页**（`play_options`，2048）：切换单人棋盘规格（有未完成对局时由页面确认弹窗防误触）、开始/继续该规格、结束本局、进入联机房间、查看规则。
- **棋盘对局设置页**（`board_options`）：当前棋盘游戏的规则、状态与步数、结束本局、进入联机房间、返回对局。
- **2048**（单人 + 双人热点 · 益智）：滑动合并相同数字，按合并值累计分数，无路可走时自动结算；`motionBoard` 方块使用稳定自增 id（合并保留目标块并标记 `merged`、新块标记 `spawned`），支持 1 步撤销与退出自动保存；旧宿主回退为文本棋盘 + 方向按钮。
- **中国象棋**（单人 + 双人热点 · 棋盘，9×10）：木纹楚河汉界底图与圆形木刻棋子贴图，完整走子规则（马腿 / 象眼 / 炮架 / 过河兵 / 九宫 / 飞将 / 将军应将）、将死或困毙判负；单人执红与 AI 对战，支持 1 步撤销；双人热点由房主执红先手、对手执黑后手。
- **五子棋**（单人 + 双人热点 · 棋盘，12×12）：木纹星位棋盘底图与立体黑白棋子贴图，横 / 竖 / 斜先连成五子（含长连）获胜，下满和棋；单人执黑与 AI 对战，支持 1 步撤销；双人热点由房主执黑先手、对手执白后手。
- **扫雷**（单人 · 推理，9×9）：10 颗地雷，首击必安全并自动 BFS 展开空白，支持翻开 / 插旗切换、数字快扫（chording）与 1 步撤销。
- **蜘蛛纸牌**（单人 · 卡牌，单花色 ♠ 8 列 104 张）：经典扑克牌面与皇家蓝金纹牌背贴图、绿绒牌桌底图；支持点击移牌与 **60fps 整叠子栈跟手拖拽**（`motionBoard.dropAction` + `dragGroupId`），凑齐 K→A 自动收走，收齐 8 组获胜，支持 7 轮发牌与 1 步撤销。
- **涂黑档案**（单人 + 双人热点 · 推理，致敬 `edycutjong/redacted-game`）：纯手工打磨的 4 宗黑色悬疑剧本杀卷宗（`#01 雨夜钟楼的停摆`、`#02 午夜列车的蓝钻`、`#03 旧剧院的最后谢幕`、`#04 雪山庄园的匿名信`，通过离线可解性自检）。档案关键信息初始被黑条涂黑，点击解密并归档到共享证据板，两条冲突线索同时上墙时系统自动标红逻辑矛盾并标记存疑嫌疑人；双人热点模式下房主（探员 A）与搭档（探员 B）拥有互斥的档案解密权限，各自归档后局域网自动同步，共同指认真凶。
- **双人热点竞速**（2048 内的模式）：房主创建房间时沿用详情页所选棋盘规格，开局时通过 `start` 消息把种子与 `boardSize` 同步给客户端，双方使用相同规格与随机序列；每次有效滑动只同步 `{type:"progress", score, maxTile, finished}`，先合出 512 者立即获胜，3 分钟限时结束按总分高者胜；结算写入双方历史并记录对手昵称与比分。
- **联机房间**：房主创建房间并展示热点 / 局域网 IP 与端口，同时由宿主 `qrCode` 节点渲染房间二维码（2048 内容含 `size=…`，棋盘游戏不含 `size`）；对手可点「扫码加入房间」调起宿主内置扫码页，扫到后自动解析地址、端口、游戏并复用加入流程（2048 同步规格），也可手动输入 IP 与端口；旧宿主/旧插件自动回退手输；连接后自动交换昵称并视为准备完成；支持刷新状态、开始与离开房间。
- **回合制联机同步**（象棋 / 五子棋）：进入对局后每次有效走子 / 落子向对手发送 `{type:"move", move:"r,c" 或 "r1,c1,r2,c2"}`，对手在本地重放同一移动并各自判定胜负；选中高亮只在本机表现，不进入同步；对手断开 / 房主结束房间时未完成一方判胜，双方各自写入自己的历史记录。
- **历史记录**：按对局粒度保存（含主动结束），顶部统计总场次 / 胜率 / 总时长；支持模式与游戏筛选，2048 卡片展示规格、得分 / 最大块与对手比分，棋盘游戏卡片展示规格、对手（联机）、手数、结果语义色调与结束原因，可「再来一局」（单人直接开新局，双人回到联机房间）或「删除记录」；旧版 `2048_race` 记录读取时自动归并到 `2048`。
- **设置**：玩家昵称（双人联机显示，最多 12 字）、合并脉冲 / 弹性位移动效偏好、清空历史记录（带确认弹窗）。
- **备份**：`settings`、`history`、`active_sessions` 三个集合纳入宿主统一快照备份。

## 数据

| 集合 | 内容 |
|---|---|
| `settings` | 单条 `id=default`：昵称、动效偏好、大厅 / 历史筛选条件、客户端 playerToken、2048 单人棋盘规格偏好 `boardSize`、最近进入的游戏 `lastGameId` |
| `history` | 对局历史记录，每条一局 |
| `active_sessions` | 未完成对局：2048 单人按规格 `id=2048_3x3` / `2048_4x4` / `2048_5x5` / `2048_6x6`（旧 `id=2048` 首次读取时迁移到 `2048_4x4`）；中国象棋 `id=xiangqi`、五子棋 `id=gomoku`；联机 `id=lan_current`（房间状态，含 `boardSize`）与 `id=lan_game`（对局状态，`localSide` 记录本机执方） |

`history` 字段：`id`、`gameId`、`mode`（`SINGLE` / `LAN_2P`）、`category`、`result`（`WIN` / `LOSE` / `FINISHED`）、`score`、`maxTile`、`steps`、`durationSec`、`opponentName`、`opponentScore`、`playedAt`、`note`、`boardSize`、`statsKey`（`2048_4x4` / `xiangqi` / `gomoku_12x12`）。最高分与战绩按 `statsKey` 隔离，单人与双人最佳分开统计。

## 扩展新游戏

- 玩法引擎统一实现 `PlayFunGameEngine`：`startNew` / `handleAction` / `renderBoard` / `renderMetrics` / `summarizeForHistory` / `statsFor`，以及按需覆盖的 `hasBoardSizeOption`、`sanitizeBoardSize`、`boardLabel`、`singleActiveKey`、`detailStatsKey`、`handleTap`、`lastMoveToken` / `applyRemoteMove`、`lanSyncMode`（`RACE` 竞速 / `TURN_BASED` 回合制）。在 `GameCatalog` 注册 `GameDefinition` 与引擎；`statsFor` 输出该游戏自己的 `label + value` 专属统计，只显示在详情 / 对局 / 历史，不进入大厅。回合制棋盘游戏另需新增对应 `*_play` 页面（`motionBoard` 行列固定）并在 `PlayFunPlugin.playPageId` 映射。
- 当前已注册：`2048`（`SINGLE` + `LAN_2P`，3×3–6×6）、`中国象棋`（`SINGLE` + `LAN_2P`，9×10）、`五子棋`（`SINGLE` + `LAN_2P`，12×12）、`扫雷`（`SINGLE`，9×9）、`蜘蛛纸牌`（`SINGLE`，8 列单花色）、`涂黑档案`（`SINGLE` + `LAN_2P`，4 宗非对称情报剧本杀）。

## 隐私与权限

- `network.lan` 仅由双人联机房间 / 对局调用，经宿主受控 WebSocket 传输；插件不声明 `INTERNET`，不主动发起其他网络请求。未授权该能力时所有单人玩法、历史与设置均可正常使用。
- 数据仅保存在插件自有 SQLite（`lifehub_playfun_plugin.db`）中；双人消息只包含房间 / 对局同步所需的昵称、分数、最高块、完成状态或单步走子坐标，不包含设备标识、完整棋盘历史或文件内容。
- 日志与错误文案不输出完整棋盘等无关内容。

## 构建与测试

本仓库独立构建（ADR-0016）：通过 Maven 构件依赖宿主发布的插件 SDK（版本见 `gradle.properties` 的 `lifehubSdkVersion`），无需检出宿主或其他插件仓库：

```powershell
.\gradlew.bat testDebugUnitTest      # 单元测试 + 包自检（dev-harness 校验 manifest 与 15 个纯 v2 页面）
.\gradlew.bat :plugins:playfun-apk:assembleDebug
```

产物：`apk/build/outputs/apk/debug/playfun-apk-debug.apk`。

> 若宿主 SDK 尚未发布最新构件，可先在宿主仓库执行 `.\gradlew.bat :plugin-api:publishToMavenLocal :plugin-runtime:publishToMavenLocal :plugin-testing:publishToMavenLocal :dev-harness:publishToMavenLocal`，插件会优先解析 Maven Local。

页面结构：全部页面采用纯 v2 单轨，直接维护 `src/main/assets/plugins/com.lifehub.plugin.playfun/pages/*.json`（`schemaVersion: 2`）。

## 发布

- `manifest.version` 与 `apk/build.gradle.kts` 的 `versionName` 必须一致；发布前提升 `versionCode`。
- 推送 `v*` 标签运行 `.github/workflows/release.yml`；需要 `LIFEHUB_KEYSTORE_BASE64`、`LIFEHUB_RELEASE_STORE_PASSWORD`、`LIFEHUB_RELEASE_KEY_ALIAS`、`LIFEHUB_RELEASE_KEY_PASSWORD`。
- 工作流自 ADR-0016 起独立构建，不再检出宿主；索引仓库扫描 Release 后开 PR，合并后签名 `registry.json`。
