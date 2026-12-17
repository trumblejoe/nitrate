#!/usr/bin/env bash
# Regenerates the short clips used by the in-app playback test (tv/src/main/assets/testclips).
# Each clip is ~2 seconds and encoded at high compression: they test decoding, not picture quality.
# Requires ffmpeg with libx264, libx265, libvpx, libsvtav1, libopus, libmp3lame, libvorbis; python3
# (standard library) and mkvmerge for the subtitle clip.
set -euo pipefail
OUT="$(cd "$(dirname "$0")/.." && pwd)/tv/src/main/assets/testclips"
mkdir -p "$OUT"
cd "$OUT"
FF=(ffmpeg -hide_banner -loglevel error -y)
D=2

src() { echo "testsrc2=size=$1:rate=24:duration=$D"; }
tone() { echo "sine=frequency=440:duration=$D"; }

# Video only, so a failure points at the video decoder.
"${FF[@]}" -f lavfi -i "$(src 1920x1080)" -c:v libx264 -profile:v high -pix_fmt yuv420p -crf 40 -an h264_1080p.mp4
"${FF[@]}" -f lavfi -i "$(src 3840x2160)" -c:v libx264 -profile:v high -level 5.1 -pix_fmt yuv420p -crf 42 -an h264_2160p.mp4
"${FF[@]}" -f lavfi -i "$(src 1920x1080)" -c:v libx264 -profile:v high10 -pix_fmt yuv420p10le -crf 40 -an h264_1080p_10bit.mp4
# 1080p at level 5.1 with 16 reference frames, as many anime encodes are: decoders rated 4.1 often can't.
"${FF[@]}" -f lavfi -i "$(src 1920x1080)" -c:v libx264 -profile:v high -level 5.1 -x264-params "ref=16:bframes=3:b-pyramid=normal" -pix_fmt yuv420p -crf 40 -an h264_1080p_l51_16ref.mp4
"${FF[@]}" -f lavfi -i "$(src 1920x1080)" -c:v libx265 -pix_fmt yuv420p -crf 40 -tag:v hvc1 -x265-params log-level=error -an hevc_1080p.mp4
"${FF[@]}" -f lavfi -i "$(src 3840x2160)" -c:v libx265 -pix_fmt yuv420p10le -crf 42 -tag:v hvc1 -x265-params log-level=error -an hevc_2160p_10bit.mp4
# 4K at 60 frames a second: decoders that do 4K often sustain only 30.
"${FF[@]}" -f lavfi -i "testsrc2=size=3840x2160:rate=60:duration=$D" -c:v libx265 -pix_fmt yuv420p -crf 42 -preset fast -tag:v hvc1 -x265-params log-level=error -an hevc_2160p60.mp4
"${FF[@]}" -f lavfi -i "$(src 3840x2160)" -c:v libx265 -pix_fmt yuv420p10le -crf 42 -tag:v hvc1 \
  -color_primaries bt2020 -color_trc smpte2084 -colorspace bt2020nc \
  -x265-params "log-level=error:hdr10=1:colorprim=bt2020:transfer=smpte2084:colormatrix=bt2020nc:master-display=G(13250,34500)B(7500,3000)R(34000,16000)WP(15635,16450)L(10000000,1):max-cll=1000,400" \
  -an hevc_2160p_hdr10.mp4
"${FF[@]}" -f lavfi -i "$(src 1920x1080)" -c:v libx265 -pix_fmt yuv420p10le -crf 40 -tag:v hvc1 \
  -color_primaries bt2020 -color_trc arib-std-b67 -colorspace bt2020nc \
  -x265-params "log-level=error:colorprim=bt2020:transfer=arib-std-b67:colormatrix=bt2020nc" -an hevc_1080p_hlg.mp4
"${FF[@]}" -f lavfi -i "$(src 1920x1080)" -c:v libvpx-vp9 -profile:v 0 -pix_fmt yuv420p -crf 50 -b:v 0 -deadline realtime -cpu-used 8 -an vp9_1080p.webm
"${FF[@]}" -f lavfi -i "$(src 3840x2160)" -c:v libvpx-vp9 -profile:v 2 -pix_fmt yuv420p10le -crf 55 -b:v 0 -deadline realtime -cpu-used 8 -an vp9_2160p_10bit.webm
"${FF[@]}" -f lavfi -i "$(src 1920x1080)" -c:v libsvtav1 -pix_fmt yuv420p -crf 55 -preset 12 -svtav1-params verbosity=0 -an av1_1080p.mp4
"${FF[@]}" -f lavfi -i "$(src 3840x2160)" -c:v libsvtav1 -pix_fmt yuv420p10le -crf 58 -preset 12 -svtav1-params verbosity=0 -an av1_2160p_10bit.mp4
"${FF[@]}" -f lavfi -i "$(src 1920x1080)" -c:v mpeg2video -q:v 20 -an mpeg2_1080p.ts
# MPEG-4 Part 2 (DivX/Xvid-era files) and H.264 4:2:2 (camera files): FFmpeg's own encoders and
# libx264. No VC-1 clip: FFmpeg has no VC-1 encoder (the library's own VC-1 files are sampled instead).
"${FF[@]}" -f lavfi -i "$(src 1920x1080)" -c:v mpeg4 -q:v 31 -g 48 -an mpeg4_1080p.mp4
"${FF[@]}" -f lavfi -i "$(src 1920x1080)" -c:v libx264 -profile:v high422 -pix_fmt yuv422p -crf 40 -an h264_1080p_422.mp4

