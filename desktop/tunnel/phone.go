// Package tunnel sends this computer's traffic through the phone. A network adapter takes the
// traffic, a small network stack inside this program ends its connections, and each of them is
// opened again by the phone's SOCKS5 proxy.
package tunnel

import (
	"context"
	"encoding/binary"
	"errors"
	"fmt"
	"io"
	"net"
	"net/netip"
	"sync"
	"sync/atomic"
	"time"
	"unicode/utf8"

	M "github.com/xjasonlyu/tun2socks/v2/metadata"
)

const (
	dialTime = 5 * time.Second // the phone is one hop away
	// The phone gives itself 15 s to reach a server over mobile data, so wait a bit longer.
	replyTime = 20 * time.Second

	commandConnect = 1
	commandUDP     = 3
)

// ErrRefused means that the user did not give the program the rights it needs.
var ErrRefused = errors.New("administrator rights were not given")

// ErrNotSent is for traffic that has no place in the tunnel.
var ErrNotSent = errors.New("not for the internet")

// ReplyError is the phone's reason for not opening a connection.
type ReplyError byte

func (e ReplyError) Error() string {
	switch e {
	case 1:
		return "the phone's proxy reported a general failure"
	case 2:
		return "the phone's proxy refused the connection"
	case 3:
		return "the phone has no way to the internet"
	case 4:
		return "the phone cannot reach the server"
	case 5:
		return "the server refused the phone's connection"
	case 7:
		return "the phone's proxy does not know this request"
	case 8:
		return "the phone's proxy does not know this kind of address"
	}
	return fmt.Sprintf("the phone's proxy returned error %d", byte(e))
}

// Phone opens connections through the SOCKS5 proxy of the phone app.
type Phone struct {
	Name   string // of this computer, for the list in the phone app
	addr   netip.AddrPort
	guards atomic.Bool // the phone app knows guarded packets

	mu     sync.Mutex
	open   map[io.Closer]struct{}
	probe  net.PacketConn // for Delay
	probed uint16
}

func NewPhone(addr netip.AddrPort) *Phone {
	return &Phone{addr: addr, open: map[io.Closer]struct{}{}}
}

// Answers tells whether the phone's proxy accepts connections.
func (p *Phone) Answers(ctx context.Context) error {
	c, err := p.dial(ctx)
	if err == nil {
		c.Close()
	}
	return err
}

func (p *Phone) dial(ctx context.Context) (*net.TCPConn, error) {
	d := net.Dialer{Timeout: dialTime, KeepAliveConfig: net.KeepAliveConfig{Enable: true, Idle: 15 * time.Second, Interval: 5 * time.Second, Count: 4}}
	c, err := d.DialContext(ctx, "tcp", p.addr.String())
	if err != nil {
		return nil, err
	}
	return c.(*net.TCPConn), nil
}

// request asks the proxy for something and returns the port in its answer.
func request(c net.Conn, command byte, to netip.AddrPort) (uint16, error) {
	c.SetDeadline(time.Now().Add(replyTime))
	defer c.SetDeadline(time.Time{})
	if _, err := c.Write([]byte{5, 1, 0}); err != nil {
		return 0, err
	}
	var answer [4]byte
	if _, err := io.ReadFull(c, answer[:2]); err != nil {
		return 0, err
	}
	if answer[0] != 5 || answer[1] != 0 {
		return 0, errors.New("this is not the phone's proxy")
	}
	if _, err := c.Write(appendAddr([]byte{5, command, 0}, to)); err != nil {
		return 0, err
	}
	if _, err := io.ReadFull(c, answer[:]); err != nil {
		return 0, err
	}
	if answer[1] != 0 {
		return 0, ReplyError(answer[1])
	}
	length := map[byte]int{1: 4, 4: 16}[answer[3]]
	if length == 0 {
		return 0, errors.New("the phone's proxy sent an unknown address")
	}
	rest := make([]byte, length+2)
	if _, err := io.ReadFull(c, rest); err != nil {
		return 0, err
	}
	return binary.BigEndian.Uint16(rest[length:]), nil
}

