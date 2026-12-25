// Package share lets a console use this laptop's connection. Windows does the work: its Mobile
// Hotspot takes the VPN as its internet, and for a cable there is Internet Connection Sharing.
// Both can only be reached well from PowerShell, so the .ps1 files here are run with administrator rights.
package share

import (
	"context"
	_ "embed"
	"encoding/json"
	"errors"
	"fmt"
	"net/netip"
	"os"
	"os/exec"
	"path/filepath"
	"slices"
	"strings"
	"syscall"
	"time"
	"unsafe"

	"golang.org/x/sys/windows"
	"golang.zx2c4.com/wireguard/windows/tunnel/winipcfg"
)

//go:embed hotspot-start.ps1
var hotspotStart string

//go:embed hotspot-stop.ps1
var hotspotStop string

//go:embed share-on.ps1
var shareOn string

//go:embed share-off.ps1
var shareOff string

// Possible: this system can share.
const Possible = true

const scriptTime = 60 * time.Second

// Cable is a network adapter that a console can be plugged into.
type Cable struct{ ID, Name string }

// Hotspot is the Wi-Fi that a console can join.
type Hotspot struct{ Name, Password string }

// Sharer turns sharing on and off. Its methods must not run at the same time.
type Sharer struct {
	vpn    string // name of the network adapter to share
	run    func(script string, env ...string) ([]byte, error)
	cables func() []Cable
	undo   *undo // what Stop has to do
}

type undo struct {
	Hotspot  bool            // stop it
	Timeout  bool            // let Windows turn off an unused hotspot again
	Settings json.RawMessage // what share-on.ps1 changed, or nil
}

func New(vpn string) *Sharer { return &Sharer{vpn: vpn, run: powershell, cables: Cables} }

// PowerShell adds the user's own folder of modules by itself, so it has to go in there too.
const modules = "$env:PSModulePath = \"$PSHOME\\Modules\"\n"

func powershell(script string, env ...string) ([]byte, error) {
	system, err := windows.GetSystemDirectory()
	if err != nil {
		return nil, err
	}
	ctx, cancel := context.WithTimeout(context.Background(), scriptTime)
	defer cancel()
	c := exec.CommandContext(ctx, filepath.Join(system, `WindowsPowerShell\v1.0\powershell.exe`), "-NoProfile", "-NonInteractive", "-Command", modules+script)
	c.Env = append(environment(system), env...)
	c.SysProcAttr = &syscall.SysProcAttr{HideWindow: true}
	output, err := c.Output()
	if err == nil {
		return output, nil
	}
	var exit *exec.ExitError
	if ctx.Err() != nil {
		return nil, errors.New("Windows took too long")
	}
	if errors.As(err, &exit) {
		// The message, without the lines that say where in the script it was.
		text, _, _ := strings.Cut(string(exit.Stderr), "\n")
		if text = strings.TrimSpace(text); text != "" {
			return nil, errors.New(text)
		}
	}
	return nil, fmt.Errorf("Windows could not change its sharing: %w", err)
}

// environment is all that a script gets to see. The usual one is not safe for a program with
// administrator rights: any other program can change the user's part of it, and could so make
// PowerShell load its own code.
func environment(system string) []string {
	home := filepath.Join(system, `WindowsPowerShell\v1.0`)
	return []string{
		"SystemRoot=" + filepath.Dir(system), "windir=" + filepath.Dir(system), "SystemDrive=" + filepath.VolumeName(system),
		"ComSpec=" + filepath.Join(system, "cmd.exe"), "Path=" + system + ";" + home, "PATHEXT=.COM;.EXE",
		"PSModulePath=" + filepath.Join(home, "Modules"), "TEMP=" + os.TempDir(), "TMP=" + os.TempDir(),
	}
}

// answer runs a script and reads what it says. Scripts can also report an error in there.
func (s *Sharer) answer(to any, script string, env ...string) error {
	output, err := s.run(script, env...)
	if err != nil {
		return err
	}
	if err := json.Unmarshal(output, to); err != nil {
		return errors.New("Windows gave an answer about sharing that makes no sense")
	}
	return nil
}

// On tells whether there is something for Stop to do.
func (s *Sharer) On() bool { return s.undo != nil }

