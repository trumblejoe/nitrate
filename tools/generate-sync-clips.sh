#!/usr/bin/env bash
# Generates the audio sync clips shipped inside the Nitrate Companion plugin
# (companion/Nitrate.Companion/TestClips/sync_*.mkv, served at /Nitrate/TestClips), one per sound
# format. A phone's camera and microphone time them while a Nitrate TV plays one (the phone's audio
# sync check): black, and every 2.002 s (48 frames at 23.976) from 3.003 s a white frame pair with a
# 1 kHz beep in every channel starting on the same instant. Sound and picture are exactly together
# in the file, so whatever gap the phone measures is the TV's and receiver's own.
#
# Requires ffmpeg (libx264; its experimental DTS and TrueHD encoders).
set -euo pipefail
OUT="$(cd "$(dirname "$0")/.." && pwd)/companion/Nitrate.Companion/TestClips"
mkdir -p "$OUT"
FF=(ffmpeg -hide_banner -loglevel error -y)
D=33        # seconds: 15 flashes
FPS=24000/1001
FIRST=72    # first flash frame (3.003 s)
EVERY=48    # frames between flashes (2.002 s)
START=3.003
PERIOD=2.002
BEEP=0.06   # seconds of beep (a little longer than the two white frames)
FONT="${FONT:-/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf}"

video="color=c=black:size=1920x1080:rate=$FPS:duration=$D,drawbox=x=0:y=0:w=iw:h=ih:color=white:t=fill:enable='gte(n\\,$FIRST)*lt(mod(n-$FIRST\\,$EVERY)\\,2)',drawtext=fontfile=$FONT:text='Nitrate audio sync check · point your phone here':fontcolor=0x606060:fontsize=h*0.03:x=(w-tw)/2:y=h*0.9"
# The beep, starting [early] seconds before the flash: some encoders delay the sound they make
# (AC-3 and E-AC-3 by 5 ms, DTS by 10.5 ms, measured below), so theirs starts that much sooner.
tone() { local s; s=$(echo "$START - $1" | bc -l); echo "0.7*sin(2*PI*1000*t)*gte(t\\,$s)*lt(mod(t-$s\\,$PERIOD)\\,$BEEP)"; }

clip() { # file layout early codec-args...
  local file=$1 layout=$2 early=$3; shift 3
  local tone; tone=$(tone "$early")
  local n; n=$( [[ $layout == stereo ]] && echo 2 || echo 6 )
  local exprs=() i
  for ((i = 0; i < n; i++)); do exprs+=("$tone"); done
  local IFS='|'
  local audio="aevalsrc=exprs=${exprs[*]}:s=48000:d=$D:c=$layout"
  unset IFS
  "${FF[@]}" -f lavfi -i "$video" -f lavfi -i "$audio" -map 0:v -map 1:a \
    -c:v libx264 -preset veryslow -crf 30 -pix_fmt yuv420p -x264-params keyint=48 "$@" -shortest "$OUT/$file"
}
clip sync_pcm.mkv stereo 0 -c:a flac
clip sync_ac3.mkv 5.1 0.005 -c:a ac3 -b:a 448k
clip sync_eac3.mkv 5.1 0.005 -c:a eac3 -b:a 640k
clip sync_truehd.mkv 5.1 0 -c:a truehd -strict -2
clip sync_dts.mkv 5.1 0.0105 -c:a dca -strict -2 -b:a 1509k

# Check: each beep (decoded, from the stream's own start) begins on its flash, within a millisecond.
for f in sync_pcm sync_ac3 sync_eac3 sync_truehd sync_dts; do
  ffmpeg -hide_banner -loglevel error -i "$OUT/$f.mkv" -map 0:a -ac 1 -af aresample=async=1:first_pts=0 -ar 48000 -f f32le - | python3 -I -c '
import array, sys
a = array.array("f"); a.frombytes(sys.stdin.buffer.read())
on, quiet = [], 0
for i in range(0, len(a), 24):
    loud = max(abs(x) for x in a[i:i + 24]) > 0.2
    if loud and quiet > 40: on.append(i / 48000)
    quiet = 0 if loud else quiet + 1
off = [(t - (3.003 + 2.002 * k)) * 1000 for k, t in enumerate(on)]
print(sys.argv[1], len(on), "beeps, off by", "%+.1f" % max(off, key=abs), "ms")
assert len(on) == 15 and max(abs(o) for o in off) <= 1, off
' "$f"
done
ls -la "$OUT"/sync_*
