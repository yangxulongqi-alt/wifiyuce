package com.wifidiag.fingerprint.ml;

import org.json.JSONException;
import org.json.JSONObject;

/** 加权 KNN 参数。纯 Java，可被设置页、模型文件和单元测试复用。 */
public class KnnConfig {

    public static final String WEIGHT_INVERSE = "inverse";
    public static final String WEIGHT_UNIFORM = "uniform";

    public int k = 5;
    /** 缺失 AP 的惩罚值，单位为 dB²。 */
    public double missingPenalty = 25.0;
    public int minCommonAp = 2;
    public double maxDistance = 30.0;
    /** 最低匹配得分，低于该值视为无法识别。 */
    public double minMatchScore = 0.5;
    public boolean featureFilterEnabled = false;
    public int minFeatureAppearance = 2;
    public String weightMode = WEIGHT_INVERSE;

    public KnnConfig copy() {
        KnnConfig copy = new KnnConfig();
        copy.k = k;
        copy.missingPenalty = missingPenalty;
        copy.minCommonAp = minCommonAp;
        copy.maxDistance = maxDistance;
        copy.minMatchScore = minMatchScore;
        copy.featureFilterEnabled = featureFilterEnabled;
        copy.minFeatureAppearance = minFeatureAppearance;
        copy.weightMode = weightMode;
        return copy;
    }

    public boolean inverseDistance() {
        return WEIGHT_INVERSE.equals(weightMode);
    }

    public void validate() {
        if (k < 1 || k > 100) {
            throw new IllegalArgumentException("K 值必须在 1 到 100 之间");
        }
        if (missingPenalty < 0 || Double.isNaN(missingPenalty)) {
            throw new IllegalArgumentException("缺失 AP 惩罚系数不能为负数");
        }
        if (minCommonAp < 1) {
            throw new IllegalArgumentException("最低共同 AP 数量至少为 1");
        }
        if (maxDistance <= 0 || Double.isNaN(maxDistance)) {
            throw new IllegalArgumentException("最大可接受距离必须大于 0");
        }
        if (minMatchScore < 0 || minMatchScore > 1 || Double.isNaN(minMatchScore)) {
            throw new IllegalArgumentException("最低匹配得分必须在 0 到 1 之间");
        }
        if (minFeatureAppearance < 1) {
            throw new IllegalArgumentException("AP 最少出现次数至少为 1");
        }
        if (!WEIGHT_INVERSE.equals(weightMode) && !WEIGHT_UNIFORM.equals(weightMode)) {
            throw new IllegalArgumentException("未知的距离权重方式：" + weightMode);
        }
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("k", k);
        o.put("missingPenalty", missingPenalty);
        o.put("minCommonAp", minCommonAp);
        o.put("maxDistance", maxDistance);
        o.put("minMatchScore", minMatchScore);
        o.put("featureFilterEnabled", featureFilterEnabled);
        o.put("minFeatureAppearance", minFeatureAppearance);
        o.put("weightMode", weightMode);
        return o;
    }

    public static KnnConfig fromJson(JSONObject o) {
        KnnConfig config = new KnnConfig();
        if (o == null) {
            return config;
        }
        config.k = o.optInt("k", config.k);
        config.missingPenalty = o.optDouble("missingPenalty", config.missingPenalty);
        config.minCommonAp = o.optInt("minCommonAp", config.minCommonAp);
        config.maxDistance = o.optDouble("maxDistance", config.maxDistance);
        config.minMatchScore = o.optDouble("minMatchScore", config.minMatchScore);
        config.featureFilterEnabled = o.optBoolean("featureFilterEnabled",
                config.featureFilterEnabled);
        config.minFeatureAppearance = o.optInt("minFeatureAppearance",
                config.minFeatureAppearance);
        config.weightMode = o.optString("weightMode", config.weightMode);
        return config;
    }
}
