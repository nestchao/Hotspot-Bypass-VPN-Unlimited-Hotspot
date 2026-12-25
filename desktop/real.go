package main

import (
	"context"
	"encoding/json"
	"errors"
	"net"
	"net/netip"
	"os"
	"path/filepath"
	"runtime"
	"slices"
	"strings"
	"time"

	"github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/desktop/share"
	"github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/desktop/tunnel"
	"github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/desktop/wifi"
)

const (
	second      = time.Second
	lookEvery   = 5 * second
	searchEvery = 30 * second // each search is a short pause for the Wi-Fi in use
	quietEvery  = 10          // seconds between delays when nothing happens, to spare the phone's battery
	delayLimit  = second
	retryEvery  = 3 * second
	answerTries = 3
	offlineFrom = 5 // questions without an answer from the internet
)

// Parts are what Real works with. Tests have others.
type Parts struct {
	WiFi interface {
		Current() string
		Look(search bool) wifi.Look
		Knows(name string) bool
		Join(ctx context.Context, name, password string) error
		Back(name string)
	}
	Sharer interface {
		On() bool
		Start(cable string) (share.Hotspot, error)
		Stop() error
	}
	Phone   func(netip.AddrPort) Phone
	Tunnel  func(p Phone, dns netip.Addr) (VPN, error)
	Speed   func() (down, up int64) // bytes in the last second
	Cables  func() []share.Cable
	Devices func() int
	Near    func(netip.Addr) bool // this computer has an address in that one's network
	Startup func(on bool) error   // nil when not possible
	Starts  func() bool           // the system really does it; it can be undone from outside
	Rights  bool                  // to change the network
	File    string                // for what is kept
}

type Phone interface {
	Answers(context.Context) error
	Delay(dns netip.Addr, limit time.Duration) (time.Duration, error)
	Reset()
}

type VPN interface {
	Broken() bool
	Warnings() string
	Close()
}

// Real is the Backend that connects this computer.
type Real struct {
	board
	Parts
	stop    context.CancelFunc // ends the connection, or nil
	ended   chan struct{}      // closed when the last connection is cleaned up
	now     chan struct{}      // try again at once
	sharing chan struct{}      // holds one token: only one change of sharing at a time
	tried   bool               // connected automatically since the phone appeared
	closed  context.Context
	close   context.CancelFunc
}

// kept is what stays when the app closes. The system keeps the Wi-Fi password.
type kept struct {
	WiFi     string
	Guided   bool // no more guide card
	Settings Settings
}

func NewReal(p Parts) *Real {
	r := &Real{Parts: p, ended: make(chan struct{}), now: make(chan struct{}, 1), sharing: make(chan struct{}, 1)}
	r.closed, r.close = context.WithCancel(context.Background())
	close(r.ended)
	r.s = State{
		System: runtime.GOOS, Version: version, Stage: Idle, FirstTime: true, CanStart: p.Startup != nil,
		Share:    Share{Possible: p.Sharer != nil, Stage: ShareOff, Mode: "wifi"},
		Settings: Settings{Theme: "system", Address: "192.168.49.1", Port: 8080, DNS: "8.8.8.8"},
	}
	if data, err := os.ReadFile(p.File); err == nil {
		k := kept{Settings: r.s.Settings}
		if json.Unmarshal(data, &k) == nil {
			r.s.WiFi, r.s.FirstTime = k.WiFi, !k.Guided
			r.settings(k.Settings) // only what makes sense
		}
	}
	r.s.Settings.Startup = r.s.CanStart && p.Starts()
	r.log("The app started", false)
	go r.lookAround()
	return r
}

// save must run inside change.
func (r *Real) save() {
	data, _ := json.MarshalIndent(kept{r.s.WiFi, !r.s.FirstTime, r.s.Settings}, "", "  ")
	os.MkdirAll(filepath.Dir(r.File), 0o700)
	err := os.WriteFile(r.File+".new", data, 0o600)
	if err == nil {
		err = os.Rename(r.File+".new", r.File)
	}
	if err != nil {
		r.log("The settings could not be saved: "+err.Error(), true)
	}
}

func (r *Real) note(text string, bad bool) { r.change(func() { r.log(text, bad) }) }

// sleep waits, and tells whether to go on.
func sleep(ctx context.Context, d time.Duration) bool {
	select {
	case <-ctx.Done():
		return false
	case <-time.After(d):
		return true
	}
}

