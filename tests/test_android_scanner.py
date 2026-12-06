import unittest
from unittest.mock import patch

try:
    from core.android_scanner import AndroidWiFiScanner
    from core.scanner import ScannerState
except ModuleNotFoundError as exc:
    IMPORT_ERROR = exc
else:
    IMPORT_ERROR = None


class FakeAndroidAdapter:
    def __init__(self):
        self.callback = None
        self.prerequisites = (ScannerState.READY, "就绪")
        self.scan_accepted = True
        self.request_count = 0
        self.read_count = 0
        self.unregister_count = 0
        self.results = [{
            "bssid": "AA:BB:CC:00:00:01", "ssid": "lab", "rssi": -48,
            "frequency": 2412, "channel_width": 20, "timestamp": 1000,
            "capabilities": "WPA2",
        }]

    def initialize(self):
        return None

    def check_prerequisites(self):
        return self.prerequisites

    def register_receiver(self, callback):
        self.callback = callback

    def request_scan(self):
        self.request_count += 1
        return self.scan_accepted

    def get_scan_results(self):
        self.read_count += 1
        return self.results

    def unregister_receiver(self):
        self.unregister_count += 1


class AndroidScannerTests(unittest.TestCase):
    def setUp(self):
        self.assertIsNone(IMPORT_ERROR, f"Android 扫描模块尚未实现: {IMPORT_ERROR}")
        self.adapter = FakeAndroidAdapter()
        self.scanner = AndroidWiFiScanner(self.adapter)
        self.scanner.initialize()

    def test_scan_request_does_not_read_stale_results_before_broadcast(self):
        self.assertTrue(self.scanner.start_scan())
        self.assertEqual(self.adapter.request_count, 1)
        self.assertEqual(self.adapter.read_count, 0)
        self.assertIsNone(self.scanner.get_latest_batch())
        self.assertEqual(self.scanner.get_status().state, ScannerState.SCANNING)

    def test_successful_broadcast_reads_and_emits_one_new_batch(self):
        self.scanner.start_scan()
        self.adapter.callback(True)

        batch = self.scanner.get_latest_batch()
        self.assertIsNotNone(batch)
        self.assertEqual(batch.aps[0].bssid, "AA:BB:CC:00:00:01")
        self.assertEqual(batch.aps[0].rssi, -48)
        self.assertEqual(self.adapter.read_count, 1)
        self.assertEqual(self.scanner.get_status().state, ScannerState.SUCCESS)
        self.assertIsNone(self.scanner.get_latest_batch())

    def test_status_records_actual_interval_between_new_batches(self):
        with patch("core.scanner.time.time", side_effect=[100.0, 102.5]):
            self.adapter.callback(True)
            self.scanner.get_latest_batch()
            self.adapter.results[0]["timestamp"] = 2000
            self.adapter.callback(True)

        status = self.scanner.get_status()
        self.assertEqual(getattr(status, "last_interval_ms", None), 2500)

    def test_duplicate_broadcast_does_not_emit_same_batch_twice(self):
        self.adapter.callback(True)
        self.adapter.callback(True)

        self.assertIsNotNone(self.scanner.get_latest_batch())
        self.assertIsNone(self.scanner.get_latest_batch())

    def test_unsuccessful_update_never_reads_cached_results(self):
        self.adapter.callback(False)

        self.assertEqual(self.adapter.read_count, 0)
        self.assertIsNone(self.scanner.get_latest_batch())
        self.assertEqual(self.scanner.get_status().state, ScannerState.FAILED)

    def test_permission_wait_blocks_scan_request(self):
        self.adapter.prerequisites = (ScannerState.WAITING_PERMISSION, "请授权定位")

        self.assertFalse(self.scanner.start_scan())
        self.assertEqual(self.adapter.request_count, 0)
        self.assertEqual(self.scanner.get_status().state, ScannerState.WAITING_PERMISSION)

    def test_rejected_scan_request_is_reported_as_throttled(self):
        self.adapter.scan_accepted = False

        self.assertFalse(self.scanner.start_scan())
        self.assertEqual(self.scanner.get_status().state, ScannerState.THROTTLED)
        self.assertEqual(self.scanner.get_status().request_count, 1)

    def test_close_unregisters_broadcast_receiver(self):
        self.scanner.close()
        self.assertEqual(self.adapter.unregister_count, 1)


if __name__ == "__main__":
    unittest.main()
