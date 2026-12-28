#!/bin/bash
# Lists finished work saved on session branches (claude/*) that never reached main, so none is
# forgotten when its session is archived (CLAUDE.md "Pushing and releasing").
# Usage: tools/stranded-work.sh [hours]   only branches quiet for at least that many hours (default 0: all)
# Prints one line per commit and nothing when there is none. Work that reached main another way (the
# same change, or a cherry-pick -x of it) isn't listed. Exit 1: GitHub couldn't be asked, so nothing is known.
set -uo pipefail
cd "$(git rev-parse --show-toplevel)" || exit 1
quiet=$(( ${1:-0} * 3600 ))

# A shallow clone can't tell what main has, so the whole history of commits is needed (files aren't).
deepen=()
[ "$(git rev-parse --is-shallow-repository)" = "true" ] && deepen=(--unshallow --filter=blob:none)
git fetch --quiet --prune ${deepen[@]+"${deepen[@]}"} origin \
  '+refs/heads/main:refs/remotes/origin/main' '+refs/heads/claude/*:refs/remotes/origin/claude/*' 2>/dev/null || exit 1

picked=$(git log origin/main --since='90 days ago' --grep='cherry picked from commit' --format=%B |
  sed -n 's/.*cherry picked from commit \([0-9a-f]*\).*/\1/p')
own="origin/$(git rev-parse --abbrev-ref HEAD)"
now=$(date +%s)

git for-each-ref --sort=-committerdate --format='%(refname:short) %(committerdate:unix)' refs/remotes/origin/claude |
while read -r branch at; do
  [ "$branch" = "$own" ] && continue
  [ $(( now - at )) -lt "$quiet" ] && continue
  git merge-base --is-ancestor "$branch" origin/main && continue
  git cherry origin/main "$branch" | sed -n 's/^+ //p' | while read -r commit; do
    grep -qx "$commit" <<<"$picked" && continue
    git log -1 --format="${branch#origin/}: %h %s (%cr)" "$commit"
  done
done
exit 0
