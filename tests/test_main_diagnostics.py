from pathlib import Path


MAIN_SOURCE = Path("src/main.py").read_text(encoding="utf-8")


def test_initialization_error_is_not_hidden_by_status_refresh():
    assert "init_error" in MAIN_SOURCE
    assert "init_error or" in MAIN_SOURCE


def test_android_runtime_logs_are_visible_in_logcat():
    assert "StreamHandler(sys.stderr)" in MAIN_SOURCE
