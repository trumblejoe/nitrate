"""python3 -m unittest tools/test_changed_apps.py (from the repository root)."""
import importlib.util
import os
import unittest

spec = importlib.util.spec_from_file_location("changed_apps", os.path.join(os.path.dirname(__file__), "changed-apps.py"))
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)


class ChangedApps(unittest.TestCase):
    def test_pc_only_changes_leave_the_tv_and_phone_out(self):
        self.assertEqual({"desktop"}, m.apps(["desktop/src/main/kotlin/dev/nitrate/desktop/Main.kt",
                                              "mobile-ui/src/desktopMain/kotlin/dev/nitrate/mobile/ui/Player.desktop.kt",
                                              "docs/features/windows.md", "desktop/src/test/kotlin/X.kt"]))

    def test_shared_phone_screens_go_to_phone_pc_and_iphone(self):
        self.assertEqual({"mobile", "desktop", "ios"}, m.apps(["mobile-ui/src/commonMain/kotlin/dev/nitrate/mobile/ui/HomeScreen.kt"]))

    def test_core_and_gradle_go_everywhere(self):
        self.assertEqual(set(m.APPS), m.apps(["core/src/commonMain/kotlin/X.kt"]))
        self.assertEqual(set(m.APPS), m.apps(["gradle/libs.versions.toml"]))
        self.assertEqual(set(m.APPS), m.apps(["settings.gradle.kts"]))

    def test_android_parts(self):
        self.assertEqual({"tv"}, m.apps(["tv/src/main/java/X.kt"]))
        self.assertEqual({"mobile", "tv"}, m.apps(["core-android/src/main/java/X.kt", "tools/build-ffmpeg.sh"]))
        self.assertEqual({"mobile", "tv"}, m.apps(["app-core/src/androidMain/kotlin/X.kt"]))

    def test_nothing_for_tests_docs_ci_and_the_companion(self):
        self.assertEqual(set(), m.apps(["core/src/jvmTest/kotlin/X.kt", "README.md", ".github/workflows/release.yml",
                                        "companion/Nitrate.Companion.Logic/X.cs", "testing/src/X.kt", "tools/changed-parts.py",
                                        "tools/__pycache__/changed-apps.cpython-313.pyc", ".gitignore"]))

    def test_unknown_files_count_for_every_app(self):
        self.assertEqual(set(m.APPS), m.apps(["something-new/file.txt"]))


if __name__ == "__main__":
    unittest.main()
