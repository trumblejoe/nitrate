#!/usr/bin/env bash
# Generates the decoding clips shipped inside the Nitrate Companion plugin
# (companion/Nitrate.Companion/TestClips/decode_*, served at /Nitrate/TestClips, kind Decode): the
# TV & receiver check plays each as playback would (the device's decoders, then Nitrate's own) and
# records whether it played, on what decoder and how smoothly; the interlaced one also asks whether
# the moving bars' edges were smooth (a device that doesn't deinterlace shows combing).
#
# 10 s each, 1920x1080, a label and moving bars over grey, AAC stereo (except the MP2 one):
#   decode_av1.mkv          AV1 8-bit (SVT-AV1)
#   decode_vp9.mkv          VP9 8-bit (libvpx)
#   decode_h264_10bit.mkv   H.264 High 10 (Hi10P)
#   decode_h264_422.mkv     H.264 High 4:2:2
#   decode_interlaced.mkv   H.264 1080i, top field first, bars moving sideways
#   decode_mp2.ts           H.264 with MP2 sound in MPEG-TS, as TV recordings are
#
# Requires ffmpeg with libsvtav1, libvpx and libx264 (10-bit and 4:2:2). ONLY=<file> makes one.
set -euo pipefail
OUT="$(cd "$(dirname "$0")/.." && pwd)/companion/Nitrate.Companion/TestClips"
FONT="${FONT:-/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf}"
FF=(ffmpeg -hide_banner -loglevel error -y)
D=10
mkdir -p "$OUT"

# Grey, two white bars sweeping sideways (combing shows on their edges), and what the clip is.
picture() { # label rate
  # A colon ends drawtext's text (H.264 4:2:2 came out as "2"): each is escaped.
  local label=${1//:/\\:}
  echo "color=c=0x404040:size=1920x1080:rate=$2:duration=$D,drawbox=x='mod(t*700\\,1920)':y=0:w=80:h=ih:color=white:t=fill,drawbox=x='mod(t*700+960\\,1920)':y=0:w=80:h=ih:color=white:t=fill,drawtext=fontfile=$FONT:text='Nitrate decode check · $label':fontcolor=white:fontsize=h*0.05:x=(w-tw)/2:y=h*0.45"
}
tone() { echo "sine=frequency=440:sample_rate=48000:duration=$D"; }
want() { [[ -z ${ONLY:-} || $ONLY == "$1" ]]; }

want decode_av1.mkv && "${FF[@]}" -f lavfi -i "$(picture 'AV1' 24000/1001)" -f lavfi -i "$(tone)" \
  -c:v libsvtav1 -preset 8 -crf 45 -pix_fmt yuv420p -g 48 -c:a aac -b:a 96k -shortest "$OUT/decode_av1.mkv"
want decode_vp9.mkv && "${FF[@]}" -f lavfi -i "$(picture 'VP9' 24000/1001)" -f lavfi -i "$(tone)" \
  -c:v libvpx-vp9 -deadline realtime -cpu-used 8 -b:v 1500k -pix_fmt yuv420p -g 48 -c:a aac -b:a 96k -shortest "$OUT/decode_vp9.mkv"
want decode_h264_10bit.mkv && "${FF[@]}" -f lavfi -i "$(picture 'H.264 10-bit' 24000/1001)" -f lavfi -i "$(tone)" \
  -c:v libx264 -preset fast -crf 30 -pix_fmt yuv420p10le -profile:v high10 -g 48 -c:a aac -b:a 96k -shortest "$OUT/decode_h264_10bit.mkv"
want decode_h264_422.mkv && "${FF[@]}" -f lavfi -i "$(picture 'H.264 4:2:2' 24000/1001)" -f lavfi -i "$(tone)" \
  -c:v libx264 -preset fast -crf 30 -pix_fmt yuv422p -profile:v high422 -g 48 -c:a aac -b:a 96k -shortest "$OUT/decode_h264_422.mkv"
# 1080i: 59.94 pictures woven into 29.97 interlaced frames, top field first.
want decode_interlaced.mkv && "${FF[@]}" -f lavfi -i "$(picture 'interlaced 1080i' 60000/1001),tinterlace=mode=interleave_top,setfield=tff" -f lavfi -i "$(tone)" \
  -c:v libx264 -preset fast -crf 28 -pix_fmt yuv420p -flags +ildct+ilme -x264-params tff=1 -g 30 -c:a aac -b:a 96k -shortest "$OUT/decode_interlaced.mkv"
want decode_mp2.ts && "${FF[@]}" -f lavfi -i "$(picture 'MP2 sound' 25)" -f lavfi -i "$(tone)" \
  -c:v libx264 -preset fast -crf 30 -pix_fmt yuv420p -g 50 -c:a mp2 -b:a 192k -shortest -f mpegts "$OUT/decode_mp2.ts"

# Check: each opens with the stream it's for.
check() { # file codec [grep patterns for what else it must show]
  local file=$1 info; info=$(ffprobe -v error -show_entries stream=codec_name,field_order,pix_fmt,profile -of compact=p=0:nk=1 "$OUT/$1")
  grep -q "$2" <<<"$info" || { echo "$file: expected $2, got [$info]" >&2; exit 1; }
  shift 2
  [[ $# -eq 0 ]] || grep -qF "$@" <<<"$info" || { echo "$file: expected $*, got [$info]" >&2; exit 1; }
  echo "$file: $(tr '\n' ' ' <<<"$info")"
}
want decode_av1.mkv && check decode_av1.mkv av1
want decode_vp9.mkv && check decode_vp9.mkv vp9
want decode_h264_10bit.mkv && check decode_h264_10bit.mkv h264 yuv420p10le
want decode_h264_422.mkv && check decode_h264_422.mkv h264 yuv422p
# Any interlaced field order (MKV may write top-first as "tb"); never progressive.
want decode_interlaced.mkv && check decode_interlaced.mkv h264 -e '|tt' -e '|tb' -e '|bt' -e '|bb' 
want decode_mp2.ts && check decode_mp2.ts mp2
ls -la "$OUT"/decode_*
