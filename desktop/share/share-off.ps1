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

$state = $env:SHARE_STATE | ConvertFrom-Json
if ($state.owned) {
    $sourceGuid = Normalize-Guid $state.source_guid
    $outputGuid = Normalize-Guid $state.output_guid
    $active = @($entries | Where-Object { $_.Enabled })
    $foreign = @($active | Where-Object {
        $current = $_
        $saved = @($state.previous | Where-Object {
            (Normalize-Guid $_.guid) -eq $current.Guid -and [int]$_.type -eq $current.Type
        })
        $current.Guid -ne $sourceGuid -and $current.Guid -ne $outputGuid -and $saved.Count -eq 0
    })
    if ($foreign.Count -gt 0) {
        throw 'Sharing was changed outside this app. Leaving those settings untouched; inspect Windows adapter Sharing settings.'
    }
    foreach ($entry in @($entries | Where-Object {
        $_.Guid -eq $sourceGuid -or $_.Guid -eq $outputGuid
    })) {
        if ($entry.Configuration.SharingEnabled) { $entry.Configuration.DisableSharing() }
    }
    foreach ($saved in @($state.previous)) {
        $guid = Normalize-Guid $saved.guid
        $entry = @($entries | Where-Object { $_.Guid -eq $guid })
        if ($entry.Count -ne 1) {
            throw "Could not restore sharing for adapter $guid. Check Windows adapter Sharing settings."
        }
        if (-not $entry[0].Configuration.SharingEnabled -or
            [int]$entry[0].Configuration.SharingConnectionType -ne [int]$saved.type) {
            $entry[0].Configuration.EnableSharing([int]$saved.type)
        }
    }
}
ConvertTo-Json -InputObject @{ restored = $true } -Compress
