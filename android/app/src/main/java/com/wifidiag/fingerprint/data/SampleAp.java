package com.wifidiag.fingerprint.data;

/** 一个指纹样本中的单个 AP 明细。 */
public class SampleAp {
    public long id;
    public long sampleId;
    public String bssid = "";
    public String ssid = "";
    public int rssi;
    public int frequency;
    public long apTimestamp;
}
