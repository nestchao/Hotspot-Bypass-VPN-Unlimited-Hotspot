//go:build !windows

// Package share lets a console use this laptop's connection, on Windows only.
package share

import "errors"

// Possible: this system can share.
const Possible = false

type (
	Cable   struct{ ID, Name string }
	Hotspot struct{ Name, Password string }
	Sharer  struct{}
)

func New(string) *Sharer { return &Sharer{} }
func (*Sharer) On() bool { return false }
func (*Sharer) Start(string) (Hotspot, error) {
	return Hotspot{}, errors.New("only possible on Windows")
}
func (*Sharer) Stop() error { return nil }
func Cables() []Cable       { return nil }
func Devices() int          { return 0 }
