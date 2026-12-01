#!/usr/bin/env bash
# Generates the "does it look right?" clips shipped inside the Nitrate Companion plugin
# (companion/Nitrate.Companion/TestClips/look_*, served at /Nitrate/TestClips, kind Look): the TV &
# receiver check plays each and asks what the person sees.
#
#   look_blacklevel.mkv  Black level: on black (limited-range video level 16), five numbered bars
#                        just above black (20, 22, 25, 30, 40) and one marked × below it (8). A box
#                        and TV that agree on the colour range show all five and not the ×; crushed
#                        blacks lose the first bars, washed-out blacks show the ×.
#
# 20 s, 1920x1080, 23.976 fps, H.264 limited range (BT.709), silent stereo AAC. Each bar's level is
# checked in the decoded clip. Requires ffmpeg with libx264. ONLY=<file> makes one.
set -euo pipefail
OUT="$(cd "$(dirname "$0")/.." && pwd)/companion/Nitrate.Companion/TestClips"
FONT="${FONT:-/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf}"
FF=(ffmpeg -hide_banner -loglevel error -y)
mkdir -p "$OUT"
want() { [[ -z ${ONLY:-} || $ONLY == "$1" ]]; }

# Bar n's left edge: six bars 240 px wide, 60 px apart, from x = 90.
LEVELS=(20 22 25 30 40 8)
LABELS=(1 2 3 4 5 ×)
bars() {
  local expr="16" i
  for i in 5 4 3 2 1 0; do expr="if(between(X\\,$((90 + i * 300))\\,$((329 + i * 300)))*between(Y\\,380\\,779)\\,${LEVELS[$i]}\\,$expr)"; done
  echo "$expr"
}
labels() {
  local out="" i
  for i in 0 1 2 3 4 5; do out+=",drawtext=fontfile=$FONT:text='${LABELS[$i]}':fontcolor=0x8c8c8c:fontsize=72:x=$((90 + i * 300 + 120))-tw/2:y=270"; done
  echo "$out"
}

if want look_blacklevel.mkv; then
  "${FF[@]}" -f lavfi -i "color=c=black:size=1920x1080:rate=24000/1001:duration=20,format=yuv420p,geq=lum='$(bars)':cb=128:cr=128$(labels),drawtext=fontfile=$FONT:text='Nitrate black level check · five numbered bars, no ×':fontcolor=0x8c8c8c:fontsize=40:x=(w-tw)/2:y=900" \
    -f lavfi -i "anullsrc=channel_layout=stereo:sample_rate=48000" -t 20 \
    -c:v libx264 -preset slow -crf 6 -pix_fmt yuv420p -x264-params "keyint=48" \
    -color_range tv -colorspace bt709 -color_primaries bt709 -color_trc bt709 -c:a aac -b:a 64k -shortest "$OUT/look_blacklevel.mkv"
  # Each bar's level, decoded: within one of what was drawn (the encoder may round a little).
  ffmpeg -hide_banner -loglevel error -i "$OUT/look_blacklevel.mkv" -frames:v 1 -vf "extractplanes=y" -f rawvideo - | python3 -I -c '
import sys
y = sys.stdin.buffer.read()
w = 1920
def at(x, yy): return y[yy * w + x]
levels = [20, 22, 25, 30, 40, 8]
for i, want in enumerate(levels):
    got = at(90 + i * 300 + 120, 580)
    assert abs(got - want) <= 1, (i, got, want)
assert abs(at(40, 580) - 16) <= 1, at(40, 580)
print("look_blacklevel.mkv levels", [at(90 + i * 300 + 120, 580) for i in range(6)], "black", at(40, 580))
'
fi
ls -la "$OUT"/look_*
