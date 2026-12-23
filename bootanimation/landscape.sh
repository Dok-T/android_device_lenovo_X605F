#!/bin/bash
# landscape.sh <in.zip> <out.zip> <mogrify>: turn a boot animation by 90 degrees clockwise
set -euo pipefail
in=$(realpath "$1")
out=$(realpath -m "$2")
mogrify=$3
case $mogrify in */*) mogrify=$(realpath "$mogrify") ;; esac

dir=$(dirname "$out")/work
rm -rf "$dir" "$out"
mkdir -p "$dir"
cd "$dir"
unzip -q "$in"
"$mogrify" -rotate 90 +repage ./*/*.png
# First line of desc.txt: width height rate
sed -i '1s/^\([0-9]*\) \([0-9]*\) /\2 \1 /' desc.txt
# bootanimation reads stored files only
zip -qr0 "$out" .
cd /
rm -rf "$dir"
