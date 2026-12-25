package main

import (
	"cmp"
	"context"
	"errors"
	"net/http"
	"regexp"
	"strconv"
	"strings"
	"time"
)

const (
	releases  = "https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/releases/latest"
	downloads = "https://nestchao.github.io/Hotspot-Bypass-VPN-Unlimited-Hotspot/download/"
)

// version is this app's own, like "6.2.0". The packages get it when they are built.
var version string

var (
	numbers     = regexp.MustCompile(`^v?(\d{1,6}(?:\.\d{1,6}){1,3})(?:[^\d.]|$)`)
	releaseName = regexp.MustCompile(`^v?\d[\w.-]{0,30}$`)
)

// isNewer tells whether found is a higher version than own, and false when one is not a version.
func isNewer(found, own string) bool {
	a, b := numbers.FindStringSubmatch(found), numbers.FindStringSubmatch(own)
	if a == nil || b == nil {
		return false
	}
	x, y := strings.Split(a[1], "."), strings.Split(b[1], ".")
	for i := range max(len(x), len(y)) {
		var m, n int
		if i < len(x) {
			m, _ = strconv.Atoi(x[i])
		}
		if i < len(y) {
			n, _ = strconv.Atoi(y[i])
		}
		if c := cmp.Compare(m, n); c != 0 {
			return c > 0
		}
	}
	return false
}

// newest asks for the newest release, like "6.2.0". GitHub answers this address with the way to
// that release, so its name is known without loading a page. The request says nothing about the user.
func newest(ctx context.Context, address string) (string, error) {
	ctx, stop := context.WithTimeout(ctx, 10*time.Second)
	defer stop()
	q, err := http.NewRequestWithContext(ctx, http.MethodHead, address, nil)
	if err != nil {
		return "", err
	}
	q.Header.Set("User-Agent", "HotspotBypassVPN")
	q.Close = true // the way to the internet changes when the VPN starts
	client := http.Client{CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}
	r, err := client.Do(q)
	if err != nil {
		return "", err
	}
	r.Body.Close()
	_, release, _ := strings.Cut(r.Header.Get("Location"), "/releases/tag/")
	if !releaseName.MatchString(release) {
		return "", errors.New("no release in the answer: " + r.Status)
	}
	return strings.TrimPrefix(release, "v"), nil
}

// lookForUpdates asks once a day. When there is no answer it asks again after a while, and at
// once when online says that the phone's internet can be used.
func lookForUpdates(ctx context.Context, online <-chan struct{}, ask func(context.Context) (string, error), found func(string)) {
	const day = 24 * time.Hour
	wait := time.Minute
	for {
		pause := wait
		if release, err := ask(ctx); err == nil {
			found(release)
			pause, wait = day, time.Minute
		} else {
			wait = min(2*wait, time.Hour)
		}
		next := time.NewTimer(pause)
		for again := false; !again; {
			select {
			case <-ctx.Done():
				next.Stop()
				return
			case <-online:
				again = pause != day // otherwise the answer is known
			case <-next.C:
				again = true
			}
		}
		next.Stop()
	}
}

// Newer keeps a release that is higher than this app's version, for the page.
func (b *board) Newer(release string) {
	if isNewer(release, b.State().Version) {
		b.change(func() {
			if b.s.Newer != release {
				b.log("Version "+release+" is available", false)
			}
			b.s.Newer = release
		})
	}
}
