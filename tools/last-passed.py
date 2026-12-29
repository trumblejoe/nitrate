#!/usr/bin/env python3
"""The newest commit on main whose tests passed: what a release is made from (docs/ci.md "The release desk").

  tools/last-passed.py          its hash and title, then what main has that it doesn't
  tools/last-passed.py --sha    its hash alone

A part Build skipped (nothing of it changed in that push) counts as the push before it did, so a
documentation change on top of a failing main isn't taken for passed. Exit 1: none found, or GitHub
couldn't be asked.
"""
import json
import subprocess
import sys

PARTS = ("android", "companion")


def outcome(checks, name):
    """One job's result on a commit, from (name, status, conclusion) checks. A commit can have been
    tested twice (on its session's branch, then on main): passing once is enough."""
    states = [conclusion if status == "completed" else "running" for n, status, conclusion in checks if n == name]
    for wanted in ("success", "running"):
        if wanted in states:
            return wanted
    failed = [s for s in states if s != "skipped"]
    return failed[0] if failed else ("skipped" if states else None)


def last_passed(commits, checks_of):
    """The first of [commits] (main's pushes, newest first) with every part passed, or None."""
    known = {}

    def checks(sha):
        if sha not in known:
            known[sha] = checks_of(sha)
        return known[sha]

    def passed(at, part):
        for sha in commits[at:]:
            if outcome(checks(sha), "changes") != "success":
                return False
            result = outcome(checks(sha), part)
            if result != "skipped":
                return result == "success"
        return False

    return next((sha for at, sha in enumerate(commits) if all(passed(at, p) for p in PARTS)), None)


def run(*command):
    return subprocess.run(command, check=True, capture_output=True, text=True).stdout


def main():
    repo = "repos/trumblejoe/raven"
    try:
        run("git", "fetch", "--quiet", "origin", "main")
        runs = json.loads(run("gh", "api", f"{repo}/actions/workflows/build.yml/runs?branch=main&event=push&per_page=50"))
        commits = [r["head_sha"] for r in runs["workflow_runs"]]

        def checks_of(sha):
            found = json.loads(run("gh", "api", f"{repo}/commits/{sha}/check-runs?per_page=100"))["check_runs"]
            return [(c["name"], c["status"], c["conclusion"]) for c in found]

        sha = last_passed(commits, checks_of)
        if sha is None:
            print("No commit among main's last 50 pushes passed.", file=sys.stderr)
            return 1
        run("git", "merge-base", "--is-ancestor", sha, "origin/main")
        if "--sha" in sys.argv[1:]:
            print(sha)
            return 0
        print(run("git", "log", "-1", "--format=%H %s", sha).strip())
        newer = run("git", "log", "--no-merges", "--format=  %h %s", f"{sha}..origin/main").rstrip()
        print(f"On main but not in it (not passed yet):\n{newer}" if newer else "Main has nothing newer.")
        return 0
    except subprocess.CalledProcessError as e:
        print(f"{' '.join(e.cmd)} failed: {e.stderr.strip()}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
