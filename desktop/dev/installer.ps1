# Tries the installer on this computer without administrator rights: over the old "Laptop Proxy",
# over itself, and the removal. It uses an ID and folders of its own, and cleans up.
#   powershell -File dev/installer.ps1          after packaging/build-windows.sh
$ErrorActionPreference = 'Stop'
$project = Split-Path $PSScriptRoot
$iscc = @((Get-Command iscc -ErrorAction SilentlyContinue).Source, "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe", "$env:LOCALAPPDATA\Programs\Inno Setup 6\ISCC.exe") | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
$name = 'Hotspot Bypass VPN'; $id = [guid]::NewGuid().ToString().ToUpper()
$work = Join-Path $env:TEMP "hbv-installer-$PID"; $old = "$work\old"; $new = "$work\new"; $cache = "$work\cache"
$key = "HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\{$id}_is1"
$menu = [Environment]::GetFolderPath('Programs'); $desk = [Environment]::GetFolderPath('Desktop')
$links = "$menu\Laptop Proxy.lnk", "$desk\Laptop Proxy.lnk", "$menu\$name\$name.lnk", "$desk\$name.lnk"
$there = @($links | Where-Object { Test-Path $_ })
if ($there) { throw "these are already here and could be somebody's: $($there -join ', ')" }
$script:wrong = 0
function Check($good, $what) { if ($good) { "ok    $what" } else { "WRONG $what"; $script:wrong++ } }
function Install($setup, $folder, [string[]]$more) {
  $p = Start-Process $setup -ArgumentList (@('/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART', "/DIR=`"$folder`"") + @($more | Where-Object { $_ })) -PassThru
  if (-not $p.WaitForExit(60000)) { $p.Kill(); return 'too slow' }
  $p.ExitCode
}
New-Item -ItemType Directory $work, "$work\files\_internal", $cache | Out-Null
$program = $null; $lock = $null
try {
  # The old installer as it was, only for this user and with a small program inside.
  Copy-Item "$env:SystemRoot\System32\PING.EXE" "$work\files\Hotspot_Bypass_VPN_Windows.exe"
  Set-Content "$work\files\_internal\part.txt" 'x'
  $text = (Get-Content -Raw "$PSScriptRoot\old-installer.iss").Replace('C6E2E1B4-399F-4D2A-9E5C-8A5B6F7D8E9F', $id).Replace('PrivilegesRequired=admin', 'PrivilegesRequired=lowest').Replace('dist\Hotspot_Bypass_VPN_Windows\*', "$work\files\*")
  Set-Content "$work\old.iss" $text
  & $iscc /Q "/O$work" /Fold-setup "$work\old.iss"; if ($LASTEXITCODE) { throw 'the old installer was not built' }
  & $iscc /Q "/O$work" /Fnew-setup /DVersion=9.9.9 "/DId=$id" /DRights=lowest /DOldRoot=HKCU "/DMutex=hbv-trial-$PID" "/DCache=$cache" "$project\packaging\windows.iss"; if ($LASTEXITCODE) { throw 'the new installer was not built' }

  Check ((Install "$work\old-setup.exe" $old '/TASKS=desktopicon') -eq 0) 'the old app installs'
  Check ((Test-Path $links[0]) -and (Test-Path $links[1])) 'with its two shortcuts'
  $program = Start-Process "$old\Hotspot_Bypass_VPN_Windows.exe" '-t 127.0.0.1' -WindowStyle Hidden -PassThru
  $code = Install "$work\new-setup.exe" $new
  Check ($code -ne 0 -and -not (Test-Path "$new\$name.exe") -and (Test-Path "$old\_internal\part.txt")) "while the old app is open, nothing changes (code $code)"
  $program.Kill(); $program.WaitForExit(); $program = $null
  Check ((Install "$work\new-setup.exe" $new) -eq 0) 'the new app installs over the old one'
  Check (-not (Test-Path $old)) 'the old files are gone'
  Check (-not (Test-Path $links[0]) -and -not (Test-Path $links[1])) 'the old shortcuts are gone'
  $arch = if ((Get-CimInstance Win32_Processor | Select-Object -First 1).Architecture -eq 12) { 'arm64' } else { 'amd64' }
  Check ((Get-FileHash "$new\$name.exe").Hash -eq (Get-FileHash "$project\build\$arch\$name.exe").Hash -and (Get-FileHash "$new\wintun.dll").Hash -eq (Get-FileHash "$project\build\$arch\wintun.dll").Hash) "the $arch files are installed"
  Check ((Test-Path $links[2]) -and (Test-Path $links[3])) 'the new shortcuts are there, also on the desktop as before'
  $entry = Get-ItemProperty $key
  Check ($entry.DisplayName -like "$name*" -and $entry.DisplayVersion -eq '9.9.9') "Windows lists it as `"$($entry.DisplayName)`""
  $lock = New-Object Threading.Mutex($false, "hbv-trial-$PID")
  $code = Install "$work\new-setup.exe" $new
  Check ($code -ne 0) "while the app is open, it does not install (code $code)"
  $lock.Dispose(); $lock = $null
  Check ((Install "$work\new-setup.exe" $new) -eq 0) 'it installs over itself'
  # A task like the one of "Start with Windows", but for a moment that never comes.
  $task = -not (Get-ScheduledTask $name -ErrorAction SilentlyContinue)
  if ($task) { $task = [bool](Register-ScheduledTask $name -Action (New-ScheduledTaskAction 'cmd.exe' '/c rem') -Trigger (New-ScheduledTaskTrigger -Once -At '2099-01-01') -ErrorAction SilentlyContinue) }
  Set-Content "$cache\page" 'x'
  $p = Start-Process "$new\unins000.exe" '/VERYSILENT /SUPPRESSMSGBOXES /NORESTART' -PassThru
  Check ($p.WaitForExit(60000) -and $p.ExitCode -eq 0) 'it uninstalls'
  for ($i = 0; $i -lt 50 -and (Test-Path $new); $i++) { Start-Sleep -Milliseconds 100 }
  Check (-not (Test-Path $new) -and -not (Test-Path $cache) -and -not (Test-Path $key) -and -not ($links | Where-Object { Test-Path $_ }) -and -not (Test-Path "$menu\$name")) 'nothing is left'
  if ($task) { Check (-not (Get-ScheduledTask $name -ErrorAction SilentlyContinue)) 'the task that starts it with Windows is gone' } else { 'skip  the task: one with this name is here already, or Windows did not allow a trial one' }
} finally {
  if ($program) { $program.Kill() }
  if ($lock) { $lock.Dispose() }
  foreach ($folder in $new, $old) { if (Test-Path "$folder\unins000.exe") { Start-Process "$folder\unins000.exe" '/VERYSILENT /SUPPRESSMSGBOXES /NORESTART' -Wait } }
  Start-Sleep 1
  Remove-Item -Recurse -Force $work -ErrorAction SilentlyContinue
}
if ($wrong) { "$wrong wrong"; exit 1 } else { 'all right' }
