#!/usr/bin/env bash
# The phone app's checks on the emulator, for .github/workflows/device-tests.yml: Nitrate and the checks from
# dist/, tools/live-server.sh's Jellyfin. The results go into phone-results/; fails when any check failed.
# When the emulator itself stopped answering and nothing had failed until then, phone-results/frozen says so: the
# workflow then starts afresh, once.
set -euo pipefail
results=phone-results
mkdir -p "$results"
# Written as it goes: when the emulator dies partway, what it and the machine were doing until then is still there.
adb logcat -v time > "$results/logcat.txt" 2>&1 &
logcat=$!
while true; do date -u +%T; free -m; ps -eo pid,rss,pcpu,comm --sort=-rss | head -6; echo; sleep 10; done > "$results/machine.txt" 2>&1 &
machine=$!
# To try what the workflow does about it: the emulator frozen on purpose once Settings is reached, gone a minute later.
if [ -n "${FREEZE:-}" ]; then
  (until grep -q "check=Settings" "$results/output.txt" 2>/dev/null; do sleep 2; done
    pkill -STOP -f qemu-system; sleep 60; pkill -KILL -f qemu-system) &
fi
app=dev.nitrate.app
ended() {
  code=$?
  if [ "$code" != 0 ] && ! grep -q "check=FAILED: " "$results/output.txt" 2>/dev/null &&
    ! grep -qE "AndroidRuntime.*Process: $app,|>>> $app <<<" "$results/logcat.txt" 2>/dev/null &&
    ! timeout 60 adb shell echo answers 2>/dev/null | grep -q answers; then
    echo "The emulator itself stopped answering, with nothing failed until then."
    touch "$results/frozen"
  fi
  kill "$logcat" "$machine" 2>/dev/null || true
  exit "$code"
}
trap ended EXIT
# The emulator's own apps can freeze as it starts ("Pixel Launcher isn't responding"), and Android's message would cover
# Nitrate. Nitrate freezing is still found: the checks read that from the device's log.
adb shell settings put global hide_error_dialogs 1
# A smaller screen of the same shape and layout (411 dp wide): the emulator draws without a graphics card, and at the
# phone's own 1080 x 2400 a slow machine needs up to a second for a frame, so controls are gone before they're tapped.
adb shell wm size 720x1600
adb shell wm density 280
adb install -r -g dist/nitrate-phone.apk
adb install -r -g dist/device-check-tests.apk
# Signed with the dev key its id ends in .dev.
app=$(adb shell pm list packages | tr -d '\r' | sed -n 's/^package:\(dev\.nitrate\.app\(\.dev\)\?\)$/\1/p' | head -1)
test -n "$app"
# The emulator reaches the runner's Jellyfin at 10.0.2.2.
timeout 1200 adb shell am instrument -w -r -e class dev.nitrate.devicecheck.PhoneChecks -e app "$app" \
  -e server 10.0.2.2:8096 -e user nitrate -e password nitrate-live \
  dev.nitrate.devicecheck/androidx.test.runner.AndroidJUnitRunner > "$results/output.txt" 2>&1 || true
# With a limit: with the emulator itself gone, adb could wait for it until the job ran out of time.
timeout 60 adb exec-out run-as dev.nitrate.devicecheck tar -c -C files/run . | tar -x -C "$results" || true
if [ ! -f "$results/report.json" ]; then tail -50 "$results/output.txt"; exit 1; fi
cat "$results/report.md"
jq -e '.finished and ([.findings[] | select(.outcome == "FAILED")] | length == 0)' "$results/report.json"
