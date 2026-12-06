package com.wifidiag.fingerprint.ml;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;

/**
 * 实时定位参数：基准楼层/高度、楼层高度映射、平滑窗口与过期时间。
 * 纯 Java，可被设置页与单元测试复用。
 */
public class InferenceConfig {

    public int baseFloor = 1;
    public double baseHeight = 0.0;
    public double defaultFloorHeight = 3.0;
    /** 显式楼层高度映射（楼层 → 相对基准面的高度，单位米）。 */
    public final Map<Integer, Double> floorHeights = new TreeMap<>();

    public boolean smoothingEnabled = true;
    public int smoothingWindow = 3;
    public long staleTimeoutMs = 30000L;

    public InferenceConfig copy() {
        InferenceConfig copy = new InferenceConfig();
        copy.baseFloor = baseFloor;
        copy.baseHeight = baseHeight;
        copy.defaultFloorHeight = defaultFloorHeight;
        copy.floorHeights.putAll(floorHeights);
        copy.smoothingEnabled = smoothingEnabled;
        copy.smoothingWindow = smoothingWindow;
        copy.staleTimeoutMs = staleTimeoutMs;
        return copy;
    }

    public void validate() {
        if (Double.isNaN(baseHeight) || Double.isInfinite(baseHeight)) {
            throw new IllegalArgumentException("基准高度必须为有效数字");
        }
        if (Double.isNaN(defaultFloorHeight) || Double.isInfinite(defaultFloorHeight)
                || defaultFloorHeight <= 0) {
            throw new IllegalArgumentException("默认层高必须大于 0");
        }
        for (Map.Entry<Integer, Double> entry : floorHeights.entrySet()) {
            Double value = entry.getValue();
            if (value == null || Double.isNaN(value) || Double.isInfinite(value)) {
                throw new IllegalArgumentException("楼层 F" + entry.getKey() + " 的高度无效");
            }
        }
        if (smoothingWindow < 1 || smoothingWindow > 50) {
            throw new IllegalArgumentException("平滑窗口必须在 1 到 50 之间");
        }
        if (staleTimeoutMs < 1000L || staleTimeoutMs > 3600000L) {
            throw new IllegalArgumentException("扫描结果过期时间必须在 1 到 3600 秒之间");
        }
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("baseFloor", baseFloor);
        o.put("baseHeight", baseHeight);
        o.put("defaultFloorHeight", defaultFloorHeight);
        JSONObject heights = new JSONObject();
        for (Map.Entry<Integer, Double> entry : floorHeights.entrySet()) {
            heights.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        o.put("floorHeights", heights);
        o.put("smoothingEnabled", smoothingEnabled);
        o.put("smoothingWindow", smoothingWindow);
        o.put("staleTimeoutMs", staleTimeoutMs);
        return o;
    }

    public static InferenceConfig fromJson(JSONObject o) {
        InferenceConfig config = new InferenceConfig();
        if (o == null) {
            return config;
        }
        config.baseFloor = o.optInt("baseFloor", config.baseFloor);
        config.baseHeight = o.optDouble("baseHeight", config.baseHeight);
        config.defaultFloorHeight = o.optDouble("defaultFloorHeight",
                config.defaultFloorHeight);
        config.smoothingEnabled = o.optBoolean("smoothingEnabled", config.smoothingEnabled);
        config.smoothingWindow = o.optInt("smoothingWindow", config.smoothingWindow);
        config.staleTimeoutMs = o.optLong("staleTimeoutMs", config.staleTimeoutMs);

        JSONObject heights = o.optJSONObject("floorHeights");
        if (heights != null) {
            Iterator<String> keys = heights.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                try {
                    int floor = Integer.parseInt(key.trim());
                    double height = heights.optDouble(key, Double.NaN);
                    if (!Double.isNaN(height) && !Double.isInfinite(height)) {
                        config.floorHeights.put(floor, height);
                    }
                } catch (NumberFormatException ignored) {
                    // 忽略无法解析的楼层键。
                }
            }
        }
        return config;
    }
}
