"""Read the taskbar metadata Windows Explorer uses for grouping and pinning."""
import ctypes
from ctypes import wintypes
import os
from uuid import UUID


class PropertyKey(ctypes.Structure):
    _fields_ = [("fmtid", ctypes.c_ubyte * 16), ("pid", wintypes.DWORD)]


class PropVariant(ctypes.Structure):
    _fields_ = [("vt", wintypes.USHORT), ("reserved", wintypes.USHORT * 3),
                ("value", ctypes.c_void_p * 2)]


def verify_taskbar(hwnd, entry_point):
    ole = ctypes.WinDLL("ole32")
    ole.CoInitializeEx.argtypes = [ctypes.c_void_p, wintypes.DWORD]
    ole.CoInitializeEx.restype = ctypes.HRESULT
    ole.CoUninitialize.restype = None
    ole.PropVariantClear.argtypes = [ctypes.POINTER(PropVariant)]
    shell = ctypes.WinDLL("shell32")
    shell.SHGetPropertyStoreForWindow.argtypes = [
        wintypes.HWND, ctypes.c_void_p, ctypes.POINTER(ctypes.c_void_p)]
    shell.SHGetPropertyStoreForWindow.restype = ctypes.HRESULT
    iid = (ctypes.c_ubyte * 16).from_buffer_copy(
        UUID("886d8eeb-8cf2-4446-8d02-cdba1dbdcf99").bytes_le)
    fmtid = (ctypes.c_ubyte * 16).from_buffer_copy(
        UUID("9f4c2855-9f79-4b39-a8d0-e1d42de1d5f3").bytes_le)
    result = ole.CoInitializeEx(None, 2)
    assert result >= 0, f"COM initialization failed: {result:#x}"
    try:
        store = ctypes.c_void_p()
        result = shell.SHGetPropertyStoreForWindow(hwnd, ctypes.byref(iid), ctypes.byref(store))
        assert result >= 0 and store.value, f"Window property store unavailable: {result:#x}"
        vtable = ctypes.cast(store, ctypes.POINTER(ctypes.POINTER(ctypes.c_void_p))).contents
        release = ctypes.WINFUNCTYPE(wintypes.ULONG, ctypes.c_void_p)(vtable[2])
        get_value = ctypes.WINFUNCTYPE(ctypes.HRESULT, ctypes.c_void_p,
                                      ctypes.POINTER(PropertyKey),
                                      ctypes.POINTER(PropVariant))(vtable[5])
        try:
            expected = {2: f'"{entry_point}"', 3: f"{entry_point},-101",
                        4: "EduPixel", 5: "EduPixel.EduPixel"}
            for pid, target in expected.items():
                value = PropVariant()
                try:
                    result = get_value(store, ctypes.byref(PropertyKey(fmtid, pid)), ctypes.byref(value))
                    assert result >= 0 and value.vt == 31 and value.value[0], (pid, result, value.vt)
                    actual = ctypes.wstring_at(value.value[0])
                    if pid in (2, 3):
                        assert os.path.normcase(actual) == os.path.normcase(target), (pid, actual, target)
                    else:
                        assert actual == target, (pid, actual, target)
                finally:
                    ole.PropVariantClear(ctypes.byref(value))
        finally:
            release(store)
    finally:
        ole.CoUninitialize()
    print(f"Verified taskbar group and fixed relaunch target for window {hwnd}")
