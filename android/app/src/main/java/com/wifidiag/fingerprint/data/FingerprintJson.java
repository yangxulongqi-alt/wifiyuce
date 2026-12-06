package com.wifidiag.fingerprint.data;

import com.wifidiag.fingerprint.ScanBatchBuilder;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 指纹数据的 JSON 序列化与校验。纯 Java 逻辑，便于单元测试。
 * 解析阶段完成全部格式校验，只有完全通过的数据才允许写入数据库。
 */
public final class FingerprintJson {

    public static final String FORMAT = "wifidiag-fingerprint";
    public static final int VERSION = 1;

    private FingerprintJson() {
    }

    /** 一个采集点及其全部样本。 */
    public static final class PointSamples {
        public FingerprintPoint point;
        public final List<FingerprintSample> samples = new ArrayList<>();
    }

    public static final class ExportData {
        public long exportedAt;
        public final List<PointSamples> points = new ArrayList<>();
    }

    public static String build(long exportedAt, List<PointSamples> data) {
        try {
            JSONObject root = new JSONObject();
            root.put("format", FORMAT);
            root.put("version", VERSION);
            root.put("exportedAt", exportedAt);

            JSONArray pointsArray = new JSONArray();
            for (PointSamples ps : data) {
                FingerprintPoint p = ps.point;
                JSONObject pointJson = new JSONObject();
                pointJson.put("name", safe(p.name));
                pointJson.put("floorNum", p.floorNum);
                putNullable(pointJson, "x", p.x);
                putNullable(pointJson, "y", p.y);
                putNullable(pointJson, "z", p.z);
                pointJson.put("description", safe(p.description));
                pointJson.put("createdAt", p.createdAt);
                pointJson.put("updatedAt", p.updatedAt);

                JSONArray samplesArray = new JSONArray();
                for (FingerprintSample sample : ps.samples) {
                    JSONObject sampleJson = new JSONObject();
                    sampleJson.put("scanTimestamp", sample.scanTimestamp);
                    sampleJson.put("collectedAt", sample.collectedAt);
                    sampleJson.put("deviceId", safe(sample.deviceId));

                    JSONArray apsArray = new JSONArray();
                    for (SampleAp ap : sample.aps) {
                        JSONObject apJson = new JSONObject();
                        apJson.put("bssid", safe(ap.bssid));
                        apJson.put("ssid", safe(ap.ssid));
                        apJson.put("rssi", ap.rssi);
                        apJson.put("frequency", ap.frequency);
                        apJson.put("apTimestamp", ap.apTimestamp);
                        apsArray.put(apJson);
                    }
                    sampleJson.put("apCount", apsArray.length());
                    sampleJson.put("aps", apsArray);
                    samplesArray.put(sampleJson);
                }
                pointJson.put("samples", samplesArray);
                pointsArray.put(pointJson);
            }
            root.put("points", pointsArray);
            return root.toString(2);
        } catch (JSONException e) {
            throw new IllegalStateException("生成指纹 JSON 失败", e);
        }
    }

    public static ExportData parse(String text) {
        if (text == null || text.trim().isEmpty()) {
            throw new IllegalArgumentException("文件内容为空");
        }
        final JSONObject root;
        try {
            root = new JSONObject(text);
        } catch (JSONException e) {
            throw new IllegalArgumentException("文件不是有效的 JSON：" + e.getMessage());
        }

        String format = root.optString("format", "");
        if (!FORMAT.equals(format)) {
            throw new IllegalArgumentException("文件格式不匹配：缺少 " + FORMAT + " 标识");
        }
        int version = root.optInt("version", 0);
        if (version <= 0 || version > VERSION) {
            throw new IllegalArgumentException("不支持的数据版本：" + version);
        }

        JSONArray pointsArray = root.optJSONArray("points");
        if (pointsArray == null) {
            throw new IllegalArgumentException("文件缺少 points 数组");
        }

        ExportData data = new ExportData();
        data.exportedAt = root.optLong("exportedAt", 0L);

        for (int i = 0; i < pointsArray.length(); i++) {
            JSONObject pointJson = pointsArray.optJSONObject(i);
            if (pointJson == null) {
                throw new IllegalArgumentException("第 " + (i + 1) + " 个采集点格式错误");
            }
            data.points.add(parsePoint(pointJson, i + 1));
        }
        return data;
    }

