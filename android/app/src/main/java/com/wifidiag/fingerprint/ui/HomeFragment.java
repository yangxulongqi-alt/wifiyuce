package com.wifidiag.fingerprint.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.wifidiag.fingerprint.MainActivity;
import com.wifidiag.fingerprint.R;
import com.wifidiag.fingerprint.ScanPermissions;
import com.wifidiag.fingerprint.ScanState;
import com.wifidiag.fingerprint.ScanStatusSnapshot;
import com.wifidiag.fingerprint.WifiScanEngine;
import com.wifidiag.fingerprint.data.FingerprintRepository;
import com.wifidiag.fingerprint.data.InferenceRecord;
import com.wifidiag.fingerprint.data.InferenceRepository;
import com.wifidiag.fingerprint.data.ModelRepository;
import com.wifidiag.fingerprint.ml.HeightEstimator;
import com.wifidiag.fingerprint.ml.InferenceEngine;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 首页：扫描状态、设备概况与指纹库统计。 */
public class HomeFragment extends Fragment {

    private TextView chipState;
    private TextView txtCount;
    private TextView txtDetail;
    private TextView txtStats;
    private TextView txtBatch;
    private TextView txtWifi;
    private TextView txtPermission;
    private TextView txtLocation;
    private TextView txtEngine;
    private TextView txtModel;
    private TextView txtFloor;
    private TextView txtHeight;
    private TextView txtLastFix;
    private TextView txtPointCount;
    private TextView txtSampleCount;
    private TextView txtApCount;
    private LinearProgressIndicator progress;
    private MaterialButton btnScan;

    private FingerprintRepository repository;
    private ModelRepository modelRepository;
    private InferenceRepository inferenceRepository;
    private final SimpleDateFormat timeFormat =
            new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_home, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        chipState = view.findViewById(R.id.chip_state);
        txtCount = view.findViewById(R.id.txt_count);
        txtDetail = view.findViewById(R.id.txt_detail);
        txtStats = view.findViewById(R.id.txt_stats);
        txtBatch = view.findViewById(R.id.txt_batch);
        txtWifi = view.findViewById(R.id.txt_wifi);
        txtPermission = view.findViewById(R.id.txt_permission);
        txtLocation = view.findViewById(R.id.txt_location);
        txtEngine = view.findViewById(R.id.txt_engine);
        txtModel = view.findViewById(R.id.txt_model);
        txtFloor = view.findViewById(R.id.txt_floor);
        txtHeight = view.findViewById(R.id.txt_height);
        txtLastFix = view.findViewById(R.id.txt_last_fix);
        txtPointCount = view.findViewById(R.id.txt_point_count);
        txtSampleCount = view.findViewById(R.id.txt_sample_count);
        txtApCount = view.findViewById(R.id.txt_ap_count);
        progress = view.findViewById(R.id.progress);
        btnScan = view.findViewById(R.id.btn_scan);

        repository = new FingerprintRepository(requireContext());
        modelRepository = new ModelRepository(requireContext());
        inferenceRepository = new InferenceRepository(requireContext());

        btnScan.setOnClickListener(v -> {
            MainActivity activity = (MainActivity) requireActivity();
            activity.requestScanFromHome();
        });
        view.findViewById(R.id.btn_check).setOnClickListener(v -> {
            MainActivity activity = (MainActivity) requireActivity();
            activity.refreshEnvironmentFromHome();
            Toast.makeText(requireContext(), "已重新检查权限与扫描环境", Toast.LENGTH_SHORT).show();
        });
        view.findViewById(R.id.btn_enter_fingerprint).setOnClickListener(v ->
                ((MainActivity) requireActivity()).selectTab(R.id.nav_fingerprint));

