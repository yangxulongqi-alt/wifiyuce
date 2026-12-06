package com.wifidiag.fingerprint.ml;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONObject;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

public class InferencePipelineTest {

    private static KnnModel model(KnnConfig config, int[] labels, double[][] values) {
        KnnModel model = new KnnModel();
        model.version = 1;
        model.features.add("A");
        model.features.add("B");
        model.config = config;
        for (int i = 0; i < labels.length; i++) {
            ModelVector vector = new ModelVector();
            vector.label = labels[i];
            vector.values = values[i];
            model.vectors.add(vector);
        }
        return model;
    }

    private static KnnConfig matchingConfig() {
        KnnConfig config = new KnnConfig();
        config.k = 1;
        config.minCommonAp = 1;
        config.minMatchScore = 0.5;
        config.maxDistance = 100.0;
        return config;
    }

    private static Map<String, Integer> scan(int a, int b) {
        Map<String, Integer> map = new HashMap<>();
        map.put("A", a);
        map.put("B", b);
        return map;
    }

    @Test
    public void configRoundTripKeepsAllFields() throws Exception {
        InferenceConfig config = new InferenceConfig();
        config.baseFloor = -1;
        config.baseHeight = 2.5;
        config.defaultFloorHeight = 3.2;
        config.floorHeights.put(2, 7.5);
        config.floorHeights.put(-2, -1.25);
        config.smoothingEnabled = false;
        config.smoothingWindow = 5;
        config.staleTimeoutMs = 45000L;

        InferenceConfig decoded = InferenceConfig.fromJson(
                new JSONObject(config.toJson().toString()));
        assertEquals(-1, decoded.baseFloor);
        assertEquals(2.5, decoded.baseHeight, 1e-9);
        assertEquals(3.2, decoded.defaultFloorHeight, 1e-9);
        assertEquals(2, decoded.floorHeights.size());
        assertEquals(7.5, decoded.floorHeights.get(2), 1e-9);
        assertEquals(-1.25, decoded.floorHeights.get(-2), 1e-9);
        assertFalse(decoded.smoothingEnabled);
        assertEquals(5, decoded.smoothingWindow);
        assertEquals(45000L, decoded.staleTimeoutMs);
    }

