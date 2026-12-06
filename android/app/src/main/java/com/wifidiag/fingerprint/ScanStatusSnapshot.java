package com.wifidiag.fingerprint;

/** 扫描引擎状态的不可变快照。 */
public final class ScanStatusSnapshot {
    public final ScanState state;
    public final String message;
    public final int requestCount;
    public final int apCount;
    public final long lastScanAtMillis;
    public final long lastDurationMillis;
    public final long lastIntervalMillis;
    public final boolean resultsUpdated;

    ScanStatusSnapshot(ScanState state, String message, int requestCount, int apCount,
                       long lastScanAtMillis, long lastDurationMillis,
                       long lastIntervalMillis, boolean resultsUpdated) {
        this.state = state;
        this.message = message;
        this.requestCount = requestCount;
        this.apCount = apCount;
        this.lastScanAtMillis = lastScanAtMillis;
        this.lastDurationMillis = lastDurationMillis;
        this.lastIntervalMillis = lastIntervalMillis;
        this.resultsUpdated = resultsUpdated;
    }

    /** 一个扫描批次：以 Android 扫描时间戳为唯一标识。 */
    public static final class Batch {
        public final long key;
        public final long receivedAtMillis;
        public final java.util.List<WifiAp> aps;

        Batch(long key, long receivedAtMillis, java.util.List<WifiAp> aps) {
            this.key = key;
            this.receivedAtMillis = receivedAtMillis;
            this.aps = aps;
        }
    }
}