// Start shares over the hotspot, or over the cable with this ID.
func (s *Sharer) Start(cable string) (Hotspot, error) {
	if s.undo != nil {
		return Hotspot{}, errors.New("sharing is already on")
	}
	if cable == "" {
		return s.hotspot()
	}
	if !slices.ContainsFunc(s.cables(), func(c Cable) bool { return c.ID == cable }) {
		return Hotspot{}, errors.New("nothing is plugged into this network adapter")
	}
	var settings json.RawMessage
	if err := s.answer(&settings, shareOn, "SHARE_VPN="+s.vpn, "SHARE_OUTPUT="+cable); err != nil {
		return Hotspot{}, err
	}
	s.undo = &undo{Settings: settings}
	var result struct{ Error string }
	json.Unmarshal(settings, &result)
	if result.Error != "" {
		return Hotspot{}, s.giveUp(errors.New(result.Error))
	}
	return Hotspot{}, nil
}

func (s *Sharer) hotspot() (Hotspot, error) {
	var spot struct {
		SSID, Password, Error string
		Started, Timeout      bool
	}
	if err := s.answer(&spot, hotspotStart, "SHARE_VPN="+s.vpn); err != nil {
		return Hotspot{}, err
	}
	if spot.Started {
		s.undo = &undo{Hotspot: true, Timeout: spot.Timeout}
	}
	if spot.Error != "" {
		return Hotspot{}, s.giveUp(errors.New(spot.Error))
	}
	return Hotspot{spot.SSID, spot.Password}, nil
}

// giveUp puts everything back after a failure. If that fails too, Stop can try it again.
func (s *Sharer) giveUp(err error) error {
	if again := s.Stop(); again != nil {
		return fmt.Errorf("%w Undoing it failed too: %v", err, again)
	}
	return err
}

// Stop puts everything back as it was.
func (s *Sharer) Stop() error {
	if s.undo == nil {
		return nil
	}
	var ignored any
	if s.undo.Settings != nil {
		if err := s.answer(&ignored, shareOff, "SHARE_STATE="+string(s.undo.Settings)); err != nil {
			return err
		}
		s.undo.Settings = nil
	}
	if s.undo.Hotspot {
		if err := s.answer(&ignored, hotspotStop, "SHARE_VPN="+s.vpn, fmt.Sprint("SHARE_TIMEOUT=", s.undo.Timeout)); err != nil {
			return err
		}
	}
	s.undo = nil
	return nil
}

// Cables lists the network adapters with something plugged in.
func Cables() (list []Cable) {
	rows, err := winipcfg.GetIfTable2Ex(winipcfg.MibIfEntryNormal)
	if err != nil {
		return nil
	}
	const hardware = 1
	for i := range rows {
		r := &rows[i]
		if r.Type == winipcfg.IfTypeEthernetCSMACD && uint8(r.InterfaceAndOperStatusFlags)&hardware != 0 && r.OperStatus == winipcfg.IfOperStatusUp {
			list = append(list, Cable{strings.ToUpper(strings.Trim(r.InterfaceGUID.String(), "{}")), r.Alias()})
		}
	}
	return list
}

var getIPNetTable = windows.NewLazySystemDLL("iphlpapi.dll").NewProc("GetIpNetTable")

type neighbour struct {
	Index, Length uint32
	Hardware      [8]byte
	Addr          [4]byte
	Type          uint32
}

// Devices counts the ones that use this laptop's connection. Windows always gives them
// addresses in 192.168.137.0/24.
func Devices() int {
	var size uint32
	getIPNetTable.Call(0, uintptr(unsafe.Pointer(&size)), 0)
	size += 1024 // in case there are more by now
	table := make([]byte, size)
	if code, _, _ := getIPNetTable.Call(uintptr(unsafe.Pointer(&table[0])), uintptr(unsafe.Pointer(&size)), 0); code != 0 {
		return 0
	}
	const start = 4
	count := int(*(*uint32)(unsafe.Pointer(&table[0])))
	return countDevices(unsafe.Slice((*neighbour)(unsafe.Pointer(&table[start])), count))
}

func countDevices(list []neighbour) (n int) {
	const dynamic, static = 3, 4 // Mobile Hotspot lists the devices that have joined as static
	for _, e := range list {
		a := netip.AddrFrom4(e.Addr).As4()
		if (e.Type == dynamic || e.Type == static) && e.Length == 6 && a[0] == 192 && a[1] == 168 && a[2] == 137 && a[3] != 1 && a[3] != 255 {
			n++
		}
	}
	return n
}
