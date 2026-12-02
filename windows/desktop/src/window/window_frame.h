#pragma once
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <functional>
#include <utility>
#include <string>

namespace edupixel {
class WindowFrame final {
public:
    bool Create(const wchar_t* title, const RECT& bounds);
    HWND Handle() const { return window_; }
    void SetContent(HWND content);
    void SetShell(HWND shell);
    void SetCloseHandler(std::function<void()> handler) { close_ = std::move(handler); }
    bool Attach();
    void Detach();
    bool Active() const { return active_; }
    void SetTheme(bool dark);
    void SetModalBackdrop(COLORREF color, BYTE alpha);
    bool Foreground() const { return GetForegroundWindow() == window_; }
    void SetActivationHandler(std::function<void(bool)> handler) { activation_ = std::move(handler); }
    void SetLayout(int header, int left, int top, int right, int bottom);
    bool Dispatch(const std::string& method, std::string& result) const;
    void Destroy();
private:
    static LRESULT CALLBACK Proc(HWND, UINT, WPARAM, LPARAM);
    LRESULT Message(UINT, WPARAM, LPARAM);
    void Layout();
    int ResizeInset() const;
    bool FlushToMonitor() const;
    void UpdateFrameShape();
    void ConfigureFrameComposition() const;
    void UpdateShadow();
    int CornerRadius() const;
    void HideShadow();
    HWND window_ = nullptr, content_ = nullptr, shell_ = nullptr;
    bool active_ = false, dark_ = false, destroying_ = false, shaping_ = false;
    COLORREF modalColor_ = 0;
    BYTE modalAlpha_ = 0;
    COLORREF Dim(COLORREF base) const;
    COLORREF OutlineColor() const;
    HWND shadow_ = nullptr;
    SIZE regionSize_{}, shadowSize_{};
    int regionRadius_ = 0, shadowRadius_ = 0, shadowSpread_ = 0;
    bool focused_ = false, shadowFocused_ = false, shadowUpdating_ = false;
    int header_ = 74;
    RECT popup_{};
    std::function<void()> close_;
    std::function<void(bool)> activation_;
};
}
