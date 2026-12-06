package com.wifidiag.fingerprint.data;

/** 一条定位记录，对应 inference_record 表。 */
public class InferenceRecord {

    public long id;
    public Integer floor;
    public Double predictedX;
    public Double predictedY;
    /** 相对基准面的高度估算，单位米。 */
    public Double estimatedHeight;
    public double matchScore;
    public int matchedApCount;
    public long scanTimestamp;
    public long inferredAt;
    public String status = "";
}
