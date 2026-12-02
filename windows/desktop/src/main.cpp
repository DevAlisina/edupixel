// Standalone CEF host; no dependency on the Java server or launcher ABI.
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <shellapi.h>
#include <string>
#include <vector>
#include <utility>
#include "include/cef_app.h"
#include "include/cef_client.h"
#include "include/cef_command_line.h"
#include "include/cef_parser.h"
#include "include/cef_resource_request_handler.h"
#include "include/cef_sandbox_win.h"
#include "bridge/javascript_bridge.h"
#include "../../branding/taskbar.h"

#ifndef CEF_USE_SANDBOX
#error This legacy browser host requires the CEF sandbox.
#endif

namespace {
constexpr wchar_t kTitle[] = L"EduPixel Desktop";
constexpr wchar_t kReadyTitle[] = L"EduPixel Desktop - Ready";
constexpr wchar_t kProjectUrl[] = L"https://devalisina.github.io/edupixel/";

class ParentWatch {
public:
    ParentWatch() = default;
    ParentWatch(const ParentWatch&) = delete;
    ParentWatch& operator=(const ParentWatch&) = delete;

    bool start(const std::string& pid) {
        if (pid.empty()) return true;
        DWORD id = 0;
        for (char digit : pid) {
            if (digit < '0' || digit > '9' ||
                id > (MAXDWORD - static_cast<DWORD>(digit - '0')) / 10) return false;
            id = id * 10 + static_cast<DWORD>(digit - '0');
        }
        if (!id || id == GetCurrentProcessId()) return false;
        parent_ = OpenProcess(SYNCHRONIZE, FALSE, id);
        if (!parent_ || WaitForSingleObject(parent_, 0) != WAIT_TIMEOUT) return false;
        done_ = CreateEventW(nullptr, TRUE, FALSE, nullptr);
        if (!done_) return false;
        worker_ = CreateThread(nullptr, 0, &watch, this, 0, nullptr);
        return worker_ != nullptr;
    }

    ~ParentWatch() {
        if (done_) SetEvent(done_);
        if (worker_) {
            WaitForSingleObject(worker_, INFINITE);
            CloseHandle(worker_);
        }
        if (done_) CloseHandle(done_);
        if (parent_) CloseHandle(parent_);
    }

private:
    static BOOL CALLBACK closeWindow(HWND window, LPARAM) {
        DWORD pid = 0;
        GetWindowThreadProcessId(window, &pid);
        if (pid == GetCurrentProcessId() && IsWindowVisible(window))
            PostMessageW(window, WM_CLOSE, 0, 0);
        return TRUE;
    }

    static DWORD WINAPI watch(LPVOID context) {
        auto& self = *static_cast<ParentWatch*>(context);
        HANDLE events[] = {self.done_, self.parent_};
        if (WaitForMultipleObjects(2, events, FALSE, INFINITE) != WAIT_OBJECT_0 + 1) return 0;
        const ULONGLONG deadline = GetTickCount64() + 20000;
        do {
            EnumWindows(&closeWindow, 0);
            if (WaitForSingleObject(self.done_, 250) == WAIT_OBJECT_0) return 0;
        } while (GetTickCount64() < deadline);
        TerminateProcess(GetCurrentProcess(), 1);
        return 0;
    }

