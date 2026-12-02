#pragma once

#include <string>
#include <map>
#include "include/cef_app.h"
#include "include/wrapper/cef_message_router.h"
#include "../pdf/pdf_export_service.h"
#include "../window/window_frame.h"

namespace edupixel {

std::string OriginOf(const CefString& url);
CefRefPtr<CefDictionaryValue> BridgeExtraInfo(const std::string& origin, bool primary = false, bool shell = false);
const char* ShellUrl();
CefRefPtr<CefApp> CreateRendererApp();

class JavaScriptBridge final : public CefMessageRouterBrowserSide::Handler {
public:
    JavaScriptBridge(std::string origin, WindowFrame& window);
    ~JavaScriptBridge() { windowFrame_.SetActivationHandler({}); }
    void SetPrimaryBrowser(CefRefPtr<CefBrowser> browser) { primary_ = browser; }
    void SetShellBrowser(CefRefPtr<CefBrowser> browser) { shell_ = browser; }
    bool IsShellBrowser(CefRefPtr<CefBrowser> browser) const { return shell_ && shell_->GetIdentifier() == browser->GetIdentifier(); }
    void BeforeBrowse(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame, const CefString& target);
    void BeforeClose(CefRefPtr<CefBrowser> browser);
    void RenderProcessTerminated(CefRefPtr<CefBrowser> browser);
    bool ProcessMessage(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame,
                        CefProcessId source, CefRefPtr<CefProcessMessage> message);

private:
    bool OnQuery(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame, int64 query_id,
                 const CefString& request, bool persistent, CefRefPtr<Callback> callback) override;
    void OnQueryCanceled(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame,
                         int64 query_id) override;

    const std::string origin_;
    bool IsPrimary(CefRefPtr<CefBrowser> browser) const { return primary_ && primary_->GetIdentifier() == browser->GetIdentifier(); }
    void Reset();
    void Send(CefRefPtr<CefBrowser> browser, const char* function, CefRefPtr<CefDictionaryValue> event);
    void Finish(std::map<std::string, CefRefPtr<Callback>>& pending, const std::string& token, const CefString& result);
    WindowFrame& windowFrame_;
    CefRefPtr<CefBrowser> primary_, shell_;
    bool shellReady_ = false, blocked_ = false;
    std::map<std::string, CefRefPtr<Callback>> updates_, searches_;
    PdfExportService pdf_;
    CefRefPtr<CefMessageRouterBrowserSide> router_;
};

}  // namespace edupixel
