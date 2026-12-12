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


class Banner(unittest.TestCase):
    """A188: the banner text of an error (the kind and the event) and the pixel of a hit."""

    def test_the_banner_names_the_kind_and_the_event(self):
        B = L.error_banner
        self.assertEqual(B("missed", "bounce", lab={"court": [1.0, -5.0], "out": False}), "missed bounce (near)")
        self.assertEqual(B("missed", "bounce", lab={"court": [5.0, 8.0], "out": True, "seen": False}), "missed bounce (far, out, hidden)")
        self.assertEqual(B("missed", "hit", lab={"kind": "serve", "end": "far"}), "missed serve (far)")
        self.assertEqual(B("missed", "net", lab={"net": "cord"}), "missed net (cord)")
        self.assertEqual(B("wrongInOut", "bounce", lab={"out": False}, det={"court": [4.6, 3.0]}), "wrong in/out: label in, detection out")
        self.assertEqual(B("wrongName", "hit", lab={"end": "near"}, det={"near": False}), "wrong hitter: label near, detection far")
        self.assertEqual(B("falseExtra", "bounce", det={"court": [0.0, 12.5]}), "false bounce (far, out)")
        self.assertEqual(B("betweenPoints", "net", det={"kind": "net"}), "between points: net (net)")
        self.assertEqual(B("falseExtra", "hit", det={"near": True}), "false hit (near)")

    def test_a_hit_takes_the_ball_path_point_at_its_time(self):
        ball = [[10.0, 100.0, 200.0, 1], [10.0167, 110.0, 205.0, 1], [10.5, 500.0, 300.0, 2]]
        self.assertEqual(L.path_px(ball, 10.02), [110.0, 205.0])
        self.assertIsNone(L.path_px(ball, 10.25))                       # no path point within 0.05 s
        self.assertIsNone(L.path_px([], 10.0))
        self.assertEqual((L.side_of([0, 3.0]), L.side_of([0, -3.0]), L.side_of(None)), ("far", "near", None))


class OneMark(unittest.TestCase):
    """A188 (user): a clean match draws one mark (the detection); an error pair keeps both marks."""

    def test_only_a_clean_match_with_a_detection_pixel_draws_one_mark(self):
        shots = [{"px": [10, 10]}, {"px": None}]
        bounces = [{"px": [20, 20]}, {"px": [30, 30]}]
        labels = [{"kind": "serve", "res": "found", "pair": 0, "pairError": False},     # clean: one mark
                  {"kind": "shot", "res": "found", "pair": 1, "pairError": False},      # the detection has no pixel
                  {"kind": "bounce", "res": "found", "pair": 0, "pairError": True},     # wrong in/out: both marks
                  {"kind": "bounce", "res": "found", "pair": 1, "pairError": False},    # clean: one mark
                  {"kind": "bounce", "res": "missed", "pair": None},                    # a miss: the label mark
                  {"kind": "net", "res": "found", "pair": 0}]                           # a net keeps its label mark
        L.one_mark(labels, shots, bounces)
        self.assertEqual([e["oneMark"] for e in labels], [True, False, False, True, False, False])
        self.assertEqual([s["oneMark"] for s in shots] + [b["oneMark"] for b in bounces], [True, False, False, True])


class LabelPage(unittest.TestCase):
    """A188: the label page from the lab dashboard (only its own files), and fresh labels after a save."""

    def test_only_the_files_of_the_label_page_are_served(self):
        old = L.WS
        L.WS = tempfile.mkdtemp()
        try:
            for rel in ("s4/events/manifest.js", "s1/cases/frags/s001/clip.mp4", "s4/events/secret.json"):
                os.makedirs(os.path.dirname(os.path.join(L.WS, rel)), exist_ok=True)
                open(os.path.join(L.WS, rel), "w").write("x")
            self.assertTrue(L.label_ws_file("s4/events/label_events.html")[0].endswith("label_events.html"))
            self.assertEqual(L.label_ws_file("s4/events/manifest.js")[1], "text/javascript; charset=utf-8")
            self.assertEqual(L.label_ws_file("s1/cases/frags/s001/clip.mp4")[1], "video/mp4")
            for rel in ("s4/events/secret.json", "s4/events/../../s1/x.mp4", "s1/cases/frags/../../x/clip.mp4", "C:/Windows/win.ini"):
                self.assertIsNone(L.label_ws_file(rel), rel)
        finally:
            L.WS = old

    def test_the_labels_are_read_again_after_a_label_file_changes(self):
        import time
        import case_lib
        old = (case_lib.LABELS, case_lib.labels)
        d = tempfile.mkdtemp()
        reads = []
        try:
            case_lib.LABELS = d
            case_lib.labels = lambda warn=None, raw=False: reads.append(1) or {"n": len(reads)}
            f = os.path.join(d, "s001.events.json")
            open(f, "w").write("{}")
            self.assertEqual(L.labels(), L.labels())
            self.assertEqual(len(reads), 1)                               # the cache
            open(f, "w").write('{"events": []}')                          # the user saves a change
            os.utime(f, (time.time() + 5, time.time() + 5))
            self.assertEqual(L.labels(), {"n": 2})
        finally:
            case_lib.LABELS, case_lib.labels = old


