from __future__ import annotations

import json
import logging
import os
import socket
import sys
import threading

from core.scanner import ScannerState


logger = logging.getLogger(__name__)


def is_android_runtime() -> bool:
    return sys.platform == "android" or bool(os.getenv("ANDROID_NATIVE_LIBRARY_DIR"))


try:
    from jnius import autoclass
except ImportError:
    autoclass = None


def java_scan_result_to_dict(result) -> dict:
    return {
        "bssid": str(result.BSSID or ""),
        "ssid": str(result.SSID or ""),
        "rssi": int(result.level),
        "frequency": int(result.frequency),
        "channel_width": int(getattr(result, "channelWidth", 0)),
        "timestamp": int(result.timestamp),
        "capabilities": str(result.capabilities or ""),
    }


def evaluate_prerequisites(
    wifi_enabled: bool, permission_granted: bool, location_enabled: bool
) -> tuple[ScannerState, str]:
    if not wifi_enabled:
        return ScannerState.WIFI_DISABLED, "Wi-Fi 未开启，请开启设备 WLAN"
    if not permission_granted:
        return ScannerState.WAITING_PERMISSION, "需要精确定位权限，请在系统弹窗中允许"
    if not location_enabled:
        return ScannerState.LOCATION_DISABLED, "系统定位服务未开启，请开启位置信息"
    return ScannerState.READY, "Wi-Fi 扫描环境就绪"


class _UdpScanBridgeReceiver:
    def __init__(self, callback):
        self.callback = callback
        self._stop = threading.Event()
        self._socket: socket.socket | None = None
        self._thread: threading.Thread | None = None
        self._bridge = None

    def start(self, activity) -> None:
        self._socket = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self._socket.bind(("127.0.0.1", 0))
        self._socket.settimeout(0.2)
        port = self._socket.getsockname()[1]
        self._bridge = autoclass("org.jnius.WifiScanBridge")
        self._bridge.start(activity, port)
        self._thread = threading.Thread(target=self._receive, daemon=True)
        self._thread.start()

    def _receive(self) -> None:
        while not self._stop.is_set() and self._socket is not None:
            try:
                data, _ = self._socket.recvfrom(65535)
            except socket.timeout:
                continue
            except OSError:
                break
            try:
                payload = json.loads(data.decode("utf-8"))
            except Exception:
                logger.exception("解析 Wi-Fi 扫描广播 UDP 载荷失败")
                continue
            try:
                self.callback(bool(payload.get("updated", False)))
            except Exception:
                logger.exception("处理 Wi-Fi 扫描广播失败")

    def close(self, activity) -> None:
        self._stop.set()
        if self._bridge is not None:
            try:
                self._bridge.stop(activity)
            except Exception:
                logger.exception("停止 Java Wi-Fi 扫描桥接器失败")
        if self._socket is not None:
            self._socket.close()
        if self._thread is not None:
            self._thread.join(timeout=1.0)


class AndroidPlatformAdapter:
    def __init__(self):
        self.activity = None
        self.wifi_manager = None
        self.location_manager = None
        self._receiver = None
        self._callback = None
        self._build_version = None

    def initialize(self):
        if autoclass is None:
            raise RuntimeError("Pyjnius 不可用；当前环境不能执行 Android 原生扫描")
        host_name = os.getenv(
            "MAIN_ACTIVITY_HOST_CLASS_NAME",
            "com.flet.serious_python_android.PythonActivity",
        )
        context_class = autoclass("android.content.Context")
        activity_host = autoclass(host_name)
        self.activity = activity_host.mActivity
        if self.activity is None:
            raise RuntimeError(f"无法从 {host_name} 获取 Android Activity")
        self.wifi_manager = self.activity.getSystemService(context_class.WIFI_SERVICE)
        self.location_manager = self.activity.getSystemService(context_class.LOCATION_SERVICE)
        if self.wifi_manager is None or self.location_manager is None:
            raise RuntimeError("Android Wi-Fi 或定位系统服务不可用")
        self._build_version = autoclass("android.os.Build$VERSION")

    def check_prerequisites(self) -> tuple[ScannerState, str]:
        wifi_enabled = bool(self.wifi_manager.isWifiEnabled())
        permission = "android.permission.ACCESS_FINE_LOCATION"
        permission_granted = self.activity.checkSelfPermission(permission) == 0
        if wifi_enabled and not permission_granted:
            self.activity.requestPermissions(
                [permission, "android.permission.ACCESS_COARSE_LOCATION"], 1001
            )
        if int(self._build_version.SDK_INT) >= 28:
            location_enabled = bool(self.location_manager.isLocationEnabled())
        else:
            location_manager_class = autoclass("android.location.LocationManager")
            location_enabled = bool(
                self.location_manager.isProviderEnabled(location_manager_class.GPS_PROVIDER)
                or self.location_manager.isProviderEnabled(location_manager_class.NETWORK_PROVIDER)
            )
        return evaluate_prerequisites(wifi_enabled, permission_granted, location_enabled)

    def register_receiver(self, callback):
        if autoclass is None:
            raise RuntimeError("当前环境不支持 Android BroadcastReceiver")
        self._callback = callback
        self._receiver = _UdpScanBridgeReceiver(self._on_receive)
        self._receiver.start(self.activity)

    def _on_receive(self, updated):
        self._callback(bool(updated))

    def request_scan(self) -> bool:
        return bool(self.wifi_manager.startScan())

    def get_scan_results(self) -> list[dict]:
        results = self.wifi_manager.getScanResults()
        if results is None:
            return []
        return [java_scan_result_to_dict(results.get(i)) for i in range(results.size())]

    def unregister_receiver(self):
        if self._receiver is None:
            return
        try:
            self._receiver.close(self.activity)
        except Exception:
            logger.exception("注销 Wi-Fi 广播接收器失败")
        finally:
            self._receiver = None
            self._callback = None
