#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#ifndef NOMINMAX
#define NOMINMAX
#endif
#ifndef WM_DPICHANGED
#define WM_DPICHANGED 0x02E0
#endif

#include <windows.h>
#include <dwmapi.h>
#include <objbase.h>
#include <shellapi.h>
#include <shlobj.h>
#include <wrl.h>
#include <wrl/client.h>

#include <algorithm>
#include <cwctype>
#include <iterator>
#include <string>
#include <thread>
#include <vector>

#include "WebView2.h"

#if __has_include("../version.h")
#include "../version.h"
#endif

#ifndef FM_APP_VERSION
#define FM_APP_VERSION "1.0.0"
#endif

#define IDI_APP_ICON 101

using Microsoft::WRL::Callback;
using Microsoft::WRL::ComPtr;

namespace {

constexpr wchar_t kWindowClass[] = L"FMMusicMainWindow";
constexpr wchar_t kSingleInstanceMutex[] = L"Local\\FMMusicDesktopSingleton";
constexpr wchar_t kPrefsRegSubkey[] = L"Software\\FM Music";
constexpr wchar_t kWindowPlacementValue[] = L"WindowPlacement";

HWND g_hwnd = nullptr;
HANDLE g_job = nullptr;
HANDLE g_nodeProcess = nullptr;
ComPtr<ICoreWebView2Controller> g_controller;
ComPtr<ICoreWebView2> g_webview;
std::wstring g_appUrl;

void SaveWindowPlacementToRegistry(HWND hwnd) {
    if (!hwnd) return;
    WINDOWPLACEMENT wp{};
    wp.length = sizeof(wp);
    if (!GetWindowPlacement(hwnd, &wp)) return;
    HKEY hKey = nullptr;
    if (RegCreateKeyExW(HKEY_CURRENT_USER, kPrefsRegSubkey, 0, nullptr, 0, KEY_SET_VALUE, nullptr, &hKey, nullptr) == ERROR_SUCCESS) {
        RegSetValueExW(hKey, kWindowPlacementValue, 0, REG_BINARY, reinterpret_cast<const BYTE*>(&wp), sizeof(wp));
        RegCloseKey(hKey);
    }
}

bool LoadWindowPlacementFromRegistry(WINDOWPLACEMENT& outWp) {
    WINDOWPLACEMENT wp{};
    DWORD dataSize = sizeof(wp);
    DWORD type = 0;
    HKEY hKey = nullptr;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, kPrefsRegSubkey, 0, KEY_READ, &hKey) != ERROR_SUCCESS) {
        return false;
    }
    LSTATUS st = RegQueryValueExW(hKey, kWindowPlacementValue, nullptr, &type, reinterpret_cast<BYTE*>(&wp), &dataSize);
    RegCloseKey(hKey);
    if (st != ERROR_SUCCESS || type != REG_BINARY || dataSize != sizeof(wp) || wp.length != sizeof(wp)) {
        return false;
    }
    if (wp.rcNormalPosition.right - wp.rcNormalPosition.left < 480 ||
        wp.rcNormalPosition.bottom - wp.rcNormalPosition.top < 360) {
        return false;
    }
    if (!MonitorFromRect(&wp.rcNormalPosition, MONITOR_DEFAULTTONULL)) {
        return false;
    }
    if (wp.showCmd == SW_SHOWMINIMIZED || wp.showCmd == SW_MINIMIZE || wp.showCmd == SW_SHOWMINNOACTIVE || wp.showCmd == SW_HIDE) {
        wp.showCmd = SW_SHOWNORMAL;
    }
    outWp = wp;
    return true;
}

std::wstring EscapeJsSingleQuoted(const std::wstring& input) {
    std::wstring out;
    out.reserve(input.size());
    for (wchar_t ch : input) {
        if (ch == L'\\' || ch == L'\'') {
            out.push_back(L'\\');
        }
        if (ch != L'\r' && ch != L'\n') {
            out.push_back(ch);
        }
    }
    return out;
}

std::wstring Utf8ToWide(const std::string& input) {
    if (input.empty()) return {};
    int needed = MultiByteToWideChar(CP_UTF8, 0, input.c_str(), static_cast<int>(input.size()), nullptr, 0);
    if (needed <= 0) return {};
    std::wstring out(needed, L'\0');
    MultiByteToWideChar(CP_UTF8, 0, input.c_str(), static_cast<int>(input.size()), &out[0], needed);
    return out;
}

std::wstring GetExeDirectory() {
    wchar_t buf[MAX_PATH * 2]{};
    DWORD len = GetModuleFileNameW(nullptr, buf, static_cast<DWORD>(std::size(buf)));
    std::wstring full(buf, len);
    size_t pos = full.find_last_of(L"\\/");
    return (pos == std::wstring::npos) ? L"." : full.substr(0, pos);
}

std::wstring GetLocalAppDataDir() {
    wchar_t path[MAX_PATH]{};
    if (SUCCEEDED(SHGetFolderPathW(nullptr, CSIDL_LOCAL_APPDATA, nullptr, 0, path))) {
        return std::wstring(path) + L"\\FM Music\\WebView2Data";
    }
    return GetExeDirectory() + L"\\WebView2Data";
}

