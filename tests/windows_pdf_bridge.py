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


HOME = """<!doctype html><meta charset="utf-8"><script>
window.addEventListener('DOMContentLoaded', async () => {
    const result = {};
    try {
        const host = window.EduPixel?.host;
        result.hostContract = host?.version === 1 && !window.EduPixel.pdf;
        result.inactive = !document.querySelector('[data-edupixel-shell]');
        try { await host.connect({version:999, onCommand:() => {}}); result.versionRejected = false; }
        catch { result.versionRejected = true; }
        const connection = await host.connect({version:1, onCommand:() => {}, onSearch:() => []});
        const ack = await connection.update({profile:{name:'Test',username:'test'}, menus:[],
            searchScopes:[{id:'all',label:'All'}],searchEnabled:true});
        result.connected = ack.profile && ack.search && !!document.querySelector('[data-edupixel-shell]');
        await connection.disconnect();
        result.detached = !document.querySelector('[data-edupixel-shell]');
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


def main():
    host = Path(sys.argv[1]).resolve()
    done = threading.Event()
    result = {}

    class Handler(BaseHTTPRequestHandler):
        def do_GET(self):
            path = urlsplit(self.path).path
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
                                versionRejected=True, connected=True, detached=True)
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
