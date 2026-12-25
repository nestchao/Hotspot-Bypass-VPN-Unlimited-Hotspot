//go:build linux

package main

import (
	"errors"
	"slices"
	"strings"
	"testing"
)

// record replaces the commands and lets the ones with a given text fail.
func record(t *testing.T, failing string) *[]string {
	var done []string
	real := do
	do = func(command string) error {
		done = append(done, command)
		if failing != "" && strings.Contains(command, failing) {
			return errors.New("no")
		}
		return nil
	}
	t.Cleanup(func() { do = real })
	return &done
}

func TestParse(t *testing.T) {
	if uid, dns, err := parse([]string{"1000", "8.8.8.8"}); uid != 1000 || dns.String() != "8.8.8.8" || err != nil {
		t.Fatal(uid, dns, err)
	}
	for _, args := range []string{"", "1000", "1000 8.8.8.8 x", "-1 8.8.8.8", "4294967296 8.8.8.8", "root 8.8.8.8", "1000 dns.google",
		"1000 ::1", "1000 127.0.0.1", "1000 0.0.0.0", "1000 224.0.0.1", "1000 169.254.1.1", "1000 255.255.255.255", "1000 -h"} {
		if _, _, err := parse(strings.Fields(args)); err == nil {
			t.Errorf("%q was accepted", args)
		}
	}
}

func TestOnlyForTheCaller(t *testing.T) {
	if allowed(0, "") != nil || allowed(0, "0") != nil {
		t.Error("the caller is refused")
	}
	if allowed(0, "1000") == nil || allowed(0, "x") == nil || allowed(4242424, "4242424") == nil {
		t.Error("somebody else is accepted")
	}
}

func TestLeftoversGoFirst(t *testing.T) {
	done := record(t, "")
	if err := up(1000); err != nil {
		t.Fatal(err)
	}
	if first := slices.Index(*done, "ip -6 route del unreachable ::/1 metric 1"); first != 0 {
		t.Fatal(*done)
	}
	for _, want := range []string{"ip tuntap add dev hbvpn0 mode tun user 1000", "ip route replace 0.0.0.0/1 dev hbvpn0 metric 1", "ip route replace 128.0.0.0/1 dev hbvpn0 metric 1"} {
		if !slices.Contains(*done, want) {
			t.Errorf("missing: %s", want)
		}
	}
}

func TestStopsWhenAPartFails(t *testing.T) {
	record(t, "128.0.0.0/1")
	if up(1000) == nil {
		t.Fatal("half of the traffic would bypass the VPN")
	}
}
