#!/usr/bin/env bash
# Generates the audio sync clips shipped inside the Nitrate Companion plugin
# (companion/Nitrate.Companion/TestClips/sync_*.mkv, served at /Nitrate/TestClips). A phone's camera
# and microphone time them while a Nitrate TV plays one (the phone's audio sync check, core AvSync):
# black, and every ~2 s from ~3 s a white flash with a 1 kHz beep in every channel starting on the
# same instant. Sound and picture are exactly together in the file, so whatever gap the phone
# measures is the TV's and receiver's own.
#
# Sound clips (each way the sound can leave the TV), all SDR at 23.976: stereo, 5.1 and 7.1 PCM
# (FLAC), Dolby Digital, Dolby Digital Plus, Dolby TrueHD, DTS. Picture clips (stereo PCM, so the
# sound is the stereo clip's): SDR at 59.94 and 50, HDR10, HLG, HDR10+ (tools/hdr10plus-sei.py writes its
# ST 2094-40 metadata on every picture, since this x265 is built without HDR10+), Dolby Vision 8.1 and
# Dolby Vision 7 (dual
# layer, MEL, one track as disc copies are: a 4K HDR10 base layer and a near-empty 1080p enhancement
# layer) at 23.976. Profile 7's RPU is dovi_tool's own MEL test RPU (assets/tests/mel_orig.bin, MIT;
# one frame) repeated for every frame, as tools/generate-dolby-vision-clips.sh does.
#
# Requires ffmpeg (libx264, libx265, libopus; its experimental DTS and TrueHD encoders), dovi_tool
# (https://github.com/quietvoid/dovi_tool) and its sources (DOVI_TOOL_SRC=..., else cloned), and
# mkvmerge (it writes the Dolby Vision configuration).
set -euo pipefail
OUT="$(cd "$(dirname "$0")/.." && pwd)/companion/Nitrate.Companion/TestClips"
DOVI_TOOL="${DOVI_TOOL:-$(command -v dovi_tool)}"
FONT="${FONT:-/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf}"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
mkdir -p "$OUT"
FF=(ffmpeg -hide_banner -loglevel error -y)
D=33        # seconds: 15 flashes
BEEP=0.06   # seconds of beep (a little longer than the flash)
HDR10_PARAMS="log-level=error:hdr10=1:repeat-headers=1:colorprim=bt2020:transfer=smpte2084:colormatrix=bt2020nc:master-display=G(13250,34500)B(7500,3000)R(34000,16000)WP(15635,16450)L(10000000,1):max-cll=1000,400"

# Timing per frame rate: rate, first flash frame, frames between flashes, frames lit, and the same in seconds.
timing() {
  case $1 in
    24) echo "24000/1001 72 48 2 3.003 2.002" ;;
    60) echo "60000/1001 180 120 5 3.003 2.002" ;;
    50) echo "50 150 100 4 3.0 2.0" ;;
  esac
}

# The picture: black with a white flash on the beat (and a quiet line saying what it is).
picture() { # rate first every lit [size]
  echo "color=c=black:size=${5:-1920x1080}:rate=$1:duration=$D,drawbox=x=0:y=0:w=iw:h=ih:color=white:t=fill:enable='gte(n\\,$2)*lt(mod(n-$2\\,$3)\\,$4)',drawtext=fontfile=$FONT:text='Nitrate audio sync check · point your phone here':fontcolor=0x606060:fontsize=h*0.03:x=(w-tw)/2:y=h*0.9"
}

# The sound: a beep in every channel on the beat, starting [early] seconds sooner, since some encoders
# delay the sound they make (AC-3 and E-AC-3 by 5 ms, DTS by 10.5 ms; checked at the end).
sound() { # layout start period early
  local n s exprs=() i
  case $1 in stereo) n=2 ;; 5.1) n=6 ;; 7.1) n=8 ;; esac
  s=$(echo "$2 - $4" | bc -l)
  for ((i = 0; i < n; i++)); do exprs+=("0.7*sin(2*PI*1000*t)*gte(t\\,$s)*lt(mod(t-$s\\,$3)\\,$BEEP)"); done
  local IFS='|'
  echo "aevalsrc=exprs=${exprs[*]}:s=48000:d=$D:c=$1"
}

