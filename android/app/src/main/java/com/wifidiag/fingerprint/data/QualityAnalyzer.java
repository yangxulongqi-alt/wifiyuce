package com.wifidiag.fingerprint.data;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 指纹采集质量分析（纯 Java，可单元测试）。 */
public final class QualityAnalyzer {

    /** 平均每帧 AP 少于该值视为有效 AP 过少。 */
    public static final double MIN_AVG_AP = 3.0;
    /** AP 数量变异系数超过该值视为波动过大。 */
    public static final double MAX_AP_COUNT_CV = 0.6;
    /** 平均扫描间隔超过该值视为结果长期未更新。 */
    public static final long MAX_AVG_INTERVAL_MS = 30_000L;
    /** 相邻批次 AP 重合率低于该值视为环境不稳定。 */
    public static final double MIN_OVERLAP_RATIO = 0.3;
    /** AP 至少出现次数达到该值才统计信号稳定性。 */
    public static final int MIN_APPEARANCE_FOR_STD = 3;
    /** 单 AP RSSI 标准差超过该值视为信号变化异常。 */
    public static final double MAX_AP_RSSI_STD = 12.0;
    /** 判定两个采集点指纹相似所需的最少共同 AP。 */
    public static final int MIN_SIMILAR_SHARED_APS = 5;
    /** 判定两个采集点指纹相似允许的平均 RSSI 差（dB）。 */
    public static final double MAX_SIMILAR_MEAN_DIFF = 3.0;

    private QualityAnalyzer() {
    }

    public static QualityReport analyze(List<FingerprintSample> samples) {
        QualityReport report = new QualityReport();
        List<FingerprintSample> ordered = new ArrayList<>();
        if (samples != null) {
            for (FingerprintSample sample : samples) {
                if (sample != null) {
                    ordered.add(sample);
                }
            }
        }
        ordered.sort(Comparator.comparingLong(QualityAnalyzer::frameTimeMillis));

        report.frameCount = ordered.size();
        if (ordered.isEmpty()) {
            report.warnings.add("该采集点尚无有效样本");
            report.grade = "无样本";
            return report;
        }

        Map<String, Accumulator> accumulators = new LinkedHashMap<>();
        List<Set<String>> frameSets = new ArrayList<>();
        int[] apCounts = new int[ordered.size()];
        long previousTime = -1L;
        long intervalSum = 0L;
        int intervalCount = 0;
        double overlapSum = 0.0;
        int overlapCount = 0;

        for (int i = 0; i < ordered.size(); i++) {
            FingerprintSample sample = ordered.get(i);
            Set<String> frameSet = new HashSet<>();
            if (sample.aps != null) {
                for (SampleAp ap : sample.aps) {
                    if (ap == null || ap.bssid == null || ap.bssid.isEmpty()) {
                        continue;
                    }
                    frameSet.add(ap.bssid);
                    Accumulator acc = accumulators.get(ap.bssid);
                    if (acc == null) {
                        acc = new Accumulator(ap.bssid);
                        accumulators.put(ap.bssid, acc);
                    }
                    acc.add(ap.rssi, ap.ssid);
                }
            }
            apCounts[i] = frameSet.size();
            frameSets.add(frameSet);

            if (i > 0) {
                Set<String> previous = frameSets.get(i - 1);
                Set<String> union = new HashSet<>(previous);
                union.addAll(frameSet);
                if (!union.isEmpty()) {
                    Set<String> intersection = new HashSet<>(previous);
                    intersection.retainAll(frameSet);
                    overlapSum += (double) intersection.size() / union.size();
                    overlapCount++;
                }
            }

            long time = frameTimeMillis(sample);
            if (previousTime > 0 && time > previousTime) {
                intervalSum += time - previousTime;
                intervalCount++;
            }
            previousTime = time;
        }

        int min = Integer.MAX_VALUE;
        int max = 0;
        long total = 0L;
        for (int count : apCounts) {
            min = Math.min(min, count);
            max = Math.max(max, count);
            total += count;
        }
        report.minApCount = min;
        report.maxApCount = max;
        report.avgApCount = (double) total / ordered.size();
        report.apCountStd = std(apCounts, report.avgApCount);
        report.avgOverlapRatio = overlapCount == 0 ? 0.0 : overlapSum / overlapCount;
        report.avgIntervalMillis = intervalCount == 0 ? 0L : intervalSum / intervalCount;

        for (Accumulator acc : accumulators.values()) {
            report.apStats.add(acc.toStat(ordered.size()));
        }
        report.apStats.sort((a, b) -> Double.compare(b.meanRssi, a.meanRssi));

        buildWarnings(report);
        report.grade = report.warnings.isEmpty() ? "良好" : "需复核";
        return report;
    }

    /** 比较两个采集点的平均 RSSI 指纹是否高度相似。 */
    public static boolean areSimilar(Map<String, Double> a, Map<String, Double> b) {
        return areSimilar(a, b, MIN_SIMILAR_SHARED_APS, MAX_SIMILAR_MEAN_DIFF);
    }