class LabelFiles(unittest.TestCase):
    """A188: the label page on the lab dashboard reads and writes the label files through the server."""

    def setUp(self):
        self.old = (L.LABEL_DIR, L.label_ids)
        self.d = tempfile.mkdtemp()
        L.LABEL_DIR = os.path.join(self.d, "labels")
        os.makedirs(L.LABEL_DIR)
        L.label_ids = lambda: {"m001", "s017"}

    def tearDown(self):
        L.LABEL_DIR, L.label_ids = self.old

    def doc(self, saved, fid="m001", n=0):
        return json.dumps({"kind": "bananashot-event-labels", "fragment": fid, "savedAt": saved, "events": [{}] * n}, indent=1)

    def path(self, name):
        return os.path.join(L.LABEL_DIR, name)

    def test_only_label_files_of_known_fragments(self):
        for name in ("x9.events.json", "m001.json", "../m001.events.json", "m001.events.json/../a", "sides_m1015.json",
                     "C:/m001.events.json", "m001.mapped.json"):
            code, _ = L.write_label(name, self.doc("2026-12-12T10:00:00Z"))
            self.assertEqual(code, 400, name)
        self.assertEqual(os.listdir(L.LABEL_DIR), [])
        self.assertIsNone(L.read_label("../labels/m001.events.json"))

    def test_the_doc_must_be_a_label_doc_of_the_same_fragment(self):
        self.assertEqual(L.write_label("m001.events.json", "{not json")[0], 400)
        self.assertEqual(L.write_label("m001.events.json", self.doc("2026-12-12T10:00:00Z", fid="s017"))[0], 400)
        self.assertEqual(L.write_label("m001.events.json", json.dumps({"fragment": "m001", "savedAt": "x"}))[0], 400)
        self.assertEqual(os.listdir(L.LABEL_DIR), [])

    def test_write_and_read(self):
        self.assertEqual(L.read_label("m001.events.json"), None)
        text = self.doc("2026-12-12T10:00:00Z")
        self.assertEqual(L.write_label("m001.events.json", text)[0], 200)
        self.assertEqual(L.read_label("m001.events.json"), text.encode("utf-8"))
        open(self.path("s017.mapped.json"), "w").write("{}")
        self.assertEqual(L.read_label("s017.mapped.json"), b"{}")              # the page reads mapped marks too

    def test_an_older_copy_never_overwrites_a_newer_file(self):
        new = self.doc("2026-12-12T10:00:05Z", n=3)
        open(self.path("m001.events.json"), "w", encoding="utf-8", newline="").write(new)
        code, body = L.write_label("m001.events.json", self.doc("2026-12-12T10:00:00Z", n=1))
        self.assertEqual(code, 409)
        self.assertEqual(json.loads(body)["savedAt"], "2026-12-12T10:00:05Z")
        self.assertEqual(open(self.path("m001.events.json"), encoding="utf-8", newline="").read(), new)
        self.assertEqual(L.write_label("m001.events.json", json.dumps({"kind": "bananashot-event-labels", "fragment": "m001"}))[0], 400)   # no savedAt

    def test_a_backup_before_an_overwrite(self):
        first, second = self.doc("2026-12-12T10:00:00Z", n=1), self.doc("2026-12-12T10:00:09Z", n=2)
        self.assertEqual(L.write_label("m001.events.json", first)[0], 200)
        self.assertFalse(os.path.isdir(L.label_backup_dir()))                   # a new file: nothing to keep
        self.assertEqual(L.write_label("m001.events.json", second)[0], 200)
        baks = os.listdir(L.label_backup_dir())
        self.assertEqual(len(baks), 1)
        self.assertTrue(baks[0].startswith("m001.events.") and baks[0].endswith(".json"))
        self.assertEqual(open(os.path.join(L.label_backup_dir(), baks[0]), encoding="utf-8", newline="").read(), first)
        self.assertEqual(open(self.path("m001.events.json"), encoding="utf-8", newline="").read(), second)
        self.assertEqual(sorted(os.listdir(L.LABEL_DIR)), ["m001.events.json"])  # the backups are not in the label folder
        self.assertEqual(L.write_label("m001.events.json", second)[0], 200)      # the same text again: no new backup
        self.assertEqual(len(os.listdir(L.label_backup_dir())), 1)


