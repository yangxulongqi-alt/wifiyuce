package com.wifidiag.fingerprint.ml;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.wifidiag.fingerprint.data.FingerprintSample;
import com.wifidiag.fingerprint.data.SampleAp;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class KnnPipelineTest {

    private static FingerprintSample sample(long id, long pointId, int floor,
                                           long collectedAt,
                                           String[] bssids, int[] rssis) {
        FingerprintSample sample = new FingerprintSample();
        sample.id = id;
        sample.pointId = pointId;
        sample.floorNum = floor;
        sample.collectedAt = collectedAt;
        sample.scanTimestamp = collectedAt * 10 + id;
        for (int i = 0; i < bssids.length; i++) {
            SampleAp ap = new SampleAp();
            ap.bssid = bssids[i];
            ap.rssi = rssis[i];
            ap.frequency = 2437;
            sample.aps.add(ap);
        }
        sample.apCount = bssids.length;
        return sample;
    }

    private static final String[] TWO_APS = {"AA:BB:CC:DD:EE:01", "AA:BB:CC:DD:EE:02"};

    /** 12 条样本：两个采集点、各两个采集组、每个采集组 3 帧。 */
    private static List<FingerprintSample> twoFloorSamples() {
        List<FingerprintSample> samples = new ArrayList<>();
        long id = 1;
        int[] floor1 = {-40, -50};
        int[] floor1Next = {-41, -51};
        int[] floor2 = {-80, -90};
        int[] floor2Next = {-81, -91};
        long[] bases = {0L, 700000L};
        for (int i = 0; i < 3; i++) {
            samples.add(sample(id++, 1L, 1, bases[0] + i * 5000L, TWO_APS, floor1));
            samples.add(sample(id++, 1L, 1, bases[1] + i * 5000L, TWO_APS, floor1Next));
            samples.add(sample(id++, 2L, 2, bases[0] + i * 5000L, TWO_APS, floor2));
            samples.add(sample(id++, 2L, 2, bases[1] + i * 5000L, TWO_APS, floor2Next));
        }
        return samples;
    }

    @Test
    public void datasetBuilderCreatesSessionGroupsAndKeepsStrongestRssi() {
        List<FingerprintSample> raw = new ArrayList<>();
        String[] bssids = {"aa:bb:cc:dd:ee:01", "aa:bb:cc:dd:ee:01", "AA:BB:CC:DD:EE:02"};
        int[] rssis = {-50, -40, -70};
        raw.add(sample(1, 10, 1, 1000L, bssids, rssis));
        raw.add(sample(2, 10, 1, 2000L, new String[]{bssids[0]}, new int[]{-52}));
        raw.add(sample(3, 10, 1, 2000L + DatasetBuilder.SESSION_GAP_MS + 1,
                new String[]{bssids[0]}, new int[]{-80}));
        raw.add(sample(4, 20, 2, 1000L, new String[]{bssids[0]}, new int[]{-60}));

        List<TrainSample> samples = DatasetBuilder.build(raw);
        assertEquals(4, samples.size());

        Map<String, Integer> groups = DatasetBuilder.groupSizes(samples);
        assertEquals(3, groups.size());
        assertEquals(Integer.valueOf(2), groups.get("10#0"));
        assertEquals(Integer.valueOf(1), groups.get("10#1"));
        assertEquals(Integer.valueOf(1), groups.get("20#0"));

        TrainSample first = null;
        for (TrainSample sample : samples) {
            if (sample.sampleId == 1) {
                first = sample;
            }
        }
        // BSSID 统一大写，同一 BSSID 只保留最强 RSSI。
        assertEquals(2, first.apCount());
        assertEquals(Integer.valueOf(-40), first.rssi.get("AA:BB:CC:DD:EE:01"));
    }

    @Test
    public void splitterKeepsEveryFloorInTrainingSet() {
        List<TrainSample> samples = DatasetBuilder.build(twoFloorSamples());
        DatasetSplitter.Split split = DatasetSplitter.split(samples);

        assertEquals(12, samples.size());
        assertEquals(9, split.train.size());
        assertEquals(3, split.test.size());
        assertFalse(split.train.isEmpty());
        assertFalse(split.test.isEmpty());

        Set<String> trainGroups = new HashSet<>();
        for (TrainSample sample : split.train) {
            trainGroups.add(sample.groupKey);
        }
        for (TrainSample sample : split.test) {
            assertFalse("测试组不应出现在训练集：" + sample.groupKey,
                    trainGroups.contains(sample.groupKey));
        }
        Set<Integer> trainFloors = new HashSet<>();
        for (TrainSample sample : split.train) {
            trainFloors.add(sample.floor);
        }
        assertTrue(trainFloors.contains(1));
        assertTrue(trainFloors.contains(2));
    }

    @Test
    public void splitterRejectsSingleSession() {
        List<FingerprintSample> raw = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            raw.add(sample(i + 1, 1L, 1, 1000L + i * 5000L, TWO_APS, new int[]{-50, -60}));
        }
        try {
            DatasetSplitter.split(DatasetBuilder.build(raw));
            fail("只有一个采集组时不应允许划分");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("采集组数量不足"));
        }
    }

    @Test
    public void distanceAppliesMissingPenaltyAndMinimumCommonAp() {
        KnnConfig config = new KnnConfig();
        config.minCommonAp = 1;
        config.missingPenalty = 25.0;
        double[] query = {-50, Double.NaN};
        double[] train = {-60, -70};

        KnnClassifier.DistanceResult result = KnnClassifier.distance(query, train, config);
        assertTrue(result.valid);
        assertEquals(1, result.commonAp);
        assertEquals(0, result.queryOnly);
        assertEquals(1, result.trainOnly);
        assertEquals(Math.sqrt((100.0 + 25.0) / 2.0), result.distance, 1e-9);

        config.minCommonAp = 2;
        KnnClassifier.DistanceResult rejected = KnnClassifier.distance(query, train, config);
        assertFalse(rejected.valid);
        assertTrue(rejected.reason.contains("共同 AP 数量不足"));
    }

    @Test
    public void distanceNormalizesByEffectiveFeatureCount() {
        KnnConfig config = new KnnConfig();
        config.minCommonAp = 2;
        config.missingPenalty = 0.0;
        double[] query = {-50, -60, Double.NaN};
        double[] train = {-60, -70, -80};
        KnnClassifier.DistanceResult result = KnnClassifier.distance(query, train, config);
        assertTrue(result.valid);
        assertEquals(2, result.commonAp);
        assertEquals(1, result.trainOnly);
        assertEquals(0.0, config.missingPenalty, 1e-9);
        assertEquals(Math.sqrt(200.0 / 3.0), result.distance, 1e-9);
    }

    @Test
    public void predictionUsesDistanceWeightedVote() {
        KnnModel model = new KnnModel();
        model.features.add("A");
        model.features.add("B");
        model.config.k = 1;
        model.config.minCommonAp = 1;
        model.config.minMatchScore = 0.5;
        model.config.maxDistance = 100.0;
        model.vectors.add(vector(1, -50, -60));
        model.vectors.add(vector(2, -90, -95));

        KnnClassifier.Prediction prediction = KnnClassifier.predict(
                new double[]{-52, -62}, model);
        assertTrue(prediction.recognized);
        assertEquals(1, prediction.floor);
        assertEquals(1.0, prediction.score, 1e-9);
        assertEquals(2, prediction.matchedApCount);
        assertEquals(2.0, prediction.distance, 1e-9);
    }

    @Test
    public void predictionRejectsLowMatchScore() {
        KnnModel model = new KnnModel();
        model.features.add("A");
        model.features.add("B");
        model.config.k = 2;
        model.config.minCommonAp = 1;
        model.config.minMatchScore = 0.6;
        model.config.maxDistance = 100.0;
        model.vectors.add(vector(1, -50, -60));
        model.vectors.add(vector(2, -54, -60));

        KnnClassifier.Prediction prediction = KnnClassifier.predict(
                new double[]{-52, -60}, model);
        assertFalse(prediction.recognized);
        assertEquals(0.5, prediction.score, 1e-9);
        assertTrue(prediction.reason.contains("匹配得分低于阈值"));
    }

    @Test
    public void trainerBuildsModelAndEvaluatesTestSet() {
        KnnModel model = KnnTrainer.train(twoFloorSamples(), new KnnConfig());

        assertEquals(KnnModel.ALGORITHM, model.algorithm);
        assertEquals(2, model.features.size());
        assertEquals(9, model.vectors.size());
        assertEquals(9, model.report.trainSampleCount);
        assertEquals(3, model.report.testSampleCount);
        assertEquals(2, model.report.featureCount);
        assertEquals(2, model.report.classCount);
        assertEquals(1.0, model.report.accuracy, 1e-9);
        assertEquals(0, model.report.unrecognizedCount);
        assertEquals(3, model.report.details.size());
        for (TestDetail detail : model.report.details) {
            assertTrue(detail.recognized);
            assertEquals(1, detail.predictedFloor.intValue());
            assertEquals(detail.actualFloor, detail.predictedFloor.intValue());
        }
        assertEquals(3, model.report.confusion[0][0]);
        assertEquals(0, model.report.perFloorTestCount.get(1).intValue());
        assertTrue(Double.isNaN(model.report.perFloorAccuracy.get(1)));
        assertTrue(model.report.perFloorAccuracy.get(0) == 1.0);
    }

    @Test
    public void trainerRejectsSingleFloor() {
        List<FingerprintSample> raw = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            raw.add(sample(i + 1, 1L, 1, i * 400000L, TWO_APS, new int[]{-50, -60}));
        }
        try {
            KnnTrainer.train(raw, new KnnConfig());
            fail("只有一个楼层时不应允许训练");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("两个楼层"));
        }
    }

    @Test
    public void trainerModelCanRoundTripThroughJson() {
        KnnModel model = KnnTrainer.train(twoFloorSamples(), new KnnConfig());
        model.version = 3;
        String json = ModelCodec.encode(model);
        KnnModel decoded = ModelCodec.decode(json);

        assertEquals(model.version, decoded.version);
        assertEquals(model.algorithm, decoded.algorithm);
        assertEquals(model.trainedAt, decoded.trainedAt);
        assertEquals(model.features, decoded.features);
        assertEquals(model.vectors.size(), decoded.vectors.size());
        assertEquals(model.report.accuracy, decoded.report.accuracy, 1e-9);
        assertEquals(model.report.classes, decoded.report.classes);
        assertEquals(model.report.confusion.length, decoded.report.confusion.length);
        for (int i = 0; i < model.vectors.size(); i++) {
            assertEquals(model.vectors.get(i).values.length,
                    decoded.vectors.get(i).values.length);
            assertEquals(model.vectors.get(i).label, decoded.vectors.get(i).label);
            assertEquals(model.vectors.get(i).groupKey, decoded.vectors.get(i).groupKey);
        }
    }

    private static ModelVector vector(int label, double a, double b) {
        ModelVector vector = new ModelVector();
        vector.label = label;
        vector.values = new double[]{a, b};
        return vector;
    }
}
