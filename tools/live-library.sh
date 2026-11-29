#!/usr/bin/env bash
# Builds the small library JellyfinLiveTest's strict checks expect (JELLYFIN_FIXTURE): a film, and a
# show with two seasons, a special placed before season 2 (airs before S2:E1), an episode dated 2030
# (still to air), chapters, NFO credits and an English subtitle file on the film. Thirty-second
# test-pattern files made with ffmpeg (long enough for the watch-together test's 0:15).
# Usage: tools/live-library.sh <dir>
set -euo pipefail
dir=${1:?usage: live-library.sh <dir>}
show="$dir/shows/Test Show"
mkdir -p "$dir/movies/Test Film (2020)" "$show/Season 01" "$show/Season 02" "$show/Specials"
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
video() {
  ffmpeg -loglevel error -y -f lavfi -i testsrc=duration=30:size=640x360:rate=24 -f lavfi -i sine=frequency=440:duration=30 \
    -i "$chapters" -map 0 -map 1 -map_metadata 2 -map_chapters 2 -c:v libx264 -preset ultrafast -c:a aac -metadata:s:a:0 language=eng "$1"
}
video "$dir/movies/Test Film (2020)/Test Film (2020).mkv"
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
<tvshow><title>Test Show</title><status>Continuing</status><studio>Nitrate Pictures</studio><airs_dayofweek>Sunday</airs_dayofweek><airs_time>21:00</airs_time><premiered>2021-01-03</premiered>
<actor><name>Maya Ortiz</name><role>Iris Vale</role><type>Actor</type></actor></tvshow>
EOF
episode() { # file, title, season, number, aired, extra
  video "$show/$1.mkv"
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
rm -f "$chapters"
