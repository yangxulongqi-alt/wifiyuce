package com.wifidiag.fingerprint;

/** 扫描引擎对 UI 暴露的状态。 */
public enum ScanState {
    UNINITIALIZED("未初始化"),
    WAITING_PERMISSION("等待权限"),
    READY("就绪"),
    SCANNING("扫描中"),
    SUCCESS("成功"),
    FAILED("失败"),
    THROTTLED("受限"),
    WIFI_DISABLED("Wi-Fi 未开启"),
    LOCATION_DISABLED("定位未开启"),
    PERMISSION_DENIED("权限被拒绝");

    public final String label;

    ScanState(String label) {
        this.label = label;
    }
}
