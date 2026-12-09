"""A134 (f), E340: the test fault of detect.py (BANANASHOT_FAULT=<stage>:<kind>[:<last level>])."""
import os, subprocess, sys, unittest
import detect

HERE = os.path.dirname(os.path.abspath(__file__))


class FaultTest(unittest.TestCase):
    def tearDown(self):
        detect.LEVEL = 0

    def test_no_spec_or_another_stage_is_no_fault(self):
        detect.fault("ball", "")
        detect.fault("ball", "pose:oom")

    def test_oom_and_device(self):
        with self.assertRaises(MemoryError):
            detect.fault("ball", "ball:oom")
        with self.assertRaisesRegex(RuntimeError, "CUDA error"):
            detect.fault("ball", "ball:device")

    def test_the_fault_stops_above_the_last_level(self):
        detect.LEVEL = 1
        detect.fault("ball", "ball:oom")                       # the default last level is 0
        with self.assertRaises(MemoryError):
            detect.fault("ball", "ball:oom:1")
        detect.LEVEL = 2
        detect.fault("ball", "ball:oom:1")

    def test_a_bad_kind_is_an_error(self):
        with self.assertRaisesRegex(ValueError, "no fault kind"):
            detect.fault("ball", "ball:boom")

    def test_crash_is_a_native_crash_with_no_python_error(self):
        code = f"import sys; sys.path.insert(0, {HERE!r}); import detect; detect.fault('ball', 'ball:crash')"
        r = subprocess.run([sys.executable, "-c", code], capture_output=True, text=True, timeout=120)
        self.assertIn(r.returncode, (0xC0000005, -11))
        self.assertNotIn("Traceback", r.stderr)
        self.assertIn("fault test: crash", r.stdout)


if __name__ == "__main__":
    unittest.main()
