package com.wifidiag.fingerprint;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.wifidiag.fingerprint.data.DeviceId;
import com.wifidiag.fingerprint.data.FingerprintPoint;
import com.wifidiag.fingerprint.data.FingerprintRepository;
import com.wifidiag.fingerprint.data.FingerprintSample;
import com.wifidiag.fingerprint.data.QualityAnalyzer;
import com.wifidiag.fingerprint.data.QualityReport;
import com.wifidiag.fingerprint.data.SampleAp;
import com.wifidiag.fingerprint.ui.MonitorAdapter;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 采集详情：开始/暂停/停止/保存、实时 AP 监视器与质量统计。 */
public class CaptureActivity extends AppCompatActivity implements WifiScanEngine.Listener {

    public static final String EXTRA_POINT_ID = "point_id";

    private static final long FAST_SCAN_INTERVAL_MS = 2000L;
    private static final long DEFAULT_SCAN_INTERVAL_MS = 5000L;
    private static final long SLOW_SCAN_INTERVAL_MS = 10000L;
    /** Android 9+ 会限制主动扫描频率，失败后必须退避，避免高频请求。 */
    private static final long RETRY_DELAY_MS = 20000L;
    private static final long WATCHDOG_MS = 15000L;
    /** 单次保存建议的最少帧数，低于该值时保存前提醒继续采集。 */
    private static final int MIN_SAVE_FRAMES = 10;

    private FingerprintRepository repository;
    private FingerprintPoint point;
    private WifiScanEngine engine;

    private TextView chipState;
    private TextView txtFrames;
    private TextView txtApCount;
    private TextView txtDetail;
    private TextView txtStrongest;
    private TextView txtScanMeta;
    private TextView txtQualityLive;
    private TextView txtMonitorCount;
    private LinearProgressIndicator progress;
    private MaterialButton btnStart;
    private MaterialButton btnPause;
    private MaterialButton btnStop;
    private MaterialButton btnSave;
    private MaterialButton btnClear;

    private MonitorAdapter monitorAdapter;
    private final Map<String, MonitorAdapter.Entry> monitorMap = new LinkedHashMap<>();
    private final List<FingerprintSample> buffer = new ArrayList<>();
    private final Set<Long> bufferedKeys = new HashSet<>();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final SimpleDateFormat timeFormat =
            new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

    private boolean collecting;
    private boolean pendingStart;
    private int failedCount;
    private int targetFrames = 30;
    private long scanIntervalMs = DEFAULT_SCAN_INTERVAL_MS;
    private long lastScanAt;
    private ScanStatusSnapshot.Batch latestBatch;

    private final Runnable watchdog = () -> {
        if (!collecting) {
            return;
        }
        scheduleScan(0L);
    };

