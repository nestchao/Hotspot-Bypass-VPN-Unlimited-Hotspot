package tunnel

import (
	"errors"
	"fmt"
	"io"
	"net/netip"
	"runtime"
	"strings"
	"time"

	"github.com/xjasonlyu/tun2socks/v2/core/device"
	"github.com/xjasonlyu/tun2socks/v2/core/device/iobased"
	"golang.org/x/sys/windows"
	"golang.zx2c4.com/wireguard/tun"
	"golang.zx2c4.com/wireguard/windows/tunnel/winipcfg"
)

var (
	// The same ID every time, so Windows sees one network and not a new one per start.
	guid     = windows.GUID{Data1: 0x6877766e, Data2: 0x6200, Data3: 0x4b1d, Data4: [8]byte{0x9a, 0x51, 0x10, 0, 0, 1, 0, 2}}
	address  = netip.MustParsePrefix("10.0.0.2/24")
	flushDNS = windows.NewLazySystemDLL("dnsapi.dll").NewProc("DnsFlushResolverCache")
	// The halves win against every other default route; Windows needs the whole to see that
	// this network has internet, which the hotspot for consoles depends on.
	everything = map[winipcfg.AddressFamily][]string{
		windows.AF_INET:  {"0.0.0.0/0", "0.0.0.0/1", "128.0.0.0/1"},
		windows.AF_INET6: {"::/0", "::/1", "8000::/1"},
	}
)

// Tunnel is the VPN: a network adapter whose traffic goes to the phone. When the program ends
// for any reason, Windows removes the adapter with its routes and DNS server, and the
// computer is back to normal.
type Tunnel struct {
	*engine
	// Warning is a part that did not work, but without which the VPN is still useful.
	Warning string
	luid    winipcfg.LUID
	dns     io.Closer // keeps DNS in the VPN, or nil
}

// Broken tells whether something else took the adapter away.
func (t *Tunnel) Broken() bool { _, err := t.luid.Interface(); return err != nil }

func (t *Tunnel) Close() {
	t.engine.Close()
	if t.dns != nil {
		t.dns.Close()
	}
}

// Open needs administrator rights, and wintun.dll next to the program.
func Open(phone *Phone, dns netip.Addr) (*Tunnel, error) {
	if wrongKind() {
		return nil, errors.New("this computer has an ARM chip and needs the ARM64 version of this app")
	}
	native, err := tun.CreateTUNWithRequestedGUID(Name, &guid, MTU)
	if err != nil {
		return nil, fmt.Errorf("the network adapter could not be made: %w", err)
	}
	d := &adapter{tun: native}
	if d.Endpoint, err = iobased.New(d, MTU, 0); err != nil {
		native.Close()
		return nil, err
	}
	e, err := start(d, phone)
	if err != nil {
		native.Close()
		return nil, err
	}
	luid := winipcfg.LUID(native.(*tun.NativeTun).LUID())
	t := &Tunnel{engine: e, luid: luid}
	if err := takeOver(luid, windows.AF_INET); err != nil {
		t.Close()
		return nil, err
	}
	if err := luid.SetDNS(windows.AF_INET, []netip.Addr{dns}, nil); err != nil {
		t.Close()
		return nil, fmt.Errorf("the DNS server could not be set: %w", err)
	}
	// The adapter has no IPv6 address, so programs prefer IPv4, and what still tries IPv6
	// ends here instead of leaving over another connection.
	if err := takeOver(luid, windows.AF_INET6); err != nil {
		t.Warning = "IPv6 was not routed into the VPN. If this computer uses IPv6, that traffic may bypass the VPN."
	}
	if t.dns, err = onlyDNSThrough(uint64(luid)); err != nil {
		t.dns = nil
		t.Warning = strings.TrimSpace(t.Warning + " Windows may also ask the DNS servers of other connections, which then see the names of sites.")
	}
	flushDNS.Call() // Windows remembers names that it could not find before
	return t, nil
}

// wrongKind tells whether Windows only imitates the chip this program is made for. The window
// works then, but the driver behind the adapter cannot.
func wrongKind() bool {
	const arm64 = 0xAA64
	var process, computer uint16
	err := windows.IsWow64Process2(windows.CurrentProcess(), &process, &computer)
	return err == nil && computer == arm64 && runtime.GOARCH != "arm64"
}

// takeOver sends all traffic of a family into the VPN. Windows needs a moment before it knows
// a new adapter everywhere, and says until then that it cannot find it.
func takeOver(luid winipcfg.LUID, family winipcfg.AddressFamily) error {
	for try := 0; ; try++ {
		err := setUp(luid, family)
		if !errors.Is(err, windows.ERROR_NOT_FOUND) || try == 20 {
			return err
		}
		time.Sleep(250 * time.Millisecond)
	}
}

func setUp(luid winipcfg.LUID, family winipcfg.AddressFamily) error {
	hop := netip.IPv6Unspecified()
	if family == windows.AF_INET {
		hop = netip.IPv4Unspecified()
	}
	// The routes come before the address, for which Windows makes some of its own. A new
	// adapter has none to clear, and clearing would collide with those.
	for _, to := range everything[family] {
		if err := luid.AddRoute(netip.MustParsePrefix(to), hop, 0); err != nil && !errors.Is(err, windows.ERROR_OBJECT_ALREADY_EXISTS) {
			return fmt.Errorf("the traffic could not be sent into the VPN: %w", err)
		}
	}
	if family == windows.AF_INET {
		if err := luid.SetIPAddressesForFamily(family, []netip.Prefix{address}); err != nil {
			return fmt.Errorf("the adapter's address could not be set: %w", err)
		}
	}
	row, err := luid.IPInterface(family)
	if err == nil {
		row.UseAutomaticMetric, row.Metric, row.NLMTU = false, 0, MTU // before every other adapter
		if family == windows.AF_INET6 {
			row.RouterDiscoveryBehavior = winipcfg.RouterDiscoveryDisabled
		}
		err = row.Set()
	}
	if err != nil {
		return fmt.Errorf("the VPN could not be put first: %w", err)
	}
	return nil
}

// adapter is the network adapter as the network stack wants it.
type adapter struct {
	*iobased.Endpoint
	tun  tun.Device
	size [1]int
}

var _ device.Device = (*adapter)(nil)

func (a *adapter) Read(b []byte) (int, error) {
	_, err := a.tun.Read([][]byte{b}, a.size[:], 0)
	return a.size[0], err
}

func (a *adapter) Write(b []byte) (int, error) { return a.tun.Write([][]byte{b}, 0) }
func (a *adapter) Name() string                { return Name }
func (a *adapter) Type() string                { return "tun" }
func (a *adapter) Close()                      { a.tun.Close(); a.Endpoint.Close() }