# Audio only, so a failure points at the audio decoder or HDMI passthrough.
"${FF[@]}" -f lavfi -i "$(tone)" -ac 2 -c:a aac -b:a 96k aac_stereo.m4a
"${FF[@]}" -f lavfi -i "$(tone)" -ac 2 -c:a libmp3lame -b:a 96k mp3_stereo.mp3
"${FF[@]}" -f lavfi -i "$(tone)" -ac 6 -c:a ac3 -b:a 384k ac3_51.mka
"${FF[@]}" -f lavfi -i "$(tone)" -ac 6 -c:a eac3 -b:a 384k eac3_51.mka
"${FF[@]}" -f lavfi -i "$(tone)" -ac 6 -c:a dca -strict -2 -b:a 768k dts_51.mka
"${FF[@]}" -f lavfi -i "$(tone)" -ac 6 -ar 48000 -c:a truehd -strict -2 truehd_51.mka
"${FF[@]}" -f lavfi -i "$(tone)" -ac 2 -c:a libopus -b:a 64k opus_stereo.webm
"${FF[@]}" -f lavfi -i "$(tone)" -ac 2 -c:a libvorbis -q:a 2 vorbis_stereo.ogg
"${FF[@]}" -f lavfi -i "$(tone)" -ac 2 -c:a flac flac_stereo.flac
"${FF[@]}" -f lavfi -i "$(tone)" -ac 2 -c:a alac alac_stereo.m4a
# MPEG audio layer II, as TV recordings carry it.
"${FF[@]}" -f lavfi -i "$(tone)" -ac 2 -c:a mp2 -b:a 192k mp2_stereo.mka

# 5.1 walks: one channel at a time, in the order Android hands them to the sound output (front
# left, front right, centre, subwoofer, surround left, surround right), each for half a second
# (WALK_SLOT_MS in core ChannelPlacement), so the check can tell whether every speaker's turn came
# out of its own channel. 660 Hz, the subwoofer 50 Hz (Opus and AAC keep only its low end).
slot() { echo "if(between(t,$1+0.05,$1+0.45),0.5*sin(2*PI*$2*t),0)"; }
WALK="aevalsrc=exprs='$(slot 0 660)|$(slot 0.5 660)|$(slot 1 660)|$(slot 1.5 50)|$(slot 2 660)|$(slot 2.5 660)':s=48000:d=3:channel_layout=5.1"
# Opus 5.1: Nitrate decodes it itself on Android (MultichannelOpusRenderer) because some devices put the centre in the front left.
"${FF[@]}" -f lavfi -i "$WALK" -c:a libopus -b:a 192k opus_51.mka
# AAC 5.1 from FFmpeg's own encoder (LGPL; HE-AAC needs libfdk_aac, which is non-free, so HE-AAC is checked on the library's own files).
"${FF[@]}" -f lavfi -i "$WALK" -c:a aac -b:a 256k aac_51.m4a
# The surround formats as walks too, for the playback test's "decoded here" clips (PlaybackTest
# TestClip.decodedHere): a device decoder that puts a speaker in the wrong channel shows there.
"${FF[@]}" -f lavfi -i "$WALK" -c:a ac3 -b:a 384k ac3_51_walk.mka
"${FF[@]}" -f lavfi -i "$WALK" -c:a eac3 -b:a 384k eac3_51_walk.mka
"${FF[@]}" -f lavfi -i "$WALK" -c:a dca -strict -2 -b:a 768k dts_51_walk.mka
"${FF[@]}" -f lavfi -i "$WALK" -c:a truehd -strict -2 truehd_51_walk.mka

# HDR10 in AV1 (with mastering display and light level metadata in the stream) and in VP9 (profile
# 2: VP9 has no place for mastering metadata, so the colour tags only, as VP9 HDR10 files are).
"${FF[@]}" -f lavfi -i "$(src 3840x2160)" -c:v libsvtav1 -pix_fmt yuv420p10le -crf 58 -preset 12 \
  -color_primaries bt2020 -color_trc smpte2084 -colorspace bt2020nc \
  -svtav1-params "verbosity=0:mastering-display=G(0.265,0.690)B(0.150,0.060)R(0.680,0.320)WP(0.3127,0.3290)L(1000,0.0001):content-light=1000,400" \
  -an av1_2160p_hdr10.mp4
