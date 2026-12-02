"""Exercise either architecture of the final portable EXE, including restart and SQLite."""
from contextlib import closing
import ctypes
from ctypes import wintypes
import json
import os
from pathlib import Path
import socket
import sqlite3
import subprocess
import sys
import tempfile
import time
from urllib.request import urlopen
import shutil
import xml.etree.ElementTree as ET
from taskbar_test import verify_taskbar

user = ctypes.WinDLL("user32", use_last_error=True)
user.FindWindowW.argtypes = [wintypes.LPCWSTR, wintypes.LPCWSTR]
user.FindWindowW.restype = wintypes.HWND
user.GetDlgItem.argtypes = [wintypes.HWND, ctypes.c_int]
user.GetDlgItem.restype = wintypes.HWND
user.SendMessageW.argtypes = [wintypes.HWND, wintypes.UINT, wintypes.WPARAM, ctypes.c_void_p]
user.SendMessageW.restype = ctypes.c_ssize_t
user.PostMessageW.argtypes = [wintypes.HWND, wintypes.UINT, wintypes.WPARAM, wintypes.LPARAM]
user.PostMessageW.restype = wintypes.BOOL
user.GetWindowRect.argtypes = [wintypes.HWND, ctypes.POINTER(wintypes.RECT)]
user.GetWindowRect.restype = wintypes.BOOL
user.GetClientRect.argtypes = [wintypes.HWND, ctypes.POINTER(wintypes.RECT)]
user.GetClientRect.restype = wintypes.BOOL
user.IsWindowVisible.argtypes = [wintypes.HWND]
user.IsWindowVisible.restype = wintypes.BOOL
user.IsZoomed.argtypes = [wintypes.HWND]
user.IsZoomed.restype = wintypes.BOOL
user.IsWindowEnabled.argtypes = [wintypes.HWND]
user.IsWindowEnabled.restype = wintypes.BOOL
user.GetWindowThreadProcessId.argtypes = [wintypes.HWND, ctypes.POINTER(wintypes.DWORD)]
user.GetWindowThreadProcessId.restype = wintypes.DWORD

def read_control(handle):
    buf = ctypes.create_unicode_buffer(65536)
    user.SendMessageW(handle, 0x000D, len(buf), ctypes.cast(buf, ctypes.c_void_p))
    return buf.value

def bounds(handle):
    rect = wintypes.RECT()
    assert user.GetWindowRect(handle, ctypes.byref(rect))
    return rect.left, rect.top, rect.right, rect.bottom

def wait_for(check, seconds, explanation, process):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise RuntimeError(f"Launcher exited unexpectedly: {process.returncode}")
        result = check()
        if result:
            return result
        time.sleep(0.2)
    raise RuntimeError(explanation)

def answer_confirmation(hwnd, process, accept=True):
    pid = wintypes.DWORD()
    user.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))
    def find():
        dialog = user.FindWindowW("#32770", None)
        if dialog:
            owner = wintypes.DWORD()
            user.GetWindowThreadProcessId(dialog, ctypes.byref(owner))
            if owner.value == pid.value:
                return dialog
    dialog = wait_for(find, 10, "Confirmation dialog missing", process)
    button = user.GetDlgItem(dialog, 6 if accept else 7)
    if not button or not user.PostMessageW(button, 0x00F5, 0, 0):
        raise RuntimeError("Could not answer confirmation")
    wait_for(lambda: not user.IsWindowVisible(dialog), 10, "Confirmation did not close", process) if not accept else None

def verify_crash_cleanup(bootstrap, launcher_window, browser_window, root, health):
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel.OpenProcess.argtypes = [wintypes.DWORD, wintypes.BOOL, wintypes.DWORD]
    kernel.OpenProcess.restype = wintypes.HANDLE
    kernel.TerminateProcess.argtypes = [wintypes.HANDLE, wintypes.UINT]
    kernel.TerminateProcess.restype = wintypes.BOOL
    kernel.WaitForSingleObject.argtypes = [wintypes.HANDLE, wintypes.DWORD]
    kernel.WaitForSingleObject.restype = wintypes.DWORD
    kernel.CloseHandle.argtypes = [wintypes.HANDLE]
    kernel.CloseHandle.restype = wintypes.BOOL

    def open_process(window, access):
        pid = wintypes.DWORD()
        user.GetWindowThreadProcessId(window, ctypes.byref(pid))
        handle = kernel.OpenProcess(access | 0x00100000, False, pid.value)
        if not handle:
            raise ctypes.WinError(ctypes.get_last_error())
        return handle

    launcher = open_process(launcher_window, 0x0001)
    browser = None
    try:
        browser = open_process(browser_window, 0x0001)
        bootstrap.kill()
        bootstrap.wait(10)
        try:
            with (root / "session.lock").open("r+b"):
                raise AssertionError("Session lock released while launcher is running")
        except PermissionError:
            pass
        if not kernel.TerminateProcess(launcher, 1):
            raise ctypes.WinError(ctypes.get_last_error())
        assert kernel.WaitForSingleObject(launcher, 10000) == 0
        assert kernel.WaitForSingleObject(browser, 30000) == 0, "CEF survived launcher termination"
        deadline = time.monotonic() + 30
        while time.monotonic() < deadline:
            try:
                with (root / "session.lock").open("r+b"):
                    if not health():
                        print("Verified bootstrap crash lock retention and server/CEF shutdown on launcher termination")
                        return
            except PermissionError:
                pass
            time.sleep(0.25)
        raise AssertionError("Server or session lock survived launcher termination")
    finally:
        for handle in (launcher, browser):
            if handle:
                if kernel.WaitForSingleObject(handle, 0) == 0x102:
                    kernel.TerminateProcess(handle, 1)
                    kernel.WaitForSingleObject(handle, 10000)
                kernel.CloseHandle(handle)


