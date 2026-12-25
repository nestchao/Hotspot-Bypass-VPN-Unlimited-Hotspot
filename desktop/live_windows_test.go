package main

import (
	"context"
	"io"
	"net"
	"net/http"
	"net/netip"
	"os"
	"os/exec"
	"path/filepath"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/desktop/tunnel"
)

// TestLive connects this computer to the real phone for about a minute and goes back. It needs
// administrator rights and a phone that shares; dev/live-windows.ps1 runs it.
func TestLive(t *testing.T) {
	if os.Getenv("HBV_LIVE") == "" {
		t.Skip("only with dev/live-windows.ps1")
	}
	p := realParts()
	if !p.Rights || p.WiFi == nil {
		t.Fatal("needs administrator rights and Wi-Fi")
	}
	p.File = filepath.Join(t.TempDir(), "settings.json")
	home := p.WiFi.Current()
	r := NewReal(p)
	defer func() {
		if err := r.Close(); err != nil {
			t.Error(err)
		}
		for i := 0; i < 20 && get("https://www.cloudflare.com/cdn-cgi/trace") != ""; i++ {
			time.Sleep(time.Second)
		}
		_, err := net.InterfaceByName(tunnel.Name)
		t.Logf("after: back on the old Wi-Fi %v, adapter gone %v, internet: %q", p.WiFi.Current() == home, err != nil, get("https://www.cloudflare.com/cdn-cgi/trace"))
		for _, e := range r.State().Log {
			t.Log("log:", e.Time, e.Text)
		}
		if p.WiFi.Current() != home || err == nil {
			t.Error("not as before")
		}
	}()
	until := func(what string, limit time.Duration, is func(State) bool) bool {
		start := time.Now()
		for time.Since(start) < limit {
			if s := r.State(); is(s) {
				t.Logf("%s after %.1f s", what, time.Since(start).Seconds())
				return true
			} else if s.Stage == Idle && s.Problem != NoProblem {
				t.Errorf("%s: %s %s", what, s.Problem, s.Details)
				return false
			}
			time.Sleep(100 * time.Millisecond)
		}
		t.Errorf("%s: not within %v", what, limit)
		return false
	}
	if !until("found the phone", 15*time.Second, func(s State) bool { return s.Nearby && s.Saved }) {
		return
	}
	r.Connect(r.State().WiFi, "")
	if !until("connected", 60*time.Second, func(s State) bool { return s.Stage == Connected }) {
		return
	}
	if script := os.Getenv("HBV_PROBE"); script != "" { // only looks at Windows during a connection
		output, err := exec.Command("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", script).CombinedOutput()
		t.Logf("%s %v", output, err)
		return
	}
	for _, url := range []string{"https://www.cloudflare.com/cdn-cgi/trace", "https://www.google.com/generate_204", "https://github.com/robots.txt"} {
		if problem := get(url); problem != "" {
			t.Errorf("%s: %s", url, problem)
		}
	}
	resolver := net.Resolver{PreferGo: true, Dial: func(ctx context.Context, _, _ string) (net.Conn, error) {
		return (&net.Dialer{}).DialContext(ctx, "udp", "1.1.1.1:53")
	}}
	if _, err := resolver.LookupHost(t.Context(), "example.com"); err != nil {
		t.Error("UDP:", err)
	}
	if c, err := net.DialTimeout("udp", "1.1.1.1:53", time.Second); err == nil {
		t.Log("traffic leaves from", c.LocalAddr())
		if !strings.HasPrefix(c.LocalAddr().String(), "10.0.0.2:") {
			t.Error("not through the VPN")
		}
		c.Close()
	}
	if c, err := net.DialTimeout("tcp", "[2606:4700:4700::1111]:443", 3*time.Second); err == nil {
		t.Log("IPv6 leaves from", c.LocalAddr())
		c.Close()
		six := http.Client{Timeout: 8 * time.Second, Transport: &http.Transport{DialContext: func(ctx context.Context, _, addr string) (net.Conn, error) {
			return (&net.Dialer{}).DialContext(ctx, "tcp6", addr)
		}}}
		_, err := six.Get("https://www.cloudflare.com/cdn-cgi/trace")
		t.Log("a page over IPv6 only:", err)
	}
	phone := tunnel.NewPhone(netipPort(r.State().Settings))
	var delays []int
	lost := 0
	for range 60 {
		if d, err := phone.Delay(netipDNS(r.State().Settings), time.Second); err != nil {
			lost++
		} else {
			delays = append(delays, int(d.Milliseconds()))
		}
		time.Sleep(150 * time.Millisecond)
	}
	if slices.Sort(delays); len(delays) > 0 {
		t.Logf("delay: middle %d ms, highest %d ms, %d of 60 lost", delays[len(delays)/2], delays[len(delays)-1], lost)
	}
	if os.Getenv("HBV_LIVE") == "share" {
		r.StartSharing("wifi", "")
		if until("sharing", 90*time.Second, func(s State) bool { return s.Share.Stage == ShareOn || s.Share.Problem != "" }) {
			sh := r.State().Share
			t.Logf("sharing %s, has a name %v and password %v, problem %q", sh.Stage, sh.Name != "", sh.Password != "", sh.Problem)
			if sh.Stage != ShareOn || sh.Problem != "" {
				t.Error("sharing did not start")
			}
			if problem := get("https://www.google.com/generate_204"); problem != "" {
				t.Error("internet while sharing:", problem)
			}
		}
	}
	if os.Getenv("HBV_LIVE") == "share" {
		return
	}
	for range 4 { // the first moments of a new adapter differ every time
		r.Disconnect()
		if !until("disconnected", 60*time.Second, func(s State) bool { return s.Stage == Idle }) {
			return
		}
		r.Connect(r.State().WiFi, "")
		if !until("connected again", 60*time.Second, func(s State) bool { return s.Stage == Connected }) {
			return
		}
		if problem := get("https://www.google.com/generate_204"); problem != "" {
			t.Error("internet after connecting again:", problem)
		}
	}
}

func netipDNS(s Settings) netip.Addr { return netip.MustParseAddr(s.DNS) }

func netipPort(s Settings) netip.AddrPort {
	return netip.AddrPortFrom(netip.MustParseAddr(s.Address), uint16(s.Port))
}

func get(url string) string {
	c := http.Client{Timeout: 8 * time.Second, Transport: &http.Transport{DisableKeepAlives: true}}
	answer, err := c.Get(url)
	if err != nil {
		return err.Error()
	}
	defer answer.Body.Close()
	if _, err := io.Copy(io.Discard, answer.Body); err != nil || answer.StatusCode >= 400 {
		return answer.Status
	}
	return ""
}
