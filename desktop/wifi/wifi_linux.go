// Package wifi joins the phone's Wi-Fi.
package wifi

import (
	"context"
	"slices"
	"time"

	"github.com/godbus/dbus/v5"
)

// NetworkManager is the network service of most Linux systems with a desktop.
const (
	service     = "org.freedesktop.NetworkManager"
	object      = "/org/freedesktop/NetworkManager"
	stored      = service + ".Settings"
	connected   = service + ".Connection.Active"
	stateSignal = connected + ".StateChanged"
	joinTime    = 45 * time.Second // NetworkManager gives up earlier by itself

	typeWiFi            = 2  // of a device
	unavailable         = 20 // state of a device: off, or no driver
	activated           = 2  // state of a connection
	deactivated         = 4
	reasonNoSecrets     = 9 // why a connection ended
	reasonLoginFailed   = 10
	wireless, wirelessS = "802-11-wireless", "802-11-wireless-security"
)

type settings map[string]map[string]dbus.Variant

// WiFi is this computer's Wi-Fi.
type WiFi struct{ bus *dbus.Conn }

func Open() (*WiFi, error) {
	bus, err := dbus.ConnectSystemBus()
	if err != nil {
		return nil, ErrNoAdapter
	}
	return &WiFi{bus}, nil
}

func (w *WiFi) Close() { w.bus.Close() }

func get[T any](w *WiFi, path dbus.ObjectPath, property string) (value T) {
	if v, err := w.bus.Object(service, path).GetProperty(property); err == nil {
		value, _ = v.Value().(T)
	}
	return value
}

func (w *WiFi) adapter() (dbus.ObjectPath, error) {
	var devices []dbus.ObjectPath
	if err := w.bus.Object(service, object).Call(service+".GetDevices", 0).Store(&devices); err != nil {
		return "", ErrNoAdapter
	}
	for _, d := range devices {
		if get[uint32](w, d, service+".Device.DeviceType") == typeWiFi && get[uint32](w, d, service+".Device.State") > unavailable {
			return d, nil
		}
	}
	return "", ErrNoAdapter
}

func (w *WiFi) name(accessPoint dbus.ObjectPath) string {
	return string(get[[]byte](w, accessPoint, service+".AccessPoint.Ssid"))
}

func (w *WiFi) current(adapter dbus.ObjectPath) string {
	return w.name(get[dbus.ObjectPath](w, adapter, service+".Device.Wireless.ActiveAccessPoint"))
}

// Current is the network that this computer is on, or "".
func (w *WiFi) Current() string {
	if adapter, err := w.adapter(); err == nil {
		return w.current(adapter)
	}
	return ""
}

// Look can also start a search. The next Look has its results.
func (w *WiFi) Look(search bool) Look {
	adapter, err := w.adapter()
	if err != nil {
		return Look{Unsure: true}
	}
	l := Look{Current: w.current(adapter)}
	var points []dbus.ObjectPath
	device := w.bus.Object(service, adapter)
	l.Unsure = device.Call(service+".Device.Wireless.GetAllAccessPoints", 0).Store(&points) != nil
	for _, p := range points {
		if name := w.name(p); name != "" && !slices.Contains(l.Names, name) {
			l.Names = append(l.Names, name)
		}
	}
	if search {
		device.Call(service+".Device.Wireless.RequestScan", 0, map[string]dbus.Variant{})
	}
	return l
}

// find returns the stored entries for a network.
func (w *WiFi) find(name string) (found []dbus.ObjectPath) {
	var all []dbus.ObjectPath
	w.bus.Object(service, object+"/Settings").Call(stored+".ListConnections", 0).Store(&all)
	for _, path := range all {
		var s settings
		if w.bus.Object(service, path).Call(stored+".Connection.GetSettings", 0).Store(&s) != nil {
			continue
		}
		if ssid, _ := s[wireless]["ssid"].Value().([]byte); string(ssid) == name {
			found = append(found, path)
		}
	}
	return found
}

// Knows tells whether NetworkManager has the password for this network.
func (w *WiFi) Knows(name string) bool { return len(w.find(name)) > 0 }

func (w *WiFi) forget(name string) {
	for _, path := range w.find(name) {
		w.bus.Object(service, path).Call(stored+".Connection.Delete", 0)
	}
}

// Join connects this computer to a network and waits until that can be used. NetworkManager
// keeps the password; an empty one means the kept one.
func (w *WiFi) Join(ctx context.Context, name, password string) error {
	adapter, err := w.adapter()
	if err != nil {
		return err
	}
	if password == "" {
		if w.current(adapter) == name && get[uint32](w, adapter, service+".Device.State") == 100 {
			return nil
		}
		found := w.find(name)
		if len(found) == 0 {
			return ErrNoPassword
		}
		return w.activate(ctx, func(call func(string, ...any) *dbus.Call) (active dbus.ObjectPath, err error) {
			return active, call("ActivateConnection", found[0], adapter, dbus.ObjectPath("/")).Store(&active)
		})
	}
	w.forget(name)
	v := dbus.MakeVariant
	entry := settings{
		"connection": {"id": v(name), "type": v(wireless), "autoconnect": v(false)},
		wireless:     {"ssid": v([]byte(name)), "mode": v("infrastructure")},
		wirelessS:    {"key-mgmt": v("wpa-psk"), "psk": v(password)},
		"ipv4":       {"method": v("auto")},
		"ipv6":       {"method": v("auto")},
	}
	err = w.activate(ctx, func(call func(string, ...any) *dbus.Call) (active dbus.ObjectPath, err error) {
		var path dbus.ObjectPath
		return active, call("AddAndActivateConnection", entry, adapter, dbus.ObjectPath("/")).Store(&path, &active)
	})
	if err == ErrPassword {
		w.forget(name)
	}
	return err
}

// activate starts a connection and waits for its end result.
func (w *WiFi) activate(ctx context.Context, start func(func(string, ...any) *dbus.Call) (dbus.ObjectPath, error)) error {
	ctx, cancel := context.WithTimeout(ctx, joinTime)
	defer cancel()
	match := []dbus.MatchOption{dbus.WithMatchInterface(connected), dbus.WithMatchMember("StateChanged")}
	signals := make(chan *dbus.Signal, 16)
	w.bus.Signal(signals)
	defer w.bus.RemoveSignal(signals)
	if err := w.bus.AddMatchSignal(match...); err != nil {
		return err
	}
	defer w.bus.RemoveMatchSignal(match...)

	manager := w.bus.Object(service, object)
	active, err := start(func(method string, args ...any) *dbus.Call {
		return manager.CallWithContext(ctx, service+"."+method, 0, args...)
	})
	if err != nil {
		return err
	}
	if get[uint32](w, active, connected+".State") == activated {
		return nil
	}
	for {
		select {
		case <-ctx.Done():
			manager.Call(service+".DeactivateConnection", 0, active)
			if ctx.Err() == context.DeadlineExceeded {
				return ErrNotFound
			}
			return ctx.Err()
		case s := <-signals:
			if s == nil {
				return ErrNoAdapter // the bus is gone
			}
			var state, reason uint32
			if s.Path != active || s.Name != stateSignal || dbus.Store(s.Body, &state, &reason) != nil {
				continue
			}
			switch {
			case state == activated:
				return nil
			case state == deactivated && (reason == reasonNoSecrets || reason == reasonLoginFailed):
				return ErrPassword
			case state == deactivated:
				return ErrNotFound
			}
		}
	}
}

// Back returns to the network from before.
func (w *WiFi) Back(name string) {
	if found := w.find(name); name != "" && len(found) > 0 {
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		w.Join(ctx, name, "")
	}
}
