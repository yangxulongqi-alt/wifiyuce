package com.wifidiag.fingerprint.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

public class ReportConfigTest {

    @Test
    public void jsonRoundTripKeepsAllFields() throws Exception {
        ReportConfig config = new ReportConfig();
        config.deviceId = "robot_007";
        config.udpEnabled = true;
        config.udpHost = "10.0.0.8";
        config.udpPort = 8888;
        config.udpIntervalSeconds = 3;
        config.httpEnabled = true;
        config.httpUrl = "http://10.0.0.9:8080/api/location";
        config.httpTimeoutMs = 2500;
        config.httpIntervalSeconds = 7;
        config.httpRetryCount = 4;

        ReportConfig restored = ReportConfig.fromJson(
                new JSONObject(config.toJson().toString()));

        assertEquals("robot_007", restored.deviceId);
        assertTrue(restored.udpEnabled);
        assertEquals("10.0.0.8", restored.udpHost);
        assertEquals(8888, restored.udpPort);
        assertEquals(3, restored.udpIntervalSeconds);
        assertTrue(restored.httpEnabled);
        assertEquals("http://10.0.0.9:8080/api/location", restored.httpUrl);
        assertEquals(2500, restored.httpTimeoutMs);
        assertEquals(7, restored.httpIntervalSeconds);
        assertEquals(4, restored.httpRetryCount);
    }

    @Test
    public void disabledSectionsAllowEmptyValues() {
        ReportConfig config = new ReportConfig();
        config.deviceId = "robot_001";
        config.udpEnabled = false;
        config.udpHost = "";
        config.httpEnabled = false;
        config.httpUrl = "";
        config.validate();
    }

    @Test
    public void enabledUdpRejectsInvalidPort() {
        ReportConfig config = new ReportConfig();
        config.udpEnabled = true;
        config.udpPort = 70000;
        assertThrows(IllegalArgumentException.class, config::validate);
    }

    @Test
    public void enabledHttpRejectsInvalidUrl() {
        ReportConfig config = new ReportConfig();
        config.httpEnabled = true;
        config.httpUrl = "192.168.1.10:8080";
        assertThrows(IllegalArgumentException.class, config::validate);
    }

    @Test
    public void enabledHttpRejectsNegativeRetry() {
        ReportConfig config = new ReportConfig();
        config.httpEnabled = true;
        config.httpRetryCount = -1;
        assertThrows(IllegalArgumentException.class, config::validate);
    }

    @Test
    public void copyIsIndependent() {
        ReportConfig config = new ReportConfig();
        config.udpEnabled = true;
        ReportConfig copy = config.copy();
        copy.udpEnabled = false;
        copy.udpHost = "1.2.3.4";
        assertTrue(config.udpEnabled);
        assertFalse(copy.udpEnabled);
        assertEquals("192.168.1.100", config.udpHost);
    }
}
