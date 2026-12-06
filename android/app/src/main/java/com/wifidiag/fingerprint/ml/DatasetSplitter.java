package com.wifidiag.fingerprint.ml;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 按采集组划分训练集/测试集，避免同一连续采集过程的相似帧同时进入两边。
 * 优先从拥有多个采集组的楼层中抽取测试组，保证每个楼层仍有训练样本。
 */
public final class DatasetSplitter {

    private static final double TEST_RATIO = 0.25;

    public static final class Split {
        public final List<TrainSample> train = new ArrayList<>();
        public final List<TrainSample> test = new ArrayList<>();
        public final List<String> warnings = new ArrayList<>();
    }

    private DatasetSplitter() {
    }

    public static Split split(List<TrainSample> samples) {
        Split split = new Split();
        if (samples == null || samples.isEmpty()) {
            throw new IllegalArgumentException("没有可用的训练样本");
        }

        Map<String, List<TrainSample>> groups = new TreeMap<>();
        for (TrainSample sample : samples) {
            List<TrainSample> list = groups.get(sample.groupKey);
            if (list == null) {
                list = new ArrayList<>();
                groups.put(sample.groupKey, list);
            }
            list.add(sample);
        }
        if (groups.size() < 2) {
            throw new IllegalArgumentException("采集组数量不足（至少需要 2 个采集组），请增加采集次数");
        }

        Map<Integer, List<String>> groupsByFloor = new TreeMap<>();
        for (Map.Entry<String, List<TrainSample>> entry : groups.entrySet()) {
            int floor = entry.getValue().get(0).floor;
            List<String> keys = groupsByFloor.get(floor);
            if (keys == null) {
                keys = new ArrayList<>();
                groupsByFloor.put(floor, keys);
            }
            keys.add(entry.getKey());
        }

        int targetTestGroups = (int) Math.round(groups.size() * TEST_RATIO);
        targetTestGroups = Math.max(1, targetTestGroups);
        targetTestGroups = Math.min(targetTestGroups, groups.size() - 1);

        Set<String> testKeys = new LinkedHashSet<>();
        boolean addedInRound = true;
        while (testKeys.size() < targetTestGroups && addedInRound) {
            addedInRound = false;
            for (List<String> keys : groupsByFloor.values()) {
                if (testKeys.size() >= targetTestGroups) {
                    break;
                }
                int chosen = 0;
                for (String key : keys) {
                    if (testKeys.contains(key)) {
                        chosen++;
                    }
                }
                // 至少保留一个采集组在该楼层的训练集中。
                if (keys.size() - chosen <= 1) {
                    continue;
                }
                for (int i = keys.size() - 1; i >= 0; i--) {
                    String key = keys.get(i);
                    if (!testKeys.contains(key)) {
                        testKeys.add(key);
                        addedInRound = true;
                        break;
                    }
                }
            }
        }

        if (testKeys.isEmpty()) {
            throw new IllegalArgumentException(
                    "每个楼层只有一个采集组，无法在保证各楼层训练样本的前提下划分测试集，"
                            + "请为至少一个楼层追加一次采集");
        }

        for (Map.Entry<String, List<TrainSample>> entry : groups.entrySet()) {
            if (testKeys.contains(entry.getKey())) {
                split.test.addAll(entry.getValue());
            } else {
                split.train.addAll(entry.getValue());
            }
        }
        split.train.sort(sampleComparator());
        split.test.sort(sampleComparator());

        for (Map.Entry<Integer, List<String>> entry : groupsByFloor.entrySet()) {
            if (entry.getValue().size() == 1) {
                split.warnings.add("楼层 F" + entry.getKey()
                        + " 只有 1 个采集组，已全部用于训练");
            }
        }
        return split;
    }

    private static Comparator<TrainSample> sampleComparator() {
        return Comparator
                .comparing((TrainSample s) -> s.groupKey)
                .thenComparingLong(s -> s.collectedAt)
                .thenComparingLong(s -> s.sampleId);
    }
}
