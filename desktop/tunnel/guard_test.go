package tunnel

import (
	"bytes"
	"testing"
	"testing/synctest"
	"time"
)

// pair is a laptop and a phone with a Wi-Fi between them that can lose packets.
type pair struct {
	client, host               *guard
	hostListens, clientListens bool
	onTheAir                   int
	arrived                    [][]byte
}

func newPair(t *testing.T) *pair {
	p := &pair{hostListens: true, clientListens: true}
	p.host = newGuard(false, nil, func(b []byte) error {
		if p.clientListens {
			p.client.Receive(bytes.Clone(b))
		}
		return nil
	})
	p.client = newGuard(false, nil, func(b []byte) error {
		p.onTheAir++
		if b = bytes.Clone(b); p.hostListens && p.host.Receive(b) {
			p.arrived = append(p.arrived, b)
		}
		return nil
	})
	t.Cleanup(func() { p.client.Close(); p.host.Close() })
	p.client.greet()
	return p
}

func packet(id, size int) []byte {
	b := make([]byte, size)
	b[3], b[10] = 1, byte(id)
	return b
}

// The same cases as in PacketGuardTest.kt, because both sides have to agree.
func TestGuard(t *testing.T) {
	run := func(name string, f func(t *testing.T, p *pair)) {
		t.Run(name, func(t *testing.T) { synctest.Test(t, func(t *testing.T) { f(t, newPair(t)) }) })
	}
	wait := func(ms int) { time.Sleep(time.Duration(ms) * time.Millisecond); synctest.Wait() }

	run("a packet lost while the host is away arrives when it is back", func(t *testing.T, p *pair) {
		p.hostListens = false
		p.client.Send(packet(1, 40))
		wait(100)
		if len(p.arrived) != 0 {
			t.Fatal("it arrived too early")
		}
		p.hostListens = true
		wait(200)
		if len(p.arrived) != 1 || !bytes.Equal(p.arrived[0], packet(1, 40)) {
			t.Fatalf("got %v", p.arrived)
		}
	})
	run("a lost confirmation does not deliver the packet twice", func(t *testing.T, p *pair) {
		p.clientListens = false
		p.client.Send(packet(1, 40))
		wait(150)
		p.clientListens = true
		wait(250)
		if p.onTheAir <= 2 || len(p.arrived) != 1 {
			t.Fatalf("sent %d, arrived %d", p.onTheAir, len(p.arrived))
		}
	})
	run("a confirmed packet is sent once", func(t *testing.T, p *pair) {
		for i := range 20 {
			p.client.Send(packet(i, 40))
		}
		wait(150)
		if p.onTheAir != 1+20 || len(p.arrived) != 20 {
			t.Fatalf("sent %d, arrived %d", p.onTheAir, len(p.arrived))
		}
	})
	run("it gives up on a host that is gone", func(t *testing.T, p *pair) {
		p.hostListens = false
		p.client.Send(packet(1, 40))
		wait(700)
		if p.onTheAir != 1+1+5 {
			t.Fatalf("sent %d", p.onTheAir)
		}
	})
	run("big packets and downloads stay plain", func(t *testing.T, p *pair) {
		p.hostListens = false
		p.client.Send(packet(1, 1300))
		for range 300 {
			p.client.Send(packet(2, 40))
		}
		wait(450)
		if again := p.onTheAir - 1 - 1 - 300; again < 60 || again > 4*60 {
			t.Fatalf("%d sent again", again)
		}
	})
	run("numbers start over", func(t *testing.T, p *pair) {
		for i := range 66_000 {
			if i%20 == 0 {
				wait(101)
			}
			p.client.Send(packet(1, 40))
		}
		if len(p.arrived) != 66_000 {
			t.Fatalf("%d arrived", len(p.arrived))
		}
	})
}

func TestGuardWithAnOlderPhoneApp(t *testing.T) {
	var plain, asked int
	g := newGuard(false, nil, func(b []byte) error {
		if len(b) == controlLength {
			asked++
		} else if b[0] == 0 && b[1] == 0 {
			plain++
		}
		return nil
	})
	defer g.Close()
	for i := range 30 {
		g.Send(packet(i, 40))
	}
	if plain != 30 || asked != 1 {
		t.Fatalf("%d plain packets, asked %d times", plain, asked)
	}
}
