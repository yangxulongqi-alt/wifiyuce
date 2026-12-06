from __future__ import annotations

import hashlib
import re
import time
from dataclasses import dataclass, field
from enum import Enum
from typing import Iterable, Mapping


_BSSID_PATTERN = re.compile(r"^(?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$")


class ScannerState(str, Enum):
    UNINITIALIZED = "UNINITIALIZED"
    WAITING_PERMISSION = "WAITING_PERMISSION"
    READY = "READY"
    SCANNING = "SCANNING"
    SUCCESS = "SUCCESS"
    FAILED = "FAILED"
    THROTTLED = "THROTTLED"
    WIFI_DISABLED = "WIFI_DISABLED"
    LOCATION_DISABLED = "LOCATION_DISABLED"
    PERMISSION_DENIED = "PERMISSION_DENIED"


@dataclass(frozen=True)
class AccessPoint:
    bssid: str
    ssid: str
    rssi: int
    frequency: int
    channel_width: int
    timestamp: int
    capabilities: str


@dataclass(frozen=True)
class ScanBatch:
    batch_id: str
    scan_timestamp: int
    received_at: float
    aps: tuple[AccessPoint, ...] = field(default_factory=tuple)

    @property
    def ap_count(self) -> int:
        return len(self.aps)


@dataclass
class ScanStatus:
    state: ScannerState = ScannerState.UNINITIALIZED
    last_scan_at: float | None = None
    last_duration_ms: int = 0
    last_interval_ms: int = 0
    results_updated: bool = False
    ap_count: int = 0
    last_error: str = ""
    request_count: int = 0


def _as_int(value, default: int = 0) -> int:
    try:
        return int(value)
    except (TypeError, ValueError):
        return default


def build_scan_batch(
    records: Iterable[Mapping], received_at: float | None = None
) -> ScanBatch:
    latest_by_bssid: dict[str, AccessPoint] = {}
    for record in records:
        bssid = str(record.get("bssid", "")).strip().upper()
        rssi = _as_int(record.get("rssi"), default=1)
        if not _BSSID_PATTERN.fullmatch(bssid) or not -127 <= rssi < 0:
            continue
        ap = AccessPoint(
            bssid=bssid,
            ssid=str(record.get("ssid", "")),
            rssi=rssi,
            frequency=max(0, _as_int(record.get("frequency"))),
            channel_width=max(0, _as_int(record.get("channel_width"))),
            timestamp=max(0, _as_int(record.get("timestamp"))),
            capabilities=str(record.get("capabilities", "")),
        )
        previous = latest_by_bssid.get(bssid)
        if previous is None or ap.timestamp >= previous.timestamp:
            latest_by_bssid[bssid] = ap

    if not latest_by_bssid:
        raise ValueError("扫描结果中没有有效 AP")

    aps = tuple(sorted(latest_by_bssid.values(), key=lambda item: item.bssid))
    scan_timestamp = max(ap.timestamp for ap in aps)
    fingerprint = ";".join(
        f"{ap.bssid}|{ap.rssi}|{ap.timestamp}" for ap in aps
    )
    digest = hashlib.sha256(fingerprint.encode("utf-8")).hexdigest()[:20]
    return ScanBatch(
        batch_id=f"{scan_timestamp}-{digest}",
        scan_timestamp=scan_timestamp,
        received_at=time.time() if received_at is None else received_at,
        aps=aps,
    )


class BatchDeduplicator:
    def __init__(self):
        self._seen_ids: set[str] = set()
        self._last_timestamp = -1

    def accept(self, batch: ScanBatch) -> bool:
        if batch.batch_id in self._seen_ids or batch.scan_timestamp <= self._last_timestamp:
            return False
        self._seen_ids.add(batch.batch_id)
        self._last_timestamp = batch.scan_timestamp
        return True