"${FF[@]}" -f lavfi -i "$(src 3840x2160)" -c:v libvpx-vp9 -profile:v 2 -pix_fmt yuv420p10le -crf 55 -b:v 0 -deadline realtime -cpu-used 8 \
  -color_primaries bt2020 -color_trc smpte2084 -colorspace bt2020nc -an vp9_2160p_hdr10.webm

# Subtitles: one clip, a track of each kind (SRT, WebVTT, ASS, PGS, VobSub), each with two cues at
# the times core SubtitleCheck.CUES expects (0.5-1.5 s, 2-3 s). FFmpeg can't draw words into
# picture subtitles, so tools/picture-subs.py writes PGS, and FFmpeg turns a second PGS stream into
# VobSub (picture to picture). mkvmerge muxes the result: Media3 reads WebVTT in Matroska only under
# mkvmerge's S_TEXT/WEBVTT (FFmpeg writes D_WEBVTT/SUBTITLES). Needs python3 and mkvmerge.
SUBS="$(mktemp -d)"
trap 'rm -rf "$SUBS"' EXIT
python3 "$(dirname "$0")/picture-subs.py" "$SUBS/pgs.sup" 1280 720 500 1500 "PGS 1" 2000 3000 "PGS 2"
python3 "$(dirname "$0")/picture-subs.py" "$SUBS/vobsub.sup" 1280 720 500 1500 "VOBSUB 1" 2000 3000 "VOBSUB 2"
printf '1\n00:00:00,500 --> 00:00:01,500\nSRT 1\n\n2\n00:00:02,000 --> 00:00:03,000\nSRT 2\n' > "$SUBS/s.srt"
printf 'WEBVTT\n\n00:00:00.500 --> 00:00:01.500\nWEBVTT 1\n\n00:00:02.000 --> 00:00:03.000\nWEBVTT 2\n' > "$SUBS/s.vtt"
cat > "$SUBS/s.ass" <<'EOF'
[Script Info]
ScriptType: v4.00+
PlayResX: 1280
PlayResY: 720

[V4+ Styles]
Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
Style: Default,sans-serif,64,&H0000FFFF,&H000000FF,&H00000000,&H80000000,-1,0,0,0,100,100,0,0,1,3,0,2,40,40,60,1

[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
Dialogue: 0,0:00:00.50,0:00:01.50,Default,,0,0,0,,ASS 1
Dialogue: 0,0:00:02.00,0:00:03.00,Default,,0,0,0,,{\an8}ASS 2
EOF
# -copyts keeps the cues' own times (FFmpeg otherwise starts each input at 0); -fix_sub_duration ends
# each VobSub picture where its PGS clear comes (else it stays up until the next one).
"${FF[@]}" -copyts -f lavfi -i "color=c=0x404040:size=1280x720:rate=24:duration=4" -i "$SUBS/s.srt" -i "$SUBS/s.ass" -i "$SUBS/pgs.sup" -fix_sub_duration -i "$SUBS/vobsub.sup" \
  -map 0:v -map 1 -map 2 -map 3 -map 4 -c:v libx264 -crf 40 -pix_fmt yuv420p \
  -c:s:0 srt -c:s:1 ass -c:s:2 copy -c:s:3 dvdsub "$SUBS/base.mkv"
mkvmerge -q -o subtitles.mkv --track-name 1:SRT --track-name 2:ASS --track-name 3:PGS --track-name 4:VobSub "$SUBS/base.mkv" \
  --track-name 0:WebVTT "$SUBS/s.vtt" --track-order 0:0,0:1,1:0,0:2,0:3,0:4
# The ASS script beside it, as the server hands libass the whole script for a styled track.
cp "$SUBS/s.ass" subtitles.ass

ls -la "$OUT"
du -sh "$OUT"

# The moving-background test (TV Settings → While watching → Try a moving background): 10 seconds of
# 720p H.264 at a real clip's bitrate, drawn by FFmpeg (a slow fractal over soft gradients, and a bar
# crossing so a stutter shows), in its own folder because it isn't one of the playback test's clips.
mkdir -p ../backdrop
"${FF[@]}" -f lavfi -i "gradients=s=1280x720:r=24:d=10:n=4:speed=0.02:type=radial,format=yuv420p" \
  -f lavfi -i "mandelbrot=s=1280x720:r=24:end_scale=0.05,format=yuva420p,colorchannelmixer=aa=0.45" \
  -filter_complex "[0][1]overlay=shortest=1,drawbox=x='mod(t*320,1280)':y=0:w=24:h=ih:color=white@0.35:t=fill,trim=duration=10" \
  -c:v libx264 -profile:v main -level 3.1 -pix_fmt yuv420p -b:v 2500k -maxrate 3000k -bufsize 3000k -g 48 -movflags +faststart -an ../backdrop/test_720p.mp4
