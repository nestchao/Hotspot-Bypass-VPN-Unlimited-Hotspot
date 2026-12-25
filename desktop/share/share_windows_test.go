package share

import (
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"

	"golang.org/x/sys/windows"
)

const (
	cableID = "4676621A-5C20-4942-A1C1-584C7F7BD4C2"
	vpnID   = "4B87E160-0000-4000-8000-000000000001"
	oldID   = "4B87E160-0000-4000-8000-000000000002"
	changes = `{"source_guid":"` + vpnID + `","output_guid":"` + cableID + `","output_name":"Ethernet","previous":[{"guid":"` + oldID + `","type":0},{"guid":"` + cableID + `","type":1}],"owned":true}`
)

var names = map[string]string{hotspotStart: "hotspot-start", hotspotStop: "hotspot-stop", shareOn: "share-on", shareOff: "share-off"}

// fakeWindows answers instead of PowerShell.
type fakeWindows struct {
	answers map[string]string // an answer that starts with "!" is an error
	done    []string
	env     []string // of the last script
}

func newFake() (*fakeWindows, *Sharer) {
	f := &fakeWindows{answers: map[string]string{
		"hotspot-start": `{"ssid":"Living room","password":"test-password","started":true,"timeout":true}`,
		"hotspot-stop":  `{"stopped":true}`,
		"share-on":      changes,
		"share-off":     `{"restored":true}`,
	}}
	return f, &Sharer{
		vpn:    "Hotspot Bypass",
		cables: func() []Cable { return []Cable{{cableID, "Ethernet"}} },
		run: func(script string, env ...string) ([]byte, error) {
			f.done, f.env = append(f.done, names[script]), env
			if text, bad := strings.CutPrefix(f.answers[names[script]], "!"); bad {
				return nil, errors.New(text)
			}
			return []byte(f.answers[names[script]]), nil
		},
	}
}

func (f *fakeWindows) want(t *testing.T, scripts ...string) {
	t.Helper()
	if !slices.Equal(f.done, scripts) {
		t.Fatalf("ran %v, want %v", f.done, scripts)
	}
}

func wantError(t *testing.T, err error, text string) {
	t.Helper()
	if err == nil || !strings.Contains(err.Error(), text) {
		t.Fatalf("got %v, want %q", err, text)
	}
}

func TestCableAndBack(t *testing.T) {
	f, s := newFake()
	if _, err := s.Start(cableID); err != nil || !s.On() {
		t.Fatal(err)
	}
	if !slices.Contains(f.env, "SHARE_VPN=Hotspot Bypass") || !slices.Contains(f.env, "SHARE_OUTPUT="+cableID) {
		t.Fatal(f.env)
	}
	if err := s.Stop(); err != nil || s.On() {
		t.Fatal(err)
	}
	if !slices.Contains(f.env, "SHARE_STATE="+changes) {
		t.Fatal(f.env)
	}
	f.want(t, "share-on", "share-off")
}

func TestUnpluggedCableChangesNothing(t *testing.T) {
	f, s := newFake()
	_, err := s.Start("00000000-0000-4000-8000-000000000001")
	wantError(t, err, "plugged in")
	f.want(t)
}

func TestHotspotAndBack(t *testing.T) {
	f, s := newFake()
	if spot, err := s.Start(""); err != nil || !s.On() || spot != (Hotspot{"Living room", "test-password"}) {
		t.Fatal(spot, err)
	}
	if !slices.Contains(f.env, "SHARE_VPN=Hotspot Bypass") {
		t.Fatal(f.env)
	}
	if err := s.Stop(); err != nil || s.On() {
		t.Fatal(err)
	}
	if !slices.Contains(f.env, "SHARE_TIMEOUT=true") {
		t.Fatal(f.env)
	}
	f.want(t, "hotspot-start", "hotspot-stop")
}

func TestStopCanBeTriedAgain(t *testing.T) {
	for cable, stop := range map[string]string{cableID: "share-off", "": "hotspot-stop"} {
		f, s := newFake()
		if _, err := s.Start(cable); err != nil {
			t.Fatal(err)
		}
		f.done = nil
		f.answers[stop] = "!busy"
		wantError(t, s.Stop(), "busy")
		if !s.On() {
			t.Fatal("it forgot what to undo")
		}
		f.answers[stop] = `{}`
		if err := s.Stop(); err != nil || s.On() {
			t.Fatal(err)
		}
		f.want(t, stop, stop)
	}
}

func TestHotspotThatDoesNotStop(t *testing.T) {
	f, s := newFake()
	f.answers["hotspot-start"], f.answers["hotspot-stop"] = `{"error":"no","started":true}`, "!stuck"
	_, err := s.Start("")
	wantError(t, err, "stuck")
	if !s.On() {
		t.Fatal("it forgot the hotspot")
	}
	f.answers["hotspot-stop"] = `{}`
	if err := s.Stop(); err != nil || s.On() {
		t.Fatal(err)
	}
}

