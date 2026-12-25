// Package wifi joins Wi-Fi networks through the Windows WLAN API. Unlike the
// text output of netsh, it works the same in every Windows language.
package wifi

import (
	"bytes"
	"context"
	"encoding/xml"
	"fmt"
	"net/netip"
	"time"
	"unsafe"

	"golang.org/x/sys/windows"
)

var (
	api                = windows.NewLazySystemDLL("wlanapi.dll")
	wlanOpenHandle     = api.NewProc("WlanOpenHandle")
	wlanCloseHandle    = api.NewProc("WlanCloseHandle")
	wlanEnumInterfaces = api.NewProc("WlanEnumInterfaces")
	wlanFreeMemory     = api.NewProc("WlanFreeMemory")
	wlanSetProfile     = api.NewProc("WlanSetProfile")
	wlanGetProfile     = api.NewProc("WlanGetProfile")
	wlanDeleteProfile  = api.NewProc("WlanDeleteProfile")
	wlanConnect        = api.NewProc("WlanConnect")
	wlanDisconnect     = api.NewProc("WlanDisconnect")
	wlanQueryInterface = api.NewProc("WlanQueryInterface")
	wlanScan           = api.NewProc("WlanScan")
)

const (
	profileUser          = 2 // stored for this Windows user; needs no admin rights
	opcodeCurrentConnect = 7
	stateConnected       = 1
	bssTypeInfrastruct   = 1
)

type interfaceInfo struct {
	GUID        windows.GUID
	Description [256]uint16
	State       uint32
}

type connectionParameters struct {
	Mode    uint32
	Profile *uint16
	SSID    uintptr
	BSSIDs  uintptr
	BSSType uint32
	Flags   uint32
}

// The part of WLAN_CONNECTION_ATTRIBUTES that is used here.
type connectionAttributes struct {
	State   uint32
	Mode    uint32
	Profile [256]uint16
}

// Client is an open session with the Wi-Fi service.
type Client struct {
	handle   windows.Handle
	listener uintptr
}

func check(name string, code uintptr) error {
	if code == 0 {
		return nil
	}
	return fmt.Errorf("wifi: %s: %w", name, windows.Errno(code))
}

func openClient() (*Client, error) {
	var version uint32
	c := &Client{}
	code, _, _ := wlanOpenHandle.Call(2, 0, uintptr(unsafe.Pointer(&version)), uintptr(unsafe.Pointer(&c.handle)))
	return c, check("open", code)
}

func (c *Client) Close() {
	wlanCloseHandle.Call(uintptr(c.handle), 0) // waits for a running event
	listenersMu.Lock()
	delete(listeners, c.listener)
	listenersMu.Unlock()
}

// Adapter returns the first Wi-Fi adapter.
func (c *Client) Adapter() (windows.GUID, error) {
	var list *struct {
		Count, Index uint32
		First        interfaceInfo
	}
	code, _, _ := wlanEnumInterfaces.Call(uintptr(c.handle), 0, uintptr(unsafe.Pointer(&list)))
	if err := check("list adapters", code); err != nil {
		return windows.GUID{}, err
	}
	defer wlanFreeMemory.Call(uintptr(unsafe.Pointer(list)))
	if list.Count == 0 {
		return windows.GUID{}, ErrNoAdapter
	}
	return list.First.GUID, nil
}

// Current returns the profile name of the connected network, or "" for none.
func (c *Client) Current(adapter windows.GUID) (string, error) {
	var size uint32
	var data *connectionAttributes
	code, _, _ := wlanQueryInterface.Call(uintptr(c.handle), uintptr(unsafe.Pointer(&adapter)),
		opcodeCurrentConnect, 0, uintptr(unsafe.Pointer(&size)), uintptr(unsafe.Pointer(&data)), 0)
	if windows.Errno(code) == windows.ERROR_INVALID_STATE { // not connected
		return "", nil
	}
	if err := check("read connection", code); err != nil {
		return "", err
	}
	defer wlanFreeMemory.Call(uintptr(unsafe.Pointer(data)))
	if data.State != stateConnected {
		return "", nil
	}
	return windows.UTF16ToString(data.Profile[:]), nil
}

// Save stores a WPA2 network under its own name: for this Windows user, or for
// all users, which a service needs.
func (c *Client) Save(adapter windows.GUID, ssid, password string, allUsers bool) error {
	flags := uintptr(profileUser)
	if allUsers {
		flags = 0
	}
	name, key := escape(ssid), escape(password)
	profile := `<?xml version="1.0"?><WLANProfile xmlns="http://www.microsoft.com/networking/WLAN/profile/v1">` +
		`<name>` + name + `</name><SSIDConfig><SSID><name>` + name + `</name></SSID></SSIDConfig>` +
		`<connectionType>ESS</connectionType><connectionMode>manual</connectionMode><MSM><security>` +
		`<authEncryption><authentication>WPA2PSK</authentication><encryption>AES</encryption><useOneX>false</useOneX></authEncryption>` +
		`<sharedKey><keyType>passPhrase</keyType><protected>false</protected><keyMaterial>` + key + `</keyMaterial></sharedKey>` +
		`</security></MSM></WLANProfile>`
	text, err := windows.UTF16PtrFromString(profile)
	if err != nil {
		return err
	}
	var reason uint32
	code, _, _ := wlanSetProfile.Call(uintptr(c.handle), uintptr(unsafe.Pointer(&adapter)), flags,
		uintptr(unsafe.Pointer(text)), 0, 1, 0, uintptr(unsafe.Pointer(&reason)))
	if err := check("save network", code); err != nil {
		return fmt.Errorf("%w (reason %d)", err, reason)
	}
	return nil
}