void EnableDpiAwareness() {
    HMODULE user32 = GetModuleHandleW(L"user32.dll");
    if (user32) {
        using SetDpiCtxFn = BOOL(WINAPI*)(HANDLE);
        auto fn = reinterpret_cast<SetDpiCtxFn>(
            GetProcAddress(user32, "SetProcessDpiAwarenessContext")
        );
        if (fn && fn(reinterpret_cast<HANDLE>(static_cast<INT_PTR>(-4)))) {
            return;
        }
    }
    SetProcessDPIAware();
}

void ApplyDarkWindowFrame(HWND hwnd) {
    BOOL dark = TRUE;
    DwmSetWindowAttribute(hwnd, 20 /* DWMWA_USE_IMMERSIVE_DARK_MODE */, &dark, sizeof(dark));
    COLORREF captionBlack = RGB(0, 0, 0);
    DwmSetWindowAttribute(hwnd, 35 /* DWMWA_CAPTION_COLOR */, &captionBlack, sizeof(captionBlack));
}

bool ParseHexColorRef(const std::wstring& hex, COLORREF& outColor) {
    if (hex.size() != 7 || hex[0] != L'#') return false;
    try {
        unsigned long rgb = std::stoul(hex.substr(1), nullptr, 16);
        BYTE r = static_cast<BYTE>((rgb >> 16) & 0xFF);
        BYTE g = static_cast<BYTE>((rgb >> 8) & 0xFF);
        BYTE b = static_cast<BYTE>(rgb & 0xFF);
        outColor = RGB(r, g, b);
        return true;
    } catch (...) {
        return false;
    }
}

bool ParseJsonStringLiteral(const std::wstring& json, size_t& pos, std::wstring& out) {
    if (pos >= json.size() || json[pos] != L'"') return false;
    ++pos;
    out.clear();
    while (pos < json.size()) {
        wchar_t ch = json[pos++];
        if (ch == L'"') {
            return true;
        }
        if (ch == L'\\') {
            if (pos >= json.size()) return false;
            wchar_t nxt = json[pos++];
            switch (nxt) {
                case L'"':
                case L'\\':
                case L'/':
                    out.push_back(nxt);
                    break;
                case L'b':
                    out.push_back(L'\b');
                    break;
                case L'f':
                    out.push_back(L'\f');
                    break;
                case L'n':
                    out.push_back(L'\n');
                    break;
                case L'r':
                    out.push_back(L'\r');
                    break;
                case L't':
                    out.push_back(L'\t');
                    break;
                case L'u': {
                    if (pos + 4 > json.size()) return false;
                    wchar_t code = 0;
                    for (int k = 0; k < 4; ++k) {
                        wchar_t hex = json[pos++];
                        code <<= 4;
                        if (hex >= L'0' && hex <= L'9') code |= (hex - L'0');
                        else if (hex >= L'a' && hex <= L'f') code |= (hex - L'a' + 10);
                        else if (hex >= L'A' && hex <= L'F') code |= (hex - L'A' + 10);
                        else return false;
                    }
                    out.push_back(code);
                    break;
                }
                default:
                    out.push_back(nxt);
                    break;
            }
        } else {
            out.push_back(ch);
        }
    }
    return false;
}

void SkipJsonWhitespace(const std::wstring& json, size_t& pos) {
    while (pos < json.size() && (json[pos] == L' ' || json[pos] == L'\t' || json[pos] == L'\r' || json[pos] == L'\n')) {
        ++pos;
    }
}

void SkipJsonValue(const std::wstring& json, size_t& pos) {
    SkipJsonWhitespace(json, pos);
    if (pos >= json.size()) return;
    if (json[pos] == L'"') {
        std::wstring discarded;
        ParseJsonStringLiteral(json, pos, discarded);
        return;
    }
    if (json[pos] == L'{' || json[pos] == L'[') {
        int nested = 0;
        while (pos < json.size()) {
            wchar_t c = json[pos];
            if (c == L'"') {
                std::wstring discarded;
                if (!ParseJsonStringLiteral(json, pos, discarded)) return;
                continue;
            }
            if (c == L'{' || c == L'[') ++nested;
            else if (c == L'}' || c == L']') {
                --nested;
                ++pos;
                if (nested <= 0) return;
                continue;
            }
            ++pos;
        }
        return;
    }
    while (pos < json.size() && json[pos] != L',' && json[pos] != L'}' && json[pos] != L']') {
        ++pos;
    }
}

std::wstring ExtractJsonField(const std::wstring& json, const std::wstring& key) {
    size_t pos = 0;
    SkipJsonWhitespace(json, pos);
    if (pos >= json.size() || json[pos] != L'{') return {};
    ++pos;

    while (pos < json.size()) {
        SkipJsonWhitespace(json, pos);
        if (pos >= json.size() || json[pos] == L'}') break;
        if (json[pos] == L',') {
            ++pos;
            continue;
        }
        if (json[pos] != L'"') break;

        std::wstring parsedKey;
        if (!ParseJsonStringLiteral(json, pos, parsedKey)) break;
        SkipJsonWhitespace(json, pos);
        if (pos >= json.size() || json[pos] != L':') break;
        ++pos;
        SkipJsonWhitespace(json, pos);

        if (pos < json.size() && json[pos] == L'"') {
            std::wstring parsedVal;
            if (!ParseJsonStringLiteral(json, pos, parsedVal)) break;
            if (parsedKey == key) {
                return parsedVal;
            }
        } else {
            SkipJsonValue(json, pos);
        }
    }
    return {};
}

