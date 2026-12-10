"""A134: the level of a computer (detect_guard --level-file). The next run starts on the level that worked, a crash
moves it up, and after GOOD_RUNS good runs a run tries one level lower (the way back to level 0). A disk stop gets no
new try. Fake detect.py children; CPU only, seconds."""
import json, os, tempfile, unittest

import detect_guard

CHILD = r'''
import json, os, sys
level = int(os.environ["BANANASHOT_LEVEL"])
plan = json.loads(os.environ["FAKE_PLAN"])
act = plan[min(level, len(plan) - 1)]
print("level", level, os.environ.get("BANANASHOT_FAILED_STAGE", "-"), flush=True)
print("@stage ball start", flush=True)
if act == "crash":
    os._exit(3)
if act == "disk":
    print("@error disk 0.5 3.1 ball", flush=True); sys.exit(1)
if act == "enospc":
    print("@error OSError: [Errno 28] No space left on device", flush=True); sys.exit(1)
print("@stage ball done 1.0")
print("@result", os.path.join(sys.argv[sys.argv.index("--work") + 1], "result.json"), flush=True)
'''
SIG = {"system": "x", "machine": "y", "cores": 4, "ramMb": 8000}


class Base(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = self.tmp.name
        self.file = os.path.join(self.dir, "appdata", "detect-level.json")

    def tearDown(self):
        self.tmp.cleanup()

    def write(self, data):
        os.makedirs(os.path.dirname(self.file), exist_ok=True)
        with open(self.file, "w", encoding="utf-8") as f:
            f.write(data if isinstance(data, str) else json.dumps(data))

    def kept(self):
        with open(self.file, encoding="utf-8") as f:
            return json.load(f)


class KeptDataTest(Base):
    def test_no_file_a_bad_file_another_computer_or_version_give_level_0(self):
        self.assertEqual({}, detect_guard.read_level(self.file, SIG))
        for bad in ("not json", {"version": 1, "machine": dict(SIG, ramMb=16000), "level": 1},
                    {"version": 2, "machine": SIG, "level": 1}, {"version": 1, "machine": SIG, "level": 3},
                    {"version": 1, "machine": SIG, "level": "1"}):
            self.write(bad)
            self.assertEqual({}, detect_guard.read_level(self.file, SIG), bad)
        good = {"version": 1, "machine": SIG, "level": 1, "good": 0}
        self.write(good)
        self.assertEqual(good, detect_guard.read_level(self.file, SIG))

    def test_the_start_level(self):
        self.assertEqual((0, None, None), detect_guard.start_of({}))
        start, stage, text = detect_guard.start_of({"level": 1, "good": 0})
        self.assertEqual((1, None), (start, stage))
        self.assertTrue(text.startswith("@guard level 1: "))
        self.assertEqual((2, "ball"), detect_guard.start_of({"level": 2, "stage": "ball", "good": 2})[:2])
        start, stage, text = detect_guard.start_of({"level": 2, "stage": "ball", "good": detect_guard.GOOD_RUNS})
        self.assertEqual((1, None), (start, stage))
        self.assertIn("one level lower", text)

    def test_the_data_after_a_run(self):
        after = lambda kept, start, end, stage2=None: detect_guard.kept_after(kept, start, end, stage2, SIG)
        self.assertEqual((1, 2), (after({"level": 1, "good": 1}, 1, 1)["level"], after({"level": 1, "good": 1}, 1, 1)["good"]))
        up = after({"level": 1, "good": 1}, 1, 2, "ball")
        self.assertEqual((2, "ball", 0), (up["level"], up["stage"], up["good"]))
        down = after({"level": 1, "good": 3}, 0, 0)
        self.assertEqual((0, 0), (down["level"], down["good"]))
        back = after({"level": 1, "good": 3}, 0, 1)           # the lower try failed: GOOD_RUNS more runs first
        self.assertEqual((1, 0), (back["level"], back["good"]))
        top = after({}, 0, 3, "pose")                         # level 3 drops steps: the file keeps level 2
        self.assertEqual((2, "pose", SIG, 1), (top["level"], top["stage"], top["machine"], top["version"]))


class GuardBase(Base):
    def setUp(self):
        super().setUp()
        self.child = os.path.join(self.dir, "fake_detect.py")
        with open(self.child, "w", encoding="utf-8") as f:
            f.write(CHILD)
        self.work = os.path.join(self.dir, "work")
        os.makedirs(self.work)

    def run_guard(self, plan, *opts):
        os.environ["FAKE_PLAN"] = json.dumps(plan)
        lines = []
        rc = detect_guard.main(["--child", self.child, "--no-parent-watch", "--heart-s", "0.5", "--sample-s", "0.25",
                                "--wait-s", "0", "--level-file", self.file, *opts, "--", "--video", "v.mp4", "--work",
                                self.work], out=lines.append)
        with open(os.path.join(self.work, detect_guard.RECOVER_FILE), encoding="utf-8") as f:
            self.recover = json.load(f)
        return rc, lines


class GuardLevelFileTest(GuardBase):
    def test_the_next_run_starts_on_the_level_that_worked(self):
        rc, lines = self.run_guard(["crash", "ok"])
        self.assertEqual(0, rc)
        kept = self.kept()
        self.assertEqual((1, 0, detect_guard.machine_sig()), (kept["level"], kept["good"], kept["machine"]))
        rc, lines = self.run_guard(["crash", "ok"])           # level 0 would crash: the run starts on level 1
        self.assertEqual(0, rc)
        self.assertTrue(lines[0].startswith("@guard level 1: "), lines)
        self.assertIn("level 1 -", lines)
        self.assertFalse([ln for ln in lines if ln.startswith("@guard restart")])
        self.assertEqual((1, []), (self.recover["startLevel"], self.recover["tries"]))
        self.assertEqual((1, 1), (self.kept()["level"], self.kept()["good"]))

    def test_level_2_keeps_the_stage_for_the_cpu(self):
        self.assertEqual(0, self.run_guard(["crash", "crash", "ok"])[0])
        self.assertEqual((2, "ball"), (self.kept()["level"], self.kept()["stage"]))
        rc, lines = self.run_guard(["crash", "crash", "ok"])
        self.assertEqual(0, rc)
        self.assertIn("level 2 ball", lines)

    def test_the_way_back_to_level_0(self):
        self.write({"version": 1, "machine": detect_guard.machine_sig(), "level": 1, "good": detect_guard.GOOD_RUNS})
        rc, lines = self.run_guard(["ok"])
        self.assertEqual(0, rc)
        self.assertIn("one level lower", lines[0])
        self.assertIn("level 0 -", lines)
        self.assertEqual(0, self.kept()["level"])
        self.write({"version": 1, "machine": detect_guard.machine_sig(), "level": 1, "good": detect_guard.GOOD_RUNS})
        rc, lines = self.run_guard(["crash", "ok"])           # the lower try fails: back to the kept level
        self.assertEqual(0, rc)
        self.assertEqual((1, 0), (self.kept()["level"], self.kept()["good"]))

    def test_start_level_0_of_the_command(self):
        self.write({"version": 1, "machine": detect_guard.machine_sig(), "level": 2, "stage": "ball", "good": 0})
        rc, lines = self.run_guard(["ok"], "--start-level", "0")
        self.assertEqual(0, rc)
        self.assertEqual("level 0 -", lines[0])
        self.assertEqual(0, self.kept()["level"])

    def test_a_failed_run_does_not_change_the_file(self):
        self.write({"version": 1, "machine": detect_guard.machine_sig(), "level": 1, "good": 2})
        rc, lines = self.run_guard(["crash"])
        self.assertEqual(1, rc)
        self.assertEqual((1, 2), (self.kept()["level"], self.kept()["good"]))


class DiskStopTest(GuardBase):
    def test_a_disk_stop_gets_no_new_try(self):
        rc, lines = self.run_guard(["disk", "ok"])
        self.assertEqual(1, rc)
        self.assertFalse([ln for ln in lines if ln.startswith("@guard restart")])
        self.assertEqual(["@error disk 0.5 3.1 ball"], [ln for ln in lines if ln.startswith("@error")])
        self.assertEqual(1, len(self.recover["tries"]))
        self.assertFalse(os.path.exists(self.file))

    def test_a_full_disk_error_of_the_system_gets_the_disk_code(self):
        rc, lines = self.run_guard(["enospc", "ok"])
        self.assertEqual(1, rc)
        self.assertFalse([ln for ln in lines if ln.startswith("@guard restart")])
        self.assertEqual(["@error disk - - ball"], [ln for ln in lines if ln.startswith("@error")])
        self.assertIn("@guard disk full in the step ball: OSError: [Errno 28] No space left on device", lines)

    def test_the_disk_error_signs(self):
        for text in ("disk 0.5 3.1 media", "disk - - -", "OSError: [WinError 112] There is not enough space on the disk"):
            self.assertTrue(detect_guard.disk_error(text), text)
        for text in (None, "", "diskette 1", "ValueError: disk"):
            self.assertFalse(detect_guard.disk_error(text), text)


if __name__ == "__main__":
    unittest.main()
