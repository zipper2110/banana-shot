"""A134 (b): the guard ends each run, with a result or with one error, and starts a crashed or frozen try again on the
next safety level (fake detect.py children; CPU only, seconds)."""
import json, os, subprocess, sys, tempfile, time, unittest

import detect_guard

FAKE = r'''
import json, os, subprocess, sys, time
level = int(os.environ["BANANASHOT_LEVEL"])
plan = json.loads(os.environ["FAKE_PLAN"])
act = plan[min(level, len(plan) - 1)]
print("@stage media start"); print("@stage media done 0.1")
print("level", level, os.environ.get("BANANASHOT_FAILED_STAGE", "-"), flush=True)
print("@stage ball start", flush=True)
if act == "crash":
    os._exit(3)
if act == "error":
    print("@error ValueError: bad thing", flush=True); sys.exit(1)
if act == "hang":
    kid = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(120)"])
    open(os.environ["FAKE_PIDS"], "a").write(f"{os.getpid()} {kid.pid}\n")
    time.sleep(120)
if act == "busy":
    t = time.time()
    while time.time() - t < 3:
        pass
if act == "quiet":
    time.sleep(2)
print("@stage ball done 1.0")
print("@result", os.path.join(sys.argv[sys.argv.index("--work") + 1], "result.json"), flush=True)
'''


def alive(pid):
    if os.name == "nt":
        out = subprocess.run(["tasklist", "/FI", f"PID eq {pid}", "/NH"], capture_output=True, text=True).stdout
        return str(pid) in out
    try:
        os.kill(pid, 0)
        return True
    except OSError:
        return False


class GuardTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = self.tmp.name
        self.child = os.path.join(self.dir, "fake_detect.py")
        with open(self.child, "w", encoding="utf-8") as f:
            f.write(FAKE)
        self.work = os.path.join(self.dir, "work")
        os.makedirs(self.work)
        self.pids = os.path.join(self.dir, "pids.txt")

    def tearDown(self):
        self.tmp.cleanup()

    def run_guard(self, plan, *opts):
        os.environ["FAKE_PLAN"] = json.dumps(plan)
        os.environ["FAKE_PIDS"] = self.pids
        lines = []
        rc = detect_guard.main(["--child", self.child, "--no-parent-watch", "--heart-s", "0.5", "--sample-s", "0.25",
                                "--wait-s", "0", *opts, "--", "--video", "v.mp4", "--work", self.work], out=lines.append)
        with open(os.path.join(self.work, detect_guard.RECOVER_FILE), encoding="utf-8") as f:
            tries = json.load(f)["tries"]
        return rc, lines, tries

    def test_a_good_run_passes_each_line_on(self):
        rc, lines, tries = self.run_guard(["ok"])
        self.assertEqual(0, rc)
        self.assertEqual(["@stage media start", "@stage media done 0.1", "level 0 -", "@stage ball start",
                          "@stage ball done 1.0"], [x for x in lines if not x.startswith("@result")])
        self.assertEqual([], tries)

    def test_a_crash_starts_the_run_again_on_the_next_level(self):
        rc, lines, tries = self.run_guard(["crash", "ok"])
        self.assertEqual(0, rc)
        self.assertIn("@guard restart 1 ball exit code 3 with no result", lines)
        self.assertIn("level 1 ball", lines)
        self.assertTrue(lines[-1].startswith("@result"))
        self.assertEqual([("ball", 0)], [(t["stage"], t["level"]) for t in tries])

    def test_the_error_line_of_a_try_that_starts_again_is_held_back(self):
        rc, lines, tries = self.run_guard(["error", "error", "ok"])
        self.assertEqual(0, rc)
        self.assertFalse([x for x in lines if x.startswith("@error")])
        self.assertEqual(["ValueError: bad thing"] * 2, [t["cause"] for t in tries])

    def test_after_the_last_level_the_run_ends_with_one_error(self):
        rc, lines, tries = self.run_guard(["error"])
        self.assertEqual(1, rc)
        self.assertEqual(["@error ValueError: bad thing"], [x for x in lines if x.startswith("@error")])
        self.assertEqual([0, 1, 2, 3], [t["level"] for t in tries])

    def test_a_freeze_stops_the_process_tree_and_the_run_goes_on(self):
        t = time.monotonic()
        rc, lines, tries = self.run_guard(["hang", "ok"], "--silent-s", "1", "--stall-s", "2", "--hard-s", "60")
        self.assertEqual(0, rc)
        self.assertLess(time.monotonic() - t, 30)
        self.assertTrue(tries[0]["cause"].startswith("freeze: no line"), tries)
        with open(self.pids) as f:
            pids = [int(p) for p in f.read().split()]
        self.assertEqual(2, len(pids))
        self.assertFalse([p for p in pids if alive(p)], "the process tree must end")

    def test_a_silent_stage_that_works_is_no_freeze(self):
        rc, lines, tries = self.run_guard(["busy"], "--silent-s", "1", "--stall-s", "2", "--hard-s", "60")
        self.assertEqual(0, rc)
        self.assertEqual([], tries)

    def test_the_guard_says_that_it_lives(self):
        rc, lines, tries = self.run_guard(["quiet"])
        self.assertTrue([x for x in lines if x.startswith("@guard alive")])

    def test_a_long_silence_is_a_freeze_also_with_cpu(self):
        rc, lines, tries = self.run_guard(["busy", "ok"], "--silent-s", "60", "--stall-s", "60", "--hard-s", "1")
        self.assertEqual(0, rc)
        self.assertTrue(tries[0]["cause"].startswith("freeze: no line for"), tries)


