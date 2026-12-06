package com.wifidiag.fingerprint.net;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * 网络上报参数：设备标识、UDP 与 HTTP 目标、周期、超时与重试。
 * 纯 Java，可被设置页与单元测试复用。
 */
public class ReportConfig {

    public String deviceId = "robot_001";

    public boolean udpEnabled = false;
    public String udpHost = "192.168.1.100";
    public int udpPort = 9999;
    public int udpIntervalSeconds = 5;

    public boolean httpEnabled = false;
    public String httpUrl = "http://192.168.1.100:8080/api/location";
    public int httpTimeoutMs = 5000;
    public int httpIntervalSeconds = 5;
    public int httpRetryCount = 2;

    public ReportConfig copy() {
        ReportConfig copy = new ReportConfig();
        copy.deviceId = deviceId;
        copy.udpEnabled = udpEnabled;
        copy.udpHost = udpHost;
        copy.udpPort = udpPort;
        copy.udpIntervalSeconds = udpIntervalSeconds;
        copy.httpEnabled = httpEnabled;
        copy.httpUrl = httpUrl;
        copy.httpTimeoutMs = httpTimeoutMs;
        copy.httpIntervalSeconds = httpIntervalSeconds;
        copy.httpRetryCount = httpRetryCount;
        return copy;
    }

    public void validate() {
        if (deviceId == null || deviceId.trim().isEmpty()) {
            throw new IllegalArgumentException("设备 ID 不能为空");
        }
        if (udpEnabled) {
            if (udpHost == null || udpHost.trim().isEmpty()) {
                throw new IllegalArgumentException("UDP 目标 IP 不能为空");
            }
            if (udpPort < 1 || udpPort > 65535) {
                throw new IllegalArgumentException("UDP 端口必须在 1 到 65535 之间");
            }
            if (udpIntervalSeconds < 1 || udpIntervalSeconds > 3600) {
                throw new IllegalArgumentException("UDP 上报周期必须在 1 到 3600 秒之间");
            }
        }
        if (httpEnabled) {
            if (httpUrl == null || !(httpUrl.startsWith("http://")
                    || httpUrl.startsWith("https://"))) {
                throw new IllegalArgumentException("HTTP 地址必须以 http:// 或 https:// 开头");
            }
            if (httpIntervalSeconds < 1 || httpIntervalSeconds > 3600) {
                throw new IllegalArgumentException("HTTP 上报周期必须在 1 到 3600 秒之间");
            }
            if (httpTimeoutMs < 500 || httpTimeoutMs > 60000) {
                throw new IllegalArgumentException("HTTP 超时必须在 500 到 60000 毫秒之间");
            }
            if (httpRetryCount < 0 || httpRetryCount > 10) {
                throw new IllegalArgumentException("HTTP 重试次数必须在 0 到 10 之间");
            }
        }
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("deviceId", deviceId);
        o.put("udpEnabled", udpEnabled);
        o.put("udpHost", udpHost);
        o.put("udpPort", udpPort);
        o.put("udpIntervalSeconds", udpIntervalSeconds);
        o.put("httpEnabled", httpEnabled);
        o.put("httpUrl", httpUrl);
        o.put("httpTimeoutMs", httpTimeoutMs);
        o.put("httpIntervalSeconds", httpIntervalSeconds);
        o.put("httpRetryCount", httpRetryCount);
        return o;
    }

    public static ReportConfig fromJson(JSONObject o) {
        ReportConfig config = new ReportConfig();
        if (o == null) {
            return config;
        }
        config.deviceId = o.optString("deviceId", config.deviceId);
        config.udpEnabled = o.optBoolean("udpEnabled", config.udpEnabled);
        config.udpHost = o.optString("udpHost", config.udpHost);
        config.udpPort = o.optInt("udpPort", config.udpPort);
        config.udpIntervalSeconds = o.optInt("udpIntervalSeconds",
                config.udpIntervalSeconds);
        config.httpEnabled = o.optBoolean("httpEnabled", config.httpEnabled);
        config.httpUrl = o.optString("httpUrl", config.httpUrl);
        config.httpTimeoutMs = o.optInt("httpTimeoutMs", config.httpTimeoutMs);
        config.httpIntervalSeconds = o.optInt("httpIntervalSeconds",
                config.httpIntervalSeconds);
        config.httpRetryCount = o.optInt("httpRetryCount", config.httpRetryCount);
        return config;
    }
}
