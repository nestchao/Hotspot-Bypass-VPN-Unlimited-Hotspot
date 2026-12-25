package tunnel

import (
	"bytes"
	"context"
	"crypto/rand"
	"errors"
	"io"
	"net"
	"net/netip"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"gvisor.dev/gvisor/pkg/tcpip"
	"gvisor.dev/gvisor/pkg/tcpip/adapters/gonet"
	"gvisor.dev/gvisor/pkg/tcpip/header"
	"gvisor.dev/gvisor/pkg/tcpip/link/pipe"
	"gvisor.dev/gvisor/pkg/tcpip/network/ipv4"
	"gvisor.dev/gvisor/pkg/tcpip/stack"
	"gvisor.dev/gvisor/pkg/tcpip/transport/tcp"
	"gvisor.dev/gvisor/pkg/tcpip/transport/udp"
)

// fakePhone is a SOCKS5 proxy like the one in the phone app. Every server it reaches sends
// back what it gets.
type fakePhone struct {
	net.Listener
	guards bool // like the phone app with PacketGuard
	lose   atomic.Bool
	asked  sync.Map // addresses
	udp    atomic.Int32
	conns  sync.Map
}

func newFakePhone(t testing.TB, guards bool) *fakePhone {
	return newFakePhoneAt(t, guards, "127.0.0.1:0")
}

func newFakePhoneAt(t testing.TB, guards bool, addr string) *fakePhone {
	l, err := net.Listen("tcp", addr)
	if err != nil {
		t.Fatal(err)
	}
	f := &fakePhone{Listener: l, guards: guards}
	go func() {
		for {
			c, err := l.Accept()
			if err != nil {
				return
			}
			f.conns.Store(c, true)
			go f.serve(c)
		}
	}()
	t.Cleanup(func() { l.Close(); f.hangUp() })
	return f
}

func (f *fakePhone) hangUp() {
	f.conns.Range(func(c, _ any) bool { c.(net.Conn).Close(); return true })
}

func (f *fakePhone) addr() netip.AddrPort { return netip.MustParseAddrPort(f.Listener.Addr().String()) }

func (f *fakePhone) serve(c net.Conn) {
	defer c.Close()
	head := make([]byte, 3)
	if _, err := io.ReadFull(c, head); err != nil {
		return
	}
	c.Write([]byte{5, 0})
	r := make([]byte, 10)
	if _, err := io.ReadFull(c, r); err != nil {
		return
	}
	to, _, _ := cutHeader(append([]byte{0, 0, 0}, r[3:]...))
	switch {
	case r[1] == commandConnect && to.Port() == 81:
		c.Write([]byte{5, 5, 0, 1, 0, 0, 0, 0, 0, 0})
	case r[1] == commandConnect:
		f.asked.Store(to, true)
		c.Write([]byte{5, 0, 0, 1, 0, 0, 0, 0, 0, 0})
		io.Copy(c, c)
	case r[1] == commandUDP:
		f.udp.Add(1)
		u, err := net.ListenUDP("udp", &net.UDPAddr{IP: c.LocalAddr().(*net.TCPAddr).IP})
		if err != nil {
			return
		}
		defer u.Close()
		c.Write(appendAddr([]byte{5, 0, 0}, u.LocalAddr().(*net.UDPAddr).AddrPort()))
		go f.echo(u)
		io.Copy(io.Discard, c)
	}
}

func (f *fakePhone) echo(u *net.UDPConn) {
	var client atomic.Pointer[net.UDPAddr]
	g := newGuard(false, nil, func(b []byte) error {
		if f.lose.Load() {
			return nil
		}
		_, err := u.WriteToUDP(b, client.Load())
		return err
	})
	g.hellos = maxHellos // a phone only answers
	defer g.Close()
	b := make([]byte, 65535)
	for {
		n, from, err := u.ReadFromUDP(b)
		if err != nil {
			return
		}
		if f.lose.Load() {
			continue
		}
		client.Store(from)
		if !f.guards {
			if n > 3 && b[0] == 0 && b[1] == 0 { // an older app drops everything else
				u.WriteToUDP(b[:n], from)
			}
			continue
		}
		if g.Receive(b[:n]) {
			if to, data, ok := cutHeader(b[:n]); ok {
				f.asked.Store(to, true)
				if to.Port() == 53 {
					data[2] |= 0x80
				}
				g.Send(b[:n])
			}
		}
	}
}

