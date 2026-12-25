package main

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"testing"
	"testing/synctest"
	"time"
)

func TestIsNewer(t *testing.T) {
	for _, c := range [][2]string{{"6.2.0", "6.1.3"}, {"v6.10.0", "6.9.9"}, {"7.0", "6.9.9"}, {"6.1.3.1", "6.1.3"}, {"10.0.0", "9.0.0"}} {
		if !isNewer(c[0], c[1]) || isNewer(c[1], c[0]) {
			t.Errorf("%s should be newer than %s", c[0], c[1])
		}
	}
	for _, c := range [][2]string{{"v6.1.3", "6.1.3"}, {"6.1", "6.1.0"}, {"", "6.1.3"}, {"newest", "6.1.3"}, {"6", "5.0.0"}, {"9.0.0", ""}, {"99999999999.0", "6.1.3"}, {"<b>9.0</b>", "6.1.3"}} {
		if isNewer(c[0], c[1]) {
			t.Errorf("%q is not newer than %q", c[0], c[1])
		}
	}
}

func TestNewest(t *testing.T) {
	var location string
	s := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodHead || r.UserAgent() != "HotspotBypassVPN" {
			t.Errorf("asked with %s as %q", r.Method, r.UserAgent())
		}
		if location != "" {
			w.Header().Set("Location", location)
			w.WriteHeader(http.StatusFound)
		}
	}))
	defer s.Close()
	for _, c := range [][2]string{
		{"https://github.com/a/b/releases/tag/v6.2.0", "6.2.0"}, {"", ""}, {"https://github.com/login", ""}, {"http://portal/releases/tag/<b>9.0</b>", ""},
	} {
		location = c[0]
		if got, err := newest(t.Context(), s.URL); got != c[1] || (err == nil) != (c[1] != "") {
			t.Errorf("%q: %q, %v", c[0], got, err)
		}
	}
}

func TestLookForUpdates(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		ctx, stop := context.WithCancel(t.Context())
		online := make(chan struct{}, 1)
		start, works := time.Now(), false
		var asked []time.Duration
		var found []string
		go lookForUpdates(ctx, online, func(context.Context) (string, error) {
			asked = append(asked, time.Since(start))
			if !works {
				return "", errors.New("offline")
			}
			return "6.2.0", nil
		}, func(v string) { found = append(found, v) })

		time.Sleep(4 * time.Minute) // asks at 0, 1 and 3 minutes
		works = true
		online <- struct{}{} // connected to the phone
		synctest.Wait()
		online <- struct{}{} // once more: nothing new to ask
		time.Sleep(25 * time.Hour)
		stop()
		synctest.Wait()
		want := []time.Duration{0, time.Minute, 3 * time.Minute, 4 * time.Minute, 24*time.Hour + 4*time.Minute}
		if len(asked) != len(want) || len(found) != 2 {
			t.Fatalf("asked at %v, found %v", asked, found)
		}
		for i := range want {
			if asked[i] != want[i] {
				t.Errorf("asked at %v instead of %v", asked[i], want[i])
			}
		}
	})
}

func TestNewer(t *testing.T) {
	b := &board{}
	b.s.Version = "6.2.0"
	for _, c := range [][2]string{{"6.1.3", ""}, {"6.2.0", ""}, {"6.3.0", "6.3.0"}, {"6.3.0", "6.3.0"}} {
		if b.Newer(c[0]); b.State().Newer != c[1] {
			t.Errorf("after %s: %q", c[0], b.State().Newer)
		}
	}
	if n := len(b.State().Log); n != 1 {
		t.Errorf("%d entries in the log", n)
	}
}
