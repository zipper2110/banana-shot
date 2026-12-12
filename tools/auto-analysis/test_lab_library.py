"""A186 lab review pages: lab_library.py (the catalog, the item data, the comments, the media path).
Usage: python -m unittest test_lab_library"""
import json, os, tempfile, unittest
import lab_library as L


def frag(**kw):
    f = {"labeled": True, "window": [10.0, 40.0],
         "rallies": {"matched": 3, "marked": 4},
         "serves": {"serverOk": 3, "points": 4, "faultOk": 1, "faultN": 2, "lastOk": 2, "lastN": 3},
         "hits": {"matched": 8, "labeled": 10, "hitterOk": 7, "missed": [12.0, 30.5], "false": [20.0]},
         "bounces": {"matched": 5, "labeled": 7, "seenLabeled": 6, "seenMatched": 5, "hiddenLabeled": 1, "hiddenMatched": 0,
                     "missed": [14.0, 33.0], "false": [21.0, 22.0]},
         "nets": {"matched": 1, "labeled": 1, "kindOk": 0, "missed": [], "false": []},
         "errors": {"inOutN": 5, "inOutOk": 4}}
    f.update(kw)
    return f


class Comments(unittest.TestCase):
    def setUp(self):
        self.old = L.COMMENTS
        L.COMMENTS = os.path.join(tempfile.mkdtemp(), "c.json")

    def tearDown(self):
        L.COMMENTS = self.old

    def test_a_comment_at_a_time_and_a_general_comment_are_saved_with_the_label_page_time(self):
        a = L.add_comment("m001", 2614.45, " look at the bounce ")
        b = L.add_comment("m001", None, "general")
        saved = json.load(open(L.COMMENTS, encoding="utf-8"))
        self.assertEqual([c["text"] for c in saved], ["look at the bounce", "general"])
        self.assertEqual(a["time"], "43:34.450")
        self.assertIsNone(b["t"])
        self.assertNotEqual(a["id"], b["id"])
        self.assertFalse(a["seen"])

    def test_an_empty_text_or_no_item_is_refused(self):
        with self.assertRaises(ValueError):
            L.add_comment("m001", 1.0, "  ")
        with self.assertRaises(ValueError):
            L.add_comment("", 1.0, "x")
        self.assertEqual(L.comments(), [])


class Measures(unittest.TestCase):
    def test_the_categories_are_right_over_labeled(self):
        m = L.fragment_measures(frag())
        self.assertEqual(m["points"], [3, 4])
        self.assertEqual(m["hits"], [8, 10])
        self.assertEqual(m["bouncesSeen"], [5, 6])
        self.assertEqual(m["bouncesHidden"], [0, 1])
        self.assertEqual(m["inOut"], [4, 5])
        self.assertEqual(m["lastEnd"], [2, 3])
        self.assertIsNone(m["winner"])

    def test_the_error_kinds(self):
        e = L.fragment_errors(frag())
        self.assertEqual(e, {"missed": 4, "wrongName": 2, "wrongInOut": 1, "falseExtra": 3, "notLabeled": 0, "betweenPoints": 0})

    def test_a_false_extra_counts_only_for_the_labeled_kinds_and_time(self):
        # marks: a serve at 12 and a bounce at 14 (no net marks); the last mark + 1 s = 15 s
        evs = [{"kind": "serve", "t": 12.0}, {"kind": "bounce", "t": 14.0}]
        f = frag(hits=dict(frag()["hits"], false=[13.0, 30.0]),          # 13: labeled; 30: after the last mark
                 bounces=dict(frag()["bounces"], false=[14.5, 21.0]),     # 14.5: labeled; 21: after the last mark
                 nets=dict(frag()["nets"], false=[12.5]))                 # no net marks: not labeled
        e = L.fragment_errors(f, evs)
        self.assertEqual((e["falseExtra"], e["notLabeled"]), (2, 3))
        self.assertEqual(L.fragment_errors(f, [])["notLabeled"], 5)       # no marks: nothing is labeled
        self.assertEqual(L.label_scope(evs, 10.0), [{"from": 10.0, "to": 15.0, "groups": ["bounces", "hits"]}])

    def test_an_extra_between_points_is_apart_unless_a_detected_row_holds_it(self):
        # point 1: serve 12, bounce 14 (11.5 to 15 s); point 2: serve 30, shot 31 (29.5 to 32 s); a detected row 21 to 25 s
        evs = [{"kind": "serve", "t": 12.0}, {"kind": "bounce", "t": 14.0}, {"kind": "serve", "t": 30.0}, {"kind": "shot", "t": 31.0}]
        f = frag(hits=dict(frag()["hits"], false=[31.5, 18.5]),            # a chain shot: always a false extra
                 bounces=dict(frag()["bounces"], false=[14.5, 18.0, 22.0]),  # in point 1; between points; in the detected row
                 nets=dict(frag()["nets"], false=[]))
        e = L.fragment_errors(f, evs, rows=[{"start": 21.0, "end": 25.0}])
        self.assertEqual((e["falseExtra"], e["betweenPoints"], e["notLabeled"]), (4, 1, 0))
        self.assertEqual(L.point_spans(evs), [[11.5, 15.0], [29.5, 32.0]])
        self.assertEqual(L.fragment_errors(f, evs)["betweenPoints"], 0)    # rows not known: no between points

    def test_a_fragment_with_no_labels_has_no_measures(self):
        self.assertEqual(L.fragment_measures(frag(labeled=False)), {})
        self.assertEqual(L.fragment_errors(None), {})

    def test_serves_found_are_the_labeled_serves_in_the_window_minus_the_missed(self):
        evs = [{"kind": "serve", "t": 12.0}, {"kind": "serve", "t": 25.0}, {"kind": "serve", "t": 50.0}, {"kind": "shot", "t": 13.0}]
        self.assertEqual(L.serve_found(frag(), evs), [1, 2])


