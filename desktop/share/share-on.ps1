[Console]::OutputEncoding = [Text.Encoding]::UTF8
$ErrorActionPreference = 'Stop'
function Normalize-Guid($value) {
    return ([string]$value).Trim('{}').ToUpperInvariant()
}
$manager = New-Object -ComObject HNetCfg.HNetShare
$entries = @(
    foreach ($connection in $manager.EnumEveryConnection) {
        $properties = $manager.NetConnectionProps($connection)
        $configuration = $manager.INetSharingConfigurationForINetConnection($connection)
        [pscustomobject]@{
            Guid = Normalize-Guid $properties.Guid
            Name = [string]$properties.Name
            Configuration = $configuration
            Enabled = [bool]$configuration.SharingEnabled
            Type = $(if ($configuration.SharingEnabled) { [int]$configuration.SharingConnectionType } else { -1 })
        }
    }
)
if ($entries.Count -eq 0) { throw 'Cannot enumerate Windows sharing adapters. Run the app as Administrator.' }

$outputGuid = Normalize-Guid $env:SHARE_OUTPUT
$source = @($entries | Where-Object { $_.Name -eq $env:SHARE_VPN })
$output = @($entries | Where-Object { $_.Guid -eq $outputGuid })
if ($source.Count -ne 1 -or $output.Count -ne 1) {
    throw 'VPN or selected output adapter was not found. Connect the VPN and selected adapter, then retry.'
}
if ($source[0].Guid -eq $output[0].Guid) { throw 'VPN and output adapter must be different.' }
$vpnAdapter = Get-NetAdapter -Name $env:SHARE_VPN -ErrorAction Stop
$outputAdapter = @(Get-NetAdapter -IncludeHidden | Where-Object { (Normalize-Guid $_.InterfaceGuid) -eq $outputGuid })
if ($vpnAdapter.Status -ne 'Up' -or $outputAdapter.Count -ne 1 -or $outputAdapter[0].Status -ne 'Up') {
    throw 'VPN and output adapter must both be connected.'
}
$active = @($entries | Where-Object { $_.Enabled })
if ($active.Count -ne 0) {
    $public = @($active | Where-Object { $_.Type -eq 0 })
    $private = @($active | Where-Object { $_.Type -eq 1 })
    if ($active.Count -ne 2 -or $public.Count -ne 1 -or $private.Count -ne 1 -or $private[0].Guid -ne $outputGuid) {
        throw 'Internet Connection Sharing is already in use by another adapter. Disable that sharing before sharing here.'
    }
}
$previous = @(
    $active | ForEach-Object { @{ guid = $_.Guid; type = $_.Type } }
)
$alreadyConfigured = $active.Count -eq 2 -and
    @($active | Where-Object { $_.Guid -eq $source[0].Guid -and $_.Type -eq 0 }).Count -eq 1
if (-not $alreadyConfigured) {
    try {
        foreach ($entry in $active) { $entry.Configuration.DisableSharing() }
        $source[0].Configuration.EnableSharing(0)
        $output[0].Configuration.EnableSharing(1)
        if (-not $source[0].Configuration.SharingEnabled -or
            [int]$source[0].Configuration.SharingConnectionType -ne 0 -or
            -not $output[0].Configuration.SharingEnabled -or
            [int]$output[0].Configuration.SharingConnectionType -ne 1) {
            throw 'Windows did not enable Internet Connection Sharing.'
        }
    } catch {
        $originalError = $_
        $rollbackErrors = @()
        foreach ($entry in @($source[0], $output[0])) {
            try {
                if ($entry.Configuration.SharingEnabled) { $entry.Configuration.DisableSharing() }
            } catch { $rollbackErrors += $_.Exception.Message }
        }
        foreach ($saved in $previous) {
            $entry = @($entries | Where-Object { $_.Guid -eq $saved.guid })
            if ($entry.Count -eq 1) {
                try { $entry[0].Configuration.EnableSharing([int]$saved.type) }
                catch { $rollbackErrors += $_.Exception.Message }
            } else { $rollbackErrors += "Could not find prior adapter $($saved.guid)" }
        }
        if ($rollbackErrors.Count -gt 0) {
            ConvertTo-Json -InputObject @{
                error = "Sharing setup failed: $originalError. Restoration also failed: $($rollbackErrors -join '; ')."
                source_guid = $source[0].Guid
                output_guid = $outputGuid
                output_name = $output[0].Name
                previous = $previous
                owned = $true
            } -Compress -Depth 5
            return
        }
        throw $originalError
    }
}
ConvertTo-Json -InputObject @{
    source_guid = $source[0].Guid
    output_guid = $outputGuid
    output_name = $output[0].Name
    previous = $previous
    owned = (-not $alreadyConfigured)
} -Compress -Depth 5
