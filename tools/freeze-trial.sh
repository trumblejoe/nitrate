#!/usr/bin/env bash
# Temporary: see .github/workflows/freeze-trial.yml.
adb logcat -v time > log.txt 2>&1 &
adb shell settings put global hide_error_dialogs 1
adb install -r -g app/nitrate-phone.apk; adb install -r -g dist/devicecheck-debug.apk
app=$(adb shell pm list packages | tr -d '\r' | sed -n 's/^package:\(dev\.nitrate\.app\(\.dev\)\?\)$/\1/p' | head -1)
timeout 1500 adb shell am instrument -w -r -e class dev.nitrate.devicecheck.FreezeTrial -e app "$app" \
  -e server 10.0.2.2:8096 -e user nitrate -e password nitrate-live dev.nitrate.devicecheck/androidx.test.runner.AndroidJUnitRunner | tail -25
echo "TRIAL rounds done: $(grep -c 'round [0-9]* done' log.txt)"; grep -oE "round [0-9]+: .*" log.txt | head
echo "TRIAL decoders:"; grep -oE "c2\.(goldfish|android)\.(h264|avc|hevc)[a-z0-9.]*" log.txt | sort | uniq -c
timeout 60 adb shell echo TRIAL emulator answers || { echo "TRIAL emulator died"; tail -3 log.txt; exit 1; }