// lookAround keeps an eye on what the user can choose from, and connects automatically.
func (r *Real) lookAround() {
	for round := 0; ; round++ {
		r.look(round%int(searchEvery/lookEvery) == 0)
		if !sleep(r.closed, lookEvery) {
			return
		}
	}
}

func (r *Real) look(search bool) {
	s := r.State()
	var cables []Cable
	devices := 0
	if s.Share.Possible {
		for _, c := range r.Cables() {
			cables = append(cables, Cable{c.ID, c.Name})
		}
		if s.Share.Stage == ShareOn {
			devices = r.Devices()
		}
	}
	name, saved, nearby := s.WiFi, s.Saved, s.Nearby
	if s.Stage == Idle {
		var l wifi.Look
		if r.WiFi != nil {
			l = r.WiFi.Look(search)
		}
		if name == "" { // the first phone that is there
			i := slices.IndexFunc(append([]string{l.Current}, l.Names...), func(n string) bool { return strings.HasPrefix(n, wifi.Phones) })
			if i == 0 {
				name = l.Current
			} else if i > 0 {
				name = l.Names[i-1]
			}
		}
		here := r.here(s.Settings.Address)
		nearby = here || name != "" && slices.Contains(l.Names, name)
		saved = here && (name == "" || l.Current == name) || name != "" && r.WiFi != nil && r.WiFi.Knows(name)
	}
	connect := false
	r.change(func() {
		if !slices.Equal(r.s.Share.Cables, cables) {
			r.s.Share.Cables = cables
		}
		if sh := &r.s.Share; sh.Stage == ShareOn && sh.Devices != devices {
			if devices > sh.Devices {
				r.log("A device joined", false)
			}
			sh.Devices = devices
		}
		if r.s.Stage != Idle || r.s.WiFi != s.WiFi { // the user was faster
			return
		}
		r.s.WiFi, r.s.Saved, r.s.Nearby = name, saved, nearby
		if !nearby {
			r.tried = false
		}
		connect = r.s.Settings.Auto && saved && nearby && !r.tried
	})
	if connect {
		r.Connect(name, "")
	}
}

// here tells whether this computer is on the phone's network.
func (r *Real) here(address string) bool {
	a, err := netip.ParseAddr(address)
	return err == nil && r.Near(a)
}

func (r *Real) Connect(name, password string) {
	r.change(func() {
		if r.closed.Err() != nil || r.s.Leaving {
			return
		}
		switch r.s.Stage {
		case NoAnswer:
			select {
			case r.now <- struct{}{}:
			default:
			}
			r.s.Stage, r.s.Step, r.s.Problem = Connecting, StepJoin, NoProblem
			return
		case Connecting, Connected:
			return
		}
		r.tried = true
		r.s.WiFi, r.s.Problem, r.s.Details = name, NoProblem, ""
		if !r.Rights {
			r.s.Problem = NoRights
			return
		}
		r.s.Stage, r.s.Step, r.s.Traffic, r.s.Offline = Connecting, StepJoin, Traffic{}, false
		r.save()
		r.log("Connecting to your phone", false)
		ctx, stop := context.WithCancel(r.closed)
		before, ended := r.ended, make(chan struct{})
		r.stop, r.ended = stop, ended
		c := &connection{r: r, ctx: ctx, name: name, password: password, address: r.s.Settings.Address, port: r.s.Settings.Port, dns: netip.MustParseAddr(r.s.Settings.DNS)}
		go func() {
			defer close(ended)
			<-before // is still cleaning up
			c.run()
			stop()
		}()
	})
}

// Disconnect ends sharing first: Windows can only undo it while the VPN is there.
func (r *Real) Disconnect() {
	go r.leave()
}

func (r *Real) leave() error {
	r.change(func() { r.s.Leaving = r.s.Share.Stage != ShareOff })
	r.sharing <- struct{}{}
	defer func() { <-r.sharing }()
	if r.Sharer != nil && r.Sharer.On() {
		if err := r.stopSharing(); err != nil {
			r.change(func() { r.s.Leaving = false })
			return err // stay connected: the user can try it again
		}
	}
	r.change(func() {
		r.s.Leaving = false
		if r.s.Stage == Idle || r.stop == nil {
			return
		}
		r.stop()
		r.stop = nil
		r.idle(NoProblem, "")
		r.log("Disconnected", false)
	})
	return nil
}

