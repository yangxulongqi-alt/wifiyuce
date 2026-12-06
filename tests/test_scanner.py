import unittest

try:
    from core.scanner import BatchDeduplicator, build_scan_batch
except ModuleNotFoundError as exc:
    IMPORT_ERROR = exc
else:
    IMPORT_ERROR = None


class ScanBatchTests(unittest.TestCase):
    def setUp(self):
        self.assertIsNone(IMPORT_ERROR, f"扫描模块尚未实现: {IMPORT_ERROR}")

    def test_build_batch_filters_invalid_values_and_keeps_latest_duplicate(self):
        batch = build_scan_batch([
            {"bssid": "AA:BB:CC:00:00:01", "ssid": "old", "rssi": -70,
             "frequency": 2412, "timestamp": 1000},
            {"bssid": "AA:BB:CC:00:00:01", "ssid": "new", "rssi": -45,
             "frequency": 2412, "timestamp": 2000},
            {"bssid": "AA:BB:CC:00:00:02", "ssid": "5G", "rssi": -55,
             "frequency": 5180, "timestamp": 1900},
            {"bssid": "invalid", "rssi": -40, "timestamp": 3000},
            {"bssid": "AA:BB:CC:00:00:03", "rssi": 20, "timestamp": 3000},
        ], received_at=123.0)

        self.assertEqual(batch.scan_timestamp, 2000)
        self.assertEqual(batch.received_at, 123.0)
        self.assertEqual(len(batch.aps), 2)
        self.assertEqual(batch.aps[0].ssid, "new")
        self.assertEqual(batch.aps[0].rssi, -45)
        self.assertEqual(batch.ap_count, 2)
        self.assertTrue(batch.batch_id)

    def test_empty_or_all_invalid_results_are_rejected(self):
        with self.assertRaisesRegex(ValueError, "有效 AP"):
            build_scan_batch([{"bssid": "bad", "rssi": -50, "timestamp": 1}])

    def test_deduplicator_accepts_only_previously_unseen_batches(self):
        first = build_scan_batch([
            {"bssid": "AA:BB:CC:00:00:01", "rssi": -50, "timestamp": 1000}
        ])
        duplicate = build_scan_batch([
            {"bssid": "AA:BB:CC:00:00:01", "rssi": -50, "timestamp": 1000}
        ])
        newer = build_scan_batch([
            {"bssid": "AA:BB:CC:00:00:01", "rssi": -48, "timestamp": 2000}
        ])
        tracker = BatchDeduplicator()

        self.assertTrue(tracker.accept(first))
        self.assertFalse(tracker.accept(duplicate))
        self.assertTrue(tracker.accept(newer))
        self.assertFalse(tracker.accept(first))


if __name__ == "__main__":
    unittest.main()
