package com.wifidiag.fingerprint.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.wifidiag.fingerprint.net.ReportConfig;

import org.json.JSONException;
import org.json.JSONObject;

/** 网络上报参数本地持久化。 */
public class ReportSettingsStore {

    private static final String PREFS = "report_settings";
    private static final String KEY_CONFIG = "config_json";

    private final SharedPreferences preferences;
    private final String defaultDeviceId;

    public ReportSettingsStore(Context context) {
        Context appContext = context.getApplicationContext();
        preferences = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        defaultDeviceId = DeviceId.get(appContext);
    }

    /** 读取参数；内容损坏时回退到默认值。 */
    public ReportConfig load() {
        String json = preferences.getString(KEY_CONFIG, null);
        if (json == null || json.trim().isEmpty()) {
            return defaults();
        }
        try {
            ReportConfig config = ReportConfig.fromJson(new JSONObject(json));
            if (config.deviceId == null || config.deviceId.trim().isEmpty()) {
                config.deviceId = defaultDeviceId;
            }
            return config;
        } catch (JSONException e) {
            return defaults();
        }
    }

    public void save(ReportConfig config) {
        config.validate();
        try {
            preferences.edit()
                    .putString(KEY_CONFIG, config.toJson().toString())
                    .apply();
        } catch (JSONException e) {
            throw new IllegalStateException("保存上报参数失败", e);
        }
    }

    private ReportConfig defaults() {
        ReportConfig config = new ReportConfig();
        config.deviceId = defaultDeviceId;
        return config;
    }
}