// laptop is the network stack of a computer whose adapter is the tunnel's.
type laptop struct{ *stack.Stack }

type fakeAdapter struct{ *pipe.Endpoint }

func (fakeAdapter) Name() string { return "fake" }
func (fakeAdapter) Type() string { return "fake" }

func newLaptop(t testing.TB, f *fakePhone) (*laptop, *engine) {
	near, far := pipe.New("", "", MTU)
	s := stack.New(stack.Options{
		NetworkProtocols:   []stack.NetworkProtocolFactory{ipv4.NewProtocol},
		TransportProtocols: []stack.TransportProtocolFactory{tcp.NewProtocol, udp.NewProtocol},
	})
	if err := s.CreateNIC(1, near); err != nil {
		t.Fatal(err)
	}
	own := tcpip.AddrFrom4([4]byte{10, 0, 0, 2})
	if err := s.AddProtocolAddress(1, tcpip.ProtocolAddress{Protocol: ipv4.ProtocolNumber, AddressWithPrefix: own.WithPrefix()}, stack.AddressProperties{}); err != nil {
		t.Fatal(err)
	}
	s.SetRouteTable([]tcpip.Route{{Destination: header.IPv4EmptySubnet, NIC: 1}})
	e, err := start(fakeAdapter{far}, NewPhone(f.addr()))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { s.Close(); e.Close() })
	return &laptop{s}, e
}

func full(addr string) tcpip.FullAddress {
	a := netip.MustParseAddrPort(addr)
	return tcpip.FullAddress{Addr: tcpip.AddrFrom4(a.Addr().As4()), Port: a.Port()}
}

func (l *laptop) tcp(addr string) (net.Conn, error) {
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	return gonet.DialContextTCP(ctx, l.Stack, full(addr), ipv4.ProtocolNumber)
}

func (l *laptop) udp(t *testing.T, addr string) net.Conn {
	to := full(addr)
	c, err := gonet.DialUDP(l.Stack, nil, &to, ipv4.ProtocolNumber)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { c.Close() })
	return c
}

func exchange(t *testing.T, c net.Conn, text string) {
	t.Helper()
	c.SetDeadline(time.Now().Add(3 * time.Second))
	if _, err := c.Write([]byte(text)); err != nil {
		t.Fatal(err)
	}
	b := make([]byte, 2000)
	n, err := c.Read(b)
	if err != nil || string(b[:n]) != text {
		t.Fatalf("got %.40q, %v", b[:n], err)
	}
}

func TestTCPThroughThePhone(t *testing.T) {
	f := newFakePhone(t, true)
	l, _ := newLaptop(t, f)
	c, err := l.tcp("93.184.216.34:443")
	if err != nil {
		t.Fatal(err)
	}
	data := make([]byte, 8<<20)
	rand.Read(data)
	go func() {
		c.Write(data)
		c.(*gonet.TCPConn).CloseWrite() // the end must arrive too
	}()
	c.SetReadDeadline(time.Now().Add(20 * time.Second))
	got, err := io.ReadAll(c)
	if err != nil || !bytes.Equal(got, data) {
		t.Fatalf("%d of %d bytes came back, %v", len(got), len(data), err)
	}
	if _, ok := f.asked.Load(netip.MustParseAddrPort("93.184.216.34:443")); !ok {
		t.Fatal("the phone was asked for something else")
	}
}

func TestRefusedByThePhone(t *testing.T) {
	f := newFakePhone(t, true)
	l, e := newLaptop(t, f)
	c, err := l.tcp("93.184.216.34:81")
	if err == nil { // it ends at once instead of hanging
		c.SetReadDeadline(time.Now().Add(3 * time.Second))
		if _, err = c.Read(make([]byte, 1)); err == nil || errors.Is(err, context.DeadlineExceeded) {
			t.Fatalf("got %v", err)
		}
	}
	conn, err := e.phone.dial(t.Context())
	if err != nil {
		t.Fatal(err)
	}
	defer conn.Close()
	if _, err := request(conn, commandConnect, netip.MustParseAddrPort("1.2.3.4:81")); err != ReplyError(5) {
		t.Fatalf("got %v", err)
	}
}

