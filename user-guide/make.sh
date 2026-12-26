#!/usr/bin/env bash
# Makes every guide video and picture again and puts them where the apps and the website use them.
#   ./make.sh          everything (about 2 minutes)      ./make.sh place     only copy what is in out/
set -euo pipefail
cd "$(dirname "$0")"
if [ "${1:-}" != place ]; then
  printf '%s\n' "phone en tall" "laptop en tall" "phone en wide" "laptop en wide" "phone zh wide" "laptop zh wide" | xargs -P 3 -L 1 node render.mjs
fi
web=../website/public/howto raw=../app/src/main/res/raw pic=../app/src/main/res/drawable-nodpi
mkdir -p $web $raw $pic
webp() { ffmpeg -y -loglevel error -i "$1" ${3:+-vf "$3"} -c:v libwebp -quality 82 -frames:v 1 "$2" < /dev/null; }
for g in phone laptop; do
  cp out/$g-en-tall.mp4 $raw/guide_$g.mp4
  for l in en zh; do
    cp out/$g-$l-wide.mp4 $web/$g-$l.mp4
    for n in 1 2 3 4 5 6; do webp out/$g-$l-wide-$n.png $web/$g-$l-$n.webp; done
  done
  # The app writes its own text next to the picture, so it only needs the device.
  for n in 1 2 3 4 5 6; do
    if [ $g = laptop ] && [ $n -le 2 ]; then continue; fi   # the same two steps as for a phone
    if [ $g = laptop ]; then crop=crop=720:700:0:255; else crop=crop=400:750:160:208; fi
    webp out/$g-en-tall-$n.png $pic/guide_${g}_$n.webp "$crop"
  done
done
# The laptop app shows its own part. It draws that part's window itself: see app() in stage.js.
# As WebM, which the Linux AppImage can play with free parts only.
ffmpeg -v error -y -i $web/laptop-en.mp4 -an -c:v libvpx-vp9 -crf 36 -b:v 0 -row-mt 1 -cpu-used 2 ../desktop/frontend/howto/laptop.webm
cp $web/laptop-en-4.webp ../desktop/frontend/howto/laptop.webp
