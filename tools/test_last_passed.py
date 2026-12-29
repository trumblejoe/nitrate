"""python3 -m unittest tools/test_last_passed.py (from the repository root)."""
import importlib.util
import unittest

spec = importlib.util.spec_from_file_location("last_passed", "tools/last-passed.py")
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)


def push(android, companion="success", changes="success"):
    def check(name, result):
        return (name, "in_progress", None) if result == "running" else (name, "completed", result)
    return [check("changes", changes), check("android", android), check("companion", companion)]


class LastPassed(unittest.TestCase):
    def newest(self, *pushes):
        """Which of [pushes] (newest first) a release would be made from."""
        return m.last_passed(list(range(len(pushes))), lambda i: pushes[i])

    def test_the_newest_that_passed(self):
        self.assertEqual(0, self.newest(push("success"), push("success")))
        self.assertEqual(1, self.newest(push("failure"), push("success")))
        self.assertEqual(2, self.newest(push("running"), push("failure"), push("success")))
        self.assertEqual(1, self.newest(push("success", "failure"), push("success")))

    def test_a_skipped_part_counts_as_the_push_before(self):
        self.assertEqual(0, self.newest(push("skipped", "skipped"), push("success")))
        self.assertEqual(2, self.newest(push("skipped", "skipped"), push("failure"), push("success")))
        self.assertEqual(2, self.newest(push("skipped"), push("running"), push("success")))

    def test_passing_once_is_enough(self):
        self.assertEqual(0, self.newest(push("failure") + push("success"), push("success")))
        self.assertEqual(0, self.newest(push("running") + push("success"), push("success")))
        self.assertEqual(0, self.newest(push("skipped") + push("success"), push("failure")))

    def test_nothing_known_is_not_passed(self):
        self.assertIsNone(self.newest(push("failure"), push("skipped")))
        self.assertEqual(1, self.newest([], push("success")))
        self.assertEqual(1, self.newest(push("skipped", "skipped", changes="failure"), push("success")))


if __name__ == "__main__":
    unittest.main()