std::string WideToUtf8(const std::wstring& input) {
    if (input.empty()) return {};
    int needed = WideCharToMultiByte(CP_UTF8, 0, input.c_str(), static_cast<int>(input.size()), nullptr, 0, nullptr, nullptr);
    if (needed <= 0) return {};
    std::string out(needed, '\0');
    WideCharToMultiByte(CP_UTF8, 0, input.c_str(), static_cast<int>(input.size()), &out[0], needed, nullptr, nullptr);
    return out;
}

bool HasUnsafePathChars(const std::wstring& value) {
    for (wchar_t ch : value) {
        if (ch < 0x20 || ch == L'&' || ch == L'|' || ch == L'<' || ch == L'>' ||
            ch == L'^' || ch == L'%' || ch == L'"' || ch == L';' || ch == L'`') {
            return true;
        }
    }
    return false;
}

bool IsUncOrDevicePath(const std::wstring& value) {
    if (value.rfind(L"\\\\", 0) == 0 || value.rfind(L"//", 0) == 0) return true;
    return false;
}

bool HasDotDotSegment(const std::wstring& value) {
    size_t start = 0;
    while (start <= value.size()) {
        size_t sep = value.find_first_of(L"\\/", start);
        std::wstring seg = (sep == std::wstring::npos)
            ? value.substr(start)
            : value.substr(start, sep - start);
        if (seg == L"..") return true;
        if (sep == std::wstring::npos) break;
        start = sep + 1;
    }
    return false;
}

std::wstring CanonicalizeWinPath(const std::wstring& raw) {
    if (raw.empty() || HasUnsafePathChars(raw) || IsUncOrDevicePath(raw) || HasDotDotSegment(raw)) {
        return {};
    }
    DWORD needed = GetFullPathNameW(raw.c_str(), 0, nullptr, nullptr);
    if (needed == 0 || needed > 32768) return {};
    std::vector<wchar_t> fullBuf(needed + 1, L'\0');
    DWORD fullLen = GetFullPathNameW(raw.c_str(), needed + 1, fullBuf.data(), nullptr);
    if (fullLen == 0 || fullLen > needed) return {};
    std::wstring canon(fullBuf.data(), fullLen);
    if (IsUncOrDevicePath(canon) || HasUnsafePathChars(canon) || HasDotDotSegment(canon)) {
        return {};
    }
    DWORD longNeeded = GetLongPathNameW(canon.c_str(), nullptr, 0);
    if (longNeeded > 0 && longNeeded <= 32768) {
        std::vector<wchar_t> longBuf(longNeeded + 1, L'\0');
        DWORD longLen = GetLongPathNameW(canon.c_str(), longBuf.data(), longNeeded + 1);
        if (longLen > 0 && longLen <= longNeeded) {
            canon.assign(longBuf.data(), longLen);
        }
    }
    return canon;
}

std::wstring GetCanonicalTempUpdateDir() {
    wchar_t tempBuf[MAX_PATH * 2]{};
    DWORD tempLen = GetTempPathW(static_cast<DWORD>(std::size(tempBuf)), tempBuf);
    if (tempLen == 0 || tempLen >= std::size(tempBuf)) return {};
    std::wstring rawDir = std::wstring(tempBuf, tempLen);
    if (!rawDir.empty() && rawDir.back() != L'\\' && rawDir.back() != L'/') {
        rawDir.push_back(L'\\');
    }
    rawDir += L"FMMusicUpdate\\";
    CreateDirectoryW(rawDir.c_str(), nullptr);
    std::wstring canon = CanonicalizeWinPath(rawDir);
    if (canon.empty()) return {};
    if (canon.back() != L'\\') canon.push_back(L'\\');
    return canon;
}

bool ValidateInstallerPath(const std::wstring& rawInstallerPath, std::wstring& outCanonInstaller, std::wstring& outCanonUpdateDir) {
    std::wstring canonUpdateDir = GetCanonicalTempUpdateDir();
    std::wstring canonInstaller = CanonicalizeWinPath(rawInstallerPath);
    if (canonUpdateDir.empty() || canonInstaller.empty()) return false;
    if (canonInstaller.size() <= canonUpdateDir.size()) return false;
    if (_wcsnicmp(canonInstaller.c_str(), canonUpdateDir.c_str(), canonUpdateDir.size()) != 0) return false;
    if (canonInstaller.size() < 5) return false;
    std::wstring ext = canonInstaller.substr(canonInstaller.size() - 4);
    if (_wcsicmp(ext.c_str(), L".exe") != 0) return false;

    DWORD attrs = GetFileAttributesW(canonInstaller.c_str());
    if (attrs == INVALID_FILE_ATTRIBUTES) return false;
    if ((attrs & FILE_ATTRIBUTE_DIRECTORY) || (attrs & FILE_ATTRIBUTE_REPARSE_POINT)) return false;

    outCanonInstaller = std::move(canonInstaller);
    outCanonUpdateDir = std::move(canonUpdateDir);
    return true;
}

bool IsSameAppUrlPrefix(const std::wstring& uri) {
    if (g_appUrl.empty() || uri.rfind(g_appUrl, 0) != 0) return false;
    if (uri.size() == g_appUrl.size()) return true;
    wchar_t boundary = uri[g_appUrl.size()];
    return boundary == L'/' || boundary == L'?' || boundary == L'#';
}

