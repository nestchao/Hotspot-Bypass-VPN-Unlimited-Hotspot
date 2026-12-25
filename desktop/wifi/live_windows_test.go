package wifi

import (
	"os"
	"slices"
	"testing"
	"time"
)

// TestLook only reads what Windows sees; it changes no connection.
func TestLook(t *testing.T) {
	if os.Getenv("HBV_LIVE") == "" {
		t.Skip("only with HBV_LIVE=1")
	}
	w, err := Open()
	if err != nil {
		t.Fatal(err)
	}
	defer w.Close()
	w.Look(true)
	time.Sleep(4 * time.Second)
	l := w.Look(false)
	t.Logf("on a network: %v, %d in reach, unsure: %v", l.Current != "", len(l.Names), l.Unsure)
	for _, n := range l.Names {
		if len(n) > len(Phones) && n[:len(Phones)] == Phones {
			t.Logf("%s, known: %v", n, w.Knows(n))
		}
	}
	if l.Current == "" || !w.Knows(l.Current) || w.Knows("hbv-no-such-network") || !l.Unsure && !slices.Contains(l.Names, l.Current) {
		t.Error("that is not right")
	}
}