    public static boolean areSimilar(Map<String, Double> a, Map<String, Double> b,
                                     int minShared, double maxMeanAbsDiff) {
        if (a == null || b == null) {
            return false;
        }
        int shared = 0;
        double diffSum = 0.0;
        for (Map.Entry<String, Double> entry : a.entrySet()) {
            Double other = b.get(entry.getKey());
            if (other == null) {
                continue;
            }
            shared++;
            diffSum += Math.abs(entry.getValue() - other);
        }
        return shared >= minShared && shared > 0 && diffSum / shared <= maxMeanAbsDiff;
    }

    public static double meanRssi(List<FingerprintSample> samples, String bssid) {
        long sum = 0L;
        int count = 0;
        for (FingerprintSample sample : samples) {
            if (sample == null || sample.aps == null) {
                continue;
            }
            for (SampleAp ap : sample.aps) {
                if (ap != null && bssid.equalsIgnoreCase(ap.bssid)) {
                    sum += ap.rssi;
                    count++;
                }
            }
        }
        return count == 0 ? 0.0 : (double) sum / count;
    }

    private static void buildWarnings(QualityReport report) {
        if (report.avgApCount < MIN_AVG_AP) {
            report.warnings.add(String.format(Locale.US,
                    "平均每帧仅 %.1f 个 AP，指纹特征偏少（建议至少 %.0f 个）",
                    report.avgApCount, MIN_AVG_AP));
        }
        if (report.avgApCount > 0
                && report.apCountStd / report.avgApCount > MAX_AP_COUNT_CV) {
            report.warnings.add(String.format(Locale.US,
                    "每帧 AP 数量波动较大（平均 %.1f，标准差 %.1f）",
                    report.avgApCount, report.apCountStd));
        }
        if (report.avgIntervalMillis > MAX_AVG_INTERVAL_MS) {
            report.warnings.add(String.format(Locale.US,
                    "扫描间隔偏大（平均 %.1f 秒），扫描结果可能长期未更新",
                    report.avgIntervalMillis / 1000.0));
        }
        if (report.frameCount >= 3 && report.avgOverlapRatio < MIN_OVERLAP_RATIO) {
            report.warnings.add(String.format(Locale.US,
                    "相邻批次 AP 重合率偏低（%.0f%%），环境可能不稳定",
                    report.avgOverlapRatio * 100.0));
        }

        List<QualityReport.ApStat> unstable = new ArrayList<>();
        for (QualityReport.ApStat stat : report.apStats) {
            if (stat.appearances >= MIN_APPEARANCE_FOR_STD
                    && stat.stdRssi > MAX_AP_RSSI_STD) {
                unstable.add(stat);
            }
        }
        if (!unstable.isEmpty()) {
            StringBuilder sb = new StringBuilder("部分 AP 信号波动较大：");
            int shown = Math.min(3, unstable.size());
            for (int i = 0; i < shown; i++) {
                if (i > 0) {
                    sb.append("、");
                }
                QualityReport.ApStat stat = unstable.get(i);
                sb.append(stat.bssid)
                        .append(String.format(Locale.US, "（标准差 %.1f dB）", stat.stdRssi));
            }
            if (unstable.size() > shown) {
                sb.append(" 等 ").append(unstable.size()).append(" 个");
            }
            report.warnings.add(sb.toString());
        }
    }

    private static long frameTimeMillis(FingerprintSample sample) {
        if (sample.collectedAt > 0) {
            return sample.collectedAt;
        }
        return sample.scanTimestamp > 0 ? sample.scanTimestamp / 1000L : 0L;
    }

    private static double std(int[] values, double mean) {
        if (values.length == 0) {
            return 0.0;
        }
        double sum = 0.0;
        for (int value : values) {
            double diff = value - mean;
            sum += diff * diff;
        }
        return Math.sqrt(sum / values.length);
    }

    private static final class Accumulator {
        final String bssid;
        String ssid = "";
        int count;
        long sum;
        long sumSquares;

        Accumulator(String bssid) {
            this.bssid = bssid;
        }

        void add(int rssi, String apSsid) {
            count++;
            sum += rssi;
            sumSquares += (long) rssi * rssi;
            if ((ssid == null || ssid.isEmpty()) && apSsid != null && !apSsid.isEmpty()) {
                ssid = apSsid;
            }
        }

        QualityReport.ApStat toStat(int frameCount) {
            QualityReport.ApStat stat = new QualityReport.ApStat();
            stat.bssid = bssid;
            stat.ssid = ssid;
            stat.appearances = count;
            stat.appearanceRate = frameCount == 0 ? 0.0 : (double) count / frameCount;
            stat.meanRssi = count == 0 ? 0.0 : (double) sum / count;
            double variance = count == 0
                    ? 0.0 : (double) sumSquares / count - stat.meanRssi * stat.meanRssi;
            stat.stdRssi = Math.sqrt(Math.max(0.0, variance));
            return stat;
        }
    }
}
