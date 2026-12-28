#!/usr/bin/env bash
# Temporary: see .github/workflows/freeze-trial.yml. The whole of the phone's checks, three times, each with the
# server and the app as new.
dir="$RUNNER_TEMP/jellyfin"
pid=$(pgrep -f "^$dir/jellyfin/jellyfin" | head -1)
mapfile -d '' -t server < "/proc/$pid/cmdline"
stop() { pkill -f "^$dir/jellyfin/jellyfin"; while pgrep -f "^$dir/jellyfin/jellyfin" >/dev/null; do sleep 1; done; }
stop; mkdir "$dir/new"; cp -a "$dir/data" "$dir/config" "$dir/new/"
for n in 1 2 3; do
  stop; rm -rf "$dir/data" "$dir/config"; cp -a "$dir/new/data" "$dir/new/config" "$dir/"
  "${server[@]}" > "$dir/log/again.log" 2>&1 &
  for _ in $(seq 60); do curl -sf http://127.0.0.1:8096/Users/Public >/dev/null && break; sleep 2; done
  for p in $(adb shell pm list packages dev.nitrate | tr -d '\r' | sed 's/package://'); do adb uninstall "$p"; done
  rm -rf phone-results
  bash tools/device-tests/rehearse-phone.sh > "try-$n.txt" 2>&1; code=$?
  frozen=no; [ -f phone-results/frozen ] && frozen=yes
  echo "TRIAL try $n: exit $code, froze $frozen, last $(grep -o 'check=.*' phone-results/output.txt | tail -1), decoder $(grep -oE 'c2\.(goldfish|android)\.(h264|avc)' phone-results/logcat.txt | sort | uniq -c | tr '\n' ' ')"
  [ $frozen = yes ] && exit 1
  [ $code = 0 ] || tail -15 "try-$n.txt" | sed 's/^/TRIAL   /'
done
exit 0
