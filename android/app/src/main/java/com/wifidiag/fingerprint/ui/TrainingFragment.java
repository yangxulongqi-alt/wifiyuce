package com.wifidiag.fingerprint.ui;

import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.ScrollView;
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
import com.wifidiag.fingerprint.R;
import com.wifidiag.fingerprint.data.FingerprintRepository;
import com.wifidiag.fingerprint.data.FingerprintSample;
import com.wifidiag.fingerprint.data.KnnSettingsStore;
import com.wifidiag.fingerprint.data.ModelRepository;
import com.wifidiag.fingerprint.ml.DatasetBuilder;
import com.wifidiag.fingerprint.ml.KnnConfig;
import com.wifidiag.fingerprint.ml.KnnModel;
import com.wifidiag.fingerprint.ml.KnnTrainer;
import com.wifidiag.fingerprint.ml.TestDetail;
import com.wifidiag.fingerprint.ml.TrainReport;
import com.wifidiag.fingerprint.ml.TrainSample;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 模型训练页：训练、参数配置、评估展示与模型重新加载。 */
public class TrainingFragment extends Fragment {

    private TextView chipModelState;
    private TextView txtModelVersion;
    private TextView txtModelMeta;
    private TextView txtModelAccuracy;
    private TextView txtModelTime;
    private TextView txtModelFile;
    private TextView txtDataSummary;
    private TextView txtDataDetail;
    private TextView txtEvalSummary;
    private TextView txtEvalAccuracy;
    private TextView txtEvalMeta;
    private TextView txtFloorTitle;
    private TextView txtFloorAccuracy;
    private TextView txtConfusionTitle;
    private TextView txtConfusion;
    private TextView txtWarnings;
    private MaterialButton btnTrain;
    private MaterialButton btnParams;
    private MaterialButton btnReload;
    private MaterialButton btnDetails;
    private LinearProgressIndicator progressTrain;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private FingerprintRepository fingerprintRepository;
    private ModelRepository modelRepository;
    private KnnSettingsStore settingsStore;

    private TrainReport lastReport;
    private boolean training;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_training, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        chipModelState = view.findViewById(R.id.chip_model_state);
        txtModelVersion = view.findViewById(R.id.txt_model_version);
        txtModelMeta = view.findViewById(R.id.txt_model_meta);
        txtModelAccuracy = view.findViewById(R.id.txt_model_accuracy);
        txtModelTime = view.findViewById(R.id.txt_model_time);
        txtModelFile = view.findViewById(R.id.txt_model_file);
        txtDataSummary = view.findViewById(R.id.txt_data_summary);
        txtDataDetail = view.findViewById(R.id.txt_data_detail);
        txtEvalSummary = view.findViewById(R.id.txt_eval_summary);
        txtEvalAccuracy = view.findViewById(R.id.txt_eval_accuracy);
        txtEvalMeta = view.findViewById(R.id.txt_eval_meta);
        txtFloorTitle = view.findViewById(R.id.txt_floor_title);
        txtFloorAccuracy = view.findViewById(R.id.txt_floor_accuracy);
        txtConfusionTitle = view.findViewById(R.id.txt_confusion_title);
        txtConfusion = view.findViewById(R.id.txt_confusion);
        txtWarnings = view.findViewById(R.id.txt_warnings);
        btnTrain = view.findViewById(R.id.btn_train);
        btnParams = view.findViewById(R.id.btn_params);
        btnReload = view.findViewById(R.id.btn_reload);
        btnDetails = view.findViewById(R.id.btn_details);
        progressTrain = view.findViewById(R.id.progress_train);

        fingerprintRepository = new FingerprintRepository(requireContext());
        modelRepository = new ModelRepository(requireContext());
        settingsStore = new KnnSettingsStore(requireContext());

        btnTrain.setOnClickListener(v -> startTraining());
        btnParams.setOnClickListener(v -> showParamsDialog());
        btnReload.setOnClickListener(v -> reloadFromDisk(true));
        btnDetails.setOnClickListener(v -> showDetailsDialog());

