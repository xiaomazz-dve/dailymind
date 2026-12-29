#!/usr/bin/env python3
"""WebView 源校验与 JS 桥加固的静态检查：不启动 Android，只核对 MainActivity 的行为契约。"""

from __future__ import annotations

import re
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
MAIN = REPO / "daily-mind-app" / "app" / "src" / "main"
MAIN_ACTIVITY = MAIN / "java" / "com" / "xiaomazz" / "dailymind" / "MainActivity.java"


def method_body(source: str, name: str) -> str:
    """按花括号配对截取方法体；名字后面必须紧跟参数表和 `{`。"""
    match = re.search(r"\b" + re.escape(name) + r"\s*\([^)]*\)\s*\{", source)
    if match is None:
        return ""
    start = match.end() - 1
    depth = 0
    for index in range(start, len(source)):
        char = source[index]
        if char == "{":
            depth += 1
        elif char == "}":
            depth -= 1
            if depth == 0:
                return source[start : index + 1]
    return ""


class AndroidWebViewSecurityTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.java = MAIN_ACTIVITY.read_text(encoding="utf-8")
        cls.bridge = cls.java[cls.java.index("private class Bridge"):]

    def test_exact_origin_helper_binds_current_port(self) -> None:
        origin = method_body(self.java, "isCurrentLocalOrigin")
        self.assertIn('String origin = "http://127.0.0.1:" + port;', origin)
        self.assertIn("if (port <= 0 || port > 65535) return false;", origin)
        self.assertIn("if (!url.startsWith(origin)) return false;", origin)
        self.assertIn("char next = url.charAt(origin.length());", origin)
        self.assertIn("next == '/'", origin)
        self.assertIn("next == '?'", origin)
        self.assertIn("next == '#'", origin)
        # 不能只按 127.0.0.1: 前缀放行（那样会信任任意本机端口）
        self.assertNotIn('startsWith("http://127.0.0.1:")', origin)
        # 不能限制到 /app/ 这种固定路径，带 ?t=<token> 的地址也必须算本机源
        self.assertNotIn("getPath", origin)
        self.assertNotIn("/app/", origin)

    def test_webview_callbacks_only_trust_exact_origin(self) -> None:
        override = method_body(self.java, "shouldOverrideUrlLoading")
        self.assertIn("isCurrentLocalOrigin(url)", override)
        self.assertNotIn('startsWith("http://127.0.0.1:")', override)

        started = method_body(self.java, "onPageStarted")
        self.assertTrue(started)
        self.assertIn("super.onPageStarted(view, url, favicon);", started)
        self.assertIn("isCurrentLocalOrigin(url)", started)
        self.assertNotIn('startsWith("http://127.0.0.1:")', started)
        self.assertIn("view.stopLoading();", started)

        error = method_body(self.java, "onReceivedError")
        self.assertIn("isCurrentLocalOrigin(failingUrl)", error)
        self.assertNotIn('failingUrl.startsWith("http://127.0.0.1:")', error)

        finished = method_body(self.java, "onPageFinished")
        self.assertIn("isCurrentLocalOrigin(url)", finished)
        self.assertNotIn('url.startsWith("http://127.0.0.1:")', finished)

    def test_external_http_links_still_open_in_system_browser(self) -> None:
        override = method_body(self.java, "shouldOverrideUrlLoading")
        self.assertIn("if (isCurrentLocalOrigin(url)) return false;", override)
        self.assertIn("if (isHttpOrHttpsUrl(url)) {", override)
        self.assertIn("Intent.ACTION_VIEW", override)
        self.assertIn("Uri.parse(url)", override)
        self.assertIn("catch (Throwable", override)
        self.assertRegex(override, r"\n\s*return true;")

        helper = method_body(self.java, "isHttpOrHttpsUrl")
        self.assertIn('"http://"', helper)
        self.assertIn('"https://"', helper)

        opener = method_body(self.java, "openExternalUrl")
        self.assertIn("if (!isHttpOrHttpsUrl(url)) return;", opener)
        self.assertIn("startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));", opener)
        self.assertIn("catch (Throwable", opener)

    def test_bridge_sensitive_methods_require_trusted_page(self) -> None:
        for name in (
            "consumeShares",
            "commitShares",
            "toast",
            "version",
            "pinShortcut",
            "saveFile",
            "getClipboardWatch",
            "setClipboardWatch",
            "getClipboardText",
        ):
            body = method_body(self.bridge, name)
            self.assertTrue(body, f"Bridge 缺少 {name}")
            self.assertIn("isTrustedBridgeCaller()", body, f"{name} 没校验当前页面")

        retry = method_body(self.bridge, "retry")
        self.assertIn("isTrustedBridgePage(true)", retry)

        trust = method_body(self.java, "isTrustedBridgePage")
        self.assertIn("Looper.myLooper() == Looper.getMainLooper()", trust)
        self.assertIn("runOnUiThread", trust)
        self.assertIn("latch.await(BRIDGE_CALL_WAIT_MS, TimeUnit.MILLISECONDS)", trust)
        self.assertIn("isCurrentLocalOrigin(url)", trust)
        self.assertIn("return allowOfflineAsset && isOfflineAssetUrl(url);", trust)
        self.assertIn("return false;", trust)
        self.assertNotIn('startsWith("http://127.0.0.1:")', trust)

    def test_offline_asset_retry_still_works(self) -> None:
        trust = method_body(self.java, "isTrustedBridgePage")
        self.assertIn("return allowOfflineAsset && isOfflineAssetUrl(url);", trust)
        offline = method_body(self.java, "isOfflineAssetUrl")
        self.assertIn('"file:///android_asset/offline.html"', offline)
        retry = method_body(self.bridge, "retry")
        self.assertIn("isTrustedBridgePage(true)", retry)
        self.assertIn("startBackendAndLoad();", retry)

    def test_bridge_parameters_are_bounded_and_exceptions_handled(self) -> None:
        commit = method_body(self.bridge, "commitShares")
        self.assertIn("if (!isTrustedBridgeCaller()) return;", commit)
        self.assertIn("raw == null || raw.length() > MAX_SHARES_CHARS", commit)
        self.assertIn("new JSONArray(raw)", commit)
        self.assertIn("catch (Throwable", commit)

        consume = method_body(self.bridge, "consumeShares")
        self.assertIn("raw == null || raw.length() > MAX_SHARES_CHARS", consume)
        self.assertIn("catch (Throwable", consume)

        toast = method_body(self.bridge, "toast")
        self.assertIn("if (message == null) return;", toast)
        self.assertIn("MAX_TOAST_CHARS", toast)
        self.assertIn("substring(0, MAX_TOAST_CHARS)", toast)
        self.assertIn("catch (Throwable", toast)

        version = method_body(self.bridge, "version")
        self.assertIn("catch (Throwable", version)
        self.assertRegex(version, r'return "";')

        save = method_body(self.java, "startSaveFile")
        self.assertIn("if (!isCurrentLocalOrigin(currentWebViewUrlSafe())) return;", save)
        self.assertIn("base64Data == null || base64Data.isEmpty()", save)
        self.assertIn("base64Data.length() > MAX_SAVE_BASE64_CHARS", save)
        self.assertIn("sanitizeSaveFileName(fileName)", save)
        self.assertIn("sanitizeMimeType(mimeType)", save)
        self.assertIn("catch (Throwable", save)

        save_file = method_body(self.bridge, "saveFile")
        self.assertIn("if (!isTrustedBridgeCaller()) return;", save_file)
        self.assertIn("startSaveFile(fileName, base64Data, mimeType);", save_file)

    def test_file_name_and_mime_sanitizers(self) -> None:
        name = method_body(self.java, "sanitizeSaveFileName")
        self.assertIn('fileName == null ? "backup.dmbackup" : fileName.trim()', name)
        self.assertIn("replaceAll(", name)
        self.assertIn('"_"', name)
        self.assertIn('safe.equals(".")', name)
        self.assertIn('safe.equals("..")', name)
        self.assertIn("MAX_SAVE_NAME_CHARS", name)
        self.assertIn('"backup.dmbackup"', name)

        mime = method_body(self.java, "sanitizeMimeType")
        self.assertIn("if (mimeType == null) return \"\";", mime)
        self.assertIn("MAX_MIME_CHARS", mime)
        self.assertIn("if (slashes != 1) return \"\";", mime)
        self.assertIn("return value;", mime)

    def test_file_chooser_is_gated_and_null_safe(self) -> None:
        chooser = method_body(self.java, "onShowFileChooser")
        self.assertIn("if (callback == null) return false;", chooser)
        self.assertIn("isCurrentLocalOrigin(currentWebViewUrlSafe())", chooser)
        self.assertIn("callback.onReceiveValue(null);", chooser)
        self.assertIn("sanitizeMimeType(a)", chooser)
        self.assertIn("Intent.ACTION_OPEN_DOCUMENT", chooser)
        self.assertIn('Intent.createChooser(intent, "选择文件")', chooser)
        self.assertIn("filePathCallback = null;", chooser)
        self.assertIn("catch (Throwable", chooser)

    def test_clipboard_push_requires_exact_origin(self) -> None:
        push = method_body(self.java, "pushClipboardUrl")
        self.assertIn('if (current == null || !current.startsWith("http://127.0.0.1:")) return;', push)
        self.assertIn("if (!isCurrentLocalOrigin(current)) return;", push)
        self.assertLess(
            push.index('current.startsWith("http://127.0.0.1:")'),
            push.index("isCurrentLocalOrigin(current)"),
        )

    def test_local_page_with_token_query_still_loads(self) -> None:
        navigate = method_body(self.java, "navigateAfterSplash")
        self.assertIn('webView.loadUrl(appBaseUrl + "?t=" + token);', navigate)
        self.assertIn("handleIntent(getIntent(), true)", navigate)
        origin = method_body(self.java, "isCurrentLocalOrigin")
        self.assertIn("next == '?'", origin)
        self.assertIn("next == '#'", origin)
        self.assertNotIn("getPath", origin)
        # 桥方法只比对 origin，不绑定具体路径
        trust = method_body(self.java, "isTrustedBridgePage")
        self.assertNotIn("getPath", trust)
        self.assertNotIn("/app/", trust)

    def test_no_new_android_permissions_requested_in_code(self) -> None:
        # 源校验和桥加固都在 WebView/Activity 内完成，不引入运行时权限申请。
        self.assertNotIn("requestPermissions(", self.java)
        self.assertNotIn("requestAllFilesAccess", self.java)


if __name__ == "__main__":
    unittest.main()
