package com.wifidiag.fingerprint.ui;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.wifidiag.fingerprint.MainActivity;
import com.wifidiag.fingerprint.R;
import com.wifidiag.fingerprint.ScanPermissions;
import com.wifidiag.fingerprint.ScanStatusSnapshot;
import com.wifidiag.fingerprint.WifiAp;
import com.wifidiag.fingerprint.WifiScanEngine;
import com.wifidiag.fingerprint.data.InferenceRecord;
import com.wifidiag.fingerprint.data.InferenceRepository;
import com.wifidiag.fingerprint.data.InferenceSettingsStore;
import com.wifidiag.fingerprint.data.ModelRepository;
import com.wifidiag.fingerprint.data.ReportLog;
import com.wifidiag.fingerprint.data.ReportLogRepository;
import com.wifidiag.fingerprint.data.ReportSettingsStore;
import com.wifidiag.fingerprint.ml.HeightEstimator;
import com.wifidiag.fingerprint.ml.InferenceConfig;
import com.wifidiag.fingerprint.ml.InferenceEngine;
import com.wifidiag.fingerprint.ml.KnnModel;
import com.wifidiag.fingerprint.ml.LocationSmoother;
import com.wifidiag.fingerprint.net.LocationReporter;
import com.wifidiag.fingerprint.net.ReportConfig;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 实时定位页：新扫描批次推理、可信度、相对高度、平滑与历史记录。 */
public class InferenceFragment extends Fragment {

    private static final long SCAN_INTERVAL_MS = 5000L;
    private static final long RETRY_DELAY_MS = 20000L;
    private static final long WATCHDOG_MS = 15000L;
    private static final int HISTORY_LIMIT = 20;

