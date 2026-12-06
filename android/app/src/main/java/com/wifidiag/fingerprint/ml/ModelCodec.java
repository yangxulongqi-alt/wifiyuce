package com.wifidiag.fingerprint.ml;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** KNN 模型与参数的 JSON 编解码。加载时严格校验，损坏的模型不会被当成可用模型。 */
public final class ModelCodec {

    public static final String FORMAT = "wifidiag-knn-model";
    public static final int FORMAT_VERSION = 1;

    private ModelCodec() {
    }

    public static String encodeConfig(KnnConfig config) {
        try {
            return config.toJson().toString();
        } catch (JSONException e) {
            throw new IllegalStateException("生成 KNN 参数失败", e);
        }
    }

    public static KnnConfig decodeConfig(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new KnnConfig();
        }
        try {
            return KnnConfig.fromJson(new JSONObject(json));
        } catch (JSONException e) {
            throw new IllegalArgumentException("KNN 参数解析失败：" + e.getMessage());
        }
    }

    public static String encode(KnnModel model) {
        try {
            JSONObject root = new JSONObject();
            root.put("format", FORMAT);
            root.put("formatVersion", FORMAT_VERSION);
            root.put("modelVersion", model.version);
            root.put("algorithm", model.algorithm);
            root.put("trainedAt", model.trainedAt);
            root.put("config", model.config.toJson());

            JSONArray features = new JSONArray();
            for (String feature : model.features) {
                features.put(feature);
            }
            root.put("features", features);

            JSONArray labels = new JSONArray();
            JSONArray vectors = new JSONArray();
            for (ModelVector vector : model.vectors) {
                labels.put(vector.label);
                JSONObject vectorJson = new JSONObject();
                vectorJson.put("label", vector.label);
                vectorJson.put("pointId", vector.pointId);
                vectorJson.put("groupKey", vector.groupKey);
                JSONArray values = new JSONArray();
                for (double value : vector.values) {
                    if (Double.isNaN(value)) {
                        values.put(JSONObject.NULL);
                    } else {
                        values.put(value);
                    }
                }
                vectorJson.put("values", values);
                vectors.put(vectorJson);
            }
            root.put("labels", labels);
            root.put("vectors", vectors);
            root.put("report", encodeReport(model.report));
            return root.toString(2);
        } catch (JSONException e) {
            throw new IllegalStateException("生成模型 JSON 失败", e);
        }
    }

    public static KnnModel decode(String json) {
        if (json == null || json.trim().isEmpty()) {
            throw new IllegalArgumentException("模型文件内容为空");
        }
        try {
            JSONObject root = new JSONObject(json);
            require(FORMAT.equals(root.optString("format", "")),
                    "模型格式不匹配：缺少 " + FORMAT + " 标识");
            int formatVersion = root.optInt("formatVersion", 0);
            require(formatVersion == FORMAT_VERSION,
                    "不支持的模型格式版本：" + formatVersion);

            KnnModel model = new KnnModel();
            model.version = root.optInt("modelVersion", 0);
            require(model.version > 0, "模型版本无效");
            model.algorithm = root.optString("algorithm", "");
            require(KnnModel.ALGORITHM.equals(model.algorithm),
                    "不支持的模型算法：" + model.algorithm);
            model.trainedAt = root.optLong("trainedAt", 0L);
            JSONObject configJson = root.optJSONObject("config");
            require(configJson != null, "模型缺少 KNN 参数");
            model.config = KnnConfig.fromJson(configJson);
            model.config.validate();

            JSONArray features = root.optJSONArray("features");
            require(features != null && features.length() > 0, "模型缺少 AP 特征列表");
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < features.length(); i++) {
                String feature = features.optString(i, "");
                require(!feature.isEmpty(), "第 " + (i + 1) + " 个 AP 特征为空");
                require(seen.add(feature), "AP 特征重复：" + feature);
                model.features.add(feature);
            }

            JSONArray labels = root.optJSONArray("labels");
            JSONArray vectors = root.optJSONArray("vectors");
            require(vectors != null && vectors.length() > 0, "模型缺少训练向量");
            require(labels != null && labels.length() == vectors.length(),
                    "模型标签数量与训练向量数量不一致");
            for (int i = 0; i < vectors.length(); i++) {
                JSONObject vectorJson = vectors.optJSONObject(i);
                require(vectorJson != null, "第 " + (i + 1) + " 条训练向量格式错误");
                ModelVector vector = new ModelVector();
                vector.label = labels.optInt(i, Integer.MIN_VALUE);
                require(vector.label != Integer.MIN_VALUE,
                        "第 " + (i + 1) + " 条训练向量缺少楼层标签");
                if (vectorJson.has("label")) {
                    require(vectorJson.optInt("label", vector.label) == vector.label,
                            "第 " + (i + 1) + " 条训练向量标签不一致");
                }
                vector.pointId = vectorJson.optLong("pointId", 0L);
                vector.groupKey = vectorJson.optString("groupKey", "");
                JSONArray values = vectorJson.optJSONArray("values");
                require(values != null && values.length() == model.features.size(),
                        "第 " + (i + 1) + " 条训练向量维度与特征数量不一致");
                vector.values = new double[values.length()];
                boolean hasValue = false;
                for (int j = 0; j < values.length(); j++) {
                    if (values.isNull(j)) {
                        vector.values[j] = Double.NaN;
                    } else {
                        vector.values[j] = values.optDouble(j, Double.NaN);
                        require(!Double.isNaN(vector.values[j]),
                                "第 " + (i + 1) + " 条训练向量包含非法数值");
                        hasValue = true;
                    }
                }
                require(hasValue, "第 " + (i + 1) + " 条训练向量没有任何 AP 数据");
                model.vectors.add(vector);
            }

            JSONObject reportJson = root.optJSONObject("report");
            require(reportJson != null, "模型缺少评估报告");
            model.report = decodeReport(reportJson, model.features.size());
            return model;
        } catch (JSONException e) {
            throw new IllegalArgumentException("模型文件解析失败：" + e.getMessage());
        }
    }

    private static JSONObject encodeReport(TrainReport report) throws JSONException {
        JSONObject o = new JSONObject();
        if (report == null) {
            return o;
        }
        o.put("trainSampleCount", report.trainSampleCount);
        o.put("testSampleCount", report.testSampleCount);
        o.put("featureCount", report.featureCount);
        o.put("classCount", report.classCount);
        o.put("unrecognizedCount", report.unrecognizedCount);
        o.put("accuracy", report.accuracy);
        o.put("averageMatchDistance", report.averageMatchDistance);

        JSONArray classes = new JSONArray();
        JSONArray perFloorCounts = new JSONArray();
        JSONArray perFloorAccuracy = new JSONArray();
        for (int i = 0; i < report.classes.size(); i++) {
            classes.put(report.classes.get(i));
            perFloorCounts.put(report.perFloorTestCount.get(i));
            double accuracy = report.perFloorAccuracy.get(i);
            if (Double.isNaN(accuracy)) {
                perFloorAccuracy.put(JSONObject.NULL);
            } else {
                perFloorAccuracy.put(accuracy);
            }
        }
        o.put("classes", classes);
        o.put("perFloorTestCount", perFloorCounts);
        o.put("perFloorAccuracy", perFloorAccuracy);

        JSONArray confusion = new JSONArray();
        for (int[] row : report.confusion) {
            JSONArray rowJson = new JSONArray();
            for (int value : row) {
                rowJson.put(value);
            }
            confusion.put(rowJson);
        }
        o.put("confusion", confusion);

        JSONArray warnings = new JSONArray();
        for (String warning : report.warnings) {
            warnings.put(warning);
        }
        o.put("warnings", warnings);

        JSONArray details = new JSONArray();
        for (TestDetail detail : report.details) {
            JSONObject d = new JSONObject();
            d.put("sampleId", detail.sampleId);
            d.put("pointId", detail.pointId);
            d.put("groupKey", detail.groupKey);
            d.put("actualFloor", detail.actualFloor);
            if (detail.predictedFloor == null) {
                d.put("predictedFloor", JSONObject.NULL);
            } else {
                d.put("predictedFloor", detail.predictedFloor);
            }
            d.put("recognized", detail.recognized);
            d.put("score", detail.score);
            d.put("distance", detail.distance);
            d.put("matchedApCount", detail.matchedApCount);
            d.put("reason", detail.reason);
            details.put(d);
        }
        o.put("details", details);
        return o;
    }

    private static TrainReport decodeReport(JSONObject o, int featureCount) throws JSONException {
        TrainReport report = new TrainReport();
        report.trainSampleCount = o.optInt("trainSampleCount", 0);
        report.testSampleCount = o.optInt("testSampleCount", 0);
        report.featureCount = o.optInt("featureCount", 0);
        report.classCount = o.optInt("classCount", 0);
        report.unrecognizedCount = o.optInt("unrecognizedCount", 0);
        report.accuracy = o.optDouble("accuracy", 0.0);
        report.averageMatchDistance = o.optDouble("averageMatchDistance", 0.0);
        require(report.featureCount == featureCount,
                "评估报告的特征数量与模型不一致");

        JSONArray classes = o.optJSONArray("classes");
        require(classes != null && classes.length() == report.classCount,
                "评估报告的楼层类别数量不一致");
        for (int i = 0; i < classes.length(); i++) {
            report.classes.add(classes.optInt(i, 0));
        }

        JSONArray counts = o.optJSONArray("perFloorTestCount");
        JSONArray accuracies = o.optJSONArray("perFloorAccuracy");
        require(counts != null && counts.length() == report.classCount,
                "评估报告的各楼层测试数量不完整");
        require(accuracies != null && accuracies.length() == report.classCount,
                "评估报告的各楼层准确率不完整");
        for (int i = 0; i < report.classCount; i++) {
            report.perFloorTestCount.add(counts.optInt(i, 0));
            report.perFloorAccuracy.add(accuracies.isNull(i)
                    ? Double.NaN : accuracies.optDouble(i, Double.NaN));
        }

        JSONArray confusion = o.optJSONArray("confusion");
        require(confusion != null && confusion.length() == report.classCount,
                "混淆矩阵行数不正确");
        report.confusion = new int[report.classCount][report.classCount + 1];
        for (int i = 0; i < report.classCount; i++) {
            JSONArray row = confusion.optJSONArray(i);
            require(row != null && row.length() == report.classCount + 1,
                    "混淆矩阵列数不正确");
            for (int j = 0; j <= report.classCount; j++) {
                report.confusion[i][j] = row.optInt(j, 0);
            }
        }

        JSONArray warnings = o.optJSONArray("warnings");
        if (warnings != null) {
            for (int i = 0; i < warnings.length(); i++) {
                report.warnings.add(warnings.optString(i, ""));
            }
        }

        JSONArray details = o.optJSONArray("details");
        if (details != null) {
            for (int i = 0; i < details.length(); i++) {
                JSONObject d = details.optJSONObject(i);
                if (d == null) {
                    continue;
                }
                TestDetail detail = new TestDetail();
                detail.sampleId = d.optLong("sampleId", 0L);
                detail.pointId = d.optLong("pointId", 0L);
                detail.groupKey = d.optString("groupKey", "");
                detail.actualFloor = d.optInt("actualFloor", 0);
                detail.predictedFloor = d.isNull("predictedFloor")
                        ? null : d.optInt("predictedFloor", 0);
                detail.recognized = d.optBoolean("recognized", false);
                detail.score = d.optDouble("score", 0.0);
                detail.distance = d.optDouble("distance", 0.0);
                detail.matchedApCount = d.optInt("matchedApCount", 0);
                detail.reason = d.optString("reason", "");
                report.details.add(detail);
            }
        }
        return report;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
