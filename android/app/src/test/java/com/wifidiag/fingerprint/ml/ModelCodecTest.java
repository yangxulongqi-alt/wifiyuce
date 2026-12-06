package com.wifidiag.fingerprint.ml;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.wifidiag.fingerprint.data.FingerprintSample;
import com.wifidiag.fingerprint.data.SampleAp;

import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class ModelCodecTest {

    private static final String AP_A = "AA:BB:CC:DD:EE:01";
    private static final String AP_B = "AA:BB:CC:DD:EE:02";

    private static FingerprintSample sample(long id, long pointId, int floor,
                                           long collectedAt, int a, int b) {
        FingerprintSample sample = new FingerprintSample();
        sample.id = id;
        sample.pointId = pointId;
        sample.floorNum = floor;
        sample.collectedAt = collectedAt;
        sample.scanTimestamp = collectedAt * 10 + id;
        sample.aps.add(ap(AP_A, a));
        sample.aps.add(ap(AP_B, b));
        sample.apCount = 2;
        return sample;
    }

    private static SampleAp ap(String bssid, int rssi) {
        SampleAp ap = new SampleAp();
        ap.bssid = bssid;
        ap.rssi = rssi;
        return ap;
    }

    private static KnnModel validModel() {
        List<FingerprintSample> samples = new ArrayList<>();
        long id = 1;
        int[][] firstFloor = {{-40, -50}, {-41, -51}};
        int[][] secondFloor = {{-80, -90}, {-81, -91}};
        long[] times = {0L, 6000L, 700000L, 706000L};
        for (int i = 0; i < times.length; i++) {
            samples.add(sample(id++, 1L, 1, times[i],
                    firstFloor[i % 2][0], firstFloor[i % 2][1]));
            samples.add(sample(id++, 2L, 2, times[i],
                    secondFloor[i % 2][0], secondFloor[i % 2][1]));
        }
        KnnModel model = KnnTrainer.train(samples, new KnnConfig());
        model.version = 2;
        return model;
    }

    @Test
    public void configRoundTripPreservesAllParameters() {
        KnnConfig config = new KnnConfig();
        config.k = 9;
        config.missingPenalty = 12.5;
        config.minCommonAp = 3;
        config.maxDistance = 18.75;
        config.minMatchScore = 0.66;
        config.featureFilterEnabled = true;
        config.minFeatureAppearance = 4;
        config.weightMode = KnnConfig.WEIGHT_UNIFORM;

        KnnConfig decoded = ModelCodec.decodeConfig(ModelCodec.encodeConfig(config));
        assertEquals(9, decoded.k);
        assertEquals(12.5, decoded.missingPenalty, 1e-9);
        assertEquals(3, decoded.minCommonAp);
        assertEquals(18.75, decoded.maxDistance, 1e-9);
        assertEquals(0.66, decoded.minMatchScore, 1e-9);
        assertTrue(decoded.featureFilterEnabled);
        assertEquals(4, decoded.minFeatureAppearance);
        assertEquals(KnnConfig.WEIGHT_UNIFORM, decoded.weightMode);
    }

    @Test
    public void encodedModelCanBeDecoded() {
        KnnModel model = validModel();
        String json = ModelCodec.encode(model);
        KnnModel decoded = ModelCodec.decode(json);

        assertEquals(2, decoded.version);
        assertEquals(KnnModel.ALGORITHM, decoded.algorithm);
        assertEquals(model.features, decoded.features);
        assertEquals(model.vectors.size(), decoded.vectors.size());
        assertEquals(model.report.trainSampleCount, decoded.report.trainSampleCount);
        assertEquals(model.report.testSampleCount, decoded.report.testSampleCount);
        assertEquals(model.report.classes, decoded.report.classes);
        assertEquals(model.report.details.size(), decoded.report.details.size());
    }

    @Test
    public void rejectsEmptyContent() {
        assertDecodeFails("", "为空");
    }

    @Test
    public void rejectsWrongFormat() throws Exception {
        JSONObject root = new JSONObject(ModelCodec.encode(validModel()));
        root.put("format", "other-format");
        assertDecodeFails(root.toString(), "模型格式不匹配");
    }

    @Test
    public void rejectsInvalidVersion() throws Exception {
        JSONObject root = new JSONObject(ModelCodec.encode(validModel()));
        root.put("modelVersion", 0);
        assertDecodeFails(root.toString(), "模型版本无效");
    }

    @Test
    public void rejectsVectorDimensionMismatch() throws Exception {
        JSONObject root = new JSONObject(ModelCodec.encode(validModel()));
        root.getJSONArray("features").put("AA:BB:CC:DD:EE:03");
        assertDecodeFails(root.toString(), "维度与特征数量不一致");
    }

    @Test
    public void rejectsDuplicateFeatures() throws Exception {
        JSONObject root = new JSONObject(ModelCodec.encode(validModel()));
        root.getJSONArray("features").put(AP_A);
        assertDecodeFails(root.toString(), "AP 特征重复");
    }

    @Test
    public void rejectsLabelCountMismatch() throws Exception {
        JSONObject root = new JSONObject(ModelCodec.encode(validModel()));
        root.getJSONArray("labels").remove(0);
        assertDecodeFails(root.toString(), "标签数量与训练向量数量不一致");
    }

    @Test
    public void rejectsReportFeatureMismatch() throws Exception {
        JSONObject root = new JSONObject(ModelCodec.encode(validModel()));
        root.getJSONObject("report").put("featureCount", 5);
        assertDecodeFails(root.toString(), "特征数量与模型不一致");
    }

    @Test
    public void rejectsMissingReport() throws Exception {
        JSONObject root = new JSONObject(ModelCodec.encode(validModel()));
        root.remove("report");
        assertDecodeFails(root.toString(), "缺少评估报告");
    }

    private static void assertDecodeFails(String json, String expectedMessagePart) {
        try {
            ModelCodec.decode(json);
            fail("损坏的模型不应通过校验：" + expectedMessagePart);
        } catch (IllegalArgumentException e) {
            assertTrue("异常信息应包含：" + expectedMessagePart + "，实际：" + e.getMessage(),
                    e.getMessage() != null && e.getMessage().contains(expectedMessagePart));
        }
    }

    @Test
    public void decodedModelKeepsMissingApAsNaN() throws Exception {
        KnnModel model = validModel();
        // 人为制造一个缺失 AP 的向量，验证 JSON null 能还原为 NaN。
        model.vectors.get(0).values[1] = Double.NaN;
        KnnModel decoded = ModelCodec.decode(ModelCodec.encode(model));
        assertTrue(Double.isNaN(decoded.vectors.get(0).values[1]));
        assertFalse(Double.isNaN(decoded.vectors.get(0).values[0]));
    }
}
