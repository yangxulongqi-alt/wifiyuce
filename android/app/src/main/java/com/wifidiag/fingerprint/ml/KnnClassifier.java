package com.wifidiag.fingerprint.ml;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 距离加权 KNN 推理与距离计算。 */
public final class KnnClassifier {

    public static final double EPSILON = 1e-6;

    public static final class DistanceResult {
        public boolean valid;
        public String reason = "";
        public double distance;
        public int commonAp;
        public int queryOnly;
        public int trainOnly;
    }

    public static final class Prediction {
        public boolean recognized;
        /** 是否已选出最佳候选楼层（即使匹配得分未达可信阈值）。 */
        public boolean hasCandidate;
        public int floor;
        public double score;
        public double distance;
        public int matchedApCount;
        public int knownApCount;
        public int totalFeatures;
        public String reason = "";
    }

    private KnnClassifier() {
    }

    /** 计算查询向量与训练向量的距离，并处理缺失 AP 惩罚与有效特征归一化。 */
    public static DistanceResult distance(double[] query, double[] train, KnnConfig config) {
        DistanceResult result = new DistanceResult();
        if (query == null || train == null || query.length != train.length) {
            result.reason = "特征维度不一致";
            return result;
        }
        int common = 0;
        int queryOnly = 0;
        int trainOnly = 0;
        double sumSquares = 0.0;
        for (int i = 0; i < query.length; i++) {
            boolean hasQuery = !Double.isNaN(query[i]);
            boolean hasTrain = !Double.isNaN(train[i]);
            if (hasQuery && hasTrain) {
                common++;
                double diff = query[i] - train[i];
                sumSquares += diff * diff;
            } else if (hasQuery) {
                queryOnly++;
            } else if (hasTrain) {
                trainOnly++;
            }
        }
        result.commonAp = common;
        result.queryOnly = queryOnly;
        result.trainOnly = trainOnly;
        if (common < config.minCommonAp) {
            result.reason = "共同 AP 数量不足（" + common + " < "
                    + config.minCommonAp + "）";
            return result;
        }
        int missing = queryOnly + trainOnly;
        int denominator = common + missing;
        double raw = sumSquares + config.missingPenalty * missing;
        result.distance = Math.sqrt(raw / Math.max(1, denominator));
        if (Double.isNaN(result.distance) || Double.isInfinite(result.distance)) {
            result.reason = "距离计算结果无效";
            return result;
        }
        result.valid = true;
        return result;
    }

    public static Prediction predict(double[] query, KnnModel model) {
        Prediction prediction = new Prediction();
        prediction.totalFeatures = model.features.size();
        if (query == null || query.length != model.features.size()) {
            prediction.reason = "查询特征维度与模型不一致";
            return prediction;
        }
        for (double value : query) {
            if (!Double.isNaN(value)) {
                prediction.knownApCount++;
            }
        }

        List<Neighbor> neighbors = new ArrayList<>();
        for (ModelVector vector : model.vectors) {
            DistanceResult distance = distance(query, vector.values, model.config);
            if (!distance.valid || distance.distance > model.config.maxDistance) {
                continue;
            }
            neighbors.add(new Neighbor(vector, distance));
        }
        if (neighbors.isEmpty()) {
            prediction.reason = "没有满足最低共同 AP 与最大距离的训练样本";
            return prediction;
        }
        neighbors.sort(Comparator
                .comparingDouble((Neighbor n) -> n.distance.distance)
                .thenComparingInt(n -> n.vector.label));

        int k = Math.min(model.config.k, neighbors.size());
        Map<Integer, Double> weightByFloor = new TreeMap<>();
        double totalWeight = 0.0;
        for (int i = 0; i < k; i++) {
            Neighbor neighbor = neighbors.get(i);
            double weight = model.config.inverseDistance()
                    ? 1.0 / (neighbor.distance.distance + EPSILON) : 1.0;
            Double current = weightByFloor.get(neighbor.vector.label);
            weightByFloor.put(neighbor.vector.label,
                    current == null ? weight : current + weight);
            totalWeight += weight;
        }
        if (totalWeight <= 0) {
            prediction.reason = "距离权重总和无效";
            return prediction;
        }

        int bestFloor = 0;
        double bestWeight = -1.0;
        for (Map.Entry<Integer, Double> entry : weightByFloor.entrySet()) {
            if (entry.getValue() > bestWeight) {
                bestFloor = entry.getKey();
                bestWeight = entry.getValue();
            }
        }
        Neighbor nearest = neighbors.get(0);
        prediction.floor = bestFloor;
        prediction.hasCandidate = true;
        prediction.score = bestWeight / totalWeight;
        prediction.distance = nearest.distance.distance;
        prediction.matchedApCount = nearest.distance.commonAp;
        if (prediction.score < model.config.minMatchScore) {
            prediction.reason = String.format(java.util.Locale.US,
                    "匹配得分低于阈值（%.3f < %.3f）",
                    prediction.score, model.config.minMatchScore);
            return prediction;
        }
        prediction.recognized = true;
        return prediction;
    }

    private static final class Neighbor {
        final ModelVector vector;
        final DistanceResult distance;

        Neighbor(ModelVector vector, DistanceResult distance) {
            this.vector = vector;
            this.distance = distance;
        }
    }
}
