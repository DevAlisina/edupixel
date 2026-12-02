"""Exercise the sandboxed CEF bridge against a disposable loopback origin."""

import ctypes
from ctypes import wintypes
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import threading
import time
from urllib.parse import urlsplit


HOME = """<!doctype html><meta charset="utf-8">
<link rel="stylesheet" href="/overlay-scrollbar.css">
<script src="/overlay-scrollbar.js"></script><script>
async function testOverlayScrollbars() {
    const settle = () => new Promise(resolve =>
        requestAnimationFrame(() => requestAnimationFrame(() => requestAnimationFrame(resolve))));
    const scroller = document.createElement('div');
    scroller.setAttribute('data-overlay-scroll', '');
    scroller.dir = 'rtl';
    scroller.style.cssText = 'position:fixed;left:20px;top:20px;width:200px;height:120px;overflow:auto';
    const content = document.createElement('div');
    content.style.cssText = 'width:500px;height:500px';
    scroller.append(content);
    document.body.append(scroller);
    const controller = OverlayScrollbar.observe();
    try {
        await settle();
        const nativeHidden = () => scroller.hasAttribute('data-overlay-scroll-native');
        if (!matchMedia('(any-pointer: fine)').matches || matchMedia('(forced-colors: active)').matches)
            return !nativeHidden();
        const bar = scroller.querySelector('[data-overlay-scrollbar="vertical"]');
        const horizontal = scroller.querySelector('[data-overlay-scrollbar="horizontal"]');
        if (!nativeHidden() || !bar || !horizontal || bar.hidden || horizontal.hidden ||
            scroller.clientWidth !== 200 || scroller.clientHeight !== 120 ||
            Math.abs(bar.getBoundingClientRect().left - scroller.getBoundingClientRect().left) > 1)
            return false;
        scroller.scrollTop = 100;
        scroller.scrollLeft = -100;
        await settle();
        if (+bar.getAttribute('aria-valuenow') <= 0 || +horizontal.getAttribute('aria-valuenow') <= 0)
            return false;
        bar.dispatchEvent(new KeyboardEvent('keydown', {key:'End', bubbles:true, cancelable:true}));
        await settle();
        if (scroller.scrollTop !== 380) return false;
        scroller.dir = 'ltr';
        await settle();
        if (Math.abs(bar.getBoundingClientRect().right - scroller.getBoundingClientRect().right) > 1)
            return false;
        content.style.cssText = 'width:50px;height:50px';
        await settle();
        if (!bar.hidden || !horizontal.hidden) return false;
        controller.destroy();
        return !nativeHidden() && !scroller.querySelector('[data-overlay-scrollbar]');
    } finally {
        controller.destroy();
        scroller.remove();
    }
}

window.addEventListener('DOMContentLoaded', async () => {
    const result = {};
    try {
        result.overlayScrollbars = await testOverlayScrollbars();
        const host = window.EduPixel?.host;
        result.hostContract = host?.version === 1 && !window.EduPixel.pdf;
        result.inactive = !document.querySelector('[data-edupixel-shell]');
        try { await host.connect({version:999, onCommand:() => {}}); result.versionRejected = false; }
        catch { result.versionRejected = true; }
        const connection = await host.connect({version:1, onCommand:() => {}, onSearch:() => []});
        const ack = await connection.update({profile:{name:'Test',username:'test'}, menus:[],
            searchScopes:[{id:'all',label:'All'}],searchEnabled:true});
        result.connected = ack.profile && ack.search && !document.querySelector('[data-edupixel-shell]');
        const dialog = document.createElement('dialog');
        dialog.textContent = 'Modal isolation'; document.body.append(dialog); dialog.showModal();
        const style = document.createElement('style');
        style.textContent = 'dialog::backdrop { background: rgba(22, 41, 65, .37); }';
        document.head.append(style);
        const nested = document.createElement('dialog');
        dialog.append(nested); nested.showModal();
        await connection.update({theme:'dark'});
        nested.close();
        result.invalidBackdrop = await new Promise(resolve => window.edupixelNativeQuery({
            request:JSON.stringify({method:'shell.modal',version:1,blocked:true,backdrop:[0,0,0,256]}),
            persistent:false,onSuccess:() => resolve(false),
            onFailure:(code,message) => resolve(code===400 && message==='INVALID_MODAL_BACKDROP')
        }));
        const modalAck = await connection.update({theme:'dark'});
        result.modalIsolation = modalAck.profile && modalAck.search && dialog.open;
        const geometry = await (await fetch('/window-state')).json();
        result.maximizedWorkArea = geometry.maximizedWorkArea;
        result.separateViews = geometry.separateViews;
        result.roundedNativeFrame = geometry.roundedNativeFrame;
        result.flatMaximizedFrame = geometry.flatMaximizedFrame;
        dialog.close();
        dialog.show();
        await connection.update({theme:'light'});
        dialog.close();
        result.preference = ['system','light','dark'].includes(await host.preferences.get('theme'));
        result.windowCommandExcluded = await new Promise(resolve => window.edupixelNativeQuery({
            request:JSON.stringify({method:'shell.close',version:1}),persistent:false,
            onSuccess:() => resolve(false),onFailure:code => resolve(code===400)
        }));
        await connection.disconnect();
        try { await connection.update({profile:{name:'Test'}}); result.detached = false; }
        catch { result.detached = true; }
    } catch (error) { result.error = String(error); }
    sessionStorage.setItem('shell-test', JSON.stringify(result));
    location.replace('/reports/results.html');
});
</script>"""

