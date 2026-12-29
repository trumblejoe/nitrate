#!/usr/bin/env bash
# Keeps the native libraries Raven compiles itself (FFmpeg, libass, libdovi, the Windows libmpv)
# as files on the fixed "build-deps" GitHub release, named after a hash of the script that builds
# each, so a release builds one only when its script changes.
#
# They used to sit in the Actions cache, which holds at most 10 GB per repository and drops the least
# recently used first: a busy day of pushes (each Build saving its Gradle files) pushed them out
# within hours, and the next release rebuilt them all (5 to 8 minutes). Release files are never
# dropped on their own.
#
#   tools/build-deps.sh get <name> <hash> <folder>   unpacks the saved copy into <folder> if there is
#                                                   one; writes hit=true/false to $GITHUB_OUTPUT
#   tools/build-deps.sh put <name> <hash> <folder>   saves <folder> (after building it)
#
# Needs GH_TOKEN (the workflow's token, with contents: write) and GH_REPO.
set -euo pipefail

action=$1
name=$2
hash=$3
folder=$4
tag=build-deps
asset="$name-${hash:0:16}.tar.gz"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

case "$action" in
  get)
    if gh release download "$tag" --pattern "$asset" --dir "$work" 2>/dev/null && [ -f "$work/$asset" ]; then
      mkdir -p "$folder"
      tar -xzf "$work/$asset" -C "$folder"
      echo "Using the saved $asset"
      echo "hit=true" >> "${GITHUB_OUTPUT:-/dev/null}"
    else
      echo "No saved $asset: it will be built"
      echo "hit=false" >> "${GITHUB_OUTPUT:-/dev/null}"
    fi
    ;;
  put)
    tar -czf "$work/$asset" -C "$folder" .
    gh release view "$tag" >/dev/null 2>&1 || gh release create "$tag" --title "Build dependencies" --latest=false \
      --notes "Native libraries Raven's release builds compile themselves (FFmpeg, libass, libdovi, libmpv for Windows), kept between releases by tools/build-deps.sh. Not for installing."
    # Two jobs may build the same one at once; the second upload replaces the first (same content).
    # Uploading at the same moment, one can be refused (HTTP 404): tried again, and it's only a saved
    # copy, so what was built is still used when it can't be saved.
    for wait in 5 15 0; do
      if gh release upload "$tag" "$work/$asset" --clobber; then break; fi
      if [ "$wait" = 0 ]; then
        echo "::warning::Couldn't save $asset; the next run builds it again."
        exit 0
      fi
      sleep "$wait"
    done
    echo "Saved $asset"
    ;;
  *)
    echo "usage: $0 get|put <name> <hash> <folder>" >&2
    exit 2
    ;;
esac