bool IsAppServerSource(ICoreWebView2WebMessageReceivedEventArgs* args) {
    if (!args || g_appUrl.empty()) return false;
    LPWSTR rawSource = nullptr;
    if (FAILED(args->get_Source(&rawSource)) || !rawSource) return false;
    std::wstring source(rawSource);
    CoTaskMemFree(rawSource);
    return IsSameAppUrlPrefix(source);
}

bool LaunchSilentUpdateAndRestart(const std::wstring& rawInstallerPath) {
    std::wstring canonInstaller;
    std::wstring canonUpdateDir;
    if (!ValidateInstallerPath(rawInstallerPath, canonInstaller, canonUpdateDir)) {
        return false;
    }

    wchar_t selfBuf[MAX_PATH * 4]{};
    DWORD selfLen = GetModuleFileNameW(nullptr, selfBuf, static_cast<DWORD>(std::size(selfBuf)));
    if (selfLen == 0 || selfLen >= std::size(selfBuf)) return false;
    std::wstring canonSelfExe = CanonicalizeWinPath(std::wstring(selfBuf, selfLen));
    if (canonSelfExe.empty()) return false;

    std::wstring helperExe = canonUpdateDir + L"fm_updater_helper.exe";
    if (!CopyFileW(canonSelfExe.c_str(), helperExe.c_str(), FALSE)) {
        return false;
    }

    STARTUPINFOW si{};
    si.cb = sizeof(si);
    si.dwFlags = STARTF_USESHOWWINDOW;
    si.wShowWindow = SW_HIDE;

    PROCESS_INFORMATION pi{};
    std::wstring cmdLine =
        L"\"" + helperExe + L"\" --fm-apply-update \"" + canonInstaller + L"\" \"" + canonSelfExe + L"\"";
    BOOL created = CreateProcessW(
        helperExe.c_str(),
        &cmdLine[0],
        nullptr,
        nullptr,
        FALSE,
        CREATE_NO_WINDOW | DETACHED_PROCESS | CREATE_NEW_PROCESS_GROUP,
        nullptr,
        canonUpdateDir.c_str(),
        &si,
        &pi
    );
    if (!created) {
        DeleteFileW(helperExe.c_str());
        return false;
    }
    CloseHandle(pi.hThread);
    CloseHandle(pi.hProcess);
    return true;
}

int RunSelfUpdateHelper(const std::wstring& rawInstallerPath, const std::wstring& rawTargetExePath) {
    std::wstring canonInstaller;
    std::wstring canonUpdateDir;
    if (!ValidateInstallerPath(rawInstallerPath, canonInstaller, canonUpdateDir)) {
        return 1;
    }

    std::wstring canonTargetExe = CanonicalizeWinPath(rawTargetExePath);
    if (canonTargetExe.empty() || canonTargetExe.size() < 5) return 1;
    std::wstring targetExt = canonTargetExe.substr(canonTargetExe.size() - 4);
    if (_wcsicmp(targetExt.c_str(), L".exe") != 0) return 1;

    Sleep(1500);

    STARTUPINFOW si{};
    si.cb = sizeof(si);
    si.dwFlags = STARTF_USESHOWWINDOW;
    si.wShowWindow = SW_HIDE;

    PROCESS_INFORMATION pi{};
    std::wstring installerCmd = L"\"" + canonInstaller + L"\" /S";
    BOOL started = CreateProcessW(
        canonInstaller.c_str(),
        &installerCmd[0],
        nullptr,
        nullptr,
        FALSE,
        CREATE_NO_WINDOW,
        nullptr,
        canonUpdateDir.c_str(),
        &si,
        &pi
    );
    if (!started) {
        return 1;
    }

    WaitForSingleObject(pi.hProcess, 180000);
    DWORD exitCode = 1;
    GetExitCodeProcess(pi.hProcess, &exitCode);
    CloseHandle(pi.hThread);
    CloseHandle(pi.hProcess);

    DeleteFileW(canonInstaller.c_str());
    if (exitCode != 0) {
        return 1;
    }

    DWORD targetAttrs = GetFileAttributesW(canonTargetExe.c_str());
    if (targetAttrs != INVALID_FILE_ATTRIBUTES &&
        !(targetAttrs & FILE_ATTRIBUTE_DIRECTORY) &&
        !(targetAttrs & FILE_ATTRIBUTE_REPARSE_POINT)) {
        size_t slashPos = canonTargetExe.find_last_of(L"\\/");
        std::wstring workDir = (slashPos == std::wstring::npos) ? canonUpdateDir : canonTargetExe.substr(0, slashPos);
        STARTUPINFOW launchSi{};
        launchSi.cb = sizeof(launchSi);
        PROCESS_INFORMATION launchPi{};
        if (CreateProcessW(
                canonTargetExe.c_str(),
                nullptr,
                nullptr,
                nullptr,
                FALSE,
                0,
                nullptr,
                workDir.c_str(),
                &launchSi,
                &launchPi)) {
            CloseHandle(launchPi.hThread);
            CloseHandle(launchPi.hProcess);
        }
    }
    return 0;
}

void CleanupUpdateArtifacts() {
    wchar_t tempBuf[MAX_PATH * 2]{};
    DWORD tempLen = GetTempPathW(static_cast<DWORD>(std::size(tempBuf)), tempBuf);
    if (tempLen > 0 && tempLen < std::size(tempBuf)) {
        std::wstring legacyBat = std::wstring(tempBuf, tempLen) + L"fm_music_apply_update.cmd";
        DeleteFileW(legacyBat.c_str());
        std::wstring helperExe = std::wstring(tempBuf, tempLen) + L"FMMusicUpdate\\fm_updater_helper.exe";
        DeleteFileW(helperExe.c_str());
    }
}

