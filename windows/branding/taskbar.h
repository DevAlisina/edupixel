#pragma once

#include <windows.h>
#include <commctrl.h>
#include <shellapi.h>
#include <shobjidl.h>
#include <propkey.h>
#include <propvarutil.h>
#include <string>

namespace edupixel {
namespace taskbar {
constexpr wchar_t AppId[] = L"EduPixel.EduPixel";

inline HRESULT setProcessIdentity() {
    return SetCurrentProcessExplicitAppUserModelID(AppId);
}

namespace detail {
class ComApartment {
public:
    ComApartment() : result_(CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED)) {}
    ~ComApartment() { if (SUCCEEDED(result_)) CoUninitialize(); }
    bool ready() const { return SUCCEEDED(result_) || result_ == RPC_E_CHANGED_MODE; }

private:
    HRESULT result_;
};

inline HRESULT setString(IPropertyStore* store, REFPROPERTYKEY key, const wchar_t* value) {
    PROPVARIANT property{};
    HRESULT result = InitPropVariantFromString(value, &property);
    if (SUCCEEDED(result)) result = store->SetValue(key, property);
    PropVariantClear(&property);
    return result;
}

inline void clear(IPropertyStore* store) {
    PROPVARIANT empty{};
    store->SetValue(PKEY_AppUserModel_ID, empty);
    store->SetValue(PKEY_AppUserModel_RelaunchCommand, empty);
    store->SetValue(PKEY_AppUserModel_RelaunchDisplayNameResource, empty);
    store->SetValue(PKEY_AppUserModel_RelaunchIconResource, empty);
}

// Window properties own Shell resources; release them before the HWND disappears.
inline LRESULT CALLBACK cleanup(HWND window, UINT message, WPARAM wparam, LPARAM lparam,
                                UINT_PTR id, DWORD_PTR) {
    if (message == WM_NCDESTROY) {
        ComApartment com;
        IPropertyStore* store = nullptr;
        if (com.ready() && SUCCEEDED(SHGetPropertyStoreForWindow(window, IID_PPV_ARGS(&store)))) {
            clear(store);
            store->Release();
        }
        RemoveWindowSubclass(window, cleanup, id);
    }
    return DefSubclassProc(window, message, wparam, lparam);
}
}

inline bool setWindowIdentity(HWND window, const std::wstring& entryPoint) {
    const DWORD attrs = GetFileAttributesW(entryPoint.c_str());
    if (attrs == INVALID_FILE_ATTRIBUTES || (attrs & FILE_ATTRIBUTE_DIRECTORY)) return false;
    HWND root = GetAncestor(window, GA_ROOT);
    if (!root || GetWindowThreadProcessId(root, nullptr) != GetCurrentThreadId()) return false;

    detail::ComApartment com;
    IPropertyStore* store = nullptr;
    if (!com.ready() || FAILED(SHGetPropertyStoreForWindow(root, IID_PPV_ARGS(&store)))) return false;
    if (!SetWindowSubclass(root, detail::cleanup, 1, 0)) {
        store->Release();
        return false;
    }

    const auto command = L"\"" + entryPoint + L"\"";
    const auto icon = entryPoint + L",-101";
    // The invariant product name also works with older, immutable bootstraps.
    // Set the relaunch properties before the ID, which refreshes the taskbar.
    const bool ok = SUCCEEDED(detail::setString(store, PKEY_AppUserModel_RelaunchCommand, command.c_str()))
        && SUCCEEDED(detail::setString(store, PKEY_AppUserModel_RelaunchDisplayNameResource, L"EduPixel"))
        && SUCCEEDED(detail::setString(store, PKEY_AppUserModel_RelaunchIconResource, icon.c_str()))
        && SUCCEEDED(detail::setString(store, PKEY_AppUserModel_ID, AppId));
    if (!ok) {
        detail::clear(store);
        RemoveWindowSubclass(root, detail::cleanup, 1);
    }
    store->Release();
    return ok;
}
}
}
