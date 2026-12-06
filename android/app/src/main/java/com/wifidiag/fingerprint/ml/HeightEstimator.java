package com.wifidiag.fingerprint.ml;

import java.util.Locale;

/** 楼层相对高度估算：显式楼层映射优先，否则使用基准高度与默认层高。 */
public final class HeightEstimator {

    private HeightEstimator() {
    }

    /** 楼层相对基准面的高度（米）。支持负楼层。 */
    public static double heightOf(int floor, InferenceConfig config) {
        Double explicit = config.floorHeights.get(floor);
        if (explicit != null) {
            return explicit;
        }
        return config.baseHeight + (floor - config.baseFloor) * config.defaultFloorHeight;
    }

    /**
     * 相对高度 = 预测楼层高度 - 基准楼层高度。
     * 结果保留两位小数，不代表精确海拔或三维定位高度。
     */
    public static double relativeHeight(int floor, InferenceConfig config) {
        return round2(heightOf(floor, config) - config.baseHeight);
    }

    public static String formatMeters(double meters) {
        return String.format(Locale.US, "%.2f m", meters);
    }

    public static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