class Status(unittest.TestCase):
    def test_the_worst_verdict_is_the_status(self):
        self.assertEqual(L.case_status(["pass", "fail", "stale"]), "fail")
        self.assertEqual(L.case_status(["pass", "skip"]), "skip")
        self.assertEqual(L.case_status(["pass"]), "pass")
        self.assertEqual(L.case_status([]), "no run")

    def test_the_case_kind_gives_the_category(self):
        self.assertEqual(L.case_category("truth-judge"), "winner")
        self.assertEqual(L.case_category("serve-fault"), "faults")


class Json(unittest.TestCase):
    def test_a_value_that_is_not_finite_becomes_null(self):
        self.assertEqual(json.loads(L.dumps({"land": [float("nan"), float("inf"), 1.5]})), {"land": [None, None, 1.5]})


class BallTrack(unittest.TestCase):
    """A187, E446: the page draws the linked path of the blob file that the detection used."""

    def test_the_linked_path_drops_a_one_frame_spike_that_the_best_blob_would_draw(self):
        import numpy as np
        rows = [[f, 400.0 + 10 * f, 500.0 + 4 * f, 0.6, 0.6] for f in range(30)]
        rows.append([15, 1500.0, 100.0, 0.95, 0.95])                     # a far blob with a better score in one frame
        p = L.linked_path(np.array(rows))
        self.assertEqual(len(p), 30)
        self.assertLess(float(np.abs(p[:, 1] - (400 + 10 * p[:, 0])).max()), 1e-6)

    def test_the_blob_file_is_the_one_of_the_detection(self):
        import numpy as np
        import ball_full, lab
        old = (lab.mdir, L._app_folder)
        d = tempfile.mkdtemp()
        try:
            lab.mdir = lambda mid: d
            start, dur = ball_full.WINDOWS["m1015"]
            for tag in ("", "_e27"):                                     # the old file and the E27 file
                np.save(os.path.join(d, f"wasb_{start}_{dur}_s0.35{tag}_k2.npy"), np.zeros((1, 5)))
            self.assertTrue(L.blob_source("m1015")[0].endswith("_e27_k2.npy"))
            app = tempfile.mkdtemp()
            json.dump({"flights": "_ball_e38_dim_9becffcf_dd297cbf"}, open(os.path.join(app, "stage_keys.json"), "w"))
            for h in ("00201b5e", "9becffcf"):
                np.save(os.path.join(app, f"wasb_0_5546_s0.35_ball_e38_dim_{h}_k2.npy"), np.zeros((1, 5)))
            L._app_folder = lambda video: app
            path, start, folder = L.blob_source("iphone0317")
            self.assertTrue(path.endswith("_dim_9becffcf_k2.npy"))
            self.assertEqual((start, folder), (0.0, app))
        finally:
            lab.mdir, L._app_folder = old


class BallTrackM001(unittest.TestCase):
    """S5 E451 case (A187): at m001 page times 44:10.700, 44:11.817 and 44:11.850 the drawn ball point is the _e27 linked
    path, within 5 px. The old drawing put (880, 766), (112, 458) and (114, 457) there (the last two: the umpire chair
    canopy). Needs the lab data of m1015; else it skips."""

    def test_the_drawn_points_are_on_the_e27_linked_path(self):
        import math
        src = L.blob_source("m1015")
        if src is None:
            self.skipTest("no m1015 _e27 blob file on this PC")
        bt = L._ball_track("m1015", 2645.0, 2655.0)
        for t, (x, y) in ((2650.700, (998, 469)), (2651.817, (822, 564)), (2651.850, (811, 543))):
            r = min(bt, key=lambda r: abs(r[0] - t))
            self.assertLess(abs(r[0] - t), 0.009, L.fmt(t))                 # the frame of that time (1/60 s frames)
            self.assertLess(math.hypot(r[1] - x, r[2] - y), 5.0, (L.fmt(t), r))


class MediaPath(unittest.TestCase):
    def setUp(self):
        self.old = L.manifest
        L.manifest = lambda: {}

    def tearDown(self):
        L.manifest = self.old

    def test_an_unknown_item_or_a_path_gives_no_file(self):
        self.assertIsNone(L.media_path("no-such-item"))
        self.assertIsNone(L.media_path("../../Windows/win.ini"))
        self.assertIsNone(L.media_path("C:/Windows/win.ini"))


if __name__ == "__main__":
    unittest.main()
