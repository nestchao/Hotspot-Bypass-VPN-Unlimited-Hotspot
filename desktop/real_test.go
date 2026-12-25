package main

import (
	"context"
	"errors"
	"net/netip"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"sync"
	"testing"
	"testing/synctest"
	"time"

	"github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/desktop/share"
	"github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/desktop/tunnel"
	"github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/desktop/wifi"
)

const (
	home     = "home"
	phoneNet = "DIRECT-HotspotBypass"
	password = "k7mp4x9t"
)

// world is a computer and a phone that behave as a test wants.
type world struct {
	mu       sync.Mutex
	current  string
	stored   map[string]string
	inReach  []string
	away     bool // the phone is gone
	silent   bool // its app does not answer
	noNet    bool // it has no internet
	broken   bool // the adapter is gone
	refused  bool // no rights for the VPN
	stale    bool // still has an address from the phone, after leaving its Wi-Fi
	stuck    bool // sharing cannot be undone
	sharing  bool
	open     int // VPNs
	resets   int
	starts   bool // with the system
	searches int
	events   []string
}

func (w *world) did(what string) { w.events = append(w.events, what) }

func (w *world) set(f func()) { w.mu.Lock(); defer w.mu.Unlock(); f() }

func (w *world) Current() string { w.mu.Lock(); defer w.mu.Unlock(); return w.current }

func (w *world) Look(search bool) wifi.Look {
	w.mu.Lock()
	defer w.mu.Unlock()
	if search {
		w.searches++
	}
	return wifi.Look{Current: w.current, Names: slices.Clone(w.inReach)}
}

func (w *world) Knows(name string) bool {
	w.mu.Lock()
	defer w.mu.Unlock()
	return w.stored[name] != ""
}

func (w *world) Join(ctx context.Context, name, pw string) error {
	if !sleep(ctx, second) {
		return ctx.Err()
	}
	w.mu.Lock()
	defer w.mu.Unlock()
	if pw == "" {
		pw = w.stored[name]
	}
	switch {
	case pw == "":
		return wifi.ErrNoPassword
	case w.away || !slices.Contains(w.inReach, name):
		w.current = ""
		return wifi.ErrNotFound
	case pw != password:
		w.current = ""
		return wifi.ErrPassword
	}
	w.current, w.stored[name], w.stale = name, pw, false
	w.did("join")
	return nil
}

func (w *world) Back(name string) { w.set(func() { w.current = name; w.did("back") }) }

func (w *world) Answers(context.Context) error {
	w.mu.Lock()
	defer w.mu.Unlock()
	if w.away || w.silent || w.current != phoneNet {
		return errors.New("no answer")
	}
	return nil
}

func (w *world) Delay(_ netip.Addr, limit time.Duration) (time.Duration, error) {
	if w.Answers(nil) != nil || w.noNet {
		time.Sleep(limit)
		return 0, errors.New("no answer")
	}
	time.Sleep(40 * time.Millisecond)
	return 40 * time.Millisecond, nil
}

func (w *world) Reset() { w.set(func() { w.resets++ }) }

type fakeVPN struct{ *world }

func (v fakeVPN) Broken() bool     { v.mu.Lock(); defer v.mu.Unlock(); return v.broken }
func (v fakeVPN) Warnings() string { return "" }
func (v fakeVPN) Close()           { v.set(func() { v.open--; v.did("vpn off") }) }

type fakeSharer struct{ *world }

func (s fakeSharer) On() bool { s.mu.Lock(); defer s.mu.Unlock(); return s.sharing }
func (s fakeSharer) Start(cable string) (share.Hotspot, error) {
	time.Sleep(2 * second)
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.stuck {
		return share.Hotspot{}, errors.New("already in use by another adapter")
	}
	s.sharing = true
	return share.Hotspot{Name: "LAPTOP", Password: "secret12"}, nil
}
func (s fakeSharer) Stop() error {
	time.Sleep(2 * second)
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.stuck {
		return errors.New("busy")
	}
	s.sharing = false
	s.did("sharing off")
	return nil
}