func TestUDPThroughThePhone(t *testing.T) {
	for _, guards := range []bool{true, false} {
		f := newFakePhone(t, guards)
		l, e := newLaptop(t, f)
		c := l.udp(t, "203.0.113.9:7000")
		for _, text := range []string{"one", "two", string(bytes.Repeat([]byte("x"), 1300)), "three"} {
			exchange(t, c, text)
		}
		if e.phone.guards.Load() != guards {
			t.Fatalf("the phone guards packets: %v, but the laptop thinks %v", guards, !guards)
		}
		if n := f.udp.Load(); n != 1 {
			t.Fatalf("%d ways for one destination", n)
		}
	}
}

func TestLostPacketsArriveLater(t *testing.T) {
	f := newFakePhone(t, true)
	l, _ := newLaptop(t, f)
	c := l.udp(t, "203.0.113.9:7000")
	exchange(t, c, "one")
	f.lose.Store(true)
	time.AfterFunc(100*time.Millisecond, func() { f.lose.Store(false) })
	exchange(t, c, "two")
}

func TestAfterThePhoneWasAway(t *testing.T) {
	f := newFakePhone(t, true)
	l, e := newLaptop(t, f)
	c := l.udp(t, "203.0.113.9:7000")
	exchange(t, c, "one")
	e.phone.Reset()
	time.Sleep(100 * time.Millisecond)
	c.Write([]byte("lost"))
	time.Sleep(100 * time.Millisecond)
	exchange(t, c, "two") // the same game connection goes on
	if n := f.udp.Load(); n != 2 {
		t.Fatalf("%d ways, want a second one", n)
	}
	f.hangUp() // the same when the phone app starts again
	time.Sleep(100 * time.Millisecond)
	c.Write([]byte("lost"))
	time.Sleep(100 * time.Millisecond)
	exchange(t, c, "three")
}

func TestWhatStaysOut(t *testing.T) {
	p := NewPhone(netip.MustParseAddrPort("192.168.49.1:8080"))
	for addr, want := range map[string]bool{
		"1.1.1.1": true, "192.168.1.5": true, "2606:4700::1111": true,
		"192.168.49.1": false, "239.255.255.250": false, "255.255.255.255": false, "127.0.0.1": false, "169.254.3.4": false, "ff02::fb": false, "fe80::1": false, "0.0.0.0": false,
	} {
		if got := p.leaves(netip.AddrPortFrom(netip.MustParseAddr(addr), 80)); got != want {
			t.Errorf("%s: %v", addr, got)
		}
	}
}

func TestDelay(t *testing.T) {
	f := newFakePhone(t, true)
	p := NewPhone(f.addr())
	dns := netip.MustParseAddr("8.8.8.8")
	for range 3 {
		if d, err := p.Delay(dns, time.Second); err != nil || d > 500*time.Millisecond {
			t.Fatal(d, err)
		}
	}
	if n := f.udp.Load(); n != 1 {
		t.Fatalf("%d ways for one question after another", n)
	}
	f.lose.Store(true)
	if _, err := p.Delay(dns, 200*time.Millisecond); err == nil {
		t.Fatal("no answer, and no error")
	}
	f.lose.Store(false)
	if _, err := p.Delay(dns, time.Second); err != nil {
		t.Fatal(err)
	}
	f.Close()
	f.hangUp()
	if p.Answers(t.Context()) == nil {
		t.Fatal("a phone that is gone answers")
	}
}

func TestCloseLeavesNothingOpen(t *testing.T) {
	f := newFakePhone(t, true)
	l, e := newLaptop(t, f)
	exchange(t, l.udp(t, "203.0.113.9:7000"), "one")
	c, err := l.tcp("93.184.216.34:443")
	if err != nil {
		t.Fatal(err)
	}
	exchange(t, c, "hello")
	done := make(chan bool)
	go func() { e.Close(); close(done) }()
	select {
	case <-done:
	case <-time.After(3 * time.Second):
		t.Fatal("closing hangs")
	}
	e.phone.mu.Lock()
	defer e.phone.mu.Unlock()
	if n := len(e.phone.open); n != 0 {
		t.Fatalf("%d connections are still open", n)
	}
}
