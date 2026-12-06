package com.wifidiag.fingerprint;

/** 扫描环境检查结果，与 Android API 解耦，便于单元测试。 */
public final class PrerequisiteEvaluator {

    public static final class Result {
        public final ScanState state;
        public final String message;

        Result(ScanState state, String message) {
            this.state = state;
            this.message = message;
        }
    }

    private PrerequisiteEvaluator() {
    }

    /**
     * 按“设备能力 → Wi-Fi 开关 → 定位权限 → 定位服务”的顺序判定。
     * 只有全部满足时才返回 READY。
     */
    public static Result evaluate(boolean wifiManagerAvailable, boolean wifiEnabled,
                                  boolean fineLocationGranted, boolean locationEnabled) {
        if (!wifiManagerAvailable) {
            return new Result(ScanState.FAILED, "设备未提供 Wi-Fi 系统服务，无法扫描");
        }
        if (!wifiEnabled) {
            return new Result(ScanState.WIFI_DISABLED, "Wi-Fi 未开启，请先开启设备 WLAN");
        }
        if (!fineLocationGranted) {
            return new Result(ScanState.PERMISSION_DENIED,
                    "缺少精确位置权限，Android 会拒绝返回扫描结果");
        }
        if (!locationEnabled) {
            return new Result(ScanState.LOCATION_DISABLED,
                    "系统定位服务未开启，扫描结果可能为空；请开启位置信息");
        }
        return new Result(ScanState.READY, "Wi-Fi 扫描环境就绪");
    }
}
