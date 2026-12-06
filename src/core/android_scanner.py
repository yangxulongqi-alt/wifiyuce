from __future__ import annotations

import queue
import threading
import time
from dataclasses import replace

from core.scanner import (
    BatchDeduplicator,
    ScanBatch,
    ScannerState,
    ScanStatus,
    build_scan_batch,
)


class AndroidWiFiScanner:
    def __init__(self, adapter):
        self.adapter = adapter
        self._queue: queue.Queue[ScanBatch] = queue.Queue()
        self._status = ScanStatus()
        self._deduplicator = BatchDeduplicator()
        self._lock = threading.Lock()
        self._running = False
        self._scan_started_at = 0.0

    def initialize(self):
        self.adapter.initialize()
        self.adapter.register_receiver(self._on_scan_broadcast)
        self._running = True
        with self._lock:
            self._status.state = ScannerState.READY
            self._status.last_error = ""

    def start_scan(self) -> bool:
        if not self._running:
            return False
        state, message = self.adapter.check_prerequisites()
        if state != ScannerState.READY:
            with self._lock:
                self._status.state = state
                self._status.last_error = message
            return False

        with self._lock:
            self._status.state = ScannerState.SCANNING
            self._status.results_updated = False
            self._status.last_error = ""
            self._status.request_count += 1
            self._scan_started_at = time.monotonic()

        try:
            accepted = bool(self.adapter.request_scan())
        except Exception as exc:
            with self._lock:
                self._status.state = ScannerState.FAILED
                self._status.last_error = f"扫描请求异常: {exc}"
            return False

        if not accepted:
            with self._lock:
                self._status.state = ScannerState.THROTTLED
                self._status.last_error = "系统拒绝扫描请求，可能触发扫描频率限制"
        return accepted

    def _on_scan_broadcast(self, results_updated: bool):
        if not self._running:
            return
        if not results_updated:
            with self._lock:
                self._status.state = ScannerState.FAILED
                self._status.results_updated = False
                self._status.last_error = "系统通知扫描失败，未读取缓存结果"
            return

        try:
            batch = build_scan_batch(self.adapter.get_scan_results())
        except Exception as exc:
            with self._lock:
                self._status.state = ScannerState.FAILED
                self._status.last_error = f"扫描结果读取失败: {exc}"
            return

        if not self._deduplicator.accept(batch):
            return

        self._queue.put(batch)
        with self._lock:
            self._status.state = ScannerState.SUCCESS
            self._status.results_updated = True
            self._status.ap_count = batch.ap_count
            if self._status.last_scan_at is not None:
                self._status.last_interval_ms = round(
                    (batch.received_at - self._status.last_scan_at) * 1000
                )
            self._status.last_scan_at = batch.received_at
            self._status.last_duration_ms = round(
                (time.monotonic() - self._scan_started_at) * 1000
            ) if self._scan_started_at else 0
            self._status.last_error = ""

    def get_latest_batch(self, timeout: float = 0) -> ScanBatch | None:
        try:
            return self._queue.get(timeout=timeout) if timeout > 0 else self._queue.get_nowait()
        except queue.Empty:
            return None

    def get_status(self) -> ScanStatus:
        with self._lock:
            return replace(self._status)

    def close(self):
        if not self._running:
            return
        self._running = False
        self.adapter.unregister_receiver()
        with self._lock:
            self._status.state = ScannerState.UNINITIALIZED