# The speaker walk: the first beep in every channel, then one speaker at a time (front left, front
# right, centre, the surrounds; never the subwoofer's channel), so the phone can hear each one play.
walk() { # layout start period
  local order n i j exprs=()
  case $1 in 5.1) n=6; order=(0 1 2 - 3 4) ;; 7.1) n=8; order=(0 1 2 - 5 6 3 4) ;; esac
  local m=$((n - 1)) k="floor((t-$2)/$3)"
  for ((i = 0; i < n; i++)); do
    j=${order[$i]}
    local which="eq($k\\,0)"
    [[ $j != - ]] && which="($which+eq(mod($k-1\\,$m)\\,$j))"
    exprs+=("0.7*sin(2*PI*1000*t)*gte(t\\,$2)*lt(mod(t-$2\\,$3)\\,$BEEP)*$which")
  done
  local IFS='|'
  echo "aevalsrc=exprs=${exprs[*]}:s=48000:d=$D:c=$1"
}

walk_clip() { # file layout [early sound-codec-options...; FLAC on time by default]
  read -r rate first every lit start period <<<"$(timing 24)"
  local early=${3:-0} sound=("${@:4}")
  [[ ${#sound[@]} -gt 0 ]] || sound=(-c:a flac)
  # A lossy codec's beeps come out a few ms late (its encoder delay): they're written that much early, as sound_clip does.
  local at
  at=$(awk -v s="$start" -v e="$early" 'BEGIN { printf "%.4f", s - e }')
  "${FF[@]}" -f lavfi -i "$(picture "$rate" "$first" "$every" "$lit")" -f lavfi -i "$(walk "$2" "$at" "$period")" -map 0:v -map 1:a \
    -c:v libx264 -preset veryslow -crf 30 -pix_fmt yuv420p -x264-params keyint="$every" "${sound[@]}" -shortest "$OUT/$1"
}

# A sound clip: SDR at 23.976, the sound in the given layout and codec.
sound_clip() { # file layout early codec-args...
  local file=$1 layout=$2 early=$3; shift 3
  read -r rate first every lit start period <<<"$(timing 24)"
  "${FF[@]}" -f lavfi -i "$(picture "$rate" "$first" "$every" "$lit")" -f lavfi -i "$(sound "$layout" "$start" "$period" "$early")" -map 0:v -map 1:a \
    -c:v libx264 -preset veryslow -crf 30 -pix_fmt yuv420p -x264-params keyint="$every" "$@" -shortest "$OUT/$file"
}

# A picture clip: stereo PCM sound, the picture at another rate or range.
picture_clip() { # file fps kind(sdr|sdr4k|hdr10|hlg|hdr10plus|dovi|dovi7)
  local file=$1 fps=$2 kind=$3
  read -r rate first every lit start period <<<"$(timing "$fps")"
  local v; v=$(picture "$rate" "$first" "$every" "$lit")
  local a; a=$(sound stereo "$start" "$period" 0)
  case $kind in
    sdr)
      "${FF[@]}" -f lavfi -i "$v" -f lavfi -i "$a" -map 0:v -map 1:a \
        -c:v libx264 -preset veryslow -crf 30 -pix_fmt yuv420p -x264-params keyint="$every" -c:a flac -shortest "$OUT/$file" ;;
    sdr4k)
      # The 1080p reference's picture at 4K (HEVC, as 4K films are): TVs process 4K apart, and so may the box.
      "${FF[@]}" -f lavfi -i "$(picture "$rate" "$first" "$every" "$lit" 3840x2160)" -f lavfi -i "$a" -map 0:v -map 1:a \
        -c:v libx265 -preset medium -crf 32 -pix_fmt yuv420p -x265-params "log-level=error:repeat-headers=1:keyint=$every" -tag:v hvc1 -c:a flac -shortest "$OUT/$file" ;;
    hdr10)
      # Made as the HDR10+ clip is (the stream, then mkvmerge), without its dynamic metadata: with
      # FFmpeg's own Matroska writer a Fire TV showed no picture at all for it.
      "${FF[@]}" -f lavfi -i "$v" -c:v libx265 -preset slow -crf 30 -pix_fmt yuv420p10le -x265-params "$HDR10_PARAMS:keyint=$every" -f hevc "$WORK/h10only.hevc"
      "${FF[@]}" -f lavfi -i "$a" -c:a flac "$WORK/sound10.mka"
      mkvmerge -q -o "$OUT/$file" --default-duration "0:$rate"fps "$WORK/h10only.hevc" "$WORK/sound10.mka" ;;
    hlg)
      # HLG (broadcast HDR): many TVs switch to a picture mode of its own.
      "${FF[@]}" -f lavfi -i "$v" -f lavfi -i "$a" -map 0:v -map 1:a \
        -c:v libx265 -preset slow -crf 30 -pix_fmt yuv420p10le -color_primaries bt2020 -color_trc arib-std-b67 -colorspace bt2020nc \
        -x265-params "log-level=error:repeat-headers=1:colorprim=bt2020:transfer=arib-std-b67:colormatrix=bt2020nc:keyint=$every" -c:a flac -shortest "$OUT/$file" ;;
    hdr10plus)
      # HDR10 with HDR10+ dynamic metadata on every picture, then into MKV with the sound.
      "${FF[@]}" -f lavfi -i "$v" -c:v libx265 -preset slow -crf 30 -pix_fmt yuv420p10le -x265-params "$HDR10_PARAMS:keyint=$every" -f hevc "$WORK/h10.hevc"
      python3 -I "$(dirname "$0")/hdr10plus-sei.py" "$WORK/h10.hevc" "$WORK/h10p.hevc" >/dev/null
      "${FF[@]}" -f lavfi -i "$a" -c:a flac "$WORK/sound10p.mka"
      mkvmerge -q -o "$OUT/$file" --default-duration "0:$rate"fps "$WORK/h10p.hevc" "$WORK/sound10p.mka"
      local tagged; tagged=$(ffprobe -v error -select_streams v:0 -read_intervals "%+#5" -show_frames -show_entries frame_side_data=side_data_type -of csv=p=0 "$OUT/$file" | grep -c "2094-40" || true)
      [[ $tagged -ge 5 ]] || { echo "$file: no HDR10+ metadata on its first frames" >&2; exit 1; } ;;
    dovi7)
      # Dolby Vision 7 MEL: a 4K HDR10 base layer with the flashes, a flat 1080p enhancement layer
      # carrying the RPU, muxed into one track by dovi_tool, then into MKV by mkvmerge.
      local src="${DOVI_TOOL_SRC:-}"
      if [[ -z $src ]]; then src="$WORK/dovi_tool"; git clone -q --depth 1 https://github.com/quietvoid/dovi_tool.git "$src"; fi
      "${FF[@]}" -f lavfi -i "$(picture "$rate" "$first" "$every" "$lit" 3840x2160)" -c:v libx265 -preset medium -crf 32 -pix_fmt yuv420p10le \
        -x265-params "$HDR10_PARAMS:keyint=$every" -f hevc "$WORK/p7-bl.hevc"
      local frames; frames=$(ffprobe -v error -count_packets -select_streams v:0 -show_entries stream=nb_read_packets -of csv=p=0 "$WORK/p7-bl.hevc")
      "${FF[@]}" -f lavfi -i "color=c=0x808080:size=1920x1080:rate=$rate:duration=$D" -frames:v "$frames" -c:v libx265 -pix_fmt yuv420p10le -crf 51 \
        -x265-params "log-level=error:repeat-headers=1:keyint=$every" -f hevc "$WORK/p7-el.hevc"
      cat > "$WORK/p7-edit.json" <<JSON
{ "duplicate": [ { "source": 0, "offset": 1, "length": $((frames - 1)) } ], "active_area": { "crop": true } }
JSON
      "$DOVI_TOOL" editor -i "$src/assets/tests/mel_orig.bin" -j "$WORK/p7-edit.json" -o "$WORK/p7-mel.bin" >/dev/null
      "$DOVI_TOOL" inject-rpu -i "$WORK/p7-el.hevc" --rpu-in "$WORK/p7-mel.bin" -o "$WORK/p7-el-rpu.hevc" >/dev/null
      "$DOVI_TOOL" mux --bl "$WORK/p7-bl.hevc" --el "$WORK/p7-el-rpu.hevc" -o "$WORK/p7.hevc" >/dev/null
      "${FF[@]}" -f lavfi -i "$a" -c:a flac "$WORK/sound7.mka"
      mkvmerge -q -o "$OUT/$file" --default-duration "0:$rate"fps "$WORK/p7.hevc" "$WORK/sound7.mka"
      local conf; conf=$(ffprobe -v error -select_streams v:0 -show_entries stream_side_data=dv_profile,el_present_flag -of csv=p=0 "$OUT/$file")
      [[ $conf == 7,* || $conf == *7* ]] || { echo "$file: expected Dolby Vision profile 7, got [$conf]" >&2; exit 1; } ;;
  esac
}

