# LEGACY 目录（旧版 WebView 壳，不参与当前 APK 发布）

**LEGACY**：本目录是今日大脑 2.0 之前的旧版 WebView 壳，已被 Gradle + Chaquopy 构建取代，不参与当前 APK 发布，也不要用于构建或发布官方 APK。

- 当前构建入口：`daily-mind-app/app/build.gradle.kts`（Gradle + Chaquopy）。
- 调试与正式发布：`.github/workflows/build-apk.yml`、`.github/workflows/release-apk.yml`。
- 详细说明见 [`LEGACY.md`](LEGACY.md)。
