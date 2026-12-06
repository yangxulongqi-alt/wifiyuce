package com.wifidiag.fingerprint.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.wifidiag.fingerprint.ml.InferenceEngine;

import org.json.JSONObject;
import org.junit.Test;

public class ReportPayloadTest {

    @Test
    public void successPayloadMatchesAgreedFields() throws Exception {
        InferenceEngine.Result result = new InferenceEngine.Result();
        result.status = InferenceEngine.Status.SUCCESS;
        result.floor = 23;
        result.relativeHeight = 66.0;
        result.score = 0.856;
        result.matchedApCount = 10;
        result.inferredAtMillis = 1796480550123L;

        JSONObject o = ReportPayload.build(result, "robot_001");

        assertEquals("robot_001", o.getString("device_id"));
        assertEquals(23, o.getInt("floor"));
        assertEquals(66.0, o.getDouble("relative_height"), 0.001);
        assertEquals(85.6, o.getDouble("match_score"), 0.001);
        assertEquals(10, o.getInt("matched_ap_count"));
        assertEquals("success", o.getString("status"));
        assertEquals(1796480550L, o.getLong("timestamp"));
    }

    @Test
    public void untrustedResultKeepsCandidateFloorAndStatus() throws Exception {
        InferenceEngine.Result result = new InferenceEngine.Result();
        result.status = InferenceEngine.Status.UNTRUSTED;
        result.floor = 19;
        result.relativeHeight = 54.0;
        result.score = 0.423;
        result.matchedApCount = 4;

        JSONObject o = ReportPayload.build(result, "robot_001");

        assertEquals(19, o.getInt("floor"));
        assertEquals(54.0, o.getDouble("relative_height"), 0.001);
        assertEquals(42.3, o.getDouble("match_score"), 0.001);
        assertEquals("untrusted", o.getString("status"));
    }

    @Test
    public void noCandidateSendsNullFloorAndHeight() throws Exception {
        InferenceEngine.Result result = new InferenceEngine.Result();
        result.status = InferenceEngine.Status.INSUFFICIENT_AP;
        result.floor = null;
        result.score = 0.0;
        result.matchedApCount = 0;

        JSONObject o = ReportPayload.build(result, "robot_001");

        assertTrue(o.isNull("floor"));
        assertTrue(o.isNull("relative_height"));
        assertEquals("insufficient_ap", o.getString("status"));
    }

    @Test
    public void nullResultFallsBackToScanFailed() throws Exception {
        JSONObject o = ReportPayload.build(null, "robot_001");
        assertTrue(o.isNull("floor"));
        assertEquals(0, o.getInt("matched_ap_count"));
        assertEquals("scan_failed", o.getString("status"));
        assertTrue(o.getLong("timestamp") > 0);
    }
}
