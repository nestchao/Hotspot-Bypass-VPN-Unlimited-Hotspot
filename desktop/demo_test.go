package main

import (
	"testing"
	"testing/synctest"
	"time"
)

func want(t *testing.T, d *Demo, stage Stage, share ShareStage) {
	t.Helper()
	synctest.Wait()
	if s := d.State(); s.Stage != stage || s.Share.Stage != share {
		t.Fatalf("got %s and sharing %s, want %s and %s", s.Stage, s.Share.Stage, stage, share)
	}
}

// ready is a demo that knows the phone; it ends with the test.
func ready(t *testing.T) *Demo {
	d := NewDemo()
	d.s.Share.Possible = true
	d.Show("ready")
	t.Cleanup(func() { d.Disconnect(); time.Sleep(3 * shareTime) }) // its goroutines notice
	return d
}

func TestConnect(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		d := ready(t)
		d.Show("first")
		d.Connect("DIRECT-HotspotBypass", "")
		want(t, d, Idle, ShareOff) // no password yet
		d.Connect("DIRECT-HotspotBypass", "k7mp4x9t")
		want(t, d, Connecting, ShareOff)
		time.Sleep(4 * stepTime)
		want(t, d, Connected, ShareOff)
		if s := d.State(); s.FirstTime || !s.Saved {
			t.Fatal("the guide card should be gone and the password saved")
		}
		time.Sleep(400 * time.Second)
		synctest.Wait()
		if s := d.State(); len(s.Traffic.Delays) != delayHistory || s.Traffic.Seconds < 400 {
			t.Fatalf("%d delays after %d seconds", len(s.Traffic.Delays), s.Traffic.Seconds)
		}
	})
}

func TestCancelAndConnectAgain(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		d := ready(t)
		d.Connect(d.State().WiFi, "")
		time.Sleep(3 * stepTime)
		d.Disconnect()
		d.Connect(d.State().WiFi, "")
		time.Sleep(2 * stepTime)
		want(t, d, Connecting, ShareOff) // the first connection must not finish this one
		time.Sleep(2 * stepTime)
		want(t, d, Connected, ShareOff)
		before := d.State().Traffic.Seconds
		time.Sleep(10 * time.Second)
		synctest.Wait()
		if n := d.State().Traffic.Seconds - before; n != 10 {
			t.Fatalf("counted %d seconds in 10", n)
		}
	})
}

func TestPhoneAway(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		d := ready(t)
		d.Show("connected")
		d.Show("away")
		want(t, d, NoAnswer, ShareOff)
		d.Connect(d.State().WiFi, "")
		want(t, d, Connecting, ShareOff)
		time.Sleep(stepTime)
		want(t, d, NoAnswer, ShareOff)
		d.Show("back")
		want(t, d, Connected, ShareOff)
		if d.State().Traffic.Seconds < 72*60 {
			t.Fatal("the time should go on after a pause")
		}
	})
}

func TestSharing(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		d := ready(t)
		d.StartSharing("wifi", "")
		want(t, d, Idle, ShareOff) // not connected
		d.Show("connected")
		d.StartSharing("cable", "unknown")
		want(t, d, Connected, ShareOff)
		d.StartSharing("wifi", "")
		want(t, d, Connected, ShareStarting)
		time.Sleep(2 * shareTime)
		want(t, d, Connected, ShareOn)
		if sh := d.State().Share; sh.Name == "" || sh.Password == "" || sh.Devices != 1 {
			t.Fatalf("%+v", sh)
		}
		d.StopSharing()
		want(t, d, Connected, ShareStopping)
		time.Sleep(shareTime)
		want(t, d, Connected, ShareOff)
		d.StartSharing("cable", "b")
		d.Disconnect()
		time.Sleep(3 * shareTime)
		want(t, d, Idle, ShareOff) // sharing that was starting must not come on
	})
}

func TestSettings(t *testing.T) {
	d := NewDemo()
	try := func(what string, set, want Settings) {
		t.Helper()
		d.SetSettings(set)
		if s := d.State().Settings; s != want {
			t.Fatalf("%s: %+v", what, s)
		}
	}
	try("wrong values", Settings{Auto: true, Theme: "purple", Address: "nonsense", Port: 0, DNS: "::1"},
		Settings{Auto: true, Theme: "system", Address: "192.168.49.1", Port: 8080, DNS: "8.8.8.8"})
	good := Settings{Theme: "dark", Address: "192.168.49.2", Port: 81, DNS: "1.1.1.1"}
	try("new values", good, good)
	d.s.Stage = Connected
	good.Theme = "light"
	try("while connected", Settings{Theme: "light", Address: "192.168.49.3", Port: 1, DNS: "9.9.9.9"}, good)
}

func TestStateIsACopy(t *testing.T) {
	d := NewDemo()
	d.State().Log[0].Text = "x"
	if d.State().Log[0].Text == "x" {
		t.Fatal("the page's copy changes the app's log")
	}
}