func (w *world) parts(file string) Parts {
	return Parts{
		WiFi: w, Sharer: fakeSharer{w}, Rights: true, File: file,
		Phone: func(netip.AddrPort) Phone { return w },
		Tunnel: func(Phone, netip.Addr) (VPN, error) {
			w.mu.Lock()
			defer w.mu.Unlock()
			if w.refused {
				return nil, tunnel.ErrRefused
			}
			w.open++
			w.broken = false
			w.did("vpn on")
			return fakeVPN{w}, nil
		},
		Speed:   func() (int64, int64) { return 125_000, 0 },
		Cables:  func() []share.Cable { return []share.Cable{{ID: "a", Name: "Ethernet"}} },
		Devices: func() int { return 1 },
		Near:    func(netip.Addr) bool { return w.Current() == phoneNet || w.stale },
		Startup: func(on bool) error { w.starts = on; return nil },
		Starts:  func() bool { return w.starts },
	}
}

// try runs f in a world at home, with the phone in reach but not yet known.
func try(t *testing.T, f func(t *testing.T, w *world, r *Real)) {
	file := filepath.Join(t.TempDir(), "app", "settings.json")
	synctest.Test(t, func(t *testing.T) {
		w := &world{current: home, stored: map[string]string{home: "x"}, inReach: []string{home, phoneNet}}
		r := NewReal(w.parts(file))
		t.Cleanup(func() {
			w.set(func() { w.stuck = false })
			if err := r.Close(); err != nil {
				t.Error(err)
			}
			if w.open != 0 || w.sharing {
				t.Errorf("left behind: %d VPNs, sharing %v", w.open, w.sharing)
			}
			time.Sleep(time.Minute)
		})
		synctest.Wait()
		f(t, w, r)
	})
}

func after(t *testing.T, r *Real, d time.Duration, stage Stage, problem Problem) State {
	t.Helper()
	time.Sleep(d)
	synctest.Wait()
	s := r.State()
	if s.Stage != stage || s.Problem != problem {
		t.Fatalf("got %s %q, want %s %q; %+v", s.Stage, s.Problem, stage, problem, s.Log)
	}
	return s
}

func TestRealConnect(t *testing.T) {
	try(t, func(t *testing.T, w *world, r *Real) {
		s := after(t, r, 0, Idle, NoProblem)
		if s.WiFi != phoneNet || !s.Nearby || s.Saved || !s.FirstTime {
			t.Fatalf("%+v", s)
		}
		r.Connect(phoneNet, password)
		if s := after(t, r, second/2, Connecting, NoProblem); s.Step != StepJoin {
			t.Fatal(s.Step)
		}
		s = after(t, r, 30*second, Connected, NoProblem)
		if s.FirstTime || !s.Saved || s.Offline || s.Traffic.Down != 1 || slices.Max(s.Traffic.Delays) != 40 || s.Traffic.Seconds < 25 {
			t.Fatalf("%+v", s)
		}
		searches := w.searches
		after(t, r, 5*time.Minute, Connected, NoProblem)
		if w.searches != searches {
			t.Fatal("searching for networks makes games lag")
		}
		r.Disconnect()
		after(t, r, 5*second, Idle, NoProblem)
		if want := []string{"join", "vpn on", "vpn off", "back"}; !slices.Equal(w.events, want) || w.current != home {
			t.Fatalf("%v, on %s", w.events, w.current)
		}
		r.Connect(phoneNet, "") // the password is known now
		after(t, r, 10*second, Connected, NoProblem)
	})
}

func TestRealCancel(t *testing.T) {
	try(t, func(t *testing.T, w *world, r *Real) {
		r.Connect(phoneNet, password)
		time.Sleep(second / 2)
		r.Disconnect()
		after(t, r, 0, Idle, NoProblem)
		r.Connect(phoneNet, password)
		r.Connect(phoneNet, password) // a second click
		after(t, r, 10*second, Connected, NoProblem)
		if w.open != 1 {
			t.Fatalf("%d VPNs", w.open)
		}
	})
}

func TestRealOldAddress(t *testing.T) {
	try(t, func(t *testing.T, w *world, r *Real) {
		w.set(func() { w.stored[phoneNet], w.stale = password, true })
		r.Connect(phoneNet, "")
		after(t, r, 10*second, Connected, NoProblem)
	})
}

