import asyncio
import logging
import os
import sys
import time
from pathlib import Path

import flet as ft

from core.android_platform import AndroidPlatformAdapter, is_android_runtime
from core.android_scanner import AndroidWiFiScanner
from core.scanner import ScannerState


storage_dir = Path(os.getenv("FLET_APP_STORAGE_DATA") or Path.cwd())
log_dir = storage_dir / "log"
log_dir.mkdir(parents=True, exist_ok=True)
logging.basicConfig(
    filename=log_dir / "wifi_scanner.log",
    level=logging.INFO,
    format="%(asctime)s %(levelname)s %(name)s %(message)s",
    encoding="utf-8",
)
logging.getLogger().addHandler(logging.StreamHandler(sys.stderr))
logger = logging.getLogger(__name__)


async def main(page: ft.Page):
    page.title = "Wi-Fi 真机扫描验证"
    page.theme_mode = ft.ThemeMode.LIGHT
    page.padding = 16

    state_text = ft.Text("正在初始化...", size=16, weight=ft.FontWeight.BOLD)
    detail_text = ft.Text("仅使用 Android 真实扫描，不会自动切换模拟数据。", selectable=True)
    stats_text = ft.Text("扫描请求: 0 | AP: 0 | 耗时: -- | 间隔: --")
    batch_text = ft.Text("尚未收到新扫描批次", selectable=True)
    ap_list = ft.ListView(expand=True, spacing=6)
    running = True
    scanner = None
    init_error = ""

    if is_android_runtime():
        try:
            scanner = AndroidWiFiScanner(AndroidPlatformAdapter())
            await asyncio.to_thread(scanner.initialize)
            state_text.value = "扫描器已就绪"
            logger.info("Android Wi-Fi 扫描器初始化成功")
        except Exception as exc:
            init_error = str(exc)
            logger.exception("Android Wi-Fi 扫描器初始化失败")
            state_text.value = "初始化失败"
            detail_text.value = init_error
    else:
        state_text.value = "桌面环境：原生扫描不可用"
        detail_text.value = "第一阶段用于 Android 真机验证；桌面模拟器将在建库阶段接入。"

    def refresh_status():
        if scanner is None:
            return
        status = scanner.get_status()
        state_text.value = status.state.value
        detail_text.value = init_error or status.last_error or "广播监听中；点击按钮主动请求一次扫描。"
        interval = f"{status.last_interval_ms} ms" if status.last_interval_ms else "--"
        stats_text.value = (
            f"扫描请求: {status.request_count} | AP: {status.ap_count} | "
            f"耗时: {status.last_duration_ms} ms | 间隔: {interval}"
        )

    async def request_scan(e):
        if scanner is None:
            return
        accepted = await asyncio.to_thread(scanner.start_scan)
        if accepted:
            state_text.value = ScannerState.SCANNING.value
            detail_text.value = "扫描请求已接受，正在等待系统广播..."
        refresh_status()
        page.update()

    async def check_environment(e):
        if scanner is None:
            return
        await asyncio.to_thread(scanner.start_scan)
        refresh_status()
        page.update()

    async def poll_results():
        while running:
            if scanner is not None:
                batch = await asyncio.to_thread(scanner.get_latest_batch)
                if batch is not None:
                    batch_text.value = (
                        f"批次: {batch.batch_id}\n扫描时间戳: {batch.scan_timestamp} μs\n"
                        f"接收时间: {time.strftime('%H:%M:%S', time.localtime(batch.received_at))}"
                    )
                    ap_list.controls.clear()
                    for ap in sorted(batch.aps, key=lambda item: item.rssi, reverse=True):
                        ap_list.controls.append(
                            ft.Card(
                                content=ft.Container(
                                    padding=10,
                                    content=ft.Column([
                                        ft.Text(f"{ap.ssid or '(隐藏 SSID)'}  {ap.rssi} dBm"),
                                        ft.Text(ap.bssid, selectable=True, size=12),
                                        ft.Text(
                                            f"{ap.frequency} MHz | 时间戳 {ap.timestamp}",
                                            size=11,
                                            color=ft.Colors.BLUE_GREY_600,
                                        ),
                                    ], spacing=3),
                                )
                            )
                        )
                refresh_status()
                page.update()
            await asyncio.sleep(0.25)

    def on_disconnect(e):
        nonlocal running
        running = False
        if scanner is not None:
            scanner.close()

    page.on_disconnect = on_disconnect
    page.add(
        ft.Text("Android Wi-Fi 原生扫描验证", size=22, weight=ft.FontWeight.BOLD),
        state_text,
        detail_text,
        stats_text,
        ft.Row([
            ft.Button("请求一次扫描", icon=ft.Icons.WIFI_FIND, on_click=request_scan),
            ft.OutlinedButton("检查权限/状态", icon=ft.Icons.REFRESH, on_click=check_environment),
        ], wrap=True),
        batch_text,
        ft.Text("实时 AP 列表", weight=ft.FontWeight.BOLD),
        ap_list,
    )
    page.run_task(poll_results)


if __name__ == "__main__":
    ft.run(main)