// idle must run inside change.
func (r *Real) idle(problem Problem, details string) {
	r.s.Stage, r.s.Traffic, r.s.Offline, r.s.Problem, r.s.Details = Idle, Traffic{}, false, problem, details
}

// Close disconnects and waits until everything is as before. On an error, sharing is still on.
func (r *Real) Close() error {
	if err := r.leave(); err != nil {
		return err
	}
	r.close()
	r.mu.Lock()
	ended := r.ended
	r.mu.Unlock()
	<-ended
	return nil
}

func (r *Real) StartSharing(mode, cable string) {
	go func() {
		r.sharing <- struct{}{}
		defer func() { <-r.sharing }()
		start := false
		r.change(func() {
			sh := &r.s.Share
			known := slices.ContainsFunc(sh.Cables, func(c Cable) bool { return c.ID == cable })
			if r.s.Stage != Connected || !sh.Possible || sh.Stage != ShareOff || !(mode == "wifi" || mode == "cable" && known) {
				return
			}
			start = true
			sh.Stage, sh.Mode, sh.Cable, sh.Problem = ShareStarting, mode, cable, ""
			r.log("Starting to share with a console", false)
		})
		if !start {
			return
		}
		if mode == "wifi" {
			cable = ""
		}
		spot, err := r.Sharer.Start(cable)
		r.change(func() {
			sh := &r.s.Share
			if err != nil {
				sh.Problem = err.Error()
				r.log("Sharing did not start: "+sh.Problem, true)
				if sh.Stage = ShareOff; r.Sharer.On() { // something is left to undo
					sh.Stage = ShareOn
				}
				return
			}
			sh.Stage, sh.Name, sh.Password, sh.Devices = ShareOn, spot.Name, spot.Password, 0
			r.log("Sharing is on", false)
		})
	}()
}

func (r *Real) StopSharing() {
	go func() {
		r.sharing <- struct{}{}
		defer func() { <-r.sharing }()
		if r.Sharer != nil && r.Sharer.On() {
			r.stopSharing()
		}
	}()
}

// stopSharing needs the token.
func (r *Real) stopSharing() error {
	r.change(func() { r.s.Share.Stage, r.s.Share.Problem = ShareStopping, "" })
	err := r.Sharer.Stop()
	r.change(func() {
		sh := &r.s.Share
		if err != nil {
			sh.Stage, sh.Problem = ShareOn, err.Error()
			r.log("Sharing did not stop: "+sh.Problem, true)
			return
		}
		sh.Stage, sh.Name, sh.Password, sh.Devices = ShareOff, "", "", 0
		r.log("Sharing is off", false)
	})
	return err
}

func (r *Real) SetSettings(s Settings) {
	old := r.State().Settings
	var err error
	if s.Startup != old.Startup {
		if r.Startup == nil {
			err = errors.New("not possible here")
		} else {
			err = r.Startup(s.Startup)
		}
	}
	r.change(func() {
		if err != nil {
			s.Startup = old.Startup
			r.log("Starting by itself could not be changed: "+err.Error(), true)
		}
		if s.Auto && !old.Auto {
			r.tried = true // the user is here; from the next time on
		}
		r.settings(s)
		r.save()
	})
}

func (r *Real) CloseGuide() { r.change(func() { r.s.FirstTime = false; r.save() }) }
func (r *Real) Show(string) {} // there are no scenes in real life

// connection is one run from Connect to the end.
type connection struct {
	r              *Real
	ctx            context.Context
	name, password string
	address        string
	port           int
	dns            netip.Addr

	phone Phone
	vpn   VPN
	home  string // the Wi-Fi to go back to
}

// update changes the state, unless this connection is over.
func (c *connection) update(f func()) {
	c.r.change(func() {
		if c.ctx.Err() == nil {
			f()
		}
	})
}

func (c *connection) step(step int, done string) {
	c.update(func() {
		if c.r.s.Stage == Connecting {
			c.r.s.Step = step
		}
		if done != "" {
			c.r.log(done, false)
		}
	})
}

// failure is a Problem on its way up.
type failure struct {
	Problem
	details string
}

func (f failure) Error() string { return strings.TrimSpace(string(f.Problem) + " " + f.details) }

