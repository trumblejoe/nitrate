#!/usr/bin/env bash
# Temporary: see .github/workflows/freeze-trial.yml. The whole of the phone's checks, four times, each with the
# server and the app as new.
dir="$RUNNER_TEMP/jellyfin"
adb shell settings put global hide_error_dialogs 1
pid=$(pgrep -f "^$dir/jellyfin/jellyfin" | head -1)
mapfile -d '' -t server < "/proc/$pid/cmdline"
stop() { pkill -f "^$dir/jellyfin/jellyfin"; while pgrep -f "^$dir/jellyfin/jellyfin" >/dev/null; do sleep 1; done; }
/usr/local/lib/android/sdk/emulator/emulator -version | head -1 | sed 's/^/TRIAL /'
# What the emulator was doing as it died, from outside it.
if [ "$1" = trace ]; then
  sudo gdb -p "$(pgrep -f qemu-system | head -1)" -batch -ex "set pagination off" -ex "handle all nostop noprint pass" \
    -ex "handle SIGSEGV SIGABRT SIGBUS SIGILL SIGFPE SIGTRAP stop print pass" -ex "catch syscall exit_group" -ex continue -ex bt -ex "info registers rip" -ex "thread apply all bt 12" > gdb.txt 2>&1 &
fi
stop; mkdir "$dir/new"; cp -a "$dir/data" "$dir/config" "$dir/new/"
echo "TRIAL machine: $(lscpu | sed -n 's/^Model name: *//p')"; adb shell getprop ro.boot.hardware.egl | sed 's/^/TRIAL egl /'; sleep 45
echo "TRIAL screen: $(adb shell wm size | tr '\n' ' ') $(adb shell wm density | tr '\n' ' ')"
for n in 1 2 3 4; do
  stop; rm -rf "$dir/data" "$dir/config"; cp -a "$dir/new/data" "$dir/new/config" "$dir/"
  "${server[@]}" > "$dir/log/again.log" 2>&1 &
  for _ in $(seq 60); do curl -sf http://127.0.0.1:8096/Users/Public >/dev/null && break; sleep 2; done
  for p in $(adb shell pm list packages dev.nitrate | tr -d '\r' | sed 's/package://'); do adb uninstall "$p"; done
  rm -rf phone-results; from=$SECONDS
  bash tools/device-tests/rehearse-phone.sh > "try-$n.txt" 2>&1; code=$?
  frozen=no; [ -f phone-results/frozen ] && frozen=yes
  echo "TRIAL took $((SECONDS - from)) s"
  echo "TRIAL try $n: exit $code, froze $frozen, last $(grep -o 'check=.*' phone-results/output.txt | tail -1), decoder $(grep -oE 'c2\.(goldfish|android)\.(h264|avc)' phone-results/logcat.txt | sort | uniq -c | tr '\n' ' ')"
  echo "TRIAL again $n: $(grep -aohE 'NitrateChecks.*(Again: .*|Typing again)' phone-results/logcat.txt | sed 's/.*): //' | sort | uniq -c | tr '\n' ' ')"
  echo "TRIAL held $n: $(grep -a 'TaplEvents.*ACTION_UP' phone-results/logcat.txt | sed -E 's/.*eventTime=([0-9]+), downTime=([0-9]+).*/\1 \2/' | awk '{t++; if ($1-$2>=400) l++} END {print t+0, "touches,", l+0, "of 400 ms or more"}')"
  if [ $frozen = yes ]; then
    echo "TRIAL emulator process: $(ps -eo pid,stat,pcpu,etimes,comm | grep qemu || echo gone)"
    q=$(pgrep -f qemu-system | head -1)
    [ "$1" != trace ] && [ -n "$q" ] && sudo timeout 60 gdb -p "$q" -batch -ex "thread apply all bt 12" > gdb.txt 2>&1
    sleep 20; grep -vE "^\[New|^\[Thread .*exited|^warning" gdb.txt | head -400 | sed 's/^/TRACE /'
    exit 1
  fi
  if [ $code != 0 ]; then mv phone-results "failed-$n"; sed -n '/^## Failed/,/^## [^F]/p' "failed-$n/report.md" | head -12 | sed 's/^/TRIAL   /'; fi
done
exit 0
