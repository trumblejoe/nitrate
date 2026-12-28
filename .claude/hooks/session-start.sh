#!/bin/bash
# At the start of a cloud session (and on resume): bring the latest main into this session's branch,
# so work and answers start from what other sessions have already pushed (CLAUDE.md "Sessions").
# It never fails the session: anything it can't do is reported for Claude to handle.
set -uo pipefail

[ "${CLAUDE_CODE_REMOTE:-}" = "true" ] || exit 0
cd "${CLAUDE_PROJECT_DIR:-.}" || exit 0

# Only when a session starts or resumes, not mid-work (clear, compact).
source=$(sed -n 's/.*"source"[[:space:]]*:[[:space:]]*"\([a-z]*\)".*/\1/p' 2>/dev/null | head -1)
case "$source" in startup|resume|"") ;; *) exit 0 ;; esac

say() { echo "Session start (main): $*"; }

git rev-parse --git-dir >/dev/null 2>&1 || exit 0

# However this ends, name finished work left on other sessions' branches (quiet for half a day, so not
# what another session is in the middle of).
stranded() {
  local left
  left=$(timeout 60 tools/stranded-work.sh 12 2>/dev/null) || return 0
  [ -n "$left" ] || return 0
  say "work on other sessions' branches that never reached main (tell the owner in one line; CLAUDE.md \"Pushing and releasing\"):"
  head -10 <<<"$left" | sed 's/^/  /'
  [ "$(wc -l <<<"$left")" -le 10 ] || echo "  ... and more: tools/stranded-work.sh lists them all."
}
trap stranded EXIT

gitdir=$(git rev-parse --git-dir)
if [ -e "$gitdir/MERGE_HEAD" ] || [ -d "$gitdir/rebase-merge" ] || [ -d "$gitdir/rebase-apply" ]; then
  say "a merge or rebase is already under way here; main was not brought in. Finish it, then merge origin/main."
  exit 0
fi

fetched=0
for wait in 0 2 4 8; do
  sleep "$wait"
  if git fetch --quiet origin main 2>/dev/null; then fetched=1; break; fi
done
if [ "$fetched" -ne 1 ]; then
  say "could not fetch origin/main; check main yourself before relying on this branch."
  exit 0
fi

branch=$(git rev-parse --abbrev-ref HEAD)
behind=$(git rev-list --count HEAD..origin/main)
if [ "$behind" -eq 0 ]; then
  say "this branch ($branch) already has everything on main."
  exit 0
fi

if [ -n "$(git status --porcelain --untracked-files=no)" ]; then
  say "main is $behind commit(s) ahead of $branch, but there are uncommitted changes, so it was not merged. Commit them, then merge origin/main before other work."
  exit 0
fi

if git merge-base --is-ancestor HEAD origin/main; then
  if git merge --quiet --ff-only origin/main 2>/dev/null; then
    say "brought $branch up to main ($behind new commit(s): $(git log --format=%s -3 HEAD | paste -sd ';' -) ...)."
  else
    say "main is $behind commit(s) ahead of $branch and could not be fast-forwarded; merge origin/main before other work."
  fi
  exit 0
fi

# Both have moved: merge main in as the owner (CLAUDE.md: commits are the owner's, never Claude's).
if GIT_AUTHOR_NAME=trumblejoe GIT_AUTHOR_EMAIL=trumblejoe@gmail.com \
   GIT_COMMITTER_NAME=trumblejoe GIT_COMMITTER_EMAIL=trumblejoe@gmail.com \
   git merge --quiet --no-edit -m "Merge main into $branch at session start" origin/main >/dev/null 2>&1; then
  say "merged $behind commit(s) from main into $branch."
else
  conflicts=$(git diff --name-only --diff-filter=U | paste -sd ',' -)
  git merge --abort >/dev/null 2>&1
  say "merging main into $branch conflicts (${conflicts:-unknown files}); nothing was changed. Merge origin/main by hand, resolving those, before other work."
fi
exit 0
