"""The court of a label mark in the truth (manager, after S4 E379 and S3 A171): the label page has one court H for a
fragment, so its stored metres are wrong after a camera move (m001 after 47:50). case_lib.labels gives each mark with
a pixel the court of that pixel through the match court track at the time of the mark. Usage: python -m unittest
test_label_court"""
import json, os, tempfile, unittest
import numpy as np
import ball_events
import case_lib


class LabelCourt(unittest.TestCase):
    def setUp(self):
        self.d = tempfile.mkdtemp()
        self.old = (case_lib.ROOT, case_lib.LABELS, case_lib.PUBLISHED, ball_events.court_H)
        case_lib.ROOT, case_lib.LABELS, case_lib.PUBLISHED = self.d, os.path.join(self.d, "labels"), os.path.join(self.d, "p.json")
        os.makedirs(case_lib.LABELS)
        json.dump({"fragments": [{"id": "x001", "t0": 5.0}]}, open(os.path.join(self.d, "manifest.json"), "w"))
        # a camera move at t = 100 s: before it, 1 px = 0.01 m; after it, 1 px = 0.02 m
        ball_events.court_H = lambda mid, t=None: np.diag([0.01, 0.01, 1.0]) if t < 100 else np.diag([0.02, 0.02, 1.0])
        self.ev = [{"kind": "bounce", "out": False, "t": 50.0, "px": [100.0, 200.0], "court": [9.0, 9.0]},
                   {"kind": "bounce", "out": True, "t": 150.0, "px": [100.0, 200.0], "court": [1.0, 2.0]},
                   {"kind": "shot", "end": "far", "t": 151.0},
                   {"kind": "net", "net": "stop", "t": 160.0, "px": [500.0, 500.0]}]
        json.dump({"t0": 5.0, "match": "m9999", "events": self.ev}, open(os.path.join(case_lib.LABELS, "x001.events.json"), "w"))

    def tearDown(self):
        case_lib.ROOT, case_lib.LABELS, case_lib.PUBLISHED, ball_events.court_H = self.old

    def test_each_mark_takes_the_court_of_its_time(self):
        E = case_lib.labels(lambda *a: None)["x001"]["events"]
        self.assertEqual(E[0]["court"], [1.0, 2.0])
        self.assertEqual(E[1]["court"], [2.0, 4.0])
        self.assertEqual(E[1]["pageCourt"], [1.0, 2.0])            # the value of the page stays for a comparison

    def test_a_mark_with_no_court_gets_none_and_the_raw_marks_stay(self):
        self.assertNotIn("court", case_lib.labels(lambda *a: None)["x001"]["events"][3])
        self.assertEqual(case_lib.labels(lambda *a: None, raw=True)["x001"]["events"], self.ev)


if __name__ == "__main__":
    unittest.main()
