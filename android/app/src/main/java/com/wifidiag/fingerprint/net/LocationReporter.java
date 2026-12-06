package com.wifidiag.fingerprint.net;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.wifidiag.fingerprint.data.ReportLog;
import com.wifidiag.fingerprint.data.ReportLogRepository;
import com.wifidiag.fingerprint.data.ReportSettingsStore;
import com.wifidiag.fingerprint.ml.InferenceEngine;

import org.json.JSONException;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * 上报调度：接收定位结果，按各自周期异步发送 UDP / HTTP。
 * 与定位算法解耦，网络失败只写日志，不阻塞或中断实时定位。
 */
public class LocationReporter {

    public interface Listener {
        void onReportFinished(ReportLog log);
    }

    private final ReportLogRepository logRepository;
    private final UdpReporter udpReporter = new UdpReporter();
    private final HttpReporter httpReporter = new HttpReporter();
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private volatile ReportConfig config;
    private volatile Listener listener;
    private volatile boolean shutdown;

    private long lastUdpElapsed;
    private long lastHttpElapsed;
    private boolean udpInFlight;
    private boolean httpInFlight;

    public LocationReporter(Context context) {
        logRepository = new ReportLogRepository(context);
        config = new ReportSettingsStore(context).load();
    }

    public ReportConfig getConfig() {
        ReportConfig current = config;
        return current == null ? new ReportConfig() : current.copy();
    }

    public void setConfig(ReportConfig newConfig) {
        config = newConfig == null ? null : newConfig.copy();
    }

    public void setListener(Listener newListener) {
        listener = newListener;
    }

    /** 每个定位结果调用一次；是否真正发送由启停状态与上报周期决定。 */
    public void onResult(InferenceEngine.Result result) {
        ReportConfig current = config;
        if (current == null || result == null || shutdown) {
            return;
        }

        long now = SystemClock.elapsedRealtime();
        boolean udpDue = false;
        boolean httpDue = false;
        synchronized (this) {
            if (current.udpEnabled && !udpInFlight && isDue(now, lastUdpElapsed,
                    current.udpIntervalSeconds)) {
                udpDue = true;
                udpInFlight = true;
                lastUdpElapsed = now;
            }
            if (current.httpEnabled && !httpInFlight && isDue(now, lastHttpElapsed,
                    current.httpIntervalSeconds)) {
                httpDue = true;
                httpInFlight = true;
                lastHttpElapsed = now;
            }
        }
        if (!udpDue && !httpDue) {
            return;
        }

        final ReportConfig snapshot = current.copy();
        final String payload;
        try {
            payload = ReportPayload.json(result, snapshot.deviceId);
        } catch (JSONException e) {
            synchronized (this) {
                udpInFlight = udpInFlight && !udpDue;
                httpInFlight = httpInFlight && !httpDue;
            }
            return;
        }

        if (udpDue) {
            submit(() -> {
                try {
                    sendUdp(snapshot, payload);
                } finally {
                    synchronized (LocationReporter.this) {
                        udpInFlight = false;
                    }
                }
            }, true);
        }
        if (httpDue) {
            submit(() -> {
                try {
                    sendHttp(snapshot, payload);
                } finally {
                    synchronized (LocationReporter.this) {
                        httpInFlight = false;
                    }
                }
            }, false);
        }
    }

    public void shutdown() {
        shutdown = true;
        listener = null;
        executor.shutdownNow();
        mainHandler.removeCallbacksAndMessages(null);
    }

    private static boolean isDue(long now, long last, int intervalSeconds) {
        return last == 0L || now - last >= Math.max(1, intervalSeconds) * 1000L;
    }

    private void submit(Runnable task, boolean udp) {
        try {
            executor.execute(task);
        } catch (RejectedExecutionException e) {
            synchronized (this) {
                if (udp) {
                    udpInFlight = false;
                } else {
                    httpInFlight = false;
                }
            }
        }
    }

    private void sendUdp(ReportConfig config, String payload) {
        UdpReporter.Outcome outcome = udpReporter.send(
                config.udpHost, config.udpPort, payload);
        ReportLog log = new ReportLog("udp",
                config.udpHost + ":" + config.udpPort,
                outcome.success, outcome.message, outcome.latencyMs,
                System.currentTimeMillis());
        saveAndNotify(log);
    }

    private void sendHttp(ReportConfig config, String payload) {
        HttpReporter.Outcome outcome = httpReporter.send(
                config.httpUrl, payload, config.httpTimeoutMs, config.httpRetryCount);
        ReportLog log = new ReportLog("http",
                config.httpUrl,
                outcome.success, outcome.message, outcome.latencyMs,
                System.currentTimeMillis());
        saveAndNotify(log);
    }

    private void saveAndNotify(ReportLog log) {
        try {
            logRepository.save(log);
        } catch (Exception ignored) {
            // 日志写入失败不能影响上报本身。
        }
        if (shutdown) {
            return;
        }
        mainHandler.post(() -> {
            Listener current = listener;
            if (!shutdown && current != null) {
                current.onReportFinished(log);
            }
        });
    }
}