    private final Runnable scanTick = () -> {
        if (!collecting || engine == null) {
            return;
        }
        boolean accepted = engine.requestScan();
        if (accepted) {
            handler.removeCallbacks(watchdog);
            handler.postDelayed(watchdog, WATCHDOG_MS);
        } else {
            scheduleScan(RETRY_DELAY_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        long pointId = getIntent().getLongExtra(EXTRA_POINT_ID, -1L);
        repository = new FingerprintRepository(this);
        point = repository.getPoint(pointId);
        if (point == null) {
            Toast.makeText(this, "采集点不存在", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        setContentView(R.layout.activity_capture);
        applyWindowInsets();
        setupToolbar();
        setupViews();
        setupBackHandling();

        engine = new WifiScanEngine(this, this);
        renderStatus(engine.status());
        updateCounters();
        updateScanMeta();
        updateButtons();
    }

    private void applyWindowInsets() {
        View root = findViewById(R.id.capture_root);
        Toolbar toolbar = findViewById(R.id.toolbar);
        int padTop = toolbar.getPaddingTop();
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            toolbar.setPadding(toolbar.getPaddingLeft(), padTop + bars.top,
                    toolbar.getPaddingRight(), toolbar.getPaddingBottom());
            v.setPadding(bars.left, 0, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
    }

    private void setupToolbar() {
        Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setTitle(point.name);
        toolbar.setSubtitle("采集点 #" + point.id + " · F" + point.floorNum);
        toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
        toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
    }

    private void setupViews() {
        chipState = findViewById(R.id.chip_state);
        txtFrames = findViewById(R.id.txt_frames);
        txtApCount = findViewById(R.id.txt_ap_count);
        txtDetail = findViewById(R.id.txt_detail);
        txtStrongest = findViewById(R.id.txt_strongest);
        txtScanMeta = findViewById(R.id.txt_scan_meta);
        txtQualityLive = findViewById(R.id.txt_quality_live);
        txtMonitorCount = findViewById(R.id.txt_monitor_count);
        progress = findViewById(R.id.progress);
        btnStart = findViewById(R.id.btn_start);
        btnPause = findViewById(R.id.btn_pause);
        btnStop = findViewById(R.id.btn_stop);
        btnSave = findViewById(R.id.btn_save);
        btnClear = findViewById(R.id.btn_clear);

        RecyclerView list = findViewById(R.id.list_monitor);
        list.setLayoutManager(new LinearLayoutManager(this));
        monitorAdapter = new MonitorAdapter();
        list.setAdapter(monitorAdapter);

        btnStart.setOnClickListener(v -> startCollection());
        btnPause.setOnClickListener(v -> pauseCollection(
                getString(R.string.capture_detail_paused, buffer.size())));
        btnStop.setOnClickListener(v -> pauseCollection(
                getString(R.string.capture_detail_stopped, buffer.size())));
        btnSave.setOnClickListener(v -> requestSave(false));
        btnClear.setOnClickListener(v -> confirmClear());
        findViewById(R.id.btn_quality).setOnClickListener(v -> showQuality());

        ChipGroup chipTarget = findViewById(R.id.chip_target);
        chipTarget.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) {
                return;
            }
            int checked = checkedIds.get(0);
            if (checked == R.id.chip_30) {
                targetFrames = 30;
            } else if (checked == R.id.chip_50) {
                targetFrames = 50;
            } else if (checked == R.id.chip_100) {
                targetFrames = 100;
            }
        });

        ChipGroup chipInterval = findViewById(R.id.chip_interval);
        chipInterval.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) {
                return;
            }
            int checked = checkedIds.get(0);
            if (checked == R.id.chip_interval_2) {
                scanIntervalMs = FAST_SCAN_INTERVAL_MS;
            } else if (checked == R.id.chip_interval_10) {
                scanIntervalMs = SLOW_SCAN_INTERVAL_MS;
            } else {
                scanIntervalMs = DEFAULT_SCAN_INTERVAL_MS;
            }
        });
    }

    private void setupBackHandling() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (buffer.isEmpty()) {
                    finish();
                    return;
                }
                pauseInternal();
                updateButtons();
                if (buffer.size() < MIN_SAVE_FRAMES) {
                    showLowFrameBackDialog();
                } else {
                    showUnsavedBackDialog();
                }
            }
        });
    }

    private void showLowFrameBackDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.capture_low_frames_title)
                .setMessage(getString(R.string.capture_low_frames_message,
                        buffer.size(), MIN_SAVE_FRAMES))
                .setPositiveButton(R.string.action_save,
                        (d, w) -> saveBuffer(true))
                .setNegativeButton(R.string.capture_continue_collecting,
                        (d, w) -> startCollection())
                .setNeutralButton(R.string.capture_discard, (d, w) -> {
                    buffer.clear();
                    bufferedKeys.clear();
                    finish();
                })
                .show();
    }

    private void showUnsavedBackDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.capture_unsaved_title)
                .setMessage(getString(R.string.capture_unsaved_message, buffer.size()))
                .setPositiveButton(R.string.action_save,
                        (d, w) -> saveBuffer(true))
                .setNegativeButton(R.string.capture_discard, (d, w) -> {
                    buffer.clear();
                    bufferedKeys.clear();
                    finish();
                })
                .setNeutralButton(R.string.action_cancel, null)
                .show();
    }

    // ---------------- 采集控制 ----------------

    private boolean ensureReady() {
        if (engine == null) {
            return false;
        }
        if (!engine.hasWifiManager()) {
            showDialog(getString(R.string.app_name),
                    getString(R.string.capture_no_wifi_service));
            return false;
        }
        if (!engine.hasLocationPermission()) {
            pendingStart = true;
            ScanPermissions.request(this);
            return false;
        }
        if (!engine.isWifiEnabled()) {
            engine.refreshEnvironment();
            ScanPermissions.promptEnableWifi(this);
            return false;
        }
        if (!ScanPermissions.isLocationEnabled(this)) {
            engine.refreshEnvironment();
            ScanPermissions.promptEnableLocation(this);
            return false;
        }
        return true;
    }

    private void startCollection() {
        if (!ensureReady()) {
            return;
        }
        collecting = true;
        pendingStart = false;
        txtDetail.setText(R.string.capture_detail_collecting);
        updateButtons();
        scheduleScan(0L);
    }

    private void pauseCollection(String detail) {
        pauseInternal();
        txtDetail.setText(detail);
        updateButtons();
    }

    private void pauseInternal() {
        collecting = false;
        handler.removeCallbacks(scanTick);
        handler.removeCallbacks(watchdog);
    }

    private void scheduleScan(long delayMillis) {
        handler.removeCallbacks(scanTick);
        handler.removeCallbacks(watchdog);
        if (collecting) {
            handler.postDelayed(scanTick, delayMillis);
        }
    }

    /** 保存前检查帧数，避免只采到 1～3 帧就入库；确认后仍可保存。 */
    private void requestSave(boolean finishAfter) {
        if (buffer.isEmpty()) {
            if (finishAfter) {
                finish();
            } else {
                Toast.makeText(this, R.string.capture_save_empty, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (buffer.size() >= MIN_SAVE_FRAMES) {
            saveBuffer(finishAfter);
            return;
        }
        boolean wasCollecting = collecting;
        pauseInternal();
        updateButtons();
        new AlertDialog.Builder(this)
                .setTitle(R.string.capture_low_frames_title)
                .setMessage(getString(R.string.capture_low_frames_message,
                        buffer.size(), MIN_SAVE_FRAMES))
                .setPositiveButton(R.string.action_save,
                        (d, w) -> saveBuffer(finishAfter))
                .setNegativeButton(R.string.capture_continue_collecting, (d, w) -> {
                    if (wasCollecting) {
                        startCollection();
                    } else {
                        updateButtons();
                        txtDetail.setText(getString(R.string.capture_detail_paused,
                                buffer.size()));
                    }
                })
                .show();
    }

    /** 清空当前采集点的全部样本，保留采集点本身，便于重新采集。 */
    private void confirmClear() {
        if (point == null) {
            return;
        }
        int saved = point.sampleCount;
        int buffered = buffer.size();
        if (saved == 0 && buffered == 0) {
            Toast.makeText(this, R.string.capture_clear_none, Toast.LENGTH_SHORT).show();
            return;
        }
        pauseInternal();
        updateButtons();
        new AlertDialog.Builder(this)
                .setTitle(R.string.capture_clear_title)
                .setMessage(getString(R.string.capture_clear_message, saved, buffered))
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.capture_clear,
                        (d, w) -> clearCurrentPoint())
                .show();
    }

    private void clearCurrentPoint() {
        if (point == null) {
            return;
        }
        int removed = repository.deleteSamples(point.id);
        buffer.clear();
        bufferedKeys.clear();
        point = repository.getPoint(point.id);
        if (point == null) {
            finish();
            return;
        }
        updateCounters();
        updateScanMeta();
        updateLiveQuality();
        updateButtons();
        String message = getString(R.string.capture_clear_done, removed);
        txtDetail.setText(message);
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void saveBuffer(boolean finishAfter) {
        if (buffer.isEmpty()) {
            if (finishAfter) {
                finish();
            } else {
                Toast.makeText(this, R.string.capture_save_empty, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        pauseInternal();
        FingerprintRepository.SaveSummary summary = repository.saveSamples(
                point.id, point.floorNum, new ArrayList<>(buffer));
        buffer.clear();
        bufferedKeys.clear();
        point = repository.getPoint(point.id);
        if (point == null) {
            finish();
            return;
        }
        updateCounters();
        updateScanMeta();
        updateLiveQuality();
        updateButtons();

        String result = getString(R.string.capture_save_result,
                summary.savedFrames, summary.duplicateFrames, summary.skippedFrames);
        Toast.makeText(this, result, Toast.LENGTH_LONG).show();
        txtDetail.setText("已保存 " + summary.savedFrames + " 帧，可继续开始新的采集。");

        if (finishAfter) {
            finish();
            return;
        }
        QualityReport report = repository.analyzePoint(point.id);
        showQualityDialog(report, repository.findSimilarPointNames(point.id), result);
    }

    private void showQuality() {
        List<FingerprintSample> samples = repository.loadSamplesWithAps(point.id);
        if (!buffer.isEmpty()) {
            samples.addAll(buffer);
        }
        if (samples.isEmpty()) {
            showDialog(getString(R.string.capture_quality_title),
                    getString(R.string.capture_quality_empty));
            return;
        }
        QualityReport report = QualityAnalyzer.analyze(samples);
        showQualityDialog(report, repository.findSimilarPointNames(point.id), null);
    }

    // ---------------- 引擎回调 ----------------

    @Override
    public void onStatus(ScanStatusSnapshot status) {
        renderStatus(status);
        if (!collecting) {
            return;
        }
        switch (status.state) {
            case FAILED:
            case THROTTLED:
                failedCount++;
                updateScanMeta();
                txtDetail.setText(status.message + " · 稍后自动重试");
                scheduleScan(RETRY_DELAY_MS);
                break;
            case PERMISSION_DENIED:
            case WIFI_DISABLED:
            case LOCATION_DISABLED:
                pauseInternal();
                txtDetail.setText(status.message + " · 已暂停采集");
                updateButtons();
                break;
            case SCANNING:
                txtDetail.setText(R.string.capture_detail_collecting);
                break;
            default:
                break;
        }
    }

    @Override
    public void onBatch(ScanStatusSnapshot.Batch batch) {
        if (batch == null) {
            return;
        }
        latestBatch = batch;
        lastScanAt = batch.receivedAtMillis;
        handler.removeCallbacks(watchdog);
        updateMonitor(batch);
        updateStrongest(batch);
        updateCounters();
        updateScanMeta();

        if (collecting) {
            FingerprintSample frame = toSample(batch);
            if (frame.scanTimestamp > 0 && bufferedKeys.add(frame.scanTimestamp)) {
                buffer.add(frame);
            }
            updateCounters();
            updateLiveQuality();
            updateScanMeta();
            if (buffer.size() >= targetFrames) {
                pauseInternal();
                txtDetail.setText(R.string.capture_detail_target);
                Toast.makeText(this, R.string.capture_detail_target,
                        Toast.LENGTH_SHORT).show();
            } else {
                scheduleScan(scanIntervalMs);
            }
            updateButtons();
        }
    }

    // ---------------- UI 更新 ----------------

    private void renderStatus(ScanStatusSnapshot status) {
        if (status == null) {
            return;
        }
        chipState.setText(status.state.label);
        chipState.setTextColor(stateColor(status.state));
        progress.setVisibility(status.state == ScanState.SCANNING
                ? View.VISIBLE : View.GONE);
    }

    private void updateCounters() {
        txtFrames.setText(getString(R.string.capture_frames_fmt, buffer.size()));
        int currentAp = latestBatch == null ? 0 : latestBatch.aps.size();
        txtApCount.setText(getString(R.string.capture_ap_fmt, currentAp));
        txtMonitorCount.setText(String.valueOf(monitorMap.size()));
    }

    private void updateScanMeta() {
        String scanTime = lastScanAt > 0
                ? timeFormat.format(new Date(lastScanAt))
                : getString(R.string.value_unknown);
        txtScanMeta.setText(getString(R.string.capture_last_scan_fmt, scanTime)
                + "  |  " + getString(R.string.capture_failed_fmt, failedCount)
                + "  |  " + getString(R.string.capture_saved_fmt, point.sampleCount));
    }

    private void updateLiveQuality() {
        if (buffer.isEmpty()) {
            txtQualityLive.setText("");
            return;
        }
        QualityReport report = QualityAnalyzer.analyze(new ArrayList<>(buffer));
        txtQualityLive.setText(getString(R.string.capture_quality_live_fmt,
                report.frameCount, report.avgApCount,
                report.avgOverlapRatio * 100.0, report.warnings.size()));
    }

    private void updateButtons() {
        btnStart.setEnabled(!collecting);
        btnPause.setEnabled(collecting);
        btnStop.setEnabled(collecting || !buffer.isEmpty());
        btnSave.setEnabled(!buffer.isEmpty());
        btnClear.setEnabled(!collecting && point != null
                && (point.sampleCount > 0 || !buffer.isEmpty()));
    }

    private void updateMonitor(ScanStatusSnapshot.Batch batch) {
        for (WifiAp ap : batch.aps) {
            String key = ap.key();
            if (key.isEmpty()) {
                continue;
            }
            MonitorAdapter.Entry entry = monitorMap.get(key);
            if (entry == null) {
                entry = new MonitorAdapter.Entry();
                entry.bssid = ap.bssid;
                entry.firstSeen = batch.receivedAtMillis;
                monitorMap.put(key, entry);
            }
            if (ap.ssid != null && !ap.ssid.isEmpty()) {
                entry.ssid = ap.ssid;
            }
            entry.rssi = ap.rssi;
            entry.frequency = ap.frequency;
            entry.channel = ap.channel;
            entry.band = ap.band;
            entry.lastSeen = batch.receivedAtMillis;
        }
        List<MonitorAdapter.Entry> entries = new ArrayList<>(monitorMap.values());
        entries.sort((a, b) -> Integer.compare(b.rssi, a.rssi));
        if (entries.size() > 300) {
            entries = entries.subList(0, 300);
        }
        monitorAdapter.setItems(entries);
    }

    private void updateStrongest(ScanStatusSnapshot.Batch batch) {
        WifiAp strongest = null;
        for (WifiAp ap : batch.aps) {
            if (strongest == null || ap.rssi > strongest.rssi) {
                strongest = ap;
            }
        }
        if (strongest == null) {
            txtStrongest.setText("");
            return;
        }
        String name = strongest.ssid == null || strongest.ssid.isEmpty()
                ? "(隐藏 SSID)" : strongest.ssid;
        txtStrongest.setText(getString(R.string.capture_strongest_fmt, name, strongest.rssi));
    }

    private FingerprintSample toSample(ScanStatusSnapshot.Batch batch) {
        FingerprintSample sample = new FingerprintSample();
        sample.pointId = point.id;
        sample.floorNum = point.floorNum;
        sample.scanTimestamp = batch.key;
        sample.collectedAt = batch.receivedAtMillis;
        sample.deviceId = DeviceId.get(this);
        for (WifiAp ap : batch.aps) {
            SampleAp sampleAp = new SampleAp();
            sampleAp.bssid = ap.bssid;
            sampleAp.ssid = ap.ssid;
            sampleAp.rssi = ap.rssi;
            sampleAp.frequency = ap.frequency;
            sampleAp.apTimestamp = ap.timestamp > 0 ? ap.timestamp : batch.key;
            sample.aps.add(sampleAp);
        }
        sample.apCount = sample.aps.size();
        return sample;
    }

    private int stateColor(ScanState state) {
        switch (state) {
            case SUCCESS:
                return 0xFF2E7D32;
            case FAILED:
            case PERMISSION_DENIED:
                return 0xFFC62828;
            case WIFI_DISABLED:
            case LOCATION_DISABLED:
            case THROTTLED:
                return 0xFFEF6C00;
            case SCANNING:
                return 0xFF1565C0;
            default:
                return 0xFF546E7A;
        }
    }

    private void showQualityDialog(QualityReport report, List<String> similarPoints,
                                   String prefix) {
        StringBuilder sb = new StringBuilder();
        if (prefix != null && !prefix.isEmpty()) {
            sb.append(prefix).append("\n\n");
        }
        sb.append("帧数：").append(report.frameCount).append('\n');
        sb.append(String.format(Locale.US,
                "每帧 AP：平均 %.1f（%d ~ %d），标准差 %.1f\n",
                report.avgApCount, report.minApCount, report.maxApCount,
                report.apCountStd));
        sb.append(String.format(Locale.US, "相邻批次重合率：%.0f%%\n",
                report.avgOverlapRatio * 100.0));
        if (report.avgIntervalMillis > 0) {
            sb.append(String.format(Locale.US, "平均扫描间隔：%.1f 秒\n",
                    report.avgIntervalMillis / 1000.0));
        }
        sb.append("评级：").append(report.grade).append('\n');
        if (report.warnings.isEmpty()) {
            sb.append("异常提示：未发现明显异常\n");
        } else {
            sb.append("异常提示：\n");
            for (String warning : report.warnings) {
                sb.append("· ").append(warning).append('\n');
            }
        }
        if (similarPoints != null && !similarPoints.isEmpty()) {
            sb.append("\n相似采集点：")
                    .append(TextUtils.join("、", similarPoints)).append('\n');
        }
        if (!report.apStats.isEmpty()) {
            sb.append("\nAP 统计（按平均 RSSI 前 10）：\n");
            int shown = Math.min(10, report.apStats.size());
            for (int i = 0; i < shown; i++) {
                QualityReport.ApStat stat = report.apStats.get(i);
                sb.append(String.format(Locale.US, "%s  %.0f dBm  ±%.1f  %.0f%%\n",
                        stat.bssid, stat.meanRssi, stat.stdRssi,
                        stat.appearanceRate * 100.0));
            }
        }
        showDialog(getString(R.string.capture_quality_title), sb.toString());
    }

    private void showDialog(String title, String message) {
        if (isFinishing()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("知道了", null)
                .show();
    }

    // ---------------- 权限与生命周期 ----------------

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != ScanPermissions.REQUEST_CODE || engine == null) {
            return;
        }
        if (ScanPermissions.hasFineLocation(this)) {
            engine.refreshEnvironment();
            if (pendingStart) {
                pendingStart = false;
                startCollection();
            }
        } else {
            pendingStart = false;
            engine.refreshEnvironment();
            ScanPermissions.showMissingPermissionDialog(this);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (engine != null) {
            engine.register();
            renderStatus(engine.status());
        }
        updateCounters();
        updateScanMeta();
        updateButtons();
        if (!collecting && !buffer.isEmpty()) {
            txtDetail.setText(getString(R.string.capture_detail_paused, buffer.size()));
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        pauseInternal();
        if (engine != null) {
            engine.unregister();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        if (engine != null) {
            engine.close();
            engine = null;
        }
    }
}