void OpenExternalBrowser(const std::wstring& url) {
    if (url.rfind(L"https://", 0) == 0 || url.rfind(L"http://", 0) == 0) {
        ShellExecuteW(nullptr, L"open", url.c_str(), nullptr, nullptr, SW_SHOWNORMAL);
    }
}

void ResizeWebView() {
    if (!g_controller || !g_hwnd) return;
    RECT bounds{};
    GetClientRect(g_hwnd, &bounds);
    g_controller->put_Bounds(bounds);
}

bool LaunchLocalBackend(const std::wstring& exeDir, std::wstring& outUrl) {
    std::wstring nodeExe = exeDir + L"\\runtime\\node.exe";
    std::wstring serverScript = exeDir + L"\\app\\server.cjs";
    std::wstring distDir = exeDir + L"\\app\\dist";

    SetEnvironmentVariableW(L"NODE_ENV", L"production");
    SetEnvironmentVariableW(L"FM_FORCE_STATIC", L"1");
    SetEnvironmentVariableW(L"HOST", L"127.0.0.1");
    SetEnvironmentVariableW(L"FM_STATIC_DIST_DIR", distDir.c_str());
    SetEnvironmentVariableW(L"FM_GITHUB_REPO", L"AmRohanOnly/FM-Music-");
    SetEnvironmentVariableW(L"FM_APP_VERSION", Utf8ToWide(FM_APP_VERSION).c_str());

    // Try fixed high ports first so WebView2 keeps the same http://127.0.0.1:<port>
    // origin (localStorage, IndexedDB, SW caches) across restarts and updates.
    const wchar_t* candidatePorts[] = { L"47321", L"47322", L"47323", L"0" };

    for (const wchar_t* candidatePort : candidatePorts) {
        SetEnvironmentVariableW(L"PORT", candidatePort);

        SECURITY_ATTRIBUTES sa{};
        sa.nLength = sizeof(sa);
        sa.bInheritHandle = TRUE;

        HANDLE hReadPipe = nullptr;
        HANDLE hWritePipe = nullptr;
        if (!CreatePipe(&hReadPipe, &hWritePipe, &sa, 0)) {
            return false;
        }
        SetHandleInformation(hReadPipe, HANDLE_FLAG_INHERIT, 0);

        g_job = CreateJobObjectW(nullptr, nullptr);
        if (g_job) {
            JOBOBJECT_EXTENDED_LIMIT_INFORMATION jeli{};
            jeli.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
            SetInformationJobObject(g_job, JobObjectExtendedLimitInformation, &jeli, sizeof(jeli));
        }

        STARTUPINFOW si{};
        si.cb = sizeof(si);
        si.dwFlags = STARTF_USESTDHANDLES | STARTF_USESHOWWINDOW;
        si.wShowWindow = SW_HIDE;
        si.hStdOutput = hWritePipe;
        si.hStdError = hWritePipe;
        si.hStdInput = nullptr;

        PROCESS_INFORMATION pi{};
        std::wstring cmdLine = L"\"" + nodeExe + L"\" \"" + serverScript + L"\"";

        BOOL created = CreateProcessW(
            nodeExe.c_str(),
            &cmdLine[0],
            nullptr,
            nullptr,
            TRUE,
            CREATE_NO_WINDOW | CREATE_SUSPENDED,
            nullptr,
            exeDir.c_str(),
            &si,
            &pi
        );

        CloseHandle(hWritePipe);
        if (!created) {
            CloseHandle(hReadPipe);
            if (g_job) {
                CloseHandle(g_job);
                g_job = nullptr;
            }
            return false;
        }

        if (g_job) {
            AssignProcessToJobObject(g_job, pi.hProcess);
        }
        ResumeThread(pi.hThread);
        CloseHandle(pi.hThread);
        g_nodeProcess = pi.hProcess;

        std::string accumulated;
        char buf[1024];
        ULONGLONG startTick = GetTickCount64();
        const std::string marker = "http://127.0.0.1:";

        while (GetTickCount64() - startTick < 15000) {
            DWORD available = 0;
            if (PeekNamedPipe(hReadPipe, nullptr, 0, nullptr, &available, nullptr) && available > 0) {
                DWORD toRead = available < sizeof(buf) ? available : static_cast<DWORD>(sizeof(buf));
                DWORD readBytes = 0;
                if (ReadFile(hReadPipe, buf, toRead, &readBytes, nullptr) && readBytes > 0) {
                    accumulated.append(buf, readBytes);
                    size_t idx = accumulated.find(marker);
                    if (idx != std::string::npos) {
                        size_t lineEnd = accumulated.find('\n', idx);
                        if (lineEnd != std::string::npos) {
                            size_t end = idx + marker.size();
                            while (end < lineEnd && accumulated[end] >= '0' && accumulated[end] <= '9') {
                                ++end;
                            }
                            if (end > idx + marker.size()) {
                                outUrl = Utf8ToWide(accumulated.substr(idx, end - idx));
                                std::thread([hReadPipe]() {
                                    char drain[1024];
                                    DWORD n = 0;
                                    while (ReadFile(hReadPipe, drain, sizeof(drain), &n, nullptr) && n > 0) {}
                                    CloseHandle(hReadPipe);
                                }).detach();
                                return true;
                            }
                        }
                    }
                }
            } else {
                DWORD exitCode = 0;
                if (GetExitCodeProcess(g_nodeProcess, &exitCode) && exitCode != STILL_ACTIVE) {
                    break;
                }
                Sleep(25);
            }
        }

        CloseHandle(hReadPipe);
        if (g_nodeProcess) {
            TerminateProcess(g_nodeProcess, 0);
            CloseHandle(g_nodeProcess);
            g_nodeProcess = nullptr;
        }
        if (g_job) {
            CloseHandle(g_job);
            g_job = nullptr;
        }
    }

    return false;
}

