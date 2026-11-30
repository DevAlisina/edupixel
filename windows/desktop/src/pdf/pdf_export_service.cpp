#include "pdf_export_service.h"

#include <utility>
#include <vector>
#include <string>

namespace edupixel {
namespace {

bool IsPdfPath(const CefString& path) {
    const auto value = path.ToString();
    if (value.size() < 4) return false;
    const auto offset = value.size() - 4;
    return value[offset] == '.' &&
        (value[offset + 1] == 'p' || value[offset + 1] == 'P') &&
        (value[offset + 2] == 'd' || value[offset + 2] == 'D') &&
        (value[offset + 3] == 'f' || value[offset + 3] == 'F');
}

}  // namespace

struct PdfExportService::Job {
    Job(CefRefPtr<CefBrowser> source, int64 id, const CefPdfPrintSettings& print_settings,
        CefRefPtr<CefMessageRouterBrowserSide::Callback> response)
        : browser_id(source->GetIdentifier()), query_id(id), settings(print_settings),
          browser(source), callback(response) {}

    void Finish(const char* status, int error = 0) {
        finished = true;
        browser = nullptr;
        auto response = std::move(callback);
        callback = nullptr;
        if (!response) return;
        if (error) response->Failure(error, status);
        else response->Success(status);
    }

    void Cancel() {
        callback = nullptr;
        browser = nullptr;
    }

    const int browser_id;
    const int64 query_id;
    const CefPdfPrintSettings settings;
    CefRefPtr<CefBrowser> browser;
    CefRefPtr<CefMessageRouterBrowserSide::Callback> callback;
    bool finished = false;
};

class PdfExportService::PrintCallback final : public CefPdfPrintCallback {
public:
    explicit PrintCallback(std::shared_ptr<Job> job) : job_(std::move(job)) {}

    void OnPdfPrintFinished(const CefString&, bool ok) override {
        if (ok) job_->Finish("saved");
        else job_->Finish("PDF_EXPORT_FAILED", 500);
    }

private:
    std::shared_ptr<Job> job_;
    IMPLEMENT_REFCOUNTING(PrintCallback);
};

class PdfExportService::SaveDialogCallback final : public CefRunFileDialogCallback {
public:
    explicit SaveDialogCallback(std::shared_ptr<Job> job) : job_(std::move(job)) {}

    void OnFileDialogDismissed(const std::vector<CefString>& paths) override {
        if (!job_->callback || !job_->browser || !job_->browser->IsValid()) {
            job_->Finish("cancelled");
            return;
        }
        if (paths.empty()) {
            job_->Finish("cancelled");
            return;
        }
        if (paths.size() != 1 || !IsPdfPath(paths.front())) {
            job_->Finish("PDF_EXTENSION_REQUIRED", 400);
            return;
        }
        auto browser = std::move(job_->browser);
        job_->browser = nullptr;
        browser->GetHost()->PrintToPDF(paths.front(), job_->settings, new PrintCallback(job_));
    }

private:
    std::shared_ptr<Job> job_;
    IMPLEMENT_REFCOUNTING(SaveDialogCallback);
};

void PdfExportService::Start(CefRefPtr<CefBrowser> browser, int64 query_id,
                             const CefPdfPrintSettings& settings, const CefString& suggested_name,
                             CefRefPtr<CefMessageRouterBrowserSide::Callback> callback) {
    if (active_ && !active_->finished) {
        callback->Failure(409, "PDF_EXPORT_BUSY");
        return;
    }
    active_ = std::make_shared<Job>(browser, query_id, settings, callback);
    browser->GetHost()->RunFileDialog(FILE_DIALOG_SAVE, CefString(), suggested_name,
                                      {CefString(".pdf")}, new SaveDialogCallback(active_));
}

void PdfExportService::Cancel(int64 query_id) {
    if (active_ && active_->query_id == query_id) active_->Cancel();
}

void PdfExportService::AbandonBrowser(int browser_id) {
    if (active_ && active_->browser_id == browser_id) {
        active_->Cancel();
        active_.reset();
    }
}

}  // namespace edupixel