        renderUntrained();
        reloadFromDisk(false);
        refreshDataSummary();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
        mainHandler.removeCallbacksAndMessages(null);
    }

    private void runAsync(Runnable task) {
        executor.execute(task);
    }

    private void post(Runnable action) {
        mainHandler.post(() -> {
            if (isAdded()) {
                action.run();
            }
        });
    }

    // ---------------- 模型状态与重新加载 ----------------

    private void reloadFromDisk(boolean announce) {
        runAsync(() -> {
            ModelRepository.ModelInfo info;
            try {
                info = modelRepository.latestInfo();
            } catch (Exception e) {
                post(() -> renderLoadError(null, e.getMessage()));
                return;
            }
            if (info == null) {
                post(() -> {
                    renderUntrained();
                    if (announce) {
                        toast(getString(R.string.training_model_untrained));
                    }
                });
                return;
            }
            post(() -> renderInfo(info));
            try {
                KnnModel model = modelRepository.load(info);
                post(() -> {
                    renderModel(model, info);
                    if (announce) {
                        toast(getString(R.string.training_reloaded_fmt, info.version));
                    }
                });
            } catch (Exception e) {
                post(() -> renderLoadError(info, e.getMessage()));
            }
        });
    }

    private void renderUntrained() {
        lastReport = null;
        setChip(R.string.training_model_untrained, color(R.color.text_secondary));
        txtModelVersion.setText(R.string.training_version_none);
        txtModelMeta.setText(R.string.value_unknown);
        txtModelAccuracy.setText(R.string.training_accuracy_unknown);
        txtModelTime.setText(R.string.value_unknown);
        txtModelFile.setText(R.string.value_unknown);
        clearEvaluation();
    }

    private void renderInfo(ModelRepository.ModelInfo info) {
        setChip(R.string.training_model_ready_fmt, color(R.color.signal_strong), info.version);
        txtModelVersion.setText(getString(R.string.training_version_fmt, info.version));
        txtModelMeta.setText(getString(R.string.training_meta_fmt,
                info.sampleCount, info.featureCount));
        txtModelAccuracy.setText(getString(R.string.training_accuracy_fmt,
                info.accuracy * 100.0, 0));
        txtModelTime.setText(getString(R.string.training_time_fmt,
                formatTime(info.createdAt)));
        String filePath = info.modelFile;
        File file = modelRepository.fileFor(info);
        if (file != null && !file.exists()) {
            filePath = filePath + "（" + getString(R.string.training_model_missing) + "）";
        }
        txtModelFile.setText(getString(R.string.training_file_fmt, filePath));
    }

    private void renderModel(KnnModel model, ModelRepository.ModelInfo info) {
        lastReport = model.report;
        setChip(R.string.training_model_ready_fmt, color(R.color.signal_strong), model.version);
        txtModelVersion.setText(getString(R.string.training_version_fmt, model.version));
        if (lastReport != null) {
            txtModelMeta.setText(getString(R.string.training_meta_class_fmt,
                    lastReport.trainSampleCount, model.features.size(),
                    lastReport.classCount));
            txtModelAccuracy.setText(getString(R.string.training_accuracy_fmt,
                    lastReport.accuracy * 100.0, lastReport.unrecognizedCount));
        } else {
            txtModelMeta.setText(getString(R.string.training_meta_fmt,
                    model.vectors.size(), model.features.size()));
            txtModelAccuracy.setText(R.string.training_accuracy_unknown);
        }
        long trainedAt = model.trainedAt > 0 ? model.trainedAt
                : (info == null ? 0L : info.createdAt);
        txtModelTime.setText(getString(R.string.training_time_fmt, formatTime(trainedAt)));
        String filePath = info == null ? "" : info.modelFile;
        if (!filePath.isEmpty()) {
            txtModelFile.setText(getString(R.string.training_file_fmt, filePath));
        }
        renderReport(lastReport);
    }

    private void renderLoadError(ModelRepository.ModelInfo info, String message) {
        lastReport = null;
        setChip(R.string.training_model_failed, color(R.color.signal_weak));
        if (info != null) {
            txtModelVersion.setText(getString(R.string.training_version_fmt, info.version));
            txtModelMeta.setText(getString(R.string.training_meta_fmt,
                    info.sampleCount, info.featureCount));
            txtModelTime.setText(getString(R.string.training_time_fmt,
                    formatTime(info.createdAt)));
            txtModelFile.setText(getString(R.string.training_file_fmt, info.modelFile));
        } else {
            txtModelVersion.setText(R.string.training_version_none);
            txtModelMeta.setText(R.string.value_unknown);
            txtModelTime.setText(R.string.value_unknown);
            txtModelFile.setText(R.string.value_unknown);
        }
        txtModelAccuracy.setText(R.string.training_accuracy_broken);
        txtEvalSummary.setText(getString(R.string.training_load_failed_fmt,
                message == null ? "" : message));
        txtEvalAccuracy.setText("");
        txtEvalMeta.setText("");
        txtFloorTitle.setVisibility(View.GONE);
        txtFloorAccuracy.setVisibility(View.GONE);
        txtConfusionTitle.setVisibility(View.GONE);
        txtConfusion.setVisibility(View.GONE);
        txtWarnings.setVisibility(View.GONE);
        btnDetails.setEnabled(false);
    }

    // ---------------- 评估结果展示 ----------------

    private void clearEvaluation() {
        txtEvalSummary.setText(R.string.training_eval_none);
        txtEvalAccuracy.setText("");
        txtEvalMeta.setText("");
        txtFloorTitle.setVisibility(View.GONE);
        txtFloorAccuracy.setVisibility(View.GONE);
        txtConfusionTitle.setVisibility(View.GONE);
        txtConfusion.setVisibility(View.GONE);
        txtWarnings.setVisibility(View.GONE);
        btnDetails.setEnabled(false);
    }

    private void renderReport(TrainReport report) {
        if (report == null) {
            clearEvaluation();
            return;
        }
        txtEvalSummary.setText("");
        txtEvalAccuracy.setText(getString(R.string.training_eval_accuracy_fmt,
                report.accuracy * 100.0));
        txtEvalMeta.setText(getString(R.string.training_eval_meta_fmt,
                report.trainSampleCount, report.testSampleCount, report.featureCount,
                report.averageMatchDistance));

        txtFloorTitle.setVisibility(View.VISIBLE);
        txtFloorAccuracy.setVisibility(View.VISIBLE);
        txtFloorAccuracy.setText(buildFloorAccuracy(report));

        txtConfusionTitle.setVisibility(View.VISIBLE);
        txtConfusion.setVisibility(View.VISIBLE);
        txtConfusion.setText(buildConfusion(report));

        if (report.warnings.isEmpty()) {
            txtWarnings.setVisibility(View.GONE);
        } else {
            txtWarnings.setVisibility(View.VISIBLE);
            txtWarnings.setText("提示：\n· " + String.join("\n· ", report.warnings));
        }
        btnDetails.setEnabled(!report.details.isEmpty());
    }

    private String buildFloorAccuracy(TrainReport report) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < report.classes.size(); i++) {
            int floor = report.classes.get(i);
            int count = report.perFloorTestCount.get(i);
            if (count == 0) {
                builder.append(String.format(Locale.US, "F%d：无测试样本", floor));
            } else {
                double accuracy = report.perFloorAccuracy.get(i);
                int correct = (int) Math.round(accuracy * count);
                builder.append(String.format(Locale.US, "F%d：%.1f%%（%d/%d）",
                        floor, accuracy * 100.0, correct, count));
            }
            if (i < report.classes.size() - 1) {
                builder.append('\n');
            }
        }
        return builder.toString();
    }

    private String buildConfusion(TrainReport report) {
        if (report.confusion.length == 0) {
            return getString(R.string.training_details_empty);
        }
        StringBuilder builder = new StringBuilder();
        builder.append(String.format(Locale.US, "%-8s", "实际\\预测"));
        for (Integer floor : report.classes) {
            builder.append(String.format(Locale.US, "%8s", "F" + floor));
        }
        builder.append(String.format(Locale.US, "%8s", "未识别")).append('\n');
        for (int i = 0; i < report.classes.size(); i++) {
            builder.append(String.format(Locale.US, "%-8s", "F" + report.classes.get(i)));
            for (int j = 0; j <= report.classes.size(); j++) {
                builder.append(String.format(Locale.US, "%8d", report.confusion[i][j]));
            }
            builder.append('\n');
        }
        return builder.toString().trim();
    }

    private void showDetailsDialog() {
        if (lastReport == null || lastReport.details.isEmpty()) {
            toast(getString(R.string.training_details_empty));
            return;
        }
        TextView content = new TextView(requireContext());
        content.setText(buildDetails(lastReport));
        content.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        content.setTypeface(Typeface.MONOSPACE);
        content.setTextColor(color(R.color.text_primary));
        int padding = (int) (16 * getResources().getDisplayMetrics().density);
        content.setPadding(padding, padding, padding, padding);

        ScrollView scroll = new ScrollView(requireContext());
        scroll.addView(content);

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.training_details_title)
                .setView(scroll)
                .setPositiveButton(R.string.action_ok, null)
                .show();
    }

    private String buildDetails(TrainReport report) {
        StringBuilder builder = new StringBuilder();
        builder.append("样本 | 实际 → 预测 | 得分 | 距离 | 共同AP | 结果\n");
        for (TestDetail detail : report.details) {
            String predicted = detail.recognized
                    ? "F" + detail.predictedFloor : "未识别";
            String result;
            if (!detail.recognized) {
                result = "未识别";
            } else if (detail.predictedFloor != null
                    && detail.predictedFloor == detail.actualFloor) {
                result = "正确";
            } else {
                result = "错误";
            }
            builder.append(String.format(Locale.US,
                    "#%d | F%d → %s | %.3f | %.2f | %d | %s",
                    detail.sampleId, detail.actualFloor, predicted, detail.score,
                    detail.distance, detail.matchedApCount, result));
            if (!detail.reason.isEmpty()) {
                builder.append("（").append(detail.reason).append("）");
            }
            builder.append('\n');
        }
        return builder.toString().trim();
    }

    // ---------------- 数据概况 ----------------

    private void refreshDataSummary() {
        runAsync(() -> {
            try {
                final int points = fingerprintRepository.countPoints();
                final int samples = fingerprintRepository.countSamples();
                final int aps = fingerprintRepository.countAps();
                List<FingerprintSample> raw = fingerprintRepository.loadAllSamplesWithAps();
                List<TrainSample> trainSamples = DatasetBuilder.build(raw);
                Map<String, Integer> groups = DatasetBuilder.groupSizes(trainSamples);
                Map<Integer, Integer> floorCounts = new TreeMap<>();
                for (TrainSample sample : trainSamples) {
                    Integer count = floorCounts.get(sample.floor);
                    floorCounts.put(sample.floor, count == null ? 1 : count + 1);
                }
                StringBuilder distribution = new StringBuilder();
                for (Map.Entry<Integer, Integer> entry : floorCounts.entrySet()) {
                    if (distribution.length() > 0) {
                        distribution.append("，");
                    }
                    distribution.append("F").append(entry.getKey())
                            .append(" ").append(entry.getValue()).append(" 帧");
                }
                final int trainCount = trainSamples.size();
                final int groupCount = groups.size();
                final String distributionText = distribution.length() == 0
                        ? "--" : distribution.toString();
                post(() -> {
                    txtDataSummary.setText(getString(R.string.training_data_summary_fmt,
                            points, samples, aps));
                    if (trainCount == 0) {
                        txtDataDetail.setText(R.string.training_data_empty);
                    } else {
                        txtDataDetail.setText(getString(R.string.training_data_detail_fmt,
                                trainCount, groupCount, distributionText));
                    }
                });
            } catch (Exception e) {
                final String message = e.getMessage() == null ? "" : e.getMessage();
                post(() -> {
                    txtDataSummary.setText(R.string.value_unknown);
                    txtDataDetail.setText(getString(R.string.training_data_failed_fmt,
                            message));
                });
            }
        });
    }

    // ---------------- 训练 ----------------

    private void startTraining() {
        if (training) {
            return;
        }
        final KnnConfig config = settingsStore.load();
        try {
            config.validate();
        } catch (IllegalArgumentException e) {
            toast(getString(R.string.training_params_invalid_fmt, e.getMessage()));
            return;
        }
        setTraining(true);
        txtEvalSummary.setText(R.string.training_eval_running);
        runAsync(() -> {
            try {
                List<FingerprintSample> samples = fingerprintRepository.loadAllSamplesWithAps();
                KnnModel model = KnnTrainer.train(samples, config);
                ModelRepository.ModelInfo info = modelRepository.save(model);
                post(() -> {
                    setTraining(false);
                    renderModel(model, info);
                    refreshDataSummary();
                    toast(getString(R.string.training_saved_fmt, info.version));
                });
            } catch (Exception e) {
                post(() -> {
                    setTraining(false);
                    clearEvaluation();
                    showError(getString(R.string.training_failed_title),
                            e.getMessage() == null ? "" : e.getMessage());
                });
            }
        });
    }

    private void setTraining(boolean running) {
        training = running;
        progressTrain.setVisibility(running ? View.VISIBLE : View.GONE);
        btnTrain.setEnabled(!running);
        btnParams.setEnabled(!running);
        btnReload.setEnabled(!running);
    }

    // ---------------- 参数设置 ----------------

    private void showParamsDialog() {
        View content = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_knn_params, null, false);
        EditText inputK = content.findViewById(R.id.input_k);
        EditText inputPenalty = content.findViewById(R.id.input_penalty);
        EditText inputMinCommon = content.findViewById(R.id.input_min_common);
        EditText inputMaxDistance = content.findViewById(R.id.input_max_distance);
        EditText inputMinScore = content.findViewById(R.id.input_min_score);
        EditText inputMinAppearance = content.findViewById(R.id.input_min_appearance);
        MaterialSwitch switchFilter = content.findViewById(R.id.switch_feature_filter);
        RadioButton radioInverse = content.findViewById(R.id.radio_inverse);
        RadioButton radioUniform = content.findViewById(R.id.radio_uniform);
        TextView txtError = content.findViewById(R.id.txt_param_error);

        KnnConfig config = settingsStore.load();
        inputK.setText(String.valueOf(config.k));
        inputPenalty.setText(String.valueOf(config.missingPenalty));
        inputMinCommon.setText(String.valueOf(config.minCommonAp));
        inputMaxDistance.setText(String.valueOf(config.maxDistance));
        inputMinScore.setText(String.valueOf(config.minMatchScore));
        inputMinAppearance.setText(String.valueOf(config.minFeatureAppearance));
        switchFilter.setChecked(config.featureFilterEnabled);
        inputMinAppearance.setEnabled(config.featureFilterEnabled);
        radioInverse.setChecked(config.inverseDistance());
        radioUniform.setChecked(!config.inverseDistance());
        switchFilter.setOnCheckedChangeListener((button, checked) ->
                inputMinAppearance.setEnabled(checked));

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.training_params_title)
                .setView(content)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_save, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    try {
                        KnnConfig updated = readConfig(
                                inputK, inputPenalty, inputMinCommon, inputMaxDistance,
                                inputMinScore, inputMinAppearance, switchFilter,
                                radioUniform);
                        updated.validate();
                        settingsStore.save(updated);
                        dialog.dismiss();
                        toast(getString(R.string.training_params_saved));
                    } catch (IllegalArgumentException e) {
                        txtError.setText(getString(
                                R.string.training_params_invalid_fmt, e.getMessage()));
                        txtError.setVisibility(View.VISIBLE);
                    }
                }));
        dialog.show();
    }

    private KnnConfig readConfig(EditText inputK, EditText inputPenalty,
                                 EditText inputMinCommon, EditText inputMaxDistance,
                                 EditText inputMinScore, EditText inputMinAppearance,
                                 MaterialSwitch switchFilter, RadioButton radioUniform) {
        KnnConfig config = new KnnConfig();
        config.k = readInt(inputK, getString(R.string.field_k));
        config.missingPenalty = readDouble(inputPenalty,
                getString(R.string.field_missing_penalty));
        config.minCommonAp = readInt(inputMinCommon,
                getString(R.string.field_min_common));
        config.maxDistance = readDouble(inputMaxDistance,
                getString(R.string.field_max_distance));
        config.minMatchScore = readDouble(inputMinScore,
                getString(R.string.field_min_score));
        config.minFeatureAppearance = readInt(inputMinAppearance,
                getString(R.string.field_min_appearance));
        config.featureFilterEnabled = switchFilter.isChecked();
        config.weightMode = radioUniform.isChecked()
                ? KnnConfig.WEIGHT_UNIFORM : KnnConfig.WEIGHT_INVERSE;
        return config;
    }

    private int readInt(EditText input, String field) {
        String text = readText(input);
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(field + "必须为整数");
        }
    }

    private double readDouble(EditText input, String field) {
        String text = readText(input);
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(field + "必须为数字");
        }
    }

    private String readText(EditText input) {
        String text = input.getText() == null ? "" : input.getText().toString().trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("参数不能为空");
        }
        return text;
    }

    // ---------------- 工具方法 ----------------

    private void setChip(int textRes, int color) {
        chipModelState.setText(textRes);
        chipModelState.setTextColor(color);
    }

    private int color(int colorRes) {
        return ContextCompat.getColor(requireContext(), colorRes);
    }

    private void setChip(int textRes, int color, Object... args) {
        chipModelState.setText(getString(textRes, args));
        chipModelState.setTextColor(color);
    }

    private String formatTime(long millis) {
        if (millis <= 0) {
            return getString(R.string.value_unknown);
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                .format(new Date(millis));
    }

    private void toast(String message) {
        if (isAdded()) {
            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
        }
    }

    private void showError(String title, String message) {
        if (!isAdded()) {
            return;
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(R.string.action_ok, null)
                .show();
    }
}
