#!/bin/bash
# Generates the Xcode project and fetches its Swift packages (MPVKit, Google Cast, Readium) into
# iosApp/build/SourcePackages, where the build reads them with no network.
# Run before the long Kotlin build, so a failed download costs minutes, not an hour. GitHub's
# downloads drop now and then ("The network connection was lost", December 2026) and SwiftPM's
# shared clone cache can be left half-written, so each failed try starts again from clean caches.
set -euo pipefail
cd "$(dirname "$0")/../iosApp"
xcodegen generate
for attempt in 1 2 3 4; do
  if xcodebuild -resolvePackageDependencies -project Nitrate.xcodeproj -scheme Nitrate \
       -clonedSourcePackagesDirPath build/SourcePackages; then
    exit 0
  fi
  echo "Swift packages: try $attempt failed; clearing the caches and trying again."
  rm -rf build/SourcePackages ~/Library/Caches/org.swift.swiftpm ~/Library/org.swift.swiftpm
  sleep $((attempt * 20))
done
echo "Swift packages could not be fetched after 4 tries." >&2
exit 1
