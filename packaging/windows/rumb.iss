; Установщик Rumb для Windows (Inno Setup 6) из переносной сборки scripts/package-windows.sh.
; Ставится в папку программ пользователя (без прав администратора), ярлык в меню «Пуск»,
; по желанию — на рабочем столе; удаление — через «Приложения» Windows.
;   ISCC /DVersion=0.2.0 /DSource=<папка Rumb из zip> /DOutput=<куда> packaging\windows\rumb.iss
#ifndef Version
  #define Version "0.0.0"
#endif
#ifndef Source
  #define Source "..\..\app-desktop\build\compose\binaries\main\windows\Rumb"
#endif
#ifndef Output
  #define Output "..\..\app-desktop\build\compose\binaries\main\windows"
#endif

[Setup]
AppId={{6B0F3F7C-2A1E-4C55-9F3B-52A5D8E0C0B1}
AppName=Rumb
AppVersion={#Version}
AppPublisher=Rumb
AppPublisherURL=https://github.com/eugene-vereshchagin/rumb
DefaultDirName={localappdata}\Programs\Rumb
DefaultGroupName=Rumb
PrivilegesRequired=lowest
DisableProgramGroupPage=yes
OutputDir={#Output}
OutputBaseFilename=Rumb-{#Version}-windows-x64-setup
SetupIconFile={#Source}\rumb.ico
UninstallDisplayIcon={app}\rumb.ico
Compression=lzma2/max
SolidCompression=yes
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
LicenseFile={#Source}\LICENSE
WizardStyle=modern

[Languages]
Name: "ru"; MessagesFile: "compiler:Languages\Russian.isl"
Name: "en"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[Files]
Source: "{#Source}\*"; DestDir: "{app}"; Flags: recursesubdirs createallsubdirs ignoreversion

; Rumb до 0.8.0 писал этот файл в папку программы
[InstallDelete]
Type: files; Name: "{app}\regions.ocbf"

[UninstallDelete]
Type: files; Name: "{app}\regions.ocbf"
Type: files; Name: "{app}\hs_err_pid*.log"

[Icons]
; Rumb.bat запускает javaw без окна консоли; ярлык сам его не показывает
Name: "{group}\Rumb"; Filename: "{app}\Rumb.bat"; WorkingDir: "{app}"; IconFilename: "{app}\rumb.ico"; Flags: runminimized
Name: "{autodesktop}\Rumb"; Filename: "{app}\Rumb.bat"; WorkingDir: "{app}"; IconFilename: "{app}\rumb.ico"; Flags: runminimized; Tasks: desktopicon

[Run]
Filename: "{app}\Rumb.bat"; Description: "{cm:LaunchProgram,Rumb}"; Flags: nowait postinstall skipifsilent runminimized
