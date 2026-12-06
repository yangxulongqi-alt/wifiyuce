package com.wifidiag.fingerprint.ml;

/** 单条测试样本的预测明细。 */
public class TestDetail {
    public long sampleId;
    public long pointId;
    public String groupKey = "";
    public int actualFloor;
    public Integer predictedFloor;
    public boolean recognized;
    public double score;
    public double distance;
    public int matchedApCount;
    public String reason = "";
}
