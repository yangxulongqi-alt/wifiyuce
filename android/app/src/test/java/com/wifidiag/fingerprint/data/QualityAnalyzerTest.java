package com.wifidiag.fingerprint.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class QualityAnalyzerTest {

    private static SampleAp ap(String bssid, int rssi) {
        SampleAp ap = new SampleAp();
        ap.bssid = bssid;
        ap.rssi = rssi;
        ap.ssid = "ssid-" + bssid;
        return ap;
    }

    private static FingerprintSample frame(long collectedAt, Object... bssidRssiPairs) {
        FingerprintSample sample = new FingerprintSample();
        sample.scanTimestamp = collectedAt * 1000L;
        sample.collectedAt = collectedAt;
        for (int i = 0; i < bssidRssiPairs.length; i += 2) {
            sample.aps.add(ap((String) bssidRssiPairs[i], (Integer) bssidRssiPairs[i + 1]));
        }
        sample.apCount = sample.aps.size();
        return sample;
    }

    @Test
    public void analyzeComputesApStatisticsAndOverlap() {
        List<FingerprintSample> samples = new ArrayList<>();
        samples.add(frame(1000, "AA:BB:CC:DD:EE:01", -50, "AA:BB:CC:DD:EE:02", -70));
        samples.add(frame(2000, "AA:BB:CC:DD:EE:01", -60, "AA:BB:CC:DD:EE:02", -80));
        samples.add(frame(3000, "AA:BB:CC:DD:EE:01", -70, "AA:BB:CC:DD:EE:03", -70));

        QualityReport report = QualityAnalyzer.analyze(samples);

        assertEquals(3, report.frameCount);
        assertEquals(2, report.minApCount);
        assertEquals(2, report.maxApCount);
        assertEquals(2.0, report.avgApCount, 1e-9);
        assertEquals(0.0, report.apCountStd, 1e-9);
        assertEquals(2.0 / 3.0, report.avgOverlapRatio, 1e-9);
        assertEquals(1000L, report.avgIntervalMillis);

        QualityReport.ApStat first = report.apStats.get(0);
        assertEquals("AA:BB:CC:DD:EE:01", first.bssid);
        assertEquals(3, first.appearances);
        assertEquals(1.0, first.appearanceRate, 1e-9);
        assertEquals(-60.0, first.meanRssi, 1e-9);
        assertEquals(Math.sqrt(200.0 / 3.0), first.stdRssi, 1e-9);

        assertTrue(report.hasWarnings());
        assertTrue(report.warnings.get(0).contains("AP"));
        assertEquals("需复核", report.grade);
    }

    @Test
    public void analyzeFlagsUnstableApSignal() {
        List<FingerprintSample> samples = new ArrayList<>();
        samples.add(frame(1000,
                "AA:BB:CC:DD:EE:01", -40, "AA:BB:CC:DD:EE:02", -60,
                "AA:BB:CC:DD:EE:03", -65));
        samples.add(frame(2000,
                "AA:BB:CC:DD:EE:01", -80, "AA:BB:CC:DD:EE:02", -60,
                "AA:BB:CC:DD:EE:03", -65));
        samples.add(frame(3000,
                "AA:BB:CC:DD:EE:01", -40, "AA:BB:CC:DD:EE:02", -60,
                "AA:BB:CC:DD:EE:03", -65));

        QualityReport report = QualityAnalyzer.analyze(samples);

        boolean found = false;
        for (String warning : report.warnings) {
            if (warning.contains("信号波动较大")) {
                found = true;
            }
            assertFalse(warning.contains("重合率偏低"));
            assertFalse(warning.contains("间隔偏大"));
        }
        assertTrue(found);
    }

    @Test
    public void analyzeFlagsLowOverlapAndLargeInterval() {
        List<FingerprintSample> samples = new ArrayList<>();
        samples.add(frame(1000, "AA:BB:CC:DD:EE:01", -50, "AA:BB:CC:DD:EE:02", -60,
                "AA:BB:CC:DD:EE:03", -70));
        samples.add(frame(2000, "AA:BB:CC:DD:EE:04", -50, "AA:BB:CC:DD:EE:05", -60,
                "AA:BB:CC:DD:EE:06", -70));
        samples.add(frame(100000, "AA:BB:CC:DD:EE:07", -50, "AA:BB:CC:DD:EE:08", -60,
                "AA:BB:CC:DD:EE:09", -70));

        QualityReport report = QualityAnalyzer.analyze(samples);

        assertEquals(0.0, report.avgOverlapRatio, 1e-9);
        assertTrue(report.warnings.toString().contains("重合率偏低"));
        assertTrue(report.warnings.toString().contains("间隔偏大"));
    }

    @Test
    public void emptySamplesAreReported() {
        QualityReport report = QualityAnalyzer.analyze(new ArrayList<>());

        assertEquals(0, report.frameCount);
        assertEquals("无样本", report.grade);
        assertEquals(1, report.warnings.size());
        assertTrue(report.warnings.get(0).contains("尚无有效样本"));
    }

    @Test
    public void similarPointsNeedEnoughSharedApsAndCloseMeans() {
        Map<String, Double> first = new HashMap<>();
        Map<String, Double> second = new HashMap<>();
        for (int i = 1; i <= 5; i++) {
            String bssid = String.format("AA:BB:CC:DD:EE:0%d", i);
            first.put(bssid, -50.0 - i);
            second.put(bssid, -52.0 - i);
        }
        assertTrue(QualityAnalyzer.areSimilar(first, second));

        Map<String, Double> far = new HashMap<>();
        for (int i = 1; i <= 5; i++) {
            far.put(String.format("AA:BB:CC:DD:EE:0%d", i), -80.0 - i);
        }
        assertFalse(QualityAnalyzer.areSimilar(first, far));

        Map<String, Double> few = new HashMap<>();
        few.put("AA:BB:CC:DD:EE:01", -50.0);
        few.put("AA:BB:CC:DD:EE:02", -51.0);
        assertFalse(QualityAnalyzer.areSimilar(first, few));
    }
}
