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
#
# The phone-watched clips (kind Look too): the TV check plays them only while a phone watches it,
# whose camera measures them (core playback/PhoneWatch.kt, which keeps the same timings as
# constants: change both together). Full screen, nothing changing faster than about once a second
# (photosensitivity), small (a high CRF: flat pictures). Requires libx265 as well.
#
#   look_peaks_hdr10.mp4  HDR highlights, HDR10 (PQ, BT.2020, 10-bit HEVC, mastering metadata as
#                         hdr10.mp4): 0-3 s the peak grey (the phone's camera settles and holds its
#                         exposure on it), then 1.5 s reference white (100 nits, PQ code 509) and
#                         1.5 s peak (1000 nits, 723) in turn to 20 s (PhoneWatch.PEAKS_*). Shown in
#                         HDR, the peak is several times brighter; tone-mapped or as SDR, nearly alike.
#   look_peaks_hlg.mp4    The same in HLG: 100 nits (616) and 1000 nits (940) on a 1000-nit display.
#   look_black_steps.mkv  Black steps (SDR, limited range): 0-3 s level 30 (the camera settles on the
#                         dark), 3-4 s white (the phone finds the TV), then 16, 20, 22, 25, 30, 40,
#                         16, 8, 16, 1.5 s each, to 18 s (PhoneWatch.BLACK_*). Its label shows only
#                         while the camera settles, so it's never measured.
#   look_cadence.mkv      Film motion (SDR): a white bar 320 px wide stepping 40 px a picture across
#                         mid-grey, 23.976 pictures a second for 20 s: the phone's camera times how
#                         long each picture stays (even: the display matched; 33/50 ms in turn: 3:2).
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

# The phone-watched clips' timings: PhoneWatch.PEAKS_SETTLE_MS, PEAKS_STEP_MS; BLACK_SETTLE_MS,
# BLACK_WHITE_MS, BLACK_STEP_MS, BLACK_LEVELS; FILM_FRAME_MS.
PEAKS_SETTLE=3
PEAKS_STEP=1.5
BLACK_SETTLE=3
BLACK_WHITE=1
BLACK_STEP=1.5
BLACK_LEVELS=(16 20 22 25 30 40 16 8 16)
HDR10_PARAMS="log-level=error:hdr10=1:repeat-headers=1:keyint=48:colorprim=bt2020:transfer=smpte2084:colormatrix=bt2020nc:master-display=G(13250,34500)B(7500,3000)R(34000,16000)WP(15635,16450)L(10000000,1):max-cll=1000,400"
HLG_PARAMS="log-level=error:repeat-headers=1:keyint=48:colorprim=bt2020:transfer=arib-std-b67:colormatrix=bt2020nc"

# One 10-bit grey filling the screen: the peak first, then reference and peak in turn.
peaks() { # ref peak label
  echo "color=c=black:size=1920x1080:rate=24000/1001:duration=20,format=yuv420p10le,geq=lum='if(lt(T\\,$PEAKS_SETTLE)\\,$2\\,if(lt(mod(T-$PEAKS_SETTLE\\,2*$PEAKS_STEP)\\,$PEAKS_STEP)\\,$1\\,$2))':cb=512:cr=512,drawtext=fontfile=$FONT:text='$3':fontcolor=0x404040:fontsize=34:x=(w-tw)/2:y=h-90"
}
# Each grey, decoded (10-bit): within two of what was drawn, at a moment of each.
check_peaks() { # file ref peak
  python3 -I - "$OUT/$1" "$2" "$3" <<'PY2'
import subprocess, sys, struct
f, ref, peak = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
def at(t):
    raw = subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-ss", str(t), "-i", f, "-frames:v", "1",
                          "-vf", "extractplanes=y", "-pix_fmt", "gray10le", "-f", "rawvideo", "-"], capture_output=True, check=True).stdout
    return struct.unpack_from("<H", raw, (540 * 1920 + 960) * 2)[0]
got = {t: at(t) for t in (1.0, 3.7, 5.2, 6.7, 19.0)}
want = {1.0: peak, 3.7: ref, 5.2: peak, 6.7: ref, 19.0: ref}
assert all(abs(got[t] - want[t]) <= 2 for t in got), (got, want)
print(f"{f.rsplit('/', 1)[-1]} greys {sorted(set(got.values()))}")
PY2
}
if want look_peaks_hdr10.mp4; then
  "${FF[@]}" -f lavfi -i "$(peaks 509 723 'Nitrate HDR highlights · HDR10 · your phone measures the two greys')" \
    -c:v libx265 -pix_fmt yuv420p10le -crf 30 -tag:v hvc1 -color_range tv -color_primaries bt2020 -color_trc smpte2084 -colorspace bt2020nc \
    -x265-params "$HDR10_PARAMS" -an "$OUT/look_peaks_hdr10.mp4"
  check_peaks look_peaks_hdr10.mp4 509 723