// methodName is a private way to sign in, only for this app: the phone's app then reads a name.
const methodName = 0x80

// introduce tells the phone what this computer is called. An older phone app picks the usual
// way to sign in, and then the name is not sent.
func (p *Phone) introduce() error {
	name := p.Name
	for len(name) > 60 {
		_, size := utf8.DecodeLastRuneInString(name)
		name = name[:len(name)-size]
	}
	if name == "" {
		return nil
	}
	c, err := p.dial(context.Background())
	if err != nil {
		return err
	}
	defer c.Close()
	c.SetDeadline(time.Now().Add(dialTime))
	if _, err := c.Write([]byte{5, 2, 0, methodName}); err != nil {
		return err
	}
	var answer [2]byte
	if _, err := io.ReadFull(c, answer[:]); err != nil || answer[1] != methodName {
		return err
	}
	if _, err := c.Write(append([]byte{byte(len(name))}, name...)); err != nil {
		return err
	}
	_, err = io.ReadFull(c, answer[:1])
	return err
}

func appendAddr(b []byte, to netip.AddrPort) []byte {
	kind := byte(4)
	if to.Addr().Is4() {
		kind = 1
	}
	b = append(append(b, kind), to.Addr().AsSlice()...)
	return binary.BigEndian.AppendUint16(b, to.Port())
}

// leaves tells whether traffic to this address belongs on the internet. The phone itself is
// only seen here when its Wi-Fi is gone; passing that on would go round in circles.
func (p *Phone) leaves(to netip.AddrPort) bool {
	a := to.Addr()
	return a.IsValid() && a != p.addr.Addr() && !a.IsMulticast() && !a.IsUnspecified() && !a.IsLoopback() &&
		!a.IsLinkLocalUnicast() && a != netip.AddrFrom4([4]byte{255, 255, 255, 255})
}

func target(m *M.Metadata) netip.AddrPort {
	return netip.AddrPortFrom(m.DstIP.Unmap(), m.DstPort)
}

// DialContext opens a TCP connection to the destination in m.
func (p *Phone) DialContext(ctx context.Context, m *M.Metadata) (net.Conn, error) {
	to := target(m)
	if !p.leaves(to) {
		return nil, ErrNotSent
	}
	c, err := p.dial(ctx)
	if err != nil {
		return nil, err
	}
	conn := &tcpConn{c, p}
	p.keep(conn)
	if _, err := request(c, commandConnect, to); err != nil {
		conn.Close()
		return nil, err
	}
	return conn, nil
}

// DialUDP opens a way for packets to the destination in m.
func (p *Phone) DialUDP(m *M.Metadata) (net.PacketConn, error) {
	if !p.leaves(target(m)) {
		return nil, ErrNotSent
	}
	return p.associate()
}

func (p *Phone) associate() (net.PacketConn, error) {
	control, err := p.dial(context.Background())
	if err != nil {
		return nil, err
	}
	port, err := request(control, commandUDP, netip.AddrPortFrom(netip.IPv4Unspecified(), 0))
	if err != nil {
		control.Close()
		return nil, err
	}
	c, err := net.DialUDP("udp", nil, net.UDPAddrFromAddrPort(netip.AddrPortFrom(p.addr.Addr(), port)))
	if err != nil {
		control.Close()
		return nil, err
	}
	conn := &udpConn{UDPConn: c, phone: p, control: control}
	conn.guard = newGuard(p.guards.Load(), func() { p.guards.Store(true) }, func(b []byte) error { _, err := c.Write(b); return err })
	p.keep(conn)
	go func() { // it ends together with the control connection
		io.Copy(io.Discard, control)
		conn.Close()
	}()
	return conn, nil
}

func (p *Phone) keep(c io.Closer) {
	p.mu.Lock()
	p.open[c] = struct{}{}
	p.mu.Unlock()
}

func (p *Phone) drop(c io.Closer) {
	p.mu.Lock()
	delete(p.open, c)
	p.mu.Unlock()
}

