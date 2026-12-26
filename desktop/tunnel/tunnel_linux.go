package tunnel

import (
	"bufio"
	"errors"
	"fmt"
	"io"
	"net/netip"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"time"

	"github.com/xjasonlyu/tun2socks/v2/core/device/tun"
)

const (
	deviceName = "hbvpn0" // the helper makes it
	// Installed by the .deb, together with the text of the password question.
	installedHelper = "/usr/lib/hotspot-bypass/hotspot-bypass-net"
	passwordTime    = 2 * time.Minute
)

// Tunnel is the VPN: a network device whose traffic goes to the phone. Only the helper runs
// as root. It undoes everything when this program closes the pipe to it, also by crashing.
type Tunnel struct {
	*engine
	Warning string // a part that did not work, but without which the VPN is still useful

	helper *exec.Cmd
	pipe   io.Closer
}

// Open asks for the password of an administrator.
func Open(phone *Phone, dns netip.Addr) (*Tunnel, error) {
	t := &Tunnel{}
	if err := t.prepare(dns); err != nil {
		return nil, err
	}
	var err error
	if t.engine, err = openDevice(phone); err != nil {
		t.Close()
		return nil, fmt.Errorf("the network device could not be opened: %w", err)
	}
	return t, nil
}

// Broken tells whether something else took the device away.
func (t *Tunnel) Broken() bool {
	_, err := os.Stat("/sys/class/net/" + deviceName)
	return err != nil
}

func openDevice(phone *Phone) (*engine, error) {
	d, err := tun.Open(deviceName, 0)
	if err != nil {
		return nil, err
	}
	return start(d, phone)
}

func (t *Tunnel) Close() {
	if t.engine != nil {
		t.engine.Close()
	}
	t.pipe.Close()
	stuck := time.AfterFunc(10*time.Second, func() { t.helper.Process.Kill() })
	t.helper.Wait()
	stuck.Stop()
}

// prepare starts the helper and waits until the device is there.
func (t *Tunnel) prepare(dns netip.Addr) error {
	path, staged, err := helperPath()
	if err != nil {
		return err
	}
	if staged {
		defer os.RemoveAll(filepath.Dir(path)) // it runs from memory by then
	}
	command := []string{path, strconv.Itoa(os.Getuid()), dns.String()}
	if os.Geteuid() != 0 {
		pkexec, err := exec.LookPath("pkexec")
		if err != nil {
			return errors.New("pkexec is needed to set up the VPN. Install the package pkexec (or policykit-1) and try again")
		}
		command = append([]string{pkexec}, command...)
	}
	t.helper = exec.Command(command[0], command[1:]...)
	t.helper.Dir = "/" // the AppImage runs in its own mounted folder, which root may not read
	in, err := t.helper.StdinPipe()
	if err != nil {
		return err
	}
	out, err := t.helper.StdoutPipe()
	if err != nil {
		return err
	}
	var problem strings.Builder
	t.helper.Stderr = &problem
	if err := t.helper.Start(); err != nil {
		return err
	}
	t.pipe = in
	slow := time.AfterFunc(passwordTime, func() { in.Close(); t.helper.Process.Kill() })
	defer slow.Stop()
	for lines := bufio.NewScanner(out); lines.Scan(); {
		if lines.Text() == "ready" {
			return nil
		}
		if warning, ok := strings.CutPrefix(lines.Text(), "warning: "); ok {
			t.Warning = strings.TrimSpace(t.Warning + " " + warning)
		}
	}
	in.Close()
	t.helper.Wait()
	switch code := t.helper.ProcessState.ExitCode(); {
	case code == 126:
		return ErrRefused
	case code == 127:
		return errors.New("the password could not be asked for (no authentication agent?)")
	case strings.TrimSpace(problem.String()) != "":
		return errors.New(strings.TrimPrefix(strings.TrimSpace(problem.String()), "error: "))
	default:
		return fmt.Errorf("the network helper ended with code %d", code)
	}
}

// helperPath finds the helper. Root may not read the mounted AppImage of a user, so there
// the helper is copied to a private folder first.
func helperPath() (path string, staged bool, err error) {
	own, err := os.Executable()
	if err != nil {
		return "", false, err
	}
	path = filepath.Join(filepath.Dir(own), filepath.Base(installedHelper))
	if _, err := os.Stat(path); err != nil {
		path = installedHelper
	}
	if _, err := os.Stat(path); err != nil {
		return "", false, fmt.Errorf("the network helper is missing (%s)", path)
	}
	if os.Getenv("APPIMAGE") == "" && !strings.Contains(path, "/.mount_") {
		return path, false, nil
	}
	data, err := os.ReadFile(path)
	if err != nil {
		return "", false, err
	}
	folder, err := os.MkdirTemp("", "hotspot-bypass-")
	if err != nil {
		return "", false, err
	}
	path = filepath.Join(folder, filepath.Base(installedHelper))
	if err := os.WriteFile(path, data, 0o700); err != nil {
		os.RemoveAll(folder)
		return "", false, err
	}
	return path, true, nil
}
