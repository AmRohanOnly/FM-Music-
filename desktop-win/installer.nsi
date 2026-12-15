Unicode True
!include "MUI2.nsh"
!include "x64.nsh"
!include "LogicLib.nsh"
!include "FileFunc.nsh"
!insertmacro un.GetParameters
!insertmacro un.GetOptions
!insertmacro GetSize

!ifndef APP_VERSION
  !define APP_VERSION "1.0.0"
!endif
!ifndef OUT_FILE
  !define OUT_FILE "..\dist-win\FM-Music-Setup-${APP_VERSION}.exe"
!endif

!define APP_NAME "FM Music"
!define EXE_NAME "FM Music.exe"
!define PUBLISHER "FM Music"
!define REG_UNINSTALL "Software\Microsoft\Windows\CurrentVersion\Uninstall\FMMusic"

Name "${APP_NAME} ${APP_VERSION}"
OutFile "${OUT_FILE}"
InstallDir "$LOCALAPPDATA\FM Music"
InstallDirRegKey HKCU "${REG_UNINSTALL}" "InstallLocation"
RequestExecutionLevel user

SetCompressor /SOLID lzma
SetCompressorDictSize 32

!define MUI_ABORTWARNING
!define MUI_ICON "..\electron\assets\icon.ico"
!define MUI_UNICON "..\electron\assets\icon.ico"
!define MUI_FINISHPAGE_RUN "$INSTDIR\${EXE_NAME}"
!define MUI_FINISHPAGE_RUN_TEXT "Launch FM Music"

!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH

!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES

!insertmacro MUI_LANGUAGE "English"

Function EnsureWebView2Runtime
  ReadRegStr $0 HKLM "SOFTWARE\WOW6432Node\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}" "pv"
  ${If} $0 != ""
    Return
  ${EndIf}
  ReadRegStr $0 HKCU "Software\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}" "pv"
  ${If} $0 != ""
    Return
  ${EndIf}

  DetailPrint "Installing Microsoft Edge WebView2 Runtime..."
  nsExec::ExecToLog 'powershell -NoProfile -ExecutionPolicy Bypass -Command "try { Invoke-WebRequest -UseBasicParsing -Uri ''https://go.microsoft.com/fwlink/p/?LinkId=2124703'' -OutFile ''$TEMP\MicrosoftEdgeWebView2Setup.exe'' } catch {}"'
  Pop $0
  ${If} ${FileExists} "$TEMP\MicrosoftEdgeWebView2Setup.exe"
    ExecWait '"$TEMP\MicrosoftEdgeWebView2Setup.exe" /silent /install' $1
    Delete "$TEMP\MicrosoftEdgeWebView2Setup.exe"
  ${EndIf}
FunctionEnd

Section "FM Music" SecMain
  SectionIn RO

  ; Close running instance and child node runtime before updating files
  nsExec::ExecToLog 'taskkill /F /T /IM "${EXE_NAME}"'
  Pop $0
  Sleep 350

  Call EnsureWebView2Runtime

  ; Replace old hashed frontend assets, server bundle, and node runtime cleanly without touching WebView2Data
  RMDir /r "$INSTDIR\app\dist\assets"
  RMDir /r "$INSTDIR\app"
  RMDir /r "$INSTDIR\runtime"

  SetOutPath "$INSTDIR"
  File /r "..\dist-win-stage\*.*"

  WriteUninstaller "$INSTDIR\Uninstall.exe"

  ; Shortcuts
  CreateDirectory "$SMPROGRAMS\${APP_NAME}"
  CreateShortCut "$SMPROGRAMS\${APP_NAME}\${APP_NAME}.lnk" "$INSTDIR\${EXE_NAME}" "" "$INSTDIR\${EXE_NAME}" 0
  CreateShortCut "$SMPROGRAMS\${APP_NAME}\Uninstall ${APP_NAME}.lnk" "$INSTDIR\Uninstall.exe"
  CreateShortCut "$DESKTOP\${APP_NAME}.lnk" "$INSTDIR\${EXE_NAME}" "" "$INSTDIR\${EXE_NAME}" 0

  ; Add/Remove Programs metadata
  WriteRegStr HKCU "${REG_UNINSTALL}" "DisplayName" "${APP_NAME}"
  WriteRegStr HKCU "${REG_UNINSTALL}" "DisplayVersion" "${APP_VERSION}"
  WriteRegStr HKCU "${REG_UNINSTALL}" "Publisher" "${PUBLISHER}"
  WriteRegStr HKCU "${REG_UNINSTALL}" "DisplayIcon" "$INSTDIR\${EXE_NAME}"
  WriteRegStr HKCU "${REG_UNINSTALL}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${REG_UNINSTALL}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  WriteRegDWORD HKCU "${REG_UNINSTALL}" "NoModify" 1
  WriteRegDWORD HKCU "${REG_UNINSTALL}" "NoRepair" 1
  ${GetSize} "$INSTDIR" "/S=0K" $0 $1 $2
  WriteRegDWORD HKCU "${REG_UNINSTALL}" "EstimatedSize" $0
SectionEnd

Section "Uninstall"
  nsExec::ExecToLog 'taskkill /F /T /IM "${EXE_NAME}"'
  Pop $0
  Sleep 350

  Delete "$DESKTOP\${APP_NAME}.lnk"
  Delete "$SMPROGRAMS\${APP_NAME}\${APP_NAME}.lnk"
  Delete "$SMPROGRAMS\${APP_NAME}\Uninstall ${APP_NAME}.lnk"
  RMDir "$SMPROGRAMS\${APP_NAME}"

  RMDir /r "$INSTDIR\app"
  RMDir /r "$INSTDIR\runtime"
  Delete "$INSTDIR\${EXE_NAME}"
  Delete "$INSTDIR\Uninstall.exe"

  ; Preserve WebView2 user data (localStorage, IndexedDB, SW caches) by default.
  ; Only delete when /PURGE is passed explicitly or the user confirms interactively.
  StrCpy $R2 "0"
  ${un.GetParameters} $R0
  ClearErrors
  ${un.GetOptions} $R0 "/PURGE" $R1
  ${IfNot} ${Errors}
    StrCpy $R2 "1"
  ${Else}
    ${IfNot} ${Silent}
      ${If} ${FileExists} "$LOCALAPPDATA\FM Music\WebView2Data\*.*"
        MessageBox MB_YESNO|MB_ICONQUESTION|MB_DEFBUTTON2 "Do you also want to delete your saved FM Music library, playlists, and preferences?$\r$\n$\r$\nChoose No to keep your data for future reinstalls." IDNO keep_user_data
        StrCpy $R2 "1"
        keep_user_data:
      ${EndIf}
    ${EndIf}
  ${EndIf}

  ${If} $R2 == "1"
    RMDir /r "$LOCALAPPDATA\FM Music\WebView2Data"
    DeleteRegKey HKCU "Software\FM Music"
  ${EndIf}

  RMDir "$INSTDIR"

  DeleteRegKey HKCU "${REG_UNINSTALL}"
SectionEnd
