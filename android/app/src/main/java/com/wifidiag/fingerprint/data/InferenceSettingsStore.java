package com.wifidiag.fingerprint.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.wifidiag.fingerprint.ml.InferenceConfig;

import org.json.JSONException;
import org.json.JSONObject;

/** 实时定位参数本地持久化。 */
public class InferenceSettingsStore {

    private static final String PREFS = "inference_settings";
    private static final String KEY_CONFIG = "config_json";

    private final SharedPreferences preferences;

    public InferenceSettingsStore(Context context) {
        preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 读取参数；内容损坏时回退到默认值，避免设置页无法打开。 */
    public InferenceConfig load() {
        String json = preferences.getString(KEY_CONFIG, null);
        if (json == null || json.trim().isEmpty()) {
            return new InferenceConfig();
        }
        try {
            return InferenceConfig.fromJson(new JSONObject(json));
        } catch (JSONException e) {
            return new InferenceConfig();
        }
    }

    public void save(InferenceConfig config) {
        config.validate();
        try {
            preferences.edit()
                    .putString(KEY_CONFIG, config.toJson().toString())
                    .apply();
        } catch (JSONException e) {
            throw new IllegalStateException("保存定位参数失败", e);
        }
    }
}