class WatchTest(unittest.TestCase):
    def test_the_cpu_of_a_process_that_ended_does_not_count_against_the_freeze(self):
        w = detect_guard.Watch(10, 20, 100, 0)
        w.sample({1: 50.0, 2: 5.0}, 0)
        w.sample({1: 50.2}, 10)                             # 2 ended: no negative gain
        w.sample({1: 50.4}, 19)
        self.assertIn("0.4 s of CPU", w.frozen(19))
        w.sample({1: 52.0}, 20)
        self.assertIsNone(w.frozen(20))

    def test_the_tree_cpu_has_the_children(self):
        kid = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(5)"])
        try:
            cpu = detect_guard.tree_cpu(os.getpid())
            self.assertIn(os.getpid(), cpu)
            self.assertIn(kid.pid, cpu)
        finally:
            kid.kill()
            kid.wait()



class DetectLevelTest(unittest.TestCase):
    """The safety levels in detect.py (the guard sets BANANASHOT_LEVEL)."""

    def setUp(self):
        import detect
        self.d = detect
        self.saved = (detect.LEVEL, detect.FAILED_STAGE, list(detect.CPU_STAGES))

    def tearDown(self):
        self.d.LEVEL, self.d.FAILED_STAGE, self.d.CPU_STAGES[:] = self.saved

    def test_the_level_text(self):
        self.assertEqual([0, 0, 2, 3, 0], [self.d.safety_level(x) for x in (None, "", "2", "7", "x")])

    def test_a_stage_on_the_cpu_gets_the_device_back_after_it(self):
        import platform_cfg
        before = dict(platform_cfg._cache)
        seen = []
        self.d.on_cpu("ball", lambda: seen.append((platform_cfg.device(), platform_cfg.ort_device(), platform_cfg.half())))
        self.assertEqual([("cpu", "cpu", False)], seen)
        self.assertEqual(before, platform_cfg._cache)
        self.assertEqual(["ball"], self.d.CPU_STAGES)

    def test_the_device_comes_back_also_after_an_error(self):
        import platform_cfg
        before = dict(platform_cfg._cache)
        with self.assertRaises(ValueError):
            self.d.on_cpu("pose", lambda: (_ for _ in ()).throw(ValueError("x")))
        self.assertEqual(before, platform_cfg._cache)

    def test_the_recovery_of_result_json(self):
        with tempfile.TemporaryDirectory() as work:
            self.d.LEVEL = 0
            self.assertIsNone(self.d.recovery(work))
            with open(os.path.join(work, "recover.json"), "w", encoding="utf-8") as f:
                json.dump({"tries": [{"level": 0, "stage": "ball", "cause": "exit code 3"}]}, f)
            self.d.LEVEL, self.d.FAILED_STAGE, self.d.CPU_STAGES[:] = 2, "ball", ["ball"]
            self.assertEqual({"level": 2, "failedStage": "ball", "cpuStages": ["ball"],
                              "tries": [{"level": 0, "stage": "ball", "cause": "exit code 3"}]}, self.d.recovery(work))


if __name__ == "__main__":
    unittest.main()
