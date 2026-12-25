package main

import (
	"net/netip"
	"os"
	"path/filepath"

	"github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/desktop/share"
	"github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/desktop/tunnel"
	"github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/desktop/wifi"
)

const title = "Hotspot Bypass VPN"

// realParts are the ones that work on this computer.
func realParts() Parts {
	p := Parts{
		Phone: func(a netip.AddrPort) Phone {
			p := tunnel.NewPhone(a)
			p.Name, _ = os.Hostname()
			return p
		},
		Tunnel: func(phone Phone, dns netip.Addr) (VPN, error) {
			t, err := tunnel.Open(phone.(*tunnel.Phone), dns)
			if err != nil {
				return nil, err
			}
			return vpn{t}, nil
		},
		Speed: tunnel.Speed, Cables: share.Cables, Devices: share.Devices, Near: near,
		Startup: startup(), Starts: startsItself, Rights: hasRights(),
	}
	if w, err := wifi.Open(); err == nil {
		p.WiFi = w
	}
	if share.Possible {
		p.Sharer = share.New(tunnel.Name)
	}
	folder, err := os.UserConfigDir()
	if err != nil {
		folder = os.TempDir()
	}
	p.File = filepath.Join(folder, title, "settings.json")
	return p
}

type vpn struct{ *tunnel.Tunnel }

func (v vpn) Warnings() string { return v.Warning }