def verify_visual_styles(executable):
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel.LoadLibraryExW.argtypes = [wintypes.LPCWSTR, wintypes.HANDLE, wintypes.DWORD]
    kernel.LoadLibraryExW.restype = wintypes.HMODULE
    kernel.FindResourceW.argtypes = [wintypes.HMODULE, ctypes.c_void_p, ctypes.c_void_p]
    kernel.FindResourceW.restype = wintypes.HANDLE
    kernel.SizeofResource.argtypes = [wintypes.HMODULE, wintypes.HANDLE]
    kernel.SizeofResource.restype = wintypes.DWORD
    kernel.LoadResource.argtypes = [wintypes.HMODULE, wintypes.HANDLE]
    kernel.LoadResource.restype = wintypes.HANDLE
    kernel.LockResource.argtypes = [wintypes.HANDLE]
    kernel.LockResource.restype = ctypes.c_void_p
    kernel.FreeLibrary.argtypes = [wintypes.HMODULE]
    kernel.FreeLibrary.restype = wintypes.BOOL
    module = kernel.LoadLibraryExW(str(executable), None, 0x00000002)
    if not module:
        raise ctypes.WinError(ctypes.get_last_error())
    try:
        resource = kernel.FindResourceW(module, 1, 24)
        assert resource, "Launcher has no embedded application manifest"
        data = kernel.LockResource(kernel.LoadResource(module, resource))
        size = kernel.SizeofResource(module, resource)
        assert data and size, "Launcher manifest could not be read"
        manifest = ET.fromstring(ctypes.string_at(data, size))
        dependencies = manifest.findall(
            "./a:dependency/a:dependentAssembly/a:assemblyIdentity",
            {"a": "urn:schemas-microsoft-com:asm.v1"})
        assert any(d.get("name") == "Microsoft.Windows.Common-Controls"
                   and d.get("version") == "6.0.0.0" for d in dependencies), "Visual styles dependency missing"
    finally:
        kernel.FreeLibrary(module)