# ONLY=<file> makes (and checks) just that clip.
want() { [[ -z ${ONLY:-} || $ONLY == "$1" ]]; }
want sync_pcm.mkv && sound_clip sync_pcm.mkv stereo 0 -c:a flac
want sync_pcm51.mkv && sound_clip sync_pcm51.mkv 5.1 0 -c:a flac
want sync_pcm71.mkv && sound_clip sync_pcm71.mkv 7.1 0 -c:a flac
want sync_walk51.mkv && walk_clip sync_walk51.mkv 5.1
want sync_walk71.mkv && walk_clip sync_walk71.mkv 7.1
# Opus 5.1, which Nitrate decodes itself on Android (MultichannelOpusRenderer).
want sync_walk51_opus.mkv && walk_clip sync_walk51_opus.mkv 5.1 0.007 -c:a libopus -b:a 256k
want sync_ac3.mkv && sound_clip sync_ac3.mkv 5.1 0.005 -c:a ac3 -b:a 448k
want sync_eac3.mkv && sound_clip sync_eac3.mkv 5.1 0.005 -c:a eac3 -b:a 640k
want sync_truehd.mkv && sound_clip sync_truehd.mkv 5.1 0 -c:a truehd -strict -2
want sync_dts.mkv && sound_clip sync_dts.mkv 5.1 0.0105 -c:a dca -strict -2 -b:a 1509k
want sync_60.mkv && picture_clip sync_60.mkv 60 sdr
want sync_50.mkv && picture_clip sync_50.mkv 50 sdr
want sync_2160.mkv && picture_clip sync_2160.mkv 24 sdr4k
want sync_hdr10.mkv && picture_clip sync_hdr10.mkv 24 hdr10
want sync_hdr10plus.mkv && picture_clip sync_hdr10plus.mkv 24 hdr10plus
want sync_hlg.mkv && picture_clip sync_hlg.mkv 24 hlg
want sync_dovi.mkv && picture_clip sync_dovi.mkv 24 dovi
want sync_dovi7.mkv && picture_clip sync_dovi7.mkv 24 dovi7

