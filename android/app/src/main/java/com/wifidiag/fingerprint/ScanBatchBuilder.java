package com.wifidiag.fingerprint;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** 扫描结果清洗与批次判定，不依赖 Android API。 */
public final class ScanBatchBuilder {

    private static final Pattern BSSID_PATTERN =
            Pattern.compile("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$");
    private static final String INVALID_BSSID = "02:00:00:00:00:00";

    private ScanBatchBuilder() {
    }

    /** 过滤非法 BSSID / 无效 RSSI，同一 BSSID 只保留信号更强的一条。 */
    public static List<WifiAp> sanitize(List<WifiAp> raw) {
        Map<String, WifiAp> byBssid = new LinkedHashMap<>();
        if (raw == null) {
            return new ArrayList<>();
        }
        for (WifiAp ap : raw) {
            if (ap == null || !isValidBssid(ap.bssid)) {
                continue;
            }
            if (ap.rssi >= 0 || ap.rssi < -126) {
                continue;
            }
            String key = ap.bssid.trim().toLowerCase(Locale.US);
            WifiAp existing = byBssid.get(key);
            if (existing == null || ap.rssi > existing.rssi) {
                byBssid.put(key, ap);
            }
        }
        return new ArrayList<>(byBssid.values());
    }

    public static boolean isValidBssid(String bssid) {
        if (bssid == null) {
            return false;
        }
        String value = bssid.trim();
        return BSSID_PATTERN.matcher(value).matches()
                && !INVALID_BSSID.equalsIgnoreCase(value);
    }

    /** 批次标识取本批 AP 中最大的扫描时间戳（微秒）；无有效时间戳返回 0。 */
    public static long batchKey(List<WifiAp> aps) {
        long max = 0;
        for (WifiAp ap : aps) {
            if (ap.timestamp > max) {
                max = ap.timestamp;
            }
        }
        return max;
    }

    /** 只有时间戳大于 0 且与上一批不同，才视为新的扫描帧。 */
    public static boolean isNewBatch(long key, long lastKey) {
        return key > 0 && key != lastKey;
    }
}
