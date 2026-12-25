package tunnel

import (
	"net"
	"net/netip"
	"os"
	"os/exec"
	"strings"
	"testing"
	"time"
)

// dev/live-linux.sh runs this in two separate networks: one is the phone, the other a laptop
// whose real traffic goes through the real device.
func TestLive(t *testing.T) {
	const phone = "192.168.49.1:8080"
	switch os.Getenv("HBV_LIVE") {
	case "phone":
		newFakePhoneAt(t, true, phone)
		time.Sleep(60 * time.Second)
	case "root": // with the helper
		p := NewPhone(netip.MustParseAddrPort(phone))
		tunnel, err := Open(p, netip.MustParseAddr("8.8.8.8"))
		if err != nil {
			t.Fatal(err)
		}
		t.Log("warning:", tunnel.Warning)
		useIt(t, p)
		if _, err := net.DialTimeout("tcp", "[2606:4700::1111]:443", 2*time.Second); err == nil || !strings.Contains(err.Error(), "no route") {
			t.Errorf("IPv6: %v", err)
		}
		tunnel.Close()
		if left, _ := exec.Command("sh", "-c", "ip link show hbvpn0; ip -6 route show type unreachable").Output(); len(left) > 0 {
			t.Errorf("left behind: %s", left)
		}
	case "user": // the device is there; it has to work without root
		if os.Getuid() == 0 {
			t.Fatal("this is root")
		}
		p := NewPhone(netip.MustParseAddrPort(phone))
		e, err := openDevice(p)
		if err != nil {
			t.Fatal(err)
		}
		useIt(t, p)
		e.Close()
	case "crash":
		if _, err := Open(NewPhone(netip.MustParseAddrPort(phone)), netip.MustParseAddr("8.8.8.8")); err != nil {
			t.Fatal(err)
		}
		self, _ := os.FindProcess(os.Getpid())
		self.Kill()
		time.Sleep(time.Second)
	default:
		t.Skip("only with dev/live-linux.sh")
	}
}

func useIt(t *testing.T, p *Phone) {
	for _, network := range []string{"tcp", "udp"} {
		c, err := net.DialTimeout(network, "93.184.216.34:443", 3*time.Second)
		if err != nil {
			t.Fatal(err)
		}
		exchange(t, c, "hello over "+network)
		c.Close()
	}
	if d, err := p.Delay(netip.MustParseAddr("8.8.8.8"), time.Second); err != nil {
		t.Error(err)
	} else {
		t.Log("delay", d)
	}
}