    private TextView chipState;
    private TextView txtModel;
    private TextView txtFloor;
    private TextView txtHeight;
    private TextView txtHint;
    private TextView txtSmoothed;
    private TextView txtScore;
    private TextView txtAp;
    private TextView txtMatched;
    private TextView txtScanTime;
    private TextView txtInferTime;
    private TextView txtScanState;
    private TextView txtReason;
    private TextView txtHistory;
    private TextView txtReportSummary;
    private TextView txtReportLast;
    private LinearProgressIndicator progress;
    private MaterialButton btnStart;
    private MaterialButton btnStop;
    private MaterialButton btnSettings;
    private MaterialButton btnReportSettings;
    private MaterialButton btnReportLogs;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat timeFormat =
            new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
    private final SimpleDateFormat historyFormat =
            new SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault());

    private ModelRepository modelRepository;
    private InferenceRepository inferenceRepository;
    private InferenceSettingsStore settingsStore;
    private ReportSettingsStore reportSettingsStore;
    private ReportLogRepository reportLogRepository;
    private LocationReporter reporter;
    private final LocationSmoother smoother = new LocationSmoother();

    private KnnModel model;
    private InferenceConfig config = new InferenceConfig();
    private boolean active;
    private boolean pendingStart;
    private long lastBatchKey;

    private final Runnable watchdog = () -> {
        if (!active) {
            return;
        }
        scheduleScan(0L);
    };

    private final Runnable scanTick = () -> {
        if (!active) {
            return;
        }
        WifiScanEngine engine = engine();
        if (engine == null) {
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

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_inference, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        chipState = view.findViewById(R.id.chip_inference_state);
        txtModel = view.findViewById(R.id.txt_inference_model);
        txtFloor = view.findViewById(R.id.txt_floor_value);
        txtHeight = view.findViewById(R.id.txt_height_value);
        txtHint = view.findViewById(R.id.txt_inference_hint);
        txtSmoothed = view.findViewById(R.id.txt_inference_smoothed);
        txtScore = view.findViewById(R.id.txt_inference_score);
        txtAp = view.findViewById(R.id.txt_inference_ap);
        txtMatched = view.findViewById(R.id.txt_inference_matched);
        txtScanTime = view.findViewById(R.id.txt_inference_scan_time);
        txtInferTime = view.findViewById(R.id.txt_inference_infer_time);
        txtScanState = view.findViewById(R.id.txt_inference_scan_state);
        txtReason = view.findViewById(R.id.txt_inference_reason);
        txtHistory = view.findViewById(R.id.txt_inference_history);
        txtReportSummary = view.findViewById(R.id.txt_report_summary);
        txtReportLast = view.findViewById(R.id.txt_report_last);
        progress = view.findViewById(R.id.progress_inference);
        btnStart = view.findViewById(R.id.btn_inference_start);
        btnStop = view.findViewById(R.id.btn_inference_stop);
        btnSettings = view.findViewById(R.id.btn_inference_settings);
        btnReportSettings = view.findViewById(R.id.btn_report_settings);
        btnReportLogs = view.findViewById(R.id.btn_report_logs);

        modelRepository = new ModelRepository(requireContext());
        inferenceRepository = new InferenceRepository(requireContext());
        settingsStore = new InferenceSettingsStore(requireContext());
        reportSettingsStore = new ReportSettingsStore(requireContext());
        reportLogRepository = new ReportLogRepository(requireContext());
        config = settingsStore.load();
        reporter = new LocationReporter(requireContext());
        reporter.setListener(this::renderReportLast);

        btnStart.setOnClickListener(v -> startInference());
        btnStop.setOnClickListener(v -> stopInference(true));
        btnSettings.setOnClickListener(v -> showSettingsDialog());
        btnReportSettings.setOnClickListener(v -> showReportSettingsDialog());
        btnReportLogs.setOnClickListener(v -> showReportLogsDialog());

        renderIdle();
        updateButtons();
        loadModel(false);
        loadHistory();
        renderReportSummary();
        loadReportLast();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden) {
            config = settingsStore.load();
            loadModel(false);
            loadHistory();
            renderReportSummary();
            loadReportLast();
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        if (active) {
            scheduleScan(0L);
        }
    }

    @Override
    public void onStop() {
        super.onStop();
        handler.removeCallbacks(scanTick);
        handler.removeCallbacks(watchdog);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (reporter != null) {
            reporter.shutdown();
            reporter = null;
        }
        executor.shutdownNow();
        handler.removeCallbacksAndMessages(null);
    }

    // ---------------- 模型与历史 ----------------

    private void loadModel(boolean announce) {
        executor.execute(() -> {
            KnnModel loaded = null;
            String error = null;
            try {
                loaded = modelRepository.loadLatest();
            } catch (Exception e) {
                error = e.getMessage() == null ? "" : e.getMessage();
            }
            final KnnModel resultModel = loaded;
            final String resultError = error;
            post(() -> {
                boolean versionChanged = (model == null && resultModel != null)
                        || (model != null && resultModel != null
                        && model.version != resultModel.version)
                        || (model != null && resultModel == null);
                model = resultModel;
                if (resultModel == null) {
                    txtModel.setText(resultError == null
                            ? getString(R.string.inference_model_none)
                            : getString(R.string.inference_model_failed_fmt, resultError));
                    if (active) {
                        stopInference(false);
                        txtHint.setText(R.string.inference_not_trained);
                    }
                } else {
                    txtModel.setText(getString(R.string.inference_model_loaded_fmt,
                            resultModel.version));
                    if (versionChanged) {
                        smoother.reset();
                    }
                }
                if (announce) {
                    toast(getString(R.string.inference_model_loaded_fmt,
                            resultModel == null ? 0 : resultModel.version));
                }
            });
        });
    }

    private void loadHistory() {
        executor.execute(() -> {
            String text;
            try {
                List<InferenceRecord> records = inferenceRepository.listRecent(HISTORY_LIMIT);
                text = buildHistory(records);
            } catch (Exception e) {
                text = getString(R.string.inference_history_empty);
            }
            final String result = text;
            post(() -> {
                if (txtHistory != null) {
                    txtHistory.setText(result);
                }
            });
        });
    }

    private String buildHistory(List<InferenceRecord> records) {
        if (records == null || records.isEmpty()) {
            return getString(R.string.inference_history_empty);
        }
        StringBuilder builder = new StringBuilder();
        for (InferenceRecord record : records) {
            if (builder.length() > 0) {
                builder.append('\n');
            }
            String time = historyFormat.format(new Date(record.inferredAt));
            InferenceEngine.Status status = InferenceEngine.Status.fromKey(record.status);
            String statusLabel = status == null
                    ? (record.status == null ? "" : record.status) : status.label;
            if (record.floor != null) {
                String height = record.estimatedHeight == null
                        ? "--" : HeightEstimator.formatMeters(record.estimatedHeight);
                builder.append(getString(R.string.inference_history_item_fmt,
                        time, record.floor, height, statusLabel,
                        record.matchScore, record.matchedApCount));
            } else {
                builder.append(getString(R.string.inference_history_item_none_fmt,
                        time, statusLabel, record.matchScore, record.matchedApCount));
            }
        }
        return builder.toString();
    }

    // ---------------- 开始 / 停止 ----------------

    private void startInference() {
        if (active) {
            return;
        }
        if (model == null) {
            showError(getString(R.string.inference_not_trained));
            loadModel(false);
            return;
        }
        MainActivity activity = activity();
        WifiScanEngine engine = engine();
        if (activity == null || engine == null) {
            return;
        }
        if (!engine.hasWifiManager()) {
            showError(getString(R.string.inference_no_wifi));
            return;
        }
        if (!engine.hasLocationPermission()) {
            pendingStart = true;
            ScanPermissions.request(activity);
            return;
        }
        if (!engine.isWifiEnabled()) {
            pendingStart = true;
            engine.refreshEnvironment();
            ScanPermissions.promptEnableWifi(activity);
            return;
        }
        if (!ScanPermissions.isLocationEnabled(activity)) {
            pendingStart = true;
            engine.refreshEnvironment();
            ScanPermissions.promptEnableLocation(activity);
            return;
        }
        activate(true);
    }

    private void activate(boolean requestNow) {
        pendingStart = false;
        active = true;
        lastBatchKey = 0L;
        smoother.reset();
        chipState.setText(R.string.inference_state_running);
        chipState.setTextColor(color(R.color.brand));
        txtHint.setText(R.string.inference_started);
        progress.setVisibility(View.VISIBLE);
        updateButtons();
        if (requestNow) {
            scheduleScan(0L);
        } else {
            handler.removeCallbacks(scanTick);
            handler.removeCallbacks(watchdog);
            handler.postDelayed(watchdog, WATCHDOG_MS);
        }
    }

    private void stopInference(boolean announce) {
        active = false;
        pendingStart = false;
        handler.removeCallbacks(scanTick);
        handler.removeCallbacks(watchdog);
        progress.setVisibility(View.GONE);
        updateButtons();
        if (announce) {
            chipState.setText(R.string.inference_state_idle);
            chipState.setTextColor(color(R.color.text_secondary));
            txtHint.setText(R.string.inference_stopped);
        }
    }

    private void updateButtons() {
        if (btnStart == null) {
            return;
        }
        btnStart.setEnabled(!active);
        btnStop.setEnabled(active);
    }

    private void scheduleScan(long delayMillis) {
        handler.removeCallbacks(scanTick);
        handler.removeCallbacks(watchdog);
        if (active) {
            handler.postDelayed(scanTick, delayMillis);
        }
    }

    private boolean ensurePendingStart(ScanStatusSnapshot status) {
        MainActivity activity = activity();
        WifiScanEngine engine = engine();
        if (activity == null || engine == null) {
            pendingStart = false;
            return false;
        }
        if (status == null) {
            return false;
        }
        if (status.state == com.wifidiag.fingerprint.ScanState.PERMISSION_DENIED
                || status.state == com.wifidiag.fingerprint.ScanState.WIFI_DISABLED
                || status.state == com.wifidiag.fingerprint.ScanState.LOCATION_DISABLED) {
            pendingStart = false;
            txtHint.setText(status.message);
            return false;
        }
        if (engine.hasLocationPermission() && engine.isWifiEnabled()
                && ScanPermissions.isLocationEnabled(activity)) {
            boolean scanning = status.state == com.wifidiag.fingerprint.ScanState.SCANNING;
            activate(!scanning);
            return true;
        }
        return false;
    }

    // ---------------- 引擎回调（由 MainActivity 转发） ----------------

    public void onStatus(ScanStatusSnapshot status) {
        if (status == null || txtScanState == null) {
            return;
        }
        txtScanState.setText(getString(R.string.inference_scan_state_fmt,
                status.state.label + " · " + status.message));
        if (pendingStart) {
            if (ensurePendingStart(status) || !pendingStart) {
                return;
            }
        }
        if (!active) {
            return;
        }
        switch (status.state) {
            case FAILED:
            case THROTTLED:
                txtHint.setText(status.message + " · 稍后自动重试");
                scheduleScan(RETRY_DELAY_MS);
                break;
            case PERMISSION_DENIED:
            case WIFI_DISABLED:
            case LOCATION_DISABLED:
                active = false;
                handler.removeCallbacks(scanTick);
                handler.removeCallbacks(watchdog);
                progress.setVisibility(View.GONE);
                updateButtons();
                txtHint.setText(status.message + " · 已暂停定位");
                break;
            case SCANNING:
                txtHint.setText(R.string.inference_waiting_scan);
                break;
            default:
                break;
        }
    }

    public void onBatch(ScanStatusSnapshot.Batch batch) {
        if (batch == null || !active) {
            return;
        }
        if (batch.key == lastBatchKey) {
            return;
        }
        lastBatchKey = batch.key;
        handler.removeCallbacks(watchdog);
        if (model == null) {
            txtHint.setText(R.string.inference_not_trained);
            scheduleScan(SCAN_INTERVAL_MS);
            return;
        }

        Map<String, Integer> scan = new HashMap<>();
        for (WifiAp ap : batch.aps) {
            if (ap == null || ap.bssid == null) {
                continue;
            }
            String bssid = ap.bssid.trim().toUpperCase(Locale.US);
            if (bssid.isEmpty() || ap.rssi >= 0) {
                continue;
            }
            Integer existing = scan.get(bssid);
            if (existing == null || ap.rssi > existing) {
                scan.put(bssid, ap.rssi);
            }
        }

        InferenceEngine.Result result = InferenceEngine.infer(
                scan, model, config, smoother,
                batch.receivedAtMillis, System.currentTimeMillis());
        renderResult(result);
        if (reporter != null) {
            reporter.onResult(result);
        }

        final InferenceEngine.Result saved = result;
        executor.execute(() -> {
            try {
                inferenceRepository.save(saved);
            } catch (Exception ignored) {
                // 保存失败不影响实时定位展示。
            }
        });
        loadHistory();
        scheduleScan(SCAN_INTERVAL_MS);
    }

    private void renderResult(InferenceEngine.Result result) {
        chipState.setText(result.status.label);
        chipState.setTextColor(statusColor(result.status));
        txtFloor.setText(result.floor == null ? "--" : "F" + result.floor);
        txtHeight.setText(result.floor == null
                ? "--" : HeightEstimator.formatMeters(result.relativeHeight));

        if (result.floor == null) {
            txtSmoothed.setText(R.string.inference_smoothed_none);
        } else if (result.smoothedFloor == null) {
            txtSmoothed.setText(R.string.inference_smoothed_none);
        } else if (result.smoothedFloor == result.floor) {
            txtSmoothed.setText(getString(R.string.inference_smoothed_same_fmt,
                    result.smoothedFloor));
        } else {
            txtSmoothed.setText(getString(R.string.inference_smoothed_fmt,
                    result.smoothedFloor));
        }

        txtScore.setText(getString(R.string.inference_score_fmt, result.score));
        txtAp.setText(getString(R.string.inference_ap_hit_fmt,
                result.knownApCount, result.totalFeatures));
        txtMatched.setText(getString(R.string.inference_matched_fmt,
                result.matchedApCount));
        txtScanTime.setText(getString(R.string.inference_scan_time_fmt,
                formatTime(result.scanTimeMillis)));
        txtInferTime.setText(getString(R.string.inference_infer_time_fmt,
                formatTime(result.inferredAtMillis)));
        if (result.reason == null || result.reason.isEmpty()) {
            txtReason.setVisibility(View.GONE);
        } else {
            txtReason.setVisibility(View.VISIBLE);
            txtReason.setText(getString(R.string.inference_reason_fmt, result.reason));
        }
        txtHint.setText(result.status == InferenceEngine.Status.SUCCESS
                ? getString(R.string.inference_state_running)
                : result.status.label
                + (result.hasCandidate && result.floor != null
                ? " · 候选楼层 F" + result.floor : ""));
    }

    private void renderIdle() {
        chipState.setText(R.string.inference_state_idle);
        chipState.setTextColor(color(R.color.text_secondary));
        txtFloor.setText("--");
        txtHeight.setText("--");
        txtHint.setText(R.string.inference_state_idle);
        txtSmoothed.setText(R.string.inference_smoothed_none);
        txtScore.setText("--");
        txtAp.setText("--");
        txtMatched.setText("--");
        txtScanTime.setText("--");
        txtInferTime.setText("--");
        txtScanState.setText("--");
        txtReason.setVisibility(View.GONE);
        progress.setVisibility(View.GONE);
    }

    // ---------------- 定位设置 ----------------

    private void showSettingsDialog() {
        View content = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_inference_settings, null, false);
        EditText inputBaseFloor = content.findViewById(R.id.input_base_floor);
        EditText inputBaseHeight = content.findViewById(R.id.input_base_height);
        EditText inputDefaultHeight = content.findViewById(R.id.input_default_floor_height);
        EditText inputFloorHeights = content.findViewById(R.id.input_floor_heights);
        EditText inputWindow = content.findViewById(R.id.input_smoothing_window);
        EditText inputStale = content.findViewById(R.id.input_stale_seconds);
        MaterialSwitch switchSmoothing = content.findViewById(R.id.switch_smoothing);
        TextView txtError = content.findViewById(R.id.txt_inference_param_error);

        InferenceConfig current = settingsStore.load();
        inputBaseFloor.setText(String.valueOf(current.baseFloor));
        inputBaseHeight.setText(String.valueOf(current.baseHeight));
        inputDefaultHeight.setText(String.valueOf(current.defaultFloorHeight));
        inputFloorHeights.setText(formatFloorHeights(current));
        inputWindow.setText(String.valueOf(current.smoothingWindow));
        inputStale.setText(String.valueOf(current.staleTimeoutMs / 1000L));
        switchSmoothing.setChecked(current.smoothingEnabled);
        inputWindow.setEnabled(current.smoothingEnabled);
        switchSmoothing.setOnCheckedChangeListener((button, checked) ->
                inputWindow.setEnabled(checked));

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.inference_settings_title)
                .setView(content)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_save, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    try {
                        InferenceConfig updated = readConfig(inputBaseFloor, inputBaseHeight,
                                inputDefaultHeight, inputFloorHeights, inputWindow,
                                inputStale, switchSmoothing);
                        updated.validate();
                        settingsStore.save(updated);
                        config = updated;
                        smoother.reset();
                        dialog.dismiss();
                        toast(getString(R.string.inference_params_saved));
                    } catch (IllegalArgumentException e) {
                        txtError.setText(getString(R.string.inference_params_invalid_fmt,
                                e.getMessage()));
                        txtError.setVisibility(View.VISIBLE);
                    }
                }));
        dialog.show();
    }

    private InferenceConfig readConfig(EditText inputBaseFloor, EditText inputBaseHeight,
                                       EditText inputDefaultHeight, EditText inputFloorHeights,
                                       EditText inputWindow, EditText inputStale,
                                       MaterialSwitch switchSmoothing) {
        InferenceConfig updated = new InferenceConfig();
        updated.baseFloor = readInt(inputBaseFloor, getString(R.string.field_base_floor));
        updated.baseHeight = readDouble(inputBaseHeight,
                getString(R.string.field_base_height));
        updated.defaultFloorHeight = readDouble(inputDefaultHeight,
                getString(R.string.field_default_floor_height));
        updated.smoothingEnabled = switchSmoothing.isChecked();
        updated.smoothingWindow = readInt(inputWindow,
                getString(R.string.field_smoothing_window));
        long staleSeconds = readLong(inputStale, getString(R.string.field_stale_seconds));
        if (staleSeconds <= 0) {
            throw new IllegalArgumentException("扫描结果过期时间必须大于 0");
        }
        updated.staleTimeoutMs = staleSeconds * 1000L;

        String text = inputFloorHeights.getText() == null ? ""
                : inputFloorHeights.getText().toString();
        String[] lines = text.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] parts = line.split("[=:：＝]");
            if (parts.length != 2) {
                throw new IllegalArgumentException("第 " + (i + 1)
                        + " 行楼层映射格式应为 楼层=米");
            }
            int floor;
            double height;
            try {
                floor = Integer.parseInt(parts[0].trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("第 " + (i + 1)
                        + " 行楼层编号无效：" + parts[0].trim());
            }
            try {
                height = Double.parseDouble(parts[1].trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("第 " + (i + 1)
                        + " 行楼层高度无效：" + parts[1].trim());
            }
            if (updated.floorHeights.containsKey(floor)) {
                throw new IllegalArgumentException("楼层 F" + floor + " 重复配置");
            }
            updated.floorHeights.put(floor, height);
        }
        return updated;
    }

    private String formatFloorHeights(InferenceConfig config) {
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<Integer, Double> entry : config.floorHeights.entrySet()) {
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return builder.toString();
    }

    private int readInt(EditText input, String field) {
        String text = readText(input, field);
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(field + "必须为整数");
        }
    }

    private long readLong(EditText input, String field) {
        String text = readText(input, field);
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(field + "必须为整数");
        }
    }

    private double readDouble(EditText input, String field) {
        String text = readText(input, field);
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(field + "必须为数字");
        }
    }

    private String readText(EditText input, String field) {
        String text = input.getText() == null ? "" : input.getText().toString().trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException(field + "不能为空");
        }
        return text;
    }

    // ---------------- 网络上报 ----------------

    private void renderReportSummary() {
        if (txtReportSummary == null || reporter == null) {
            return;
        }
        ReportConfig current = reporter.getConfig();
        StringBuilder builder = new StringBuilder();
        builder.append(getString(R.string.report_summary_device_fmt, current.deviceId));
        builder.append('\n');
        if (current.udpEnabled) {
            builder.append(getString(R.string.report_udp_summary_fmt,
                    current.udpHost + ":" + current.udpPort,
                    current.udpIntervalSeconds));
        } else {
            builder.append(getString(R.string.report_udp_disabled));
        }
        builder.append('\n');
        if (current.httpEnabled) {
            builder.append(getString(R.string.report_http_summary_fmt,
                    current.httpUrl, current.httpIntervalSeconds));
        } else {
            builder.append(getString(R.string.report_http_disabled));
        }
        txtReportSummary.setText(builder.toString());
    }

    private void renderReportLast(ReportLog log) {
        if (txtReportLast == null) {
            return;
        }
        if (log == null) {
            txtReportLast.setText(R.string.report_last_none);
            txtReportLast.setTextColor(color(R.color.text_secondary));
            return;
        }
        String protocol = log.protocol == null ? ""
                : log.protocol.toUpperCase(Locale.US);
        String status = getString(log.success
                ? R.string.report_success : R.string.report_failed);
        txtReportLast.setText(getString(R.string.report_last_fmt,
                historyFormat.format(new Date(log.reportedAt)),
                protocol, status, log.latencyMs));
        txtReportLast.setTextColor(log.success
                ? color(R.color.signal_strong) : color(R.color.signal_weak));
    }

    private void loadReportLast() {
        if (reportLogRepository == null) {
            return;
        }
        executor.execute(() -> {
            ReportLog log = null;
            try {
                log = reportLogRepository.latest();
            } catch (Exception ignored) {
                // 日志读取失败时保持“暂无”状态。
            }
            final ReportLog result = log;
            post(() -> renderReportLast(result));
        });
    }

    private void showReportSettingsDialog() {
        View content = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_report_settings, null, false);
        EditText inputDeviceId = content.findViewById(R.id.input_report_device_id);
        MaterialSwitch switchUdp = content.findViewById(R.id.switch_report_udp);
        EditText inputUdpHost = content.findViewById(R.id.input_report_udp_host);
        EditText inputUdpPort = content.findViewById(R.id.input_report_udp_port);
        EditText inputUdpInterval = content.findViewById(R.id.input_report_udp_interval);
        MaterialSwitch switchHttp = content.findViewById(R.id.switch_report_http);
        EditText inputHttpUrl = content.findViewById(R.id.input_report_http_url);
        EditText inputHttpTimeout = content.findViewById(R.id.input_report_http_timeout);
        EditText inputHttpInterval = content.findViewById(R.id.input_report_http_interval);
        EditText inputHttpRetry = content.findViewById(R.id.input_report_http_retry);
        TextView txtError = content.findViewById(R.id.txt_report_param_error);

        ReportConfig current = reporter == null
                ? reportSettingsStore.load() : reporter.getConfig();
        inputDeviceId.setText(current.deviceId);
        switchUdp.setChecked(current.udpEnabled);
        inputUdpHost.setText(current.udpHost);
        inputUdpPort.setText(String.valueOf(current.udpPort));
        inputUdpInterval.setText(String.valueOf(current.udpIntervalSeconds));
        switchHttp.setChecked(current.httpEnabled);
        inputHttpUrl.setText(current.httpUrl);
        inputHttpTimeout.setText(String.valueOf(current.httpTimeoutMs));
        inputHttpInterval.setText(String.valueOf(current.httpIntervalSeconds));
        inputHttpRetry.setText(String.valueOf(current.httpRetryCount));

        setUdpFieldsEnabled(inputUdpHost, inputUdpPort, inputUdpInterval,
                current.udpEnabled);
        setHttpFieldsEnabled(inputHttpUrl, inputHttpTimeout, inputHttpInterval,
                inputHttpRetry, current.httpEnabled);
        switchUdp.setOnCheckedChangeListener((button, checked) ->
                setUdpFieldsEnabled(inputUdpHost, inputUdpPort, inputUdpInterval,
                        checked));
        switchHttp.setOnCheckedChangeListener((button, checked) ->
                setHttpFieldsEnabled(inputHttpUrl, inputHttpTimeout, inputHttpInterval,
                        inputHttpRetry, checked));

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.report_settings_title)
                .setView(content)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_save, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    try {
                        ReportConfig updated = readReportConfig(inputDeviceId,
                                switchUdp, inputUdpHost, inputUdpPort, inputUdpInterval,
                                switchHttp, inputHttpUrl, inputHttpTimeout,
                                inputHttpInterval, inputHttpRetry, current);
                        updated.validate();
                        reportSettingsStore.save(updated);
                        if (reporter != null) {
                            reporter.setConfig(updated);
                        }
                        dialog.dismiss();
                        renderReportSummary();
                        toast(getString(R.string.report_params_saved));
                    } catch (IllegalArgumentException e) {
                        txtError.setText(getString(R.string.report_params_invalid_fmt,
                                e.getMessage()));
                        txtError.setVisibility(View.VISIBLE);
                    }
                }));
        dialog.show();
    }

    private ReportConfig readReportConfig(EditText inputDeviceId,
                                          MaterialSwitch switchUdp, EditText inputUdpHost,
                                          EditText inputUdpPort, EditText inputUdpInterval,
                                          MaterialSwitch switchHttp, EditText inputHttpUrl,
                                          EditText inputHttpTimeout,
                                          EditText inputHttpInterval,
                                          EditText inputHttpRetry,
                                          ReportConfig current) {
        ReportConfig updated = new ReportConfig();
        updated.deviceId = readText(inputDeviceId, getString(R.string.field_device_id));
        updated.udpEnabled = switchUdp.isChecked();
        updated.httpEnabled = switchHttp.isChecked();

        if (updated.udpEnabled) {
            updated.udpHost = readText(inputUdpHost, getString(R.string.field_udp_host));
            updated.udpPort = readInt(inputUdpPort, getString(R.string.field_udp_port));
            updated.udpIntervalSeconds = readInt(inputUdpInterval,
                    getString(R.string.field_udp_interval));
        } else {
            updated.udpHost = optionalText(inputUdpHost);
            updated.udpPort = readIntOr(inputUdpPort, current.udpPort);
            updated.udpIntervalSeconds = readIntOr(inputUdpInterval,
                    current.udpIntervalSeconds);
        }

        if (updated.httpEnabled) {
            updated.httpUrl = readText(inputHttpUrl, getString(R.string.field_http_url));
            updated.httpTimeoutMs = readInt(inputHttpTimeout,
                    getString(R.string.field_http_timeout));
            updated.httpIntervalSeconds = readInt(inputHttpInterval,
                    getString(R.string.field_http_interval));
            updated.httpRetryCount = readInt(inputHttpRetry,
                    getString(R.string.field_http_retry));
        } else {
            updated.httpUrl = optionalText(inputHttpUrl);
            updated.httpTimeoutMs = readIntOr(inputHttpTimeout, current.httpTimeoutMs);
            updated.httpIntervalSeconds = readIntOr(inputHttpInterval,
                    current.httpIntervalSeconds);
            updated.httpRetryCount = readIntOr(inputHttpRetry, current.httpRetryCount);
        }
        return updated;
    }

    private void setUdpFieldsEnabled(EditText host, EditText port, EditText interval,
                                     boolean enabled) {
        host.setEnabled(enabled);
        port.setEnabled(enabled);
        interval.setEnabled(enabled);
    }

    private void setHttpFieldsEnabled(EditText url, EditText timeout, EditText interval,
                                      EditText retry, boolean enabled) {
        url.setEnabled(enabled);
        timeout.setEnabled(enabled);
        interval.setEnabled(enabled);
        retry.setEnabled(enabled);
    }

    private String optionalText(EditText input) {
        return input.getText() == null ? "" : input.getText().toString().trim();
    }

    private int readIntOr(EditText input, int fallback) {
        try {
            return Integer.parseInt(optionalText(input));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void showReportLogsDialog() {
        executor.execute(() -> {
            List<ReportLog> logs;
            try {
                logs = reportLogRepository.listRecent(30);
            } catch (Exception e) {
                logs = new java.util.ArrayList<>();
            }
            final List<ReportLog> result = logs;
            post(() -> {
                View content = LayoutInflater.from(requireContext())
                        .inflate(R.layout.dialog_report_logs, null, false);
                TextView text = content.findViewById(R.id.txt_report_log_content);
                text.setText(buildReportLogs(result));
                new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.report_logs_title)
                        .setView(content)
                        .setPositiveButton(R.string.action_ok, null)
                        .show();
            });
        });
    }

    private String buildReportLogs(List<ReportLog> logs) {
        if (logs == null || logs.isEmpty()) {
            return getString(R.string.report_logs_empty);
        }
        StringBuilder builder = new StringBuilder();
        for (ReportLog log : logs) {
            if (builder.length() > 0) {
                builder.append("\n\n");
            }
            builder.append(getString(R.string.report_log_item_fmt,
                    historyFormat.format(new Date(log.reportedAt)),
                    log.protocol == null ? "" : log.protocol.toUpperCase(Locale.US),
                    getString(log.success
                            ? R.string.report_success : R.string.report_failed),
                    log.latencyMs,
                    log.target == null ? "" : log.target,
                    log.message == null ? "" : log.message));
        }
        return builder.toString();
    }

    // ---------------- 工具 ----------------

    private MainActivity activity() {
        return getActivity() instanceof MainActivity ? (MainActivity) getActivity() : null;
    }

    private WifiScanEngine engine() {
        MainActivity activity = activity();
        return activity == null ? null : activity.getScanEngine();
    }

    private void post(Runnable action) {
        handler.post(() -> {
            if (isAdded()) {
                action.run();
            }
        });
    }

    private int statusColor(InferenceEngine.Status status) {
        switch (status) {
            case SUCCESS:
                return color(R.color.signal_strong);
            case UNTRUSTED:
            case INSUFFICIENT_AP:
                return color(R.color.signal_fair);
            case STALE:
            case SCAN_FAILED:
                return color(R.color.signal_weak);
            default:
                return color(R.color.text_secondary);
        }
    }

    private int color(int colorRes) {
        return ContextCompat.getColor(requireContext(), colorRes);
    }

    private String formatTime(long millis) {
        if (millis <= 0) {
            return getString(R.string.value_unknown);
        }
        return timeFormat.format(new Date(millis));
    }

    private void toast(String message) {
        if (isAdded()) {
            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
        }
    }

    private void showError(String message) {
        if (!isAdded()) {
            return;
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.inference_title)
                .setMessage(message)
                .setPositiveButton(R.string.action_ok, null)
                .show();
    }
}
