#!/bin/bash
# Installs XcodeGen's own ready-made build (it runs on Intel and Apple-chip Macs) on a GitHub Mac.
# Homebrew has none for Intel Macs any more and compiled it from source, six minutes every build.
# A new version needs its checksum here too.
set -euo pipefail
version=2.49.1
sha256=85a9fc411a8d0c1679093b9cd56f6cc4d6b360758eb8a0819cc730e10730f63b
cd "$RUNNER_TEMP"
curl -sfL --retry 4 -o xcodegen.zip "https://github.com/yonaskolb/XcodeGen/releases/download/$version/xcodegen.zip"
echo "$sha256  xcodegen.zip" | shasum -a 256 -c
unzip -q xcodegen.zip
echo "$RUNNER_TEMP/xcodegen/bin" >> "$GITHUB_PATH"
"$RUNNER_TEMP/xcodegen/bin/xcodegen" --version
