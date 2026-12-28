#!/usr/bin/env bash
# For CI's live check (.github/workflows/live.yml): Jellyfin 12.4 in the background with
# tools/live-library.sh's library, set up through its startup API with the user nitrate /
# nitrate-live, libraries scanned. Leaves the server running; its log is <dir>/log/.
# With a Companion package (the release's nitrate-companion-<v>.zip), it's installed the way the
# plugin catalogue installs it, in the data folder's plugins/, before the server starts.
# Usage: tools/live-server.sh <dir> [companion.zip]
set -euo pipefail
dir=${1:?usage: live-server.sh <dir> [companion.zip]}
companion=${2:-}
url=http://127.0.0.1:8096
mkdir -p "$dir"/{data,cache,config,log,media}
curl -sSL https://repo.jellyfin.org/files/server/linux/latest-stable/amd64/jellyfin_12.4-amd64.tar.xz | tar -xJ -C "$dir"
# Jellyfin's own FFmpeg, as its packages install (12.4 recommends jellyfin-ffmpeg8): a distribution's
# has no tone mapping (tonemapx), so conversions of HDR would differ from a real server's.
mkdir -p "$dir/ffmpeg"
curl -sSL https://repo.jellyfin.org/files/ffmpeg/linux/8.x/8.1.3-2/amd64/jellyfin-ffmpeg_8.1.3-2_portable_linux64-gpl.tar.xz | tar -xJ -C "$dir/ffmpeg"
"$(dirname "$0")/live-library.sh" "$dir/media"
if [ -n "$companion" ]; then
  version=$(unzip -p "$companion" meta.json | python3 -c 'import json,sys; print(json.load(sys.stdin)["version"])')
  mkdir -p "$dir/data/plugins/Nitrate Companion_$version"
  unzip -q "$companion" -d "$dir/data/plugins/Nitrate Companion_$version"
  echo "Companion $version installed"
fi
# No internet: a scan otherwise looks every title up at MusicBrainz, TMDb and the like, and one that doesn't
# answer holds it for 100 seconds and then loses the folder it was in ("Library scan didn't finish: 11 of 12
# items"). Through a proxy that isn't there each look-up is refused at once, which Jellyfin takes in its stride.
offline=http://127.0.0.1:9
env http_proxy=$offline https_proxy=$offline HTTP_PROXY=$offline HTTPS_PROXY=$offline all_proxy= ALL_PROXY= \
  no_proxy=127.0.0.1,localhost NO_PROXY=127.0.0.1,localhost \
  "$dir/jellyfin/jellyfin" --datadir "$dir/data" --cachedir "$dir/cache" --configdir "$dir/config" --logdir "$dir/log" \
  --ffmpeg "$dir/ffmpeg/ffmpeg" --nowebclient > "$dir/log/console.log" 2>&1 &
# The public info answers while the server is still setting itself up (its first-run migrations);
# the startup wizard's own address answers once it's ready.
for _ in $(seq 1 120); do curl -sf "$url/Startup/Configuration" > /dev/null && break; sleep 2; done
curl -sf "$url/System/Info/Public"; echo
json='Content-Type: application/json'
# Each step a few times over, then its answer shown when it still fails.
step() { for _ in 1 2 3 4 5; do curl -sf "$@" && return 0; sleep 3; done; echo "Failed: $*"; curl -s -i "$@"; return 1; }
step -X POST "$url/Startup/Configuration" -H "$json" -d '{"UICulture":"en-US","MetadataCountryCode":"US","PreferredMetadataLanguage":"en"}'
step "$url/Startup/User" > /dev/null
step -X POST "$url/Startup/User" -H "$json" -d '{"Name":"nitrate","Password":"nitrate-live"}'
step -X POST "$url/Startup/RemoteAccess" -H "$json" -d '{"EnableRemoteAccess":true,"EnableAutomaticPortMapping":false}'
step -X POST "$url/Startup/Complete"
client='MediaBrowser Client="live-check", Device="ci", DeviceId="live-check", Version="1"'
token=$(curl -sf -X POST "$url/Users/AuthenticateByName" -H "$json" -H "Authorization: $client" -d '{"Username":"nitrate","Pw":"nitrate-live"}' | python3 -c 'import json,sys; print(json.load(sys.stdin)["AccessToken"])')
auth="Authorization: $client, Token=\"$token\""
# The folder both as the query's paths and in the body's PathInfos (which is what 12.4 reads).
# Films go into collections by their NFO <set> (AutomaticallyAddToCollection).
add() {
  q=$(python3 -c 'import sys,urllib.parse; print(urllib.parse.quote(sys.argv[1]))' "$3")
  step -X POST "$url/Library/VirtualFolders?name=$1&collectionType=$2&paths=$q&refreshLibrary=false" -H "$auth" -H "$json" \
    -d "{\"LibraryOptions\":{\"PathInfos\":[{\"Path\":\"$3\"}]${4:-}}}"
}
add Films movies "$dir/media/movies" ',"AutomaticallyAddToCollection":true'
add Shows tvshows "$dir/media/shows"
add Music music "$dir/media/music"
echo "Libraries:"; curl -sf "$url/Library/VirtualFolders" -H "$auth" | python3 -c 'import json,sys; [print(" ", f["Name"], f.get("CollectionType"), f.get("Locations")) for f in json.load(sys.stdin)]'
step -X POST "$url/Library/Refresh" -H "$auth"
# Scanned: every film, episode and song the library has. Now and then Jellyfin's first scan leaves one
# out (seen once: a song and its album) and never looks again by itself, so once it's idle it's asked to.
idle() { curl -sf "$url/ScheduledTasks" -H "$auth" | python3 -c 'import json,sys; sys.exit(not any(t["Key"]=="RefreshLibrary" and t["State"]=="Idle" for t in json.load(sys.stdin)))'; }
all=$(find "$dir/media" -name '*.mkv' -o -name '*.mp3' | wc -l)
for i in $(seq 1 90); do
  n=$(curl -sf "$url/Items?recursive=true&includeItemTypes=Episode,Movie,Audio&enableTotalRecordCount=true&limit=0" -H "$auth" | python3 -c 'import json,sys; print(json.load(sys.stdin).get("TotalRecordCount",0))' || echo 0)
  [ "$n" -ge "$all" ] && { echo "Scanned: $n items"; exit 0; }
  if [ $((i % 20)) = 0 ] && idle; then
    echo "The scan ended with $n of $all items: scanning again"
    step -X POST "$url/Library/Refresh" -H "$auth"
  fi
  sleep 2
done
echo "Library scan didn't finish: $n of $all items"
curl -s "$url/Items?recursive=true&fields=Path&enableTotalRecordCount=true" -H "$auth" | python3 -c 'import json,sys; d=json.load(sys.stdin); [print(" ", i.get("Type"), i.get("Name"), i.get("Path")) for i in d.get("Items",[])]'
echo "Jellyfin's warnings and errors:"
grep -hE -A6 '\[(WRN|ERR|FTL)\]' "$dir/log/console.log" | tail -80 || true
exit 1