func TestRealProblems(t *testing.T) {
	for _, c := range []struct {
		problem  Problem
		change   func(*world)
		password string
	}{
		{WrongPassword, func(*world) {}, "wrong-one"},
		{WrongPassword, func(*world) {}, ""},
		{NotFound, func(w *world) { w.away = true }, password},
		{NoPhone, func(w *world) { w.silent = true }, password},
		{NoRights, func(w *world) { w.refused = true }, password},
	} {
		try(t, func(t *testing.T, w *world, r *Real) {
			w.set(func() { c.change(w) })
			r.Connect(phoneNet, c.password)
			s := after(t, r, 20*second, Idle, c.problem)
			if !s.Log[len(s.Log)-1].Bad || w.open != 0 || w.current != home {
				t.Fatalf("%+v, on %q", s, w.current)
			}
			if c.problem == WrongPassword && s.Saved {
				t.Fatal("a wrong password counts as saved")
			}
		})
	}
	try(t, func(t *testing.T, w *world, r *Real) {
		r.Rights = false
		r.Connect(phoneNet, password)
		after(t, r, 0, Idle, NoRights)
	})
}

func TestRealPhoneAway(t *testing.T) {
	try(t, func(t *testing.T, w *world, r *Real) {
		r.Connect(phoneNet, password)
		after(t, r, 10*second, Connected, NoProblem)
		r.StartSharing("wifi", "")
		after(t, r, 8*second, Connected, NoProblem)
		w.set(func() { w.silent = true })
		s := after(t, r, 20*second, NoAnswer, NoPhone)
		if s.Share.Stage != ShareOn || w.open != 1 {
			t.Fatal("sharing and the VPN should wait for the phone")
		}
		r.Connect(phoneNet, "")
		after(t, r, second/2, Connecting, NoProblem)
		after(t, r, 6*second, NoAnswer, NoPhone)
		w.set(func() { w.silent = false })
		after(t, r, 6*second, Connected, NoProblem)
		if w.resets != 1 {
			t.Fatal("dead connections stay open")
		}

		// its Wi-Fi goes too, and the computer is on none
		w.set(func() { w.away, w.current = true, "" })
		after(t, r, 30*second, NoAnswer, NotFound)
		w.set(func() { w.away = false })
		after(t, r, 10*second, Connected, NoProblem)

		// the user picks another Wi-Fi: only a click goes back
		w.set(func() { w.current = home })
		after(t, r, time.Minute, NoAnswer, Elsewhere)
		if w.current != home {
			t.Fatal("it took the user off their Wi-Fi")
		}
		r.Connect(phoneNet, "")
		after(t, r, 5*second, Connected, NoProblem)
	})
}

func TestRealOffline(t *testing.T) {
	try(t, func(t *testing.T, w *world, r *Real) {
		w.set(func() { w.noNet = true })
		r.Connect(phoneNet, password)
		if s := after(t, r, 15*second, Connected, NoProblem); !s.Offline {
			t.Fatal("nobody says that the phone has no internet")
		}
		w.set(func() { w.noNet = false })
		if s := after(t, r, 5*second, Connected, NoProblem); s.Offline {
			t.Fatal("still offline")
		}
		w.set(func() { w.noNet = true })
		if s := after(t, r, 30*second, Connected, NoProblem); !s.Offline {
			t.Fatal("it went offline unnoticed")
		}
	})
}

