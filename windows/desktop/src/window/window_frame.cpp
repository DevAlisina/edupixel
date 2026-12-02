#include "window_frame.h"
#include <windowsx.h>
#include <dwmapi.h>
#include <algorithm>

namespace edupixel {
bool WindowFrame::Create(const wchar_t* title, const RECT& bounds) {
    WNDCLASSW wc{};
    wc.lpfnWndProc = Proc;
    wc.style = CS_DROPSHADOW;
    wc.hInstance = GetModuleHandleW(nullptr);
    wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    wc.hbrBackground = reinterpret_cast<HBRUSH>(COLOR_WINDOW + 1);
    wc.lpszClassName = L"EduPixelDesktopFrame";
    if (!RegisterClassW(&wc) && GetLastError() != ERROR_CLASS_ALREADY_EXISTS) return false;
    window_ = CreateWindowExW(0, wc.lpszClassName, title, WS_OVERLAPPEDWINDOW | WS_CLIPCHILDREN,
        bounds.left, bounds.top, bounds.right - bounds.left, bounds.bottom - bounds.top,
        nullptr, nullptr, wc.hInstance, this);
    return window_ != nullptr;
}
void WindowFrame::SetContent(HWND content) { content_ = content; Layout(); }
void WindowFrame::SetShell(HWND shell) { shell_ = shell; Layout(); }
int WindowFrame::ResizeInset() const {
    return active_ && !FlushToMonitor() ? std::max(4, GetSystemMetrics(SM_CXSIZEFRAME)) : 0;
}
bool WindowFrame::FlushToMonitor() const {
    if (IsZoomed(window_)) return true;
    RECT bounds{};
    MONITORINFO monitor{sizeof(MONITORINFO)};
    return GetWindowRect(window_, &bounds) &&
        GetMonitorInfoW(MonitorFromWindow(window_, MONITOR_DEFAULTTONEAREST), &monitor) &&
        EqualRect(&bounds, &monitor.rcMonitor);
}
void WindowFrame::UpdateFrameShape() {
    if (!IsWindow(window_) || IsIconic(window_) || shaping_) return;
    shaping_ = true;
    const bool rounded = active_ && !FlushToMonitor();
    BOOL composition = FALSE;
    DwmIsCompositionEnabled(&composition);
    // DWM supplies the focus-dependent shadow when desktop composition is available.
    DWMNCRENDERINGPOLICY policy = active_ ? DWMNCRP_ENABLED : DWMNCRP_USEWINDOWSTYLE;
    DwmSetWindowAttribute(window_, DWMWA_NCRENDERING_POLICY, &policy, sizeof(policy));
    const int extension = rounded && composition ? 1 : 0;
    MARGINS margins{extension, extension, extension, extension};
    DwmExtendFrameIntoClientArea(window_, &margins);
    // Windows 11 supports native corner preferences; older releases use a window region.
    const DWORD corner = !active_ ? 0 : rounded ? 3 : 1;
    const HRESULT nativeCorners = DwmSetWindowAttribute(window_, 33, &corner, sizeof(corner));
    if (!rounded || SUCCEEDED(nativeCorners)) {
        SetWindowRgn(window_, nullptr, TRUE);
    } else {
        RECT bounds{};
        if (GetWindowRect(window_, &bounds)) {
            HDC dc = GetDC(window_);
            const int dpi = dc ? GetDeviceCaps(dc, LOGPIXELSX) : 96;
            if (dc) ReleaseDC(window_, dc);
            const int diameter = std::max(2, MulDiv(12, dpi, 96));
            HRGN region = CreateRoundRectRgn(0, 0, bounds.right - bounds.left + 1,
                bounds.bottom - bounds.top + 1, diameter, diameter);
            if (region && !SetWindowRgn(window_, region, TRUE)) DeleteObject(region);
        }
    }
    shaping_ = false;
}
bool WindowFrame::Attach() {
    if (!IsWindow(window_) || !IsWindow(shell_) || !IsWindow(content_)) return false;
    active_ = true;
    SetWindowLongPtrW(window_, GWL_STYLE, GetWindowLongPtrW(window_, GWL_STYLE) & ~static_cast<LONG_PTR>(WS_CAPTION));
    SetWindowPos(window_, nullptr, 0, 0, 0, 0,
        SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED);
    if (IsZoomed(window_)) {
        MONITORINFO m{sizeof(MONITORINFO)};
        if (GetMonitorInfoW(MonitorFromWindow(window_, MONITOR_DEFAULTTONEAREST), &m))
            SetWindowPos(window_, nullptr, m.rcWork.left, m.rcWork.top, m.rcWork.right-m.rcWork.left,
                m.rcWork.bottom-m.rcWork.top, SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED);
    }
    UpdateFrameShape();
    Layout();
    return true;
}
void WindowFrame::Detach() {
    if (!active_) return;
    active_ = false;
    SetModalBackdrop(0, 0);
    popup_ = {};
    if (IsWindow(window_)) {
        SetWindowLongPtrW(window_, GWL_STYLE, GetWindowLongPtrW(window_, GWL_STYLE) | WS_CAPTION);
        SetWindowPos(window_, nullptr, 0, 0, 0, 0,
            SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED);
        UpdateFrameShape();
        Layout();
    }
}
void WindowFrame::SetTheme(bool dark) {
    dark_ = dark;
    if (modalAlpha_) UpdateModalOutline();
    if (IsWindow(window_)) InvalidateRect(window_, nullptr, TRUE);
}
void WindowFrame::SetModalBackdrop(COLORREF color, BYTE alpha) {
    if (modalColor_ == color && modalAlpha_ == alpha) return;
    const bool wasDimmed = modalAlpha_ != 0;
    modalColor_ = color;
    modalAlpha_ = alpha;
    if (wasDimmed || modalAlpha_) UpdateModalOutline();
    if (IsWindow(window_)) InvalidateRect(window_, nullptr, TRUE);
}
COLORREF WindowFrame::Dim(COLORREF base) const {
    const auto blend = [this](BYTE channel, BYTE overlay) {
        return (channel * (255 - modalAlpha_) + overlay * modalAlpha_ + 127) / 255;
    };
    return RGB(blend(GetRValue(base), GetRValue(modalColor_)),
        blend(GetGValue(base), GetGValue(modalColor_)), blend(GetBValue(base), GetBValue(modalColor_)));
}
COLORREF WindowFrame::OutlineColor() const {
    const bool focused = Foreground();
    return dark_ ? (focused ? RGB(88,96,107) : RGB(58,63,70))
                 : (focused ? RGB(171,181,192) : RGB(211,215,220));
}
void WindowFrame::UpdateModalOutline() const {
    if (!IsWindow(window_)) return;
    // Windows 11 may draw its own outer border; older versions use the GDI frame.
    constexpr DWORD borderColorAttribute = 34;
    constexpr COLORREF defaultBorderColor = 0xffffffff;
    const COLORREF color = modalAlpha_ ? Dim(OutlineColor()) : defaultBorderColor;
    DwmSetWindowAttribute(window_, borderColorAttribute, &color, sizeof(color));
}
void WindowFrame::SetLayout(int header, int left, int top, int right, int bottom) {
    header_ = std::clamp(header, 32, 400);
    popup_ = RECT{left, top, right, bottom};
    Layout();
}
void WindowFrame::Layout() {
    if (!IsWindow(window_)) return;
    RECT client{}; GetClientRect(window_, &client);
    const int edge = ResizeInset();
    const int width = std::max(0, static_cast<int>(client.right) - 2 * edge);
    const int height = std::max(0, static_cast<int>(client.bottom) - 2 * edge);
    const int header = active_ ? std::min(header_, height) : 0;
    if (IsWindow(content_)) SetWindowPos(content_, HWND_BOTTOM, edge, edge + header, width,
        std::max(0, height - header), SWP_NOACTIVATE | SWP_SHOWWINDOW);
    if (IsWindow(shell_)) {
        if (!active_) { ShowWindow(shell_, SW_HIDE); return; }
        const int left = std::clamp(static_cast<int>(popup_.left), 0, width);
        const int right = std::clamp(static_cast<int>(popup_.right), 0, width);
        const int top = std::clamp(static_cast<int>(popup_.top), 0, height);
        const int bottom = std::clamp(static_cast<int>(popup_.bottom), 0, height);
        HRGN region = CreateRectRgn(0, 0, width, header);
        if (region && right > left && bottom > top) {
            HRGN popup = CreateRectRgn(left, top, right, bottom);
            if (popup) {
                CombineRgn(region, region, popup, RGN_OR);
                DeleteObject(popup);
            }
        }
        // Repaint exposed sibling surfaces when the overlay shrinks.
        SetWindowPos(shell_, HWND_TOP, edge, edge, width, height, SWP_NOACTIVATE | SWP_SHOWWINDOW);
        if (region && !SetWindowRgn(shell_, region, TRUE)) DeleteObject(region);
        if (IsWindow(content_))
            RedrawWindow(content_, nullptr, nullptr, RDW_INVALIDATE | RDW_ALLCHILDREN);
        RedrawWindow(window_, nullptr, nullptr, RDW_INVALIDATE | RDW_ERASE);
    }
}
LRESULT CALLBACK WindowFrame::Proc(HWND hwnd, UINT msg, WPARAM w, LPARAM l) {
    auto* self = reinterpret_cast<WindowFrame*>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
    if (msg == WM_NCCREATE) {
        self = static_cast<WindowFrame*>(reinterpret_cast<CREATESTRUCTW*>(l)->lpCreateParams);
        self->window_ = hwnd;
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(self));
    }
    if (!self) return DefWindowProcW(hwnd, msg, w, l);
    return self->Message(msg, w, l);
}
LRESULT WindowFrame::Message(UINT msg, WPARAM w, LPARAM l) {
    switch (msg) {
    case WM_NCCALCSIZE:
        if (active_ && w) {
            if (IsZoomed(window_)) {
                auto* params = reinterpret_cast<NCCALCSIZE_PARAMS*>(l);
                MONITORINFO monitor{sizeof(MONITORINFO)};
                if (GetMonitorInfoW(MonitorFromWindow(window_, MONITOR_DEFAULTTONEAREST), &monitor)) {
                    RECT intersection{};
                    if (IntersectRect(&intersection, &params->rgrc[0], &monitor.rcWork)) params->rgrc[0] = intersection;
                }
            }
            return 0;
        }
        break;
    case WM_GETMINMAXINFO: {
        auto* info = reinterpret_cast<MINMAXINFO*>(l);
        MONITORINFO monitor{sizeof(MONITORINFO)};
        if (active_ && GetMonitorInfoW(MonitorFromWindow(window_, MONITOR_DEFAULTTONEAREST), &monitor)) {
            info->ptMaxPosition = {monitor.rcWork.left - monitor.rcMonitor.left, monitor.rcWork.top - monitor.rcMonitor.top};
            info->ptMaxSize = {monitor.rcWork.right - monitor.rcWork.left, monitor.rcWork.bottom - monitor.rcWork.top};
        }
        info->ptMinTrackSize.x = std::max<LONG>(info->ptMinTrackSize.x, 360);
        info->ptMinTrackSize.y = std::max<LONG>(info->ptMinTrackSize.y, 300);
        return 0;
    }
    case WM_ACTIVATE:
        if (active_) {
            if (modalAlpha_) UpdateModalOutline();
            InvalidateRect(window_, nullptr, TRUE);
        }
        if (activation_) activation_(LOWORD(w) != WA_INACTIVE);
        break;
    case WM_NCPAINT: if (active_) return 0; break;
    case WM_NCACTIVATE: if (active_) return TRUE; break;
    case WM_NCHITTEST:
        if (active_ && !FlushToMonitor()) {
            RECT r{}; GetWindowRect(window_, &r);
            const int x = GET_X_LPARAM(l), y = GET_Y_LPARAM(l), edge = ResizeInset();
            const bool left = x < r.left + edge, right = x >= r.right - edge;
            const bool top = y < r.top + edge, bottom = y >= r.bottom - edge;
            if (top) return left ? HTTOPLEFT : right ? HTTOPRIGHT : HTTOP;
            if (bottom) return left ? HTBOTTOMLEFT : right ? HTBOTTOMRIGHT : HTBOTTOM;
            if (left) return HTLEFT;
            if (right) return HTRIGHT;
            return HTCLIENT;
        }
        if (active_) return HTCLIENT;
        break;
    case WM_SIZE:
        if (active_ && w != SIZE_MINIMIZED) UpdateFrameShape();
        Layout();
        break;
    case WM_DWMCOMPOSITIONCHANGED:
        if (active_) UpdateFrameShape();
        break;
    case WM_ERASEBKGND:
        if (active_) {
            RECT r{}; GetClientRect(window_, &r);
            HBRUSH brush = CreateSolidBrush(Dim(dark_ ? RGB(32,37,43) : RGB(255,255,255)));
            FillRect(reinterpret_cast<HDC>(w), &r, brush);
            DeleteObject(brush);
            r.bottom = ResizeInset() + header_;
            brush = CreateSolidBrush(Dim(dark_ ? RGB(41,46,52) : RGB(238,240,242)));
            FillRect(reinterpret_cast<HDC>(w), &r, brush);
            DeleteObject(brush);
            if (!FlushToMonitor()) {
                GetClientRect(window_, &r);
                brush = CreateSolidBrush(Dim(OutlineColor()));
                FrameRect(reinterpret_cast<HDC>(w), &r, brush);
                DeleteObject(brush);
            }
            return 1;
        }
        break;
    case WM_SETFOCUS: if (IsWindow(content_)) SetFocus(content_); break;
    case WM_CLOSE: if (close_) { close_(); return 0; } break;
    case WM_NCDESTROY: {
        HWND hwnd = window_; window_ = nullptr;
        return DefWindowProcW(hwnd, msg, w, l);
    }
    }
    return DefWindowProcW(window_, msg, w, l);
}
void WindowFrame::Destroy() { if (!destroying_ && IsWindow(window_)) { destroying_ = true; DestroyWindow(window_); } }
bool WindowFrame::Dispatch(const std::string& method, std::string& result) const {
    if (!active_ || !IsWindow(window_)) return false;
    if (method == "shell.status") { result = IsZoomed(window_) ? "maximized" : "normal"; return true; }
    if (method == "shell.minimize") PostMessageW(window_, WM_SYSCOMMAND, SC_MINIMIZE, 0);
    else if (method == "shell.toggleMaximize") PostMessageW(window_, WM_SYSCOMMAND, IsZoomed(window_) ? SC_RESTORE : SC_MAXIMIZE, 0);
    else if (method == "shell.close") PostMessageW(window_, WM_CLOSE, 0, 0);
    else if (method == "shell.drag") {
        POINT cursor{};
        if (!GetCursorPos(&cursor) || !(GetAsyncKeyState(VK_LBUTTON) & 0x8000) || GetForegroundWindow() != window_) return false;
        ReleaseCapture();
        PostMessageW(window_, WM_NCLBUTTONDOWN, HTCAPTION, MAKELPARAM(cursor.x, cursor.y));
    } else return false;
    result = "ok";
    return true;
}
}
