package com.wifidiag.fingerprint;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class ScanLogicTest {

    private static WifiAp ap(String bssid, int rssi, long timestamp) {
        WifiAp ap = new WifiAp();
        ap.bssid = bssid;
        ap.ssid = "test";
        ap.rssi = rssi;
        ap.timestamp = timestamp;
        return ap;
    }

    @Test
    public void wifiDisabledTakesPrecedenceOverPermission() {
        PrerequisiteEvaluator.Result result =
                PrerequisiteEvaluator.evaluate(true, false, false, false);
        assertEquals(ScanState.WIFI_DISABLED, result.state);
    }

    @Test
    public void missingPermissionIsReportedBeforeLocationService() {
        PrerequisiteEvaluator.Result result =
                PrerequisiteEvaluator.evaluate(true, true, false, false);
        assertEquals(ScanState.PERMISSION_DENIED, result.state);
    }

    @Test
    public void locationServiceIsRequiredForReady() {
        PrerequisiteEvaluator.Result result =
                PrerequisiteEvaluator.evaluate(true, true, true, false);
        assertEquals(ScanState.LOCATION_DISABLED, result.state);
    }

    @Test
    public void readyNeedsAllPrerequisites() {
        PrerequisiteEvaluator.Result result =
                PrerequisiteEvaluator.evaluate(true, true, true, true);
        assertEquals(ScanState.READY, result.state);
    }

    @Test
    public void sanitizeFiltersInvalidBssidAndRssi() {
        List<WifiAp> raw = new ArrayList<>();
        raw.add(ap("aa:bb:cc:dd:ee:01", -50, 100));
        raw.add(ap("not-a-mac", -50, 100));
        raw.add(ap("02:00:00:00:00:00", -50, 100));
        raw.add(ap("aa:bb:cc:dd:ee:02", 10, 100));
        raw.add(ap("aa:bb:cc:dd:ee:03", -200, 100));

        List<WifiAp> clean = ScanBatchBuilder.sanitize(raw);

        assertEquals(1, clean.size());
        assertEquals("aa:bb:cc:dd:ee:01", clean.get(0).bssid);
    }

    @Test
    public void sanitizeKeepsStrongestSightingPerBssid() {
        List<WifiAp> raw = new ArrayList<>();
        raw.add(ap("AA:BB:CC:DD:EE:01", -70, 100));
        raw.add(ap("aa:bb:cc:dd:ee:01", -40, 100));

        List<WifiAp> clean = ScanBatchBuilder.sanitize(raw);

        assertEquals(1, clean.size());
        assertEquals(-40, clean.get(0).rssi);
    }

    @Test
    public void batchKeyUsesMaxScanTimestamp() {
        List<WifiAp> aps = new ArrayList<>();
        aps.add(ap("aa:bb:cc:dd:ee:01", -50, 100));
        aps.add(ap("aa:bb:cc:dd:ee:02", -60, 900));

        assertEquals(900, ScanBatchBuilder.batchKey(aps));
    }

    @Test
    public void duplicateBatchTimestampIsRejected() {
        assertFalse(ScanBatchBuilder.isNewBatch(500, 500));
        assertTrue(ScanBatchBuilder.isNewBatch(501, 500));
        assertFalse(ScanBatchBuilder.isNewBatch(0, 500));
    }

    @Test
    public void channelBandAndSecurityAreDerived() {
        assertEquals(6, ScanMath.channelFor(2437));
        assertEquals("2.4 GHz", ScanMath.bandFor(2437));
        assertEquals(36, ScanMath.channelFor(5180));
        assertEquals("5 GHz", ScanMath.bandFor(5180));
        assertEquals("WPA2", ScanMath.securityFor("[WPA2-PSK-CCMP][ESS]"));
        assertEquals("WPA2/WPA3", ScanMath.securityFor("[RSN-SAE-CCMP][ESS]"));
        assertEquals("Open", ScanMath.securityFor("[ESS]"));
        assertEquals(80, ScanMath.channelWidthMhz(2));
        assertEquals(160, ScanMath.channelWidthMhz(3));
        assertEquals(0, ScanMath.channelWidthMhz(9));
    }
}
