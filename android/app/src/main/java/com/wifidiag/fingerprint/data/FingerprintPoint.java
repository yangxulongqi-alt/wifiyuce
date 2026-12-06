package com.wifidiag.fingerprint.data;

/** 指纹采集点。坐标字段为后续二维定位预留，第一版允许为空。 */
public class FingerprintPoint {
    public long id;
    public String name = "";
    public int floorNum;
    public Double x;
    public Double y;
    public Double z;
    public String description = "";
    public long createdAt;
    public long updatedAt;

    /** 列表展示用，非数据库字段。 */
    public int sampleCount;
    public long lastCollectedAt;

    public String floorLabel() {
        return "F" + floorNum;
    }
}
