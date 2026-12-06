package com.wifidiag.fingerprint.ml;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 以 BSSID 为维度构建统一 AP 特征集合，缺失值使用 NaN 表示。 */
public final class FingerprintFeatureBuilder {

    private FingerprintFeatureBuilder() {
    }

    public static List<String> buildFeatureList(List<TrainSample> samples, KnnConfig config) {
        Map<String, Integer> appearances = new TreeMap<>();
        for (TrainSample sample : samples) {
            for (String bssid : sample.rssi.keySet()) {
                Integer count = appearances.get(bssid);
                appearances.put(bssid, count == null ? 1 : count + 1);
            }
        }
        List<String> features = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : appearances.entrySet()) {
            if (config.featureFilterEnabled
                    && entry.getValue() < config.minFeatureAppearance) {
                continue;
            }
            features.add(entry.getKey());
        }
        return features;
    }

    public static double[] toVector(TrainSample sample, List<String> features) {
        return toVector(sample.rssi, features);
    }

    public static double[] toVector(Map<String, Integer> rssi, List<String> features) {
        double[] vector = new double[features.size()];
        Arrays.fill(vector, Double.NaN);
        for (int i = 0; i < features.size(); i++) {
            Integer value = rssi.get(features.get(i));
            if (value != null) {
                vector[i] = value;
            }
        }
        return vector;
    }
}
