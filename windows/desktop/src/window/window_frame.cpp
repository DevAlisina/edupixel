#include "window_frame.h"

namespace edupixel {
namespace {
bool ApplyStyle(HWND window, LONG_PTR style) {
    SetLastError(ERROR_SUCCESS);
    const auto previous = SetWindowLongPtrW(window, GWL_STYLE, style);
    if (!previous && GetLastError() != ERROR_SUCCESS) return false;
    return SetWindowPos(window, nullptr, 0, 0, 0, 0,
        SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED) != FALSE;
}
}

bool WindowFrame::Attach(HWND window) {
    if (Active(window)) return true;
    if (window_ || !IsWindow(window)) return false;
    const LONG_PTR style = GetWindowLongPtrW(window, GWL_STYLE);
    if (!(style & WS_CAPTION)) return false;
    // Keep the Win32 resize border, system menu and taskbar identity.
    if (!ApplyStyle(window, (style & ~static_cast<LONG_PTR>(WS_CAPTION)) | WS_THICKFRAME)) {
        ApplyStyle(window, style);
        return false;
    }
    originalStyle_ = style;
    window_ = window;
    return true;
}

void WindowFrame::Detach() {
    if (!window_) return;
    if (IsWindow(window_)) {
        const auto current = GetWindowLongPtrW(window_, GWL_STYLE);
        const LONG_PTR mask = WS_CAPTION | WS_THICKFRAME;
        ApplyStyle(window_, (current & ~mask) | (originalStyle_ & mask));
    }
    Forget();
}

bool WindowFrame::Dispatch(const std::string& method, std::string& result) const {
    if (!window_ || !IsWindow(window_)) return false;
    if (method == "shell.status") {
        result = IsZoomed(window_) ? "maximized" : "normal";
        return true;
    }
    if (method == "shell.minimize") {
        PostMessageW(window_, WM_SYSCOMMAND, SC_MINIMIZE, 0);
    } else if (method == "shell.toggleMaximize") {
        PostMessageW(window_, WM_SYSCOMMAND, IsZoomed(window_) ? SC_RESTORE : SC_MAXIMIZE, 0);
    } else if (method == "shell.close") {
        PostMessageW(window_, WM_CLOSE, 0, 0);
    } else if (method == "shell.drag") {
        POINT cursor{};
        if (!GetCursorPos(&cursor) || !(GetAsyncKeyState(VK_LBUTTON) & 0x8000)) return false;
        if (GetForegroundWindow() != window_) return false;
        ReleaseCapture();
        PostMessageW(window_, WM_NCLBUTTONDOWN, HTCAPTION, MAKELPARAM(cursor.x, cursor.y));
    } else {
        return false;
    }
    result = "ok";
    return true;
}

}  // namespace edupixel
