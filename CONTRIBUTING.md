# 参与贡献

这是一个个人维护的开源项目：**今日大脑（DailyMind）** 安卓应用 + Python 后端 + 可选的 DSH Go 原生插件。欢迎通过 Issue 反馈问题，也欢迎针对具体问题的 PR。

## 开发环境

- Node.js >= 22.19（ESM，无构建步骤；用于前端纯逻辑和 DSH Go 插件）
- Python >= 3.10（后端；标准库优先，额外依赖见 `local-daily-mind/backend/requirements.txt`）
- 真实采集与 UI 自动化需要 Android 手机、ADB 和隐藏虚拟屏；离线测试不需要这些。
- Android APK 由 CI 构建（Gradle + Chaquopy）；不要在 arm64 手机上尝试本地 Gradle 构建。

## 本地检查

```sh
make test        # 没有 make 时直接运行 sh scripts/test.sh
```

测试全部离线运行：

- Node 测试：`local-daily-mind/test/plugin.test.mjs`、`local-daily-mind/test/app_logic.test.mjs`
- Python 测试：`local-daily-mind/test/test_*.py`（后端、前端逻辑、备份恢复、AI 工具权限、发布配置等）
- 清单检查：DSH Go 插件声明 `engines.dsh`、`dshGo.minApp` 和入口文件，由 `scripts/check-manifests.mjs` 校验

## 修改代码

1. 前端源码唯一来源是 `local-daily-mind/backend/app/`；Android 构建时由 Gradle `syncBackend` 同步到 `daily-mind-app/app/src/main/assets/app` 与 `src/main/python`，不要直接改同步后的副本。
2. 改变功能或按钮时，同步更新 `local-daily-mind/backend/app/guide/*.md`、必要教程和 README。
3. 改适配器或 UI 选择器时，用脱敏录制结构树更新 `local-daily-mind/test/fixtures/` 并补断言；不要包含个人标题、账号、正文或截图。
4. 不提交本地状态：`config.json`、`settings.json`、`.env`、日志、`*.bak*`、个人数据、签名密钥和口令都不要进仓库。

## 代码风格

- JavaScript：ESM、两空格缩进、不写分号（与现有代码一致），优先使用 `node:` 内置模块。
- Python：标准库优先、四空格缩进，保留类型注解和 `from __future__ import annotations`。
- 提交信息建议沿用 `feat(scope): ...` / `fix(scope): ...` / `docs(scope): ...`。
- 不引入遥测；后台只绑定回环地址；涉及发送消息或修改来源 App 数据的功能默认关闭。

## 发布

- 不手工分发调试包；正式版通过 `release-apk.yml` 构建，并用 `scripts/verify_apk.py` 验证。
- 发布前更新版本号、`daily-mind-app/docs/release-notes.md` 和 `CHANGELOG.md`。
- 密钥、口令和签名文件绝不提交。

## PR 检查清单

- [ ] `make test` 通过
- [ ] 更新了相关 README / 使用说明 / 测试
- [ ] 没有提交个人数据、配置、日志或密钥
