"""The court track of a page row (manager, after S4 E388): case_manifest adds "courtTrack" (the court windows of the
match around the label window) and keeps it out of rowHash. Usage: python -m unittest test_page_court_track"""
import hashlib, json, os, tempfile, unittest
import ball_events
import case_manifest
import lab


class PageCourtTrack(unittest.TestCase):
    def setUp(self):
        self.old = (ball_events.court_windows, lab.mdir)
        lab.mdir = lambda mid: "nowhere"
        W = lambda a, b, k: {"t0": a, "t1": b, "H": [[k, 0, 0], [0, k, 0], [0, 0, 1]], "ok": True}
        ball_events.court_windows = lambda folder, log=None: [W(0, 60, 1.0), W(60, 120, 2.0), W(120, 180, 3.0), W(500, 560, 4.0)]

    def tearDown(self):
        ball_events.court_windows, lab.mdir = self.old

    def row(self):
        return {"id": "x001", "match": "m9999", "clip": "none.mp4", "t0": 100.0, "courtH": [[1, 0, 0], [0, 1, 0], [0, 0, 1]],
                "span": [130.0, 150.0], "labelWindow": [125.0, 160.0]}

    def test_the_row_gets_the_windows_near_its_label_window_and_the_same_row_hash(self):
        out = tempfile.mkdtemp()
        old = self.row()
        old_hash = hashlib.sha256(json.dumps({k: v for k, v in old.items() if k != "labelWindow"}, sort_keys=True).encode()).hexdigest()[:16]
        man = {"version": 1, "fragments": [self.row()]}
        case_manifest.finish(man, out)
        r = man["fragments"][0]
        self.assertEqual([w["t0"] for w in r["courtTrack"]], [60, 120])       # 125 - 60 to 160 + 60 s
        self.assertEqual(r["rowHash"], old_hash)                               # saved marks stay valid

    def test_a_match_with_no_track_gets_no_field(self):
        ball_events.court_windows = lambda folder, log=None: (_ for _ in ()).throw(OSError("no file"))
        man = {"version": 1, "fragments": [self.row()]}
        case_manifest.finish(man, tempfile.mkdtemp())
        self.assertNotIn("courtTrack", man["fragments"][0])


if __name__ == "__main__":
    unittest.main()