fi
if want look_peaks_hlg.mp4; then
  "${FF[@]}" -f lavfi -i "$(peaks 616 940 'Nitrate HDR highlights · HLG · your phone measures the two greys')" \
    -c:v libx265 -pix_fmt yuv420p10le -crf 30 -tag:v hvc1 -color_range tv -color_primaries bt2020 -color_trc arib-std-b67 -colorspace bt2020nc \
    -x265-params "$HLG_PARAMS" -an "$OUT/look_peaks_hlg.mp4"
  check_peaks look_peaks_hlg.mp4 616 940
fi
if want look_black_steps.mkv; then
  # The level at time T: the settle, the white, then each step (the last one held to the end).
  expr="${BLACK_LEVELS[-1]}"
  for ((i = ${#BLACK_LEVELS[@]} - 2; i >= 0; i--)); do
    expr="if(lt(T\\,$(echo "$BLACK_SETTLE + $BLACK_WHITE + ($i + 1) * $BLACK_STEP" | bc))\\,${BLACK_LEVELS[$i]}\\,$expr)"
  done
  expr="if(lt(T\\,$BLACK_SETTLE)\\,30\\,if(lt(T\\,$((BLACK_SETTLE + BLACK_WHITE)))\\,235\\,$expr))"
  "${FF[@]}" -f lavfi -i "color=c=black:size=1920x1080:rate=24000/1001:duration=18,format=yuv420p,geq=lum='$expr':cb=128:cr=128,drawtext=fontfile=$FONT:text='Nitrate black steps · your phone measures each one':fontcolor=0x8c8c8c:fontsize=40:x=(w-tw)/2:y=h-120:enable='lt(t\\,$BLACK_SETTLE)'" \
    -f lavfi -i "anullsrc=channel_layout=stereo:sample_rate=48000" -t 18 \
    -c:v libx264 -preset slow -crf 18 -pix_fmt yuv420p -x264-params "keyint=48" \
    -color_range tv -colorspace bt709 -color_primaries bt709 -color_trc bt709 -c:a aac -b:a 64k -shortest "$OUT/look_black_steps.mkv"
  # Each step's level, decoded, in the middle of its time: within one of what was drawn.
  python3 -I - "$OUT/look_black_steps.mkv" "$BLACK_SETTLE" "$BLACK_WHITE" "$BLACK_STEP" "${BLACK_LEVELS[@]}" <<'PY2'
import subprocess, sys
f, settle, white, step = sys.argv[1], float(sys.argv[2]), float(sys.argv[3]), float(sys.argv[4])
levels = [int(v) for v in sys.argv[5:]]
def at(t):
    raw = subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-ss", str(t), "-i", f, "-frames:v", "1",
                          "-vf", "extractplanes=y", "-f", "rawvideo", "-"], capture_output=True, check=True).stdout
    return raw[540 * 1920 + 960]
assert abs(at(settle / 2) - 30) <= 1 and abs(at(settle + white / 2) - 235) <= 1
got = [at(settle + white + (i + 0.5) * step) for i in range(len(levels))]
assert all(abs(g - w) <= 1 for g, w in zip(got, levels)), (got, levels)
print("look_black_steps.mkv steps", got)
PY2
fi
if want look_cadence.mkv; then
  # A white bar (320 px) one step (40 px) further each picture, off the right edge and back in from the left.
  "${FF[@]}" -f lavfi -i "color=c=0x808080:size=1920x1080:rate=24000/1001:duration=20" -f lavfi -i "color=c=0xEBEBEB:size=320x1080:rate=24000/1001:duration=20" \
    -f lavfi -i "anullsrc=channel_layout=stereo:sample_rate=48000" \
    -filter_complex "[0:v][1:v]overlay=x='mod(n*40\\,2240)-320':y=0:eval=frame,drawtext=fontfile=$FONT:text='Nitrate film motion · 23.976 · your phone times each picture':fontcolor=0xd0d0d0:fontsize=34:x=(w-tw)/2:y=h-90,format=yuv420p[v]" \
    -map "[v]" -map 2:a -t 20 -c:v libx264 -preset slow -crf 30 -pix_fmt yuv420p -x264-params "keyint=48" \
    -color_range tv -colorspace bt709 -color_primaries bt709 -color_trc bt709 -c:a aac -b:a 64k -shortest "$OUT/look_cadence.mkv"
  # Every picture differs from the one before (the bar moved), at 24000/1001.
  python3 -I - "$OUT/look_cadence.mkv" <<'PY2'
import subprocess, sys
f = sys.argv[1]
rate = subprocess.run(["ffprobe", "-v", "error", "-select_streams", "v:0", "-show_entries", "stream=r_frame_rate", "-of", "csv=p=0", f],
                      capture_output=True, check=True, text=True).stdout.strip()
assert rate == "24000/1001", rate
raw = subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-i", f, "-frames:v", "60", "-vf", "scale=96:54,format=yuv420p,extractplanes=y", "-f", "rawvideo", "-"],
                     capture_output=True, check=True).stdout
frames = [raw[i * 96 * 54:(i + 1) * 96 * 54] for i in range(60)]
moved = sum(1 for a, b in zip(frames, frames[1:]) if sum(abs(x - y) for x, y in zip(a, b)) > 200)
assert moved >= 58, moved
print(f"look_cadence.mkv {rate}, {moved} of 59 pictures moved")
PY2
fi
ls -la "$OUT"/look_*
