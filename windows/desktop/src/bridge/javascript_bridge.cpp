#include "javascript_bridge.h"
#include "shell_binding.h"
#include <set>

#include <map>
#include <utility>
#include "include/cef_parser.h"
#include "include/cef_render_process_handler.h"
#include "include/cef_values.h"
#include "include/cef_v8.h"

namespace edupixel {
namespace {

constexpr char kOriginKey[] = "edupixel-origin";
constexpr char kPrimaryKey[] = "edupixel-primary";
constexpr char kShellKey[] = "edupixel-shell";
constexpr char kShellUrl[] = "data:text/html;base64,PCFkb2N0eXBlIGh0bWw+PG1ldGEgY2hhcnNldD0idXRmLTgiPjxib2R5PjwvYm9keT4=";

bool IsShellUrl(const CefString& url, const std::string& origin) {
    if (origin.empty() || OriginOf(url) != origin) return false;
    CefURLParts parts;
    if (!CefParseURL(url, parts)) return false;
    const auto path = CefString(&parts.path).ToString();
    return path == "/" || path == "/modern.html";
}

bool IsReportUrl(const CefString& url, const std::string& origin) {
    if (origin.empty() || OriginOf(url) != origin) return false;
    CefURLParts parts;
    if (!CefParseURL(url, parts)) return false;
    const auto path = CefString(&parts.path).ToString();
    return path == "/reports/results.html" || path == "/reports/summary.html" ||
        path == "/reports/review.html" || path == "/reports/cover.html" ||
        path == "/reports/grades.html" || path == "/reports/subjects.html" ||
        path == "/reports/result-lists.html" || path == "/reports/grade12-statistics.html" ||
        path == "/reports/grade12-statistics-all.html" || path == "/reports/student-record.html" ||
        path == "/transcript/index.html" || path == "/transcript/";
}

CefMessageRouterConfig RouterConfig() {
    CefMessageRouterConfig config;
    config.js_query_function = "edupixelNativeQuery";
    config.js_cancel_function = "edupixelNativeCancel";
    return config;
}

constexpr char kBinding[] = R"JS(
(() => {
    const query = window.edupixelNativeQuery;
    const pdf = Object.freeze({
        export(options) {
            return new Promise((resolve, reject) => {
                query({
                    request: JSON.stringify({ method: "pdf.export", options }),
                    persistent: false,
                    onSuccess: status => resolve({ status }),
                    onFailure: (code, message) => {
                        const error = new Error(message);
                        error.code = code;
                        reject(error);
                    }
                });
            });
        }
    });
    Object.defineProperty(window, "EduPixel", {
        value: Object.freeze({ pdf }),
        writable: false,
        configurable: false
    });
})();
)JS";

class RendererApp final : public CefApp, public CefRenderProcessHandler {
public:
    CefRefPtr<CefRenderProcessHandler> GetRenderProcessHandler() override { return this; }

    void OnWebKitInitialized() override {
        router_ = CefMessageRouterRendererSide::Create(RouterConfig());
    }

    void OnBrowserCreated(CefRefPtr<CefBrowser> browser,
                          CefRefPtr<CefDictionaryValue> extra_info) override {
        origins_[browser->GetIdentifier()] = extra_info ?
            extra_info->GetString(kOriginKey).ToString() : std::string();
        if (extra_info && extra_info->GetBool(kPrimaryKey)) primary_.insert(browser->GetIdentifier());
        if (extra_info && extra_info->GetBool(kShellKey)) shells_.insert(browser->GetIdentifier());
    }

    void OnBrowserDestroyed(CefRefPtr<CefBrowser> browser) override {
        origins_.erase(browser->GetIdentifier());
        primary_.erase(browser->GetIdentifier());
        shells_.erase(browser->GetIdentifier());
    }