# Check: each beep (decoded, from the stream's own start) begins on its flash, within a millisecond;
# and each flash is where it should be.
check() { # file start period
  ffmpeg -hide_banner -loglevel error -i "$OUT/$1" -map 0:a -ac 1 -af aresample=async=1:first_pts=0 -ar 48000 -f f32le - | python3 -I -c '
import array, sys
start, period = float(sys.argv[2]), float(sys.argv[3])
a = array.array("f"); a.frombytes(sys.stdin.buffer.read())
on, quiet = [], 0
for i in range(0, len(a), 24):
    loud = max(abs(x) for x in a[i:i + 24]) > 0.2
    if loud and quiet > 40: on.append(i / 48000)
    quiet = 0 if loud else quiet + 1
off = [(t - (start + period * k)) * 1000 for k, t in enumerate(on)]
print(sys.argv[1], len(on), "beeps, off by", "%+.1f" % max(off, key=abs), "ms")
assert len(on) >= 15 and max(abs(o) for o in off) <= 1, off
' "$1" "$2" "$3"
  # The first bright frame (mean luma well above black) is the first flash.
  ffprobe -v error -f lavfi -i "movie=$OUT/$1,scale=192:108,signalstats" -show_entries frame=pts_time:frame_tags=lavfi.signalstats.YAVG -of csv=p=0 | python3 -I -c '
import sys
start = float(sys.argv[1])
lines = sys.stdin.read().splitlines()  # all of it, so the reader never stops early
t = next(float(p) for p, y in (l.strip().split(",")[:2] for l in lines if l.count(",") >= 1) if float(y) > 100)
assert abs(t - start) < 0.002, (t, start)
print("  first flash at", t)
' "$2"
}
for f in sync_pcm sync_pcm51 sync_pcm71 sync_walk51 sync_walk71 sync_walk51_opus sync_ac3 sync_eac3 sync_truehd sync_dts sync_2160 sync_hdr10 sync_hdr10plus sync_hlg sync_dovi sync_dovi7; do want "$f.mkv" && check "$f.mkv" 3.003 2.002; done
want sync_60.mkv && check sync_60.mkv 3.003 2.002
want sync_50.mkv && check sync_50.mkv 3.0 2.0
if want sync_dovi.mkv; then mkvinfo "$OUT/sync_dovi.mkv" 2>/dev/null | grep -i -m1 "dolby vision\|dvcC" || { echo "sync_dovi.mkv has no Dolby Vision configuration"; exit 1; }; fi
ls -la "$OUT"/sync_*
