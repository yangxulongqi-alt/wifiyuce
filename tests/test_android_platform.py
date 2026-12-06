import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

try:
    from core.android_platform import evaluate_prerequisites, java_scan_result_to_dict
    from core.scanner import ScannerState
except ModuleNotFoundError as exc:
    IMPORT_ERROR = exc
else:
    IMPORT_ERROR = None


class AndroidPlatformTests(unittest.TestCase):
    def setUp(self):
        self.assertIsNone(IMPORT_ERROR, f"Android 平台适配模块尚未实现: {IMPORT_ERROR}")

    def test_flet_android_environment_is_detected_when_sys_platform_is_linux(self):
        from core import android_platform

        with patch("sys.platform", "linux"), patch.dict(
            "core.android_platform.os.environ",
            {"ANDROID_NATIVE_LIBRARY_DIR": "/data/app/native"},
            clear=True,
        ):
            detect = getattr(android_platform, "is_android_runtime", lambda: False)
            self.assertTrue(detect())

    def test_scan_broadcast_uses_java_udp_bridge_to_avoid_pyjnius_callback(self):
        source = Path("src/core/android_platform.py").read_text(encoding="utf-8")
        self.assertIn("WifiScanBridge", source)
        self.assertIn("socket.socket(socket.AF_INET, socket.SOCK_DGRAM)", source)
        self.assertNotIn("_WifiScanReceiver", source)

    def test_java_scan_result_conversion_preserves_all_fingerprint_fields(self):
        result = SimpleNamespace(
            BSSID="aa:bb:cc:00:00:01", SSID="lab", level=-52,
            frequency=5180, channelWidth=2, timestamp=123456,
            capabilities="[WPA2-PSK]",
        )

        converted = java_scan_result_to_dict(result)

        self.assertEqual(converted["bssid"], "aa:bb:cc:00:00:01")
        self.assertEqual(converted["ssid"], "lab")
        self.assertEqual(converted["rssi"], -52)
        self.assertEqual(converted["frequency"], 5180)
        self.assertEqual(converted["channel_width"], 2)
        self.assertEqual(converted["timestamp"], 123456)
        self.assertEqual(converted["capabilities"], "[WPA2-PSK]")

    def test_wifi_disabled_is_reported_before_permission_checks(self):
        state, message = evaluate_prerequisites(False, False, False)
        self.assertEqual(state, ScannerState.WIFI_DISABLED)
        self.assertIn("Wi-Fi", message)

    def test_missing_permission_requests_runtime_authorization(self):
        state, message = evaluate_prerequisites(True, False, True)
        self.assertEqual(state, ScannerState.WAITING_PERMISSION)
        self.assertIn("定位权限", message)

    def test_location_service_is_required(self):
        state, message = evaluate_prerequisites(True, True, False)
        self.assertEqual(state, ScannerState.LOCATION_DISABLED)
        self.assertIn("定位服务", message)

    def test_ready_requires_wifi_permission_and_location(self):
        state, _ = evaluate_prerequisites(True, True, True)
        self.assertEqual(state, ScannerState.READY)


if __name__ == "__main__":
    unittest.main()
