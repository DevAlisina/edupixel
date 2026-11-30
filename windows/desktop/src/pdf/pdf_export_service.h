#pragma once

#include <memory>
#include "include/cef_browser.h"
#include "include/wrapper/cef_message_router.h"

namespace edupixel {

class PdfExportService final {
public:
    void Start(CefRefPtr<CefBrowser> browser, int64 query_id,
               const CefPdfPrintSettings& settings, const CefString& suggested_name,
               CefRefPtr<CefMessageRouterBrowserSide::Callback> callback);
    void Cancel(int64 query_id);
    void AbandonBrowser(int browser_id);

private:
    struct Job;
    class SaveDialogCallback;
    class PrintCallback;
    std::shared_ptr<Job> active_;
};

}  // namespace edupixel
