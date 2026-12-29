#!/usr/bin/env python3
"""TickWorker 失败分级、重试上限与诊断状态的静态检查。

这台 arm64 主机跑不了 Gradle，所以这里不做 Java 编译/运行，只检查源码契约，
不替代 CI 上的真实构建。
"""

from __future__ import annotations

import re
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
JAVA_DIR = REPO / "daily-mind-app" / "app" / "src" / "main" / "java" / "com" / "xiaomazz" / "dailymind"
WORKER = JAVA_DIR / "TickWorker.java"
MANIFEST = REPO / "daily-mind-app" / "app" / "src" / "main" / "AndroidManifest.xml"


class TickWorkerTest(unittest.TestCase):
    def setUp(self) -> None:
        self.text = WORKER.read_text(encoding="utf-8")

    def test_failure_path_no_longer_returns_success(self) -> None:
        # 旧实现在 catch 里一律 Result.success()；现在失败必须走 retry / failure。
        self.assertNotIn("定时任务失败不重试", self.text)
        self.assertNotIn('Log.e("DailyMind", "tick failed", t)', self.text)
        self.assertNotIn('Log.w(TAG, "tick failed", t)', self.text)
        self.assertIn("Result.retry()", self.text)
        self.assertIn("Result.failure()", self.text)
        catch_index = self.text.index("catch (Throwable t)")
        catch_body = self.text[catch_index : catch_index + 600]
        self.assertIn("handleFailure", catch_body)
        self.assertNotIn("Result.success()", catch_body)

    def test_transient_and_permanent_failures_are_classified(self) -> None:
        for needle in (
            "classifyFailure",
            "FailureInfo",
            "OutOfMemoryError",
            "IOException",
            "PyException",
            "timeout",
            "network",
            "python-import",
            "python-error",
            "configuration",
            "unknown",
        ):
            self.assertIn(needle, self.text)
        self.assertIn('"transient"', self.text)
        self.assertIn('"permanent"', self.text)
        self.assertIn("info.retryable", self.text)

    def test_retry_is_bounded(self) -> None:
        self.assertIn("MAX_RETRY_ATTEMPTS = 3", self.text)
        self.assertIn("getRunAttemptCount() < MAX_RETRY_ATTEMPTS", self.text)
        self.assertIn("consecutiveFailures <= MAX_RETRY_ATTEMPTS", self.text)
        # 超出额度或永久失败时返回 failure，不会无限重试。
        self.assertIn("Result.failure()", self.text)

    def test_status_json_is_in_private_data_dir_with_required_fields(self) -> None:
        self.assertIn('STATUS_FILE = "tick-status.json"', self.text)
        for field in (
            "lastRunAt",
            "lastSuccessAt",
            "lastFailureAt",
            "lastFailureReason",
            "consecutiveFailures",
            "lastOutcome",
            "lastFailureType",
            "lastFailureCategory",
            "retryExhausted",
        ):
            self.assertIn(f'"{field}"', self.text)
        # 不碰后端现有 status.json（保持现有数据格式不变）。
        self.assertNotIn('"status.json"', self.text)
        self.assertNotIn("STATUS_PATH", self.text)
        # 不引入数据库。
        self.assertNotIn("SQLite", self.text)
        self.assertNotIn("androidx.room", self.text)

    def test_failure_reason_is_sanitized_and_truncated(self) -> None:
        self.assertIn("sanitizeReason", self.text)
        self.assertIn("sanitizeText", self.text)
        self.assertIn("MAX_REASON_LENGTH", self.text)
        # 至少覆盖 URL 查询串、Bearer、key/token 键值对、sk- 前缀和超长 token。
        self.assertIn("https?://", self.text)
        self.assertIn("[redacted]", self.text)
        self.assertIn("sk-", self.text)
        self.assertIn("Bearer [redacted]", self.text)
        self.assertIn("truncate", self.text)
        # classifyFailure 里只使用脱敏后的 reason 写状态/日志。
        self.assertIn("sanitizeReason(t)", self.text)

    def test_existing_tick_contract_is_preserved(self) -> None:
        self.assertIn('Python.getInstance().getModule("embedded").callAttr("tick"', self.text)
        self.assertIn("PythonRuntime.ensureStarted(ctx)", self.text)
        self.assertIn('new File(ctx.getFilesDir(), "dailymind")', self.text)
        self.assertNotIn("Python.start(", self.text)
        self.assertNotIn("AndroidPlatform", self.text)

    def test_no_new_permissions(self) -> None:
        manifest = MANIFEST.read_text(encoding="utf-8")
        permissions = sorted(
            re.findall(r'android:name="(android\.permission\.[^"]+)"', manifest)
        )
        self.assertEqual(
            permissions,
            [
                "android.permission.INTERNET",
                "android.permission.MANAGE_EXTERNAL_STORAGE",
                "android.permission.READ_EXTERNAL_STORAGE",
            ],
        )


if __name__ == "__main__":
    unittest.main(verbosity=2)
