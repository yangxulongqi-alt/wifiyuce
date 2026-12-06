package com.wifidiag.fingerprint.data;

import java.util.ArrayList;
import java.util.List;

/** 一个有效扫描批次对应的指纹样本。 */
public class FingerprintSample {
    public long id;
    public long pointId;
    public int floorNum;
    public long scanTimestamp;
    public long collectedAt;
    public String deviceId = "";
    public int apCount;
    public List<SampleAp> aps = new ArrayList<>();
}
