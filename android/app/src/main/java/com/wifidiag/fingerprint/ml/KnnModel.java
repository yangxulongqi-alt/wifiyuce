package com.wifidiag.fingerprint.ml;

import java.util.ArrayList;
import java.util.List;

/** 可持久化的加权 KNN 楼层模型。 */
public class KnnModel {
    public static final String ALGORITHM = "weighted-knn";

    public int version;
    public String algorithm = ALGORITHM;
    public long trainedAt;
    public KnnConfig config = new KnnConfig();
    public final List<String> features = new ArrayList<>();
    public final List<ModelVector> vectors = new ArrayList<>();
    public TrainReport report;
}
