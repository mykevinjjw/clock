; 鬧鐘 Windows 安裝程式（Inno Setup 6）
; 建置：ISCC.exe /DAppVersion=1.2.3 /DSrcExe=..\native\bin\Clock.exe /O<輸出資料夾> installer\clock.iss
; 產生 Clock-Setup-<版本>.exe。安裝到使用者自己的資料夾，不需要系統管理員權限。

#ifndef AppVersion
  #define AppVersion "0.0.0"
#endif
; 檔案版本只能是數字：1.2.3-beta.4 取 1.2.3
#if Pos("-", AppVersion) > 0
  #define NumVersion Copy(AppVersion, 1, Pos("-", AppVersion) - 1)
#else
  #define NumVersion AppVersion
#endif
#ifndef SrcExe
  #define SrcExe "..\native\bin\Clock.exe"
#endif

[Setup]
AppId={{74DD1EE1-EF4E-4714-BDC7-8A33A419D079}
AppName=鬧鐘
AppVersion={#AppVersion}
AppVerName=鬧鐘 {#AppVersion}
AppPublisher=kevinjj
AppPublisherURL=https://github.com/mykevinjjw/clock
AppSupportURL=https://github.com/mykevinjjw/clock/issues
AppUpdatesURL=https://github.com/mykevinjjw/clock/releases
AppCopyright=Copyright (c) 2026 kevinjj. MIT License.
VersionInfoVersion={#NumVersion}
DefaultDirName={autopf}\鬧鐘
DefaultGroupName=鬧鐘
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
OutputBaseFilename=Clock-Setup-{#AppVersion}
SetupIconFile=..\build\icon.ico
UninstallDisplayIcon={app}\鬧鐘.exe
UninstallDisplayName=鬧鐘
WizardStyle=modern
Compression=lzma2
SolidCompression=yes
; 鬧鐘自己會在安裝前被請求結束（見 [Code]），不用 Restart Manager
CloseApplications=no
MinVersion=10.0

[Languages]
Name: "cht"; MessagesFile: "ChineseTraditional.isl"

[Tasks]
Name: "desktopicon"; Description: "在桌面建立捷徑"; GroupDescription: "其他選項："
Name: "autostart"; Description: "開機時自動啟動（在背景執行，鬧鐘才會準時響）"; GroupDescription: "其他選項："

[Files]
Source: "{#SrcExe}"; DestDir: "{app}"; DestName: "鬧鐘.exe"; Flags: ignoreversion

[Icons]
Name: "{autoprograms}\鬧鐘"; Filename: "{app}\鬧鐘.exe"
Name: "{autodesktop}\鬧鐘"; Filename: "{app}\鬧鐘.exe"; Tasks: desktopicon
; 檔名和程式裡「開機時自動啟動」用的相同（Startup\鬧鐘.lnk），兩邊開關的是同一個捷徑
Name: "{userstartup}\鬧鐘"; Filename: "{app}\鬧鐘.exe"; Parameters: "--hidden"; Tasks: autostart

[Run]
Filename: "{app}\鬧鐘.exe"; Description: "開啟鬧鐘"; Flags: nowait postinstall skipifsilent
; 靜默安裝時：一般在背景開啟；程式內「更新」帶 /SHOWAPP=1，更新完把視窗開出來
Filename: "{app}\鬧鐘.exe"; Parameters: "--hidden"; Flags: nowait; Check: SilentHidden
Filename: "{app}\鬧鐘.exe"; Flags: nowait; Check: SilentShow

[Registry]
; 1.2.0-beta.8 自己寫的「解除安裝」項目，改用 Inno Setup 後移除，免得「應用程式」清單出現兩個鬧鐘
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Uninstall\ClockAlarm"; ValueType: none; Flags: deletekey

[UninstallRun]
; 結束執行中的鬧鐘，移除工作排程器的備援排程與開機啟動
Filename: "{app}\鬧鐘.exe"; Parameters: "--uninstall-cleanup"; Flags: runhidden waituntilterminated; RunOnceId: "ClockCleanup"

[Code]
function SilentShow: Boolean;
begin
  Result := WizardSilent and (ExpandConstant('{param:SHOWAPP|0}') = '1');
end;

function SilentHidden: Boolean;
begin
  Result := WizardSilent and not SilentShow;
end;

// 安裝（或更新）前請執行中的鬧鐘結束，檔案才換得掉
function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  Code: Integer;
begin
  Result := '';
  ExtractTemporaryFile('鬧鐘.exe');
  Exec(ExpandConstant('{tmp}\鬧鐘.exe'), '--quit-running', '', SW_HIDE, ewWaitUntilTerminated, Code);
end;

// 解除安裝完成後，詢問要不要一起刪除鬧鐘資料（預設保留）
procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
begin
  if CurUninstallStep = usPostUninstall then
    if not UninstallSilent then
      if MsgBox('也要刪除鬧鐘、設定和匯入的音樂嗎？' + #13#10#13#10 + '選「否」會保留，之後重新安裝還在。', mbConfirmation, MB_YESNO or MB_DEFBUTTON2) = IDYES then
      begin
        DelTree(ExpandConstant('{userappdata}\ClockAlarm'), True, True, True);
        DelTree(ExpandConstant('{localappdata}\ClockAlarm'), True, True, True);
      end;
end;