func (c *connection) run() {
	defer c.cleanUp()
	addr := netip.AddrPortFrom(netip.MustParseAddr(c.address), uint16(c.port))
	c.phone = c.r.Phone(addr)
	err := c.reach(true)
	if err == nil {
		c.step(StepVPN, "The phone is answering")
		err = c.open()
	}
	if err != nil {
		c.fail(err)
		return
	}
	c.step(StepInternet, "")
	delay, online := c.firstDelay()
	start := time.Now()
	c.update(func() {
		c.r.s.Stage, c.r.s.Step, c.r.s.Offline, c.r.s.FirstTime, c.r.s.Saved = Connected, stepsDone, !online, false, true
		if online {
			c.r.s.Traffic.add(delay)
			c.r.log("The internet works", false)
		} else {
			c.r.log("The phone has no internet itself", true)
		}
		c.r.save()
	})
	c.watch(start)
}

func (c *connection) fail(err error) {
	if c.ctx.Err() != nil {
		return
	}
	f := failure{NoVPN, err.Error()}
	errors.As(err, &f)
	saved := c.r.WiFi != nil && c.r.WiFi.Knows(c.name) || c.r.here(c.address)
	c.update(func() {
		c.r.log("Not connected: "+strings.TrimSpace(words[f.Problem]+" "+f.details), true)
		c.r.s.Saved = saved && f.Problem != WrongPassword
		c.r.s.Nearby = c.r.s.Nearby && f.Problem != NotFound && f.Problem != NoWiFi
		c.r.stop = nil
		c.r.idle(f.Problem, f.details)
	})
}

// words are for the log; the page has its own.
var words = map[Problem]string{
	NoWiFi: "this laptop's Wi-Fi is off.", NotFound: "the phone's Wi-Fi was not found.", WrongPassword: "the phone did not accept the password.",
	NoPhone: "the phone's app does not answer.", Elsewhere: "this laptop is on another Wi-Fi.", NoRights: "it needs administrator rights.", NoVPN: "the VPN did not start.",
}

func (c *connection) cleanUp() {
	if c.vpn != nil {
		c.vpn.Close()
	}
	if c.home != "" {
		if now := c.r.WiFi.Current(); now == "" || now == c.name { // not when the user chose a third one
			c.r.WiFi.Back(c.home)
		}
	}
}

// reach gets the phone to answer. force also leaves another Wi-Fi that the user is on.
func (c *connection) reach(force bool) error {
	current := ""
	if c.r.WiFi != nil {
		current = c.r.WiFi.Current()
	}
	here := c.r.here(c.address)
	// Joined in another way counts too, for example with a second adapter. But Windows can
	// keep the phone's address for some seconds after it left, so then the phone has to answer.
	if here && force && c.r.WiFi != nil && current != c.name {
		here = c.phone.Answers(c.ctx) == nil
	}
	if !here || c.r.WiFi != nil && current != c.name && c.name != "" && c.password != "" {
		if err := c.join(current, force); err != nil {
			return err
		}
	}
	c.password = "" // the system has it now
	c.step(StepPhone, "")
	var err error
	for try := range answerTries {
		if try > 0 && !sleep(c.ctx, second) {
			break
		}
		if err = c.phone.Answers(c.ctx); err == nil {
			return nil
		}
	}
	return failure{NoPhone, err.Error()}
}

func (c *connection) join(current string, force bool) error {
	if c.r.WiFi == nil {
		return failure{NoWiFi, ""}
	}
	if c.name == "" {
		return failure{NotFound, ""}
	}
	if current != "" && current != c.name {
		if !force {
			return failure{Elsewhere, ""}
		}
		if c.home == "" {
			c.home = current
		}
	}
	err := c.r.WiFi.Join(c.ctx, c.name, c.password)
	switch {
	case err == nil:
		c.step(StepPhone, "Joined "+c.name)
		return nil
	case errors.Is(err, wifi.ErrNoAdapter):
		return failure{NoWiFi, ""}
	case errors.Is(err, wifi.ErrPassword), errors.Is(err, wifi.ErrNoPassword):
		return failure{WrongPassword, ""}
	case errors.Is(err, wifi.ErrNotFound):
		return failure{NotFound, ""}
	}
	return failure{NotFound, err.Error()}
}

func (c *connection) open() error {
	vpn, err := c.r.Tunnel(c.phone, c.dns)
	if errors.Is(err, tunnel.ErrRefused) {
		return failure{NoRights, ""}
	}
	if err != nil {
		return failure{NoVPN, err.Error()}
	}
	c.vpn = vpn
	c.update(func() {
		c.r.log("VPN active", false)
		if text := vpn.Warnings(); text != "" {
			c.r.log(text, true)
		}
	})
	return nil
}

