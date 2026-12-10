"""A134 (E344): bench.py starts detect.py through detect_guard.py at level 0 only (no new try on a higher level), and an
old snapshot with no guard starts detect.py as before. Fake detect.py children; CPU only, seconds."""
import os, shutil, subprocess, sys, tempfile, unittest

import bench

HERE = os.path.dirname(os.path.abspath(__file__))
CHILD = r'''
import os, sys
print("level", os.environ.get("BANANASHOT_LEVEL", "-"), flush=True)
if os.environ.get("FAKE_ACT") == "crash":
    os._exit(3)
print("@result", os.path.join(sys.argv[sys.argv.index("--work") + 1], "result.json"), flush=True)
'''


class DetectCmdTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.code = self.tmp.name
        self.work = os.path.join(self.code, "work")
        os.makedirs(self.work)
        with open(os.path.join(self.code, "detect.py"), "w", encoding="utf-8") as f:
            f.write(CHILD)

    def tearDown(self):
        os.environ.pop("FAKE_ACT", None)
        self.tmp.cleanup()

    def add_guard(self):
        for name in ("detect_guard.py", "machine.py", "free_memory.py"):
            shutil.copy(os.path.join(HERE, name), self.code)

    def run_cmd(self):
        cmd = bench.detect_cmd(self.code, "v.mp4", self.work)
        out = subprocess.run(cmd, capture_output=True, text=True, timeout=120)
        return cmd, out.returncode, out.stdout.splitlines()

    def test_an_old_snapshot_runs_detect_py(self):
        cmd, rc, lines = self.run_cmd()
        self.assertEqual([sys.executable, os.path.join(self.code, "detect.py"), "--video", "v.mp4", "--work", self.work], cmd)
        self.assertEqual((0, "level -"), (rc, lines[0]))

    def test_the_guard_runs_detect_py_on_level_0(self):
        self.add_guard()
        cmd, rc, lines = self.run_cmd()
        self.assertEqual(os.path.join(self.code, "detect_guard.py"), cmd[1])
        self.assertEqual(["--max-level", "0"], cmd[cmd.index("--max-level"):cmd.index("--max-level") + 2])
        self.assertNotIn("--level-file", cmd)
        self.assertEqual(0, rc)
        self.assertEqual("level 0", lines[0])
        self.assertTrue(lines[-1].startswith("@result "))

    def test_a_crash_gives_one_error_and_no_new_try(self):
        self.add_guard()
        os.environ["FAKE_ACT"] = "crash"
        cmd, rc, lines = self.run_cmd()
        self.assertEqual(1, rc)
        self.assertEqual(["level 0"], [ln for ln in lines if ln.startswith("level")])
        self.assertEqual(["@error exit code 3 with no result"], [ln for ln in lines if ln.startswith("@error")])
        self.assertFalse([ln for ln in lines if ln.startswith("@guard restart")])


class HeavyStartTest(unittest.TestCase):
    """E356: the guard of detect_light stops a heavy stage, but not a flights run of the light part wasbf alone."""
    def test_lines(self):
        self.assertEqual(bench.heavy_start("@stage ball start"), "ball")
        self.assertEqual(bench.heavy_start("@side pose start"), "pose")
        self.assertEqual(bench.heavy_start("@stage flights start"), "flights")            # the line before E356
        self.assertEqual(bench.heavy_start("@stage flights start flights netevents wasbf"), "flights")
        self.assertEqual(bench.heavy_start("@stage flights start netevents wasbf"), "flights")
        self.assertIsNone(bench.heavy_start("@stage flights start wasbf"))
        self.assertIsNone(bench.heavy_start("@stage rallies start"))
        self.assertIsNone(bench.heavy_start("@stage ball skip"))
        self.assertIsNone(bench.heavy_start("flights part wasbf done 0.3 s"))


if __name__ == "__main__":
    unittest.main()
