# Tries the real VPN on this computer for two or three minutes, and then goes back to the Wi-Fi from
# before. Start it as administrator:   dev\live-windows.ps1 -Folder <test program, wintun.dll> [-Share]
param([Parameter(Mandatory)][string]$Folder, [switch]$Share, [string]$Probe)
$log = Join-Path $Folder 'live.log'
Set-Location $Folder
function Get-HomeName { (Get-NetConnectionProfile | Where-Object InterfaceAlias -like 'Wi-Fi*' | Select-Object -First 1).Name }
$before = Get-HomeName
$env:HBV_PROBE = $Probe
$env:HBV_LIVE = if ($Share) { 'share' } else { 'vpn' }
$p = Start-Process -FilePath '.\live.test.exe' -ArgumentList '-test.run', '^TestLive$', '-test.v' -RedirectStandardOutput $log -RedirectStandardError "$log.err" -NoNewWindow -PassThru
$done = $p.WaitForExit(300000)
if (-not $done) { $p.Kill(); Add-Content $log 'STOPPED after 5 minutes' }
Start-Sleep 2
# Whatever happened, end on the old Wi-Fi.
if ($before -and (Get-HomeName) -ne $before) { netsh wlan connect name="$before" | Out-Null; Add-Content $log 'went back to the old Wi-Fi with netsh' }
Add-Content $log 'END'
