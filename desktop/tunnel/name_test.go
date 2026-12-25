package tunnel

import (
	"io"
	"net"
	"net/netip"
	"strings"
	"testing"
	"time"
)

// nameTaker is the start of the phone's proxy. It returns what came after its answer.
func nameTaker(t *testing.T, method byte) (*Phone, chan string) {
	l, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { l.Close() })
	got := make(chan string, 1)
	go func() {
		c, err := l.Accept()
		if err != nil {
			return
		}
		defer c.Close()
		c.SetDeadline(time.Now().Add(3 * time.Second))
		head := make([]byte, 4)
		io.ReadFull(c, head)
		c.Write([]byte{5, method})
		if method != methodName {
			rest, _ := io.ReadAll(c)
			got <- string(head) + string(rest)
			return
		}
		length := make([]byte, 1)
		io.ReadFull(c, length)
		name := make([]byte, length[0])
		io.ReadFull(c, name)
		c.Write([]byte{0})
		got <- string(name)
	}()
	return NewPhone(netip.MustParseAddrPort(l.Addr().String())), got
}

func TestIntroduce(t *testing.T) {
	p, got := nameTaker(t, methodName)
	p.Name = "Mia's laptop"
	if err := p.introduce(); err != nil || <-got != p.Name {
		t.Fatal("the name did not arrive", err)
	}
	p, got = nameTaker(t, methodName)
	p.Name = strings.Repeat("平", 40)
	if err := p.introduce(); err != nil || <-got != strings.Repeat("平", 20) {
		t.Fatal("a long name was not cut between two letters", err)
	}
	// An older phone app: the name must stay here.
	p, got = nameTaker(t, 0)
	p.Name = "Mia's laptop"
	if err := p.introduce(); err != nil || <-got != "\x05\x02\x00\x80" {
		t.Fatal("something was sent to an older app", err)
	}
}
