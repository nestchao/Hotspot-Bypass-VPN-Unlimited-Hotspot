package wifi

import (
	"context"
	"os/exec"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/godbus/dbus/v5"
)

const (
	card   = dbus.ObjectPath(object + "/Devices/3")
	cable  = dbus.ObjectPath(object + "/Devices/1")
	active = dbus.ObjectPath(object + "/ActiveConnection/7")
	right  = "k7mp4x9t"
)

// fakeManager is a NetworkManager with a cable and a Wi-Fi card, on a bus of its own.
type fakeManager struct {
	bus     *dbus.Conn
	current dbus.ObjectPath // access point
	entries map[dbus.ObjectPath]settings
	off     bool
	silent  bool // never tells how joining ended
}

type (
	manager struct{ f *fakeManager }
	list    struct{ f *fakeManager }
	entry   struct {
		f    *fakeManager
		path dbus.ObjectPath
	}
	device     struct{ f *fakeManager }
	properties struct {
		f    *fakeManager
		path dbus.ObjectPath
	}
)

func (m manager) GetDevices() ([]dbus.ObjectPath, *dbus.Error) {
	return []dbus.ObjectPath{cable, card}, nil
}

func (m manager) ActivateConnection(c, d, _ dbus.ObjectPath) (dbus.ObjectPath, *dbus.Error) {
	m.f.join(m.f.entries[c])
	return active, nil
}

func (m manager) AddAndActivateConnection(s settings, d, _ dbus.ObjectPath) (dbus.ObjectPath, dbus.ObjectPath, *dbus.Error) {
	path := m.f.add(s)
	m.f.join(s)
	return path, active, nil
}

func (m manager) DeactivateConnection(dbus.ObjectPath) *dbus.Error { return nil }

func (f *fakeManager) add(s settings) dbus.ObjectPath {
	path := dbus.ObjectPath(object + "/Settings/" + string(rune('a'+len(f.entries))))
	f.entries[path] = s
	f.bus.Export(entry{f, path}, path, stored+".Connection")
	return path
}

func (f *fakeManager) join(s settings) {
	if f.silent {
		return
	}
	state, reason := uint32(activated), uint32(1)
	switch ssid := string(s[wireless]["ssid"].Value().([]byte)); {
	case ssid == "gone":
		state, reason = deactivated, 1
	case ssid == "home":
		f.current = "/ap/home"
	case s[wirelessS]["psk"].Value() != right:
		state, reason = deactivated, reasonNoSecrets
	default:
		f.current = "/ap/phone"
	}
	time.AfterFunc(50*time.Millisecond, func() {
		f.bus.Emit(active, stateSignal, uint32(1), uint32(0))
		f.bus.Emit(active, stateSignal, state, reason)
	})
}

func (l list) ListConnections() (all []dbus.ObjectPath, _ *dbus.Error) {
	for path := range l.f.entries {
		all = append(all, path)
	}
	return all, nil
}

func (e entry) GetSettings() (settings, *dbus.Error) { return e.f.entries[e.path], nil }
func (e entry) Delete() *dbus.Error                  { delete(e.f.entries, e.path); return nil }

func (d device) GetAllAccessPoints() ([]dbus.ObjectPath, *dbus.Error) {
	return []dbus.ObjectPath{"/ap/home", "/ap/phone", "/ap/home"}, nil
}
func (d device) RequestScan(map[string]dbus.Variant) *dbus.Error { return nil }

func (p properties) Get(_, name string) (dbus.Variant, *dbus.Error) {
	switch {
	case name == "DeviceType" && p.path == card:
		return dbus.MakeVariant(uint32(typeWiFi)), nil
	case name == "DeviceType":
		return dbus.MakeVariant(uint32(1)), nil
	case name == "State" && p.path == active:
		return dbus.MakeVariant(uint32(1)), nil
	case name == "State" && p.f.off:
		return dbus.MakeVariant(uint32(unavailable)), nil
	case name == "State":
		return dbus.MakeVariant(uint32(100)), nil
	case name == "ActiveAccessPoint":
		return dbus.MakeVariant(p.f.current), nil
	case name == "Ssid":
		return dbus.MakeVariant([]byte(map[dbus.ObjectPath]string{"/ap/home": "home", "/ap/phone": "DIRECT-HotspotBypass"}[p.path])), nil
	}
	return dbus.Variant{}, dbus.MakeFailedError(dbus.ErrMsgUnknownMethod)
}

func fake(t *testing.T) (*fakeManager, *WiFi) {
	daemon := exec.Command("dbus-daemon", "--session", "--nofork", "--print-address")
	out, err := daemon.StdoutPipe()
	if err != nil {
		t.Fatal(err)
	}
	if err := daemon.Start(); err != nil {
		t.Skip("needs dbus-daemon")
	}
	t.Cleanup(func() { daemon.Process.Kill(); daemon.Wait() })
	line := make([]byte, 500)
	n, _ := out.Read(line)
	connect := func() *dbus.Conn {
		c, err := dbus.Connect(strings.TrimSpace(string(line[:n])))
		if err != nil {
			t.Fatal(err)
		}
		return c
	}
	f := &fakeManager{bus: connect(), current: "/ap/home", entries: map[dbus.ObjectPath]settings{}}
	f.bus.Export(manager{f}, object, service)
	f.bus.Export(list{f}, object+"/Settings", stored)
	f.bus.Export(device{f}, card, service+".Device.Wireless")
	for _, path := range []dbus.ObjectPath{card, cable, active, "/ap/home", "/ap/phone"} {
		f.bus.Export(properties{f, path}, path, "org.freedesktop.DBus.Properties")
	}
	if _, err := f.bus.RequestName(service, dbus.NameFlagDoNotQueue); err != nil {
		t.Fatal(err)
	}
	f.add(settings{wireless: {"ssid": dbus.MakeVariant([]byte("home"))}})
	return f, &WiFi{connect()}
}

func TestJoin(t *testing.T) {
	const phone = "DIRECT-HotspotBypass"
	f, w := fake(t)
	ctx := context.Background()
	if l := w.Look(true); l.Current != "home" || l.Unsure || !slices.Equal(l.Names, []string{"home", phone}) {
		t.Fatalf("%+v", l)
	}
	join := func(name, password string, want error) {
		t.Helper()
		if err := w.Join(ctx, name, password); err != want {
			t.Fatalf("got %v, want %v", err, want)
		}
	}
	join(phone, "", ErrNoPassword)
	join(phone, "wrong-one", ErrPassword)
	if w.Knows(phone) {
		t.Fatal("keeps a wrong password")
	}
	join("gone", "whatever", ErrNotFound)
	join(phone, right, nil)
	join(phone, "", nil) // already there
	if w.Current() != phone || !w.Knows(phone) {
		t.Fatal("did not join")
	}
	w.Back("home")
	if w.Current() != "home" {
		t.Fatal("did not go back")
	}
	join(phone, "", nil) // with the kept password
	w.Back("home")

	f.silent = true
	short, cancel := context.WithTimeout(ctx, 100*time.Millisecond)
	defer cancel()
	if err := w.Join(short, phone, ""); err == nil {
		t.Fatal("joined without an answer")
	}
	f.off = true
	join(phone, "", ErrNoAdapter)
}
