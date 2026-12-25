package tunnel

import (
	"sync"
	"time"
)

const (
	maxGuarded    = 1200 // bytes; bigger packets are downloads, which repair themselves
	maxInWindow   = 25   // the same goes for many packets at once
	maxAgain      = 60   // on a busy link, confirmations are only slow
	guardWindow   = 100 * time.Millisecond
	maxHellos     = 5
	helloPause    = 200 * time.Millisecond
	controlLength = 3
	// A control packet is the number and one of these, in the place of the fragment byte.
	confirm   = 0xFF
	hello     = 0xFE
	helloBack = 0xFD
)

// How long to wait before each new try. Later than this is no use to a game.
var resendAfter = [...]time.Duration{30 * time.Millisecond, 40 * time.Millisecond, 60 * time.Millisecond, 80 * time.Millisecond, 100 * time.Millisecond}

// guard sends small UDP packets again when they get lost on the Wi-Fi to the phone. It is the
// other side of PacketGuard.kt in the phone app, which explains it: a guarded packet carries
// a number in the two reserved bytes of its SOCKS5 header, and the other side confirms it.
// An older phone app only gets plain packets, because it never answers a hello.
type guard struct {
	raw     func([]byte) error // sends one packet; must not keep it
	onReady func()             // the phone app knows guarded packets

	mu          sync.Mutex
	on, closed  bool
	waiting     map[uint16]*waiting
	last        uint16
	window      time.Time
	sent, again int
	hellos      int
	lastHello   time.Time
	seen        [1024]uint16
}

type waiting struct {
	packet []byte
	tries  int
	next   *time.Timer
}

func newGuard(on bool, onReady func(), raw func([]byte) error) *guard {
	return &guard{raw: raw, onReady: onReady, on: on, waiting: map[uint16]*waiting{}}
}

// Send sends a packet that starts with a SOCKS5 UDP header.
func (g *guard) Send(packet []byte) error {
	g.greet()
	number, entry := g.take(packet)
	if number != 0 {
		packet = entry.packet
	}
	return g.raw(packet)
}

// greet asks whether the phone app knows guarded packets, a few times.
func (g *guard) greet() {
	g.mu.Lock()
	now := time.Now()
	ask := !g.on && !g.closed && g.hellos < maxHellos && (g.hellos == 0 || now.Sub(g.lastHello) >= helloPause)
	if ask {
		g.hellos++
		g.lastHello = now
	}
	g.mu.Unlock()
	if ask {
		g.control(0, hello)
	}
}

// take numbers the packet and plans the next tries; 0 means that it stays plain.
func (g *guard) take(packet []byte) (uint16, *waiting) {
	g.mu.Lock()
	defer g.mu.Unlock()
	g.renew()
	if !g.on || g.closed || len(packet) > maxGuarded || g.sent >= maxInWindow {
		return 0, nil
	}
	g.sent++
	if g.last++; g.last == 0 {
		g.last = 1
	}
	number := g.last
	entry := &waiting{packet: append([]byte(nil), packet...)}
	entry.packet[0], entry.packet[1] = byte(number>>8), byte(number)
	if old := g.waiting[number]; old != nil {
		old.next.Stop()
	}
	g.waiting[number] = entry
	entry.next = time.AfterFunc(resendAfter[0], func() { g.repeat(number, entry) })
	return number, entry
}

func (g *guard) renew() {
	if now := time.Now(); now.Sub(g.window) > guardWindow {
		g.window, g.sent, g.again = now, 0, 0
	}
}

func (g *guard) repeat(number uint16, entry *waiting) {
	g.mu.Lock()
	if g.closed || g.waiting[number] != entry {
		g.mu.Unlock()
		return
	}
	if entry.tries++; entry.tries < len(resendAfter) {
		entry.next = time.AfterFunc(resendAfter[entry.tries], func() { g.repeat(number, entry) })
	} else {
		delete(g.waiting, number)
	}
	g.renew()
	g.again++
	may := g.again <= maxAgain
	g.mu.Unlock()
	if may {
		g.raw(entry.packet)
	}
}

func (g *guard) control(number uint16, kind byte) {
	g.raw([]byte{byte(number >> 8), byte(number), kind})
}

// Receive takes a packet from the other side and tells whether to pass it on; its header is
// then plain again. Confirmations and packets that already arrived are not passed on.
func (g *guard) Receive(packet []byte) bool {
	if len(packet) < controlLength {
		return true
	}
	number := uint16(packet[0])<<8 | uint16(packet[1])
	if len(packet) == controlLength {
		switch packet[2] {
		case confirm:
			g.mu.Lock()
			if entry := g.waiting[number]; entry != nil {
				entry.next.Stop()
				delete(g.waiting, number)
			}
			g.mu.Unlock()
		case hello:
			g.know()
			g.control(0, helloBack)
		case helloBack:
			g.know()
		default:
			return true
		}
		return false
	}
	if number == 0 {
		return true
	}
	g.know() // only a side that knows guarded packets sends one
	g.control(number, confirm)
	g.mu.Lock()
	place := &g.seen[int(number)%len(g.seen)]
	again := *place == number
	*place = number
	g.mu.Unlock()
	packet[0], packet[1] = 0, 0
	return !again
}

func (g *guard) know() {
	g.mu.Lock()
	first := !g.on
	g.on = true
	g.mu.Unlock()
	if first && g.onReady != nil {
		g.onReady()
	}
}

func (g *guard) Close() {
	g.mu.Lock()
	defer g.mu.Unlock()
	g.closed = true
	for number, entry := range g.waiting {
		entry.next.Stop()
		delete(g.waiting, number)
	}
}
