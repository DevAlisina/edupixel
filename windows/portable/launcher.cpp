#define WINVER 0x0601
#define _WIN32_WINNT 0x0601
#define UNICODE
#define _UNICODE
#include <winsock2.h>
#include <windows.h>
#include <iphlpapi.h>
#include <ws2tcpip.h>
#include <shellapi.h>
#include <commctrl.h>
#include "../branding/taskbar.h"
#ifdef EDUPIXEL_MODULAR
#include <shlobj.h>
#include "../modular/deployment.h"
#endif
#include <cstdint>
#include <string>
#include <vector>
#include <cstdlib>


namespace {
constexpr int StartServer = 101, Stop = 102, Open = 103, Port = 104, Log = 105,
              Updates = 106, Logs = 107, PortLabel = 108, Guide = 109, Address = 110,
              Console = 111, Status = 112, NetworkGuide = 113, StatusIndicator = 114;
constexpr UINT_PTR PollTimer = 1, IndicatorTimer = 2;
enum class ServerStatus { Offline, Busy, Running, Failed };
HWND window, consoleWindow, logBox, stopButton, openButton, portBox, addressBox, statusLabel;
HFONT uiFont, statusFont, consoleFont;
HWND statusIndicator;
ServerStatus serverStatus = ServerStatus::Offline;
HANDLE fontResource;
constexpr bool rtl = true;
const wchar_t* tr(const wchar_t* fa, const wchar_t* en) { return rtl ? fa : en; }
constexpr UINT CloseConfirmed = WM_APP + 1;
bool confirming = false;
int scale(int n) {
    HDC dc = GetDC(nullptr);
    int dpi = dc ? GetDeviceCaps(dc, LOGPIXELSY) : 96;
    if (dc) ReleaseDC(nullptr, dc);
    return MulDiv(n, dpi, 96);
}
bool confirm(HWND owner, bool exit) {
    if (confirming) return false;
    confirming = true;
    const int result = MessageBoxW(owner,
        exit ? tr(L"آیا از خروج اطمینان دارید؟ سرور و رابط برنامه بسته خواهند شد.", L"Exit EduPixel? The server and interface will close.")
             : tr(L"آیا از توقف سرور اطمینان دارید؟ دسترسی کاربران قطع خواهد شد.", L"Stop the server? Connected users will lose access."),
        exit ? tr(L"خروج از ادوپیکسل", L"Exit EduPixel") : tr(L"توقف سرور", L"Stop server"),
        MB_YESNO | MB_ICONWARNING | MB_DEFBUTTON2 | (rtl ? MB_RTLREADING | MB_RIGHT : 0));
    confirming = false;
    return result == IDYES;
}
std::wstring exePath, payloadRoot, entryPoint;
#ifdef EDUPIXEL_MODULAR
std::wstring installationRoot, dataRoot, logsRoot;
bool logWriteFailed = false;
HANDLE updateCheck = nullptr;
#endif

std::wstring dataDirectory() {
#ifdef EDUPIXEL_MODULAR
    return dataRoot;
#else
    return exePath.substr(0, exePath.find_last_of(L"\\/") + 1) + L"EduPixel-data";
#endif
}
std::vector<std::wstring> extractedFiles, extractedDirectories;
int activePort;
HANDLE child = nullptr, inputWrite = nullptr, outputRead = nullptr;
bool stopping = false, closing = false, startupTimedOut = false;
ULONGLONG deadline = 0, nextWifi = 0;
std::string pending;
std::wstring url;
#ifdef EDUPIXEL_DESKTOP
HANDLE desktop = nullptr;
DWORD desktopPid = 0;
ULONGLONG desktopDeadline = 0;
#endif

void refreshIndicator() {
    if (!statusIndicator) return;
    InvalidateRect(statusIndicator, nullptr, FALSE);
    UpdateWindow(statusIndicator);
}

void setStatus(ServerStatus state, const wchar_t* fa, const wchar_t* en) {
    serverStatus = state;
    if (state == ServerStatus::Busy) SetTimer(window, IndicatorTimer, 80, nullptr);
    else KillTimer(window, IndicatorTimer);
    SetWindowTextW(statusLabel, tr(fa, en));
    RECT area{};
    if (GetClientRect(window, &area))
        SendMessageW(window, WM_SIZE, 0, MAKELPARAM(area.right, area.bottom));
    UpdateWindow(statusLabel);
    refreshIndicator();
}

void log(const std::wstring& line) {
    SYSTEMTIME now;
    GetLocalTime(&now);
    wchar_t time[24];
    wsprintfW(time, L"[%02u:%02u:%02u] ", now.wHour, now.wMinute, now.wSecond);
    const std::wstring message = time + line + L"\r\n";
#ifdef EDUPIXEL_MODULAR
    if (!logsRoot.empty()) {
        std::wstring stamped = std::to_wstring(now.wYear) + L"-";
        wchar_t date[16];
        wsprintfW(date, L"%02u-%02u ", now.wMonth, now.wDay);
        stamped += date + message;
        if (!deployment::appendLog(logsRoot + L"\\launcher.log", stamped) && !logWriteFailed) {
            logWriteFailed = true;
            SetWindowTextW(window, L"EduPixel (log write failed)");
        }
    }
    if (GetWindowTextLengthW(logBox) > 128 * 1024) {
        SendMessageW(logBox, EM_SETSEL, 0, 32 * 1024);
        SendMessageW(logBox, EM_REPLACESEL, FALSE, reinterpret_cast<LPARAM>(L""));
    }
#endif
    SendMessageW(logBox, EM_SETSEL, -1, -1);
    SendMessageW(logBox, EM_REPLACESEL, FALSE, reinterpret_cast<LPARAM>(message.c_str()));
    SendMessageW(logBox, EM_SCROLLCARET, 0, 0);
    if (IsWindowVisible(consoleWindow)) UpdateWindow(logBox);
}

std::wstring winError(DWORD code) {
    wchar_t* message = nullptr;
    FormatMessageW(FORMAT_MESSAGE_ALLOCATE_BUFFER | FORMAT_MESSAGE_FROM_SYSTEM |
                       FORMAT_MESSAGE_IGNORE_INSERTS, nullptr, code, 0,
                   reinterpret_cast<wchar_t*>(&message), 0, nullptr);
    std::wstring result = L"Windows error " + std::to_wstring(code);
    if (message) {
        std::wstring detail(message);
        LocalFree(message);
        detail.erase(detail.find_last_not_of(L"\r\n ") + 1);
        result += L": " + detail;
    }
    return result;
}

void closeHandle(HANDLE& h) {
    if (h && h != INVALID_HANDLE_VALUE) CloseHandle(h);
    h = nullptr;
}
std::wstring decode(const std::string& value) {
    if (value.empty()) return L"";
    const int n = MultiByteToWideChar(CP_UTF8, 0, value.data(), static_cast<int>(value.size()), nullptr, 0);
    std::wstring result(n, L'\0');
    if (n) MultiByteToWideChar(CP_UTF8, 0, value.data(), static_cast<int>(value.size()), &result[0], n);
    return result;
}
#ifdef EDUPIXEL_DESKTOP
BOOL CALLBACK closeDesktopWindow(HWND hwnd, LPARAM pid) {
    DWORD owner = 0;
    GetWindowThreadProcessId(hwnd, &owner);
    if (owner == static_cast<DWORD>(pid)) PostMessageW(hwnd, WM_CLOSE, 0, 0);
    return TRUE;
}
void stopDesktop() {
    if (!desktop) return;
    if (!desktopDeadline) desktopDeadline = GetTickCount64() + 20000;
    EnumWindows(closeDesktopWindow, static_cast<LPARAM>(desktopPid));
}
#endif
void enableIdleCommands(bool idle) {
#ifdef EDUPIXEL_MODULAR
    EnableWindow(GetDlgItem(window, Updates), idle);
#endif
    EnableWindow(GetDlgItem(window, StartServer), idle);
}

void setIdle() {
    url.clear();
    activePort = 0;
    SetWindowTextW(addressBox, tr(L"آدرس شبکه پس از راه‌اندازی نمایش داده می‌شود.", L"Wi-Fi address will appear after startup."));
    EnableWindow(portBox, TRUE);
#ifdef EDUPIXEL_DESKTOP
    enableIdleCommands(!closing && desktop == nullptr);
#else
    enableIdleCommands(!closing);
#endif
    EnableWindow(stopButton, FALSE);
    EnableWindow(openButton, FALSE);
}
void stop() {
#ifdef EDUPIXEL_DESKTOP
    stopDesktop();
#endif
    if (!child || stopping) return;
    stopping = true;
    if (!startupTimedOut) setStatus(ServerStatus::Busy, L"سامانه در حال توقف است", L"Stopping EduPixel");
    closeHandle(inputWrite); // EOF tells the Java bridge to stop cleanly.
    deadline = GetTickCount64() + 30000;
    EnableWindow(stopButton, FALSE);
    EnableWindow(openButton, FALSE);
    log(L"Stopping EduPixel...");
}

struct FileHandle {
    HANDLE handle;
    ~FileHandle() { if (handle != INVALID_HANDLE_VALUE) CloseHandle(handle); }
};

bool readExact(HANDLE file, void* buffer, DWORD count) {
    DWORD got;
    return ReadFile(file, buffer, count, &got, nullptr) && got == count;
}

bool safeName(const std::wstring& name) {
    size_t start = 0;
    while (start < name.size()) {
        const auto end = name.find(L'/', start);
        const auto part = name.substr(start, end - start);
        if (part.empty() || part == L"." || part == L".." ||
            part.find_first_of(L"\\:*?\"<>|") != std::wstring::npos) return false;
        if (end == std::wstring::npos) return true;
        start = end + 1;
    }
    return false;
}

void removePayload() {
#ifdef EDUPIXEL_MODULAR
    return;
#endif
    for (const auto& file : extractedFiles) DeleteFileW(file.c_str());
    for (auto it = extractedDirectories.rbegin(); it != extractedDirectories.rend(); ++it)
        RemoveDirectoryW(it->c_str());
    extractedFiles.clear();
    extractedDirectories.clear();
    payloadRoot.clear();
}

bool unpack() {
    FileHandle input{CreateFileW(exePath.c_str(), GENERIC_READ, FILE_SHARE_READ, nullptr,
                                OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, nullptr)};
    LARGE_INTEGER size, offset;
    offset.QuadPart = -16;
    std::uint64_t payloadOffset;
    char magic[8];
    if (input.handle == INVALID_HANDLE_VALUE || !GetFileSizeEx(input.handle, &size) ||
        size.QuadPart < 16 || !SetFilePointerEx(input.handle, offset, nullptr, FILE_END) ||
        !readExact(input.handle, &payloadOffset, 8) || !readExact(input.handle, magic, 8) ||
        std::string(magic, 8) != "EDUPIX32" ||
        payloadOffset > static_cast<std::uint64_t>(size.QuadPart - 16)) return false;
    offset.QuadPart = payloadOffset;
    std::uint32_t count;
    if (!SetFilePointerEx(input.handle, offset, nullptr, FILE_BEGIN) ||
        !readExact(input.handle, &count, 4) || count < 1 || count > 8192) return false;

    wchar_t temp[MAX_PATH], unique[MAX_PATH];
    const DWORD length = GetTempPathW(MAX_PATH, temp);
    if (!length || length >= MAX_PATH || !GetTempFileNameW(temp, L"edu", 0, unique)) return false;
    DeleteFileW(unique);
    const std::wstring root = std::wstring(unique) + L".dir";
    if (!CreateDirectoryW(root.c_str(), nullptr)) return false;
    payloadRoot = root;
    extractedDirectories.push_back(root);

    std::vector<char> buffer(65536);
    ULONGLONG nextIndicatorFrame = GetTickCount64() + 80;
    for (std::uint32_t i = 0; i < count; ++i) {
        std::uint32_t nameLength, bytes;
        if (!readExact(input.handle, &nameLength, 4) || !readExact(input.handle, &bytes, 4) ||
            nameLength < 1 || nameLength > 1024) return false;
        std::wstring name(nameLength, L'\0');
        if (!readExact(input.handle, &name[0], nameLength * sizeof(wchar_t)) ||
            name.find(L'\0') != std::wstring::npos || !safeName(name)) return false;
        std::wstring output = root;
        size_t start = 0;
        for (auto slash = name.find(L'/'); slash != std::wstring::npos; slash = name.find(L'/', start)) {
            output += L"\\" + name.substr(start, slash - start);
            if (CreateDirectoryW(output.c_str(), nullptr)) extractedDirectories.push_back(output);
            else if (GetLastError() != ERROR_ALREADY_EXISTS) return false;
            start = slash + 1;
        }
        output += L"\\" + name.substr(start);
        FileHandle target{CreateFileW(output.c_str(), GENERIC_WRITE, 0, nullptr, CREATE_NEW,
                                     FILE_ATTRIBUTE_NORMAL, nullptr)};
        if (target.handle == INVALID_HANDLE_VALUE) return false;
        extractedFiles.push_back(output);
        while (bytes) {
            const DWORD part = bytes < buffer.size() ? bytes : static_cast<DWORD>(buffer.size());
            DWORD written;
            if (!readExact(input.handle, buffer.data(), part) ||
                !WriteFile(target.handle, buffer.data(), part, &written, nullptr) ||
                written != part) return false;
            bytes -= part;
            const auto now = GetTickCount64();
            if (now >= nextIndicatorFrame) {
                refreshIndicator();
                nextIndicatorFrame = now + 80;
            }
        }
    }
    LARGE_INTEGER end;
    offset.QuadPart = 0;
    return SetFilePointerEx(input.handle, offset, &end, FILE_CURRENT) && end.QuadPart == size.QuadPart - 16;
}

std::wstring httpUrl(const std::wstring& host, int port) {
    return L"http://" + host + L":" + std::to_wstring(port);
}

void showWifi() {
    if (!activePort) return;
    ULONG size = 15000;
    std::vector<unsigned char> buffer(size);
    auto* adapters = reinterpret_cast<IP_ADAPTER_ADDRESSES*>(buffer.data());
    constexpr ULONG flags = GAA_FLAG_SKIP_ANYCAST | GAA_FLAG_SKIP_MULTICAST | GAA_FLAG_SKIP_DNS_SERVER;
    ULONG status = GetAdaptersAddresses(AF_INET, flags, nullptr, adapters, &size);
    if (status == ERROR_BUFFER_OVERFLOW) {
        buffer.resize(size);
        adapters = reinterpret_cast<IP_ADAPTER_ADDRESSES*>(buffer.data());
        status = GetAdaptersAddresses(AF_INET, flags, nullptr, adapters, &size);
    }
    std::wstring list;
    if (status == NO_ERROR) for (auto* adapter = adapters; adapter; adapter = adapter->Next) {
        if (adapter->IfType != IF_TYPE_IEEE80211 || adapter->OperStatus != IfOperStatusUp) continue;
        for (auto* entry = adapter->FirstUnicastAddress; entry; entry = entry->Next) {
            const auto* sa = entry->Address.lpSockaddr;
            if (!sa || sa->sa_family != AF_INET ||
                entry->Address.iSockaddrLength < static_cast<int>(sizeof(sockaddr_in))) continue;
            const auto* octets = reinterpret_cast<const unsigned char*>(
                &reinterpret_cast<const sockaddr_in*>(sa)->sin_addr);
            if (!octets[0] || octets[0] == 127) continue;
            wchar_t ip[16];
            wsprintfW(ip, L"%u.%u.%u.%u", octets[0], octets[1], octets[2], octets[3]);
            if (!list.empty()) list += L"   ";
            list += httpUrl(ip, activePort);
        }
    }
    if (list.empty()) list = tr(L"آدرس شبکه وای‌فای یافت نشد.", L"No connected Wi-Fi IPv4 address found.");
    SetWindowTextW(addressBox, list.c_str());
}

// Windows command-line quoting (backslashes before a closing quote must be doubled).
std::wstring quote(const std::wstring& arg) {
    std::wstring result = L"\"";
    size_t slashes = 0;
    for (wchar_t c : arg) {
        if (c == L'\\') { ++slashes; continue; }
        if (c == L'"') result.append(slashes * 2 + 1, L'\\');
        else result.append(slashes, L'\\');
        slashes = 0;
        result += c;
    }
    result.append(slashes * 2, L'\\');
    return result + L"\"";
}

#ifdef EDUPIXEL_MODULAR
void startUpdateCheck() {
    const auto java = payloadRoot + L"\\runtime\\bin\\javaw.exe";
    const auto jar = payloadRoot + L"\\updater.jar";
    const auto command = quote(java) + L" -jar " + quote(jar) + L" " +
                         quote(installationRoot) + L" --check-only";
    std::vector<wchar_t> args(command.begin(), command.end());
    args.push_back(0);
    STARTUPINFOW si{};
    si.cb = sizeof(si);
    PROCESS_INFORMATION pi{};
    if (!CreateProcessW(java.c_str(), args.data(), nullptr, nullptr, FALSE,
                        CREATE_NO_WINDOW, nullptr, payloadRoot.c_str(), &si, &pi)) {
        log(L"Unable to start update check: " + winError(GetLastError()));
        return;
    }
    CloseHandle(pi.hThread);
    updateCheck = pi.hProcess;
}

void pollUpdateCheck() {
    if (!updateCheck || WaitForSingleObject(updateCheck, 0) != WAIT_OBJECT_0) return;
    DWORD result = 1;
    GetExitCodeProcess(updateCheck, &result);
    closeHandle(updateCheck);
    if (result == 10) {
        SetWindowTextW(GetDlgItem(window, Updates), tr(L"بروزرسانی *", L"Updates *"));
        log(L"A new EduPixel version is available. Open Updates to install it.");
    } else if (result == 0) {
        log(L"Update check complete.");
    } else {
        log(L"Update check unavailable. See updater logs or retry manually.");
    }
}

void stopUpdateCheck() {
    if (!updateCheck) return;
    if (WaitForSingleObject(updateCheck, 0) == WAIT_TIMEOUT) {
        TerminateProcess(updateCheck, 1);
        WaitForSingleObject(updateCheck, 2000);
    }
    closeHandle(updateCheck);
}
#endif

#ifdef EDUPIXEL_DESKTOP
void openDesktop() {
    if (url.empty() || stopping || closing || desktop) return;
    const auto directory = payloadRoot + L"\\desktop";
    const auto executable = directory + L"\\EduPixelDesktop.exe";
#ifdef EDUPIXEL_MODULAR
    const auto logPath = logsRoot + L"\\cef.log";
    if (!deployment::rotateLog(logPath, 0)) log(L"CEF log rotation failed.");
#else
    const auto logPath = dataDirectory() + L"\\cef-debug.log";
#endif
    const auto command = quote(executable) + L" --edupixel-url=" + quote(url) +
                         L" --edupixel-log=" + quote(logPath) +
                         L" --edupixel-parent-pid=" + std::to_wstring(GetCurrentProcessId()) +
                         L" --edupixel-relaunch-exe=" + quote(entryPoint);
    std::vector<wchar_t> arguments(command.begin(), command.end());
    arguments.push_back(0);
    STARTUPINFOW si{};
    si.cb = sizeof(si);
    PROCESS_INFORMATION pi{};
    if (!CreateProcessW(executable.c_str(), arguments.data(), nullptr, nullptr, FALSE,
                       0, nullptr, directory.c_str(), &si, &pi)) {
        log(L"CEF launch failed: " + winError(GetLastError()));
        return;
    }
    CloseHandle(pi.hThread);
    desktop = pi.hProcess;
    desktopPid = pi.dwProcessId;
    desktopDeadline = 0;
    EnableWindow(openButton, FALSE);
    log(L"Started embedded Chromium UI.");
}
void pollDesktop() {
    if (!desktop) return;
    if (WaitForSingleObject(desktop, 0) == WAIT_OBJECT_0) {
        DWORD code = 0;
        GetExitCodeProcess(desktop, &code);
        closeHandle(desktop);
        desktopPid = 0;
        desktopDeadline = 0;
        log(L"Desktop process exited (code " + std::to_wstring(code) + L").");
        if (child && activePort && !stopping && !closing) EnableWindow(openButton, TRUE);
        if (!child && !closing) setIdle();
    } else if (desktopDeadline) {
        if (GetTickCount64() >= desktopDeadline) {
            log(L"CEF graceful shutdown timed out.");
            TerminateProcess(desktop, 1);
        } else {
            EnumWindows(closeDesktopWindow, static_cast<LPARAM>(desktopPid));
        }
    }
}
#endif

void processLine(std::string line) {
    if (!line.empty() && line.back() == '\r') line.pop_back();
    const std::string prefix = "EDUPIXEL_READY:";
    if (line.compare(0, prefix.size(), prefix) == 0 && !stopping && !activePort) {
        const std::string value = line.substr(prefix.size());
        if (!value.empty() && value.size() <= 5 && value.find_first_not_of("0123456789") == std::string::npos) {
            const int actual = std::atoi(value.c_str());
            if (actual > 0 && actual <= 65535) {
                activePort = actual;
                setStatus(ServerStatus::Running, L"سامانه در حال اجرا است", L"EduPixel is running");
                url = httpUrl(L"127.0.0.1", actual);
                showWifi();
                EnableWindow(openButton, TRUE);
                log(L"Server started: " + url);
                return;
            }
        }
    }
    if (!line.empty()) log(decode(line));
}
void drainOutput() {
    if (!outputRead) return;
    // Limit each timer tick to keep the UI responsive under heavy logging.
    char buffer[4096];
    for (int i = 0; i < 32; ++i) {
        DWORD available = 0, got = 0;
        if (!PeekNamedPipe(outputRead, nullptr, 0, nullptr, &available, nullptr) || !available) break;
        const DWORD wanted = available < sizeof(buffer) ? available : sizeof(buffer);
        if (!ReadFile(outputRead, buffer, wanted, &got, nullptr) || !got) break;
        pending.append(buffer, got);
        size_t newline;
        while ((newline = pending.find('\n')) != std::string::npos) {
            processLine(pending.substr(0, newline));
            pending.erase(0, newline + 1);
        }
        if (pending.size() > 65536) { processLine(pending); pending.clear(); }
    }
}
void pollChild() {
    if (!child) return;
    drainOutput();
    if (WaitForSingleObject(child, 0) == WAIT_OBJECT_0) {
        drainOutput();
        if (!pending.empty()) { processLine(pending); pending.clear(); }
        DWORD exitCode = 0;
        GetExitCodeProcess(child, &exitCode);
        closeHandle(child); closeHandle(inputWrite); closeHandle(outputRead);
        log(L"Java process exited (code " + std::to_wstring(exitCode) + L").");
        if (startupTimedOut || (!stopping && !activePort))
            setStatus(ServerStatus::Failed, L"راه‌اندازی سامانه ناموفق بود؛ کنسول را بررسی کنید", L"Startup failed; see Console");
        else if (!stopping)
            setStatus(ServerStatus::Failed, L"سامانه به‌طور غیرمنتظره متوقف شد؛ کنسول را بررسی کنید", L"EduPixel exited unexpectedly; see Console");
        else
            setStatus(ServerStatus::Offline, L"سامانه متوقف شد", L"EduPixel stopped");
        stopping = false;
        startupTimedOut = false;
        setIdle();
#ifdef EDUPIXEL_DESKTOP
        stopDesktop();
#else
        if (closing) { removePayload(); DestroyWindow(window); }
#endif
        return;
    }
    if (GetTickCount64() >= deadline) {
        if (stopping) {
            log(L"Graceful stop timed out; terminating the Java process.");
            TerminateProcess(child, 1);
            deadline = GetTickCount64() + 30000;
        } else if (!activePort) {
            log(L"Server startup timed out.");
            startupTimedOut = true;
            setStatus(ServerStatus::Failed, L"زمان راه‌اندازی سامانه به پایان رسید", L"EduPixel startup timed out");
            stop();
        }
    }
}

void startEmbedded() {
    if (child || closing) return;
#ifdef EDUPIXEL_DESKTOP
    if (desktop) return;
#endif
    wchar_t input[16]{};
    GetWindowTextW(portBox, input, 16);
    int requestedPort = 0;
    for (const wchar_t* digit = input; *digit; ++digit) {
        if (*digit < L'0' || *digit > L'9') { requestedPort = 0; break; }
        requestedPort = requestedPort * 10 + (*digit - L'0');
        if (requestedPort > 65535) break;
    }
    if (requestedPort < 1 || requestedPort > 65535) {
        log(L"Enter a port between 1 and 65535.");
        MessageBoxW(window, tr(L"عدد پورت باید بین ۱ و ۶۵۵۳۵ باشد.", L"Enter a port between 1 and 65535."),
                    L"EduPixel", MB_OK | MB_ICONWARNING | (rtl ? MB_RTLREADING | MB_RIGHT : 0));
        SetFocus(portBox);
        return;
    }
    enableIdleCommands(false);
    EnableWindow(portBox, FALSE);
    setStatus(ServerStatus::Busy, L"سامانه در حال راه‌اندازی است", L"Starting EduPixel");
    if (payloadRoot.empty()) {
        log(L"Extracting bundled Java runtime and EduPixel files.");
        if (!unpack()) {
            log(L"Could not extract the embedded package: " + winError(GetLastError()));
            removePayload();
            setStatus(ServerStatus::Failed, L"راه‌اندازی سامانه ناموفق بود؛ کنسول را بررسی کنید", L"Startup failed; see Console");
            setIdle();
            return;
        }
    }
    const std::wstring java = payloadRoot + L"\\runtime\\bin\\java.exe";
    const std::wstring jar = payloadRoot + L"\\edupixel.jar";
    const std::wstring assets = payloadRoot + L"\\public";
    const std::wstring data = dataDirectory();
    SECURITY_ATTRIBUTES sa{sizeof(sa), nullptr, TRUE};
    HANDLE readIn = nullptr, writeOut = nullptr;
    if (!CreatePipe(&readIn, &inputWrite, &sa, 0) ||
        !SetHandleInformation(inputWrite, HANDLE_FLAG_INHERIT, 0) ||
        !CreatePipe(&outputRead, &writeOut, &sa, 0) ||
        !SetHandleInformation(outputRead, HANDLE_FLAG_INHERIT, 0)) {
        const DWORD error = GetLastError();
        closeHandle(readIn); closeHandle(writeOut);
        closeHandle(inputWrite); closeHandle(outputRead);
        log(L"Cannot create Java pipes: " + winError(error));
        setStatus(ServerStatus::Failed, L"راه‌اندازی سامانه ناموفق بود؛ کنسول را بررسی کنید", L"Startup failed; see Console");
        setIdle();
        return;
    }
    STARTUPINFOW si{};
    si.cb = sizeof(si);
    si.dwFlags = STARTF_USESTDHANDLES;
    si.hStdInput = readIn;
    si.hStdOutput = si.hStdError = writeOut;
    PROCESS_INFORMATION pi{};
    std::wstring command = quote(java) + L" -Dfile.encoding=UTF-8 -Djava.net.preferIPv4Stack=true -jar " +
        quote(jar) + L" " + quote(data) + L" " + quote(assets) + L" " + std::to_wstring(requestedPort);
    std::vector<wchar_t> args(command.begin(), command.end());
    args.push_back(0);
    // Use only the bundled executable and avoid inheriting machine-wide JVM options.
    SetEnvironmentVariableW(L"JAVA_TOOL_OPTIONS", nullptr);
    SetEnvironmentVariableW(L"_JAVA_OPTIONS", nullptr);
    SetEnvironmentVariableW(L"JDK_JAVA_OPTIONS", nullptr);
    log(L"Data folder: " + data);
    log(L"Starting bundled Liberica Java on port " + std::to_wstring(requestedPort) + L".");
    BOOL ok = CreateProcessW(java.c_str(), args.data(), nullptr, nullptr, TRUE,
                             CREATE_NO_WINDOW, nullptr, payloadRoot.c_str(), &si, &pi);
    const DWORD error = GetLastError();
    closeHandle(readIn); closeHandle(writeOut);
    if (!ok) {
        closeHandle(inputWrite); closeHandle(outputRead);
        log(L"Cannot launch Java: " + winError(error));
        setStatus(ServerStatus::Failed, L"راه‌اندازی سامانه ناموفق بود؛ کنسول را بررسی کنید", L"Startup failed; see Console");
        setIdle();
        return;
    }
    CloseHandle(pi.hThread);
    child = pi.hProcess;
    stopping = false;
    startupTimedOut = false;
    deadline = GetTickCount64() + 90000;
    pending.clear();
    EnableWindow(stopButton, TRUE);
}

LRESULT CALLBACK consoleProcedure(HWND handle, UINT message, WPARAM wparam, LPARAM lparam) {
    switch (message) {
    case WM_SIZE:
        if (logBox) MoveWindow(logBox, 0, 0, LOWORD(lparam), HIWORD(lparam), TRUE);
        return 0;
    case WM_CLOSE:
        ShowWindow(handle, SW_HIDE);
        SetForegroundWindow(window);
        return 0;
    }
    return DefWindowProcW(handle, message, wparam, lparam);
}

void showConsole() {
    if (IsIconic(consoleWindow)) ShowWindow(consoleWindow, SW_RESTORE);
    else ShowWindow(consoleWindow, SW_SHOW);
    SetForegroundWindow(consoleWindow);
    SetFocus(logBox);
    SendMessageW(logBox, EM_SETSEL, -1, -1);
    SendMessageW(logBox, EM_SCROLLCARET, 0, 0);
}

void layoutMain(HWND handle, int width) {
    const int margin = scale(12), gutter = scale(20), column = scale(136);
    const int buttonHeight = scale(26), gap = scale(7);
    const int controlX = rtl ? width - margin - column : margin;
    const int infoX = rtl ? margin : controlX + column + gutter;
    const int infoWidth = width - 2 * margin - column - gutter;
    if (infoWidth <= 0) return;

    int y = margin;
    auto button = [&](int id) {
        if (HWND item = GetDlgItem(handle, id)) {
            MoveWindow(item, controlX, y, column, buttonHeight, TRUE);
            y += buttonHeight + gap;
        }
    };
    button(StartServer);
    button(Stop);
    button(Open);
    y += scale(4);
    button(Updates);
    button(Logs);
    button(Console);
    y += scale(4);
    if (HWND label = GetDlgItem(handle, PortLabel))
        MoveWindow(label, controlX, y, column, scale(19), TRUE);
    if (portBox) MoveWindow(portBox, controlX, y + scale(22), column, scale(24), TRUE);

    y = margin;
    auto paragraph = [&](int id, HFONT font) {
        HWND item = GetDlgItem(handle, id);
        if (!item) return;
        std::wstring content(GetWindowTextLengthW(item) + 1, L'\0');
        GetWindowTextW(item, &content[0], static_cast<int>(content.size()));
        HDC dc = GetDC(item);
        const int indicatorSize = scale(20), indicatorGap = scale(7);
        const bool status = id == Status;
        const int textWidth = infoWidth - (status ? indicatorSize + indicatorGap : 0);
        if (textWidth <= 0) {
            if (dc) ReleaseDC(item, dc);
            return;
        }
        RECT rect{0, 0, textWidth, 0};
        if (dc) {
            HGDIOBJ previous = SelectObject(dc, font ? font : GetStockObject(DEFAULT_GUI_FONT));
            DrawTextW(dc, content.c_str(), -1, &rect, DT_CALCRECT | DT_WORDBREAK | DT_NOPREFIX |
                      (rtl ? DT_RTLREADING | DT_RIGHT : DT_LEFT));
            SelectObject(dc, previous);
            ReleaseDC(item, dc);
        }
        int height = rect.bottom > 0 ? rect.bottom + scale(4) : scale(28);
        if (status && height < indicatorSize) height = indicatorSize;
        MoveWindow(item, infoX + (status && !rtl ? indicatorSize + indicatorGap : 0),
                   y, textWidth, height, TRUE);
        if (status && statusIndicator)
            MoveWindow(statusIndicator, rtl ? infoX + infoWidth - indicatorSize : infoX,
                       y, indicatorSize, indicatorSize, TRUE);
        y += height + scale(12);
    };
    paragraph(Status, statusFont);
    paragraph(Guide, uiFont);
    if (addressBox) MoveWindow(addressBox, infoX, y, infoWidth, scale(24), TRUE);
    y += scale(32);
    paragraph(NetworkGuide, uiFont);
}

void drawStatusIndicator(const DRAWITEMSTRUCT& item) {
    const RECT& r = item.rcItem;
    FillRect(item.hDC, &r, GetSysColorBrush(COLOR_BTNFACE));
    const int size = r.right - r.left;
    if (serverStatus != ServerStatus::Busy) {
        LPCWSTR resource = IDI_APPLICATION;
        if (serverStatus == ServerStatus::Running) resource = IDI_INFORMATION;
        else if (serverStatus == ServerStatus::Failed) resource = IDI_ERROR;
        if (HICON icon = LoadIconW(nullptr, resource))
            DrawIconEx(item.hDC, r.left, r.top, icon, size, size, 0, nullptr, DI_NORMAL);
        return;
    }

    constexpr POINT offsets[] = {{0, -7}, {5, -5}, {7, 0}, {5, 5},
                                 {0, 7}, {-5, 5}, {-7, 0}, {-5, -5}};
    const int phase = static_cast<int>((GetTickCount64() / 80) % 8);
    const COLORREF foreground = GetSysColor(COLOR_HIGHLIGHT);
    const COLORREF background = GetSysColor(COLOR_BTNFACE);
    const int centerX = r.left + size / 2, centerY = r.top + size / 2;
    const int radius = scale(2);
    HGDIOBJ oldPen = SelectObject(item.hDC, GetStockObject(NULL_PEN));
    for (int i = 0; i < 8; ++i) {
        const int strength = 100 - ((phase - i + 8) % 8) * 11;
        auto blend = [&](int front, int back) { return (front * strength + back * (100 - strength)) / 100; };
        HBRUSH brush = CreateSolidBrush(RGB(blend(GetRValue(foreground), GetRValue(background)),
                                           blend(GetGValue(foreground), GetGValue(background)),
                                           blend(GetBValue(foreground), GetBValue(background))));
        if (!brush) continue;
        HGDIOBJ previous = SelectObject(item.hDC, brush);
        const int x = centerX + scale(offsets[i].x), y = centerY + scale(offsets[i].y);
        Ellipse(item.hDC, x - radius, y - radius, x + radius, y + radius);
        SelectObject(item.hDC, previous);
        DeleteObject(brush);
    }
    SelectObject(item.hDC, oldPen);
}

LRESULT CALLBACK procedure(HWND handle, UINT message, WPARAM wparam, LPARAM lparam) {
    switch (message) {
    case WM_GETMINMAXINFO: {
        auto* limits = reinterpret_cast<MINMAXINFO*>(lparam);
        limits->ptMinTrackSize.x = scale(620);
        limits->ptMinTrackSize.y = scale(380);
        return 0;
    }
    case WM_SIZE:
        layoutMain(handle, LOWORD(lparam));
        return 0;
    case WM_DRAWITEM:
        if (wparam == StatusIndicator) {
            drawStatusIndicator(*reinterpret_cast<const DRAWITEMSTRUCT*>(lparam));
            return TRUE;
        }
        break;
    case WM_COMMAND:
        switch (LOWORD(wparam)) {
#ifdef EDUPIXEL_MODULAR
        case Logs:
            ShellExecuteW(handle, L"open", logsRoot.c_str(), nullptr, nullptr, SW_SHOWNORMAL);
            return 0;
        case Updates:
            if (closing || child || desktop || !IsWindowEnabled(GetDlgItem(handle, Updates))) {
                log(L"Stop the server before updating.");
                MessageBoxW(handle, tr(L"برای بروزرسانی ابتدا سامانه را متوقف کنید.", L"Stop the server before updating."),
                            L"EduPixel", MB_OK | MB_ICONINFORMATION | (rtl ? MB_RTLREADING | MB_RIGHT : 0));
                return 0;
            }
            if (reinterpret_cast<INT_PTR>(ShellExecuteW(handle, L"open",
                    (installationRoot + L"\\EduPixel.exe").c_str(), L"--update",
                    installationRoot.c_str(), SW_SHOWNORMAL)) <= 32) {
                log(L"Could not launch the updater.");
                return 0;
            }
            PostMessageW(handle, CloseConfirmed, 0, 0);
            return 0;
#endif
        case Console: showConsole(); return 0;
        case StartServer: startEmbedded(); return 0;
        case Stop: if (child && !stopping && !closing && confirm(handle, false)) stop(); return 0;
        case Open:
#ifdef EDUPIXEL_DESKTOP
            openDesktop();
#else
            if (!url.empty()) {
                auto result = reinterpret_cast<INT_PTR>(ShellExecuteW(handle, L"open", url.c_str(),
                                                                     nullptr, nullptr, SW_SHOWNORMAL));
                if (result <= 32) log(L"Browser launch failed (" + std::to_wstring(result) + L").");
                else log(L"Opened " + url);
            }
#endif
            return 0;
        }
        break;
    case WM_TIMER:
        if (wparam == IndicatorTimer) {
            if (serverStatus == ServerStatus::Busy) refreshIndicator();
            return 0;
        }
        if (wparam != PollTimer) return 0;
#ifdef EDUPIXEL_MODULAR
        pollUpdateCheck();
#endif
        pollChild();
#ifdef EDUPIXEL_DESKTOP
        pollDesktop();
        if (closing && !child && !desktop) {
            removePayload();
            DestroyWindow(handle);
            return 0;
        }
#endif
        if (activePort && !stopping && GetTickCount64() >= nextWifi) {
            showWifi();
            nextWifi = GetTickCount64() + 3000;
        }
        return 0;
    case WM_CLOSE:
        if (closing || !confirm(handle, true)) return 0;
        // fall through
    case CloseConfirmed:
        if (closing) return 0;
        closing = true;
        enableIdleCommands(false);
#ifdef EDUPIXEL_MODULAR
        stopUpdateCheck();
#endif
#ifdef EDUPIXEL_DESKTOP
        if (child || desktop) { stop(); return 0; }
#else
        if (child) { stop(); return 0; }
#endif
        removePayload();
        DestroyWindow(handle);
        return 0;
    case WM_DESTROY:
        KillTimer(handle, PollTimer);
        KillTimer(handle, IndicatorTimer);
        if (consoleWindow && IsWindow(consoleWindow)) DestroyWindow(consoleWindow);
        if (consoleFont) DeleteObject(consoleFont);
        if (statusFont) DeleteObject(statusFont);
        if (uiFont) DeleteObject(uiFont);
        if (fontResource) RemoveFontMemResourceEx(fontResource);
        PostQuitMessage(0);
        return 0;
    }
    return DefWindowProcW(handle, message, wparam, lparam);
}
}