    private static PointSamples parsePoint(JSONObject o, int index) {
        String ctx = "第 " + index + " 个采集点";
        FingerprintPoint point = new FingerprintPoint();
        point.name = o.optString("name", "").trim();
        if (point.name.isEmpty()) {
            throw new IllegalArgumentException(ctx + "缺少名称");
        }
        if (!o.has("floorNum") || o.isNull("floorNum")) {
            throw new IllegalArgumentException("采集点“" + point.name + "”缺少楼层编号");
        }
        point.floorNum = o.optInt("floorNum", 0);
        point.x = readNullableDouble(o, "x", ctx);
        point.y = readNullableDouble(o, "y", ctx);
        point.z = readNullableDouble(o, "z", ctx);
        point.description = o.optString("description", "");
        point.createdAt = o.optLong("createdAt", 0L);
        point.updatedAt = o.optLong("updatedAt", 0L);

        PointSamples result = new PointSamples();
        result.point = point;

        JSONArray samplesArray = o.optJSONArray("samples");
        if (samplesArray == null) {
            return result;
        }
        for (int i = 0; i < samplesArray.length(); i++) {
            JSONObject sampleJson = samplesArray.optJSONObject(i);
            if (sampleJson == null) {
                throw new IllegalArgumentException("采集点“" + point.name + "”的第 " + (i + 1)
                        + " 个样本格式错误");
            }
            result.samples.add(parseSample(sampleJson, point.name, i + 1));
        }
        return result;
    }

    private static FingerprintSample parseSample(JSONObject o, String pointName, int index) {
        String ctx = "采集点“" + pointName + "”的第 " + index + " 个样本";
        FingerprintSample sample = new FingerprintSample();
        sample.scanTimestamp = o.optLong("scanTimestamp", 0L);
        if (sample.scanTimestamp <= 0) {
            throw new IllegalArgumentException(ctx + "缺少有效的扫描时间戳");
        }
        sample.collectedAt = o.optLong("collectedAt", 0L);
        if (sample.collectedAt <= 0) {
            throw new IllegalArgumentException(ctx + "缺少采集时间");
        }
        sample.deviceId = o.optString("deviceId", "");

        JSONArray apsArray = o.optJSONArray("aps");
        if (apsArray == null || apsArray.length() == 0) {
            throw new IllegalArgumentException(ctx + "没有 AP 数据");
        }

        Map<String, SampleAp> byBssid = new LinkedHashMap<>();
        for (int i = 0; i < apsArray.length(); i++) {
            JSONObject apJson = apsArray.optJSONObject(i);
            if (apJson == null) {
                throw new IllegalArgumentException(ctx + "的第 " + (i + 1) + " 个 AP 格式错误");
            }
            SampleAp ap = parseAp(apJson, ctx);
            SampleAp existing = byBssid.get(ap.bssid);
            if (existing == null || ap.rssi > existing.rssi) {
                byBssid.put(ap.bssid, ap);
            }
        }
        if (byBssid.isEmpty()) {
            throw new IllegalArgumentException(ctx + "没有有效 AP");
        }
        sample.aps = new ArrayList<>(byBssid.values());
        sample.apCount = sample.aps.size();
        return sample;
    }

    private static SampleAp parseAp(JSONObject o, String ctx) {
        SampleAp ap = new SampleAp();
        ap.bssid = o.optString("bssid", "").trim().toUpperCase(Locale.US);
        if (!ScanBatchBuilder.isValidBssid(ap.bssid)) {
            throw new IllegalArgumentException(ctx + "包含非法 BSSID：" + ap.bssid);
        }
        ap.rssi = o.optInt("rssi", 0);
        if (ap.rssi >= 0 || ap.rssi < -126) {
            throw new IllegalArgumentException(ctx + "的 AP " + ap.bssid
                    + " 信号值非法：" + ap.rssi);
        }
        ap.ssid = o.optString("ssid", "");
        ap.frequency = o.optInt("frequency", 0);
        if (ap.frequency < 0) {
            throw new IllegalArgumentException(ctx + "的 AP " + ap.bssid + " 频率非法");
        }
        ap.apTimestamp = o.optLong("apTimestamp", 0L);
        if (ap.apTimestamp < 0) {
            throw new IllegalArgumentException(ctx + "的 AP " + ap.bssid + " 时间戳非法");
        }
        return ap;
    }

    private static Double readNullableDouble(JSONObject o, String key, String ctx) {
        if (!o.has(key) || o.isNull(key)) {
            return null;
        }
        double value = o.optDouble(key, Double.NaN);
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new IllegalArgumentException(ctx + "的坐标 " + key + " 非法");
        }
        return value;
    }

    private static void putNullable(JSONObject o, String key, Double value) throws JSONException {
        if (value == null) {
            o.put(key, JSONObject.NULL);
        } else {
            o.put(key, value);
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
