package tunnel

import (
	"errors"
	"net"
	"testing"

	"golang.org/x/sys/windows"
	"golang.zx2c4.com/wireguard/windows/tunnel/winipcfg"
)

// Needs administrator rights, which the computers of GitHub have. Nothing has to answer: Windows
// refuses to send what a rule forbids.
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
	if online == 0 {
		t.Skip("this computer is offline")
	}
	send := func(network, to string) error {
		c, err := net.Dial(network, to)
		if err != nil {
			return err
		}
		defer c.Close()
		_, err = c.Write([]byte{0, 1, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 1})
		return err
	}
	check := func(when, network, to string, allowed bool) {
		t.Helper()
		if err := send(network, to); allowed && err != nil || !allowed && !errors.Is(err, windows.WSAEACCES) {
			t.Errorf("%s: %s to %s: %v", when, network, to, err)
		}
	}
	const server = "8.8.8.8:53"
	check("before", "udp4", server, true)

	right, err := onlyDNSThrough(online)
	if err != nil {
		t.Fatal(err)
	}
	check("the right adapter", "udp4", server, true)
	right.Close()

	other, err := onlyDNSThrough(online + 1)
	if err != nil {
		t.Fatal(err)
	}
	check("another adapter", "udp4", server, false)
	check("another adapter", "tcp4", server, false)
	check("inside this computer", "udp4", "127.0.0.1:53", true)
	check("not DNS", "udp4", "8.8.8.8:54", true)
	other.Close()
	check("after", "udp4", server, true)
}
