"""Tests of the side processes of detect.py (A129, detect_side.py). Usage: python -m unittest test_detect_side
The Side tests start small Python child processes (no model, no GPU)."""
import io, json, os, re, sys, tempfile, threading, types, unittest
import numpy as np
import detect, detect_side


def read(path):
    with open(path, "rb") as f:
        return f.read()


def write(path, text):
    with open(path, "w") as f:
        f.write(text)


def entry(t0, ok=True, cost=0.5):
    return {"t0": t0, "ok": ok, "cost": cost, "H": [[float(t0)]]}


class CourtPick(unittest.TestCase):
    def test_a_trusted_middle_window_is_final_at_once(self):
        self.assertEqual(detect_side.court_pick({5: entry(300)}, 10, 60, 300, 1.0, True)["t0"], 300)

    def test_a_nearer_window_that_is_not_fitted_yet_makes_the_pick_wait(self):
        # center 330: windows 5 (t0 300) and 6 (t0 360) have the same distance; the first one (5) wins
        known = {6: entry(360)}
        self.assertIsNone(detect_side.court_pick(known, 10, 60, 330, 1.0, True))
        known[5] = entry(300, ok=False)
        self.assertEqual(detect_side.court_pick(known, 10, 60, 330, 1.0, True)["t0"], 360)

    def test_a_weak_window_waits_for_best3(self):
        known = {5: entry(300, cost=1.5)}
        self.assertIsNone(detect_side.court_pick(known, 10, 60, 300, 1.0, True))
        self.assertEqual(detect_side.court_pick(known, 10, 60, 300, 1.0, False)["t0"], 300)

    def test_no_ok_window_gives_no_pick(self):
        known = {w: entry(60 * w, ok=False) for w in range(10)}
        self.assertIsNone(detect_side.court_pick(known, 10, 60, 300, 1.0, True))

    def test_an_early_pick_is_the_window_of_the_full_track(self):
        # Random tracks, fitted in the order of court_track.run (forward from the middle, then backward). An early pick
        # must be the window that detect.py takes from the full track: min(ok, |t0 - n/2|), the first of equal distance.
        rng = np.random.default_rng(1)
        for _ in range(500):
            n = int(rng.integers(61, 1500))
            nwin = -(-n // 60)
            full = {w: entry(60 * w, ok=bool(rng.random() < 0.6), cost=float(rng.choice([0.5, 1.5]))) for w in range(nwin)}
            ok = [full[w] for w in range(nwin) if full[w]["ok"]]
            want = min(ok, key=lambda e: abs(e["t0"] - n / 2)) if ok else None
            mid = int(n * float(rng.choice([0.5, 0.4, 0.6]))) // 60
            known, got = {}, None
            for w in list(range(mid, nwin)) + list(range(mid - 1, -1, -1)):
                known[w] = full[w]
                got = got or detect_side.court_pick(known, nwin, 60, n / 2, 1.0, True)
            if got is not None:
                self.assertIs(got, want)
            else:                                    # no pick: the end of the court stage writes court.json
                self.assertTrue(want is None or want["cost"] >= 1.0)


class Lines(unittest.TestCase):
    def test_the_lines_of_two_threads_do_not_mix(self):
        raw = io.StringIO()
        out = detect_side.LineOut(raw)

        def writer(tag):
            for i in range(300):
                out.write(tag)
                out.write(f" {i}")
                out.write("\n")
        ts = [threading.Thread(target=writer, args=(t,)) for t in ("@stage a", "@side b")]
        for t in ts:
            t.start()
        for t in ts:
            t.join()
        lines = raw.getvalue().splitlines()
        self.assertEqual(len(lines), 600)
        self.assertTrue(all(re.fullmatch(r"@(stage a|side b) \d+", ln) for ln in lines))


def child(code):
    """The command of a small child process that prints the protocol lines of code."""
    return [sys.executable, "-c", "import sys\ndef p(*a): print(*a, flush=True)\n" + code]


FEATURES = """
p("@side audio start")
p("a log line of the child")
p("@side audio done 1.5 kaudio")
if sys.stdin.readline().strip() == "pose":
    p("@side pose start")
    p("@side pose done 2.0 kpose")
else:
    p("@side pose notrun")
"""
COURT = """
p("@side court start")
p("@side court ready")
p("@side court done 3.0 kcourt")
p("@side court2 start")
p("@side court2 failed No refined court model (ValueError: x). The ground points use the first court model.")
"""


class SideProtocol(unittest.TestCase):
    def side(self, problem=None):
        self.lines, self.rec = [], []
        lock = threading.Lock()

        def say(*a):
            with lock:
                self.lines.append(" ".join(str(x) for x in a))
        return detect_side.Side(say, lambda *r: self.rec.append(r), lambda: problem, wrap=False)

    def test_the_app_lines_keep_the_serial_order_and_pose_waits_for_the_court(self):
        s = self.side()
        s.plan("features", ["audio", "pose"])
        s.plan("court", ["court", "court2"])
        s.announce("audio")
        s.announce("court")
        s.start("features", child(FEATURES))
        s.start("court", child(COURT))
        s.wait_court_json()
        s.wait_stages(["court", "court2"])
        self.assertEqual(s.announce("court2"), "failed")
        self.assertIn("ValueError: x", s.failed_text("court2"))
        s.wait_stages(["audio", "pose"])
        self.assertEqual(s.announce("pose"), "done")
        s.close()
        app = [ln for ln in self.lines if ln.startswith("@stage")]
        self.assertEqual(app[:2], ["@stage audio start", "@stage court start"])
        order = [app.index(x) for x in ("@stage court done 3.0", "@stage court2 start", "@stage pose start", "@stage pose done 2.0")]
        self.assertEqual(order, sorted(order))                             # the done lines of the readers can come anywhere later
        self.assertIn("@stage audio done 1.5", app)
        self.assertIn("@stage court done 3.0", app)
        self.assertIn("a log line of the child", self.lines)              # run.log has each line of a child
        self.assertEqual(sorted(self.rec), [("audio", 1.5, "kaudio"), ("court", 3.0, "kcourt"), ("pose", 2.0, "kpose")])
        s.check()                                                          # no error, no court problem

    def test_a_court_problem_stops_the_ball_stage_and_gives_no_pose(self):
        s = self.side(problem="No tennis court found in the video.")
        s.plan("features", ["audio", "pose"])
        s.plan("court", ["court"])
        s.start("features", child(FEATURES))
        s.start("court", child('p("@side court start")\np("@side court done 3.0 kcourt")'))
        s.wait_court_json()
        with self.assertRaises(detect_side.BallCancel):
            s.check()
        s.wait_stages(["audio", "pose"])
        self.assertEqual(s.status("pose"), "notrun")
        self.assertEqual(s.announce("pose"), "notrun")
        self.assertFalse([ln for ln in self.lines if ln.startswith("@stage pose")])

    def test_an_error_of_a_child_is_the_error_of_the_run(self):
        s = self.side()
        s.plan("features", ["image"])
        s.start("features", child('p("@side image start")\np("@side error image ValueError a bad picture")\nsys.exit(1)'))
        with self.assertRaises(RuntimeError) as c:
            s.wait_stages(["image"])
        self.assertEqual(type(c.exception).__name__, "ValueError")
        self.assertEqual(str(c.exception), "a bad picture")

    def test_a_child_that_stops_with_no_line_stops_the_run(self):
        s = self.side()
        s.plan("court", ["court"])
        s.start("court", child("sys.exit(2)"))
        with self.assertRaises(RuntimeError) as c:
            s.wait_stages(["court"])
        self.assertIn("exit code 2", str(c.exception))


def fake_court_track(order, windows, calls):
    """A court_track module for court_body: run() fits the windows in order with fit_window (module attribute, as
    court_track.run) and gives the track."""
    m = types.ModuleType("court_track")
    m.STEP, m.TRUST, m.BEST3 = 60, 1.0, True
    m.has_camera = lambda c: True
    m.to_H = lambda c: np.array(c, float)

    def fit_window(mid, t0, n, start, ref_cost, one=False, prev_how=None):
        calls.append(t0)
        ok, cost = windows[t0 // 60]
        return [[t0 + 0.123456789, 1.0], [2.0, 3.0]], 0.0, cost, ok, "track"
    m.fit_window = fit_window

    def run(mid):
        res = {}
        for w in order:
            c2, _, chk, ok, _ = m.fit_window(mid, w * 60, 600, None, 1.0)
            res[w] = (c2, chk, ok)
        return [{"t0": w * 60, "t1": w * 60 + 60, "H": m.to_H(res[w][0]).tolist(), "cost": float(res[w][1]), "ok": bool(res[w][2])}
                for w in range(10)]
    m.run = run
    return m


class CourtBody(unittest.TestCase):
    ORDER = [5, 6, 7, 8, 9, 4, 3, 2, 1, 0]

    def body(self, windows, early, write_json=True):
        work, calls, ready = tempfile.mkdtemp(prefix="ds_"), [], []
        saved = sys.modules.get("court_track")
        sys.modules["court_track"] = fake_court_track(self.ORDER, windows, calls)
        try:
            detect.court_body(work, 600, write_json, on_ready=(lambda: ready.append(len(calls))) if early else None)
        finally:
            if saved is None:
                del sys.modules["court_track"]
            else:
                sys.modules["court_track"] = saved
        f = os.path.join(work, "court.json")
        return work, (read(f) if os.path.exists(f) else None), ready

    def test_the_early_court_json_is_the_file_of_the_serial_run(self):
        windows = {w: (True, 0.4) for w in range(10)}
        _, serial, _ = self.body(windows, early=False)
        work, early, ready = self.body(windows, early=True)
        self.assertEqual(early, serial)
        self.assertEqual(ready, [1])                       # after the first window (the middle one, trusted)
        self.assertTrue(os.path.exists(os.path.join(work, detect.COURT_EARLY)))

    def test_a_weak_middle_window_gives_court_json_at_the_end(self):
        windows = {w: (True, 0.4) for w in range(10)}
        windows[5] = (True, 1.5)                           # weak: best3 can change it
        _, serial, _ = self.body(windows, early=False)
        _, early, ready = self.body(windows, early=True)
        self.assertEqual(early, serial)
        self.assertEqual(ready, [10])

    def test_an_existing_court_json_stays(self):
        _, data, ready = self.body({w: (True, 0.4) for w in range(10)}, early=True, write_json=False)
        self.assertIsNone(data)
        self.assertEqual(ready, [])


class Keys(unittest.TestCase):
    def setUp(self):
        self.work = tempfile.mkdtemp(prefix="ds_")
        detect.KEYS_FILE = os.path.join(self.work, "stage_keys.json")
        detect.TIMES_FILE = os.path.join(self.work, "stage_times.json")
        for d in (detect.STAGE_KEYS, detect.STAGE_S, detect.SIDE_KEYS, detect.SIDE_S):
            d.clear()
        detect.PLACED.clear()

    def test_the_side_keys_take_the_place_of_the_serial_order(self):
        detect.STAGE_KEYS["media"] = "m"
        for s in ("audio", "court", "court2"):            # the launch: placeholders
            detect.STAGE_KEYS[s] = None
            detect.STAGE_S[s] = None
            detect.PLACED.add(s)
        detect.side_record("court", 3.0, "kc")             # the reader threads, in another order
        detect.side_record("audio", 1.0, "ka")
        detect.STAGE_KEYS["netmask"] = "kn"                # the ball stage of the main process
        detect.save_keys()
        self.assertEqual(json.loads(read(detect.KEYS_FILE)), {"media": "m", "audio": "ka", "court": "kc", "netmask": "kn"})
        detect.side_move(["court", "court2"])              # court2 did not run: its placeholder goes
        detect.side_move(["audio"])
        self.assertEqual(list(detect.STAGE_KEYS.items()), [("media", "m"), ("audio", "ka"), ("court", "kc"), ("netmask", "kn")])
        self.assertEqual(list(detect.STAGE_S.items()), [("audio", 1.0), ("court", 3.0)])
        self.assertEqual(json.loads(read(detect.TIMES_FILE)), {"audio": 1.0, "court": 3.0})

    def test_the_court_record_removes_the_marker_of_the_early_court_json(self):
        marker = os.path.join(self.work, detect.COURT_EARLY)
        write(marker, "x")
        detect.side_record("audio", 1.0, "ka")
        self.assertTrue(os.path.exists(marker))
        detect.side_record("court", 3.0, "kc")
        self.assertFalse(os.path.exists(marker))

    def test_a_court_json_of_a_stopped_court_stage_goes_when_the_court_stage_runs_again(self):
        cj, marker = os.path.join(self.work, "court.json"), os.path.join(self.work, detect.COURT_EARLY)
        for runs, stays in ((False, True), (True, False)):
            write(cj, "{}")
            write(marker, "x")
            detect.court_early(self.work, runs)
            self.assertFalse(os.path.exists(marker))
            self.assertEqual(os.path.exists(cj), stays)

    def test_must_run_is_the_rule_of_stage(self):
        out = os.path.join(self.work, "o.txt")
        self.assertTrue(detect.must_run("x", [out], key="k"))
        write(out, "o")
        self.assertTrue(detect.must_run("x", [out], key="k"))
        detect.STAGE_KEYS["x"] = "k"
        self.assertFalse(detect.must_run("x", [out], key="k"))
        self.assertTrue(detect.must_run("x", [out], force=True, key="k"))
        self.assertFalse(detect.must_run("y", [out]))


if __name__ == "__main__":
    unittest.main()