    void OnContextCreated(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame,
                          CefRefPtr<CefV8Context> context) override {
        const auto origin = origins_.find(browser->GetIdentifier());
        if (!frame->IsMain() || origin == origins_.end()) return;
        const bool report = IsReportUrl(frame->GetURL(), origin->second);
        const bool shell = primary_.count(browser->GetIdentifier()) && IsShellUrl(frame->GetURL(), origin->second);
        const bool chrome = shells_.count(browser->GetIdentifier()) && frame->GetURL().ToString() == kShellUrl;
        if (!report && !shell && !chrome) return;
        router_->OnContextCreated(browser, frame, context);
        CefRefPtr<CefV8Value> result;
        CefRefPtr<CefV8Exception> exception;
        std::string binding = report ? std::string(kBinding) : chrome ? ShellBinding() : ContentBinding();
        if (chrome) {
            const auto marker = binding.find("__SHELL_FONT__");
            if (marker != std::string::npos) {
                HMODULE module = GetModuleHandleW(nullptr);
                HRSRC resource = FindResourceW(module, MAKEINTRESOURCEW(201), MAKEINTRESOURCEW(10));
                HGLOBAL loaded = resource ? LoadResource(module, resource) : nullptr;
                const void* bytes = loaded ? LockResource(loaded) : nullptr;
                const auto size = resource ? SizeofResource(module, resource) : 0;
                binding.replace(marker, sizeof("__SHELL_FONT__") - 1,
                    bytes && size ? CefBase64Encode(bytes, size).ToString() : std::string());
            }
        }
        context->Eval(binding, frame->GetURL(), 0, result, exception);
    }

    void OnContextReleased(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame,
                           CefRefPtr<CefV8Context> context) override {
        router_->OnContextReleased(browser, frame, context);
    }

    bool OnProcessMessageReceived(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame,
                                  CefProcessId source, CefRefPtr<CefProcessMessage> message) override {
        return source == PID_BROWSER && router_->OnProcessMessageReceived(browser, frame, source, message);
    }

private:
    std::map<int, std::string> origins_;
    std::set<int> primary_, shells_;
    CefRefPtr<CefMessageRouterRendererSide> router_;
    IMPLEMENT_REFCOUNTING(RendererApp);
};

bool ReadPdfSettings(CefRefPtr<CefDictionaryValue> options, CefPdfPrintSettings& settings) {
    if (!options || options->GetType("pageSize") != VTYPE_STRING ||
        options->GetType("orientation") != VTYPE_STRING) return false;
    const auto size = options->GetString("pageSize").ToString();
    if (size == "A4") {
        settings.paper_width = 210.0 / 25.4;
        settings.paper_height = 297.0 / 25.4;
    } else if (size == "A3") {
        settings.paper_width = 297.0 / 25.4;
        settings.paper_height = 420.0 / 25.4;
    } else if (size == "A5") {
        settings.paper_width = 148.0 / 25.4;
        settings.paper_height = 210.0 / 25.4;
    } else if (size == "Letter") {
        settings.paper_width = 8.5;
        settings.paper_height = 11.0;
    } else return false;

    const auto orientation = options->GetString("orientation").ToString();
    if (orientation != "portrait" && orientation != "landscape") return false;
    settings.landscape = orientation == "landscape";
    settings.print_background = true;
    settings.scale = 1.0;
    settings.prefer_css_page_size = false;
    settings.margin_type = PDF_PRINT_MARGIN_NONE;
    settings.display_header_footer = false;
    return true;
}

CefString SuggestedName(CefRefPtr<CefDictionaryValue> options) {
    if (options->GetType("suggestedFileName") != VTYPE_STRING) return "EduPixel.pdf";
    const auto name = options->GetString("suggestedFileName").ToWString();
    if (name.empty() || name.size() > 120 || name.front() == L'.' ||
        name.back() == L'.' || name.back() == L' ') return "EduPixel.pdf";
    for (wchar_t ch : name) {
        if (ch < 32 || std::wstring(L"\\/:*?\"<>|").find(ch) != std::wstring::npos)
            return "EduPixel.pdf";
    }
    if (name.size() < 4 || name.substr(name.size() - 4) != L".pdf")
        return CefString(name + L".pdf");
    return CefString(name);
}

}  // namespace

std::string OriginOf(const CefString& url) {
    CefURLParts parts;
    if (!CefParseURL(url, parts)) return {};
    const auto scheme = CefString(&parts.scheme).ToString();
    if ((scheme != "http" && scheme != "https") || !parts.host.length ||
        parts.username.length || parts.password.length) return {};
    return CefString(&parts.origin).ToString();
}

