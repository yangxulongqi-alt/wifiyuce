package com.wifidiag.fingerprint.ml;

import java.util.LinkedHashMap;
import java.util.Map;

/** 训练/测试样本：一条扫描批次，标签为楼层。 */
public class TrainSample {
    public long sampleId;
    public long pointId;
    public int floor;
    public long collectedAt;
    /** 采集组标识，同一连续采集任务内的帧共享。 */
    public String groupKey = "";
    public final Map<String, Integer> rssi = new LinkedHashMap<>();

    public int apCount() {
        return rssi.size();
    }
}
