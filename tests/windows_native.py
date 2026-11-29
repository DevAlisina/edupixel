"""Load the packaged DLL from a host process and exercise its C ABI."""
import ctypes as c
import http.cookiejar
import json
import os
from pathlib import Path
import sys
import tempfile
import time
import uuid
from urllib.request import HTTPCookieProcessor, Request, build_opener, urlopen


def verify_mdns(start, stop, running, thread, data, assets, port, last_error):
    # Configure through the normal API while still bound to localhost.
    # Do not supply Graal isolate arguments: the DLL must carry its own
    # runtime defaults for existing launchers using graal_create_isolate(NULL).
    cookies = http.cookiejar.CookieJar()
    opener = build_opener(HTTPCookieProcessor(cookies))

    def api(path, body=None, method=None):
        encoded = None if body is None else json.dumps(body).encode("utf-8")
        request = Request(f"http://127.0.0.1:{port}/api/{path}", data=encoded,
                          headers={"Content-Type": "application/json"}, method=method)
        with opener.open(request, timeout=15) as response:
            return json.load(response)

    password = "Smoke-" + uuid.uuid4().hex
    api("auth/login", {"username": "admin", "password": "admin"})
    api("auth/password", {"password": password})
    name = "edupixel-ci-" + uuid.uuid4().hex[:12]
    api("technical-settings", {"all_interfaces": True, "mdns_name": name}, "PUT")

    assert stop(thread) == 0, last_error()
    assert running(thread) == 0
    port = start(thread, data, assets, 0)
    assert port > 0, last_error()
    api("auth/login", {"username": "admin", "password": password})
    deadline = time.monotonic() + 25
    while True:
        runtime = api("technical-settings")["mdns_runtime"]
        if runtime["state"] == "announced" or runtime["state"] == "failed" or time.monotonic() >= deadline:
            break
        time.sleep(0.5)
    print("mDNS runtime:", json.dumps(runtime, ensure_ascii=True), flush=True)
    assert runtime["state"] == "announced", runtime
    assert any(endpoint["state"] == "announced" for endpoint in runtime["endpoints"]), runtime
    # A successful publication state is a regression check, not proof of
    # packet delivery to another physical machine.
    print("PASS: JmDNS announced using the default Windows DLL isolate")


def main():
    # Keep the initial test server local even if the runner defines this.
    os.environ.pop("EDUPIXEL_BIND", None)
    os.environ.pop("EDUPIXEL_SECURE_COOKIE", None)
    package = Path(sys.argv[1]).resolve()
    dll = c.CDLL(str(package / "edupixel.dll"))

    def function(name, *args):
        export = getattr(dll, name)
        export.argtypes = args
        export.restype = c.c_int
        return export

    pointer = c.c_void_p
    create = function("graal_create_isolate", pointer, c.POINTER(pointer), c.POINTER(pointer))
    tear_down = function("graal_tear_down_isolate", pointer)
    start = function("edupixel_start", pointer, c.c_char_p, c.c_char_p, c.c_int)
    stop = function("edupixel_stop", pointer)
    running = function("edupixel_is_running", pointer)
    port_of = function("edupixel_get_port", pointer)
    error = function("edupixel_get_last_error", pointer, pointer, c.c_int)
    version = function("edupixel_api_version", pointer)

    isolate, thread = pointer(), pointer()
    assert create(None, c.byref(isolate), c.byref(thread)) == 0

    def last_error():
        size = error(thread, None, 0)
        assert size > 0
        buffer = c.create_string_buffer(size)
        assert error(thread, buffer, size) == size
        return buffer.value.decode("utf-8")

    # Keep the directory until after the isolate releases the SQLite DLL.
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as directory:
        try:
            data = directory.encode("utf-8")
            assets = str(package / "public").encode("utf-8")
            assert version(thread) == 1
            assert running(thread) == 0 and port_of(thread) == 0
            assert start(thread, data, assets, -1) == -1
            assert "Invalid port" in last_error()
            port = start(thread, data, assets, 0)
            assert 0 < port <= 65535, last_error()
            assert running(thread) == 1 and port_of(thread) == port
            assert last_error() == ""
            with urlopen(f"http://127.0.0.1:{port}/api/health", timeout=10) as response:
                assert json.load(response) == {"status": "ok", "db": "sqlite"}
            assert (Path(directory) / "school.db").is_file()
            verify_mdns(start, stop, running, thread, data, assets, port, last_error)
            assert stop(thread) == 0, last_error()
            assert running(thread) == 0 and port_of(thread) == 0
        finally:
            if running(thread):
                stop(thread)
            assert tear_down(thread) == 0
    print("PASS: Windows DLL ABI, SQLite initialization and HTTP")


if __name__ == "__main__":
    main()
