#!/usr/bin/env bash
# The Appstore listing's screenshots (docs/appstore.md "Screenshots"), into docs/appstore/screenshots: Raven's TV app
# signed in to the Jellyfin project's public demo server (StoreScreenshotsTest). Needs the network, ffmpeg and Pillow.
# Usage: tools/store-screenshots.sh
set -euo pipefail
cd "$(dirname "$0")/.."
export RAVEN_STORE_URL=https://demo.jellyfin.org/stable RAVEN_STORE_USER=demo
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
# The film's own frame at the time the player shows: the test's device can't decode video.
client='MediaBrowser Client="Raven screenshots", Device="build", DeviceId="raven-screenshots", Version="1"'
token=$(curl -sSf -X POST "$RAVEN_STORE_URL/Users/AuthenticateByName" -H "Authorization: $client" -H 'Content-Type: application/json' \
  -d '{"Username":"demo","Pw":""}' | python3 -c 'import json,sys; print(json.load(sys.stdin)["AccessToken"])')
curl -sSf -o "$work/film.mp4" "$RAVEN_STORE_URL/Videos/c7eb95d14156c803611cf4a78ac469f6/stream.mp4?static=true" -H "Authorization: $client, Token=\"$token\""
export RAVEN_STORE_FRAME=$work/frame.png
ffmpeg -loglevel error -y -ss 114.5 -i "$work/film.mp4" -frames:v 1 "$RAVEN_STORE_FRAME"
rm -rf tv/build/outputs/store
./gradlew :tv:testDebugUnitTest --tests '*StoreScreenshotsTest*' --rerun
python3 - <<'P'
import glob, os
from PIL import Image
out = "docs/appstore/screenshots"
os.makedirs(out, exist_ok=True)
for old in glob.glob(f"{out}/*.jpg"): os.remove(old)
for f in sorted(glob.glob("tv/build/outputs/store/*.png")):
    picture = Image.open(f).convert("RGB")
    assert picture.size == (1920, 1080), (f, picture.size)
    picture.save(f"{out}/{os.path.basename(f)[:-4]}.jpg", quality=93, subsampling=0, optimize=True)
    print(f"{out}/{os.path.basename(f)[:-4]}.jpg")
P
