#pragma once
#include <windows.h>
#include <shlobj.h>
#include <string>

namespace deployment {
inline bool exists(const std::wstring& path) {
    return GetFileAttributesW(path.c_str()) != INVALID_FILE_ATTRIBUTES;
}

inline bool directory(const std::wstring& path) {
    if (!CreateDirectoryW(path.c_str(), nullptr) && GetLastError() != ERROR_ALREADY_EXISTS)
        return false;
    const DWORD attrs = GetFileAttributesW(path.c_str());
    return attrs != INVALID_FILE_ATTRIBUTES && (attrs & FILE_ATTRIBUTE_DIRECTORY);
}

inline bool paths(const std::wstring& root, std::wstring& data, std::wstring& logs) {
    if (!exists(root + L"\\installed.mode")) {
        data = root + L"\\EduPixel-data";
        logs = data + L"\\logs";
        return directory(data) && directory(logs);
    }
    wchar_t local[MAX_PATH]{};
    if (FAILED(SHGetFolderPathW(nullptr, CSIDL_LOCAL_APPDATA, nullptr, SHGFP_TYPE_CURRENT, local)))
        return false;
    const std::wstring base = std::wstring(local) + L"\\EduPixel";
    const std::wstring legacy = std::wstring(local) + L"\\EduPixel-experimental-data";
    data = base + L"\\data";
    logs = base + L"\\logs";
    if (!directory(base)) return false;
    if (exists(legacy)) {
        HANDLE lock = CreateFileW((base + L"\\data.lock").c_str(), GENERIC_READ | GENERIC_WRITE,
                                  0, nullptr, OPEN_ALWAYS, FILE_ATTRIBUTE_NORMAL, nullptr);
        if (lock == INVALID_HANDLE_VALUE) return false;
        const bool migrated = !exists(legacy) || (!exists(data) && MoveFileExW(legacy.c_str(), data.c_str(), 0));
        CloseHandle(lock);
        if (!migrated) return false;
    }
    return directory(data) && directory(logs);
}

inline bool rotateLog(const std::wstring& path, LONGLONG limit = 2 * 1024 * 1024) {
    WIN32_FILE_ATTRIBUTE_DATA info{};
    if (!GetFileAttributesExW(path.c_str(), GetFileExInfoStandard, &info))
        return GetLastError() == ERROR_FILE_NOT_FOUND;
    ULARGE_INTEGER size{};
    size.HighPart = info.nFileSizeHigh;
    size.LowPart = info.nFileSizeLow;
    if (size.QuadPart < static_cast<ULONGLONG>(limit)) return true;
    for (int i = 3; i >= 1; --i) {
        const std::wstring from = i == 1 ? path : path + L"." + std::to_wstring(i - 1);
        const std::wstring to = path + L"." + std::to_wstring(i);
        if (exists(from) && !MoveFileExW(from.c_str(), to.c_str(), MOVEFILE_REPLACE_EXISTING))
            return false;
    }
    return true;
}

inline bool appendLog(const std::wstring& path, const std::wstring& message) {
    if (!rotateLog(path)) return false;
    const int count = WideCharToMultiByte(CP_UTF8, 0, message.data(), static_cast<int>(message.size()),
                                          nullptr, 0, nullptr, nullptr);
    if (count <= 0) return false;
    std::string utf8(count, '\0');
    if (!WideCharToMultiByte(CP_UTF8, 0, message.data(), static_cast<int>(message.size()),
                             &utf8[0], count, nullptr, nullptr)) return false;
    HANDLE file = CreateFileW(path.c_str(), FILE_APPEND_DATA, FILE_SHARE_READ | FILE_SHARE_WRITE,
                              nullptr, OPEN_ALWAYS, FILE_ATTRIBUTE_NORMAL, nullptr);
    if (file == INVALID_HANDLE_VALUE) return false;
    DWORD written = 0;
    const bool ok = WriteFile(file, utf8.data(), static_cast<DWORD>(utf8.size()), &written, nullptr)
                    && written == static_cast<DWORD>(utf8.size());
    CloseHandle(file);
    return ok;
}
}