CefRefPtr<CefDictionaryValue> BridgeExtraInfo(const std::string& origin, bool primary, bool shell) {
    auto info = CefDictionaryValue::Create();
    info->SetString(kOriginKey, origin);
    info->SetBool(kPrimaryKey, primary);
    info->SetBool(kShellKey, shell);
    return info;
}

const char* ShellUrl() { return kShellUrl; }

CefRefPtr<CefApp> CreateRendererApp() {
    return new RendererApp();
}

JavaScriptBridge::JavaScriptBridge(std::string origin, WindowFrame& window)
    : origin_(std::move(origin)), windowFrame_(window), router_(CefMessageRouterBrowserSide::Create(RouterConfig())) {
    router_->AddHandler(this, false);
    windowFrame_.SetActivationHandler([this](bool focused) {
        if (!shellReady_) return;
        auto event = CefDictionaryValue::Create();
        event->SetString("type", "activation");
        event->SetBool("focused", focused);
        Send(shell_, "__edupixelShellEvent", event);
    });
}

void JavaScriptBridge::BeforeBrowse(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame, const CefString& target) {
    const auto previous = frame->GetURL().ToString();
    const auto next = target.ToString();
    const bool fragmentOnly = previous != next && previous.substr(0, previous.find('#')) == next.substr(0, next.find('#'));
    if (!fragmentOnly && frame->IsMain() && IsPrimary(browser)) Reset();
    router_->OnBeforeBrowse(browser, frame);
}

void JavaScriptBridge::BeforeClose(CefRefPtr<CefBrowser> browser) {
    if (IsPrimary(browser)) { Reset(); primary_ = nullptr; }
    if (IsShellBrowser(browser)) { shellReady_ = false; shell_ = nullptr; Reset(); }
    router_->OnBeforeClose(browser);
    pdf_.AbandonBrowser(browser->GetIdentifier());
}

void JavaScriptBridge::RenderProcessTerminated(CefRefPtr<CefBrowser> browser) {
    if (IsShellBrowser(browser)) { shellReady_ = false; Reset(); }
    if (IsPrimary(browser)) Reset();
    router_->OnRenderProcessTerminated(browser);
    pdf_.AbandonBrowser(browser->GetIdentifier());
}

bool JavaScriptBridge::ProcessMessage(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame,
                                       CefProcessId source, CefRefPtr<CefProcessMessage> message) {
    return source == PID_RENDERER && router_->OnProcessMessageReceived(browser, frame, source, message);
}

