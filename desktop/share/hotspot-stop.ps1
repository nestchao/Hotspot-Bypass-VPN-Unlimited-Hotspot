[Console]::OutputEncoding = [Text.Encoding]::UTF8
$ErrorActionPreference = 'Stop'
$network = [Windows.Networking.Connectivity.NetworkInformation, Windows.Networking.Connectivity, ContentType=WindowsRuntime]
$tethering = [Windows.Networking.NetworkOperators.NetworkOperatorTetheringManager, Windows.Networking.NetworkOperators, ContentType=WindowsRuntime]
if ($env:SHARE_TIMEOUT -eq 'true') { try { $tethering::EnableNoConnectionsTimeout() } catch { } }
# The hotspot is the same one for every profile, so without the VPN any other will do.
$adapter = Get-NetAdapter -Name $env:SHARE_VPN -ErrorAction SilentlyContinue
$profiles = @($network::GetConnectionProfiles() | Where-Object { $adapter -and $_.NetworkAdapter -and $_.NetworkAdapter.NetworkAdapterId -eq [guid]$adapter.InterfaceGuid })
$profiles += @($network::GetInternetConnectionProfile()) + @($network::GetConnectionProfiles()) | Where-Object { $_ }
if ($profiles.Count -eq 0) { throw 'Turn off Mobile Hotspot in Windows Settings.' }
$manager = $tethering::CreateFromConnectionProfile($profiles[0])
if ($manager.TetheringOperationalState.ToString() -ne 'Off') {
    $manager.StopTetheringAsync() | Out-Null
    for ($i = 0; $i -lt 60 -and $manager.TetheringOperationalState.ToString() -ne 'Off'; $i++) { Start-Sleep -Milliseconds 250 }
    if ($manager.TetheringOperationalState.ToString() -ne 'Off') {
        throw 'Windows Mobile Hotspot did not stop. Turn it off in Windows Settings.'
    }
}
ConvertTo-Json -InputObject @{ stopped = $true } -Compress
