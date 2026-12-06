package com.wifidiag.fingerprint.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import java.util.UUID;

/** 设备标识：优先使用 ANDROID_ID，失败时生成并持久化一个随机 ID。 */
public final class DeviceId {

    private static final String PREFS = "device_identity";
    private static final String KEY = "device_id";

    private DeviceId() {
    }

    public static String get(Context context) {
        try {
            String androidId = Settings.Secure.getString(
                    context.getContentResolver(), Settings.Secure.ANDROID_ID);
            if (androidId != null && !androidId.isEmpty()) {
                return androidId;
            }
        } catch (Exception ignored) {
            // 某些定制系统会限制读取，回退到本地随机 ID。
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String id = prefs.getString(KEY, null);
        if (id == null || id.isEmpty()) {
            id = "dev-" + UUID.randomUUID().toString().substring(0, 8);
            prefs.edit().putString(KEY, id).apply();
        }
        return id;
    }
}