        txtModel.setText(getString(R.string.home_model_untrained));
        txtFloor.setText(getString(R.string.label_floor) + "：" + getString(R.string.value_unknown));
        txtHeight.setText(getString(R.string.label_height) + "："
                + getString(R.string.value_unknown));
        txtLastFix.setText(getString(R.string.home_last_fix_none));
    }

    @Override
    public void onResume() {
        super.onResume();
        reloadCounts();
        reloadModelStatus();
        reloadInferenceStatus();
        MainActivity activity = (MainActivity) requireActivity();
        renderStatus(activity.currentScanStatus());
    }

    public void reloadCounts() {
        if (repository == null || txtPointCount == null) {
            return;
        }
        try {
            txtPointCount.setText(String.valueOf(repository.countPoints()));
            txtSampleCount.setText(String.valueOf(repository.countSamples()));
            txtApCount.setText(String.valueOf(repository.countAps()));
        } catch (Exception ignored) {
            // 数据库短暂不可用时保留上次统计。
        }
    }

    public void reloadModelStatus() {
        if (modelRepository == null || txtModel == null) {
            return;
        }
        try {
            ModelRepository.ModelInfo info = modelRepository.latestInfo();
            if (info == null) {
                txtModel.setText(R.string.home_model_untrained);
                return;
            }
            File file = modelRepository.fileFor(info);
            if (file == null || !file.exists()) {
                txtModel.setText(getString(R.string.home_model_missing_fmt, info.version));
                return;
            }
            String time = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                    .format(new Date(info.createdAt));
            txtModel.setText(getString(R.string.home_model_fmt,
                    info.version, info.accuracy * 100.0, time));
        } catch (Exception e) {
            txtModel.setText(R.string.home_model_failed);
        }
    }

    /** 首页展示最近一次定位结果；无记录时保持占位。 */
    public void reloadInferenceStatus() {
        if (inferenceRepository == null || txtFloor == null || txtHeight == null
                || txtLastFix == null) {
            return;
        }
        try {
            InferenceRecord record = inferenceRepository.latest();
            if (record == null) {
                txtFloor.setText(getString(R.string.label_floor) + "："
                        + getString(R.string.value_unknown));
                txtHeight.setText(getString(R.string.label_height) + "："
                        + getString(R.string.value_unknown));
                txtLastFix.setText(R.string.home_last_fix_none);
                return;
            }
            if (record.floor != null) {
                txtFloor.setText(getString(R.string.home_floor_fmt, record.floor));
                String height = record.estimatedHeight == null
                        ? getString(R.string.value_unknown)
                        : HeightEstimator.formatMeters(record.estimatedHeight);
                txtHeight.setText(getString(R.string.home_height_fmt, height));
            } else {
                txtFloor.setText(getString(R.string.label_floor) + "："
                        + getString(R.string.value_unknown));
                txtHeight.setText(getString(R.string.label_height) + "："
                        + getString(R.string.value_unknown));
            }
            InferenceEngine.Status status = InferenceEngine.Status.fromKey(record.status);
            String statusLabel = status == null
                    ? (record.status == null ? "" : record.status) : status.label;
            txtLastFix.setText(getString(R.string.home_last_fix_fmt,
                    timeFormat.format(new Date(record.inferredAt)), statusLabel));
        } catch (Exception ignored) {
            // 数据库短暂不可用时保留上次展示。
        }
    }

    public void renderStatus(ScanStatusSnapshot status) {
        if (status == null || chipState == null) {
            return;
        }
        chipState.setText(status.state.label);
        chipState.setTextColor(stateColor(status.state));
        txtDetail.setText(status.message);
        txtCount.setText("AP: " + status.apCount);

        String interval = status.lastIntervalMillis > 0
                ? status.lastIntervalMillis + " ms" : "--";
        txtStats.setText(String.format(Locale.US,
                "扫描请求: %d | AP: %d | 耗时: %d ms | 间隔: %s",
                status.requestCount, status.apCount, status.lastDurationMillis, interval));
        if (status.lastScanAtMillis == 0) {
            txtBatch.setText(R.string.batch_none);
        } else {
            String scanTime = timeFormat.format(new Date(status.lastScanAtMillis));
            txtBatch.setText("最近扫描: " + scanTime
                    + " · 结果更新: " + (status.resultsUpdated ? "是" : "否"));
        }
        progress.setVisibility(status.state == ScanState.SCANNING
                ? View.VISIBLE : View.GONE);
        btnScan.setEnabled(status.state != ScanState.SCANNING);
        updateOverview(status);
    }

    public void renderBatch(ScanStatusSnapshot.Batch batch) {
        if (batch == null || txtBatch == null) {
            return;
        }
        String received = timeFormat.format(new Date(batch.receivedAtMillis));
        txtBatch.setText("批次时间戳: " + batch.key + " μs · 接收: " + received);
    }

    private void updateOverview(ScanStatusSnapshot status) {
        MainActivity activity = (MainActivity) requireActivity();
        WifiScanEngine engine = activity.getScanEngine();
        boolean wifiAvailable = engine != null && engine.hasWifiManager();
        boolean wifiEnabled = engine != null && engine.isWifiEnabled();
        boolean permission = activity.hasFineLocationPermission();
        boolean location = ScanPermissions.isLocationEnabled(activity);

        txtWifi.setText("Wi-Fi 状态：" + (wifiAvailable
                ? (wifiEnabled ? "已开启" : "未开启") : "不可用"));
        txtPermission.setText("定位权限：" + (permission ? "已授权" : "未授权"));
        txtLocation.setText("系统定位：" + (location ? "已开启" : "未开启"));
        txtEngine.setText("扫描引擎：" + status.state.label);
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
}
