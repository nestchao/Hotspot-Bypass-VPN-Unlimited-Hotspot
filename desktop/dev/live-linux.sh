#!/bin/sh
# Tries the real Linux VPN as root, in two networks of its own, so the computer's own network
# does not change:   dev/live-linux.sh <folder with tunnel.test and hotspot-bypass-net> [user]
set -e
test "$(id -u)" = 0
work=$(mktemp -d); cp "$1/tunnel.test" "$1/hotspot-bypass-net" "$work"; chmod 755 "$work" "$work"/*; cd "$work"
end() { for n in hbvphone hbvlaptop; do ip netns pids $n | xargs -r kill 2>/dev/null; ip netns del $n; done; rm -rf "$work"; }
trap end EXIT
ip netns add hbvphone; ip netns add hbvlaptop
ip link add hbva netns hbvphone type veth peer name hbvb netns hbvlaptop
# Names are not looked up in a network of its own, so the helper must not find resolvectl there:
# it would change the computer's real DNS settings.
mkdir only; for command in ip setpriv; do ln -s "$(command -v $command)" only/; done
phone="ip netns exec hbvphone"; laptop="ip netns exec hbvlaptop env PATH=$work/only"
$phone ip addr add 192.168.49.1/24 dev hbva; $phone ip link set hbva up; $phone ip link set lo up
$laptop ip addr add 192.168.49.20/24 dev hbvb; $laptop ip link set hbvb up; $laptop ip link set lo up
run="./tunnel.test -test.run TestLive -test.v"
HBV_LIVE=phone $phone $run >/dev/null 2>&1 &
sleep 1.5
echo "== as root, with the helper"; HBV_LIVE=root $laptop $run
echo "== after a crash the helper cleans up"
HBV_LIVE=crash $laptop $run || true
sleep 1; if $laptop ip link show hbvpn0 2>/dev/null; then echo "WRONG: the device is still there"; exit 1; else echo gone; fi
if [ -n "$2" ]; then
  echo "== as $2, with a device that the helper made"
  mkfifo hold; $laptop ./hotspot-bypass-net "$(id -u "$2")" 8.8.8.8 < hold & exec 3> hold; sleep 1
  HBV_LIVE=user $laptop setpriv --reuid "$2" --regid "$2" --clear-groups $run
  exec 3>&-; sleep .5
fi
