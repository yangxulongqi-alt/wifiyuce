package com.wifidiag.fingerprint;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

/**
 * Android 原生 Wi-Fi 扫描引擎：注册系统广播 → 请求扫描 → 等待广播 →
 * 读取真实结果 → 按扫描时间戳去重形成批次。绝不使用固定 sleep 或读取旧缓存冒充新数据。
 */
public final class WifiScanEngine {

    private static final String TAG = "WifiScanEngine";

    public interface Listener {
        void onStatus(ScanStatusSnapshot status);

        void onBatch(ScanStatusSnapshot.Batch batch);
    }

    private final Context appContext;
    private final WifiManager wifiManager;
    private final LocationManager locationManager;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (WifiManager.SCAN_RESULTS_AVAILABLE_ACTION.equals(intent.getAction())) {
                handleScanResults(intent);
            }
        }
    };

    private boolean receiverRegistered = false;
    private boolean closed = false;

    private ScanState state = ScanState.UNINITIALIZED;
    private String message = "扫描引擎尚未启动";
    private int requestCount = 0;
    private int apCount = 0;
    private long lastScanAtMillis = 0L;
    private long lastDurationMillis = 0L;
    private long lastIntervalMillis = 0L;
    private boolean resultsUpdated = false;
    private long requestStartedAtElapsed = 0L;
    private long lastBatchKey = 0L;

    public WifiScanEngine(Context context, Listener listener) {
        this.appContext = context.getApplicationContext();
        this.wifiManager = (WifiManager) appContext.getSystemService(Context.WIFI_SERVICE);
        this.locationManager =
                (LocationManager) appContext.getSystemService(Context.LOCATION_SERVICE);
        this.listener = listener;
    }

    public void register() {
        if (receiverRegistered) {
            return;
        }
        IntentFilter filter = new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            appContext.registerReceiver(receiver, filter);
        }
        receiverRegistered = true;
        refreshEnvironment();
    }

    public void unregister() {
        if (!receiverRegistered) {
            return;
        }
        try {
            appContext.unregisterReceiver(receiver);
        } catch (IllegalArgumentException e) {
            Log.w(TAG, "注销扫描广播接收器时发现未注册", e);
        } finally {
            receiverRegistered = false;
        }
    }

    public void close() {
        closed = true;
        unregister();
        mainHandler.removeCallbacksAndMessages(null);
    }

    /** 重新检查 Wi-Fi、权限、定位服务，并把结果推给 UI。 */
    public void refreshEnvironment() {
        boolean wifiAvailable = wifiManager != null;
        boolean wifiEnabled = wifiAvailable && wifiManager.isWifiEnabled();
        boolean permissionGranted = ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean locationEnabled = isLocationEnabled();

        PrerequisiteEvaluator.Result result = PrerequisiteEvaluator.evaluate(
                wifiAvailable, wifiEnabled, permissionGranted, locationEnabled);
        setState(result.state, result.message);
        emitStatus();
    }

    /**
     * 请求一次主动扫描。返回 false 表示系统拒绝（常见为频率限制）。
     * 不会因为返回 true 就认为已经拿到新数据，仍以广播为准。
     */
    public boolean requestScan() {
        if (!receiverRegistered) {
            register();
        }
        PrerequisiteEvaluator.Result result = evaluateCurrent();
        if (result.state != ScanState.READY && result.state != ScanState.SUCCESS) {
            setState(result.state, result.message);
            emitStatus();
            return false;
        }

        requestCount += 1;
        Log.i(TAG, "requestScan #" + requestCount);
        requestStartedAtElapsed = SystemClock.elapsedRealtime();
        resultsUpdated = false;
        setState(ScanState.SCANNING, "扫描请求已发出，等待系统 SCAN_RESULTS_AVAILABLE 广播");
        emitStatus();

        boolean accepted;
        try {
            accepted = wifiManager != null && wifiManager.startScan();
        } catch (SecurityException e) {
            Log.e(TAG, "startScan 被权限拒绝", e);
            setState(ScanState.PERMISSION_DENIED, "系统拒绝扫描：缺少定位权限");
            emitStatus();
            return false;
        } catch (Exception e) {
            Log.e(TAG, "startScan 调用失败", e);
            setState(ScanState.FAILED, "扫描请求异常：" + e.getMessage());
            emitStatus();
            return false;
        }

        if (!accepted) {
            setState(ScanState.THROTTLED,
                    "系统拒绝本次扫描请求（可能触发扫描频率限制），请稍后重试");
            emitStatus();
        }
        return accepted;
    }

    public ScanStatusSnapshot status() {
        return new ScanStatusSnapshot(state, message, requestCount, apCount,
                lastScanAtMillis, lastDurationMillis, lastIntervalMillis, resultsUpdated);
    }

    public boolean hasLocationPermission() {
        return ContextCompat.checkSelfPermission(appContext,
                Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public boolean isWifiEnabled() {
        return wifiManager != null && wifiManager.isWifiEnabled();
    }

    public boolean hasWifiManager() {
        return wifiManager != null;
    }

    private PrerequisiteEvaluator.Result evaluateCurrent() {
        boolean wifiAvailable = wifiManager != null;
        boolean wifiEnabled = wifiAvailable && wifiManager.isWifiEnabled();
        boolean permissionGranted = hasLocationPermission();
        return PrerequisiteEvaluator.evaluate(
                wifiAvailable, wifiEnabled, permissionGranted, isLocationEnabled());
    }

    private boolean isLocationEnabled() {
        if (locationManager == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return locationManager.isLocationEnabled();
        }
        try {
            return locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                    || locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        } catch (Exception e) {
            return false;
        }
    }

    private void handleScanResults(Intent intent) {
        if (closed) {
            return;
        }
        boolean updated = intent.getBooleanExtra(
                WifiManager.EXTRA_RESULTS_UPDATED, false);
        if (!updated) {
            resultsUpdated = false;
            if (requestStartedAtElapsed == 0L) {
                // 成功批次之后系统可能再补发一次“结果未更新”的广播，
                // 此时没有待处理的扫描请求，不应覆盖刚拿到的有效批次状态。
                Log.d(TAG, "忽略不同步的扫描广播：当前没有待处理请求");
                return;
            }
            requestStartedAtElapsed = 0L;
            setState(ScanState.FAILED,
                    "系统广播显示本次扫描结果未更新，不读取旧缓存");
            emitStatus();
            return;
        }

        List<ScanResult> rawResults;
        try {
            rawResults = wifiManager == null ? null : wifiManager.getScanResults();
        } catch (SecurityException e) {
            Log.e(TAG, "getScanResults 被权限拒绝", e);
            setState(ScanState.PERMISSION_DENIED, "读取扫描结果被拒绝：定位权限不足");
            emitStatus();
            return;
        } catch (Exception e) {
            Log.e(TAG, "getScanResults 调用失败", e);
            setState(ScanState.FAILED, "读取扫描结果失败：" + e.getMessage());
            emitStatus();
            return;
        }

        List<WifiAp> aps = new ArrayList<>();
        if (rawResults != null) {
            for (ScanResult result : rawResults) {
                WifiAp ap = toWifiAp(result);
                if (ap != null) {
                    aps.add(ap);
                }
            }
        }
        List<WifiAp> clean = ScanBatchBuilder.sanitize(aps);
        if (clean.isEmpty()) {
            resultsUpdated = false;
            setState(ScanState.FAILED,
                    "本次扫描没有返回有效 AP（请检查定位服务与权限）");
            emitStatus();
            return;
        }

        long batchKey = ScanBatchBuilder.batchKey(clean);
        if (!ScanBatchBuilder.isNewBatch(batchKey, lastBatchKey)) {
            Log.d(TAG, "忽略重复扫描广播，batchKey=" + batchKey);
            return;
        }

        long now = System.currentTimeMillis();
        long duration = requestStartedAtElapsed > 0
                ? SystemClock.elapsedRealtime() - requestStartedAtElapsed : 0L;
        long interval = lastScanAtMillis > 0 ? now - lastScanAtMillis : 0L;

        lastBatchKey = batchKey;
        Log.i(TAG, "new batch key=" + batchKey + " aps=" + clean.size());
        lastScanAtMillis = now;
        lastDurationMillis = duration;
        lastIntervalMillis = interval;
        apCount = clean.size();
        resultsUpdated = true;
        requestStartedAtElapsed = 0L;
        setState(ScanState.SUCCESS,
                "已收到新的真实扫描批次，共 " + clean.size() + " 个 AP");

        final ScanStatusSnapshot.Batch batch =
                new ScanStatusSnapshot.Batch(batchKey, now, clean);
        emitStatus();
        mainHandler.post(() -> listener.onBatch(batch));
    }

    private WifiAp toWifiAp(ScanResult result) {
        if (result == null) {
            return null;
        }
        WifiAp ap = new WifiAp();
        ap.bssid = result.BSSID == null ? "" : result.BSSID;
        ap.ssid = readSsid(result);
        ap.hidden = ap.ssid.isEmpty();
        ap.rssi = result.level;
        ap.frequency = result.frequency;
        ap.channelWidth = result.channelWidth;
        ap.timestamp = result.timestamp;
        ap.capabilities = result.capabilities == null ? "" : result.capabilities;
        ap.channel = ScanMath.channelFor(result.frequency);
        ap.band = ScanMath.bandFor(result.frequency);
        ap.security = ScanMath.securityFor(result.capabilities);
        ap.lastSeen = System.currentTimeMillis();
        return ap;
    }

    @SuppressWarnings("deprecation")
    private String readSsid(ScanResult result) {
        String ssid = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                android.net.wifi.WifiSsid wifiSsid = result.getWifiSsid();
                if (wifiSsid != null) {
                    ssid = wifiSsid.toString();
                    if (ssid != null && ssid.length() >= 2
                            && ssid.startsWith("\"") && ssid.endsWith("\"")) {
                        ssid = ssid.substring(1, ssid.length() - 1);
                    }
                }
            } catch (Exception ignored) {
                // 退回旧字段
            }
        }
        if (ssid == null) {
            ssid = result.SSID;
        }
        return ssid == null ? "" : ssid;
    }

    private void setState(ScanState newState, String newMessage) {
        this.state = newState;
        this.message = newMessage;
    }

    private void emitStatus() {
        if (closed) {
            return;
        }
        final ScanStatusSnapshot snapshot = status();
        mainHandler.post(() -> listener.onStatus(snapshot));
    }
}
