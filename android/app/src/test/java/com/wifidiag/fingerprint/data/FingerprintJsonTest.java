package com.wifidiag.fingerprint.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class FingerprintJsonTest {

    private static SampleAp ap(String bssid, int rssi) {
        SampleAp ap = new SampleAp();
        ap.bssid = bssid;
        ap.ssid = "ssid";
        ap.rssi = rssi;
        ap.frequency = 2437;
        ap.apTimestamp = 123L;
        return ap;
    }

    private static FingerprintJson.PointSamples buildPoint() {
        FingerprintPoint point = new FingerprintPoint();
        point.name = "走廊东侧";
        point.floorNum = -1;
        point.description = "电梯口";
        point.createdAt = 1000L;
        point.updatedAt = 2000L;

        FingerprintSample sample = new FingerprintSample();
        sample.scanTimestamp = 123456L;
        sample.collectedAt = 654321L;
        sample.deviceId = "dev-1";
        sample.aps.add(ap("AA:BB:CC:DD:EE:01", -50));
        sample.aps.add(ap("AA:BB:CC:DD:EE:02", -70));
        sample.apCount = 2;

        FingerprintJson.PointSamples ps = new FingerprintJson.PointSamples();
        ps.point = point;
        ps.samples.add(sample);
        return ps;
    }

    @Test
    public void buildAndParseRoundTrip() {
        List<FingerprintJson.PointSamples> data = new ArrayList<>();
        data.add(buildPoint());

        String json = FingerprintJson.build(999999L, data);
        FingerprintJson.ExportData parsed = FingerprintJson.parse(json);

        assertEquals(999999L, parsed.exportedAt);
        assertEquals(1, parsed.points.size());
        FingerprintPoint point = parsed.points.get(0).point;
        assertEquals("走廊东侧", point.name);
        assertEquals(-1, point.floorNum);
        assertEquals("电梯口", point.description);
        assertNull(point.x);
        assertEquals(1, parsed.points.get(0).samples.size());
        FingerprintSample sample = parsed.points.get(0).samples.get(0);
        assertEquals(123456L, sample.scanTimestamp);
        assertEquals(654321L, sample.collectedAt);
        assertEquals("dev-1", sample.deviceId);
        assertEquals(2, sample.aps.size());
        assertEquals(2, sample.apCount);
    }

    @Test
    public void parseDeduplicatesApsKeepingStrongest() {
        String json = "{\"format\":\"wifidiag-fingerprint\",\"version\":1,\"points\":[{"
                + "\"name\":\"P1\",\"floorNum\":2,\"samples\":[{"
                + "\"scanTimestamp\":123,\"collectedAt\":456,\"aps\":["
                + "{\"bssid\":\"AA:BB:CC:DD:EE:01\",\"ssid\":\"s\",\"rssi\":-70,\"frequency\":2437},"
                + "{\"bssid\":\"aa:bb:cc:dd:ee:01\",\"ssid\":\"s\",\"rssi\":-40,\"frequency\":2437}"
                + "]}]}]}";

        FingerprintJson.ExportData parsed = FingerprintJson.parse(json);

        FingerprintSample sample = parsed.points.get(0).samples.get(0);
        assertEquals(1, sample.aps.size());
        assertEquals(-40, sample.aps.get(0).rssi);
        assertEquals("AA:BB:CC:DD:EE:01", sample.aps.get(0).bssid);
    }

    @Test
    public void parseRejectsWrongFormat() {
        assertThrows("文件格式不匹配", "{\"version\":1,\"points\":[]}");
    }

    @Test
    public void parseRejectsMissingName() {
        assertThrows("缺少名称",
                "{\"format\":\"wifidiag-fingerprint\",\"version\":1,\"points\":["
                        + "{\"floorNum\":1,\"samples\":[]}]}");
    }

    @Test
    public void parseRejectsInvalidBssid() {
        assertThrows("非法 BSSID", jsonWithAp("not-a-mac", -50));
    }

    @Test
    public void parseRejectsPositiveRssi() {
        assertThrows("信号值非法", jsonWithAp("AA:BB:CC:DD:EE:01", 10));
    }

    @Test
    public void parseRejectsSampleWithoutAps() {
        String json = "{\"format\":\"wifidiag-fingerprint\",\"version\":1,\"points\":["
                + "{\"name\":\"P1\",\"floorNum\":1,\"samples\":["
                + "{\"scanTimestamp\":123,\"collectedAt\":456,\"aps\":[]}]}]}";
        assertThrows("没有 AP 数据", json);
    }

    private static String jsonWithAp(String bssid, int rssi) {
        return "{\"format\":\"wifidiag-fingerprint\",\"version\":1,\"points\":[{"
                + "\"name\":\"P1\",\"floorNum\":1,\"samples\":[{"
                + "\"scanTimestamp\":123,\"collectedAt\":456,\"aps\":[{"
                + "\"bssid\":\"" + bssid + "\",\"ssid\":\"s\",\"rssi\":" + rssi
                + ",\"frequency\":2437}]}]}]}";
    }

    private static void assertThrows(String expectedFragment, String json) {
        try {
            FingerprintJson.parse(json);
            fail("应当抛出校验异常");
        } catch (IllegalArgumentException e) {
            assertTrue("异常信息应包含：" + expectedFragment + "，实际：" + e.getMessage(),
                    e.getMessage().contains(expectedFragment));
        }
    }

    @Test
    public void exportContainsFormatAndVersion() {
        List<FingerprintJson.PointSamples> data = new ArrayList<>();
        data.add(buildPoint());
        String json = FingerprintJson.build(1L, data);
        assertTrue(json.contains(FingerprintJson.FORMAT));
        assertTrue(json.contains("\"version\""));
        assertFalse(json.isEmpty());
    }
}
