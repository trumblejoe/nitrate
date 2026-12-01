#!/usr/bin/env bash
# Generates the "does it look right?" clips shipped inside the Nitrate Companion plugin
# (companion/Nitrate.Companion/TestClips/look_*, served at /Nitrate/TestClips, kind Look): the TV &
# receiver check plays each and asks what the person sees.
#
#   look_blacklevel.mkv  Black level: on black (limited-range video level 16), five numbered bars
#                        just above black (20, 22, 25, 30, 40) and one marked × below it (8). A box
#                        and TV that agree on the colour range show all five and not the ×; crushed
#                        blacks lose the first bars, washed-out blacks show the ×.
#   look_grain.mkv       AV1 film grain: clean grey (and a band from dark to light) whose grain isn't
#                        in the pictures but carried as AV1 film grain parameters for the decoder to
#                        draw, as AV1 films (streaming services' included) carry it. A decoder that
#                        draws it shows fine moving grain; one that leaves it out, a flat grey.
#
# 20 s, 1920x1080, 23.976 fps, limited range (BT.709), silent stereo (AAC; the grain clip Opus).
# Each bar's level is checked in the decoded clip; the grain clip is checked decoded with and
# without its grain. Requires ffmpeg with libx264 and libaom, and mkvmerge. ONLY=<file> makes one.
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
  "${FF[@]}" -f lavfi -i "color=c=black:size=1920x1080:rate=24000/1001:duration=20,format=yuv420p,geq=lum='$(bars)':cb=128:cr=128$(labels),drawtext=fontfile=$FONT:text='Nitrate black level check · bars 1 to 5 show, nothing under ×':fontcolor=0x8c8c8c:fontsize=40:x=(w-tw)/2:y=900" \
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
if want look_grain.mkv; then
  WORK="$(mktemp -d)"
  trap 'rm -rf "$WORK"' EXIT
  # The grain, in libaom's film grain table format: plain (no pattern), luma only, about 10 code
  # values strong at every brightness: clearly film-like on a TV. The pictures themselves are clean.
  cat > "$WORK/grain.tbl" <<'TBL'
filmgrn1
E 0 9223372036854775807 1 7391 1
	p 0 6 0 8 0 1 128 192 256 128 192 256
	sY 2  0 80 255 80
	sCb 0
	sCr 0
	cY
	cCb 0
	cCr 0
TBL
  # Clean grey with a band from dark to light, so the grain shows at every level.
  "${FF[@]}" -f lavfi -i "color=c=0x808080:size=1920x1080:rate=24000/1001:duration=20,format=yuv420p,geq=lum='if(between(Y\\,120\\,359)\\,32+X*192/1920\\,128)':cb=128:cr=128,drawtext=fontfile=$FONT:text='Nitrate film grain check · fine moving grain, not flat grey':fontcolor=0xd0d0d0:fontsize=40:x=(w-tw)/2:y=900" \
    -c:v libaom-av1 -cpu-used 6 -row-mt 1 -crf 24 -g 48 -aom-params "film-grain-table=$WORK/grain.tbl" -pix_fmt yuv420p \
    -color_range tv -colorspace bt709 -color_primaries bt709 -color_trc bt709 -f ivf "$WORK/grain.ivf"
  "${FF[@]}" -f lavfi -i "anullsrc=channel_layout=stereo:sample_rate=48000" -t 20 -c:a libopus -b:a 32k "$WORK/silence.mka"
  mkvmerge -q -o "$OUT/look_grain.mkv" "$WORK/grain.ivf" "$WORK/silence.mka"
  # The grain travels as parameters only: drawn by the decoder (FFmpeg's does by default), the
  # grey varies; left out (exported instead of drawn), it's flat.
  python3 -I - "$OUT/look_grain.mkv" <<'PY'
import subprocess, sys
f = sys.argv[1]
def spread(extra):
    raw = subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", *extra, "-i", f, "-ss", "5", "-frames:v", "1",
                          "-vf", "crop=800:300:560:500,extractplanes=y", "-f", "rawvideo", "-"], capture_output=True, check=True).stdout
    mean = sum(raw) / len(raw)
    return (sum((v - mean) ** 2 for v in raw) / len(raw)) ** 0.5
drawn, left_out = spread([]), spread(["-export_side_data", "film_grain"])
assert drawn > 6 and left_out < 1, (drawn, left_out)
print(f"look_grain.mkv grain spread {drawn:.1f} drawn, {left_out:.1f} left out")
PY
fi
ls -la "$OUT"/look_*
