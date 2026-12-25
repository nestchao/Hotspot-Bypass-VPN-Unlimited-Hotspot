// Command helper is the only part of the Linux app that runs as root, through pkexec:
//
//	hotspot-bypass-net <uid> <dns>
//
// It makes the network device hbvpn0 for that user, sends all traffic and DNS questions to it
// and blocks IPv6, which the tunnel does not carry. Then it says "ready" and waits. When its
// input ends, because the app disconnects or is gone, it undoes everything.
package main

import (
	"errors"
	"fmt"
	"io"
	"net/netip"
	"os"
	"os/exec"
	"os/signal"
	"os/user"
	"strconv"
	"strings"
	"syscall"
)

const device = "hbvpn0"

func main() {
	os.Exit(run(os.Args[1:], os.Stdin, os.Stdout, os.Stderr))
}

func run(args []string, in io.Reader, out, problems io.Writer) int {
	fail := func(code int, err error) int {
		fmt.Fprintln(problems, "error:", err)
		return code
	}
	uid, dns, err := parse(args)
	if err != nil {
		return fail(2, err)
	}
	if os.Geteuid() != 0 {
		return fail(2, errors.New("this helper must run as root (use pkexec)"))
	}
	if err := allowed(uid, os.Getenv("PKEXEC_UID")); err != nil {
		return fail(2, err)
	}
	stop := make(chan os.Signal, 1)
	signal.Notify(stop, syscall.SIGTERM, syscall.SIGINT, syscall.SIGHUP)
	signal.Ignore(syscall.SIGPIPE) // nobody listens any more; still clean up
	defer down()
	if err := up(uid); err != nil {
		return fail(1, err)
	}
	if err := setDNS(dns); err != nil {
		fmt.Fprintf(out, "warning: DNS was not moved into the VPN, so lookups may bypass it (%v).\n", err)
	}
	fmt.Fprintln(out, "ready")
	ended := make(chan struct{})
	go func() { io.Copy(io.Discard, in); close(ended) }()
	select {
	case <-ended:
	case <-stop:
	}
	return 0
}

func parse(args []string) (uid uint32, dns netip.Addr, err error) {
	if len(args) != 2 {
		return 0, dns, errors.New("usage: hotspot-bypass-net <uid> <dns>")
	}
	n, err := strconv.ParseUint(args[0], 10, 32)
	if err != nil {
		return 0, dns, errors.New("the uid must be a number")
	}
	dns, err = netip.ParseAddr(args[1])
	if err != nil || !dns.Is4() || !dns.IsGlobalUnicast() {
		return 0, dns, fmt.Errorf("%q cannot be the DNS server", args[1])
	}
	return uint32(n), dns, nil
}

// allowed makes sure that the device goes to the user who asked, and to a real one.
func allowed(uid uint32, caller string) error {
	id := strconv.FormatUint(uint64(uid), 10)
	if caller != "" && caller != id {
		return errors.New("the uid is not the caller's")
	}
	_, err := user.LookupId(id)
	return err
}

func up(uid uint32) error {
	down() // what an earlier run that was killed has left behind
	for _, command := range upCommands(uid) {
		if err := do(command); err != nil {
			return err
		}
	}
	if !hasIPv6() {
		return nil
	}
	for _, command := range ipv6Commands("replace") {
		if err := do(command); err != nil {
			return err
		}
	}
	return nil
}

func upCommands(uid uint32) []string {
	return []string{
		fmt.Sprintf("ip tuntap add dev %s mode tun user %d", device, uid),
		"ip addr add 10.0.0.2/24 dev " + device,
		"ip link set " + device + " mtu 1400 up",
		// Two halves win against every default route.
		"ip route replace 0.0.0.0/1 dev " + device + " metric 1",
		"ip route replace 128.0.0.0/1 dev " + device + " metric 1",
	}
}

// ipv6Commands are about routes that fail at once, so that programs use IPv4 without waiting.
func ipv6Commands(what string) []string {
	return []string{
		"ip -6 route " + what + " unreachable ::/1 metric 1",
		"ip -6 route " + what + " unreachable 8000::/1 metric 1",
	}
}

func hasIPv6() bool {
	off, err := os.ReadFile("/proc/sys/net/ipv6/conf/all/disable_ipv6")
	return err == nil && strings.TrimSpace(string(off)) == "0"
}

func setDNS(dns netip.Addr) error {
	if err := do("resolvectl dns " + device + " " + dns.String()); err != nil {
		return err
	}
	return do("resolvectl domain " + device + " ~.")
}

func down() {
	for _, command := range ipv6Commands("del") {
		do(command)
	}
	if _, err := os.Stat("/sys/class/net/" + device); err == nil {
		do("resolvectl revert " + device)
		do("ip link delete " + device) // its routes go with it
	}
}

var do = func(command string) error {
	words := strings.Fields(command)
	output, err := exec.Command(words[0], words[1:]...).CombinedOutput()
	if text := strings.TrimSpace(string(output)); err != nil && text != "" {
		return fmt.Errorf("%s: %s", command, text)
	}
	if err != nil {
		return fmt.Errorf("%s: %w", command, err)
	}
	return nil
}