def main():
    with tempfile.TemporaryDirectory(prefix="EduPixel smoke ") as directory:
        installed = "--installed" in sys.argv[2:]
        root = Path(sys.argv[1]).resolve() if installed else Path(directory)
        data_root = Path(os.environ["LOCALAPPDATA"]) / "EduPixel" / "data" if installed else root / "EduPixel-data"
        exe = root / "EduPixel.exe"
        modular = '--modular' in sys.argv[2:]
        if installed:
            pass
        elif modular:
            shutil.copytree(sys.argv[1], root, dirs_exist_ok=True)
        else:
            shutil.copy2(sys.argv[1], exe)
        logs = Path(os.environ["LOCALAPPDATA"]) / "EduPixel" / "logs" if installed else data_root / "logs"
        if modular:
            logs.mkdir(parents=True, exist_ok=True)
            (logs / "launcher.log").write_bytes(b"x" * (2 * 1024 * 1024))
        launcher = (root / "versions" / (root / "current.txt").read_text().strip()
                    / "EduPixelLauncher.exe") if modular else exe
        verify_visual_styles(launcher)
        p = subprocess.Popen([str(exe)], cwd=root)
        hwnd = None
        desktop = '--desktop' in sys.argv[2:]
        taskbar_identity = '--taskbar-identity' in sys.argv[2:]
        crash_lifecycle = '--crash-lifecycle' in sys.argv[2:]
        if crash_lifecycle and (not modular or not desktop or installed):
            raise ValueError("Crash lifecycle test requires a fresh modular portable distribution")
        try:
            def find_window():
                handle = user.FindWindowW("EduPixelPortableJavaLauncher", "EduPixel")
                if handle:
                    pid = wintypes.DWORD()
                    user.GetWindowThreadProcessId(handle, ctypes.byref(pid))
                    if ((modular or pid.value == p.pid) and user.IsWindowVisible(handle)
                            and all(user.GetDlgItem(handle, control) for control in (101, 102, 103, 104, 109, 110, 111, 112, 113))):
                        return handle
                return None
            hwnd = wait_for(find_window, 30, "Launcher window or controls missing", p)
            if taskbar_identity:
                verify_taskbar(hwnd, exe)
            port_box = user.GetDlgItem(hwnd, 104)
            start = user.GetDlgItem(hwnd, 101)
            stop = user.GetDlgItem(hwnd, 102)
            if not all((port_box, start, stop)):
                raise RuntimeError("Missing launcher controls")
            status = user.GetDlgItem(hwnd, 112)
            indicator = user.GetDlgItem(hwnd, 114)
            guide = user.GetDlgItem(hwnd, 109)
            updates = user.GetDlgItem(hwnd, 106) if modular else None
            assert indicator and user.IsWindowVisible(indicator), "Status indicator missing"
            if modular:
                assert updates and user.IsWindowEnabled(updates), "Updates disabled while idle"
            console_button = user.GetDlgItem(hwnd, 111)
            console_window = wait_for(lambda: user.FindWindowW("EduPixelLauncherConsole", None),
                                      10, "Console window missing", p)
            log = user.GetDlgItem(console_window, 105)
            assert log and not user.GetDlgItem(hwnd, 105), "Logs must belong to the separate console"
            assert not user.IsWindowVisible(console_window), "Console must start hidden"
            assert read_control(status) == "سامانه خاموش است"
            buttons = [101, 102, 103] + ([106, 107] if modular else []) + [111, 104]
            positions = [bounds(user.GetDlgItem(hwnd, control)) for control in buttons]
            assert all(r[0] == positions[0][0] and r[2] == positions[0][2] for r in positions)
            assert all(a[3] <= b[1] for a, b in zip(positions, positions[1:])), "Controls overlap or are out of order"
            assert bounds(status)[2] < bounds(indicator)[0], "Status indicator overlaps the title"
            assert bounds(indicator)[2] == bounds(guide)[2], "Status indicator must align with the guide"
            assert bounds(indicator)[2] < positions[0][0], "Status must be left of the controls"

            def verify_console(expected_log):
                assert user.PostMessageW(hwnd, 0x0111, 111, console_button)
                wait_for(lambda: user.IsWindowVisible(console_window), 10, "Console did not open", p)
                assert expected_log in read_control(log), "Console did not retain logs"
                area = wintypes.RECT()
                assert user.GetClientRect(console_window, ctypes.byref(area))
                left, top, right, bottom = bounds(log)
                assert (right - left, bottom - top) == (area.right, area.bottom), "Log must fill console"
                assert user.PostMessageW(console_window, 0x0010, 0, 0)
                wait_for(lambda: not user.IsWindowVisible(console_window), 10, "Console did not close", p)
                assert user.IsWindowVisible(hwnd), "Closing console closed launcher"

            verify_console("Choose a port and press Start.")
            def run_server(crash=False):
                with socket.socket() as sock:
                    sock.bind(("127.0.0.1", 0))
                    port = sock.getsockname()[1]
                if not user.SendMessageW(port_box, 0x000C, 0, ctypes.cast(ctypes.c_wchar_p(str(port)), ctypes.c_void_p)):
                    raise RuntimeError("Could not set port")
                if not user.PostMessageW(hwnd, 0x0111, 101, start): # WM_COMMAND
                    raise RuntimeError("Could not start server")
                wait_for(lambda: not user.IsWindowEnabled(start), 10, "Start remained enabled", p)
                if modular:
                    assert not user.IsWindowEnabled(updates), "Updates enabled during startup"
                def health():
                    try:
                        with urlopen(f"http://127.0.0.1:{port}/api/health", timeout=1) as r:
                            return json.loads(r.read()) == {"status": "ok", "db": "sqlite"}
                    except (OSError, ValueError):
                        return False
                wait_for(health, 100, "Embedded Java server did not become healthy", p)
                wait_for(lambda: user.IsWindowEnabled(user.GetDlgItem(hwnd, 103)), 10, "Ready message absent", p)
                assert read_control(status) == "سامانه در حال اجرا است"
                if modular:
                    assert not user.IsWindowEnabled(updates), "Updates enabled while server is running"
                verify_console("Server started:")
                assert health(), "Closing console interrupted the server"
                with urlopen(f"http://127.0.0.1:{port}/login.html", timeout=5) as r:
                    assert r.status == 200 and len(r.read()) > 100
                if crash:
                    version = root / "versions" / (root / "current.txt").read_text().strip()
                    with socket.socket() as sock:
                        sock.bind(("127.0.0.1", 0))
                        competing_port = sock.getsockname()[1]
                    competing = subprocess.run(
                        [str(version / "runtime/bin/java.exe"), "-jar", str(version / "edupixel.jar"),
                         str(data_root), str(version / "public"), str(competing_port)],
                        input=b"", capture_output=True, timeout=30)
                    assert competing.returncode != 0, "Second server opened the same data directory"
                    assert b"School data is in use" in competing.stderr, competing.stderr
                    assert health(), "Existing server failed during lock contention"
                if desktop:
                    def open_ui():
                        button = user.GetDlgItem(hwnd, 103)
                        wait_for(lambda: user.IsWindowEnabled(button), 30, "Open button disabled", p)
                        if not user.PostMessageW(hwnd, 0x0111, 103, button):
                            raise RuntimeError("Could not open CEF")
                        def ready():
                            handle = user.FindWindowW(None, "EduPixel Desktop - Ready")
                            if handle and user.IsWindowVisible(handle):
                                pid = wintypes.DWORD()
                                user.GetWindowThreadProcessId(handle, ctypes.byref(pid))
                                if pid.value != p.pid:
                                    return handle
                        handle = wait_for(ready, 90, "CEF window did not load the app", p)
                        if modular:
                            wait_for(lambda: user.IsZoomed(handle), 10, "CEF main window is not maximized", p)
                        if taskbar_identity:
                            verify_taskbar(handle, exe)
                        return handle
                    browser = open_ui()
                    if crash:
                        verify_crash_cleanup(p, hwnd, browser, root, health)
                        return
                    user.PostMessageW(browser, 0x0010, 0, 0)
                    wait_for(lambda: not user.FindWindowW(None, "EduPixel Desktop - Ready"),
                             30, "CEF window did not close", p)
                    assert health(), "Closing desktop must not stop server"
                    browser = open_ui()
                    print("Verified embedded CEF load, independent close and reopen")
                if not user.PostMessageW(hwnd, 0x0111, 102, stop):
                    raise RuntimeError("Could not stop server")
                answer_confirmation(hwnd, p, False)
                assert health(), "Cancelled stop interrupted server"
                user.PostMessageW(hwnd, 0x0111, 102, stop)
                answer_confirmation(hwnd, p)
                wait_for(lambda: user.IsWindowEnabled(start), 40, "Server did not stop", p)
                assert read_control(status) == "سامانه متوقف شد"
                if modular:
                    assert user.IsWindowEnabled(updates), "Updates disabled after stopping"
                if desktop and user.FindWindowW(None, "EduPixel Desktop - Ready"):
                    raise RuntimeError("CEF still running after server stop")
                if health():
                    raise RuntimeError("Server still running after Stop")
                db = data_root / "school.db"
                if not db.is_file():
                    raise RuntimeError("Persistent database not created")
                # SQLite connection context managers do not close file handles.
                # Close explicitly before Windows removes the temporary directory.
                with closing(sqlite3.connect(db)) as conn:
                    assert conn.execute("PRAGMA integrity_check").fetchone()[0] == "ok"
                print(f"Verified start, health, UI, stop and database on port {port}")
            run_server()
            run_server()
            if crash_lifecycle:
                assert (logs / "launcher.log.1").is_file(), "Launcher log did not rotate"
                assert "Starting" in (logs / "launcher.log").read_text(encoding="utf-8")
                run_server(crash=True)
                return
            user.PostMessageW(hwnd, 0x0010, 0, 0) # WM_CLOSE
            answer_confirmation(hwnd, p)
            if p.wait(15) != 0:
                raise RuntimeError("Launcher closed with failure")
            if modular:
                assert (logs / "launcher.log.1").is_file(), "Launcher log did not rotate"
                assert "Starting" in (logs / "launcher.log").read_text(encoding="utf-8"), "Persistent launcher log missing"
        except Exception:
            if hwnd:
                console = user.FindWindowW("EduPixelLauncherConsole", None)
                log = user.GetDlgItem(console, 105) if console else None
                if log:
                    print("Launcher log:\n" + read_control(log))
            cef_log = logs / "cef.log" if modular else data_root / "cef-debug.log"
            if cef_log.is_file():
                print("CEF log:\n" + cef_log.read_text(encoding="utf-8", errors="replace")[-30000:])
            raise
        finally:
            if p.poll() is None:
                if hwnd:
                    user.PostMessageW(hwnd, 0x0010, 0, 0)
                try:
                    p.wait(40)
                except subprocess.TimeoutExpired:
                    p.kill()
                    p.wait()

if __name__ == "__main__":
    main()
