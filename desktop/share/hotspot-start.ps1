# Starts Windows' Mobile Hotspot with the VPN as its internet. One that is on already uses
# another connection, so it starts again.
[Console]::OutputEncoding = [Text.Encoding]::UTF8
$ErrorActionPreference = 'Stop'
$started = $false
$manager = $null
$timeout = $false
function Wait-State($state) {
    for ($i = 0; $i -lt 60 -and $manager.TetheringOperationalState.ToString() -ne $state; $i++) { Start-Sleep -Milliseconds 250 }
    return $manager.TetheringOperationalState.ToString() -eq $state
}
try {
    $network = [Windows.Networking.Connectivity.NetworkInformation, Windows.Networking.Connectivity, ContentType=WindowsRuntime]
    $tethering = [Windows.Networking.NetworkOperators.NetworkOperatorTetheringManager, Windows.Networking.NetworkOperators, ContentType=WindowsRuntime]
    $id = [guid](Get-NetAdapter -Name $env:SHARE_VPN).InterfaceGuid
    for ($i = 0; $i -lt 20; $i++) { # Windows needs a moment to know a new network
        $vpn = @($network::GetConnectionProfiles() | Where-Object { $_.NetworkAdapter -and $_.NetworkAdapter.NetworkAdapterId -eq $id })
        if ($vpn.Count -gt 0) { break }
        Start-Sleep -Milliseconds 250
    }
    if ($vpn.Count -eq 0) { throw 'Windows does not know the VPN yet. Try again in a moment.' }
    if ($tethering::GetTetheringCapabilityFromConnectionProfile($vpn[0]).ToString() -ne 'Enabled') {
        throw 'This laptop cannot make a hotspot. Use a network cable.'
    }
    $manager = $tethering::CreateFromConnectionProfile($vpn[0])
    if ($manager.TetheringOperationalState.ToString() -ne 'Off') {
        $manager.StopTetheringAsync() | Out-Null
        if (-not (Wait-State 'Off')) { throw 'Turn off Mobile Hotspot in Windows Settings, then try again.' }
    }
    $manager.StartTetheringAsync() | Out-Null
    $started = $true
    if (-not (Wait-State 'On')) { throw 'The hotspot of Windows did not start. Turn on Wi-Fi, or use a network cable.' }
    # Otherwise Windows turns it off after 5 minutes without a console. hotspot-stop.ps1 sets it back.
    try {
        if ($tethering::IsNoConnectionsTimeoutEnabled()) { $tethering::DisableNoConnectionsTimeout(); $timeout = $true }
    } catch { }
    $config = $manager.GetCurrentAccessPointConfiguration()
    ConvertTo-Json -InputObject @{ ssid = [string]$config.Ssid; password = [string]$config.Passphrase; started = $true; timeout = $timeout } -Compress
} catch {
    ConvertTo-Json -InputObject @{ error = $_.Exception.Message; started = $started; timeout = $timeout } -Compress
}
