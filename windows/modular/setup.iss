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

[Files]
Source: "{#SourceRoot}\*"; DestDir: "{app}"; Flags: recursesubdirs createallsubdirs ignoreversion

[Icons]
Name: "{group}\EduPixel"; Filename: "{app}\EduPixel.exe"
Name: "{group}\EduPixel Updates"; Filename: "{app}\EduPixel.exe"; Parameters: "--update"
Name: "{autodesktop}\EduPixel"; Filename: "{app}\EduPixel.exe"; Tasks: desktopicon

[Tasks]
Name: "desktopicon"; Description: "Create a desktop shortcut"; Flags: unchecked

[Run]
Filename: "{app}\EduPixel.exe"; Description: "Launch EduPixel"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
Type: filesandordirs; Name: "{app}\versions"
Type: files; Name: "{app}\download-*.part"
Type: files; Name: "{app}\session.lock"
Type: files; Name: "{app}\current.txt"

[Code]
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
  LockPath: String;
begin
  LockPath := ExpandConstant('{app}\session.lock');
  Result := not FileExists(LockPath) or DeleteFile(LockPath);
  if not Result then
    MsgBox('Close EduPixel and its updater before uninstalling.', mbError, MB_OK);
end;