REPORT = """<!doctype html><meta charset="utf-8"><script>
window.addEventListener('DOMContentLoaded', async () => {
    const result = JSON.parse(sessionStorage.getItem('shell-test') || '{}');
    try {
        result.binding = typeof window.EduPixel?.pdf?.export === 'function';
        if (!result.binding) throw new Error('Missing native bridge');
        async function rejectOptions(options) {
            try {
                await window.EduPixel.pdf.export(options);
                return false;
            } catch (error) {
                return error.code === 400 && error.message === 'INVALID_PDF_OPTIONS';
            }
        }
        result.invalidSize = await rejectOptions({pageSize:'invalid', orientation:'landscape'});
        result.invalidOrientation = await rejectOptions({pageSize:'A4', orientation:'invalid'});
        result.invalidMethod = await new Promise(resolve => window.edupixelNativeQuery({
            request:JSON.stringify({method:'unknown',options:{}}),
            persistent:false,
            onSuccess:() => resolve(false),
            onFailure:(code,message) => resolve(code === 400 && message === 'INVALID_REQUEST')
        }));
        const iframe = document.createElement('iframe');
        const loaded = new Promise(resolve => iframe.addEventListener('load', resolve, {once:true}));
        iframe.src = '/reports/summary.html';
        document.body.append(iframe);
        await loaded;
        result.iframeExcluded = !iframe.contentWindow.EduPixel && !iframe.contentWindow.edupixelNativeQuery;
    } catch (error) {
        result.error = String(error);
    }
    await fetch('/result', {method:'POST', body:JSON.stringify(result)});
});
</script><body>Bridge smoke test</body>"""


def close_windows(pid):
    user = ctypes.WinDLL("user32", use_last_error=True)
    callback_type = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)
    user.EnumWindows.argtypes = [callback_type, wintypes.LPARAM]
    user.GetWindowThreadProcessId.argtypes = [wintypes.HWND, ctypes.POINTER(wintypes.DWORD)]
    user.PostMessageW.argtypes = [wintypes.HWND, wintypes.UINT, wintypes.WPARAM, wintypes.LPARAM]
    user.IsWindowVisible.argtypes = [wintypes.HWND]

    @callback_type
    def close(hwnd, _):
        owner = wintypes.DWORD()
        user.GetWindowThreadProcessId(hwnd, ctypes.byref(owner))
        if owner.value == pid and user.IsWindowVisible(hwnd):
            user.PostMessageW(hwnd, 0x0010, 0, 0)
        return True

    user.EnumWindows(close, 0)


