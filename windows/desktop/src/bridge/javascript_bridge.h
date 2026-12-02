#pragma once

#include <string>
#include "include/cef_app.h"
#include "include/wrapper/cef_message_router.h"
#include "../pdf/pdf_export_service.h"
#include "../window/window_frame.h"

namespace edupixel {

std::string OriginOf(const CefString& url);
CefRefPtr<CefDictionaryValue> BridgeExtraInfo(const std::string& origin, bool primary = false);
CefRefPtr<CefApp> CreateRendererApp();

class JavaScriptBridge final : public CefMessageRouterBrowserSide::Handler {
public:
    explicit JavaScriptBridge(std::string origin);
    void SetPrimaryBrowser(int id) { primaryBrowserId_ = id; }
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
    int primaryBrowserId_ = -1;
    WindowFrame windowFrame_;
    PdfExportService pdf_;
    CefRefPtr<CefMessageRouterBrowserSide> router_;
};

}  // namespace edupixel
