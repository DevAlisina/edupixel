#define WINVER 0x0601
#define _WIN32_WINNT 0x0601
#define UNICODE
#define _UNICODE
#include <windows.h>
#include <shellapi.h>
#include "../branding/taskbar.h"
#include <string>
#include <vector>

namespace {
int fail(const wchar_t* message) {
    MessageBoxW(nullptr, message, L"EduPixel", MB_OK | MB_ICONERROR);
    return 1;
}

struct Handle {
    HANDLE value;
    ~Handle() { if (value != INVALID_HANDLE_VALUE && value) CloseHandle(value); }
};

std::wstring quoted(const std::wstring& path) { return L"\"" + path + L"\""; }
}

int WINAPI WinMain(HINSTANCE, HINSTANCE, LPSTR, int) {
    SetDllDirectoryW(L"");
    std::vector<wchar_t> path(32768);
    const DWORD length = GetModuleFileNameW(nullptr, path.data(), static_cast<DWORD>(path.size()));
    if (!length || length >= path.size()) return 1;
    const std::wstring exe(path.data(), length);
    const auto root = exe.substr(0, exe.find_last_of(L"\\/"));
    int argc = 0;
    auto argv = CommandLineToArgvW(GetCommandLineW(), &argc);
    const bool updating = argv && argc == 2 && std::wstring(argv[1]) == L"--update";
    if (argv) LocalFree(argv);
    if (!updating) edupixel::taskbar::setProcessIdentity();
    SECURITY_ATTRIBUTES lockAttributes{sizeof(lockAttributes), nullptr, TRUE};
    Handle lock{INVALID_HANDLE_VALUE};
    for (int attempt = 0; attempt < (updating ? 100 : 1); ++attempt) {
        lock.value = CreateFileW((root + L"\\session.lock").c_str(), GENERIC_READ | GENERIC_WRITE,
                                0, &lockAttributes, OPEN_ALWAYS, FILE_ATTRIBUTE_NORMAL, nullptr);
        if (lock.value != INVALID_HANDLE_VALUE) break;
        if (updating) Sleep(150);
    }
    if (lock.value == INVALID_HANDLE_VALUE) return fail(L"Close EduPixel before starting another session.");
    Handle pointer{CreateFileW((root + L"\\current.txt").c_str(), GENERIC_READ, FILE_SHARE_READ,
                               nullptr, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, nullptr)};
    char id[66]{};
    DWORD count = 0;
    if (pointer.value == INVALID_HANDLE_VALUE || !ReadFile(pointer.value, id, sizeof(id), &count, nullptr)
        || count != 64) return fail(L"Invalid installation version.");
    for (unsigned i = 0; i < 64; ++i)
        if (!((id[i] >= '0' && id[i] <= '9') || (id[i] >= 'a' && id[i] <= 'f')))
            return fail(L"Invalid installation version.");
    CloseHandle(pointer.value);
    pointer.value = INVALID_HANDLE_VALUE;
    const auto version = root + L"\\versions\\" + std::wstring(id, id + 64);
    const auto program = version + (updating ? L"\\runtime\\bin\\javaw.exe" : L"\\EduPixelLauncher.exe");
    auto command = quoted(program);
    if (updating) command += L" -jar " + quoted(version + L"\\updater.jar") + L" " + quoted(root);
    else command += L" --session-handle=" + std::to_wstring(reinterpret_cast<UINT_PTR>(lock.value));
    SetEnvironmentVariableW(L"JAVA_TOOL_OPTIONS", nullptr);
    SetEnvironmentVariableW(L"_JAVA_OPTIONS", nullptr);
    SetEnvironmentVariableW(L"JDK_JAVA_OPTIONS", nullptr);
    std::vector<wchar_t> arguments(command.begin(), command.end());
    arguments.push_back(0);
    STARTUPINFOW si{};
    si.cb = sizeof(si);
    PROCESS_INFORMATION pi{};
    if (!CreateProcessW(program.c_str(), arguments.data(), nullptr, nullptr, updating ? FALSE : TRUE,
                        0, nullptr, version.c_str(), &si, &pi))
        return fail(L"Could not start the selected installation.");
    Handle process{pi.hProcess}, thread{pi.hThread};
    WaitForSingleObject(process.value, INFINITE);
    DWORD result = 1;
    GetExitCodeProcess(process.value, &result);
    return static_cast<int>(result);
}