void InitializeWebView(HWND hwnd) {
    std::wstring userDataDir = GetLocalAppDataDir();
    CreateCoreWebView2EnvironmentWithOptions(
        nullptr,
        userDataDir.c_str(),
        nullptr,
        Callback<ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler>(
            [hwnd](HRESULT envResult, ICoreWebView2Environment* env) -> HRESULT {
                if (FAILED(envResult) || !env) {
                    int choice = MessageBoxW(
                        hwnd,
                        L"Microsoft Edge WebView2 Runtime is required to run FM Music.\n\nClick OK to open the FM Music web interface in your browser.",
                        L"FM Music",
                        MB_OKCANCEL | MB_ICONINFORMATION
                    );
                    if (choice == IDOK && !g_appUrl.empty()) {
                        OpenExternalBrowser(g_appUrl);
                    }
                    return envResult;
                }

                env->CreateCoreWebView2Controller(
                    hwnd,
                    Callback<ICoreWebView2CreateCoreWebView2ControllerCompletedHandler>(
                        [hwnd](HRESULT ctrlResult, ICoreWebView2Controller* controller) -> HRESULT {
                            if (FAILED(ctrlResult) || !controller) {
                                int choice = MessageBoxW(
                                    hwnd,
                                    L"Unable to initialize the embedded Edge WebView2 view.\n\nClick OK to open FM Music in your default browser.",
                                    L"FM Music",
                                    MB_OKCANCEL | MB_ICONWARNING
                                );
                                if (choice == IDOK && !g_appUrl.empty()) {
                                    OpenExternalBrowser(g_appUrl);
                                }
                                return ctrlResult;
                            }

                            g_controller = controller;
                            g_controller->get_CoreWebView2(&g_webview);

                            ComPtr<ICoreWebView2Controller2> controller2;
                            if (SUCCEEDED(g_controller.As(&controller2))) {
                                COREWEBVIEW2_COLOR bg{255, 0, 0, 0};
                                controller2->put_DefaultBackgroundColor(bg);
                            }

                            ComPtr<ICoreWebView2Settings> settings;
                            if (SUCCEEDED(g_webview->get_Settings(&settings))) {
                                settings->put_AreDefaultContextMenusEnabled(TRUE);
                                settings->put_AreDevToolsEnabled(FALSE);
                                settings->put_IsStatusBarEnabled(FALSE);
                                settings->put_IsZoomControlEnabled(FALSE);
                            }

                            std::wstring versionWide = EscapeJsSingleQuoted(Utf8ToWide(FM_APP_VERSION));
                            std::wstring bridgeScript =
                                L"(() => {"
                                L"  if (window.fmDesktop) return;"
                                L"  let installerResolver = null;"
                                L"  try {"
                                L"    window.chrome.webview.addEventListener('message', (ev) => {"
                                L"      const data = ev && ev.data;"
                                L"      if (data && data.type === 'runInstallerResult' && installerResolver) {"
                                L"        const fn = installerResolver;"
                                L"        installerResolver = null;"
                                L"        fn(Boolean(data.ok));"
                                L"      }"
                                L"    });"
                                L"  } catch {}"
                                L"  window.fmDesktop = {"
                                L"    isElectron: true,"
                                L"    hasNativeTitleBar: true,"
                                L"    hasNativeUpdater: true,"
                                L"    platform: 'win32',"
                                L"    arch: 'x64',"
                                L"    appVersion: '" + versionWide + L"',"
                                L"    openExternal: (url) => {"
                                L"      try { window.chrome.webview.postMessage(JSON.stringify({ type: 'openExternal', url: String(url || '') })); return Promise.resolve(true); }"
                                L"      catch { return Promise.resolve(false); }"
                                L"    },"
                                L"    runInstaller: (installerPath) => {"
                                L"      try {"
                                L"        return new Promise((resolve) => {"
                                L"          const timer = setTimeout(() => { installerResolver = null; resolve(false); }, 8000);"
                                L"          installerResolver = (ok) => { clearTimeout(timer); resolve(ok); };"
                                L"          window.chrome.webview.postMessage(JSON.stringify({ type: 'runInstaller', path: String(installerPath || '') }));"
                                L"        });"
                                L"      } catch { return Promise.resolve(false); }"
                                L"    },"
                                L"    updateTitleBar: (bgColor, symbolColor) => {"
                                L"      try { window.chrome.webview.postMessage(JSON.stringify({ type: 'updateTitleBar', bgColor: String(bgColor || '#000000'), symbolColor: String(symbolColor || '#B8C4FF') })); }"
                                L"      catch {}"
                                L"      return Promise.resolve();"
                                L"    }"
                                L"  };"
                                L"})();";
                            g_webview->AddScriptToExecuteOnDocumentCreated(bridgeScript.c_str(), nullptr);

                            EventRegistrationToken msgToken{};
                            g_webview->add_WebMessageReceived(
                                Callback<ICoreWebView2WebMessageReceivedEventHandler>(
                                    [hwnd](ICoreWebView2*, ICoreWebView2WebMessageReceivedEventArgs* args) -> HRESULT {
                                        if (!IsAppServerSource(args)) {
                                            return S_OK;
                                        }
                                        LPWSTR rawMsg = nullptr;
                                        if (SUCCEEDED(args->TryGetWebMessageAsString(&rawMsg)) && rawMsg) {
                                            std::wstring msg(rawMsg);
                                            CoTaskMemFree(rawMsg);
                                            std::wstring type = ExtractJsonField(msg, L"type");
                                            if (type == L"openExternal") {
                                                OpenExternalBrowser(ExtractJsonField(msg, L"url"));
                                            } else if (type == L"runInstaller") {
                                                std::wstring instPath = ExtractJsonField(msg, L"path");
                                                if (LaunchSilentUpdateAndRestart(instPath)) {
                                                    if (g_webview) {
                                                        g_webview->PostWebMessageAsJson(L"{\"type\":\"runInstallerResult\",\"ok\":true}");
                                                    }
                                                    PostMessageW(hwnd, WM_CLOSE, 0, 0);
                                                } else if (g_webview) {
                                                    g_webview->PostWebMessageAsJson(L"{\"type\":\"runInstallerResult\",\"ok\":false}");
                                                }
                                            } else if (type == L"updateTitleBar") {
                                                COLORREF bgColor{};
                                                if (ParseHexColorRef(ExtractJsonField(msg, L"bgColor"), bgColor)) {
                                                    DwmSetWindowAttribute(hwnd, 35 /* DWMWA_CAPTION_COLOR */, &bgColor, sizeof(bgColor));
                                                    double luma = 0.2126 * GetRValue(bgColor) + 0.7152 * GetGValue(bgColor) + 0.0722 * GetBValue(bgColor);
                                                    BOOL dark = (luma < 128.0) ? TRUE : FALSE;
                                                    DwmSetWindowAttribute(hwnd, 20 /* DWMWA_USE_IMMERSIVE_DARK_MODE */, &dark, sizeof(dark));
                                                }
                                                COLORREF symColor{};
                                                if (ParseHexColorRef(ExtractJsonField(msg, L"symbolColor"), symColor)) {
                                                    DwmSetWindowAttribute(hwnd, 36 /* DWMWA_TEXT_COLOR */, &symColor, sizeof(symColor));
                                                }
                                            }
                                        }
                                        return S_OK;
                                    }
                                ).Get(),
                                &msgToken
                            );

                            EventRegistrationToken newWinToken{};
                            g_webview->add_NewWindowRequested(
                                Callback<ICoreWebView2NewWindowRequestedEventHandler>(
                                    [](ICoreWebView2*, ICoreWebView2NewWindowRequestedEventArgs* args) -> HRESULT {
                                        LPWSTR rawUri = nullptr;
                                        if (SUCCEEDED(args->get_Uri(&rawUri)) && rawUri) {
                                            std::wstring uri(rawUri);
                                            CoTaskMemFree(rawUri);
                                            if (!IsSameAppUrlPrefix(uri)) {
                                                OpenExternalBrowser(uri);
                                                args->put_Handled(TRUE);
                                            }
                                        }
                                        return S_OK;
                                    }
                                ).Get(),
                                &newWinToken
                            );

                            ResizeWebView();
                            g_controller->put_IsVisible(TRUE);
                            if (GetForegroundWindow() == hwnd) {
                                g_controller->MoveFocus(COREWEBVIEW2_MOVE_FOCUS_REASON_PROGRAMMATIC);
                            }
                            g_webview->Navigate(g_appUrl.c_str());
                            return S_OK;
                        }
                    ).Get()
                );
                return S_OK;
            }
        ).Get()
    );
}