def window_state(pid):
    user = ctypes.WinDLL("user32", use_last_error=True)
    cb_type = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)
    user.EnumWindows.argtypes = [cb_type, wintypes.LPARAM]
    user.EnumChildWindows.argtypes = [wintypes.HWND, cb_type, wintypes.LPARAM]
    user.GetWindowThreadProcessId.argtypes = [wintypes.HWND, ctypes.POINTER(wintypes.DWORD)]
    user.GetClassNameW.argtypes = [wintypes.HWND, wintypes.LPWSTR, ctypes.c_int]
    user.IsZoomed.argtypes = [wintypes.HWND]
    user.GetWindowRect.argtypes = [wintypes.HWND, ctypes.POINTER(wintypes.RECT)]
    user.MonitorFromWindow.argtypes = [wintypes.HWND, wintypes.DWORD]
    user.MonitorFromWindow.restype = wintypes.HANDLE
    user.GetParent.argtypes = [wintypes.HWND]
    user.GetParent.restype = wintypes.HWND
    user.IsWindowVisible.argtypes = [wintypes.HWND]

    class MonitorInfo(ctypes.Structure):
        _fields_ = [("cbSize", wintypes.DWORD), ("rcMonitor", wintypes.RECT),
                    ("rcWork", wintypes.RECT), ("dwFlags", wintypes.DWORD)]
    user.GetMonitorInfoW.argtypes = [wintypes.HANDLE, ctypes.POINTER(MonitorInfo)]
    gdi = ctypes.WinDLL("gdi32", use_last_error=True)
    user.GetWindowRgn.argtypes = [wintypes.HWND, wintypes.HANDLE]
    user.ShowWindowAsync.argtypes = [wintypes.HWND, ctypes.c_int]
    user.FindWindowW.argtypes = [wintypes.LPCWSTR, wintypes.LPCWSTR]
    user.FindWindowW.restype = wintypes.HWND
    user.GetWindow.argtypes = [wintypes.HWND, wintypes.UINT]
    user.GetWindow.restype = wintypes.HWND
    gdi.CreateRectRgn.argtypes = [ctypes.c_int] * 4
    gdi.CreateRectRgn.restype = wintypes.HANDLE
    gdi.PtInRegion.argtypes = [wintypes.HANDLE, ctypes.c_int, ctypes.c_int]
    gdi.DeleteObject.argtypes = [wintypes.HANDLE]
    state = {"maximizedWorkArea": False, "separateViews": False,
             "roundedNativeFrame": False, "flatMaximizedFrame": False}

    def frame_shape(hwnd, rounded):
        shadow = user.FindWindowW("EduPixelDesktopShadow", None)
        shadow_visible = bool(shadow and user.GetWindow(shadow, 4) == hwnd and user.IsWindowVisible(shadow))
        region = gdi.CreateRectRgn(0, 0, 0, 0)
        if not region:
            return False
        try:
            kind = user.GetWindowRgn(hwnd, region)
            if not rounded:
                return bool(user.IsZoomed(hwnd) and not kind and not shadow_visible)
            bounds = wintypes.RECT()
            if not kind or not user.GetWindowRect(hwnd, ctypes.byref(bounds)):
                return False
            width, height = bounds.right - bounds.left, bounds.bottom - bounds.top
            corners = [(0, 0), (width - 1, 0), (0, height - 1), (width - 1, height - 1)]
            return (not user.IsZoomed(hwnd) and shadow_visible
                    and bool(gdi.PtInRegion(region, width // 2, height // 2))
                    and not any(gdi.PtInRegion(region, x, y) for x, y in corners))
        finally:
            gdi.DeleteObject(region)

    def wait_for_shape(hwnd, rounded):
        deadline = time.monotonic() + 5
        while time.monotonic() < deadline:
            if frame_shape(hwnd, rounded):
                return True
            time.sleep(0.05)
        return False

    @cb_type
    def window(hwnd, _):
        owner = wintypes.DWORD()
        user.GetWindowThreadProcessId(hwnd, ctypes.byref(owner))
        name = ctypes.create_unicode_buffer(128)
        user.GetClassNameW(hwnd, name, len(name))
        if owner.value != pid or name.value != "EduPixelDesktopFrame":
            return True
        rect = wintypes.RECT()
        monitor = MonitorInfo()
        monitor.cbSize = ctypes.sizeof(monitor)
        if user.GetWindowRect(hwnd, ctypes.byref(rect)) and user.GetMonitorInfoW(
                user.MonitorFromWindow(hwnd, 2), ctypes.byref(monitor)):
            values = lambda r: (r.left, r.top, r.right, r.bottom)
            state["maximizedWorkArea"] = bool(user.IsZoomed(hwnd)) and values(rect) == values(monitor.rcWork)
        children = []

        @cb_type
        def child(ch, _):
            if user.GetParent(ch) == hwnd and user.IsWindowVisible(ch):
                children.append(ch)
            return True

        user.EnumChildWindows(hwnd, child, 0)
        state["separateViews"] = len(children) >= 2
        if state["maximizedWorkArea"]:
            try:
                user.ShowWindowAsync(hwnd, 9)  # SW_RESTORE
                state["roundedNativeFrame"] = wait_for_shape(hwnd, True)
            finally:
                user.ShowWindowAsync(hwnd, 3)  # SW_MAXIMIZE
                state["flatMaximizedFrame"] = wait_for_shape(hwnd, False)
        return False

    user.EnumWindows(window, 0)
    return state


def main():
    ctypes.WinDLL("user32").SetProcessDPIAware()
    host = Path(sys.argv[1]).resolve()
    done = threading.Event()
    result = {}

    class Handler(BaseHTTPRequestHandler):
        def do_GET(self):
            path = urlsplit(self.path).path
            if path in ("/overlay-scrollbar.js", "/overlay-scrollbar.css"):
                content = (Path(__file__).resolve().parents[1] / "public" / path[1:]).read_bytes()
                self.send_response(200)
                self.send_header("Content-Type", "text/css" if path.endswith(".css") else "text/javascript")
                self.send_header("Content-Length", str(len(content)))
                self.end_headers()
                self.wfile.write(content)
                return
            if path == "/window-state":
                content = json.dumps(window_state(proc.pid)).encode()
                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(content)))
                self.end_headers()
                self.wfile.write(content)
                return
            if path == "/":
                body = HOME
            elif path == "/reports/results.html":
                body = REPORT
            elif path == "/reports/summary.html":
                body = "<!doctype html><title>Child frame</title>"
            else:
                self.send_error(404)
                return
            content = body.encode()
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(content)))
            self.end_headers()
            self.wfile.write(content)

        def do_POST(self):
            if self.path != "/result":
                self.send_error(404)
                return
            result.update(json.loads(self.rfile.read(int(self.headers["Content-Length"]))))
            self.send_response(204)
            self.end_headers()
            done.set()

        def log_message(self, *_):
            pass

    with tempfile.TemporaryDirectory(prefix="EduPixel PDF bridge ") as directory:
        log = Path(directory) / "cef.log"
        with ThreadingHTTPServer(("127.0.0.1", 0), Handler) as server:
            thread = threading.Thread(target=server.serve_forever, daemon=True)
            thread.start()
            port = server.server_address[1]
            proc = subprocess.Popen([
                str(host), f"--edupixel-url=http://127.0.0.1:{port}/",
                f"--edupixel-parent-pid={os.getpid()}", f"--edupixel-log={log}",
            ], cwd=host.parent)
            try:
                deadline = time.monotonic() + 60
                while not done.wait(0.25):
                    if proc.poll() is not None or time.monotonic() >= deadline:
                        raise RuntimeError("CEF did not report the PDF bridge smoke result")
                expected = dict(binding=True, invalidSize=True, invalidOrientation=True,
                                invalidMethod=True, iframeExcluded=True, hostContract=True, inactive=True,
                                versionRejected=True, connected=True, detached=True, modalIsolation=True, invalidBackdrop=True,
                                preference=True, windowCommandExcluded=True, maximizedWorkArea=True, separateViews=True,
                                roundedNativeFrame=True, flatMaximizedFrame=True, overlayScrollbars=True)
                assert result == expected, result
                print("Verified desktop host contract and sandboxed PDF bridge, route restriction, IPC and validation")
            except Exception:
                if log.is_file():
                    print(log.read_text(encoding="utf-8", errors="replace"))
                raise
            finally:
                close_windows(proc.pid)
                try:
                    proc.wait(timeout=20)
                except subprocess.TimeoutExpired:
                    subprocess.run(["taskkill", "/PID", str(proc.pid), "/T", "/F"],
                                   check=False, capture_output=True, timeout=15)
                    proc.wait(timeout=10)
                server.shutdown()
                thread.join(timeout=5)
            assert proc.returncode == 0, f"CEF exited with {proc.returncode}"


if __name__ == "__main__":
    main()
