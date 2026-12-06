package com.wifidiag.fingerprint.net;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** HTTP POST 上报，支持超时与有限重试。纯 Java，便于 JVM 单元测试。 */
public final class HttpReporter {

    public static final class Outcome {
        public final boolean success;
        public final String message;
        public final long latencyMs;
        public final int statusCode;
        public final int attempts;

        Outcome(boolean success, String message, long latencyMs,
                int statusCode, int attempts) {
            this.success = success;
            this.message = message;
            this.latencyMs = latencyMs;
            this.statusCode = statusCode;
            this.attempts = attempts;
        }
    }

    public Outcome send(String url, String payload, int timeoutMs, int retryCount) {
        int attempts = Math.max(0, retryCount) + 1;
        long start = System.nanoTime();
        int lastCode = 0;
        String lastMessage = "HTTP 请求失败";

        for (int attempt = 1; attempt <= attempts; attempt++) {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(timeoutMs);
                connection.setReadTimeout(timeoutMs);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type",
                        "application/json; charset=utf-8");
                connection.setRequestProperty("Accept", "application/json");

                byte[] data = payload.getBytes(StandardCharsets.UTF_8);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(data);
                    out.flush();
                }

                int code = connection.getResponseCode();
                lastCode = code;
                String body = readLimited(code >= 200 && code < 300
                        ? connection.getInputStream() : connection.getErrorStream());
                boolean success = code >= 200 && code < 300;
                lastMessage = "HTTP " + code
                        + (body.isEmpty() ? "" : " · " + body);
                if (success) {
                    return new Outcome(true, lastMessage, elapsedMs(start), code, attempt);
                }
                if (!isRetryable(code) || attempt >= attempts) {
                    return new Outcome(false, lastMessage, elapsedMs(start), code, attempt);
                }
            } catch (Exception e) {
                String message = e.getMessage();
                lastMessage = "HTTP 请求失败："
                        + (message == null || message.isEmpty()
                        ? e.getClass().getSimpleName() : message);
                if (attempt >= attempts) {
                    return new Outcome(false, lastMessage, elapsedMs(start),
                            lastCode, attempt);
                }
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }

            try {
                Thread.sleep(500L * attempt);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new Outcome(false, "HTTP 重试被中断", elapsedMs(start),
                        lastCode, attempt);
            }
        }
        return new Outcome(false, lastMessage, elapsedMs(start), lastCode, attempts);
    }

    private static boolean isRetryable(int code) {
        return code >= 500 || code == 408 || code == 429;
    }

    private static String readLimited(InputStream stream) {
        if (stream == null) {
            return "";
        }
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[256];
            int total = 0;
            int read;
            while (total < 512 && (read = in.read(buffer)) != -1) {
                int keep = Math.min(read, 512 - total);
                out.write(buffer, 0, keep);
                total += keep;
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8)
                    .replace('\n', ' ').replace('\r', ' ').trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }
}