    @Test
    public void configRejectsInvalidValues() {
        InferenceConfig config = new InferenceConfig();
        config.defaultFloorHeight = 0;
        try {
            config.validate();
            fail("默认层高为 0 时应校验失败");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("默认层高"));
        }
    }

    @Test
    public void heightEstimatorUsesDefaultHeightAndExplicitMapping() {
        InferenceConfig config = new InferenceConfig();
        config.baseFloor = 1;
        config.baseHeight = 10.0;
        config.defaultFloorHeight = 3.0;

        assertEquals(16.0, HeightEstimator.heightOf(3, config), 1e-9);
        assertEquals(6.0, HeightEstimator.relativeHeight(3, config), 1e-9);
        // 负楼层：10 + (-1 - 1) * 3 = 4，相对高度 -6。
        assertEquals(4.0, HeightEstimator.heightOf(-1, config), 1e-9);
        assertEquals(-6.0, HeightEstimator.relativeHeight(-1, config), 1e-9);

        // 显式映射优先于默认层高公式。
        config.floorHeights.put(3, 22.0);
        assertEquals(12.0, HeightEstimator.relativeHeight(3, config), 1e-9);

        config.defaultFloorHeight = 3.333;
        assertEquals(3.33, HeightEstimator.relativeHeight(2, config), 1e-9);
    }

    @Test
    public void smootherUsesOnlyTrustedResultsAndMajorityVote() {
        InferenceConfig config = new InferenceConfig();
        config.smoothingWindow = 3;
        LocationSmoother smoother = new LocationSmoother();

        assertEquals(Integer.valueOf(2),
                smoother.smooth(2, true, config).smoothedFloor);
        // 1:1 平票时返回本次原始楼层。
        LocationSmoother.Result tie = smoother.smooth(3, true, config);
        assertEquals(2, tie.sampleCount);
        assertEquals(Integer.valueOf(3), tie.smoothedFloor);
        assertEquals(Integer.valueOf(3), smoother.smooth(3, true, config).smoothedFloor);

        // 不可信结果不参与投票。
        LocationSmoother.Result untrusted = smoother.smooth(9, false, config);
        assertEquals(3, untrusted.sampleCount);
        assertEquals(Integer.valueOf(3), untrusted.smoothedFloor);

        // 窗口滑动后 3 仍占多数。
        assertEquals(Integer.valueOf(3), smoother.smooth(2, true, config).smoothedFloor);
        smoother.reset();
        assertEquals(0, smoother.size());
        assertNull(smoother.smooth(1, false, config).smoothedFloor);
    }

    @Test
    public void engineReportsModelNotLoaded() {
        InferenceConfig config = new InferenceConfig();
        InferenceEngine.Result result = InferenceEngine.infer(
                scan(-50, -60), null, config, new LocationSmoother(), 1000L, 1000L);
        assertEquals(InferenceEngine.Status.MODEL_NOT_LOADED, result.status);
        assertNull(result.floor);
        assertFalse(result.trusted);
    }

    @Test
    public void engineReportsScanFailedForEmptyScan() {
        KnnModel model = model(matchingConfig(), new int[]{2},
                new double[][]{{-50, -60}});
        InferenceEngine.Result result = InferenceEngine.infer(
                new HashMap<>(), model, new InferenceConfig(), new LocationSmoother(),
                1000L, 1000L);
        assertEquals(InferenceEngine.Status.SCAN_FAILED, result.status);
        assertNull(result.floor);
    }

    @Test
    public void engineReportsStaleScan() {
        InferenceConfig config = new InferenceConfig();
        config.staleTimeoutMs = 1000L;
        KnnModel model = model(matchingConfig(), new int[]{2},
                new double[][]{{-50, -60}});
        InferenceEngine.Result result = InferenceEngine.infer(
                scan(-50, -60), model, config, new LocationSmoother(), 1000L, 5000L);
        assertEquals(InferenceEngine.Status.STALE, result.status);
        assertNull(result.floor);
    }

    @Test
    public void engineReportsInsufficientKnownAp() {
        KnnConfig knnConfig = matchingConfig();
        knnConfig.minCommonAp = 2;
        KnnModel model = model(knnConfig, new int[]{2}, new double[][]{{-50, -60}});
        Map<String, Integer> scan = new HashMap<>();
        scan.put("A", -50);

        InferenceEngine.Result result = InferenceEngine.infer(
                scan, model, new InferenceConfig(), new LocationSmoother(), 1000L, 1000L);
        assertEquals(InferenceEngine.Status.INSUFFICIENT_AP, result.status);
        assertEquals(1, result.knownApCount);
        assertEquals(2, result.totalFeatures);
    }

    @Test
    public void engineSuccessComputesFloorAndRelativeHeight() {
        InferenceConfig config = new InferenceConfig();
        config.baseFloor = 1;
        config.baseHeight = 0.0;
        config.defaultFloorHeight = 3.5;
        KnnModel model = model(matchingConfig(), new int[]{2, 4},
                new double[][]{{-50, -60}, {-90, -95}});

        InferenceEngine.Result result = InferenceEngine.infer(
                scan(-52, -62), model, config, new LocationSmoother(), 1000L, 2000L);
        assertEquals(InferenceEngine.Status.SUCCESS, result.status);
        assertTrue(result.trusted);
        assertEquals(Integer.valueOf(2), result.floor);
        assertEquals(3.5, result.relativeHeight, 1e-9);
        assertEquals(Integer.valueOf(2), result.smoothedFloor);
        assertEquals(2, result.knownApCount);
        assertEquals(2, result.totalFeatures);
        assertEquals(2, result.matchedApCount);
    }

    @Test
    public void engineKeepsCandidateFloorWhenUntrusted() {
        KnnConfig knnConfig = matchingConfig();
        knnConfig.k = 2;
        knnConfig.minMatchScore = 0.8;
        KnnModel model = model(knnConfig, new int[]{2, 4},
                new double[][]{{-50, -60}, {-54, -60}});
        InferenceConfig config = new InferenceConfig();
        config.baseFloor = 1;
        config.defaultFloorHeight = 3.0;

        InferenceEngine.Result result = InferenceEngine.infer(
                scan(-52, -60), model, config, new LocationSmoother(), 1000L, 2000L);
        assertEquals(InferenceEngine.Status.UNTRUSTED, result.status);
        assertFalse(result.trusted);
        assertTrue(result.hasCandidate);
        assertEquals(Integer.valueOf(2), result.floor);
        assertEquals(3.0, result.relativeHeight, 1e-9);
        assertNull(result.smoothedFloor);
        assertTrue(result.reason.contains("匹配得分低于阈值"));
    }

    @Test
    public void engineAppliesSmoothingAcrossTrustedBatches() {
        InferenceConfig config = new InferenceConfig();
        config.smoothingEnabled = true;
        config.smoothingWindow = 3;
        KnnModel model = model(matchingConfig(), new int[]{2},
                new double[][]{{-50, -60}});
        LocationSmoother smoother = new LocationSmoother();

        InferenceEngine.Result first = InferenceEngine.infer(
                scan(-50, -60), model, config, smoother, 1000L, 2000L);
        InferenceEngine.Result second = InferenceEngine.infer(
                scan(-51, -61), model, config, smoother, 6000L, 7000L);
        assertEquals(InferenceEngine.Status.SUCCESS, first.status);
        assertEquals(Integer.valueOf(2), first.smoothedFloor);
        assertEquals(Integer.valueOf(2), second.smoothedFloor);
    }
}
