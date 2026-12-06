package com.wifidiag.fingerprint.ml;

import com.wifidiag.fingerprint.data.FingerprintSample;
import com.wifidiag.fingerprint.data.SampleAp;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** 把数据库样本转换为训练样本，并按“采集点 + 连续采集会话”生成采集组。 */
public final class DatasetBuilder {

    /** 同一采集点内，两帧间隔超过该值视为新的采集组（新的一次采集任务）。 */
    public static final long SESSION_GAP_MS = 5 * 60 * 1000L;

    private DatasetBuilder() {
    }

    public static List<TrainSample> build(List<FingerprintSample> rawSamples) {
        return build(rawSamples, SESSION_GAP_MS);
    }

    public static List<TrainSample> build(List<FingerprintSample> rawSamples, long sessionGapMs) {
        List<TrainSample> result = new ArrayList<>();
        if (rawSamples == null || rawSamples.isEmpty()) {
            return result;
        }
        Map<Long, List<FingerprintSample>> byPoint = new TreeMap<>();
        for (FingerprintSample sample : rawSamples) {
            if (sample == null) {
                continue;
            }
            List<FingerprintSample> list = byPoint.get(sample.pointId);
            if (list == null) {
                list = new ArrayList<>();
                byPoint.put(sample.pointId, list);
            }
            list.add(sample);
        }

        for (Map.Entry<Long, List<FingerprintSample>> entry : byPoint.entrySet()) {
            List<FingerprintSample> samples = entry.getValue();
            samples.sort(Comparator
                    .comparingLong((FingerprintSample s) -> s.collectedAt)
                    .thenComparingLong(s -> s.id));
            int session = 0;
            long previousCollectedAt = 0L;
            for (FingerprintSample sample : samples) {
                if (previousCollectedAt > 0 && sample.collectedAt > 0
                        && sample.collectedAt - previousCollectedAt > sessionGapMs) {
                    session++;
                }
                if (sample.collectedAt > 0) {
                    previousCollectedAt = sample.collectedAt;
                }
                result.add(toTrainSample(sample, entry.getKey() + "#" + session));
            }
        }
        return result;
    }

    private static TrainSample toTrainSample(FingerprintSample sample, String groupKey) {
        TrainSample trainSample = new TrainSample();
        trainSample.sampleId = sample.id;
        trainSample.pointId = sample.pointId;
        trainSample.floor = sample.floorNum;
        trainSample.collectedAt = sample.collectedAt;
        trainSample.groupKey = groupKey;
        if (sample.aps != null) {
            for (SampleAp ap : sample.aps) {
                if (ap == null || ap.bssid == null) {
                    continue;
                }
                String bssid = ap.bssid.trim().toUpperCase(Locale.US);
                if (bssid.isEmpty()) {
                    continue;
                }
                Integer existing = trainSample.rssi.get(bssid);
                if (existing == null || ap.rssi > existing) {
                    trainSample.rssi.put(bssid, ap.rssi);
                }
            }
        }
        return trainSample;
    }

    /** 按采集组统计样本分布，便于调试与展示。 */
    public static Map<String, Integer> groupSizes(List<TrainSample> samples) {
        Map<String, Integer> groups = new LinkedHashMap<>();
        for (TrainSample sample : samples) {
            Integer count = groups.get(sample.groupKey);
            groups.put(sample.groupKey, count == null ? 1 : count + 1);
        }
        return groups;
    }
}
