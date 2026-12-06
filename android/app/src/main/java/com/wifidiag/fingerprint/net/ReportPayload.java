package com.wifidiag.fingerprint.net;

import com.wifidiag.fingerprint.ml.InferenceEngine;

import org.json.JSONException;
import org.json.JSONObject;

/** 把一次定位结果转换为上报 JSON，字段与机器人主控约定保持一致。 */
public final class ReportPayload {

    private ReportPayload() {
    }

    public static JSONObject build(InferenceEngine.Result result, String deviceId)
            throws JSONException {
        JSONObject o = new JSONObject();
        o.put("device_id", deviceId == null ? "" : deviceId.trim());

        if (result != null && result.floor != null) {
            o.put("floor", result.floor.intValue());
            o.put("relative_height", round(result.relativeHeight, 2));
        } else {
            o.put("floor", JSONObject.NULL);
            o.put("relative_height", JSONObject.NULL);
        }

        double score = result == null ? 0.0 : result.score;
        o.put("match_score", round(score * 100.0, 1));
        o.put("matched_ap_count", result == null ? 0 : result.matchedApCount);
        o.put("status", result == null || result.status == null
                ? InferenceEngine.Status.SCAN_FAILED.key : result.status.key);

        long inferredAt = result == null ? 0L : result.inferredAtMillis;
        if (inferredAt <= 0) {
            inferredAt = System.currentTimeMillis();
        }
        o.put("timestamp", inferredAt / 1000L);
        return o;
    }

    public static String json(InferenceEngine.Result result, String deviceId)
            throws JSONException {
        return build(result, deviceId).toString();
    }

    private static double round(double value, int digits) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0.0;
        }
        double factor = Math.pow(10, digits);
        return Math.round(value * factor) / factor;
    }
}