func escape(text string) string {
	var b bytes.Buffer
	xml.EscapeText(&b, []byte(text))
	return b.String()
}

// Stored tells whether Windows knows this network and its password.
func (c *Client) Stored(adapter windows.GUID, name string) bool {
	text, err := windows.UTF16PtrFromString(name)
	if err != nil {
		return false
	}
	var profile *uint16
	code, _, _ := wlanGetProfile.Call(uintptr(c.handle), uintptr(unsafe.Pointer(&adapter)), uintptr(unsafe.Pointer(text)), 0, uintptr(unsafe.Pointer(&profile)), 0, 0)
	if code != 0 {
		return false
	}
	wlanFreeMemory.Call(uintptr(unsafe.Pointer(profile)))
	return true
}

// Forget removes a stored network.
func (c *Client) Forget(adapter windows.GUID, name string) error {
	text, err := windows.UTF16PtrFromString(name)
	if err != nil {
		return err
	}
	code, _, _ := wlanDeleteProfile.Call(uintptr(c.handle), uintptr(unsafe.Pointer(&adapter)), uintptr(unsafe.Pointer(text)), 0)
	return check("forget network", code)
}

// Disconnect leaves the current network.
func (c *Client) Disconnect(adapter windows.GUID) error {
	code, _, _ := wlanDisconnect.Call(uintptr(c.handle), uintptr(unsafe.Pointer(&adapter)), 0)
	return check("disconnect", code)
}

// staleTime is how long the old network can stay listed after a change; 2.4 s was seen.
const staleTime = 3 * time.Second

// WaitRouter waits for the router of the network that the adapter has just joined: the
// phone. Right after a change the old network's router can still be listed, so old is
// only believed when it stays.
func WaitRouter(ctx context.Context, adapter windows.GUID, old netip.Addr) (netip.Addr, error) {
	for start := time.Now(); ; {
		if addr, ok := Router(adapter); ok && (addr != old || time.Since(start) > staleTime) {
			return addr, nil
		}
		select {
		case <-ctx.Done():
			return netip.Addr{}, ctx.Err()
		case <-time.After(50 * time.Millisecond):
		}
	}
}

// Router returns the IPv4 router of the network the adapter is on.
func Router(adapter windows.GUID) (netip.Addr, bool) {
	size := uint32(32 << 10)
	var first *windows.IpAdapterAddresses
	for try := 0; ; try++ {
		buf := make([]byte, size)
		first = (*windows.IpAdapterAddresses)(unsafe.Pointer(&buf[0]))
		err := windows.GetAdaptersAddresses(windows.AF_INET, windows.GAA_FLAG_INCLUDE_GATEWAYS, 0, first, &size)
		if err == nil {
			break
		}
		if err != windows.ERROR_BUFFER_OVERFLOW || try == 3 {
			return netip.Addr{}, false
		}
	}
	for a := first; a != nil; a = a.Next {
		if windows.BytePtrToString(a.AdapterName) != adapter.String() {
			continue
		}
		var own []netip.Prefix
		for u := a.FirstUnicastAddress; u != nil; u = u.Next {
			if addr, ok := netip.AddrFromSlice(u.Address.IP()); ok && u.DadState == windows.IpDadStatePreferred {
				own = append(own, netip.PrefixFrom(addr.Unmap(), int(u.OnLinkPrefixLength)))
			}
		}
		var routers []netip.Addr
		for g := a.FirstGatewayAddress; g != nil; g = g.Next {
			if addr, ok := netip.AddrFromSlice(g.Address.IP()); ok {
				routers = append(routers, addr.Unmap())
			}
		}
		// The phone also gives out the addresses, and that is listed sooner.
		if a.Dhcpv4Server.Sockaddr != nil {
			if addr, ok := netip.AddrFromSlice(a.Dhcpv4Server.IP()); ok {
				routers = append(routers, addr.Unmap())
			}
		}
		return match(own, routers)
	}
	return netip.Addr{}, false
}

// match returns the first router that this computer can reach with its own address.
// During a change Windows can list the new address with the old router and the other
// way round.
func match(own []netip.Prefix, routers []netip.Addr) (netip.Addr, bool) {
	for _, router := range routers {
		for _, p := range own {
			if p.Bits() < 32 && p.Contains(router) && p.Addr() != router {
				return router, true
			}
		}
	}
	return netip.Addr{}, false
}
