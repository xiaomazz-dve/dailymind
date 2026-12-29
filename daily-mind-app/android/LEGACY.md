# LEGACY：旧版 WebView 壳

> **本目录是 LEGACY，不参与当前 APK 发布。**

- 这里的 `android/` 目录是今日大脑 2.0 之前（1.3，versionCode 4）的旧版 WebView 壳：它固定加载 `http://127.0.0.1:8790/app/`，依赖 DSH Go 提供的 Python 后台。
- 它已被 Gradle + Chaquopy 构建的独立应用取代：2.0 的 Android 原生代码、资源与清单位于 [`../app/`](../app/)，构建配置是 [`../app/build.gradle.kts`](../app/build.gradle.kts)。
- 官方 APK 只由 GitHub Actions 构建：`.github/workflows/build-apk.yml`（调试）与 `.github/workflows/release-apk.yml`（正式签名发布）。本目录不参与构建，也不应被引用到发布产物中。
- 保留本目录仅供查阅历史；不要在这里修改功能或资源。当前图标、资源与配置以 `../app/src/main/res/` 为准。
