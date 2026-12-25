package wifi

import (
	"context"
	"errors"
	"fmt"
	"net/netip"
	"sync"
	"time"

	"golang.org/x/sys/windows"
)

const (
	connectTime = 10 * time.Second // usually it takes less than 1
	addressTime = 8 * time.Second  // usually less than 1
)

// WiFi is this computer's Wi-Fi.
type WiFi struct {
	api *Client

	mu      sync.Mutex
	current string        // the network Windows is on
	target  string        // the one that Join wants
	ended   *Event        // how joining it failed
	changed chan struct{} // closed and renewed with every event
}

func Open() (*WiFi, error) {
	api, err := openClient()
	if err != nil {
		return nil, ErrNoAdapter // without its Wi-Fi service, Windows has none
	}
	w := &WiFi{api: api, changed: make(chan struct{})}
	if adapter, err := api.Adapter(); err == nil {
		w.current, _ = api.Current(adapter)
	}
	return w, api.Listen(w.event)
}

func (w *WiFi) Close() { w.api.Close() }

func (w *WiFi) event(e Event) {
	w.mu.Lock()
	defer w.mu.Unlock()
	switch e.Kind {
	case Connected:
		w.current = e.Profile
	case Disconnected:
		if w.current == e.Profile {
			w.current = ""
		}
		fallthrough
	case Failed:
		// Windows can tell the same failure twice, first exactly and then vaguely.
		if e.Profile == w.target && (w.ended == nil || !w.ended.WrongPassword()) {
			w.ended = &e
		}
	}
	close(w.changed)
	w.changed = make(chan struct{})
}

// wait returns when is says so, asked after every event.
func (w *WiFi) wait(ctx context.Context, limit time.Duration, is func() bool) bool {
	ctx, cancel := context.WithTimeout(ctx, limit)
	defer cancel()
	for {
		w.mu.Lock()
		done, changed := is(), w.changed
		w.mu.Unlock()
		if done {
			return true
		}
		select {
		case <-changed:
		case <-ctx.Done():
			return false
		}
	}
}

// Current is the network that this computer is on, or "".
func (w *WiFi) Current() string { w.mu.Lock(); defer w.mu.Unlock(); return w.current }

// Look can also start a search, a short pause for the network in use. The next Look has its results.
func (w *WiFi) Look(search bool) Look {
	l := Look{Current: w.Current(), Unsure: true}
	adapter, err := w.api.Adapter()
	if err != nil {
		return l
	}
	names, ok, err := w.api.Networks(adapter)
	if ok && err == nil {
		l.Names, l.Unsure = names, false
	}
	if search {
		w.api.Scan(adapter)
	}
	return l
}

// Knows tells whether Windows has the password for this network.
func (w *WiFi) Knows(name string) bool {
	adapter, err := w.api.Adapter()
	return err == nil && w.api.Stored(adapter, name)
}

// Join connects this computer to a network and waits until that can be used. Windows keeps
// the password; an empty one means the kept one.
func (w *WiFi) Join(ctx context.Context, name, password string) error {
	adapter, err := w.api.Adapter()
	if err != nil {
		return ErrNoAdapter
	}
	before := w.Current()
	if before == name && password == "" {
		return w.settle(ctx, adapter, netip.Addr{})
	}
	if password != "" {
		if err := w.store(adapter, name, password); err != nil {
			return err
		}
	} else if !w.api.Stored(adapter, name) {
		return ErrNoPassword
	}
	// The router of the old network can stay listed for a while after a change.
	old := netip.Addr{}
	if before != "" && before != name {
		old, _ = Router(adapter)
	}
	if err := w.connect(ctx, adapter, name); err != nil {
		if password != "" && errors.Is(err, ErrPassword) {
			w.api.Forget(adapter, name) // so that Windows does not try it again by itself
		}
		return err
	}
	return w.settle(ctx, adapter, old)
}

func (w *WiFi) store(adapter windows.GUID, name, password string) error {
	err := w.api.Save(adapter, name, password, true)
	if errors.Is(err, windows.ERROR_ALREADY_EXISTS) || errors.Is(err, windows.ERROR_FILE_EXISTS) {
		// Windows overwrites an entry only when it is of the same kind: for everybody,
		// or for one person.
		w.api.Forget(adapter, name)
		err = w.api.Save(adapter, name, password, true)
	}
	return err
}

func (w *WiFi) connect(ctx context.Context, adapter windows.GUID, name string) error {
	w.mu.Lock()
	w.target, w.ended = name, nil
	joined := w.current == name
	w.mu.Unlock()
	defer func() { w.mu.Lock(); w.target = ""; w.mu.Unlock() }()
	if joined { // with a new password, only a new connection shows if it is right
		w.api.Disconnect(adapter)
		w.wait(ctx, 2*time.Second, func() bool { return w.current == "" })
		w.mu.Lock()
		w.ended = nil
		w.mu.Unlock()
	}
	if err := w.api.Connect(adapter, name); err != nil {
		if errors.Is(err, windows.ERROR_NDIS_DOT11_POWER_STATE_INVALID) || errors.Is(err, windows.ERROR_INVALID_STATE) {
			return ErrNoAdapter // Wi-Fi is off, or airplane mode is on
		}
		return err
	}
	var ended *Event
	ok := w.wait(ctx, connectTime, func() bool { ended = w.ended; return ended != nil || w.current == name })
	if !ok {
		// Windows keeps trying a wrong password, and only says so when it is stopped.
		w.api.Disconnect(adapter)
		w.wait(context.WithoutCancel(ctx), 2*time.Second, func() bool { ended = w.ended; return ended != nil })
	}
	if ended != nil && !ended.WrongPassword() { // the exact reason can follow
		w.wait(ctx, 50*time.Millisecond, func() bool { ended = w.ended; return ended.WrongPassword() })
	}
	switch {
	case ctx.Err() != nil:
		return ctx.Err()
	case ended != nil && ended.WrongPassword():
		return ErrPassword
	case !ok || ended != nil:
		return ErrNotFound
	}
	return nil
}

// settle waits for an address from the phone.
func (w *WiFi) settle(ctx context.Context, adapter windows.GUID, old netip.Addr) error {
	waiting, cancel := context.WithTimeout(ctx, addressTime)
	defer cancel()
	if _, err := WaitRouter(waiting, adapter, old); err != nil {
		if ctx.Err() != nil {
			return ctx.Err()
		}
		return fmt.Errorf("the phone's Wi-Fi gave this computer no address: %w", err)
	}
	w.api.Steady(adapter, true)
	return nil
}

// Back returns to the network from before.
func (w *WiFi) Back(name string) {
	adapter, err := w.api.Adapter()
	if err != nil {
		return
	}
	w.api.Steady(adapter, false)
	if name != "" && w.api.Connect(adapter, name) == nil {
		w.wait(context.Background(), 5*time.Second, func() bool { return w.current == name })
	}
}
