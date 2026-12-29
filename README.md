# 今日大脑（DailyMind）

[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![Test](https://github.com/xiaomazz-dve/dailymind/actions/workflows/test.yml/badge.svg)](https://github.com/xiaomazz-dve/dailymind/actions/workflows/test.yml)
[![Release](https://img.shields.io/github/v/release/xiaomazz-dve/dailymind)](https://github.com/xiaomazz-dve/dailymind/releases)

**今日大脑**是一个本地优先的个人信息整理工具：把每天看到的链接、AI 聊天、笔记和随手记收进收件箱，生成今日总结、日报/周报/月报，管理待办和学习计划，并内置一个能查数据、能帮操作（写操作先确认）的 AI 助手。

这个仓库是今日大脑的独立项目，包含安卓应用、Python 后端，以及可选的 DSH Go 原生插件。其他 DSH Go 插件在 [dsh-go-plugins](https://github.com/xiaomazz-dve/dsh-go-plugins) 仓库。

## 下载

- 最新正式版：[Releases](https://github.com/xiaomazz-dve/dailymind/releases)
- 当前正式版：**2.0.3**（`versionCode 8`，Android 8.0+，`arm64-v8a`）
- 安装包：`dailymind-2.0.3-release.apk`

安装、卸载和升级注意事项见 [发布说明](daily-mind-app/docs/release-notes.md)。

## 仓库内容

| 目录 | 说明 |
| --- | --- |
| [`daily-mind-app/`](daily-mind-app/README.md) | Android 应用：Chaquopy 内嵌 Python 后端 + WebView 界面；版本和发布流程说明在这里 |
| [`local-daily-mind/backend/`](local-daily-mind/backend) | Python 后端：收件箱、日报/周报/月报、AI 助手、得到大脑官方接口、备份恢复、学习计划 |
| [`local-daily-mind/lib/`](local-daily-mind/lib) | 可选的 DSH Go 原生插件（把 DSH Go 对话送进同一个收件箱） |
| [`local-daily-mind/test/`](local-daily-mind/test) | 后端、前端纯逻辑、Android 静态检查和发布配置测试 |
| [`daily-mind-app/docs/`](daily-mind-app/docs) | 隐私政策、第三方组件许可、发布说明、阶段 7 验收记录 |
| [`local-daily-mind/backend/app/guide/`](local-daily-mind/backend/app/guide) | 应用内 AI 助手的知识库与用户指南 |
| [`scripts/verify_apk.py`](scripts/verify_apk.py) | 发布前 APK 预检（包名、版本、权限、签名、ABI 等） |

## 快速使用

1. 从 [Releases](https://github.com/xiaomazz-dve/dailymind/releases) 下载 APK 并安装。
2. 打开 App，在「采集 → 得到大脑」填自己的 API Key（创建时显示的完整密钥，不是 24 位 Key ID），保存并测试连接；自己创建应用时再填对应 Client ID。
3. 在「设置 → 模型配置」填自己的 OpenAI 兼容模型 Key（用于总结和 AI 助手；不配也能本地记录、查看和整理）。
4. 需要从旧版共享目录导入时，应用会提示选择；原目录不会被删除。

应用内还有《作者的话》《使用说明》，也可以直接问 AI 助手。更详细说明见 [使用说明](local-daily-mind/backend/app/docs/usage-guide.md) 和 [应用 README](daily-mind-app/README.md)。

## 数据与隐私

- 数据保存在应用私有目录；模型 Key 和得到大脑 API Key 通过 Android Keystore 保护的加密存储保存，不写入配置、备份或日志。
- 只有使用 AI 或得到大脑采集时才联网；相关数据会发送给你自己配置的服务。
- 备份不包含 API Key；卸载 App 会清空应用私有数据和 Key，**卸载前请先导出备份**。
- 本地后台只监听回环地址随机端口，明文 HTTP 仅允许 `127.0.0.1` / `localhost`。

完整说明见 [隐私政策](daily-mind-app/docs/privacy-policy.md)、[第三方组件许可](daily-mind-app/docs/third-party-notices.md)。

## 开发与测试

需要 Node.js >= 22.19 和 Python >= 3.10；离线测试不需要手机、ADB 或网络。

```sh
make test
# 或者
sh scripts/test.sh
```

- Node：`local-daily-mind/test/plugin.test.mjs`、`local-daily-mind/test/app_logic.test.mjs`
- Python：`python3 -m unittest discover -s local-daily-mind/test -p 'test_*.py' -v`
- 发布前 APK 检查：`python3 scripts/verify_apk.py path/to/dailymind-2.0.3-release.apk`

### 构建 APK

正式构建只在 GitHub Actions 上进行（手机 arm64 环境无法运行 Android x86_64 `aapt2`）：

- `.github/workflows/build-apk.yml`：调试包（`assembleDebug`）；
- `.github/workflows/release-apk.yml`：先运行 `make test`，再用发布密钥签名 `assembleRelease`，并用 `scripts/verify_apk.py` 校验后上传产物。

发布构建需要仓库 Secrets：`DAILYMIND_KEYSTORE_BASE64`、`DAILYMIND_KEYSTORE_PASSWORD`、`DAILYMIND_KEY_ALIAS`、`DAILYMIND_KEY_PASSWORD`。发布密钥不在仓库内，由维护者备份；丢失后无法覆盖升级。

## 许可证

本项目采用 [MIT 许可证](LICENSE)。贡献方式见 [CONTRIBUTING.md](CONTRIBUTING.md)，变更记录见 [CHANGELOG.md](CHANGELOG.md)。
