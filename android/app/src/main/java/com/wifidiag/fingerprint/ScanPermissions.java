package com.wifidiag.fingerprint;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

/** 扫描相关权限与系统开关的统一提示入口。 */
public final class ScanPermissions {

    public static final int REQUEST_CODE = 101;

    private ScanPermissions() {
    }

    public static String[] requiredPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.NEARBY_WIFI_DEVICES};
        }
        return new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION};
    }

    public static boolean hasFineLocation(Activity activity) {
        return ContextCompat.checkSelfPermission(activity,
                Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public static void request(Activity activity) {
        activity.requestPermissions(requiredPermissions(), REQUEST_CODE);
    }

    public static boolean isLocationEnabled(Activity activity) {
        LocationManager manager = (LocationManager) activity.getSystemService(
                android.content.Context.LOCATION_SERVICE);
        if (manager == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return manager.isLocationEnabled();
        }
        try {
            return manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                    || manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        } catch (Exception e) {
            return false;
        }
    }

    public static void showMissingPermissionDialog(Activity activity) {
        new AlertDialog.Builder(activity)
                .setTitle("缺少定位权限")
                .setMessage("Wi-Fi 扫描结果受系统定位权限保护。请允许精确位置权限后重试。")
                .setPositiveButton("打开应用设置", (d, w) -> openAppSettings(activity))
                .setNegativeButton("取消", null)
                .show();
    }

    public static void promptEnableWifi(Activity activity) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                activity.startActivity(new Intent(Settings.Panel.ACTION_WIFI));
            } else {
                activity.startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
            }
        } catch (Exception e) {
            Toast.makeText(activity, "无法打开 Wi-Fi 设置", Toast.LENGTH_SHORT).show();
        }
    }

    public static void promptEnableLocation(Activity activity) {
        new AlertDialog.Builder(activity)
                .setTitle("请开启定位服务")
                .setMessage("Android 在系统定位服务关闭时会隐藏 Wi-Fi 扫描结果。"
                        + "本应用不会读取或上传您的位置。")
                .setPositiveButton("去开启", (d, w) -> {
                    try {
                        activity.startActivity(
                                new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
                    } catch (Exception e) {
                        Toast.makeText(activity, "无法打开定位设置", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    public static void openAppSettings(Activity activity) {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.parse("package:" + activity.getPackageName()));
        activity.startActivity(intent);
    }
}
