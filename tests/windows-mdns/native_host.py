"""Run the unmodified x64 Native Image DLL in an x64 host, including on ARM Windows."""
import ctypes as c
from pathlib import Path
import platform
import struct
import sys


def pe_machine(path):
    with path.open("rb") as f:
        if f.read(2) != b"MZ":
            raise RuntimeError(f"Not a PE executable: {path}")
        f.seek(0x3c)
        offset, = struct.unpack("<I", f.read(4))
        f.seek(offset)
        if f.read(4) != b"PE\x00\x00":
            raise RuntimeError(f"Invalid PE signature: {path}")
        return struct.unpack("<H", f.read(2))[0]


def main():
    package = Path(sys.argv[1]).resolve()
    data = Path(sys.argv[2]).resolve()
    dll_path = package / "edupixel.dll"
    host_machine = pe_machine(Path(sys.executable))
    dll_machine = pe_machine(dll_path)
    print(f"Host PE machine={host_machine:#06x}; DLL PE machine={dll_machine:#06x}; "
          f"platform.machine={platform.machine()}", flush=True)
    if host_machine != 0x8664 or dll_machine != 0x8664:
        raise RuntimeError("Expected an x64 host and an x64 DLL (PE machine 0x8664)")
    dll = c.CDLL(str(dll_path))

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
    error = function("edupixel_get_last_error", pointer, pointer, c.c_int)
    isolate, thread = pointer(), pointer()

    code = create(None, c.byref(isolate), c.byref(thread))
    if code != 0:
        raise RuntimeError(f"graal_create_isolate failed: {code}")

    def last_error():
        size = error(thread, None, 0)
        if size <= 0:
            return f"edupixel_get_last_error returned {size}"
        buffer = c.create_string_buffer(size)
        error(thread, buffer, size)
        return buffer.value.decode("utf-8", errors="replace")

    try:
        port = start(thread, str(data).encode("utf-8"), str(package / "public").encode("utf-8"), 0)
        if not 0 < port <= 65535:
            raise RuntimeError(f"edupixel_start failed: {port}: {last_error()}")
        print(f"EDUPIXEL_READY:{port}", flush=True)
        # Parent controls how long the application stays alive by closing stdin.
        sys.stdin.read()
    finally:
        try:
            if running(thread) and stop(thread) != 0:
                raise RuntimeError(f"edupixel_stop failed: {last_error()}")
        finally:
            code = tear_down(thread)
            if code != 0:
                raise RuntimeError(f"graal_tear_down_isolate failed: {code}")


if __name__ == "__main__":
    main()
