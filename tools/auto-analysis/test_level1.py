"""A134 level 1, the memory part: fewer threads, a wait for free commit memory before a new try, and small image
batches (detect_guard.level_env, detect_guard.wait_memory, detect.small_batches). Level 0 does not change."""
import json, os, sys, tempfile, unittest

import detect, detect_guard

CHILD = r'''
import os, sys
level = int(os.environ["BANANASHOT_LEVEL"])
print("threads", level, os.environ.get("OPENBLAS_NUM_THREADS", "-"), os.environ.get("OMP_NUM_THREADS", "-"), flush=True)
if level == 0:
    print("@error MemoryError: out of memory (fake)", flush=True); sys.exit(1)
print("@result", os.path.join(sys.argv[sys.argv.index("--work") + 1], "result.json"), flush=True)
'''


class Clock:
    def __init__(self):
        self.t = 0.0

    def __call__(self):
        return self.t

    def sleep(self, s):
        self.t += s


class LevelEnvTest(unittest.TestCase):
    def test_level_0_keeps_the_threads(self):
        env = detect_guard.level_env({"OMP_NUM_THREADS": "16", "BANANASHOT_FAILED_STAGE": "old"}, 0, None)
        self.assertEqual(("16", "0", None), (env["OMP_NUM_THREADS"], env["BANANASHOT_LEVEL"], env.get("BANANASHOT_FAILED_STAGE")))
        self.assertNotIn("OPENBLAS_NUM_THREADS", env)

    def test_level_1_cuts_the_threads(self):
        env = detect_guard.level_env({"OMP_NUM_THREADS": "16"}, 1, "audio")
        self.assertEqual({k: "2" for k in detect_guard.THREAD_VARS}, {k: env[k] for k in detect_guard.THREAD_VARS})
        self.assertEqual("audio", env["BANANASHOT_FAILED_STAGE"])


class WaitMemoryTest(unittest.TestCase):
    def wait(self, frees, need=3000, limit=180):
        clock, lines, seq = Clock(), [], list(frees)
        free = lambda: seq.pop(0) if len(seq) > 1 else seq[0]
        s = detect_guard.wait_memory(need, limit, lines.append, free_mb=free, sleep=clock.sleep, clock=clock, every=30)
        return s, lines

    def test_enough_memory_is_no_wait(self):
        self.assertEqual((0.0, []), self.wait([5000]))

    def test_unknown_memory_is_no_wait(self):
        self.assertEqual((0.0, []), self.wait([None]))

    def test_the_wait_ends_when_the_memory_is_free(self):
        s, lines = self.wait([1000] * 8 + [3500])
        self.assertEqual(40.0, s)
        self.assertEqual(["@guard wait memory 1000 3000", "@guard wait memory 1000 3000"], lines)   # at 0 s and 30 s

    def test_the_wait_has_a_time_limit(self):
        s, lines = self.wait([1000], limit=60)
        self.assertEqual(60.0, s)
        self.assertEqual("@guard wait memory 1000 3000: the time limit of 60 s; the try starts", lines[-1])


class GuardLevelOneTest(unittest.TestCase):
    def test_the_new_try_gets_fewer_threads_and_the_wait_is_recorded(self):
        with tempfile.TemporaryDirectory() as d:
            child, work = os.path.join(d, "child.py"), os.path.join(d, "work")
            os.makedirs(work)
            open(child, "w", encoding="utf-8").write(CHILD)
            lines = []
            old = os.environ.pop("OPENBLAS_NUM_THREADS", None)
            try:
                rc = detect_guard.main(["--child", child, "--no-parent-watch", "--wait-mb", "1e9", "--wait-s", "0.2",
                                        "--", "--work", work], out=lines.append)
            finally:
                if old is not None:
                    os.environ["OPENBLAS_NUM_THREADS"] = old
            tries = json.load(open(os.path.join(work, detect_guard.RECOVER_FILE)))["tries"]
        self.assertEqual(0, rc)
        self.assertIn("threads 0 - " + os.environ.get("OMP_NUM_THREADS", "-"), lines)
        self.assertIn("threads 1 2 2", lines)
        self.assertTrue(any(x.startswith("@guard wait memory") and "time limit" in x for x in lines))
        self.assertGreaterEqual(tries[0]["waitS"], 0.2)


class SmallBatchesTest(unittest.TestCase):
    def test_level_0_is_the_same_function_and_level_1_has_small_batches(self):
        calls = []
        batches = lambda files, size=32, threads=6: calls.append((size, threads)) or files
        self.assertIs(batches, detect.small_batches(batches, 0))
        self.assertEqual([1, 2], detect.small_batches(batches, 1)([1, 2]))
        self.assertEqual([(detect.SMALL_BATCH, detect.SMALL_THREADS)], calls)

    def test_small_batches_give_the_same_pictures_in_the_same_order(self):
        import feat_dino, torch

        class Pics:
            def __init__(self, files):
                self.files = files

            def __getitem__(self, i):
                return torch.full((3, 2, 2), float(i))
        saved = feat_dino.Frames
        feat_dino.Frames = Pics
        try:
            files = list(range(37))
            big = torch.cat(list(feat_dino.batches(files)))
            small = torch.cat(list(detect.small_batches(feat_dino.batches, 1)(files)))
        finally:
            feat_dino.Frames = saved
        self.assertTrue(torch.equal(big, small))


if __name__ == "__main__":
    unittest.main()
