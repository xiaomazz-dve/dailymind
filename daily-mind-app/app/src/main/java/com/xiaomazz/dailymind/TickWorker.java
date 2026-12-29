package com.xiaomazz.dailymind;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.chaquo.python.PyException;
import com.chaquo.python.Python;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.Locale;

/**
 * WorkManager 定时唤醒：调 embedded.tick() 做采集到期 + 到点日报，短时执行后退出。
 *
 * 结果分三类：
 * <ul>
 *   <li>成功：Result.success()，记录 lastSuccessAt 并把连续失败次数清零；</li>
 *   <li>可重试的瞬时失败（网络/超时/内存/临时 IO 等）：返回 Result.retry()，但受
 *       runAttemptCount 与连续失败次数上限约束；额度用完后返回 Result.failure()，
 *       等下一个 15 分钟周期再试；</li>
 *   <li>永久失败（Python 运行环境缺失、模块/语法/配置错误、权限/路径问题等）：
 *       返回 Result.failure()，不重试。</li>
 * </ul>
 *
 * 每次执行的结果写在应用私有目录 dailymind/tick-status.json（独立于后端已有的
 * status.json，不改动现有数据格式），记录最后运行/成功时间、最后失败原因和连续
 * 失败次数，便于排查。状态与日志只写脱敏、截断后的失败原因，不写密钥或原始内容。
 */
public class TickWorker extends Worker {

    private static final String TAG = "DailyMind";
    /** 私有数据目录里后端已有 status.json；定时任务用独立的 tick-status.json。 */
    private static final String STATUS_FILE = "tick-status.json";
    private static final int STATUS_SCHEMA_VERSION = 1;
    /**
     * 一次连续失败里最多允许的重试次数（WorkManager 的 runAttemptCount 上限）。
     * 配合 PeriodicWorkRequest 默认的 30 秒起指数退避，3 次后返回 failure，
     * 不再额外快速唤醒；下一次由 15 分钟周期触发。
     */
    private static final int MAX_RETRY_ATTEMPTS = 3;
    /** 写进日志/状态文件的失败原因最大长度（超出截断）。 */
    private static final int MAX_REASON_LENGTH = 180;

