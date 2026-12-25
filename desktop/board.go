package main

import (
	"net/netip"
	"slices"
	"sync"
	"time"
)

const (
	delayHistory = 300 // seconds
	logLength    = 500
)

// board holds the State and shows every change of it. Each Backend has one.
type board struct {
	mu   sync.Mutex
	s    State
	show func(State)
}

func (b *board) State() State {
	b.mu.Lock()
	defer b.mu.Unlock()
	return b.copy()
}

func (b *board) Watch(show func(State)) {
	b.mu.Lock()
	b.show = show
	b.mu.Unlock()
}

// copy keeps the lists that the page gets apart from the ones that still change.
func (b *board) copy() State {
	s := b.s
	s.Log = append([]Entry{}, s.Log...)
	s.Traffic.Delays = append([]int{}, s.Traffic.Delays...)
	s.Share.Cables = append([]Cable{}, s.Share.Cables...)
	return s
}

// change runs f and shows the result.
func (b *board) change(f func()) {
	b.mu.Lock()
	defer b.mu.Unlock()
	f()
	if b.show != nil {
		b.show(b.copy())
	}
}

func (b *board) log(text string, bad bool) {
	b.s.Log = append(b.s.Log, Entry{time.Now().Format("15:04:05"), text, bad})
	if n := len(b.s.Log) - logLength; n > 0 {
		b.s.Log = slices.Delete(b.s.Log, 0, n)
	}
}

func (t *Traffic) add(delay int) {
	t.Delays = append(t.Delays, delay)
	if n := len(t.Delays) - delayHistory; n > 0 {
		t.Delays = slices.Delete(t.Delays, 0, n)
	}
}

// settings takes over what makes sense. While connected, the addresses stay.
func (b *board) settings(s Settings) {
	old := b.s.Settings
	locked := b.s.Stage != Idle
	if !isIPv4(s.Address) || locked {
		s.Address = old.Address
	}
	if !isIPv4(s.DNS) || locked {
		s.DNS = old.DNS
	}
	if s.Port < 1 || s.Port > 65535 || locked {
		s.Port = old.Port
	}
	if !slices.Contains([]string{"system", "light", "dark"}, s.Theme) {
		s.Theme = old.Theme
	}
	b.s.Settings = s
}

// isIPv4 tells whether text is the address of one computer.
func isIPv4(text string) bool {
	a, err := netip.ParseAddr(text)
	return err == nil && a.Is4() && a.IsGlobalUnicast()
}

func (b *board) ClearLog()   { b.change(func() { b.s.Log = nil }) }
func (b *board) CloseGuide() { b.change(func() { b.s.FirstTime = false }) }