func TestHalfDoneSharingIsUndone(t *testing.T) {
	f, s := newFake()
	f.answers["share-on"] = strings.Replace(changes, "{", `{"error":"setup failed. Restoration also failed.",`, 1)
	_, err := s.Start(cableID)
	wantError(t, err, "Restoration also failed")
	f.want(t, "share-on", "share-off")
	if s.On() {
		t.Fatal("nothing is left to undo")
	}
}

func TestHotspotThatDoesNotStart(t *testing.T) {
	f, s := newFake()
	f.answers["hotspot-start"] = `{"error":"Hotspot unsupported","started":true}`
	_, err := s.Start("")
	wantError(t, err, "unsupported")
	f.want(t, "hotspot-start", "hotspot-stop")
	f.done, f.answers["hotspot-start"] = nil, "{}"
	f.answers["hotspot-start"] = `not json`
	_, err = s.Start("")
	wantError(t, err, "no sense")
}

func TestCountDevices(t *testing.T) {
	e := func(a, b, c, d byte, kind uint32) neighbour {
		return neighbour{Length: 6, Addr: [4]byte{a, b, c, d}, Type: kind}
	}
	if n := countDevices([]neighbour{e(192, 168, 137, 20, 3), e(192, 168, 137, 21, 3), e(192, 168, 137, 174, 4), e(192, 168, 137, 22, 2), e(192, 168, 137, 255, 4), e(192, 168, 1, 7, 3)}); n != 3 {
		t.Fatal(n)
	}
	t.Log(Devices(), Cables()) // reading the real table must not crash
}

// fakeSharing stands in for the Windows objects, so that the real scripts can run here.
const fakeSharing = `
$ErrorActionPreference = 'Stop'
function New-FakeConnection($guid, $name, $enabled, $type, $failEnable = $false) {
    $config = [pscustomobject]@{
        SharingEnabled = [bool]$enabled
        SharingConnectionType = [int]$type
        FailEnable = [bool]$failEnable
    }
    $config | Add-Member -MemberType ScriptMethod -Name EnableSharing -Value {
        param($newType)
        if ($this.FailEnable) { throw 'simulated sharing failure' }
        $this.SharingEnabled = $true
        $this.SharingConnectionType = [int]$newType
    }
    $config | Add-Member -MemberType ScriptMethod -Name DisableSharing -Value {
        $this.SharingEnabled = $false
    }
    return [pscustomobject]@{
        Guid = $guid
        Name = $name
        Config = $config
    }
}
$script:connections = @(
    New-FakeConnection $env:TEST_VPN_GUID 'Hotspot Bypass' $false -1
    New-FakeConnection $env:TEST_OLD_GUID 'Existing connection' $true 0
    New-FakeConnection $env:TEST_OUTPUT_GUID 'Ethernet' $true 1
)
$script:manager = [pscustomobject]@{ EnumEveryConnection = $script:connections }
$script:manager | Add-Member -MemberType ScriptMethod -Name NetConnectionProps -Value {
    param($connection)
    return [pscustomobject]@{ Guid = $connection.Guid; Name = $connection.Name }
}
$script:manager | Add-Member -MemberType ScriptMethod -Name INetSharingConfigurationForINetConnection -Value {
    param($connection)
    return $connection.Config
}
function New-Object {
    param([string]$ComObject)
    if ($ComObject -ne 'HNetCfg.HNetShare') { throw 'Unexpected COM request' }
    return $script:manager
}
function Get-NetAdapter {
    param([string]$Name, [switch]$IncludeHidden, [string]$ErrorAction)
    if ($Name) {
        return [pscustomobject]@{ Status = 'Up'; InterfaceGuid = $env:TEST_VPN_GUID }
    }
    return [pscustomobject]@{ Status = 'Up'; InterfaceGuid = $env:TEST_OUTPUT_GUID }
}
function Get-Snapshot {
    return @($script:connections | ForEach-Object {
        @{ name = $_.Name; enabled = $_.Config.SharingEnabled; type = $_.Config.SharingConnectionType }
    })
}
`

type connection struct {
	Name    string
	Enabled bool
	Type    int
}