    HANDLE parent_ = nullptr;
    HANDLE done_ = nullptr;
    HANDLE worker_ = nullptr;
};

class BrowserClient final : public CefClient, public CefLifeSpanHandler,
                            public CefLoadHandler, public CefRequestHandler,
                            public CefResourceRequestHandler {
public:
    BrowserClient(std::string origin, std::wstring entryPoint)
        : origin_(std::move(origin)), entryPoint_(std::move(entryPoint)), bridge_(origin_, frame_) {}
    CefRefPtr<CefLifeSpanHandler> GetLifeSpanHandler() override { return this; }
    CefRefPtr<CefLoadHandler> GetLoadHandler() override { return this; }
    CefRefPtr<CefRequestHandler> GetRequestHandler() override { return this; }

    bool CreateMain(const CefString& url, const RECT& bounds) {
        if (!frame_.Create(kTitle, bounds)) return false;
        frame_.SetCloseHandler([this] {
            if (shellCreating_) { closePending_ = true; return; }
            if (!main_ || main_->GetHost()->TryCloseBrowser()) { closingParent_ = true; frame_.Destroy(); }
        });
        CefWindowInfo info;
        RECT client{}; GetClientRect(frame_.Handle(), &client);
        info.SetAsChild(frame_.Handle(), CefRect(0, 0, client.right, client.bottom));
        CefBrowserSettings settings;
        if (!CefBrowserHost::CreateBrowser(info, this, url, settings,
            edupixel::BridgeExtraInfo(origin_, true), nullptr)) { frame_.Destroy(); return false; }
        return true;
    }
    void OnAfterCreated(CefRefPtr<CefBrowser> browser) override {
        const bool main = !main_ && !mainCreated_;
        HWND child = browser->GetHost()->GetWindowHandle();
        const bool shell = !main && (GetWindowLongPtrW(child, GWL_STYLE) & WS_CHILD) &&
            GetParent(child) == frame_.Handle();
        if (shell) {
            shellCreating_ = false;
            shell_ = browser;
            browsers_.push_back(browser->GetIdentifier());
            bridge_.SetShellBrowser(browser);
            frame_.SetShell(child);
            if (!main_) browser->GetHost()->CloseBrowser(true);
            else if (closePending_) PostMessageW(frame_.Handle(), WM_CLOSE, 0, 0);
            return;
        }
        browsers_.push_back(browser->GetIdentifier());
        HWND hwnd = main ? frame_.Handle() : child;
        if (!entryPoint_.empty() && !edupixel::taskbar::setWindowIdentity(hwnd, entryPoint_))
            OutputDebugStringW(L"EduPixel: unable to configure Windows taskbar identity.\n");
        HINSTANCE instance = GetModuleHandleW(nullptr);
        for (int size : {ICON_BIG, ICON_SMALL}) {
            const int x = GetSystemMetrics(size == ICON_BIG ? SM_CXICON : SM_CXSMICON);
            const int y = GetSystemMetrics(size == ICON_BIG ? SM_CYICON : SM_CYSMICON);
            auto icon = LoadImageW(instance, MAKEINTRESOURCEW(101), IMAGE_ICON, x, y, LR_SHARED);
            if (icon) SendMessageW(hwnd, WM_SETICON, size, reinterpret_cast<LPARAM>(icon));
        }
        if (main) {
            mainCreated_ = true;
            main_ = browser;
            bridge_.SetPrimaryBrowser(browser);
            frame_.SetContent(child);
            ShowWindow(hwnd, SW_MAXIMIZE);
            CefWindowInfo chrome;
            chrome.SetAsChild(hwnd, CefRect(0, 0, 1, 1));
            chrome.style &= ~WS_VISIBLE;
            CefBrowserSettings settings;
            // The chrome document is packaged with the executable, not fetched from the server.
            shellCreating_ = CefBrowserHost::CreateBrowser(chrome, this, edupixel::ShellUrl(), settings,
                edupixel::BridgeExtraInfo(origin_, false, true), nullptr);
        }
    }
    void OnBeforeClose(CefRefPtr<CefBrowser> browser) override {
        const bool main = main_ && main_->GetIdentifier() == browser->GetIdentifier();
        const bool shell = shell_ && shell_->GetIdentifier() == browser->GetIdentifier();
        bridge_.BeforeClose(browser);
        if (main) {
            main_ = nullptr;
            frame_.SetContent(nullptr);
            if (shell_ && !closingParent_) shell_->GetHost()->CloseBrowser(true);
        }
        if (shell) { shell_ = nullptr; frame_.SetShell(nullptr); }
        if (!main_ && !shell_ && !shellCreating_ && !closingParent_) frame_.Destroy();
        for (auto it = browsers_.begin(); it != browsers_.end(); ++it) {
            if (*it == browser->GetIdentifier()) { browsers_.erase(it); break; }
        }
        if (browsers_.empty() && !shellCreating_) CefQuitMessageLoop();
    }
    bool OnBeforePopup(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame>,
        const CefString& target_url, const CefString&,
        CefLifeSpanHandler::WindowOpenDisposition,
        bool user_gesture, const CefPopupFeatures&, CefWindowInfo&, CefRefPtr<CefClient>& client,
        CefBrowserSettings&, CefRefPtr<CefDictionaryValue>& extra_info, bool*) override {
        if (bridge_.IsShellBrowser(browser)) return true;
        // Same-origin report and transcript windows are part of EduPixel.
        if (!allowed(target_url)) {
            if (user_gesture && target_url.ToWString() == kProjectUrl)
                ShellExecuteW(nullptr, L"open", kProjectUrl, nullptr, nullptr, SW_SHOWNORMAL);
            return true;
        }
        client = this;
        extra_info = edupixel::BridgeExtraInfo(origin_);
        return false;
    }
    bool OnBeforeBrowse(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame,
                        CefRefPtr<CefRequest> request, bool user_gesture, bool) override {
        if (bridge_.IsShellBrowser(browser)) return !frame->IsMain() || request->GetURL().ToString() != edupixel::ShellUrl();
        if (!allowed(request->GetURL())) {
            if (user_gesture && frame->IsMain() && request->GetURL().ToWString() == kProjectUrl)
                ShellExecuteW(nullptr, L"open", kProjectUrl, nullptr, nullptr, SW_SHOWNORMAL);
            return true;
        }
        bridge_.BeforeBrowse(browser, frame, request->GetURL());
        return false;
    }
    void OnRenderProcessTerminated(CefRefPtr<CefBrowser> browser, TerminationStatus) override {
        bridge_.RenderProcessTerminated(browser);
    }
    bool OnProcessMessageReceived(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame,
                                  CefProcessId source, CefRefPtr<CefProcessMessage> message) override {
        return bridge_.ProcessMessage(browser, frame, source, message);
    }
    CefRefPtr<CefResourceRequestHandler> GetResourceRequestHandler(
        CefRefPtr<CefBrowser>, CefRefPtr<CefFrame>, CefRefPtr<CefRequest>,
        bool, bool, const CefString&, bool&) override { return this; }
    ReturnValue OnBeforeResourceLoad(CefRefPtr<CefBrowser>, CefRefPtr<CefFrame>,
        CefRefPtr<CefRequest> request, CefRefPtr<CefCallback>) override {
        const auto url = request->GetURL();
        const auto value = url.ToString();
        // Local generated images/documents are allowed; network requests
        // must stay at the configured server origin.
        if (allowed(url) || value.rfind("data:", 0) == 0 ||
            (value.rfind("blob:", 0) == 0 && edupixel::OriginOf(CefString(value.substr(5))) == origin_)) return RV_CONTINUE;
        return RV_CANCEL;
    }
    void OnLoadEnd(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame,
                   int status) override {
        if (frame->IsMain() && allowed(frame->GetURL()) && status >= 200 && status < 400)
            SetWindowTextW(main_ && main_->GetIdentifier() == browser->GetIdentifier() ? frame_.Handle() : browser->GetHost()->GetWindowHandle(), kReadyTitle);
    }

private:
    bool allowed(const CefString& url) const { return edupixel::OriginOf(url) == origin_; }
    const std::string origin_;
    const std::wstring entryPoint_;
    edupixel::WindowFrame frame_;
    edupixel::JavaScriptBridge bridge_;
    CefRefPtr<CefBrowser> main_, shell_;
    bool mainCreated_ = false, shellCreating_ = false, closingParent_ = false, closePending_ = false;
    std::vector<int> browsers_; // UI thread only; origin is immutable on IO thread.
    IMPLEMENT_REFCOUNTING(BrowserClient);
};

class BrowserApp final : public CefApp, public CefBrowserProcessHandler {
public:
    BrowserApp(CefString url, std::wstring entryPoint)
        : url_(std::move(url)), entryPoint_(std::move(entryPoint)) {}
    CefRefPtr<CefBrowserProcessHandler> GetBrowserProcessHandler() override { return this; }
    void OnBeforeCommandLineProcessing(const CefString& process_type,
                                       CefRefPtr<CefCommandLine> command) override {
        if (process_type.empty()) {
            command->AppendSwitch("disable-background-networking");
            command->AppendSwitch("disable-component-update");
        }
    }
    void OnContextInitialized() override {
        const auto origin = edupixel::OriginOf(url_);
        if (origin.empty()) {
            MessageBoxW(nullptr, L"An explicit HTTP or HTTPS EduPixel URL is required.",
                        kTitle, MB_OK | MB_ICONERROR);
            failed = true;
            CefQuitMessageLoop();
            return;
        }
        RECT work{};
        if (!SystemParametersInfoW(SPI_GETWORKAREA, 0, &work, 0))
            work = RECT{0, 0, GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN)};
        const int width = work.right - work.left;
        const int height = work.bottom - work.top;
        RECT bounds{work.left + width / 16, work.top + height / 16,
                    work.left + width * 15 / 16, work.top + height * 15 / 16};
        CefRefPtr<BrowserClient> client = new BrowserClient(origin, entryPoint_);
        if (!client->CreateMain(url_, bounds)) {
            failed = true;
            CefQuitMessageLoop();
        }
    }
    bool failed = false;
private:
    const CefString url_;
    const std::wstring entryPoint_;
    IMPLEMENT_REFCOUNTING(BrowserApp);
};
}

