package tunnel

import (
	"net"
	"testing"
	"time"

	"golang.org/x/sys/windows"
	"golang.zx2c4.com/wireguard/windows/tunnel/winipcfg"
)

// Asks real questions, because Windows may report a packet as sent although a rule dropped it.
// Needs administrator rights and the internet, which the computers of GitHub have.
func TestDNSOnlyThroughOneAdapter(t *testing.T) {
	if !windows.GetCurrentProcessToken().IsElevated() {
		t.Skip("needs administrator rights")
	}
	routes, err := winipcfg.GetIPForwardTable2(windows.AF_INET)
	if err != nil {
		t.Fatal(err)
	}
	var online uint64 // the adapter that leads to the internet
	best := ^uint32(0)
	for _, r := range routes {
		if row, err := r.InterfaceLUID.IPInterface(windows.AF_INET); err == nil && r.DestinationPrefix.PrefixLength == 0 && row.Connected && r.Metric+row.Metric < best {
			online, best = uint64(r.InterfaceLUID), r.Metric+row.Metric
		}
	}
	answers := func(to string) bool {
		c, err := net.Dial("udp4", to)
		if err != nil {
			return false
		}
		defer c.Close()
		for range 3 { // a packet can get lost
			c.Write([]byte{0, 1, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 1})
			c.SetReadDeadline(time.Now().Add(time.Second))
			if n, err := c.Read(make([]byte, 512)); err == nil && n > 0 {
				return true
			}
		}
		return false
	}
	connects := func(to string) bool {
		c, err := net.DialTimeout("tcp4", to, 3*time.Second)
		if err == nil {
			c.Close()
		}
		return err == nil
	}
	const server = "8.8.8.8:53"
	if !answers(server) || !connects(server) {
		t.Skip("no DNS server answers here")
	}
	check := func(what string, got, want bool) {
		t.Helper()
		if got != want {
			t.Errorf("%s: %v instead of %v", what, got, want)
		}
	}

	right, err := onlyDNSThrough(online)
	if err != nil {
		t.Fatal(err)
	}
	check("UDP through the VPN's adapter", answers(server), true)
	check("TCP through the VPN's adapter", connects(server), true)
	right.Close()

	other, err := onlyDNSThrough(online + 1)
	if err != nil {
		t.Fatal(err)
	}
	check("UDP elsewhere", answers(server), false)
	check("TCP elsewhere", connects(server), false)
	check("something else than DNS", connects("8.8.8.8:443"), true)
	if l, err := net.ListenPacket("udp4", "127.0.0.1:53"); err == nil {
		go func() {
			b := make([]byte, 512)
			if n, from, err := l.ReadFrom(b); err == nil {
				l.WriteTo(b[:n], from)
			}
		}()
		check("inside this computer", answers("127.0.0.1:53"), true)
		l.Close()
	}
	other.Close()
	check("UDP afterwards", answers(server), true)
	t.Log("asked", server, "with and without the rule")
}
