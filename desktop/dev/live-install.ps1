# Tries the real installer on this computer, with "Start with Windows", and leaves the app installed.
# Start it as administrator:   dev\live-install.ps1 [-Log <file>]        after packaging/build-windows.sh
# It never connects. -Look only tries to press the buttons, in the window of dev/check with test data.
param([string]$Log = "$PSScriptRoot\..\build\live\install.log", [int]$Look)
$name = 'Hotspot Bypass VPN'; $folder = "$env:ProgramFiles\$name"; $exe = "$folder\$name.exe"
$setup = (Resolve-Path "$PSScriptRoot\..\build\windows\HotspotBypassVPNSetup.exe").Path
$key = 'HKLM:\Software\Microsoft\Windows\CurrentVersion\Uninstall\{C6E2E1B4-399F-4D2A-9E5C-8A5B6F7D8E9F}_is1'
$menu = [Environment]::GetFolderPath('CommonPrograms'); $link = "$menu\$name\$name.lnk"
$settings = "$env:APPDATA\$name\settings.json"
$script:wrong = 0
function Say($text) { Write-Host $text; if (-not $Look) { Add-Content $Log $text -Encoding UTF8 } }
function Check($good, $what) { if ($good) { Say "ok    $what" } else { Say "WRONG $what"; $script:wrong++ } }
function Until([scriptblock]$what, $seconds = 20) { for ($end = (Get-Date).AddSeconds($seconds); (Get-Date) -lt $end; Start-Sleep -Milliseconds 200) { $r = & $what; if ($r) { return $r } } }
function Run($file) { $p = Start-Process $file '/VERYSILENT /SUPPRESSMSGBOXES /NORESTART' -PassThru; if (-not $p.WaitForExit(90000)) { $p.Kill(); return 'too slow' }; $p.ExitCode }
function App { Get-Process $name -ErrorAction SilentlyContinue | Where-Object Path -eq $exe }
function Task { Get-ScheduledTask $name -ErrorAction SilentlyContinue }
Add-Type -AssemblyName UIAutomationClient, UIAutomationTypes
Add-Type -Namespace Hbv -Name Win -MemberDefinition '[DllImport("user32.dll")] public static extern bool IsIconic(IntPtr w);'
$ui = [Windows.Automation.AutomationElement]
function Part($id, $label) { # a named button or switch in the window of a process
  Until { $w = $ui::RootElement.FindFirst('Children', (New-Object Windows.Automation.PropertyCondition $ui::ProcessIdProperty, $id))
    if ($w) { $w.FindFirst('Descendants', (New-Object Windows.Automation.AndCondition (New-Object Windows.Automation.PropertyCondition $ui::NameProperty, $label), (New-Object Windows.Automation.PropertyCondition $ui::ControlTypeProperty, ([Windows.Automation.ControlType]::Button)))) } }
}
function Press($id, $label) { $e = Part $id $label; if (-not $e) { Say "WRONG no button '$label'"; $script:wrong++; return }
  $p = $null
  if ($e.TryGetCurrentPattern([Windows.Automation.TogglePattern]::Pattern, [ref]$p)) { $p.Toggle() } else { $e.GetCurrentPattern([Windows.Automation.InvokePattern]::Pattern).Invoke() } }
function State($id, $label) { $p = $null; $e = Part $id $label; if ($e -and $e.TryGetCurrentPattern([Windows.Automation.TogglePattern]::Pattern, [ref]$p)) { "$($p.Current.ToggleState)" } else { 'unknown' } }
function Quit($p) { $p.Refresh(); $p.CloseMainWindow() | Out-Null; $p.WaitForExit(20000) }

if ($Look) { Press $Look 'Settings'; "auto: $(State $Look 'Connect automatically')"; Press $Look 'Connect automatically'; Start-Sleep 1; "auto: $(State $Look 'Connect automatically')"; "startup: $(State $Look 'Start with Windows')"; exit $wrong }

Set-Content $Log "started $(Get-Date -Format HH:mm:ss)" -Encoding UTF8
try {
  if ((Test-Path $folder) -or (Task)) { throw 'the app is installed already; this test would remove it' }
  $v7 = "$menu\$name.lnk"; $before = if (Test-Path $v7) { (Get-FileHash $v7).Hash }
  $kept = if (Test-Path $settings) { [IO.File]::ReadAllBytes($settings) }

  Check ((Run $setup) -eq 0) 'installs'
  Check ((Test-Path $exe) -and (Test-Path "$folder\wintun.dll") -and (Test-Path $link)) 'program, driver and Start menu entry are there'
  $entry = Get-ItemProperty $key -ErrorAction SilentlyContinue
  Check ($entry.DisplayName -like "$name*") "Windows lists it as `"$($entry.DisplayName)`" in $($entry.InstallLocation)"
  Check (-not ((Get-Acl $exe).Access | Where-Object { $_.IdentityReference -match 'Users|Everyone|Authenticated' -and $_.FileSystemRights -match 'Write|Modify|FullControl' })) 'other programs cannot replace it'

  $p = Start-Process $exe -PassThru
  Press $p.Id 'Settings'
  Check ((State $p.Id 'Start with Windows') -eq 'Off') 'the window opens, "Start with Windows" is off'
  Press $p.Id 'Start with Windows'
  $task = Until { Task }
  Check ($task -and $task.Actions[0].Execute.Trim('"') -eq $exe -and $task.Actions[0].Arguments -eq '--quiet' -and "$($task.Principal.RunLevel)" -eq 'Highest' -and "$($task.State)" -eq 'Ready') 'the switch makes the task, with the right program and rights'
  $code = Run $setup
  Check ($code -ne 0) "the installer refuses while the app is open (code $code)"
  Check (Quit $p) 'the window closes'

  Start-ScheduledTask $name
  $p = Until { App }
  Check $p 'the task starts the app'
  if ($p) {
    $shown = Until { $p.Refresh(); $p.MainWindowHandle -ne 0 }
    Check ($shown -and [Hbv.Win]::IsIconic($p.MainWindowHandle)) 'minimised'
    Start-Sleep 3
    Check (-not (Get-NetAdapter 'Hotspot Bypass' -ErrorAction SilentlyContinue)) 'and it does not connect by itself, as set'
    Check (Quit $p) 'and it closes'
  }
  Check ((Run $setup) -eq 0 -and (Task)) 'an update keeps "Start with Windows"'

  Check ((Run "$folder\unins000.exe") -eq 0) 'uninstalls'
  Check (Until { -not (Test-Path $folder) -and -not (Test-Path "$menu\$name") -and -not (Test-Path $key) -and -not (Task) }) 'nothing is left, also not the task'
  Check (Test-Path $settings) 'the settings stay for the next time'

  Check ((Run $setup) -eq 0) 'installs again'
  $p = Start-Process $exe -PassThru
  Press $p.Id 'Settings'
  Check ((State $p.Id 'Start with Windows') -eq 'Off') 'and the switch says off, as it is'
  Check (Quit $p) 'closes'
  if ($before) { Check ((Get-FileHash $v7).Hash -eq $before) 'the entry of version 7 did not change' }
  if ($kept) { [IO.File]::WriteAllBytes($settings, $kept) }
} catch { Say "STOPPED $_"; $script:wrong++ }
Say $(if ($wrong) { "$wrong wrong" } else { 'all right' })
Say 'END'
