package com.wifidiag.fingerprint.data;

import java.util.ArrayList;
import java.util.List;

/** 采集质量统计结果。 */
public final class QualityReport {

    public static final class ApStat {
        public String bssid = "";
        public String ssid = "";
        public int appearances;
        public double appearanceRate;
        public double meanRssi;
        public double stdRssi;
    }

    public int frameCount;
    public int minApCount;
    public int maxApCount;
    public double avgApCount;
    public double apCountStd;
    public double avgOverlapRatio;
    public long avgIntervalMillis;
    public String grade = "无样本";
    public final List<ApStat> apStats = new ArrayList<>();
    public final List<String> warnings = new ArrayList<>();

    public boolean hasWarnings() {
        return !warnings.isEmpty();
    }
}
