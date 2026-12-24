# 贡献指南

1. 修改前先阅读 `README.md`、`CLAUDE.md` 与 `AGENTS.md`。
2. 页面只修改 `src/main/assets/plugins/com.lifehub.plugin.playfun/pages-v2/`，生成 `pages/` 的命令见 `README.md`。
3. 提交前运行：

   ```powershell
   .\gradlew.bat testDebugUnitTest
   .\gradlew.bat :plugins:playfun-apk:assembleDebug
   python .\.github\scripts\check_versions.py --no-tag
   ```

4. 版本：`manifest.json` 的 `version` 与 `apk/build.gradle.kts` 的 `versionName` 保持一致；发布前提升 `versionCode`。
5. 提交格式：`[type]: 内容`（`feat` / `fix` / `docs` / `test` / `refactor` / `release`），一个提交只做一件事。
6. 不要提交 `local.properties`、keystore、口令或任何签名材料。
