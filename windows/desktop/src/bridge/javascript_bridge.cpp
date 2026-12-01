#include "javascript_bridge.h"

#include <map>
#include <utility>
#include "include/cef_parser.h"
#include "include/cef_render_process_handler.h"
#include "include/cef_values.h"
#include "include/cef_v8.h"

namespace edupixel {
namespace {

constexpr char kOriginKey[] = "edupixel-origin";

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
    }

    void OnBrowserDestroyed(CefRefPtr<CefBrowser> browser) override {
        origins_.erase(browser->GetIdentifier());
    }

    void OnContextCreated(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame,
                          CefRefPtr<CefV8Context> context) override {
        const auto origin = origins_.find(browser->GetIdentifier());
        if (!frame->IsMain() || origin == origins_.end() ||
            !IsReportUrl(frame->GetURL(), origin->second)) return;
        router_->OnContextCreated(browser, frame, context);
        CefRefPtr<CefV8Value> result;
        CefRefPtr<CefV8Exception> exception;
        context->Eval(kBinding, frame->GetURL(), 0, result, exception);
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

CefRefPtr<CefDictionaryValue> BridgeExtraInfo(const std::string& origin) {
    auto info = CefDictionaryValue::Create();
    info->SetString(kOriginKey, origin);
    return info;
}

CefRefPtr<CefApp> CreateRendererApp() {
    return new RendererApp();
}

JavaScriptBridge::JavaScriptBridge(std::string origin)
    : origin_(std::move(origin)), router_(CefMessageRouterBrowserSide::Create(RouterConfig())) {
    router_->AddHandler(this, false);
}

void JavaScriptBridge::BeforeBrowse(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame) {
    router_->OnBeforeBrowse(browser, frame);
}

void JavaScriptBridge::BeforeClose(CefRefPtr<CefBrowser> browser) {
    router_->OnBeforeClose(browser);
    pdf_.AbandonBrowser(browser->GetIdentifier());
}

void JavaScriptBridge::RenderProcessTerminated(CefRefPtr<CefBrowser> browser) {
    router_->OnRenderProcessTerminated(browser);
    pdf_.AbandonBrowser(browser->GetIdentifier());
}

bool JavaScriptBridge::ProcessMessage(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame,
                                       CefProcessId source, CefRefPtr<CefProcessMessage> message) {
    return source == PID_RENDERER && router_->OnProcessMessageReceived(browser, frame, source, message);
}

bool JavaScriptBridge::OnQuery(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame,
                               int64 query_id, const CefString& request, bool persistent,
                               CefRefPtr<Callback> callback) {
    if (!frame || !frame->IsMain() || !IsReportUrl(frame->GetURL(), origin_)) {
        callback->Failure(403, "PDF_EXPORT_FORBIDDEN");
        return true;
    }
    if (persistent || request.length() > 4096) {
        callback->Failure(400, "INVALID_REQUEST");
        return true;
    }
    const auto value = CefParseJSON(request, JSON_PARSER_RFC);
    if (!value || value->GetType() != VTYPE_DICTIONARY) {
        callback->Failure(400, "INVALID_REQUEST");
        return true;
    }
    const auto data = value->GetDictionary();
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
    pdf_.Cancel(query_id);
}

}  // namespace edupixel