    public TickWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        long startedAt = System.currentTimeMillis();
        Context ctx = getApplicationContext();
        File dataDir = new File(ctx.getFilesDir(), "dailymind");
        try {
            PythonRuntime.ensureStarted(ctx);
            Python.getInstance().getModule("embedded").callAttr("tick", dataDir.getAbsolutePath());
            // tick_once 内部会吞掉单个来源/模型的错误并把结果写进后端 status.json；
            // 这里没有抛出异常就表示这一轮定时任务正常跑完。
            recordSuccess(dataDir, startedAt);
            return Result.success();
        } catch (Throwable t) {
            try {
                return handleFailure(dataDir, t, startedAt) ? Result.retry() : Result.failure();
            } catch (Throwable ignored) {
                // 连失败状态都记录不下时按失败处理，避免无限重试。
                return Result.failure();
            }
        }
    }

    private static void recordSuccess(File dataDir, long startedAt) {
        try {
            JSONObject old = readStatus(dataDir);
            JSONObject next = baseStatus(old);
            String now = Instant.now().toString();
            next.put("lastRunAt", now);
            next.put("lastSuccessAt", now);
            next.put("lastOutcome", "success");
            next.put("consecutiveFailures", 0);
            next.put("retryExhausted", false);
            next.put("lastDurationMs", elapsedMs(startedAt));
            // 保留 lastFailureAt / lastFailureReason 等字段，恢复后仍能看到上一次失败。
            writeStatus(dataDir, next);
        } catch (Throwable e) {
            // 状态文件写失败不能把正常执行变成失败。
            Log.w(TAG, "tick status update failed: " + e.getClass().getSimpleName());
        }
    }

    /** 记录失败并决定是否重试；返回值 true 表示本次返回 Result.retry()。 */
    private boolean handleFailure(File dataDir, Throwable t, long startedAt) {
        FailureInfo info = classifyFailure(t);
        int consecutiveFailures = 1;
        boolean retry;
        boolean statusWritten = false;
        try {
            JSONObject old = readStatus(dataDir);
            int previous = Math.max(0, old.optInt("consecutiveFailures", 0));
            consecutiveFailures = previous + 1;
            retry = info.retryable
                    && getRunAttemptCount() < MAX_RETRY_ATTEMPTS
                    && consecutiveFailures <= MAX_RETRY_ATTEMPTS;

            JSONObject next = baseStatus(old);
            String now = Instant.now().toString();
            next.put("lastRunAt", now);
            next.put("lastFailureAt", now);
            next.put("lastFailureType", info.retryable ? "transient" : "permanent");
            next.put("lastFailureCategory", info.category);
            next.put("lastFailureReason", info.reason);
            next.put("lastOutcome", retry ? "retry" : "failure");
            next.put("consecutiveFailures", consecutiveFailures);
            // 瞬时错误但重试额度用完/被抑制时置 true，便于诊断。
            next.put("retryExhausted", info.retryable && !retry);
            next.put("lastDurationMs", elapsedMs(startedAt));
            statusWritten = writeStatus(dataDir, next);
        } catch (Throwable stateError) {
            // 状态文件坏了也不能让定时任务崩溃；仍按严格上限决定是否重试。
            retry = info.retryable && getRunAttemptCount() < MAX_RETRY_ATTEMPTS;
            Log.w(TAG, "tick status update failed: " + stateError.getClass().getSimpleName());
        }
        Log.w(TAG, "tick " + (retry ? "retry" : "failure")
                + " (" + info.category + ", retryable=" + info.retryable
                + ", consecutiveFailures=" + consecutiveFailures
                + (statusWritten ? "" : ", status=unwritten")
                + "): " + info.reason);
        return retry;
    }

    private static JSONObject readStatus(File dataDir) {
        File file = new File(dataDir, STATUS_FILE);
        if (!file.isFile()) return new JSONObject();
        try {
            if (file.length() > 64 * 1024) return new JSONObject();
            byte[] raw = Files.readAllBytes(file.toPath());
            return new JSONObject(new String(raw, StandardCharsets.UTF_8));
        } catch (Throwable e) {
            // 文件损坏时当作没有历史状态，下一次写入会覆盖成合法 JSON。
            return new JSONObject();
        }
    }

    /** 原子写入状态文件；失败返回 false，调用方不能让状态写入影响定时任务本身。 */
    private static boolean writeStatus(File dataDir, JSONObject status) {
        File tmp = null;
        try {
            if (!dataDir.isDirectory() && !dataDir.mkdirs() && !dataDir.isDirectory()) {
                return false;
            }
            File target = new File(dataDir, STATUS_FILE);
            tmp = new File(dataDir, STATUS_FILE + ".tmp");
            byte[] raw = (status.toString(2) + "\n").getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(raw);
            }
            if (tmp.renameTo(target)) {
                return true;
            }
            // 某些文件系统不能 rename 覆盖旧文件，退化为先删后改名。
            if (target.exists() && !target.delete()) {
                return false;
            }
            return tmp.renameTo(target);
        } catch (Throwable e) {
            Log.w(TAG, "tick status write failed: " + e.getClass().getSimpleName());
            return false;
        } finally {
            // 重命名成功后 tmp 已不存在；失败时清理临时文件。
            if (tmp != null && tmp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }

    private static JSONObject baseStatus(JSONObject old) throws JSONException {
        JSONObject next = new JSONObject();
        next.put("schemaVersion", STATUS_SCHEMA_VERSION);
        next.put("lastRunAt", safeStatusText(old.optString("lastRunAt", "")));
        next.put("lastSuccessAt", safeStatusText(old.optString("lastSuccessAt", "")));
        next.put("lastFailureAt", safeStatusText(old.optString("lastFailureAt", "")));
        next.put("lastFailureType", safeStatusText(old.optString("lastFailureType", "")));
        next.put("lastFailureCategory", safeStatusText(old.optString("lastFailureCategory", "")));
        next.put("lastFailureReason", sanitizeText(old.optString("lastFailureReason", "")));
        next.put("lastOutcome", safeStatusText(old.optString("lastOutcome", "")));
        next.put("consecutiveFailures", Math.max(0, old.optInt("consecutiveFailures", 0)));
        next.put("retryExhausted", old.optBoolean("retryExhausted", false));
        next.put("lastDurationMs", Math.max(0L, old.optLong("lastDurationMs", 0L)));
        return next;
    }

    private static long elapsedMs(long startedAt) {
        return Math.max(0L, System.currentTimeMillis() - startedAt);
    }

    private static String safeStatusText(String value) {
        if (value == null) return "";
        String text = value.replaceAll("[\\r\\n\\t]+", " ").trim();
        return truncate(text, MAX_REASON_LENGTH);
    }

    // ------------------------------------------------------------------ 失败分级

    private static final class FailureInfo {
        final boolean retryable;
        final String category;
        final String reason;

        FailureInfo(boolean retryable, String category, String reason) {
            this.retryable = retryable;
            this.category = category;
            this.reason = reason;
        }
    }

    private static FailureInfo classifyFailure(Throwable t) {
        String reason = sanitizeReason(t);
        Throwable root = t;
        int guard = 0;
        while (root.getCause() != null && root.getCause() != root && guard++ < 8) {
            root = root.getCause();
        }
        String text = (t.getClass().getName() + " " + safeMessage(t) + " "
                + root.getClass().getName() + " " + safeMessage(root)).toLowerCase(Locale.ROOT);

        // 内存不足通常是瞬时的；其他 Error（LinkageError、NoClassDefFoundError、
        // StackOverflowError 等）属于环境/代码问题，不重试。
        if (t instanceof OutOfMemoryError || root instanceof OutOfMemoryError) {
            return new FailureInfo(true, "memory", reason);
        }
        if (t instanceof Error || root instanceof Error) {
            return new FailureInfo(false, "runtime", reason);
        }
        if (containsAny(text, "timeout", "timed out", "timeoutexception")) {
            return new FailureInfo(true, "timeout", reason);
        }
        if (containsAny(text, "connectexception", "unknownhostexception", "network is unreachable",
                "network error", "connection refused", "connection reset", "no route to host",
                "sslhandshake", "sslexception", "ssl error")) {
            return new FailureInfo(true, "network", reason);
        }
        if (t instanceof FileNotFoundException || root instanceof FileNotFoundException) {
            return new FailureInfo(false, "storage", reason);
        }
        if (t instanceof IOException || root instanceof IOException) {
            if (containsAny(text, "permission denied", "read-only file system",
                    "no such file or directory", "not a directory", "is a directory")) {
                return new FailureInfo(false, "storage", reason);
            }
            // 磁盘暂时写满、设备忙等可恢复问题；仍受重试次数上限约束。
            return new FailureInfo(true, "io", reason);
        }
        if (t instanceof PyException || root instanceof PyException || text.contains("pyexception")) {
            if (containsAny(text, "modulenotfounderror", "importerror", "syntaxerror", "indentationerror")) {
                return new FailureInfo(false, "python-import", reason);
            }
            if (containsAny(text, "permissionerror", "filenotfounderror",
                    "isadirectoryerror", "notadirectoryerror")) {
                return new FailureInfo(false, "python-storage", reason);
            }
            if (containsAny(text, "timeout", "timed out", "connectionerror", "connection refused",
                    "connection reset", "temporarily unavailable", "try again", "too many requests",
                    "rate limit", "service unavailable", "bad gateway", "gateway timeout",
                    "memoryerror", "no space left", "resource temporarily unavailable",
                    "broken pipe", "eof occurred")) {
                return new FailureInfo(true, "python-transient", reason);
            }
            // tick_once 内部已经吞掉单个来源/模型的异常；逃逸到 Java 的 Python 异常
            // 通常是配置损坏、代码不兼容、数据格式错误等结构性问题，默认不重试。
            return new FailureInfo(false, "python-error", reason);
        }
        if (containsAny(text, "unsatisfiedlink", "classnotfound", "noclassdef", "nosuchmethod",
                "nosuchfield", "python not started", "python is not started", "already started")) {
            return new FailureInfo(false, "runtime", reason);
        }
        if (t instanceof SecurityException || t instanceof IllegalArgumentException
                || t instanceof IllegalStateException || t instanceof UnsupportedOperationException) {
            return new FailureInfo(false, "configuration", reason);
        }
        if (containsAny(text, "permission denied", "read-only file system")) {
            return new FailureInfo(false, "storage", reason);
        }
        // 没见过的异常：允许有限次重试（受 MAX_RETRY_ATTEMPTS 约束），不会无限唤醒。
        return new FailureInfo(true, "unknown", reason);
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) return true;
        }
        return false;
    }

    private static String safeMessage(Throwable t) {
        try {
            String message = t.getMessage();
            return message == null ? "" : message;
        } catch (Throwable e) {
            return "";
        }
    }

    // ------------------------------------------------------------------ 脱敏与截断

    /** 只保留异常类型 + 脱敏、截断后的消息；不写原始异常对象或堆栈内容。 */
    private static String sanitizeReason(Throwable t) {
        String type = t.getClass().getSimpleName();
        if (type.isEmpty()) type = "Throwable";
        String message = sanitizeText(lastMeaningfulLine(safeMessage(t)));
        if (message.isEmpty()) return truncate(type, MAX_REASON_LENGTH);
        return truncate(type + ": " + message, MAX_REASON_LENGTH);
    }

    /** Python 异常的 message 常是一整段 traceback，真正的原因在最后一个非空行。 */
    private static String lastMeaningfulLine(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        if (!raw.contains("Traceback (most recent call last)")) return raw;
        String[] lines = raw.split("\\r?\\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].trim();
            if (!line.isEmpty()
                    && !line.startsWith("File \"")
                    && !line.startsWith("Traceback")
                    && !line.startsWith("^")) {
                return line;
            }
        }
        return raw;
    }

    /**
     * 失败原因脱敏：去掉 URL（可能带查询串凭据）、Bearer 头、常见 key/token 键值对、
     * 已知密钥前缀和超长不透明 token，只保留可诊断的错误描述。
     */
    private static String sanitizeText(String raw) {
        if (raw == null) return "";
        String text = raw.replaceAll("\\s+", " ").trim();
        if (text.isEmpty()) return "";
        text = text.replaceAll("(?i)https?://\\S+", "[url]");
        text = text.replaceAll("(?i)bearer\\s+[A-Za-z0-9._~+/=-]+", "Bearer [redacted]");
        text = text.replaceAll(
                "(?i)(api[_-]?key|apikey|access[_-]?token|refresh[_-]?token|token|secret|password|passwd|authorization|cookie)\\s*[=:]\\s*[^\\s,;\"']+",
                "$1=[redacted]");
        text = text.replaceAll("(?i)(sk-|xai-|gsk_|AIza)[A-Za-z0-9_-]{6,}", "[redacted]");
        text = text.replaceAll("(?i)(ghp_|gho_|github_pat_|xox[baprs]-)[A-Za-z0-9_-]+", "[redacted]");
        text = text.replaceAll("\\b[A-Za-z0-9+/=_-]{32,}\\b", "[redacted]");
        return text;
    }

    private static String truncate(String text, int maxLength) {
        if (text == null) return "";
        if (text.length() <= maxLength) return text;
        if (maxLength <= 3) return text.substring(0, Math.max(0, maxLength));
        return text.substring(0, maxLength - 3) + "...";
    }
}
