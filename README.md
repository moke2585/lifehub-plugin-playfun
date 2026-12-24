# 玩趣（PlayFun）

LifeHub 第一方小游戏合集插件，以独立 headless APK 分发。宿主渲染声明式页面与动效舞台，插件通过 `ContentProvider` 提供 manifest、页面、action、data、lanEvent 与备份。

- 插件 ID / APK 包名：`com.lifehub.plugin.playfun`
- Provider authority：`com.lifehub.plugin.playfun.provider`
- 版本 1.0.0（versionCode 1），数据 schema 1
- 页面 6：`hub` / `game_detail` / `lobby` / `play` / `history` / `settings`
- 能力：`ui.action`、`storage.private`、`network.lan`（仅双人联机调用）
- APK 协议 v2（支持 `lanEvent` 联机事件回调）

## 功能

- **大厅**：展示已玩局数、最佳纪录、可玩游戏数；按人数（全部 / 单人 / 双人热点）与类型（全部 / 益智 / 推理 / 棋盘 / 卡牌）筛选，筛选条件持久化并通过 `Refresh(sourceIds = ["hub_games"])` 局部刷新；存在未完成对局时在列表顶部显示「继续未完成」入口。
- **游戏详情**：玩法规则、人数与类型徽标、单人 / 双人最佳成绩分开统计、最近 3 局记录；提供「开始游戏 / 继续单人」「创建热点房」「加入热点房」。
- **对局**：`motionBoard`（GRID 4×4）主舞台，方块使用稳定自增 id；合并保留目标块 id 并标记 `merged`、新块标记 `spawned`，宿主负责滑动 / 弹出 / 合并脉冲与弧线等补间动画；旧宿主回退为文本棋盘 + 方向按钮。支持 1 步撤销、重开、结束与自动保存进度。
- **2048**（单人 · 益智）：滑动合并相同数字，按合并值累计分数，无路可走时自动结算。
- **2048 竞速**（双人热点 · 益智）：房主创建房间生成 seed 并同步给对手，双方使用同一随机序列开局；每次有效滑动只同步 `{type:"progress", score, maxTile, finished}`，先合出 512 者立即获胜，3 分钟限时结束按总分高者胜（平局记 FINISHED）；结算写入双方历史记录并记录对手昵称与比分。
- **联机房间**：仅双人游戏进入；房主创建房间后展示热点 / 局域网 IP 与端口，对手输入 IP:端口加入；连接后自动交换昵称并视为准备完成；支持刷新状态与离开房间。
- **历史记录**：按对局粒度保存（含主动结束），顶部统计总场次 / 胜率 / 总时长；支持模式与游戏筛选，按时间倒序展示，可「再来一局」或「删除记录」。
- **设置**：玩家昵称（双人联机显示，最多 12 字）、合并脉冲 / 弹性位移动效偏好、清空历史记录（带确认弹窗）。
- **备份**：`settings`、`history`、`active_sessions` 三个集合纳入宿主统一快照备份。

## 数据

| 集合 | 内容 |
|---|---|
| `settings` | 单条 `id=default`：昵称、动效偏好、大厅 / 历史筛选条件、客户端 playerToken |
| `history` | 对局历史记录，每条一局 |
| `active_sessions` | 未完成对局：单人 `id=<gameId>`，联机 `id=lan_current`（房间状态）与 `id=lan_game`（对局状态） |

`history` 字段：`id`、`gameId`、`mode`（`SINGLE` / `LAN_2P`）、`category`、`result`（`WIN` / `LOSE` / `FINISHED`）、`score`、`maxTile`、`steps`、`durationSec`、`opponentName`、`opponentScore`、`playedAt`、`note`。单人最高分与双人最佳分开统计，避免竞速分数影响经典纪录。

## 扩展新游戏

- 玩法引擎统一实现 `PlayFunGameEngine`（`startNew` / `handleAction` / `renderBoard` / `renderMetrics` / `summarizeForHistory`），并在 `GameCatalog` 注册 `GameDefinition` 与引擎；页面只依赖数据源，不需要为新游戏增加页面。
- 当前已注册：`2048`、`2048_race`；后续可加入《星火信使》（CARD + SPRING）、《微光密室》、《华容道》（GRID + rowSpan/colSpan）。

## 隐私与权限

- `network.lan` 仅由双人联机房间 / 对局调用，经宿主受控 WebSocket 传输；插件不声明 `INTERNET`，不主动发起其他网络请求。未授权该能力时所有单人玩法、历史与设置均可正常使用。
- 数据仅保存在插件自有 SQLite（`lifehub_playfun_plugin.db`）中；双人消息只包含房间 / 对局同步所需的昵称、分数、最高块与完成状态，不包含设备标识或文件内容。
- 日志与错误文案不输出完整棋盘等无关内容。

## 构建与测试

本仓库独立构建（ADR-0016）：通过 Maven 构件依赖宿主发布的插件 SDK（版本见 `gradle.properties` 的 `lifehubSdkVersion`），无需检出宿主或其他插件仓库：

```powershell
.\gradlew.bat testDebugUnitTest      # 单元测试 + 包自检（dev-harness 校验 manifest 与 6 个页面的双轨语义）
.\gradlew.bat :plugins:playfun-apk:assembleDebug
```

产物：`apk/build/outputs/apk/debug/playfun-apk-debug.apk`。

> 若宿主 SDK 尚未发布包含 `motionBoard` / `network.lan` 的构件，可先在宿主仓库执行 `.\gradlew.bat :plugin-api:publishToMavenLocal :plugin-runtime:publishToMavenLocal :plugin-testing:publishToMavenLocal :dev-harness:publishToMavenLocal`，插件会优先解析 Maven Local。

页面双轨：`src/main/assets/plugins/com.lifehub.plugin.playfun/pages-v2/` 是唯一手写源；在宿主仓库同级目录运行 `python tools/generate_v1_pages.py` 生成 `pages/`，不要手工编辑 `pages/`。

## 发布

- `manifest.version` 与 `apk/build.gradle.kts` 的 `versionName` 必须一致；发布前提升 `versionCode`。
- 推送 `v*` 标签运行 `.github/workflows/release.yml`；需要 `LIFEHUB_KEYSTORE_BASE64`、`LIFEHUB_RELEASE_STORE_PASSWORD`、`LIFEHUB_RELEASE_KEY_ALIAS`、`LIFEHUB_RELEASE_KEY_PASSWORD`。
- 工作流自 ADR-0016 起独立构建，不再检出宿主；索引仓库扫描 Release 后开 PR，合并后签名 `registry.json`。
