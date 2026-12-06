package com.wifidiag.fingerprint.ml;

import java.util.ArrayList;
import java.util.List;

/** 模型评估报告。混淆矩阵最后一列为“未识别”。 */
public class TrainReport {
    public int trainSampleCount;
    public int testSampleCount;
    public int featureCount;
    public int classCount;
    public int unrecognizedCount;
    public double accuracy;
    public double averageMatchDistance;

    public final List<Integer> classes = new ArrayList<>();
    public final List<Integer> perFloorTestCount = new ArrayList<>();
    /** 与 classes 对齐；没有测试样本时为 NaN。 */
    public final List<Double> perFloorAccuracy = new ArrayList<>();
    public int[][] confusion = new int[0][0];
    public final List<TestDetail> details = new ArrayList<>();
    public final List<String> warnings = new ArrayList<>();
}
