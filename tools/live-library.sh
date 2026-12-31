#!/usr/bin/env bash
# Builds the small library JellyfinLiveTest's strict checks expect (JELLYFIN_FIXTURE): three films
# (two in the collection "Test Saga", released 2020 and 2022; "Test Film" sorts first; the third
# carries a PGS picture subtitle), a show with
# two seasons, a special placed before season 2 (airs before S2:E1), an episode dated 2030 (still to
# air), a second show ("Zenith Show", two episodes), an episode with two sound tracks and two subtitle files, chapters, NFO credits, an English
# subtitle file on the film, and a music album of two songs, one with timed lyrics (.lrc).
# Thirty-second test-pattern files made with ffmpeg (long enough for the watch-together test's 0:15).
# Usage: tools/live-library.sh <dir>
set -euo pipefail
dir=${1:?usage: live-library.sh <dir>}
show="$dir/shows/Test Show"
album="$dir/music/Test Artist/Test Album"
mkdir -p "$dir/movies/Test Film (2020)" "$dir/movies/Test Film II (2022)" "$dir/movies/Third Film (2021)" \
  "$show/Season 01" "$show/Season 02" "$show/Specials" "$album"
chapters=$(mktemp)
cat > "$chapters" <<'EOF'
;FFMETADATA1
[CHAPTER]
TIMEBASE=1/1000
START=0
END=3000
title=Cold open
[CHAPTER]
TIMEBASE=1/1000
START=3000
END=30000
title=The booth
EOF
# yuv420p, as real films are: ffmpeg makes 4:4:4 of its test pattern otherwise, which no phone or TV plays, so the
# server would convert every one.
# LIVE_SECONDS: longer files, for the device checks' rehearsal, which plays one for a while.
video() {
  ffmpeg -loglevel error -y -f lavfi -i testsrc=duration=${LIVE_SECONDS:-30}:size=640x360:rate=24 -f lavfi -i sine=frequency=440:duration=${LIVE_SECONDS:-30} \
    -i "$chapters" -map 0 -map 1 -map_metadata 2 -map_chapters 2 -c:v libx264 -preset ultrafast -pix_fmt yuv420p -c:a aac -metadata:s:a:0 language=eng "$1"
}
# Two sound tracks (English, Spanish) for the track-choice test.
video_two_tracks() {
  ffmpeg -loglevel error -y -f lavfi -i testsrc=duration=${LIVE_SECONDS:-30}:size=640x360:rate=24 -f lavfi -i sine=frequency=440:duration=${LIVE_SECONDS:-30} \
    -f lavfi -i sine=frequency=660:duration=${LIVE_SECONDS:-30} -i "$chapters" -map 0 -map 1 -map 2 -map_metadata 3 -map_chapters 3 \
    -c:v libx264 -preset ultrafast -pix_fmt yuv420p -c:a aac -metadata:s:a:0 language=eng -metadata:s:a:1 language=spa "$1"
}
film() { # folder, title, year, extra NFO
  video "$dir/movies/$1/$1.mkv"
  cat > "$dir/movies/$1/$1.nfo" <<EOF
<?xml version="1.0" encoding="utf-8"?>
<movie><title>$2</title><year>$3</year><premiered>$3-06-01</premiered>$4</movie>
EOF
}
film "Test Film (2020)" "Test Film" 2020 "<set><name>Test Saga</name></set>"
film "Test Film II (2022)" "Test Film II" 2022 "<set><name>Test Saga</name></set>"
# Rated here: the test server has no internet to look a rating up on (the movie night test deals under an age limit).
film "Third Film (2021)" "Third Film" 2021 "<mpaa>PG-13</mpaa>"
# A 10-bit HEVC HDR10 film (sorted last, so tests that take the first film are unchanged), for the
# check of what a conversion makes of HDR. Only where ffmpeg has libx265.
# (Read whole first: grep -q leaves early, which pipefail can take for ffmpeg failing.)
encoders=$(ffmpeg -hide_banner -encoders 2>/dev/null)
if grep -q libx265 <<< "$encoders"; then
  mkdir -p "$dir/movies/Zenith HDR (2023)"
  ffmpeg -loglevel error -y -f lavfi -i testsrc=duration=10:size=640x360:rate=24 -f lavfi -i sine=frequency=440:duration=10 \
    -c:v libx265 -preset ultrafast -pix_fmt yuv420p10le \
    -x265-params "log-level=error:colorprim=bt2020:transfer=smpte2084:colormatrix=bt2020nc:hdr10=1:max-cll=1000,400:master-display=G(13250,34500)B(7500,3000)R(34000,16000)WP(15635,16450)L(10000000,1)" \
    -c:a aac "$dir/movies/Zenith HDR (2023)/Zenith HDR (2023).mkv"
  cat > "$dir/movies/Zenith HDR (2023)/Zenith HDR (2023).nfo" <<EOF
<?xml version="1.0" encoding="utf-8"?>
<movie><title>Zenith HDR</title><year>2023</year><premiered>2023-06-01</premiered></movie>
EOF
fi
# A 10-bit H.264 film, for the check of what it's converted to for hardware that takes only 8-bit.
mkdir -p "$dir/movies/Zenith Ten (2024)"
ffmpeg -loglevel error -y -f lavfi -i testsrc=duration=10:size=640x360:rate=24 -f lavfi -i sine=frequency=440:duration=10 \
  -c:v libx264 -preset ultrafast -profile:v high10 -pix_fmt yuv420p10le -c:a aac "$dir/movies/Zenith Ten (2024)/Zenith Ten (2024).mkv"
