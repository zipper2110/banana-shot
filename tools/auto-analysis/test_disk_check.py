"""A134 (e): the disk check (machine.disk_check, detect.disk_stop). A stage that needs more disk than is free stops the
run before the stage starts, with a clear text; a stage from the cache needs no disk."""
import os, tempfile, unittest

import detect, machine


class NeedTest(unittest.TestCase):
    def test_the_need_of_a_stage_and_of_the_run(self):
        self.assertAlmostEqual(28 * 60 * 1.25, machine.disk_need_mb("media", 60))
        self.assertAlmostEqual(7 * 60 * 1.25, machine.disk_need_mb("netmask", 60))
        self.assertAlmostEqual(1 * 60 * 1.25, machine.disk_need_mb("ball", 60))
        self.assertAlmostEqual(36 * 60 * 1.25, machine.disk_need_mb(None, 60))
        self.assertEqual(0, machine.disk_need_mb("media", -5))


class CheckTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.work = self.tmp.name

    def tearDown(self):
        self.tmp.cleanup()

    def test_enough_disk_is_no_stop(self):
        self.assertIsNone(machine.disk_check(self.work, "media", 60, free_mb=28 * 60 * 1.25 + 1024))

    def test_too_little_disk_gives_a_clear_text(self):
        text, code = machine.disk_check(self.work, "media", 60, free_mb=1000)
        self.assertEqual("disk 1.0 3.1 media", code)
        self.assertTrue(text.startswith(machine.DISK_TEXT + ": 1.0 GB is free on the disk of "), text)
        self.assertIn("the next step (media) needs about 3.1 GB", text)
        self.assertIn("Make free space on that disk, then start the detection again.", text)

    def test_an_unknown_free_disk_or_length_is_no_stop(self):
        saved = machine.disk_free_mb
        machine.disk_free_mb = lambda p: None
        try:
            self.assertIsNone(machine.disk_check(self.work, "media", 60))
        finally:
            machine.disk_free_mb = saved
        self.assertIsNone(machine.disk_check(self.work, "media", None, free_mb=10))

    def test_the_run_start_counts_the_files_that_are_there(self):
        minutes = 0.1                                       # the full run needs 4.5 MB
        self.assertIsNotNone(machine.disk_check(self.work, None, minutes, free_mb=1024 + 2))
        with open(os.path.join(self.work, "kf.bin"), "wb") as f:
            f.write(b"\0" * 3 * 2 ** 20)
        self.assertIsNone(machine.disk_check(self.work, None, minutes, free_mb=1024 + 2))
        text, code = machine.disk_check(self.work, None, minutes, free_mb=1000)
        self.assertIn("the detection needs about", text)
        self.assertEqual("disk 1.0 1.0 -", code)

    def test_the_code(self):
        self.assertEqual("disk - - ball", machine.disk_code("ball"))
        self.assertEqual("disk 0.5 12.3 -", machine.disk_code(None, 512, 12.3 * 1024))


class StageTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.work = self.tmp.name
        self.saved = (detect.RUN_MIN, detect.KEYS_FILE, detect.say, machine.disk_free_mb)
        detect.RUN_MIN, detect.KEYS_FILE = 60, os.path.join(self.work, "stage_keys.json")
        self.said = []
        detect.say = lambda *a: self.said.append(" ".join(map(str, a)))
        machine.disk_free_mb = lambda p: 100

    def tearDown(self):
        detect.RUN_MIN, detect.KEYS_FILE, detect.say, machine.disk_free_mb = self.saved
        self.tmp.cleanup()

    def test_a_stage_with_too_little_disk_does_not_start(self):
        ran = []
        with self.assertRaises(machine.DiskFull) as c:
            detect.stage("media", [os.path.join(self.work, "audio.flac")], lambda: ran.append(1))
        self.assertEqual([], ran)
        self.assertEqual([], [s for s in self.said if s.startswith("@stage")])
        self.assertEqual("disk 0.1 3.1 media", detect.error_text(c.exception))
        self.assertTrue(self.said[0].startswith(machine.DISK_TEXT + ": 0.1 GB is free"), self.said)

    def test_a_stage_from_the_cache_needs_no_disk(self):
        out = os.path.join(self.work, "audio.flac")
        open(out, "w").close()
        detect.stage("media", [out], lambda: self.fail("the stage must not run"))
        self.assertEqual(["@stage media skip"], self.said)

    def test_no_length_is_no_check(self):
        detect.RUN_MIN = None
        ran = []
        detect.stage("lengthless", [os.path.join(self.work, "x.npy")], lambda: ran.append(1))
        self.assertEqual([1], ran)

    def test_the_error_text_of_other_errors(self):
        self.assertEqual("ValueError: a b", detect.error_text(ValueError("a\nb")))


if __name__ == "__main__":
    unittest.main()