class MatchLabels(unittest.TestCase):
    """E448: two label files of the same match overlap (m001 and s024): each user mark is used once."""

    def lab(self):
        ev = lambda *ts: [{"kind": "shot", "t": t} for t in ts]
        return {"m001": {"match": "m1015", "labelWindow": [100, 200], "savedAt": "2026-12-11", "events": ev(110, 150.3096, 190)},
                "s024": {"match": "m1015", "labelWindow": [140, 220], "savedAt": "2026-11-29", "events": ev(150.3262, 150.3096, 210)},
                "s099": {"match": "m1020", "labelWindow": [100, 200], "savedAt": "2026-12-12", "events": ev(150)}}

    def test_the_own_fragment_first_others_only_outside_its_window(self):
        got = [(e["t"]) for e in L.match_labels(self.lab(), "m1015", 100, 220, own="m001")]
        self.assertEqual(got, [110, 150.3096, 190, 210])          # s024: 1 frame off and the same time dropped; 210 kept

    def test_with_no_own_fragment_the_newest_file_first(self):
        got = [(e["t"]) for e in L.match_labels(self.lab(), "m1015", 100, 220)]
        self.assertEqual(got, [110, 150.3096, 190, 210])
        lab = self.lab()
        lab["s024"]["savedAt"] = "2026-12-12"
        got = [(e["t"]) for e in L.match_labels(lab, "m1015", 100, 220)]
        self.assertEqual(got, [110, 150.3096, 150.3262, 210])     # s024 newer: its marks in 140-220, m001 outside

    def test_the_range(self):
        self.assertEqual([e["t"] for e in L.match_labels(self.lab(), "m1015", 120, 200, own="m001")], [150.3096, 190])


class CourtLines(unittest.TestCase):
    """E461: the court lines for the drawing are the rectangles of court_lines.rects (S3), with the widths measured
    for the court (the app stage court_lines.json, else the lab file of S3) or the defaults of court_lines."""

    def setUp(self):
        self.old = (L.LINES_LAB, L._app_folder)
        self.d = tempfile.mkdtemp()
        L.LINES_LAB = self.d
        L._app_folder = lambda video: None

    def tearDown(self):
        L.LINES_LAB, L._app_folder = self.old

    def rects(self, video):
        return {x[0]: tuple(x[1:]) for x in L.court_line_rects(video)["rects"]}

    def want(self, widths=None):
        import court_lines
        return {n: (x0, y0, x1, y1) for n, ((x0, y0), (x1, y1)) in court_lines.rects(widths).items()}

    def test_no_file_the_defaults_of_court_lines(self):
        r = L.court_line_rects("m9999")
        self.assertEqual(r["source"], "defaults")
        self.assertEqual(self.rects("m9999"), self.want())
        self.assertEqual(len(r["rects"]), 11)                           # 9 lines and 2 centre marks

    def test_the_measured_widths_of_the_court(self):
        lines = {"near_base": {"width": 0.0746, "flag": "sure"}, "far_base": {"width": 0.0746, "flag": "copied"},
                 "center": {"width": 0.0537, "flag": "sure"}}
        json.dump({"lines": lines}, open(os.path.join(self.d, "m1015.json"), "w"))
        r = L.court_line_rects("m1015")
        self.assertTrue(r["source"].endswith("m1015.json"))
        got = self.rects("m1015")
        self.assertEqual(got, self.want(lines))
        self.assertAlmostEqual(got["near_base"][3] - got["near_base"][1], 0.0746)   # the measured paint, not 5 cm

    def test_the_app_stage_file_first(self):
        app = tempfile.mkdtemp()
        json.dump({"lines": {"center": {"width": 0.04}}}, open(os.path.join(app, "court_lines.json"), "w"))
        json.dump({"lines": {"center": {"width": 0.06}}}, open(os.path.join(self.d, "iphone.json"), "w"))
        L._app_folder = lambda video: app
        got = self.rects("iphone")
        self.assertAlmostEqual(got["center"][2] - got["center"][0], 0.04)


class CourtTrack(unittest.TestCase):
    """E461: the court track of the page has the refined model of a window (ground) when the window has one."""

    def test_ground(self):
        import ball_events
        old = ball_events.court_windows
        I = [[1, 0, 0], [0, 1, 0], [0, 0, 1]]
        ball_events.court_windows = lambda folder: [
            {"t0": 0, "t1": 60, "H": I},
            {"t0": 60, "t1": 120, "H": I, "ground": {"H": I, "H_near": I, "H_far": I, "refine": {"done": True}}}]
        try:
            tr = L._court_track("m9999", 10, 100)
        finally:
            ball_events.court_windows = old
        self.assertNotIn("ground", tr[0])
        self.assertEqual(sorted(tr[1]["ground"]), ["H", "H_far", "H_near"])


class CacheLimit(unittest.TestCase):
    """E463: the per-video caches keep only the CACHE_LIMIT most recently used entries."""

    def test_lru(self):
        old = dict(L._cache), dict(L.CACHE_LIMIT)
        try:
            L._cache.clear()
            L.CACHE_LIMIT["det"] = 2
            made = []
            get = lambda v: L._cached(("det", v), [], lambda: made.append(v) or v)
            get("a"); get("b"); get("a"); get("c")                     # b is the least recently used
            self.assertEqual(sorted(k[1] for k in L._cache if k[0] == "det"), ["a", "c"])
            get("a")
            self.assertEqual(made, ["a", "b", "c"])                    # a was kept
            get("b")
            self.assertEqual(made, ["a", "b", "c", "b"])               # b was made again
            L._cached(("labels",), [], lambda: 1)
            self.assertIn(("labels",), L._cache)                        # no limit for one-entry keys
        finally:
            L._cache.clear(); L._cache.update(old[0]); L.CACHE_LIMIT.clear(); L.CACHE_LIMIT.update(old[1])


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