int WINAPI WinMain(HINSTANCE instance, HINSTANCE, LPSTR, int show) {
    // Remove the working directory from the process's legacy DLL search path.
    SetDllDirectoryW(L"");
    SetProcessDPIAware();
    InitCommonControls();
    std::vector<wchar_t> ownPath(32768);
    DWORD length = GetModuleFileNameW(nullptr, ownPath.data(), static_cast<DWORD>(ownPath.size()));
    if (!length || length >= ownPath.size()) return 1;
    exePath.assign(ownPath.data(), length);
    entryPoint = exePath;
    edupixel::taskbar::setProcessIdentity();
#ifdef EDUPIXEL_MODULAR
    int argc = 0;
    auto argv = CommandLineToArgvW(GetCommandLineW(), &argc);
    if (argv && argc == 2) {
        const std::wstring argument = argv[1];
        const std::wstring prefix = L"--session-handle=";
        if (argument.rfind(prefix, 0) == 0) {
            UINT_PTR value = 0;
            bool valid = argument.size() > prefix.size();
            for (size_t i = prefix.size(); valid && i < argument.size(); ++i) {
                const wchar_t digit = argument[i];
                if (digit < L'0' || digit > L'9' ||
                    value > (static_cast<UINT_PTR>(-1) - static_cast<UINT_PTR>(digit - L'0')) / 10)
                    valid = false;
                else value = value * 10 + static_cast<UINT_PTR>(digit - L'0');
            }
            if (!valid || !value || !SetHandleInformation(reinterpret_cast<HANDLE>(value), HANDLE_FLAG_INHERIT, 0)) {
                LocalFree(argv);
                return 1;
            }
        }
    }
    if (argv) LocalFree(argv);
    payloadRoot = exePath.substr(0, exePath.find_last_of(L"\\/"));
    const auto versions = payloadRoot.substr(0, payloadRoot.find_last_of(L"\\/"));
    installationRoot = versions.substr(0, versions.find_last_of(L"\\/"));
    entryPoint = installationRoot + L"\\EduPixel.exe";
    if (!deployment::paths(installationRoot, dataRoot, logsRoot)) {
        MessageBoxW(nullptr, tr(L"آماده‌سازی پوشه‌های داده و گزارش ممکن نشد. داده‌های موجود بازنویسی نشده‌اند.", L"Unable to prepare EduPixel data and log folders. Existing data has not been overwritten."),
                    L"EduPixel", MB_OK | MB_ICONERROR);
        return 1;
    }
#endif
    WNDCLASSW type{};
    type.lpfnWndProc = procedure;
    type.hInstance = instance;
    type.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    type.hIcon = LoadIconW(instance, MAKEINTRESOURCEW(101));
    type.hbrBackground = reinterpret_cast<HBRUSH>(COLOR_BTNFACE + 1);
    type.lpszClassName = L"EduPixelPortableJavaLauncher";
    if (!RegisterClassW(&type)) return 1;
    window = CreateWindowW(type.lpszClassName, L"EduPixel",
                           WS_OVERLAPPEDWINDOW, CW_USEDEFAULT, CW_USEDEFAULT,
                           scale(760), scale(460), nullptr, nullptr, instance, nullptr);
    if (!window) return 1;
    SendMessageW(window, WM_SETICON, ICON_SMALL, reinterpret_cast<LPARAM>(LoadImageW(instance, MAKEINTRESOURCEW(101), IMAGE_ICON, GetSystemMetrics(SM_CXSMICON), GetSystemMetrics(SM_CYSMICON), LR_SHARED)));
    const bool taskbarConfigured = edupixel::taskbar::setWindowIdentity(window, entryPoint);
    HRSRC resource = FindResourceW(instance, MAKEINTRESOURCEW(201), RT_RCDATA);
    if (resource) {
        HGLOBAL loaded = LoadResource(instance, resource);
        DWORD count = 0;
        if (loaded) fontResource = AddFontMemResourceEx(LockResource(loaded),
            SizeofResource(instance, resource), nullptr, &count);
    }
    auto makeFont = [&](int height, int weight, const wchar_t* face) {
        return CreateFontW(-scale(height), 0, 0, 0, weight, FALSE, FALSE, FALSE,
                           DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS,
                           CLEARTYPE_QUALITY, DEFAULT_PITCH, face);
    };
    const wchar_t* face = fontResource ? L"Vazirmatn" : L"Segoe UI";
    uiFont = makeFont(13, FW_NORMAL, face);
    statusFont = makeFont(16, FW_BOLD, face);
    consoleFont = makeFont(12, FW_NORMAL, L"Consolas");
    auto control = [&](HWND parent, DWORD ex, const wchar_t* kind, const wchar_t* title,
                       DWORD style, int id, HFONT font) {
        HWND item = CreateWindowExW(ex, kind, title, WS_CHILD | WS_VISIBLE | style, 0, 0, 1, 1,
                                   parent, reinterpret_cast<HMENU>(static_cast<INT_PTR>(id)), instance, nullptr);
        SendMessageW(item, WM_SETFONT, reinterpret_cast<WPARAM>(font ? font : GetStockObject(DEFAULT_GUI_FONT)), TRUE);
        return item;
    };
    const DWORD reading = rtl ? WS_EX_RTLREADING : 0;
    const DWORD paragraphStyle = SS_NOPREFIX | (rtl ? SS_RIGHT : SS_LEFT);
    control(window, reading, L"BUTTON", tr(L"شروع", L"Start"), WS_TABSTOP, StartServer, uiFont);
    stopButton = control(window, reading, L"BUTTON", tr(L"توقف", L"Stop"),
                         WS_TABSTOP | WS_DISABLED, Stop, uiFont);
    openButton = control(window, reading, L"BUTTON", tr(L"رابط کاربری", L"Open interface"),
                         WS_TABSTOP | WS_DISABLED, Open, uiFont);
#ifdef EDUPIXEL_MODULAR
    control(window, reading, L"BUTTON", tr(L"بروزرسانی", L"Updates"), WS_TABSTOP, Updates, uiFont);
    control(window, reading, L"BUTTON", tr(L"گزارش‌ها", L"Logs"), WS_TABSTOP, Logs, uiFont);
#endif
    control(window, reading, L"BUTTON", tr(L"کنسول", L"Console"), WS_TABSTOP, Console, uiFont);
    control(window, reading, L"STATIC", tr(L"پورت:", L"Port:"), paragraphStyle, PortLabel, uiFont);
    portBox = control(window, WS_EX_CLIENTEDGE, L"EDIT", L"80",
                      WS_TABSTOP | ES_NUMBER | ES_AUTOHSCROLL | ES_LEFT, Port, uiFont);
    if (portBox) SendMessageW(portBox, EM_SETLIMITTEXT, 5, 0);
    statusIndicator = control(window, 0, L"STATIC", L"", SS_OWNERDRAW, StatusIndicator, nullptr);
    statusLabel = control(window, reading, L"STATIC", tr(L"سامانه خاموش است", L"EduPixel is stopped"),
                          paragraphStyle, Status, statusFont);
    control(window, reading, L"STATIC",
            tr(L"برای شروع برنامه، روی دکمه شروع بزنید و منتظر بمانید تا پیام اجرا شدن سامانه را ببینید. پس از آن دکمه رابط کاربری فعال می‌شود. برای دیدن رابط کاربری برنامه و ورود به پیش‌خوان مدیریت، روی دکمه رابط کاربری بزنید.\r\n\r\nبرای توقف برنامه از دکمه توقف استفاده کنید.",
               L"To start EduPixel, press Start and wait until the system is running. The Open interface button will then become available. Press it to open the management dashboard.\r\n\r\nTo stop EduPixel, press Stop."),
            paragraphStyle, Guide, uiFont);
    addressBox = control(window, 0, L"EDIT",
                         tr(L"آدرس شبکه پس از راه‌اندازی نمایش داده می‌شود.", L"Wi-Fi address will appear after startup."),
                         ES_READONLY | ES_AUTOHSCROLL | ES_LEFT | WS_TABSTOP, Address, uiFont);
    control(window, reading, L"STATIC",
            tr(L"برای دسترسی دستگاه‌های دیگر، شنود روی همه رابط‌های شبکه را در ادوپیکسل فعال کنید.",
               L"For other devices on Wi-Fi, enable listening on all interfaces in EduPixel."),
            paragraphStyle, NetworkGuide, uiFont);

    WNDCLASSW consoleType = type;
    consoleType.lpfnWndProc = consoleProcedure;
    consoleType.lpszClassName = L"EduPixelLauncherConsole";
    if (!RegisterClassW(&consoleType)) return 1;
    consoleWindow = CreateWindowW(consoleType.lpszClassName, tr(L"کنسول ادوپیکسل", L"EduPixel Console"),
                                  WS_OVERLAPPEDWINDOW, CW_USEDEFAULT, CW_USEDEFAULT,
                                  scale(760), scale(420), window, nullptr, instance, nullptr);
    if (!consoleWindow) return 1;
    logBox = control(consoleWindow, 0, L"EDIT", L"", ES_LEFT | ES_MULTILINE | ES_READONLY |
                     ES_AUTOHSCROLL | ES_AUTOVSCROLL | WS_VSCROLL | WS_HSCROLL | WS_TABSTOP, Log, consoleFont);
    if (!logBox) return 1;
    SendMessageW(logBox, EM_SETLIMITTEXT, 1024 * 1024, 0);
    RECT consoleArea{};
    GetClientRect(consoleWindow, &consoleArea);
    MoveWindow(logBox, 0, 0, consoleArea.right, consoleArea.bottom, TRUE);
    ShowWindow(window, show);
    RECT area;
    GetClientRect(window, &area);
    SendMessageW(window, WM_SIZE, 0, MAKELPARAM(area.right, area.bottom));
    SetTimer(window, PollTimer, 250, nullptr);
    if (!taskbarConfigured) log(L"Unable to configure Windows taskbar identity.");
    log(L"Choose a port and press Start.");
    SetFocus(portBox);
#ifdef EDUPIXEL_MODULAR
    startUpdateCheck();
#endif

    MSG msg;
    while (GetMessageW(&msg, nullptr, 0, 0) > 0) {
        if ((msg.hwnd != window && !IsChild(window, msg.hwnd)) || !IsDialogMessageW(window, &msg)) {
            TranslateMessage(&msg);
            DispatchMessageW(&msg);
        }
    }
    return 0;
}
