#ifndef SourceRoot
  #error SourceRoot is required
#endif
#ifndef BuildArch
  #error BuildArch is required
#endif
#ifndef BuildVersion
  #error BuildVersion is required
#endif

[Setup]
AppId={{ECDEBDA4-F04F-4DA6-84E0-0F955D02904E}
AppName=EduPixel
AppVersion={#BuildVersion}
AppPublisher=EduPixel
DefaultDirName={localappdata}\Programs\EduPixel
DefaultGroupName=EduPixel
PrivilegesRequired=lowest
MinVersion=6.1sp1
UninstallDisplayIcon={app}\EduPixel.exe
SetupIconFile=..\branding\EduPixel.ico
UsePreviousAppDir=no
OutputBaseFilename=EduPixel-Setup-{#BuildArch}
Compression=lzma2
SolidCompression=yes
CloseApplications=yes
RestartApplications=no
WizardStyle=modern
#if BuildArch == "x64"
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
#else
ArchitecturesAllowed=x86compatible
#endif

[Languages]
Name: "fa"; MessagesFile: "compiler:Languages\Unofficial\Farsi.isl"

[Files]
Source: "..\..\public\transcript\Vazirmatn.ttf"; Flags: dontcopy
Source: "..\..\public\transcript\Vazirmatn-OFL.txt"; Flags: dontcopy
Source: "{#SourceRoot}\*"; DestDir: "{app}"; Flags: recursesubdirs createallsubdirs ignoreversion

[Icons]
Name: "{group}\EduPixel"; Filename: "{app}\EduPixel.exe"; AppUserModelID: EduPixel.EduPixel
Name: "{group}\EduPixel Updates"; Filename: "{app}\EduPixel.exe"; Parameters: "--update"
Name: "{autodesktop}\EduPixel"; Filename: "{app}\EduPixel.exe"; AppUserModelID: EduPixel.EduPixel; Tasks: desktopicon

[Tasks]
Name: "desktopicon"; Description: "Create a desktop shortcut"; Flags: unchecked

[Run]
Filename: "{app}\EduPixel.exe"; Description: "Launch EduPixel"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
Type: filesandordirs; Name: "{app}\versions"
Type: files; Name: "{app}\download-*.part"
Type: files; Name: "{app}\current.txt"

[Code]
const
  GenericReadWrite = $C0000000;
  DeleteAccess = $00010000;
  OpenAlways = 4;
  NormalFile = $80;
  DeleteOnClose = $04000000;

var
  SessionHandle, DataHandle: NativeInt;
  SessionLocked, DataLocked: Boolean;
  InstallerFontPath: String;
  InstallerFontLoaded: Boolean;

function AddPrivateFont(FileName: String; Flags: DWORD; Reserved: NativeInt): Integer;
  external 'AddFontResourceExW@gdi32.dll stdcall setuponly';

function RemovePrivateFont(FileName: String; Flags: DWORD; Reserved: NativeInt): BOOL;
  external 'RemoveFontResourceExW@gdi32.dll stdcall setuponly';

function InitializeSetup(): Boolean;
begin
  ExtractTemporaryFile('Vazirmatn.ttf');
  ExtractTemporaryFile('Vazirmatn-OFL.txt');
  InstallerFontPath := ExpandConstant('{tmp}\Vazirmatn.ttf');
  InstallerFontLoaded := AddPrivateFont(InstallerFontPath, $10, 0) > 0;
  Result := True;
end;

procedure InitializeWizard;
begin
  if InstallerFontLoaded then
    WizardForm.Font.Name := 'Vazirmatn';
end;

procedure DeinitializeSetup;
begin
  if InstallerFontLoaded then
    RemovePrivateFont(InstallerFontPath, $10, 0);
end;

function OpenExclusiveFile(FileName: String; Access, ShareMode: DWORD;
  SecurityAttributes: NativeInt; Creation, Flags: DWORD;
  TemplateFile: NativeInt): NativeInt;
  external 'CreateFileW@kernel32.dll stdcall uninstallonly';

function CloseLockHandle(Value: NativeInt): BOOL;
  external 'CloseHandle@kernel32.dll stdcall uninstallonly';

procedure ReleaseUninstallLocks;
begin
  if DataLocked then
  begin
    CloseLockHandle(DataHandle);
    DataLocked := False;
  end;
  if SessionLocked then
  begin
    CloseLockHandle(SessionHandle);
    SessionLocked := False;
  end;
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
begin
  if FileExists(ExpandConstant('{localappdata}\Programs\EduPixel Experimental\current.txt')) then
    Result := 'Uninstall the previous experimental installation first. Your data will be preserved.'
  else if FileExists(ExpandConstant('{app}\current.txt')) then
    Result := 'An existing EduPixel installation was found. Use EduPixel Updates or uninstall the application first.'
  else
    Result := '';
end;

function InitializeUninstall(): Boolean;
var
  DataDirectory: String;
begin
  SessionHandle := OpenExclusiveFile(ExpandConstant('{app}\session.lock'),
    GenericReadWrite or DeleteAccess, 0, 0, OpenAlways, NormalFile or DeleteOnClose, 0);
  SessionLocked := SessionHandle <> -1;
  Result := SessionLocked;
  if Result then
  begin
    DataDirectory := ExpandConstant('{localappdata}\EduPixel');
    if DirExists(DataDirectory) then
    begin
      DataHandle := OpenExclusiveFile(DataDirectory + '\data.lock',
        GenericReadWrite, 0, 0, OpenAlways, NormalFile, 0);
      DataLocked := DataHandle <> -1;
      Result := DataLocked;
    end;
  end;
  if not Result then
  begin
    ReleaseUninstallLocks;
    SuppressibleMsgBox('Close EduPixel and its updater before uninstalling, or check folder permissions.',
      mbError, MB_OK, IDOK);
  end;
end;

procedure DeinitializeUninstall;
begin
  ReleaseUninstallLocks;
  RemoveDir(ExpandConstant('{app}'));
end;
