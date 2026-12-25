package wifi

import (
	"errors"
	"sync"
	"unsafe"

	"golang.org/x/sys/windows"
)

// Kind of an Event.
type Kind int

const (
	Scanned Kind = iota
	Connecting
	Connected
	Failed
	Disconnected
)

func (k Kind) String() string {
	return [...]string{"scanned", "connecting", "connected", "failed", "disconnected"}[k]
}

// Event is what Windows reports about an adapter. Unlike most questions about Wi-Fi,
// this also works when the user has turned location access off.
type Event struct {
	Kind    Kind
	Adapter windows.GUID
	Profile string // the network, except for Scanned
	// Automatic: Windows chose this network by itself, and not the user or a program.
	Automatic bool
	Reason    uint32 // for Failed and Disconnected
}

// WrongPassword tells whether the phone turned the password down.
func (e Event) WrongPassword() bool {
	return e.Reason == 0x48014 || e.Reason == 0x2800D // PSK mismatch suspected, key mismatch
}

var (
	wlanRegisterNotification = api.NewProc("WlanRegisterNotification")
	wlanGetNetworkList       = api.NewProc("WlanGetAvailableNetworkList")
	wlanSetInterface         = api.NewProc("WlanSetInterface")
)

const (
	sourceACM           = 8
	opcodeBackgroundScn = 2
	opcodeStreaming     = 3
	modeAuto            = 4
)

var kinds = map[uint32]Kind{7: Scanned, 8: Scanned, 9: Connecting, 10: Connected, 11: Failed, 21: Disconnected}

type notification struct {
	Source, Code uint32
	Adapter      windows.GUID
	Size         uint32
	Data         unsafe.Pointer
}

type connectionNotification struct {
	Mode     uint32
	Profile  [256]uint16
	SSID     ssid
	BSSType  uint32
	Security uint32
	Reason   uint32
}

type ssid struct {
	Length uint32
	Bytes  [32]byte
}

// Windows calls one function for every client, because callbacks are never freed.
var (
	listenersMu sync.Mutex
	listeners   = map[uintptr]func(Event){}
	lastID      uintptr
	callback    = sync.OnceValue(func() uintptr {
		return windows.NewCallback(func(n *notification, id uintptr) uintptr {
			listenersMu.Lock()
			f := listeners[id]
			listenersMu.Unlock()
			kind, known := kinds[n.Code]
			if f == nil || !known || n.Source != sourceACM {
				return 0
			}
			e := Event{Kind: kind, Adapter: n.Adapter}
			if kind != Scanned && n.Data != nil && uintptr(n.Size) >= unsafe.Sizeof(connectionNotification{}) {
				d := (*connectionNotification)(n.Data)
				e.Profile, e.Automatic, e.Reason = windows.UTF16ToString(d.Profile[:]), d.Mode == modeAuto, d.Reason
				if kind == Connected && e.Reason != 0 { // Windows says "complete" for failures too
					e.Kind = Failed
				}
			}
			f(e)
			return 0
		})
	})
)

// Listen calls f for every event until Close. f must return quickly.
func (c *Client) Listen(f func(Event)) error {
	listenersMu.Lock()
	lastID++
	c.listener = lastID
	listeners[c.listener] = f
	listenersMu.Unlock()
	code, _, _ := wlanRegisterNotification.Call(uintptr(c.handle), sourceACM, 0, callback(), c.listener, 0, 0)
	return check("listen", code)
}

// Scan starts a search. A Scanned event follows after up to 4 seconds.
func (c *Client) Scan(adapter windows.GUID) error {
	code, _, _ := wlanScan.Call(uintptr(c.handle), uintptr(unsafe.Pointer(&adapter)), 0, 0, 0)
	return check("scan", code)
}

type availableNetwork struct {
	Profile      [256]uint16
	SSID         ssid
	BSSType      uint32
	BSSIDs       uint32
	Connectable  uint32
	NotReason    uint32
	PhyCount     uint32
	Phys         [8]uint32
	MorePhys     uint32
	Quality      uint32
	Security     uint32
	Auth, Cipher uint32
	Flags        uint32
	Reserved     uint32
}

// Networks returns the names of the networks in reach. ok is false when Windows does
// not say, because location access is off.
func (c *Client) Networks(adapter windows.GUID) (names []string, ok bool, err error) {
	var list *struct {
		Count, Index uint32
		First        availableNetwork
	}
	code, _, _ := wlanGetNetworkList.Call(uintptr(c.handle), uintptr(unsafe.Pointer(&adapter)), 0, 0, uintptr(unsafe.Pointer(&list)))
	if err := check("list networks", code); err != nil {
		return nil, false, ignoreDenied(err)
	}
	defer wlanFreeMemory.Call(uintptr(unsafe.Pointer(list)))
	for _, n := range unsafe.Slice(&list.First, list.Count) {
		names = append(names, string(n.SSID.Bytes[:min(n.SSID.Length, 32)]))
	}
	return names, true, nil
}

func ignoreDenied(err error) error {
	if errors.Is(err, windows.ERROR_ACCESS_DENIED) {
		return nil
	}
	return err
}

// Steady asks Windows not to look for other networks in the background while
// connected, because each search is a pause that games notice. It ends with Close.
func (c *Client) Steady(adapter windows.GUID, on bool) error {
	set := func(opcode uintptr, value uint32) error {
		code, _, _ := wlanSetInterface.Call(uintptr(c.handle), uintptr(unsafe.Pointer(&adapter)), opcode, 4, uintptr(unsafe.Pointer(&value)), 0)
		return check("set option", code)
	}
	var streaming, scanning uint32 = 0, 1
	if on {
		streaming, scanning = 1, 0
	}
	return errors.Join(set(opcodeStreaming, streaming), set(opcodeBackgroundScn, scanning))
}

// Connect starts to join a stored network. Events tell how it ends.
func (c *Client) Connect(adapter windows.GUID, name string) error {
	text, err := windows.UTF16PtrFromString(name)
	if err != nil {
		return err
	}
	p := connectionParameters{Profile: text, BSSType: bssTypeInfrastruct}
	code, _, _ := wlanConnect.Call(uintptr(c.handle), uintptr(unsafe.Pointer(&adapter)), uintptr(unsafe.Pointer(&p)), 0)
	return check("connect", code)
}
