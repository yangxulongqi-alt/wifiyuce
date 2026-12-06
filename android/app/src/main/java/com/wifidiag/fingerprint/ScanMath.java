package com.wifidiag.fingerprint;

import java.util.Locale;

/** 频率、信道、安全类型等纯计算逻辑。 */
public final class ScanMath {

    private ScanMath() {
    }

    /** IEEE 802.11 信道号。 */
    public static int channelFor(int freq) {
        if (freq <= 0) return 0;
        if (freq == 2484) return 14;
        if (freq >= 2412 && freq <= 2472) return (freq - 2407) / 5;
        if (freq >= 5160 && freq <= 5885) return (freq - 5000) / 5;
        if (freq >= 5955 && freq <= 7115) return (freq - 5950) / 5;
        if (freq == 5935) return 2;
        return 0;
    }

    /** ScanResult.channelWidth 是枚举值：0=20M,1=40M,2=80M,3=160M,4=80+80M。 */
    public static int channelWidthMhz(int channelWidth) {
        switch (channelWidth) {
            case 0: return 20;
            case 1: return 40;
            case 2: return 80;
            case 3: return 160;
            case 4: return 8080;
            default: return 0;
        }
    }

    public static String bandFor(int freq) {
        if (freq >= 2400 && freq < 2500) return "2.4 GHz";
        if (freq >= 4900 && freq < 5900) return "5 GHz";
        if (freq >= 5925 && freq <= 7125) return "6 GHz";
        return "";
    }

    /** 从 capabilities 解析出可读的安全类型。 */
    public static String securityFor(String caps) {
        if (caps == null) return "Open";
        String c = caps.toUpperCase(Locale.US);
        boolean enterprise = c.contains("EAP");
        String scheme;
        if (c.contains("WPA3") || c.contains("SAE")) {
            scheme = (c.contains("WPA2") || c.contains("RSN")) ? "WPA2/WPA3" : "WPA3";
        } else if (c.contains("WPA2") || c.contains("RSN")) {
            scheme = "WPA2";
        } else if (c.contains("WPA")) {
            scheme = "WPA";
        } else if (c.contains("WEP")) {
            scheme = "WEP";
        } else if (c.contains("OWE")) {
            scheme = "Enhanced Open";
        } else {
            scheme = "Open";
        }
        if (enterprise && !scheme.equals("Open")) {
            scheme += " Enterprise";
        }
        return scheme;
    }
}
