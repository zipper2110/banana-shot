"""Tests of the side processes of detect.py (A129, detect_side.py). Usage: python -m unittest test_detect_side
The Side tests start small Python child processes (no model, no GPU)."""
import importlib.util, io, json, os, re, subprocess, sys, tempfile, threading, time, types, unittest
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


HERE = os.path.dirname(os.path.abspath(__file__))


def child(code, beat=None):
    """The command of a small child process that prints the protocol lines of code. JOB is its job file (sys.argv[1]).
    beat: the heartbeat seconds (detect_side.child_setup); None: no child_setup (no heartbeat, no parent watch)."""
    head = f"import sys, time\nsys.path.insert(0, {HERE!r})\nimport detect_side\nJOB = sys.argv[1]\ndef p(*a): print(*a, flush=True)\n"
    if beat is not None:
        head += f"detect_side.HEARTBEAT_S = {beat}\ndetect_side.child_setup(p)\n"
    return [sys.executable, "-c", head + code]


FEATURES = """
p("@side audio start")
p("a log line of the child")
p("@side audio done 1.5 kaudio")
if detect_side.wait_command(JOB, poll=0.05) == "pose":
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
    def side(self, problem=None, **kw):
        self.lines, self.rec = [], []
        self.dir = tempfile.mkdtemp(prefix="ds_")
        lock = threading.Lock()

        def say(*a):
            with lock:
                self.lines.append(" ".join(str(x) for x in a))
        s = detect_side.Side(say, lambda *r: self.rec.append(r), lambda: problem, wrap=False, **kw)
        self.addCleanup(s.close)
        return s

    def start(self, s, name, cmd, **kw):
        job = os.path.join(self.dir, f"side_{name}.json")
        s.start(name, cmd + [job], job, **kw)
        return job

    def test_the_app_lines_keep_the_serial_order_and_pose_waits_for_the_court(self):
        s = self.side()
        s.plan("features", ["audio", "pose"])
        s.plan("court", ["court", "court2"])
        s.announce("audio")
        s.announce("court")
        self.start(s, "features", child(FEATURES))
        self.start(s, "court", child(COURT))
        s.wait_court_json()
        s.wait_stages(["court", "court2"])
        s.ball_done()                                                      # the ball stage of the main process ended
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
        self.start(s, "features", child(FEATURES))
        self.start(s, "court", child('p("@side court start")\np("@side court done 3.0 kcourt")'))
        s.wait_court_json()
        with self.assertRaises(detect_side.BallCancel):
            s.check()
        s.wait_stages(["audio", "pose"])
        self.assertEqual(s.status("pose"), "notrun")
        self.assertEqual(s.announce("pose"), "notrun")
        self.assertFalse([ln for ln in self.lines if ln.startswith("@stage pose")])

    def test_pose_starts_only_after_the_ball_stage(self):
        # R3 of A129: pose beside the ball stage gave no gain (both on the GPU) and used 1.9 GB more GPU memory.
        for court_known in (True, False):
            s = self.side()
            s.plan("features", ["audio", "pose"])
            s.plan("court", [] if court_known else ["court"])
            self.start(s, "features", child(FEATURES), pose_go=True if court_known else None)
            if not court_known:
                self.start(s, "court", child('p("@side court start")\np("@side court done 3.0 kcourt")'))
                s.wait_court_json()
            s.wait_stages(["audio"])
            time.sleep(1.0)
            self.assertEqual(s.status("pose"), "wait")                      # the court is good, but the ball stage runs
            s.ball_done()
            s.wait_stages(["pose"])
            self.assertEqual(s.status("pose"), "done")

    def test_a_command_file_of_a_run_before_does_not_count(self):
        s = self.side()
        s.plan("features", ["audio", "pose"])
        job = os.path.join(self.dir, "side_features.json")
        write(detect_side.ctl_file(job), "pose")                          # a stopped run left it
        s.start("features", child(FEATURES) + [job], job)
        time.sleep(1.0)
        self.assertNotEqual(s.status("pose"), "done")                      # it waits for the command of this run
        s.send("features", "nopose")
        s.wait_stages(["audio", "pose"])
        self.assertEqual(s.status("pose"), "notrun")

    def test_an_error_of_a_child_is_the_error_of_the_run(self):
        s = self.side()
        s.plan("features", ["image"])
        self.start(s, "features", child('p("@side image start")\np("@side error image ValueError a bad picture")\nsys.exit(1)'))
        with self.assertRaises(RuntimeError) as c:
            s.wait_stages(["image"])
        self.assertEqual(type(c.exception).__name__, "ValueError")
        self.assertEqual(str(c.exception), "a bad picture")

    def test_a_child_that_stops_with_no_line_stops_the_run(self):
        s = self.side()
        s.plan("court", ["court"])
        self.start(s, "court", child("sys.exit(2)"))
        with self.assertRaises(RuntimeError) as c:
            s.wait_stages(["court"])
        self.assertIn("exit code 2", str(c.exception))

    @unittest.skipUnless(importlib.util.find_spec("torch"), "no torch")
    def test_a_side_child_can_import_torch(self):
        # R3 of A129: a child with a thread that read its stdin pipe hung in "import torch" (Windows). The watchdog
        # (stall_s) turns a hang into an error, so this test cannot hang.
        s = self.side(stall_s=60, tick=0.5)
        s.plan("image", ["image"])
        self.start(s, "image", child('p("@side image start")\nimport torch\np("@side image done 0.1 kimage")', beat=0.5))
        s.wait_stages(["image"])
        self.assertEqual(s.status("image"), "done")

    def test_a_child_that_sends_nothing_stops_the_run(self):
        s = self.side(silent_s=1.0, tick=0.1)
        s.plan("court", ["court"])
        self.start(s, "court", child("time.sleep(60)"))
        t = time.time()
        with self.assertRaises(RuntimeError) as c:
            s.wait_stages(["court"])
        self.assertIn("sent no line", str(c.exception))
        self.assertLess(time.time() - t, 20)
        self.assertIsNotNone(s.children["court"].wait(10))               # the watchdog stopped the child

    def test_a_child_that_uses_no_cpu_in_a_stage_stops_the_run(self):
        s = self.side(stall_s=1.5, tick=0.1)
        s.plan("court", ["court"])
        self.start(s, "court", child('p("@side court start")\ntime.sleep(60)', beat=0.1))
        with self.assertRaises(RuntimeError) as c:
            s.wait_stages(["court"])
        self.assertIn("used no CPU", str(c.exception))
        self.assertTrue([ln for ln in self.lines if "It hangs" in ln])     # run.log tells why

    def disk_child(self, step):
        # A child in a stage with no CPU progress; its disk activity (the 6th field) grows by step each 0.1 s.
        code = ('p("@side image start")\nfor i in range(25):\n'
                f'    p("@side alive 0.5 run 100", 5000 + i * {step})\n    time.sleep(0.1)\n'
                'p("@side image done 0.1 kimage")')
        s = self.side(stall_s=1.0, tick=0.1, stall_pages=1000)
        s.plan("image", ["image"])
        self.start(s, "image", child(code))
        return s

    def test_a_child_that_waits_for_the_disk_is_no_hang(self):
        # A cold "import torch" on a busy PC: little CPU for a long time, but its page faults and reads grow.
        s = self.disk_child(600)
        s.wait_stages(["image"])
        self.assertEqual(s.status("image"), "done")

    def test_a_child_with_no_cpu_and_no_disk_activity_stops_the_run(self):
        s = self.disk_child(2)                    # 2 pages each 0.1 s: the heartbeat alone (no disk wait)
        with self.assertRaises(RuntimeError) as c:
            s.wait_stages(["image"])
        self.assertIn("used no CPU and no disk", str(c.exception))

    def test_the_heartbeat_gives_the_disk_activity(self):
        out = []
        old = detect_side.HEARTBEAT_S
        detect_side.HEARTBEAT_S = 0.05
        self.addCleanup(setattr, detect_side, "HEARTBEAT_S", old)
        detect_side.heartbeat(lambda *a: out.append(a))
        t = time.time()
        while not out and time.time() - t < 5:
            time.sleep(0.01)
        self.assertEqual(len(" ".join(str(x) for x in out[0]).split(" ")), 6)
        self.assertGreaterEqual(int(out[0][4]), 0)

    @unittest.skipUnless(os.name == "nt", "Windows (the read bytes of all reads)")
    def test_reads_make_the_disk_activity_grow(self):
        f = os.path.join(tempfile.mkdtemp(prefix="ds_"), "data.bin")
        with open(f, "wb") as fh:
            fh.write(os.urandom(8 * 2 ** 20))
        a = detect_side.io_pages()
        with open(f, "rb") as fh:
            fh.read()
        self.assertGreaterEqual(detect_side.io_pages() - a, 2000)

    def test_a_child_that_waits_for_the_pose_command_is_no_hang(self):
        s = self.side(stall_s=0.5, tick=0.1)
        s.plan("features", ["audio", "pose"])
        self.start(s, "features", child(FEATURES, beat=0.1))
        time.sleep(2.0)                                                    # the court stage of the main process
        s.check()
        s.send("features", "pose")
        s.wait_stages(["audio", "pose"])
        self.assertEqual(s.status("pose"), "done")

    @unittest.skipUnless(os.name == "nt", "Windows")
    def test_a_child_stops_when_the_main_process_ends(self):
        # A middle process (the main process) starts a child with child_setup and ends with no stop of its child.
        code = child('p("pid", __import__("os").getpid())\ntime.sleep(60)', beat=5)
        mid = ("import os, subprocess, sys\n"
               f"env = dict(os.environ, **{{{detect_side.PARENT_ENV!r}: str(os.getpid())}})\n"
               f"c = subprocess.Popen({code!r} + ['job'], stdout=subprocess.PIPE, text=True, env=env)\n"
               "for ln in c.stdout:\n"
               "    if ln.startswith('pid'):\n"
               "        print(ln.strip(), flush=True)\n"
               "        os._exit(0)\n")
        out = subprocess.run([sys.executable, "-c", mid], capture_output=True, text=True, timeout=60).stdout
        pid = int(re.search(r"pid (\d+)", out).group(1))
        import ctypes
        k = ctypes.windll.kernel32
        h = k.OpenProcess(0x00100000, False, pid)                          # SYNCHRONIZE
        if h:
            try:
                self.assertEqual(k.WaitForSingleObject(h, 15000), 0)       # WAIT_OBJECT_0: the child ended
            finally:
                k.CloseHandle(h)


# A132 (E310: a full match failed when the ball, image and court processes together used all the commit memory).
MEMORY_ERRORS = [
    ("error", "OpenCV(5.0.0) alloc.cpp:73: error: (-4:Insufficient memory) Failed to allocate 8294400 bytes in function 'cv::OutOfMemoryError'"),
    ("AcceleratorError", "CUDA error: unknown error Search for `cudaErrorUnknown' in https://docs.nvidia.com"),
    ("OutOfMemoryError", "CUDA out of memory. Tried to allocate 20.00 MiB"),
    ("MemoryError", ""),
    ("_ArrayMemoryError", "Unable to allocate 1.98 GiB for an array with shape (8758, 270, 480)"),
    ("RuntimeError", "[enforce fail at alloc_cpu.cpp:121] data. DefaultCPUAllocator: not enough memory"),
]


class Memory(unittest.TestCase):
    NEED = {"ball": 4000, "features": 3000, "court": 2000}

    def side(self, **kw):
        self.lines = []
        lock = threading.Lock()

        def say(*a):
            with lock:
                self.lines.append(" ".join(str(x) for x in a))
        self.dir = tempfile.mkdtemp(prefix="ds_")
        s = detect_side.Side(say, lambda *r: None, lambda: None, wrap=False, **kw)
        self.addCleanup(s.close)
        return s

    def start(self, s, name, cmd):
        job = os.path.join(self.dir, f"side_{name}.json")
        s.start(name, cmd + [job], job)

    def test_the_admission_keeps_the_need_of_the_ball_stage(self):
        wanted = [("court", ["court", "court2"]), ("features", ["audio", "image", "pose"])]
        plan = lambda free: detect_side.admit_plan(free, wanted, self.NEED, 1000)
        self.assertEqual(plan(None)[0], {"court": True, "features": True})              # no check (macOS)
        self.assertEqual(plan(10000)[0], {"court": True, "features": True})             # 4000 + 1000 + 2000 + 3000
        ok, why = plan(9999)
        self.assertEqual(ok, {"court": True, "features": False})                         # court first (fix 1)
        self.assertIn("9999 MB free", why["features"])
        ok, why = plan(6999)
        self.assertEqual(ok, {"court": False, "features": False})
        self.assertEqual(set(why), {"court", "features"})
        ok, why = detect_side.admit_plan(8000, [("court", []), ("features", ["pose"])], self.NEED, 1000)
        self.assertEqual(ok, {"court": False, "features": True})                         # no court stage: no need
        self.assertEqual(why, {})
        # the main process holds 1500 MB of the ball need already: only 2500 MB of it stay free
        self.assertEqual(plan(8500)[0], {"court": True, "features": False})
        self.assertEqual(detect_side.admit_plan(8500, wanted, self.NEED, 1000, main_mb=1500)[0],
                         {"court": True, "features": True})
        self.assertEqual(detect_side.admit_plan(3000, [("court", ["court"])], self.NEED, 1000, main_mb=9000)[0],
                         {"court": True})                                           # the reserve is not below 0

    def test_memory_errors_and_other_errors(self):
        for name, text in MEMORY_ERRORS:
            self.assertTrue(detect_side.is_memory_error(name, text), name)
        for name, text in (("ValueError", "a bad picture"), ("RuntimeError", "No tennis court found"),
                           ("error", "OpenCV(5.0.0) (-215:Assertion failed) !_src.empty()")):
            self.assertFalse(detect_side.is_memory_error(name, text), name)

    def test_a_memory_error_of_a_side_stage_is_a_fallback_and_no_run_error(self):
        for name, text in MEMORY_ERRORS:
            with self.subTest(name):
                s = self.side()
                s.plan("features", ["audio", "image", "pose"])
                self.start(s, "features", child('p("@side audio start")\np("@side audio done 1.0 ka")\np("@side image start")\n'
                                                f'p("@side error image {name} " + {text!r})\nsys.exit(1)'))
                s.wait_stages(["audio", "image", "pose"])                          # no error
                s.check()
                self.assertEqual([s.status(x) for x in ("audio", "image", "pose")], ["done", "fallback", "fallback"])
                self.assertIn("memory error in image", s.fallback_reason("pose"))
                self.assertTrue([ln for ln in self.lines if ln.startswith("side: the side process features stops")])
                s.children["features"].wait(10)
                time.sleep(0.2)                                                    # the reader thread sees the exit code
                s.check()

    def test_an_other_error_of_a_side_stage_still_stops_the_run(self):
        s = self.side()
        s.plan("features", ["image"])
        self.start(s, "features", child('p("@side image start")\np("@side error image ValueError a bad picture")\nsys.exit(1)'))
        with self.assertRaises(RuntimeError):
            s.wait_stages(["image"])

    def test_low_memory_stops_the_side_process_with_the_most_memory(self):
        # The memory goes low only after both children sent their memory. Before (flaky under machine load): low from
        # the first tick, so a court child that started late (no heartbeat yet) lost to the features child.
        low = threading.Event()
        s = self.side(free_mb=lambda: 500 if low.is_set() else 50000, low_mb=1000, tick=0.1)
        s.plan("court", ["court", "court2"])
        s.plan("features", ["image"])
        self.start(s, "court", child('p("@side court start")\nwhile True:\n    p("@side alive 1.0 run 3000")\n    time.sleep(0.05)'))
        self.start(s, "features", child('p("@side image start")\nwhile True:\n    p("@side alive 1.0 run 900")\n    time.sleep(0.05)'))
        end = time.time() + 30
        while not all(s.life.get(n, {}).get("mb") for n in ("court", "features")) and time.time() < end:
            time.sleep(0.05)
        low.set()
        s.wait_court_json()                                                        # it returns after the court fallback
        s.wait_stages(["court", "court2"])
        self.assertEqual([s.status(x) for x in ("court", "court2", "image")], ["fallback", "fallback", "run"])
        self.assertIn("low memory: 500 MB free", s.fallback_reason("court"))
        self.assertIsNotNone(s.children["court"].wait(10))                        # stopped
        self.assertIsNone(s.children["features"].poll())                          # STOP_GAP_S: one stop, then a wait
        s.check()
        s.memory_report()
        line = [ln for ln in self.lines if ln.startswith("side: memory peaks")][0]
        self.assertIn("court 3000 MB", line)
        self.assertIn("lowest free commit memory with side processes: 500 MB", line)

    def test_enough_memory_stops_nothing(self):
        s = self.side(free_mb=lambda: 50000, low_mb=1000, tick=0.1)
        s.plan("court", ["court"])
        self.start(s, "court", child('p("@side court start")\nfor i in range(20):\n    p("@side alive 1.0 run 3000")\n'
                                     '    time.sleep(0.05)\np("@side court done 1.0 kc")'))
        s.wait_stages(["court"])
        self.assertEqual(s.status("court"), "done")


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


class ProgressLines(unittest.TestCase):
    """A148: the "@progress" lines of the court windows, the pose frames and the flights parts (main process only)."""

    def setUp(self):
        self.said, self.saved = [], (detect.say, detect.APP_PROGRESS)
        detect.say = lambda *a: self.said.append(" ".join(str(x) for x in a))

    def tearDown(self):
        detect.say, detect.APP_PROGRESS = self.saved

    def test_no_lines_outside_the_main_process_of_an_app_run(self):
        detect.APP_PROGRESS = False
        f = detect.progress_say("court")
        for i in range(10):
            f(i + 1, 10)
        self.assertEqual(self.said, [])

    def test_lines_at_each_step_and_below_one(self):
        detect.APP_PROGRESS = True
        f = detect.progress_say("pose", step=0.1)
        for i in range(1000):
            f(i + 1, 1000)
        parts = [float(s.split()[2]) for s in self.said]
        self.assertTrue(all(s.startswith("@progress pose ") for s in self.said))
        self.assertEqual(len(parts), 10)
        self.assertEqual(parts, sorted(parts))
        self.assertLess(parts[-1], 1.0)

    def test_counted_calls_give_the_frames_and_the_same_results(self):
        detect.APP_PROGRESS = True
        ticks = []
        det = detect.counted_calls(lambda img, k=1: ("box", img, k), 4, lambda d, n: ticks.append((d, n)), lambda img: 3)
        out = [det(i) for i in range(12)]
        self.assertEqual(out, [("box", i, 1) for i in range(12)])
        self.assertEqual(ticks[2], (1.0, 4))                 # 3 calls (tiles) are one frame
        self.assertEqual(ticks[-1], (4.0, 4))

    def test_the_court_windows_give_lines_and_the_same_court_json(self):
        windows = {w: (True, 0.4) for w in range(10)}
        detect.APP_PROGRESS = False
        _, quiet, _ = CourtBody.body(CourtBody(), windows, early=False)
        self.assertEqual(self.said, [])
        detect.APP_PROGRESS = True
        _, loud, _ = CourtBody.body(CourtBody(), windows, early=False)
        self.assertEqual(loud, quiet)
        parts = [float(s.split()[2]) for s in self.said if s.startswith("@progress court")]
        self.assertEqual(parts, [round(0.1 * (i + 1), 3) if i < 9 else 0.999 for i in range(10)])

    def test_alive_lines_come_each_interval_and_never_go_back(self):
        now = [0.0]
        detect.APP_PROGRESS = True
        f = detect.alive_say("drift", every=30, clock=lambda: now[0])
        for t, part in ((10, 0.1), (31, 0.2), (40, 0.5), (61, 0.3), (95, 2.0)):
            now[0] = t
            f(part)
        self.assertEqual(self.said, ["@progress drift 0.200", "@progress drift 0.500", "@progress drift 0.999"])
        self.said.clear()
        detect.APP_PROGRESS = False
        f = detect.alive_say("best3", every=30, clock=lambda: now[0])
        now[0] += 30
        f(0.25)
        self.assertEqual(self.said, ["court_track best3 0.250"])

    def test_the_court_alive_wrap_keeps_the_results_and_restores_the_module(self):
        m = types.ModuleType("court_track")
        m.drift_fit = lambda mid, n: (lambda s, cands: ("fit", s, sorted(cands)))
        m.drift_edge = lambda mid, n: (lambda s, H: ("edge", s, H))
        m.best3_dts = lambda mid, t0, t1, n: ["dt", t0, t1]
        m.best3_refine = lambda mid, n: (lambda w, mm: ("ref", w["t0"], mm))
        parts, saved_say = [], detect.alive_say
        detect.alive_say = lambda name: (lambda p: parts.append((name, round(p, 4))))
        try:
            orig = detect.court_alive(m, 600)
        finally:
            detect.alive_say = saved_say
        self.assertEqual(sorted(orig), ["best3_dts", "best3_refine", "drift_fit", "drift_edge"])
        self.assertEqual(m.drift_fit("x", 600)(120, {"B": 1, "next": 2}), ("fit", 120, ["B", "next"]))
        self.assertEqual(m.drift_edge("x", 600)(62, "H"), ("edge", 62, "H"))
        self.assertEqual(m.best3_dts("x", 60, 120, 600), ["dt", 60, 120])
        self.assertEqual(m.best3_refine("x", 600)({"t0": 60}, "m"), ("ref", 60, "m"))
        self.assertEqual(m.drift_fit("x", 600)(540, {"B": 1}), ("fit", 540, ["B"]))
        # backward ("next") at 120 s: 0.95 + 0.049 * 0.8; edge at 62 s and forward at 540 s: 0.95 * s / 600
        self.assertEqual(parts, [("drift", 0.9892), ("drift", 0.0982), ("best3", 0.1), ("best3", 0.1), ("drift", 0.855)])
        for k, fn in orig.items():
            setattr(m, k, fn)
        self.assertIs(m.best3_dts, orig["best3_dts"])
        # a module with none of the functions (fake_court_track) gets no wrap
        self.assertEqual(detect.court_alive(types.ModuleType("court_track"), 600), {})


if __name__ == "__main__":
    unittest.main()
