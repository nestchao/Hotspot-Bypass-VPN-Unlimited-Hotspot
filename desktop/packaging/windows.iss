; The Windows installer, for both kinds of chip. packaging/build-windows.sh runs it.
#ifndef Version
  #define Version "0.0.0"
#endif
#define Name "Hotspot Bypass VPN"
#define App Name + ".exe"
; The app before 6.2 was called "Laptop Proxy" and is registered under the same ID, in the 32-bit part.
; dev/installer.ps1 replaces these five to try everything without administrator rights.
#ifndef Id
  #define Id "C6E2E1B4-399F-4D2A-9E5C-8A5B6F7D8E9F"
#endif
#ifndef Rights
  #define Rights "admin"
#endif
#ifndef OldRoot
  #define OldRoot "HKLM32"
#endif
; What the window library makes of the lock's name in main.go.
#ifndef Mutex
  #define Mutex "wails-app-io.github.nestchao.hotspotbypassvpn.desktopsim"
#endif

#ifndef Cache
  #define Cache "{localappdata}\" + Name + "\Window"
#endif

[Setup]
AppId={{{#Id}}
AppName={#Name}
AppVersion={#Version}
AppPublisher=nestchao
AppCopyright=(c) 2026 nestchao, MIT License
VersionInfoVersion={#Version}
AppPublisherURL=https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot
AppMutex={#Mutex}
DefaultDirName={autopf}\{#Name}
DisableProgramGroupPage=yes
PrivilegesRequired={#Rights}
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0
OutputDir=..\build\windows
OutputBaseFilename=HotspotBypassVPNSetup
SetupIconFile=..\build\icon.ico
UninstallDisplayIcon={app}\{#App}
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
; The page's cache belongs to the person who installs, who is also the one who runs the app.
UsedUserAreasWarning=no

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[Files]
Source: "..\build\amd64\{#App}"; DestDir: "{app}"; Flags: ignoreversion; Check: not IsArm64
Source: "..\build\amd64\wintun.dll"; DestDir: "{app}"; Flags: ignoreversion; Check: not IsArm64
Source: "..\build\arm64\{#App}"; DestDir: "{app}"; Flags: ignoreversion; Check: IsArm64
Source: "..\build\arm64\wintun.dll"; DestDir: "{app}"; Flags: ignoreversion; Check: IsArm64

[Icons]
; In a folder, because version 7 can be installed too and has this name without one.
Name: "{autoprograms}\{#Name}\{#Name}"; Filename: "{app}\{#App}"
Name: "{autodesktop}\{#Name}"; Filename: "{app}\{#App}"; Tasks: desktopicon

[Run]
; With the rights of the installer, so that Windows does not ask a second time.
Filename: "{app}\{#App}"; Description: "{cm:LaunchProgram,{#Name}}"; Flags: nowait postinstall skipifsilent runascurrentuser

[UninstallRun]
; "Start with Windows" in the app's settings makes this task.
Filename: "{sys}\schtasks.exe"; Parameters: "/delete /tn ""{#Name}"" /f"; Flags: runhidden; RunOnceId: "Startup"

[UninstallDelete]
Type: filesandordirs; Name: "{#Cache}"

[Code]
const
  OldKey = 'Software\Microsoft\Windows\CurrentVersion\Uninstall\{{#Id}}_is1';
  OldApp = 'Hotspot_Bypass_VPN_Windows.exe';

procedure SHChangeNotify(Event, Flags: Integer; Path: String; Unused: Integer);
external 'SHChangeNotify@shell32.dll stdcall';

// Windows keeps a copy of a program's icon and would go on showing the one of the version before.
procedure CurStepChanged(Step: TSetupStep);
begin
  if Step = ssPostInstall then
    SHChangeNotify($2000, $1005, ExpandConstant('{app}\{#App}'), 0);
end;

function Old(Value: String): String;
begin
  if not RegQueryStringValue({#OldRoot}, OldKey, Value, Result) then
    Result := '';
  // In a trial both are in the same place; the new one has another name.
  if (Value <> 'DisplayName') and (Pos('Laptop Proxy', Old('DisplayName')) = 0) then
    Result := '';
end;

procedure InitializeWizard;
begin
  if (Old('UninstallString') <> '') and FileExists(ExpandConstant('{autodesktop}\Laptop Proxy.lnk')) then
    WizardSelectTasks('desktopicon');
end;

// A running program cannot be opened for writing.
function InUse(Path: String): Boolean;
var
  F: TFileStream;
begin
  Result := False;
  if FileExists(Path) then
    try
      F := TFileStream.Create(Path, fmOpenReadWrite or fmShareDenyNone);
      F.Free;
    except
      Result := True;
    end;
end;

// The old app has other files and another folder, so its own uninstaller takes it away first.
function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  Uninstaller, Folder: String;
  Code, Tries: Integer;
begin
  Result := '';
  Uninstaller := RemoveQuotes(Old('UninstallString'));
  if Uninstaller = '' then
    exit;
  Folder := ExtractFilePath(Uninstaller);
  if InUse(Folder + OldApp) then begin
    Result := 'The old version, Laptop Proxy, is still open. Close it, then try again.';
    exit;
  end;
  if FileExists(Uninstaller) then begin
    if not Exec(Uninstaller, '/VERYSILENT /SUPPRESSMSGBOXES /NORESTART', '', SW_HIDE, ewWaitUntilTerminated, Code) or (Code <> 0) then begin
      Result := 'The old version, Laptop Proxy, could not be removed. Remove it in Windows Settings under Apps, then try again.';
      exit;
    end;
    // It ends a moment before its last file is gone.
    for Tries := 1 to 50 do
      if FileExists(Uninstaller) then
        Sleep(100);
  end;
end;
