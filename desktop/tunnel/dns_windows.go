package tunnel

import (
	"io"

	"github.com/tailscale/wf"
	"golang.org/x/sys/windows"
)

// onlyDNSThrough makes the VPN's adapter the only way for DNS questions. Windows otherwise also
// asks the servers of every other connection, and those would learn which sites the user visits.
// The rules end when the result is closed, and also with this program, however that happens.
func onlyDNSThrough(adapter uint64) (io.Closer, error) {
	s, err := wf.New(&wf.Options{Name: Name, Description: "DNS only through the VPN", Dynamic: true})
	if err != nil {
		return nil, err
	}
	if err := dnsRules(s, adapter); err != nil {
		s.Close()
		return nil, err
	}
	return s, nil
}

func dnsRules(s *wf.Session, adapter uint64) error {
	id, err := windows.GenerateGUID()
	if err != nil {
		return err
	}
	group := wf.SublayerID(id)
	if err := s.AddSublayer(&wf.Sublayer{ID: group, Name: Name, Weight: 0xFFFF}); err != nil {
		return err
	}
	dns := &wf.Match{Field: wf.FieldIPRemotePort, Op: wf.MatchTypeEqual, Value: uint16(53)}
	for _, layer := range []wf.LayerID{wf.LayerALEAuthConnectV4, wf.LayerALEAuthConnectV6} {
		for _, rule := range []struct {
			name   string
			weight uint64
			action wf.Action
			when   []*wf.Match
		}{
			{"DNS in the VPN", 2, wf.ActionPermit, []*wf.Match{dns, {Field: wf.FieldIPLocalInterface, Op: wf.MatchTypeEqual, Value: adapter}}},
			{"DNS inside this computer", 2, wf.ActionPermit, []*wf.Match{dns, {Field: wf.FieldFlags, Op: wf.MatchTypeFlagsAllSet, Value: wf.ConditionFlagIsLoopback}}},
			{"DNS elsewhere", 1, wf.ActionBlock, []*wf.Match{dns}},
		} {
			id, err := windows.GenerateGUID()
			if err != nil {
				return err
			}
			if err := s.AddRule(&wf.Rule{ID: wf.RuleID(id), Name: Name + ": " + rule.name, Layer: layer, Sublayer: group, Weight: rule.weight, Conditions: rule.when, Action: rule.action}); err != nil {
				return err
			}
		}
	}
	return nil
}