int APIENTRY wWinMain(HINSTANCE instance, HINSTANCE previous, LPWSTR command, int show) {
#if defined(ARCH_CPU_32_BITS)
    const int fiber = CefRunWinMainWithPreferredStackSize(wWinMain, instance, command, show);
    if (fiber >= 0) return fiber;
#endif
    SetDllDirectoryW(L"");
    CefEnableHighDPISupport();
    CefScopedSandboxInfo sandbox;
    CefMainArgs args(instance);
    const int child = CefExecuteProcess(args, edupixel::CreateRendererApp(), sandbox.sandbox_info());
    if (child >= 0) return child;

    auto cli = CefCommandLine::CreateCommandLine();
    cli->InitFromString(GetCommandLineW());
    ParentWatch parent;
    const auto parentPid = cli->GetSwitchValue("edupixel-parent-pid").ToString();
    if (!parent.start(parentPid)) return 1;
    const auto entryPoint = parentPid.empty() ? std::wstring{} :
        cli->GetSwitchValue("edupixel-relaunch-exe").ToWString();
    if (!entryPoint.empty()) edupixel::taskbar::setProcessIdentity();
    CefRefPtr<BrowserApp> app = new BrowserApp(cli->GetSwitchValue("edupixel-url"), entryPoint);
    CefSettings settings;
    settings.command_line_args_disabled = true; // no arbitrary Chromium flags
    settings.no_sandbox = false;
    // No persistent CEF profile, no remote debugging port.
    CefString(&settings.log_file) = cli->GetSwitchValue("edupixel-log");
    settings.log_severity = LOGSEVERITY_WARNING;
    if (!CefInitialize(args, settings, app, sandbox.sandbox_info())) return 1;
    CefRunMessageLoop();
    const int result = app->failed ? 2 : 0;
    CefShutdown();
    return result;
}
