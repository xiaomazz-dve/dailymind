# 今日大脑 2.0 文档存档

本目录是 2026-12-28 前后 2.0 计划阶段的计划、审查与验收存档，内容反映当时的 1.3 版代码状态，保留原文以便追溯。

- 当前官方构建入口：`daily-mind-app/app/build.gradle.kts`（Gradle + Chaquopy）；调试构建由 `.github/workflows/build-apk.yml` 完成，正式签名发布由 `.github/workflows/release-apk.yml` 完成。
- 文档中提到的 `daily-mind-app/android/`（旧版 WebView 壳）和 `daily-mind-app/build_apk.sh`（手工 `aapt2` 构建）均为 **LEGACY**，已被 Gradle + Chaquopy 构建取代，不参与当前 APK 发布。2.0 的 Android 原生代码实际位于 `daily-mind-app/app/src/main/`。
- 历史评审里的 `build_apk.sh`、`daily-mind-app/android/...` 等路径仅描述当时状态，不代表当前构建方式。
- 当前说明见 [daily-mind-app/README.md](../../README.md)、[发布说明](../release-notes.md)、[阶段 7 发布审计](phase7-release-audit.md) 与 [阶段 7 测试报告](phase7-test-report.md)。
