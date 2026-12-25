package tunnel

import (
	"github.com/xjasonlyu/tun2socks/v2/core"
	"github.com/xjasonlyu/tun2socks/v2/core/device"
	"github.com/xjasonlyu/tun2socks/v2/log"
	"github.com/xjasonlyu/tun2socks/v2/tunnel"
	"github.com/xjasonlyu/tun2socks/v2/tunnel/statistic"
	"gvisor.dev/gvisor/pkg/tcpip/stack"
)

// Name of the VPN's network adapter on Windows. Console sharing looks for it.
const Name = "Hotspot Bypass"

// MTU leaves room for the SOCKS5 header, so that full UDP packets are not split on the Wi-Fi.
const MTU = 1400

func init() {
	// Its messages name every server that the user visits.
	silent, err := log.NewLeveled(log.SilentLevel)
	if err != nil {
		panic(err)
	}
	log.SetLogger(silent)
}

// engine moves the traffic between an adapter and the phone.
type engine struct {
	device device.Device
	stack  *stack.Stack
	tunnel *tunnel.Tunnel
	phone  *Phone
}

func start(d device.Device, phone *Phone) (*engine, error) {
	t := tunnel.New(phone, statistic.DefaultManager)
	t.ProcessAsync()
	s, err := core.CreateStack(&core.Config{LinkEndpoint: d, TransportHandler: t})
	if err != nil {
		t.Close()
		return nil, err
	}
	return &engine{d, s, t, phone}, nil
}

func (e *engine) Close() {
	e.device.Close()
	e.phone.Reset()
	e.stack.Close()
	e.tunnel.Close()
}

// Speed returns the bytes of the last second.
func Speed() (down, up int64) {
	up, down = statistic.DefaultManager.Now()
	return down, up
}
