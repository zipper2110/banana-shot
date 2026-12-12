"""Tests of A190 (E414): the light "lines" stage of detect.py (court_lines.json after the court stages, its own key,
no failure of the run). Usage: python -m unittest test_detect_lines"""
import json, os, tempfile, unittest
from unittest import mock
import code_closure
import court_lines
import detect


class LinesStage(unittest.TestCase):
    def setUp(self):
        self.work = tempfile.mkdtemp(prefix="dl_")
        detect.KEYS_FILE = os.path.join(self.work, "stage_keys.json")
        detect.STAGE_KEYS.clear()
        detect.STAGE_KEYS.update({"court": "c1", "court2": "r1"})

    def tearDown(self):
        detect.STAGE_KEYS.clear()

    def test_the_key_follows_the_court_keys(self):
        k = detect.lines_key()
        detect.STAGE_KEYS["court2"] = "r2"
        self.assertNotEqual(detect.lines_key(), k)
        detect.STAGE_KEYS["court2"] = "r1"
        self.assertEqual(detect.lines_key(), k)
        detect.STAGE_KEYS["flights"] = "f9"                   # a later stage does not count
        self.assertEqual(detect.lines_key(), k)
        detect.STAGE_KEYS["court"] = "c2"
        self.assertNotEqual(detect.lines_key(), k)

    def test_the_key_has_the_code_of_court_lines(self):
        self.assertIn("court_lines.py", [os.path.basename(f) for f in code_closure.files("court_lines")])

    def test_no_other_stage_has_court_lines_in_its_key(self):
        # the new stage does not make the stages of the user's projects stale
        for name, entries in detect.STAGE_ENTRIES.items():
            self.assertNotIn("court_lines.py", [os.path.basename(f) for f in code_closure.files(*entries)], name)

    def test_the_stage_writes_the_widths_and_records_its_key(self):
        res = {"lines": court_lines.decide([]), "windows": 0}
        with mock.patch.object(court_lines, "measure", return_value=res) as m:
            self.assertTrue(detect.stage_lines(self.work, False))
            detect.stage_lines(self.work, False)              # the same key: no second run
        self.assertEqual(m.call_count, 1)
        got = json.load(open(os.path.join(self.work, "court_lines.json")))
        self.assertEqual(got["lines"]["near_base"]["flag"], "default")
        self.assertEqual(json.load(open(detect.KEYS_FILE))["lines"], detect.lines_key())

    def test_a_failure_gives_the_defaults_and_a_log_line_not_a_failed_run(self):
        lines = []
        with mock.patch.object(court_lines, "measure", side_effect=ValueError("no pictures")), \
                mock.patch.object(detect, "say", side_effect=lambda *a: lines.append(" ".join(map(str, a)))):
            self.assertFalse(detect.stage_lines(self.work, False))
        got = json.load(open(os.path.join(self.work, "court_lines.json")))
        self.assertEqual({e["flag"] for e in got["lines"].values()}, {"default"})
        self.assertEqual(got["lines"]["near_base"]["width"], court_lines.DEFAULT_BASE)
        self.assertIn("ValueError: no pictures", got["error"])
        self.assertTrue(any("court lines" in l and "default" in l for l in lines))
        self.assertNotIn("lines", detect.STAGE_KEYS)          # no key: the next run tries again


if __name__ == "__main__":
    unittest.main()