LRESULT CALLBACK WindowProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_SIZE:
            if (wParam != SIZE_MINIMIZED) {
                ResizeWebView();
            }
            return 0;

        case WM_DPICHANGED: {
            const RECT* suggested = reinterpret_cast<const RECT*>(lParam);
            if (suggested) {
                SetWindowPos(
                    hwnd,
                    nullptr,
                    suggested->left,
                    suggested->top,
                    suggested->right - suggested->left,
                    suggested->bottom - suggested->top,
                    SWP_NOZORDER | SWP_NOACTIVATE
                );
            }
            ResizeWebView();
            return 0;
        }

        case WM_GETMINMAXINFO: {
            RECT wa{};
            int minW = 720;
            int minH = 520;
            if (SystemParametersInfoW(SPI_GETWORKAREA, 0, &wa, 0)) {
                int workW = wa.right - wa.left;
                int workH = wa.bottom - wa.top;
                minW = (std::min)(820, (std::max)(480, workW - 32));
                minH = (std::min)(580, (std::max)(400, workH - 32));
            }
            auto* mmi = reinterpret_cast<MINMAXINFO*>(lParam);
            mmi->ptMinTrackSize.x = minW;
            mmi->ptMinTrackSize.y = minH;
            return 0;
        }

        case WM_SETFOCUS:
            if (g_controller) {
                g_controller->MoveFocus(COREWEBVIEW2_MOVE_FOCUS_REASON_PROGRAMMATIC);
            }
            return 0;

        case WM_ENDSESSION:
            if (wParam) {
                SaveWindowPlacementToRegistry(hwnd);
            }
            return 0;

        case WM_CLOSE:
            SaveWindowPlacementToRegistry(hwnd);
            DestroyWindow(hwnd);
            return 0;

        case WM_DESTROY:
            if (g_controller) {
                g_controller->Close();
                g_controller.Reset();
            }
            g_webview.Reset();
            if (g_nodeProcess) {
                TerminateProcess(g_nodeProcess, 0);
                CloseHandle(g_nodeProcess);
                g_nodeProcess = nullptr;
            }
            if (g_job) {
                CloseHandle(g_job);
                g_job = nullptr;
            }
            PostQuitMessage(0);
            return 0;

        default:
            return DefWindowProcW(hwnd, msg, wParam, lParam);
    }
}

}  // namespace