func TestRealSharing(t *testing.T) {
	try(t, func(t *testing.T, w *world, r *Real) {
		share := func(d time.Duration, stage ShareStage) Share {
			t.Helper()
			time.Sleep(d)
			synctest.Wait()
			s := r.State().Share
			if s.Stage != stage {
				t.Fatalf("sharing is %s, want %s", s.Stage, stage)
			}
			return s
		}
		r.StartSharing("wifi", "")
		share(0, ShareOff) // not connected
		r.Connect(phoneNet, password)
		after(t, r, 10*second, Connected, NoProblem)
		r.StartSharing("cable", "unknown")
		share(0, ShareOff)
		r.StartSharing("cable", "a")
		share(second, ShareStarting)
		if s := share(8*second, ShareOn); s.Name != "LAPTOP" || s.Devices != 1 {
			t.Fatalf("%+v", s)
		}
		w.set(func() { w.stuck = true })
		r.StopSharing()
		if s := share(3*second, ShareOn); s.Problem != "busy" {
			t.Fatalf("%+v", s)
		}
		r.Disconnect() // would leave Windows with half of the sharing
		if s := after(t, r, second, Connected, NoProblem); !s.Leaving {
			t.Fatal("the button seems dead")
		}
		if s := after(t, r, 3*second, Connected, NoProblem); s.Leaving {
			t.Fatal("still leaving")
		}
		if r.Close() == nil {
			t.Fatal("the app closes and leaves sharing on")
		}
		w.set(func() { w.stuck = false })
		r.Disconnect()
		after(t, r, 5*second, Idle, NoProblem)
		if i := slices.Index(w.events, "sharing off"); i < 0 || i > slices.Index(w.events, "vpn off") {
			t.Fatal(w.events)
		}

		r.Connect(phoneNet, "")
		after(t, r, 10*second, Connected, NoProblem)
		w.set(func() { w.stuck = true })
		r.StartSharing("wifi", "")
		if s := share(3*second, ShareOff); !strings.Contains(s.Problem, "in use") {
			t.Fatalf("%+v", s)
		}
		w.set(func() { w.stuck = false })
		r.StartSharing("wifi", "")
		time.Sleep(second)
		r.Disconnect() // while it is still starting
		after(t, r, 10*second, Idle, NoProblem)
		share(0, ShareOff)
	})
}

func TestRealAdapterGone(t *testing.T) {
	try(t, func(t *testing.T, w *world, r *Real) {
		r.Connect(phoneNet, password)
		after(t, r, 10*second, Connected, NoProblem)
		w.set(func() { w.broken = true })
		after(t, r, 5*second, Connected, NoProblem)
		if w.open != 1 || w.broken {
			t.Fatal("the VPN was not made again")
		}
		w.set(func() { w.broken, w.refused = true, true })
		after(t, r, 5*second, Idle, NoRights)
	})
}

func TestRealAutomatic(t *testing.T) {
	try(t, func(t *testing.T, w *world, r *Real) {
		w.set(func() { w.stored[phoneNet] = password })
		s := r.State().Settings
		s.Auto = true
		r.SetSettings(s)
		after(t, r, 20*second, Idle, NoProblem) // not while the user is changing it

		next := NewReal(r.Parts) // the app opens again
		defer func() { next.Close(); time.Sleep(time.Minute) }()
		after(t, next, 10*second, Connected, NoProblem)
		next.Disconnect()
		after(t, next, time.Minute, Idle, NoProblem) // the user does not want it
		w.set(func() { w.inReach = []string{home} })
		time.Sleep(10 * second)
		w.set(func() { w.inReach = []string{home, phoneNet} })
		after(t, next, 20*second, Connected, NoProblem) // the phone is back
	})
}

func TestRealKeepsSettings(t *testing.T) {
	try(t, func(t *testing.T, w *world, r *Real) {
		s := Settings{Startup: true, Theme: "dark", Address: "192.168.49.7", Port: 81, DNS: "1.1.1.1"}
		r.SetSettings(s)
		r.CloseGuide()
		r.Connect("DIRECT-other", password)
		time.Sleep(5 * second)
		p := r.Parts
		next := NewReal(p)
		if got := next.State(); got.Settings != s || got.WiFi != "DIRECT-other" || got.FirstTime {
			t.Fatalf("%+v", got)
		}
		next.Close()
		if data, _ := os.ReadFile(p.File); strings.Contains(string(data), password) {
			t.Fatal("the password is in the file")
		}
		p.Startup = func(bool) error { return errors.New("no") }
		next = NewReal(p)
		s.Startup = false
		next.SetSettings(s)
		if !next.State().Settings.Startup {
			t.Fatal("it says off, but it is still on")
		}
		next.Close()
		w.starts = false // the app was removed and installed again
		next = NewReal(p)
		if next.State().Settings.Startup {
			t.Fatal("it says on, but the system does not start it")
		}
		next.Close()
		os.WriteFile(p.File, []byte(`{"Settings":{"Port":-1,"DNS":"x"`), 0o600)
		next = NewReal(p) // a broken file
		if got := next.State().Settings; got.Port != 8080 || got.DNS != "8.8.8.8" {
			t.Fatalf("%+v", got)
		}
		next.Close()
		time.Sleep(time.Minute)
	})
}