namespace {
CefRefPtr<CefDictionaryValue> Event(const char* type) {
    auto event = CefDictionaryValue::Create(); event->SetString("type", type); return event;
}
CefString Json(CefRefPtr<CefDictionaryValue> dictionary) {
    auto value = CefValue::Create(); value->SetDictionary(dictionary); return CefWriteJSON(value, JSON_WRITER_DEFAULT);
}
}
void JavaScriptBridge::Send(CefRefPtr<CefBrowser> browser, const char* function, CefRefPtr<CefDictionaryValue> event) {
    if (!browser) return;
    auto frame = browser->GetMainFrame();
    if (frame && frame->IsValid()) frame->ExecuteJavaScript(std::string("window.") + function + "?.(" +
        Json(event).ToString() + ");", frame->GetURL(), 0);
}
void JavaScriptBridge::Finish(std::map<std::string, CefRefPtr<Callback>>& pending, const std::string& token, const CefString& result) {
    auto it = pending.find(token);
    if (it == pending.end()) return;
    auto callback = it->second; pending.erase(it); callback->Success(result);
}
void JavaScriptBridge::Reset() {
    if (windowFrame_.Active()) Send(primary_, "__edupixelHostEvent", Event("lost"));
    windowFrame_.Detach(); blocked_ = false;
    if (shellReady_) Send(shell_, "__edupixelShellEvent", Event("reset"));
    for (auto* pending : {&updates_, &searches_}) {
        for (auto& entry : *pending) entry.second->Failure(410, "HOST_DISCONNECTED");
        pending->clear();
    }
}
bool JavaScriptBridge::OnQuery(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame,
                               int64 query_id, const CefString& request, bool persistent,
                               CefRefPtr<Callback> callback) {
    const bool report = frame && frame->IsMain() && IsReportUrl(frame->GetURL(), origin_);
    const bool shell = frame && frame->IsMain() && IsPrimary(browser) &&
        IsShellUrl(frame->GetURL(), origin_);
    const bool chrome = frame && frame->IsMain() && IsShellBrowser(browser) && frame->GetURL().ToString() == kShellUrl;
    if (!report && !shell && !chrome) {
        callback->Failure(403, "NATIVE_BRIDGE_FORBIDDEN");
        return true;
    }
    if (persistent || request.length() > (report ? 4096u : 65536u)) {
        callback->Failure(400, "INVALID_REQUEST");
        return true;
    }
    const auto value = CefParseJSON(request, JSON_PARSER_RFC);
    if (!value || value->GetType() != VTYPE_DICTIONARY) {
        callback->Failure(400, "INVALID_REQUEST");
        return true;
    }
    const auto data = value->GetDictionary();
    if ((shell || chrome) && data) {
        const auto method = data->GetString("method").ToString();
        if (data->GetType("version") != VTYPE_INT || data->GetInt("version") != 1) {
            callback->Failure(400, "UNSUPPORTED_HOST_CONTRACT"); return true;
        }
        const auto token = std::to_string(query_id);
        if (shell && method == "theme.read") {
            wchar_t themeValue[16]{}; DWORD size = sizeof(themeValue);
            const auto status = RegGetValueW(HKEY_CURRENT_USER, L"Software\\EduPixel\\Desktop", L"Theme",
                RRF_RT_REG_SZ, nullptr, themeValue, &size);
            callback->Success(status == ERROR_SUCCESS ? CefString(themeValue) : CefString("system"));
            return true;
        }
        if (shell && method == "theme.write") {
            const auto theme = data->GetString("theme").ToWString();
            if (theme != L"system" && theme != L"light" && theme != L"dark") {
                callback->Failure(400, "INVALID_THEME"); return true;
            }
            HKEY key{};
            LONG status = RegCreateKeyExW(HKEY_CURRENT_USER, L"Software\\EduPixel\\Desktop", 0, nullptr, 0,
                KEY_SET_VALUE, nullptr, &key, nullptr);
            if (status == ERROR_SUCCESS) {
                status = RegSetValueExW(key, L"Theme", 0, REG_SZ, reinterpret_cast<const BYTE*>(theme.c_str()),
                    static_cast<DWORD>((theme.size() + 1) * sizeof(wchar_t)));
                RegCloseKey(key);
            }
            if (status == ERROR_SUCCESS) callback->Success("ok");
            else callback->Failure(500, "THEME_PREFERENCE_UNAVAILABLE");
            return true;
        }
        if (chrome && method == "shell.ready") { shellReady_ = true; callback->Success(windowFrame_.Foreground() ? "active" : "inactive"); return true; }
        if (chrome && method == "shell.layout") {
            windowFrame_.SetLayout(data->GetInt("header"), data->GetInt("left"), data->GetInt("top"),
                data->GetInt("right"), data->GetInt("bottom"));
            callback->Success("ok"); return true;
        }
        if (shell && method == "shell.attach") {
            if (!shellReady_) callback->Failure(503, "HOST_NOT_READY");
            else if (windowFrame_.Attach()) callback->Success("ok");
            else callback->Failure(500, "WINDOW_FRAME_UNAVAILABLE");
            return true;
        }
        if (shell && method == "shell.detach") { Reset(); callback->Success("ok"); return true; }
        if (!windowFrame_.Active()) { callback->Failure(410, "HOST_DISCONNECTED"); return true; }
        if (shell && method == "shell.update" && data->GetType("snapshot") == VTYPE_DICTIONARY && updates_.size() < 32) {
            auto event = Event("update"); event->SetString("token", token);
            auto snapshot = data->GetDictionary("snapshot");
            if (snapshot->HasKey("theme")) windowFrame_.SetTheme(snapshot->GetString("theme") == "dark");
            event->SetDictionary("snapshot", data->GetDictionary("snapshot")->Copy(false));
            updates_[token] = callback; Send(shell_, "__edupixelShellEvent", event); return true;
        }
        if (chrome && method == "shell.ack" && data->GetType("ack") == VTYPE_DICTIONARY) {
            Finish(updates_, data->GetString("token").ToString(), Json(data->GetDictionary("ack")->Copy(false)));
            callback->Success("ok"); return true;
        }
        if (shell && method == "shell.modal") {
            auto backdrop = data->GetList("backdrop");
            if (data->GetType("blocked") != VTYPE_BOOL || !backdrop || backdrop->GetSize() != 4) {
                callback->Failure(400, "INVALID_MODAL_STATE"); return true;
            }
            for (size_t i = 0; i < 4; ++i) {
                if (backdrop->GetType(i) != VTYPE_INT || backdrop->GetInt(i) < 0 || backdrop->GetInt(i) > 255) {
                    callback->Failure(400, "INVALID_MODAL_BACKDROP"); return true;
                }
            }
            const bool entering = !blocked_ && data->GetBool("blocked");
            blocked_ = data->GetBool("blocked");
            windowFrame_.SetModalBackdrop(RGB(backdrop->GetInt(0), backdrop->GetInt(1), backdrop->GetInt(2)),
                blocked_ ? static_cast<BYTE>(backdrop->GetInt(3)) : 0);
            auto event = Event("modal");
            event->SetBool("blocked", blocked_);
            event->SetList("backdrop", backdrop->Copy());
            if (entering) primary_->GetHost()->SetFocus(true);
            Send(shell_, "__edupixelShellEvent", event); callback->Success("ok"); return true;
        }
        if (chrome && method == "shell.focusModal" && blocked_) {
            primary_->GetHost()->SetFocus(true);
            callback->Success("ok"); return true;
        }
        if (shell && (method == "shell.dismiss" || method == "shell.dismissMenu" || method == "shell.focusSearch")) {
            if (method == "shell.dismiss") Send(shell_, "__edupixelShellEvent", Event("dismiss"));
            else if (method == "shell.dismissMenu") Send(shell_, "__edupixelShellEvent", Event("dismissMenu"));
            else if (!blocked_) {
                shell_->GetHost()->SetFocus(true);
                Send(shell_, "__edupixelShellEvent", Event("focusSearch"));
            }
            callback->Success("ok"); return true;
        }
        if (chrome && !blocked_ && method == "shell.command" && data->GetType("id") == VTYPE_STRING) {
            auto event = Event("command"); event->SetString("id", data->GetString("id"));
            primary_->GetHost()->SetFocus(true); Send(primary_, "__edupixelHostEvent", event);
            callback->Success("ok"); return true;
        }
        if (chrome && !blocked_ && method == "shell.search" && data->GetType("query") == VTYPE_DICTIONARY && searches_.size() < 32) {
            auto event = Event("search"); event->SetString("token", token);
            event->SetDictionary("query", data->GetDictionary("query")->Copy(false));
            searches_[token] = callback; Send(primary_, "__edupixelHostEvent", event); return true;
        }
        if (shell && method == "shell.searchResult" && data->GetType("rows") == VTYPE_LIST) {
            auto rows = CefValue::Create(); rows->SetList(data->GetList("rows")->Copy());
            Finish(searches_, data->GetString("token").ToString(), CefWriteJSON(rows, JSON_WRITER_DEFAULT));
            callback->Success("ok"); return true;
        }
        std::string result;
        if (chrome && windowFrame_.Dispatch(method, result)) callback->Success(result);
        else callback->Failure(400, "INVALID_WINDOW_COMMAND");
        return true;
    }
    if (!data || data->GetString("method") != "pdf.export" ||
        data->GetType("options") != VTYPE_DICTIONARY) {
        callback->Failure(400, "INVALID_REQUEST");
        return true;
    }
    const auto options = data->GetDictionary("options");
    CefPdfPrintSettings settings;
    if (!ReadPdfSettings(options, settings)) {
        callback->Failure(400, "INVALID_PDF_OPTIONS");
        return true;
    }
    pdf_.Start(browser, query_id, settings, SuggestedName(options), callback);
    return true;
}

void JavaScriptBridge::OnQueryCanceled(CefRefPtr<CefBrowser>, CefRefPtr<CefFrame>, int64 query_id) {
    updates_.erase(std::to_string(query_id));
    searches_.erase(std::to_string(query_id));
    pdf_.Cancel(query_id);
}

}  // namespace edupixel
