package com.wifidiag.fingerprint.ml;

import java.util.Locale;
import java.util.Map;

/**
 * 单次扫描批次的定位推理：构建特征 → KNN → 可信度判断 → 相对高度 → 可选平滑。
 * 纯 Java，不依赖 Android；每个扫描批次只应调用一次。
 */
public final class InferenceEngine {

    public enum Status {
        SUCCESS("success", "定位成功"),
        UNTRUSTED("untrusted", "定位不可信"),
        INSUFFICIENT_AP("insufficient_ap", "AP 数量不足"),
        STALE("stale", "扫描结果过期"),
        MODEL_NOT_LOADED("model_not_loaded", "模型未加载"),
        SCAN_FAILED("scan_failed", "Wi-Fi 扫描失败");

        /** 用于数据库记录的稳定标识。 */
        public final String key;
        public final String label;

        Status(String key, String label) {
            this.key = key;
            this.label = label;
        }

        public boolean trusted() {
            return this == SUCCESS;
        }

        public static Status fromKey(String key) {
            if (key != null) {
                for (Status status : values()) {
                    if (status.key.equals(key)) {
                        return status;
                    }
                }
            }
            return null;
        }
    }

    public static final class Result {
        public Status status = Status.SCAN_FAILED;
        public boolean trusted;
        public boolean hasCandidate;
        /** 原始预测楼层；没有候选楼层时为 null。 */
        public Integer floor;
        /** 平滑后的楼层；未启用平滑或没有可信结果时为 null。 */
        public Integer smoothedFloor;
        /** 相对基准面的高度（米）；有候选楼层时有效。 */
        public double relativeHeight;
        public double score;
        public double distance;
        /** 本次与最近训练样本的共同 AP 数量。 */
        public int matchedApCount;
        /** 扫描到且属于模型特征的 AP 数量。 */
        public int knownApCount;
        public int totalFeatures;
        public long scanTimeMillis;
        public long inferredAtMillis;
        public int modelVersion;
        public String reason = "";

        public boolean hasHeight() {
            return floor != null;
        }

        public String relativeHeightText() {
            return floor == null ? "--" : HeightEstimator.formatMeters(relativeHeight);
        }
    }

    private InferenceEngine() {
    }

    public static Result infer(Map<String, Integer> scanRssi, KnnModel model,
                               InferenceConfig config, LocationSmoother smoother,
                               long scanTimeMillis, long nowMillis) {
        Result result = new Result();
        result.scanTimeMillis = scanTimeMillis;
        result.inferredAtMillis = nowMillis;

        if (model == null) {
            result.status = Status.MODEL_NOT_LOADED;
            result.reason = "尚未训练或加载可用模型";
            return result;
        }
        result.modelVersion = model.version;
        result.totalFeatures = model.features.size();

        if (scanRssi == null || scanRssi.isEmpty()) {
            result.status = Status.SCAN_FAILED;
            result.reason = "本次扫描没有可用 AP";
            return result;
        }

        for (String bssid : scanRssi.keySet()) {
            if (bssid != null && model.features.contains(bssid)) {
                result.knownApCount++;
            }
        }

        if (scanTimeMillis > 0 && config.staleTimeoutMs > 0
                && nowMillis - scanTimeMillis > config.staleTimeoutMs) {
            result.status = Status.STALE;
            result.reason = String.format(Locale.US, "扫描结果已超过 %d 秒",
                    config.staleTimeoutMs / 1000L);
            return result;
        }

        if (result.knownApCount < model.config.minCommonAp) {
            result.status = Status.INSUFFICIENT_AP;
            result.reason = String.format(Locale.US, "已知 AP 命中 %d 个，低于最低要求 %d 个",
                    result.knownApCount, model.config.minCommonAp);
            return result;
        }

        double[] vector = FingerprintFeatureBuilder.toVector(scanRssi, model.features);
        KnnClassifier.Prediction prediction = KnnClassifier.predict(vector, model);

        result.score = prediction.score;
        result.distance = prediction.distance;
        result.matchedApCount = prediction.matchedApCount;
        result.reason = prediction.reason;
        result.hasCandidate = prediction.hasCandidate;
        if (prediction.hasCandidate) {
            result.floor = prediction.floor;
            result.relativeHeight = HeightEstimator.relativeHeight(prediction.floor, config);
        }

        if (!prediction.recognized) {
            result.status = Status.UNTRUSTED;
            result.trusted = false;
            if (result.reason.isEmpty()) {
                result.reason = "匹配得分或共同 AP 数量不满足可信条件";
            }
            return result;
        }

        result.status = Status.SUCCESS;
        result.trusted = true;
        if (config.smoothingEnabled && smoother != null) {
            LocationSmoother.Result smoothed = smoother.smooth(prediction.floor, true, config);
            result.smoothedFloor = smoothed.smoothedFloor;
        } else {
            result.smoothedFloor = prediction.floor;
        }
        return result;
    }
}
