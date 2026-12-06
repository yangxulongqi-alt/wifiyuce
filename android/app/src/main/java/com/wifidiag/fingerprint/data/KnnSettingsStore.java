package com.wifidiag.fingerprint.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.wifidiag.fingerprint.ml.KnnConfig;
import com.wifidiag.fingerprint.ml.ModelCodec;

/** KNN 训练参数本地持久化。 */
public class KnnSettingsStore {

    private static final String PREFS = "knn_settings";
    private static final String KEY_CONFIG = "config_json";

    private final SharedPreferences preferences;

    public KnnSettingsStore(Context context) {
        preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 读取参数；内容损坏时回退到默认值，避免设置页无法打开。 */
    public KnnConfig load() {
        String json = preferences.getString(KEY_CONFIG, null);
        try {
            return ModelCodec.decodeConfig(json);
        } catch (IllegalArgumentException e) {
            return new KnnConfig();
        }
    }

    public void save(KnnConfig config) {
        config.validate();
        preferences.edit()
                .putString(KEY_CONFIG, ModelCodec.encodeConfig(config))
                .apply();
    }
}