// scripts runs share-on and then share-off in the real PowerShell against fakeSharing.
func scripts(t *testing.T, setup string) (problem, partial string, undone bool, state map[string]connection) {
	t.Helper()
	t.Parallel()
	script := fakeSharing + setup + `
try {
  $enabled = & {
` + shareOn + `
  } | ConvertFrom-Json
  if ($enabled -and -not $enabled.error) {
    $env:SHARE_STATE = $enabled | ConvertTo-Json -Compress -Depth 5
    $disabled = & {
` + shareOff + `
    } | ConvertFrom-Json
  }
  $errorText = ''
} catch { $errorText = $_.Exception.Message }
@{ error = $errorText; partial = [string]$enabled.error; undone = [bool]$disabled; state = (Get-Snapshot) } | ConvertTo-Json -Compress -Depth 6
`
	output, err := powershell(script, "TEST_VPN_GUID="+vpnID, "TEST_OLD_GUID="+oldID, "TEST_OUTPUT_GUID="+cableID, "SHARE_OUTPUT="+cableID, "SHARE_VPN=Hotspot Bypass")
	if err != nil {
		t.Fatal(err)
	}
	var result struct {
		Error, Partial string
		Undone         bool
		State          []connection
	}
	if err := json.Unmarshal(output, &result); err != nil {
		t.Fatalf("%v: %s", err, output)
	}
	state = map[string]connection{}
	for _, c := range result.State {
		state[c.Name] = c
	}
	return result.Error, result.Partial, result.Undone, state
}

func wantBefore(t *testing.T, state map[string]connection) {
	t.Helper()
	if state["Hotspot Bypass"].Enabled || state["Existing connection"] != (connection{"Existing connection", true, 0}) || state["Ethernet"] != (connection{"Ethernet", true, 1}) {
		t.Fatalf("not as before: %+v", state)
	}
}

func TestScriptsReplaceAndRestore(t *testing.T) {
	problem, _, undone, state := scripts(t, "")
	if problem != "" || !undone {
		t.Fatal(problem)
	}
	wantBefore(t, state)
}

func TestScriptsWithoutEarlierSharing(t *testing.T) {
	problem, _, undone, state := scripts(t, "$script:connections[1].Config.SharingEnabled = $false\n$script:connections[2].Config.SharingEnabled = $false\n")
	if problem != "" || !undone {
		t.Fatal(problem)
	}
	for _, c := range state {
		if c.Enabled {
			t.Fatalf("%+v", state)
		}
	}
}

func TestScriptsLeaveOtherSharingAlone(t *testing.T) {
	problem, _, _, state := scripts(t, `$script:connections[2].Guid = '00000000-0000-4000-8000-000000000003'
$script:connections += @(New-FakeConnection $env:TEST_OUTPUT_GUID 'Selected Ethernet' $false -1)
$script:manager.EnumEveryConnection = $script:connections
`)
	wantError(t, errors.New(problem), "already in use")
	wantBefore(t, state)
}

func TestScriptsGoBackAfterAFailure(t *testing.T) {
	problem, _, _, state := scripts(t, "$script:connections[0].Config.FailEnable = $true\n")
	wantError(t, errors.New(problem), "simulated sharing failure")
	wantBefore(t, state)
}

func TestScriptsTellWhatCouldNotGoBack(t *testing.T) {
	_, partial, undone, _ := scripts(t, "$script:connections[0].Config.FailEnable = $true\n$script:connections[1].Config.FailEnable = $true\n")
	wantError(t, errors.New(partial), "Restoration also failed")
	if undone {
		t.Fatal("it was not undone")
	}
}

func TestMessagesAreReadable(t *testing.T) {
	t.Parallel()
	const long = "Internet Connection Sharing is already in use by another adapter. Disable that sharing before sharing here."
	_, err := powershell("$ErrorActionPreference = 'Stop'\nthrow '" + long + "'")
	if err == nil || err.Error() != long {
		t.Fatalf("got %q", err)
	}
	output, err := powershell("[Console]::OutputEncoding = [Text.Encoding]::UTF8\nConvertTo-Json -Compress -InputObject @{ name = $env:NAME }", "NAME=以太网 é")
	if err != nil || !strings.Contains(string(output), "以太网 é") {
		t.Fatalf("%q, %v", output, err)
	}
}

// Any program of the user can put modules into their folders, or name a profiler. With administrator
// rights, none of that may run.
func TestScriptsIgnoreWhatTheUserSetUp(t *testing.T) {
	folder := filepath.Join(t.TempDir(), "NetAdapter")
	os.Mkdir(folder, 0o755)
	os.WriteFile(filepath.Join(folder, "NetAdapter.psm1"), []byte("function Get-NetAdapter { 'planted' }"), 0o644)
	t.Setenv("PSModulePath", filepath.Dir(folder)+";"+os.Getenv("PSModulePath"))
	t.Setenv("COR_PROFILER", "{planted}")
	output, err := powershell("(Get-Command Get-NetAdapter).Module.ModuleBase; $env:PSModulePath; \"profiler:$env:COR_PROFILER\"")
	lines := strings.Fields(strings.ToLower(string(output)))
	system, _ := windows.GetSystemDirectory()
	own := strings.ToLower(filepath.Join(system, `WindowsPowerShell\v1.0\Modules`))
	if err != nil || len(lines) != 3 || lines[0] != own+`\netadapter` || lines[1] != own || lines[2] != "profiler:" {
		t.Fatalf("%q %v", lines, err)
	}
}
