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
#include <iterator>
#include <string>
#include <thread>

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

HWND g_hwnd = nullptr;
HANDLE g_job = nullptr;
HANDLE g_nodeProcess = nullptr;
ComPtr<ICoreWebView2Controller> g_controller;
ComPtr<ICoreWebView2> g_webview;
std::wstring g_appUrl;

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

std::wstring ExtractJsonField(const std::wstring& json, const std::wstring& key) {
    std::wstring needle = L"\"" + key + L"\"";
    size_t pos = json.find(needle);
    if (pos == std::wstring::npos) return {};
    pos = json.find(L':', pos + needle.size());
    if (pos == std::wstring::npos) return {};
    pos = json.find(L'"', pos + 1);
    if (pos == std::wstring::npos) return {};
    std::wstring value;
    for (size_t i = pos + 1; i < json.size(); ++i) {
        wchar_t ch = json[i];
        if (ch == L'\\' && i + 1 < json.size()) {
            wchar_t nxt = json[++i];
            if (nxt == L'"' || nxt == L'\\' || nxt == L'/') {
                value.push_back(nxt);
            } else if (nxt == L'n') {
                value.push_back(L'\n');
            } else if (nxt == L'r') {
                value.push_back(L'\r');
            } else if (nxt == L't') {
                value.push_back(L'\t');
            } else {
                value.push_back(nxt);
            }
        } else if (ch == L'"') {
            return value;
        } else {
            value.push_back(ch);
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

bool LaunchSilentUpdateAndRestart(const std::wstring& installerPath) {
    if (installerPath.size() < 5) return false;
    std::wstring ext = installerPath.substr(installerPath.size() - 4);
    for (auto& c : ext) c = static_cast<wchar_t>(towlower(c));
    if (ext != L".exe") return false;
    DWORD attrs = GetFileAttributesW(installerPath.c_str());
    if (attrs == INVALID_FILE_ATTRIBUTES || (attrs & FILE_ATTRIBUTE_DIRECTORY)) return false;

    wchar_t tempDir[MAX_PATH]{};
    DWORD tempLen = GetTempPathW(static_cast<DWORD>(std::size(tempDir)), tempDir);
    if (tempLen == 0) return false;

    std::wstring batPath = std::wstring(tempDir) + L"fm_music_apply_update.cmd";
    std::wstring exePath = GetExeDirectory() + L"\\FM Music.exe";

    std::wstring script =
        L"@echo off\r\n"
        L"chcp 65001 >nul\r\n"
        L"timeout /t 2 /nobreak >nul\r\n"
        L"\"" + installerPath + L"\" /S\r\n"
        L"timeout /t 1 /nobreak >nul\r\n"
        L"start \"\" \"" + exePath + L"\"\r\n"
        L"del \"" + installerPath + L"\" >nul 2>&1\r\n"
        L"del \"%~f0\" >nul 2>&1\r\n";

    std::string utf8Script = WideToUtf8(script);
    HANDLE hFile = CreateFileW(
        batPath.c_str(),
        GENERIC_WRITE,
        0,
        nullptr,
        CREATE_ALWAYS,
        FILE_ATTRIBUTE_NORMAL,
        nullptr
    );
    if (hFile == INVALID_HANDLE_VALUE) return false;
    DWORD written = 0;
    BOOL okWrite = WriteFile(hFile, utf8Script.data(), static_cast<DWORD>(utf8Script.size()), &written, nullptr);
    CloseHandle(hFile);
    if (!okWrite) return false;

    STARTUPINFOW si{};
    si.cb = sizeof(si);
    si.dwFlags = STARTF_USESHOWWINDOW;
    si.wShowWindow = SW_HIDE;

    PROCESS_INFORMATION pi{};
    std::wstring cmdLine = L"cmd.exe /C \"" + batPath + L"\"";
    BOOL created = CreateProcessW(
        nullptr,
        &cmdLine[0],
        nullptr,
        nullptr,
        FALSE,
        CREATE_NO_WINDOW | DETACHED_PROCESS | CREATE_NEW_PROCESS_GROUP,
        nullptr,
        tempDir,
        &si,
        &pi
    );
    if (!created) return false;
    CloseHandle(pi.hThread);
    CloseHandle(pi.hProcess);
    return true;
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
    SetEnvironmentVariableW(L"PORT", L"0");
    SetEnvironmentVariableW(L"FM_STATIC_DIST_DIR", distDir.c_str());
    SetEnvironmentVariableW(L"FM_GITHUB_REPO", L"AmRohanOnly/FM-Music-");
    SetEnvironmentVariableW(L"FM_APP_VERSION", Utf8ToWide(FM_APP_VERSION).c_str());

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
    DWORD startTick = GetTickCount();
    const std::string marker = "http://127.0.0.1:";

    while (GetTickCount() - startTick < 15000) {
        DWORD available = 0;
        if (PeekNamedPipe(hReadPipe, nullptr, 0, nullptr, &available, nullptr) && available > 0) {
            DWORD toRead = available < sizeof(buf) ? available : static_cast<DWORD>(sizeof(buf));
            DWORD readBytes = 0;
            if (ReadFile(hReadPipe, buf, toRead, &readBytes, nullptr) && readBytes > 0) {
                accumulated.append(buf, readBytes);
                size_t idx = accumulated.find(marker);
                if (idx != std::string::npos) {
                    size_t end = idx + marker.size();
                    while (end < accumulated.size() && accumulated[end] >= '0' && accumulated[end] <= '9') {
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
        } else {
            DWORD exitCode = 0;
            if (GetExitCodeProcess(g_nodeProcess, &exitCode) && exitCode != STILL_ACTIVE) {
                break;
            }
            Sleep(25);
        }
    }

    CloseHandle(hReadPipe);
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

                            std::wstring versionWide = Utf8ToWide(FM_APP_VERSION);
                            std::wstring bridgeScript =
                                L"(() => {"
                                L"  if (window.fmDesktop) return;"
                                L"  window.fmDesktop = {"
                                L"    isElectron: true,"
                                L"    hasNativeTitleBar: true,"
                                L"    hasNativeUpdater: true,"
                                L"    platform: 'win32',"
                                L"    appVersion: '" + versionWide + L"',"
                                L"    openExternal: (url) => {"
                                L"      try { window.chrome.webview.postMessage(JSON.stringify({ type: 'openExternal', url: String(url || '') })); return Promise.resolve(true); }"
                                L"      catch { return Promise.resolve(false); }"
                                L"    },"
                                L"    runInstaller: (installerPath) => {"
                                L"      try { window.chrome.webview.postMessage(JSON.stringify({ type: 'runInstaller', path: String(installerPath || '') })); return Promise.resolve(true); }"
                                L"      catch { return Promise.resolve(false); }"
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
                                                    PostMessageW(hwnd, WM_CLOSE, 0, 0);
                                                }
                                            } else if (type == L"updateTitleBar") {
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
                                            if (uri.rfind(g_appUrl, 0) != 0) {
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

        case WM_CLOSE:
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
    EnableDpiAwareness();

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
    int showCmd = (nCmdShow == SW_HIDE || nCmdShow == SW_SHOWMINIMIZED || nCmdShow == SW_SHOWMINNOACTIVE)
        ? SW_SHOWNORMAL
        : nCmdShow;
    ShowWindow(g_hwnd, showCmd);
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
