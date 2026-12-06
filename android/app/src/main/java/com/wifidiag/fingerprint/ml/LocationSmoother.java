package com.wifidiag.fingerprint.ml;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 定位结果时间窗口平滑：只统计可信结果，多数票决定平滑楼层。
 * 窗口内出现平票时返回本次原始预测值，避免平滑掩盖跳变。
 */
public class LocationSmoother {

    public static final class Result {
        /** 平滑后的楼层；窗口内没有可信结果时为 null。 */
        public final Integer smoothedFloor;
        public final int sampleCount;
        public final int rawFloor;

        Result(Integer smoothedFloor, int sampleCount, int rawFloor) {
            this.smoothedFloor = smoothedFloor;
            this.sampleCount = sampleCount;
            this.rawFloor = rawFloor;
        }
    }

    private final Deque<Integer> trustedFloors = new ArrayDeque<>();

    /** 记录一次定位并返回平滑结果。不可信结果不会进入窗口。 */
    public Result smooth(int rawFloor, boolean trusted, InferenceConfig config) {
        if (trusted) {
            int window = Math.max(1, config.smoothingWindow);
            trustedFloors.addLast(rawFloor);
            while (trustedFloors.size() > window) {
                trustedFloors.removeFirst();
            }
        }
        if (trustedFloors.isEmpty()) {
            return new Result(null, 0, rawFloor);
        }

        Map<Integer, Integer> counts = new LinkedHashMap<>();
        for (Integer floor : trustedFloors) {
            Integer count = counts.get(floor);
            counts.put(floor, count == null ? 1 : count + 1);
        }
        int maxCount = 0;
        Integer best = null;
        boolean tie = false;
        for (Map.Entry<Integer, Integer> entry : counts.entrySet()) {
            int count = entry.getValue();
            if (count > maxCount) {
                maxCount = count;
                best = entry.getKey();
                tie = false;
            } else if (count == maxCount) {
                tie = true;
            }
        }
        int smoothed = tie || best == null ? rawFloor : best;
        return new Result(smoothed, trustedFloors.size(), rawFloor);
    }

    public void reset() {
        trustedFloors.clear();
    }

    public int size() {
        return trustedFloors.size();
    }
}
