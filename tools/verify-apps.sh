#!/usr/bin/env bash
# Has Android's own verifier check every class of the given release apps, as a phone does before running one.
#
#   tools/verify-apps.sh mobile/build/outputs/apk/release/mobile-release.apk …
#
# R8, which shrinks the release apps, can write code Android refuses. Such a class closes Raven (VerifyError) only when
# its page is opened, or fails without a word where errors are caught, and no other test finds it: debug builds aren't
# shrunk. No device or emulator is needed: the verifier (dex2oat) is taken from an Android 14 system image, whose x86-64
# programs run on Linux as they are. Needs ANDROID_HOME, debugfs (e2fsprogs) and root (or sudo) for chroot. The parts
# taken from the image (about 300 MB) are kept in VERIFIER_DIR, by default ~/.cache/raven-verifier.
set -euo pipefail

sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Set ANDROID_HOME to the Android SDK}}
root=${VERIFIER_DIR:-$HOME/.cache/raven-verifier}
image="system-images;android-34;aosp_atd;x86_64"
apexes=(com.android.art com.android.runtime com.android.i18n com.android.os.statsd com.android.conscrypt com.android.tzdata)
sudo=(); [ "$(id -u)" = 0 ] || sudo=(sudo)

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# debugfs complains that it can't give the files their owners; what matters is checked below.
take() { debugfs -R "rdump $2 $3" "$1" >/dev/null 2>&1; }

if [ ! -f "$root/ready" ]; then
  img="$sdk/${image//;//}/system.img"
  fetched=""
  if [ ! -f "$img" ]; then
    fetched=yes
    manager=$(find "$sdk/cmdline-tools" -name sdkmanager | sort -V | tail -1)
    # Tried again: a download that fails would hold up a release.
    for wait in 5 20 0; do
      if (yes || true) | "$manager" "$image" >/dev/null && [ -f "$img" ]; then break; fi
      if [ "$wait" = 0 ]; then echo "The Android system image couldn't be downloaded." >&2; exit 1; fi
      sleep "$wait"
    done
  fi
  rm -rf "$root"; mkdir -p "$root"/{system,apex,data,dev,proc}
  # The system partition, out of the image's "super" partition (its metadata: Android's liblp).
  python3 - "$img" "$work/system.img" <<'PY'
import struct, sys
with open(sys.argv[1], 'rb') as f, open(sys.argv[2], 'wb') as out:
    for start in range(0, 64 << 20, 4096):
        f.seek(start + 4096)
        if f.read(4) == b'gDla': break
    else: sys.exit('No super partition in the image')
    header_at = start + 4096 + 2 * 4096
    f.seek(header_at); header = f.read(256)
    f.seek(header_at + struct.unpack('<I', header[8:12])[0]); tables = f.read(1 << 16)
    parts, count, size, extents, _, extent_size = struct.unpack('<6I', header[80:104])
    for p in (tables[parts + i * size:] for i in range(count)):
        if p[:36].rstrip(b'\0') != b'system': continue
        _, first, number, _ = struct.unpack('<4I', p[36:52])
        for e in range(first, first + number):
            sectors, _, at, _ = struct.unpack_from('<QIQI', tables, extents + e * extent_size)
            f.seek(start + at * 512); left = sectors * 512
            while left:
                block = f.read(min(left, 1 << 24)); out.write(block); left -= len(block)
PY
  # Over 8 GB, and not needed any more.
  if [ -n "$fetched" ]; then rm -rf "$(dirname "$img")"; fi
  for part in lib64 framework; do take "$work/system.img" "/system/$part" "$root/system"; done
  mkdir "$work/apex"
  take "$work/system.img" /system/apex "$work/apex"
  for name in "${apexes[@]}"; do
    package=$(ls "$work/apex/apex/$name".*apex)
    mkdir "$work/$name" "$root/apex/$name"
    # A compressed one (.capex) holds the real one.
    unzip -qo "$package" -d "$work/$name"
    if [ -f "$work/$name/original_apex" ]; then unzip -qo "$work/$name/original_apex" -d "$work/$name"; fi
    take "$work/$name/apex_payload.img" / "$root/apex/$name"
  done
  # dex2oat's own start-up path to the linker.
  mkdir -p "$root/system/bin"; ln -sf /apex/com.android.runtime/bin/linker64 "$root/system/bin/linker64"
  test -x "$root/apex/com.android.art/bin/dex2oat64"
  touch "$root/ready"
fi

jars=""
for jar in core-oj core-libart okhttp bouncycastle apache-xml; do jars+=":/apex/com.android.art/javalib/$jar.jar"; done
jars+=":/apex/com.android.i18n/javalib/core-icu4j.jar"
for jar in framework framework-graphics ext telephony-common voip-common ims-common; do jars+=":/system/framework/$jar.jar"; done
jars+=":/apex/com.android.conscrypt/javalib/conscrypt.jar"
jars=${jars#:}
libraries=/system/lib64
for name in "${apexes[@]}"; do libraries="/apex/$name/lib64:$libraries"; done
libraries="/apex/com.android.runtime/lib64/bionic:$libraries"

for device in "null 3" "zero 5" "urandom 9" "random 8"; do
  read -r name minor <<<"$device"
  [ -e "$root/dev/$name" ] || "${sudo[@]}" mknod -m 666 "$root/dev/$name" c 1 "$minor"
done

# /proc is mounted for the verifier alone (unshare), so nothing is left mounted.
bad=0
for apk in "$@"; do
  "${sudo[@]}" rm -f "$root"/data/app.*
  cp "$apk" "$root/data/app.apk"
  code=0
  "${sudo[@]}" env -i ANDROID_ROOT=/system ANDROID_DATA=/data ANDROID_ART_ROOT=/apex/com.android.art \
    ANDROID_I18N_ROOT=/apex/com.android.i18n ANDROID_TZDATA_ROOT=/apex/com.android.tzdata \
    LD_LIBRARY_PATH="$libraries" \
    /usr/bin/unshare --mount /bin/sh -c 'PATH=/usr/sbin:/usr/bin:/sbin:/bin; mount -t proc proc "$1/proc"; exec chroot "$@"' sh "$root" /apex/com.android.art/bin/dex2oat64 \
    --runtime-arg "-Xbootclasspath:$jars" --runtime-arg "-Xbootclasspath-locations:$jars" --runtime-arg -Xuse-stderr-logger \
    --runtime-arg -Xms16m --runtime-arg -Xmx256m --boot-image=/nonexistent/boot.art --android-root=/system \
    --instruction-set=x86_64 --compiler-filter=verify --dex-file=/data/app.apk --dex-location=/data/app.apk \
    --oat-file=/data/app.odex > "$work/log.txt" 2>&1 || code=$?
  if [ "$code" != 0 ] || [ ! -s "$root/data/app.odex" ]; then
    echo "$apk: the verifier itself failed ($code):"; tail -20 "$work/log.txt"; bad=1
  elif grep -q "failed to verify" "$work/log.txt"; then
    echo "$apk: Android refuses this code (the names are in the build's outputs/mapping/release/mapping.txt):"
    grep "failed to verify" "$work/log.txt" | sed 's/^[^]]*\] /  /'
    bad=1
  else
    echo "$apk: Android accepts all of its code."
  fi
done
"${sudo[@]}" rm -f "$root"/data/app.*
exit "$bad"