cat > "$dir/movies/Zenith Ten (2024)/Zenith Ten (2024).nfo" <<EOF
<?xml version="1.0" encoding="utf-8"?>
<movie><title>Zenith Ten</title><year>2024</year><premiered>2024-06-01</premiered></movie>
EOF
# A Blu-ray-style picture subtitle (PGS) inside the third film: written as a .sup (ffmpeg makes no
# PGS of its own, but copies one), two pictures and a clear, then muxed in beside picture and sound.
sup=$(mktemp --suffix=.sup)
python3 -I - "$sup" <<'PY'
import struct, sys
def seg(ms, kind, data):
    return b"PG" + struct.pack(">II", ms * 90, 0) + bytes([kind]) + struct.pack(">H", len(data)) + data
def picture(ms, x, y):
    pcs = bytes([0x07, 0x80, 0x04, 0x38, 0x10, 0, 1, 0x80, 0, 0, 1, 0, 0, 0, 0]) + struct.pack(">HH", x, y)
    pds = bytes([0, 0, 1, 235, 128, 128, 255])
    rle = (bytes([1] * 64) + b"\0\0") * 16
    ods = bytes([0, 0, 0, 0xC0]) + (len(rle) + 4).to_bytes(3, "big") + struct.pack(">HH", 64, 16) + rle
    return seg(ms, 0x16, pcs) + seg(ms, 0x14, pds) + seg(ms, 0x15, ods) + seg(ms, 0x80, b"")
clear = lambda ms: seg(ms, 0x16, bytes([0x07, 0x80, 0x04, 0x38, 0x10, 0, 2, 0, 0, 0, 0])) + seg(ms, 0x80, b"")
open(sys.argv[1], "wb").write(picture(1000, 928, 900) + clear(4000) + picture(10000, 928, 900) + clear(14000))
PY
third="$dir/movies/Third Film (2021)/Third Film (2021).mkv"
ffmpeg -loglevel error -y -i "$third" -i "$sup" -map 0 -map 1 -c copy -metadata:s:s:0 language=eng "$third.pgs.mkv"
mv "$third.pgs.mkv" "$third"
rm -f "$sup"
cat > "$dir/movies/Test Film (2020)/Test Film (2020).en.srt" <<'EOF'
1
00:00:01,000 --> 00:00:04,000
We're going to need a bigger booth.

2
00:00:10,000 --> 00:00:14,000
The reel keeps turning.
EOF
cat > "$show/tvshow.nfo" <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<tvshow><title>Test Show</title><status>Continuing</status><studio>Raven Pictures</studio><airs_dayofweek>Sunday</airs_dayofweek><airs_time>21:00</airs_time><premiered>2021-01-03</premiered>
<actor><name>Maya Ortiz</name><role>Iris Vale</role><type>Actor</type></actor></tvshow>
EOF
episode() { # file, title, season, number, aired, extra
  if [ "$1" = "Season 01/S01E02" ]; then video_two_tracks "$show/$1.mkv"; else video "$show/$1.mkv"; fi
  cat > "$show/$1.nfo" <<EOF
<?xml version="1.0" encoding="utf-8"?>
<episodedetails><title>$2</title><season>$3</season><episode>$4</episode><aired>$5</aired>$6<director>Ana Bell</director><credits>Lena Frame</credits><actor><name>Maya Ortiz</name><role>Iris Vale</role><type>Actor</type></actor></episodedetails>
EOF
}
episode "Season 01/S01E01" "Pilot" 1 1 2021-01-03 ""
episode "Season 01/S01E02" "The Booth" 1 2 2021-01-10 ""
episode "Season 02/S02E01" "Return" 2 1 2022-01-02 ""
episode "Season 02/S02E02" "Still to Come" 2 2 2030-01-06 ""
episode "Specials/S00E01" "The Lost Reel" 0 1 2021-12-25 "<airsbefore_season>2</airsbefore_season><airsbefore_episode>1</airsbefore_episode>"
# A second show (sorted last, so tests that take the first are unchanged): a playlist of several reads them together.
second="$dir/shows/Zenith Show"
mkdir -p "$second/Season 01"
cat > "$second/tvshow.nfo" <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<tvshow><title>Zenith Show</title><status>Ended</status><premiered>2019-03-01</premiered></tvshow>
EOF
for n in 1 2; do
  cp "$show/Season 01/S01E01.mkv" "$second/Season 01/S01E0$n.mkv"
  cat > "$second/Season 01/S01E0$n.nfo" <<EOF
<?xml version="1.0" encoding="utf-8"?>
<episodedetails><title>Zenith Part $n</title><season>1</season><episode>$n</episode><aired>2019-03-0$n</aired></episodedetails>
EOF
done
cat > "$show/Season 01/S01E02.en.srt" <<'EOF'
1
00:00:01,000 --> 00:00:04,000
The booth is open.
EOF
# A second subtitle, so the track-choice test has one to switch to.
cat > "$show/Season 01/S01E02.es.srt" <<'EOF'
1
00:00:01,000 --> 00:00:04,000
La cabina está abierta.
EOF
song() { # number, title, frequency
  ffmpeg -loglevel error -y -f lavfi -i sine=frequency=$3:duration=20 -c:a libmp3lame -b:a 128k \
    -metadata title="$2" -metadata artist="Test Artist" -metadata album_artist="Test Artist" -metadata album="Test Album" \
    -metadata track="$1" -metadata date=2023 "$album/0$1 - $2.mp3"
}
song 1 "First Song" 330
song 2 "Second Song" 392
cat > "$album/01 - First Song.lrc" <<'EOF'
[00:01.00]The first line
[00:04.00]The second line
[00:08.00]The last line
EOF
rm -f "$chapters"