int WINAPI wWinMain(HINSTANCE hInstance, HINSTANCE, PWSTR, int nCmdShow) {
    int argc = 0;
    LPWSTR* argv = CommandLineToArgvW(GetCommandLineW(), &argc);
    if (argv && argc >= 4 && wcscmp(argv[1], L"--fm-apply-update") == 0) {
        std::wstring instArg(argv[2]);
        std::wstring targetArg(argv[3]);
        LocalFree(argv);
        return RunSelfUpdateHelper(instArg, targetArg);
    }
    if (argv) {
        LocalFree(argv);
    }

    EnableDpiAwareness();
    CleanupUpdateArtifacts();

    HANDLE mutex = CreateMutexW(nullptr, TRUE, kSingleInstanceMutex);
    if (GetLastError() == ERROR_ALREADY_EXISTS) {
        HWND existing = FindWindowW(kWindowClass, nullptr);
        if (existing) {
            if (IsIconic(existing)) {
                ShowWindow(existing, SW_RESTORE);
            } else if (!IsWindowVisible(existing)) {
                ShowWindow(existing, SW_SHOWNORMAL);
            }
            SetForegroundWindow(existing);
        }
        if (mutex) CloseHandle(mutex);
        return 0;
    }

    CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED);

    std::wstring exeDir = GetExeDirectory();
    if (!LaunchLocalBackend(exeDir, g_appUrl)) {
        MessageBoxW(
            nullptr,
            L"Unable to start FM Music local streaming service.",
            L"FM Music",
            MB_OK | MB_ICONERROR
        );
        if (g_job) CloseHandle(g_job);
        if (mutex) CloseHandle(mutex);
        CoUninitialize();
        return 1;
    }

    HICON appIcon = LoadIconW(hInstance, MAKEINTRESOURCEW(IDI_APP_ICON));

    WNDCLASSEXW wc{};
    wc.cbSize = sizeof(wc);
    wc.lpfnWndProc = WindowProc;
    wc.hInstance = hInstance;
    wc.hIcon = appIcon;
    wc.hIconSm = appIcon;
    wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    wc.hbrBackground = CreateSolidBrush(RGB(0, 0, 0));
    wc.lpszClassName = kWindowClass;
    RegisterClassExW(&wc);

    RECT workArea{0, 0, GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN)};
    SystemParametersInfoW(SPI_GETWORKAREA, 0, &workArea, 0);
    int workW = static_cast<int>((std::max)(640L, workArea.right - workArea.left));
    int workH = static_cast<int>((std::max)(480L, workArea.bottom - workArea.top));
    int width = (std::min)(1240, (std::max)(640, workW - 40));
    int height = (std::min)(820, (std::max)(480, workH - 40));
    int x = static_cast<int>(workArea.left) + (std::max)(0, (workW - width) / 2);
    int y = static_cast<int>(workArea.top) + (std::max)(0, (workH - height) / 2);

    g_hwnd = CreateWindowExW(
        0,
        kWindowClass,
        L"FM Music",
        WS_OVERLAPPEDWINDOW | WS_CLIPCHILDREN,
        x,
        y,
        width,
        height,
        nullptr,
        nullptr,
        hInstance,
        nullptr
    );

    if (!g_hwnd) {
        if (g_job) CloseHandle(g_job);
        if (mutex) CloseHandle(mutex);
        CoUninitialize();
        return 1;
    }

    ApplyDarkWindowFrame(g_hwnd);
    WINDOWPLACEMENT savedWp{};
    if (LoadWindowPlacementFromRegistry(savedWp)) {
        if (nCmdShow == SW_SHOWMAXIMIZED) {
            savedWp.showCmd = SW_SHOWMAXIMIZED;
        }
        SetWindowPlacement(g_hwnd, &savedWp);
    } else {
        int showCmd = (nCmdShow == SW_HIDE || nCmdShow == SW_SHOWMINIMIZED || nCmdShow == SW_SHOWMINNOACTIVE)
            ? SW_SHOWNORMAL
            : nCmdShow;
        ShowWindow(g_hwnd, showCmd);
    }
    UpdateWindow(g_hwnd);
    SetForegroundWindow(g_hwnd);
    InitializeWebView(g_hwnd);

    MSG msg{};
    while (GetMessageW(&msg, nullptr, 0, 0)) {
        TranslateMessage(&msg);
        DispatchMessageW(&msg);
    }

    if (mutex) CloseHandle(mutex);
    CoUninitialize();
    return static_cast<int>(msg.wParam);
}
