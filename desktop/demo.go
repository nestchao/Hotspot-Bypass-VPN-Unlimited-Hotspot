package main

import (
	"math/rand/v2"
	"runtime"
	"slices"
	"time"
)

const (
	stepTime  = 900 * time.Millisecond
	shareTime = 1500 * time.Millisecond
)

// Demo is a Backend with made-up data: it changes nothing on this computer.
type Demo struct {
	board
	away  bool // the phone doesn't answer
	work  int  // counts connections, so that an old one stops
	share int  // the same for sharing
}

func NewDemo() *Demo {
	d := &Demo{}
	d.s = State{
		Test: true, System: runtime.GOOS, Version: "6.2.0", Stage: Idle, WiFi: "DIRECT-HotspotBypass", FirstTime: true, CanStart: true,
		Share: Share{
			Possible: runtime.GOOS == "windows", Stage: ShareOff, Mode: "wifi",
			Cables: []Cable{{"a", "Ethernet"}, {"b", "USB network adapter"}}, Cable: "a",
		},
		Settings: Settings{Theme: "system", Address: "192.168.49.1", Port: 8080, DNS: "8.8.8.8"},
	}
	d.log("The app started", false)
	return d
}

func (d *Demo) Connect(wifi, password string) {
	d.change(func() {
		if d.s.Stage == Connected || d.s.Stage == Connecting || wifi == "" || (password == "" && !(d.s.Saved && wifi == d.s.WiFi)) {
			return
		}
		again := d.s.Stage == NoAnswer
		d.s.Problem = NoProblem
		d.s.WiFi, d.s.Saved, d.s.Nearby = wifi, true, true
		d.s.Stage, d.s.Step = Connecting, StepJoin
		if again {
			d.s.Step = StepPhone
		}
		d.log("Connecting to your phone", false)
		d.work++
		go d.connect(d.work, again)
	})
}

// connect goes through the steps until it is done or a newer connection took over.
func (d *Demo) connect(work int, again bool) {
	for {
		time.Sleep(stepTime)
		done := false
		d.change(func() {
			if done = d.work != work; done {
				return
			}
			if d.s.Step == StepPhone && d.away {
				d.s.Stage, done = NoAnswer, true
				d.log("The phone is not answering", true)
				return
			}
			d.log([]string{"Joined " + d.s.WiFi, "The phone is answering", "VPN active", "The internet works"}[d.s.Step], false)
			if d.s.Step++; d.s.Step == stepsDone {
				done = true
				d.connected(again)
			}
		})
		if done {
			return
		}
	}
}

// connected starts the figures; again keeps the ones from before a pause.
func (d *Demo) connected(again bool) {
	d.s.Stage, d.s.FirstTime = Connected, false
	if !again {
		d.s.Traffic = Traffic{}
	}
	d.tick()
	go d.run(d.work)
}

func (d *Demo) run(work int) {
	for {
		time.Sleep(time.Second)
		done := false
		d.change(func() {
			if done = d.work != work; !done {
				d.tick()
			}
		})
		if done {
			return
		}
	}
}

// tick is one more second of being connected.
func (d *Demo) tick() {
	t := &d.s.Traffic
	delay := 44 + rand.IntN(8)
	if rand.IntN(12) == 0 {
		delay += 12 + rand.IntN(60)
	}
	t.add(delay)
	t.Down, t.Up = 34+rand.Float64()*8, 5+rand.Float64()*2
	t.Seconds++
}

func (d *Demo) Disconnect() {
	d.change(func() {
		if d.s.Stage == Idle {
			return
		}
		d.work++
		d.s.Stage, d.s.Traffic = Idle, Traffic{}
		d.shareOff()
		d.log("Disconnected", false)
	})
}

func (d *Demo) StartSharing(mode, cable string) {
	d.change(func() {
		sh := &d.s.Share
		known := slices.ContainsFunc(sh.Cables, func(c Cable) bool { return c.ID == cable })
		if d.s.Stage != Connected || !sh.Possible || sh.Stage != ShareOff || !(mode == "wifi" || mode == "cable" && known) {
			return
		}
		sh.Stage, sh.Mode, sh.Cable = ShareStarting, mode, cable
		d.log("Starting to share with a console", false)
		d.share++
		go d.shareSteps(d.share)
	})
}

func (d *Demo) shareSteps(share int) {
	for _, step := range []func(){
		func() {
			sh := &d.s.Share
			sh.Stage = ShareOn
			if sh.Mode == "wifi" {
				sh.Name, sh.Password = "LAPTOP-HOME 5512", "8Gw4t2pq"
			}
			d.log("Sharing is on", false)
		},
		func() { d.s.Share.Devices = 1; d.log("A device joined", false) },
	} {
		time.Sleep(shareTime)
		d.change(func() {
			if d.share == share {
				step()
			}
		})
	}
}

func (d *Demo) StopSharing() {
	d.change(func() {
		if d.s.Share.Stage != ShareOn {
			return
		}
		d.share++
		d.s.Share.Stage = ShareStopping
		share := d.share
		time.AfterFunc(shareTime/2, func() {
			d.change(func() {
				if d.share == share {
					d.shareOff()
				}
			})
		})
	})
}

func (d *Demo) shareOff() {
	d.share++
	if d.s.Share.Stage != ShareOff {
		d.log("Sharing is off", false)
	}
	sh := &d.s.Share
	sh.Stage, sh.Name, sh.Password, sh.Devices = ShareOff, "", "", 0
}

func (d *Demo) SetSettings(s Settings) { d.change(func() { d.settings(s) }) }

// Show jumps to a situation, for trying the window.
func (d *Demo) Show(scene string) {
	d.change(func() {
		switch scene {
		case "first", "ready", "connected":
			d.work++
			d.away = false
			d.shareOff()
			d.s.Stage, d.s.Traffic, d.s.Problem, d.s.Offline = Idle, Traffic{}, NoProblem, false
			d.s.FirstTime, d.s.Saved, d.s.Nearby = scene == "first", scene != "first", scene != "first"
			if scene == "connected" {
				d.connected(false)
				for range delayHistory {
					d.tick()
				}
				d.s.Traffic.Seconds = 72 * 60
			}
		case "failed":
			d.work++
			d.shareOff()
			d.s.Stage, d.s.Traffic, d.s.Saved, d.s.FirstTime = Idle, Traffic{}, true, false
			// Every click shows the next problem.
			d.s.Problem, d.s.Details = nextProblem(d.s.Problem), ""
			d.s.Nearby = d.s.Problem != NotFound && d.s.Problem != NoWiFi
			if d.s.Problem == NoVPN {
				d.s.Details = "The network adapter could not be made."
			}
		case "update":
			d.s.Newer = "6.3.0"
		case "offline":
			d.s.Offline = d.s.Stage == Connected && !d.s.Offline
		case "away":
			d.away = true
			if d.s.Stage == Connected {
				d.work++
				d.s.Stage = NoAnswer
				d.log("The phone stopped answering. Trying again.", true)
			}
		case "back":
			d.away = false
			if d.s.Stage == NoAnswer {
				d.work++
				d.connected(true)
				d.log("Connected again", false)
			}
		}
	})
}

func nextProblem(p Problem) Problem {
	all := []Problem{NotFound, WrongPassword, NoPhone, NoWiFi, NoRights, NoVPN}
	return all[(slices.Index(all, p)+1)%len(all)]
}
