package com.wifidiag.fingerprint.ml;

/** 模型中的一条训练向量。values 与特征列表等长，NaN 表示该 AP 缺失。 */
public class ModelVector {
    public int label;
    public long pointId;
    public String groupKey = "";
    public double[] values;
}
