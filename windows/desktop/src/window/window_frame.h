#pragma once

#include <windows.h>
#include <string>

namespace edupixel {

class WindowFrame final {
public:
    bool Attach(HWND window);
    void Detach();
    void Forget() { window_ = nullptr; }
    bool Active(HWND window) const { return window_ && window_ == window; }
    bool Dispatch(const std::string& method, std::string& result) const;

private:
    HWND window_ = nullptr;
    LONG_PTR originalStyle_ = 0;
};

}  // namespace edupixel