// Reset ends every connection. After the phone was away they are dead, but a game that keeps
// sending would not notice. Its next packet shows that, and the one after it gets a new way.
func (p *Phone) Reset() {
	p.mu.Lock()
	all := make([]io.Closer, 0, len(p.open))
	for c := range p.open {
		all = append(all, c)
	}
	p.mu.Unlock()
	for _, c := range all {
		c.Close()
	}
}

type tcpConn struct {
	*net.TCPConn
	phone *Phone
}

func (c *tcpConn) Close() error {
	c.phone.drop(c)
	return c.TCPConn.Close()
}

// udpConn puts the SOCKS5 header in front of every packet and takes it off again.
type udpConn struct {
	*net.UDPConn
	phone   *Phone
	control net.Conn
	guard   *guard
	reading sync.Mutex
	buffer  [65535]byte
}

func (c *udpConn) WriteTo(b []byte, to net.Addr) (int, error) {
	addr, err := netip.ParseAddrPort(to.String())
	if err != nil {
		return 0, err
	}
	packet := appendAddr(make([]byte, 3, 3+1+16+2+len(b)), netip.AddrPortFrom(addr.Addr().Unmap(), addr.Port()))
	return len(b), c.guard.Send(append(packet, b...))
}

func (c *udpConn) ReadFrom(b []byte) (int, net.Addr, error) {
	c.reading.Lock()
	defer c.reading.Unlock()
	for {
		n, err := c.UDPConn.Read(c.buffer[:])
		if err != nil {
			return 0, nil, err
		}
		packet := c.buffer[:n]
		if !c.guard.Receive(packet) {
			continue
		}
		if from, data, ok := cutHeader(packet); ok {
			return copy(b, data), net.UDPAddrFromAddrPort(from), nil
		}
	}
}

func cutHeader(packet []byte) (from netip.AddrPort, data []byte, ok bool) {
	if len(packet) < 4 || packet[2] != 0 {
		return from, nil, false
	}
	length := map[byte]int{1: 4, 4: 16}[packet[3]]
	if length == 0 || len(packet) < 4+length+2 {
		return from, nil, false
	}
	addr, _ := netip.AddrFromSlice(packet[4 : 4+length])
	rest := packet[4+length:]
	return netip.AddrPortFrom(addr.Unmap(), binary.BigEndian.Uint16(rest)), rest[2:], true
}

func (c *udpConn) Close() error {
	c.phone.drop(c)
	c.guard.Close()
	c.control.Close()
	return c.UDPConn.Close()
}

// Delay measures the way to the internet and back: a small question to the DNS server.
func (p *Phone) Delay(dns netip.Addr, limit time.Duration) (time.Duration, error) {
	p.mu.Lock()
	conn := p.probe
	p.probed++
	number := p.probed
	p.mu.Unlock()
	start := time.Now()
	if conn == nil {
		var err error
		if conn, err = p.associate(); err != nil {
			return 0, err
		}
		p.setProbe(conn)
		go p.introduce() // here, because the phone forgets it when it stops sharing
		start = time.Now()
	}
	err := ask(conn, number, dns, start.Add(limit))
	if err != nil {
		conn.Close() // a new one next time
		p.setProbe(nil)
	}
	return time.Since(start), err
}

func (p *Phone) setProbe(c net.PacketConn) {
	p.mu.Lock()
	p.probe = c
	p.mu.Unlock()
}

func ask(conn net.PacketConn, number uint16, dns netip.Addr, until time.Time) error {
	// Which address has "."? It has none, so the answer is short, and it says nothing about the user.
	question := binary.BigEndian.AppendUint16(nil, number)
	question = append(question, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 1)
	conn.SetReadDeadline(until)
	if _, err := conn.WriteTo(question, net.UDPAddrFromAddrPort(netip.AddrPortFrom(dns, 53))); err != nil {
		return err
	}
	answer := make([]byte, 1500)
	for {
		n, _, err := conn.ReadFrom(answer)
		if err != nil {
			return err
		}
		if n >= 12 && binary.BigEndian.Uint16(answer) == number && answer[2]&0x80 != 0 {
			return nil
		}
	}
}
