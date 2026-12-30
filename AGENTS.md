# AGENTS.md — 玩趣插件

阅读顺序：本文件 → `README.md` → `CLAUDE.md` → 宿主 [AGENTS.md](https://github.com/moke2585/lifehub/blob/main/AGENTS.md)。本仓库只描述插件侧规则，宿主通用规则以宿主仓库为准。

## 仓库定位

LifeHub 第一方小游戏合集插件，以独立 headless APK 分发。宿主渲染声明式页面与动效舞台，插件通过 `ContentProvider` 提供 manifest、页面、action、data、`lanEvent` 与备份。插件 ID `com.lifehub.plugin.playfun`，Provider authority `com.lifehub.plugin.playfun.provider`。

## 修改原则

- 最小改动；每个任务只触碰完成它所需的代码。
- 新增或修改的代码写中文注释，解释「为什么」而不是复述代码。
- 不在插件模块引入宿主 Compose、市场、备份管理器或 Android UI 组件。
- 页面统一采用纯 v2 单轨，直接编辑 `pages/*.json`（`schemaVersion: 2`）。
- 新游戏通过 `PlayFunGameEngine` + `GameCatalog` 扩展；2048 类走共享 `play` 页，回合制棋盘游戏需新增 `*_play` 页并在 `PlayFunPlugin.playPageId` 映射，保持大厅 / 历史数据源结构不变。
- 历史记录字段新增要兼容旧记录（`ignoreUnknownKeys` + 默认值），不要破坏 `history` 集合语义。

## 协议与 schema

- 页面 schema：纯 v2 单轨（`pages/*.json`）；通过 `testDebugUnitTest` 的包自检确保 manifest、动作与资源合法。
- 插件协议：manifest、`page`、`action`、`data`、`lanEvent`、`export_backup`、`import_backup`；响应 JSON 不超过 512 KiB。
- 联机消息只通过 `PluginLanEventRequest` / `PluginLanEventResponse` 与 `network.lan` 模型交互；消息体保持小而无敏感信息。
- 数据 schema：`dataSchemaVersion` 变更时同步 manifest 与 `PlayFunApkStorage.DATA_SCHEMA_VERSION`，并说明迁移方式。

## 安全与隐私

- 不提交 keystore、口令、token 或签名材料；签名只通过 GitHub Secrets 或本机 Gradle 属性注入。
- 插件不声明 `INTERNET`；双人热点经宿主 `network.lan`，未授权时不影响单人 / 历史 / 设置。
- 不在日志或错误文案中输出完整棋盘或与玩法无关的个人信息。
- 修改 provider 调用方校验时必须补测试并说明影响。

## 验证

```powershell
.\gradlew.bat testDebugUnitTest      # 单元测试 + 包自检（manifest 与 39 个纯 v2 页面）+ 第 5/5.5 层自博弈、关卡与 AI 难度评估
.\gradlew.bat :plugins:playfun-apk:assembleDebug
```

修改任何 `web/*/` 离线沙箱舞台或美术资源后，配合宿主 `../lifehub/tools/webstage-dev/` 运行 `audit.mjs`（三端巡检）、`art-audit.mjs`（100 分制美术与反 AI 味审计）与 `balance-audit.mjs`（JS 物理 AI 平衡评估）。涉及数据写入、备份导入导出、联机流程或 provider 调用方校验的改动，需要在真机上验证对应路径。

## Git 提交

- 一个提交一件事，标题写清做了什么。
- 格式：`[type]: 内容`，type 使用 `feat` / `fix` / `docs` / `test` / `refactor` / `release`。
- 不要使用「update」「修改」「fix bug」这类标题。
- 各插件仓库独立提交，不跨仓库混提交。
