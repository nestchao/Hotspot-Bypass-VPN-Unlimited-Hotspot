package wifi

import (
	"net/netip"
	"testing"
)

// The lists that Windows gave while a computer changed between two networks.
func TestMatch(t *testing.T) {
	const home, phone = "192.168.100.1", "192.168.49.1"
	for _, c := range []struct {
		own     string
		routers []string
		want    string
	}{
		{"192.168.49.159/24", []string{phone}, phone},
		{"192.168.49.159/24", []string{home}, ""},
		{"192.168.49.159/24", []string{home, phone}, phone},
		{"192.168.100.167/24", []string{phone}, ""},
		{"192.168.49.1/24", []string{phone}, ""},
		{"", []string{phone}, ""},
		{"192.168.49.159/24", nil, ""},
	} {
		var own []netip.Prefix
		if c.own != "" {
			own = append(own, netip.MustParsePrefix(c.own))
		}
		var routers []netip.Addr
		for _, r := range c.routers {
			routers = append(routers, netip.MustParseAddr(r))
		}
		got, ok := match(own, routers)
		if ok != (c.want != "") || ok && got.String() != c.want {
			t.Errorf("own %q, routers %v: got %v, want %q", c.own, c.routers, got, c.want)
		}
	}
}