func (c *connection) firstDelay() (int, bool) {
	for range 3 {
		if d, err := c.phone.Delay(c.dns, 2*second); err == nil {
			return int(d.Milliseconds()), true
		}
		if !sleep(c.ctx, second/2) {
			break
		}
	}
	return 0, false
}

// watch keeps the figures and the connection going until the user ends it.
func (c *connection) watch(start time.Time) {
	lost, silent := 0, 0 // questions to the internet and to the phone without an answer
	last := 0
	for tick := 1; ; tick++ {
		if !sleep(c.ctx, second) {
			return
		}
		if c.vpn.Broken() {
			if !c.reopen() {
				return
			}
		}
		down, up := c.r.Speed()
		if s := c.r.State(); down+up > 2000 || lost > 0 || s.Offline || tick%quietEvery == 0 {
			d, err := c.phone.Delay(c.dns, delayLimit)
			if err == nil {
				lost, silent, last = 0, 0, int(d.Milliseconds())
			} else {
				lost++
				last = int(delayLimit.Milliseconds())
			}
		}
		if lost >= 2 {
			if c.phone.Answers(c.ctx) == nil {
				silent = 0
			} else if silent++; silent >= 2 {
				if !c.wait() {
					return
				}
				lost, silent = 0, 0
				continue
			}
		}
		c.update(func() {
			t := &c.r.s.Traffic
			t.add(last)
			t.Down, t.Up, t.Seconds = float64(down)*8/1e6, float64(up)*8/1e6, int(time.Since(start).Seconds())
			if offline := lost >= offlineFrom || c.r.s.Offline && lost > 0; offline != c.r.s.Offline {
				c.r.s.Offline = offline
				if offline {
					c.r.log("The phone has no internet itself", true)
				} else {
					c.r.log("The internet works again", false)
				}
			}
		})
	}
}

// wait is for a phone that went away. The VPN stays, so that nothing leaves unprotected.
func (c *connection) wait() bool {
	c.update(func() {
		c.r.s.Stage, c.r.s.Problem, c.r.s.Traffic.Down, c.r.s.Traffic.Up = NoAnswer, NoProblem, 0, 0
		c.r.log("The phone stopped answering. Trying again.", true)
	})
	for {
		byUser := false
		select {
		case <-c.ctx.Done():
			return false
		case <-time.After(retryEvery):
		case <-c.r.now:
			byUser = true
		}
		err := c.reach(byUser)
		if err == nil {
			// The connections from before are dead, but a game would not notice.
			c.phone.Reset()
			c.update(func() {
				select { // a click that came meanwhile is done too
				case <-c.r.now:
				default:
				}
				c.r.s.Stage, c.r.s.Step, c.r.s.Problem = Connected, stepsDone, NoProblem
				c.r.log("Connected again", false)
			})
			return c.ctx.Err() == nil
		}
		f := failure{}
		errors.As(err, &f)
		c.update(func() {
			if byUser {
				c.r.log("Still not connected: "+words[f.Problem], true)
			}
			if len(c.r.now) == 0 { // otherwise the user has just clicked
				c.r.s.Stage, c.r.s.Problem = NoAnswer, f.Problem
			}
		})
	}
}

// reopen makes the VPN again when something else removed its network adapter.
func (c *connection) reopen() bool {
	c.r.note("Something removed the VPN's network adapter. Making it again.", true)
	c.r.sharing <- struct{}{}
	if c.r.Sharer != nil && c.r.Sharer.On() {
		c.r.stopSharing()
	}
	<-c.r.sharing
	c.vpn.Close()
	c.vpn = nil
	if err := c.open(); err != nil {
		c.fail(err)
		return false
	}
	return true
}

// near is Parts.Near for this computer.
func near(phone netip.Addr) bool {
	adapters, err := net.Interfaces()
	if err != nil {
		return false
	}
	for _, a := range adapters {
		if a.Flags&net.FlagUp == 0 {
			continue
		}
		addrs, _ := a.Addrs()
		for _, own := range addrs {
			if p, err := netip.ParsePrefix(own.String()); err == nil && p.Contains(phone) && p.Addr() != phone && p.Bits() < 32 {
				return true
			}
		}
	}
	return false
}
