#!/usr/bin/env python3
"""Which apps a release needs to build, from the files changed since the last release:
prints mobile=…, tv=…, desktop=…, ios=… lines (true/false).

  changed-apps.py <changed file>...

Each app is rebuilt only when something it's built from changed, so a release made of PC fixes
offers nothing to the TV (its updater only sees releases that carry its own file). Shared code
(core, app-core's common code, show-views, the Gradle setup) counts for every app; mobile-ui's
common code for the phone, the PC and the iPhone; its androidMain, desktopMain and iosMain each
for its own. Tests, documentation, the Companion (released on its own terms) and CI files count
for none. A file this doesn't know counts for every app, to be safe.
"""
import sys

APPS = ("mobile", "tv", "desktop", "ios")
ANDROID = {"mobile", "tv"}

NONE_PREFIXES = (
    "docs/", "companion/", "testing/", "devicecheck/", "tools/device-tests/", "tools/verify-apps.sh", ".github/", "tools/changed-parts.py", "tools/changed-apps.py",
    "tools/test_changed_apps.py", "tools/companion-manifest.py", "tools/trim-openapi.py", "tools/live-",
    "tools/stranded-work.sh", "tools/last-passed.py", "tools/test_last_passed.py", ".claude/",
    ".gitignore", ".gitattributes", ".editorconfig", "LICENSE",
)
TEST_PARTS = ("/src/test/", "/src/jvmTest/", "/src/commonTest/", "/src/desktopTest/", "/src/androidUnitTest/",
              "/src/androidTest/", "/src/iosTest/", "/src/androidInstrumentedTest/")

# Longest prefix first wins.
RULES = [
    ("mobile-ui/src/androidMain/", {"mobile"}),
    ("mobile-ui/src/desktopMain/", {"desktop"}),
    ("mobile-ui/src/iosMain/", {"ios"}),
    ("mobile-ui/", {"mobile", "desktop", "ios"}),
    ("app-core/src/androidMain/", ANDROID),
    ("app-core/src/desktopMain/", {"desktop"}),
    ("app-core/src/iosMain/", {"ios"}),
    ("show-views/src/androidMain/", ANDROID),
    ("show-views/src/desktopMain/", {"desktop"}),
    ("show-views/src/iosMain/", {"ios"}),
    ("baselineprofile/tv/", {"tv"}),
    ("baselineprofile/mobile/", {"mobile"}),
    ("mobile/", {"mobile"}),
    ("tv/", {"tv"}),
    ("desktop/", {"desktop"}),
    ("ios-app/", {"ios"}),
    ("iosApp/", {"ios"}),
    ("core-android/", ANDROID),
    ("ffmpeg-decoder/", ANDROID),
    ("ass-renderer/", ANDROID),
    ("dovi-converter/", ANDROID),
    ("signing/", ANDROID),
    ("tools/build-ffmpeg.sh", ANDROID),
    ("tools/build-libass.sh", ANDROID),
    ("tools/build-libdovi.sh", ANDROID),
    ("tools/build-libmpv-windows.sh", {"desktop"}),
    ("core/", set(APPS)),
    ("app-core/", set(APPS)),
    ("show-views/", set(APPS)),
    ("gradle/", set(APPS)),
]


def apps_for(path):
    if path.endswith((".md", ".pyc")) or "/__pycache__/" in path or path.startswith(NONE_PREFIXES) or any(t in path for t in TEST_PARTS):
        return set()
    for prefix, apps in sorted(RULES, key=lambda r: -len(r[0])):
        if path.startswith(prefix):
            return set(apps)
    # Root build files (build.gradle.kts, settings.gradle.kts, gradle.properties) and anything unknown.
    return set(APPS)


def apps(files):
    out = set()
    for f in files:
        out |= apps_for(f)
    return out


if __name__ == "__main__":
    chosen = apps(sys.argv[1:])
    for a in APPS:
        print(f"{a}={'true' if a in chosen else 'false'}")
