"""gpu_lock: the holder mark (GPU_LOCK_HELD) for the process tree of the holder (manager, 2026-12-12: library and
bench runs take the lock inside, so a job that holds the lock must not wait for itself). A temp lock folder."""
import json, os, subprocess, sys, tempfile, time, unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import gpu_lock

CHILD = ("import sys, time\nsys.path.insert(0, {here!r})\nimport gpu_lock\n"
         "gpu_lock.acquire('child', 'test', poll=0.1)\n"
         "print('GOT', flush=True)\n"
         "gpu_lock.release('child', 'test', 0, time.time())\n")


class Mark(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp(prefix="gl_")
        self.old = {k: getattr(gpu_lock, k) for k in ("LOCK_DIR", "LOCK", "LOG", "QUEUE", "PAUSE")}
        gpu_lock.LOCK_DIR = self.dir
        gpu_lock.LOCK = os.path.join(self.dir, "heavy.lock")
        gpu_lock.LOG = os.path.join(self.dir, "heavy.log")
        gpu_lock.QUEUE = os.path.join(self.dir, "queue")
        gpu_lock.PAUSE = os.path.join(self.dir, "pause.json")
        self.mark = os.environ.pop(gpu_lock.MARK, None)
        self.addCleanup(self.restore)

    def restore(self):
        while gpu_lock._DEPTH[0]:
            gpu_lock.release("test", "cleanup", 0, time.time())
        for k, v in self.old.items():
            setattr(gpu_lock, k, v)
        os.environ.pop(gpu_lock.MARK, None)
        if self.mark is not None:
            os.environ[gpu_lock.MARK] = self.mark

    def log(self):
        with open(gpu_lock.LOG, encoding="utf-8") as f:
            return f.read()

    def env(self, mark=None):
        e = dict(os.environ, HEAVY_LOCK_DIR=self.dir)
        e.pop(gpu_lock.MARK, None)
        if mark is not None:
            e[gpu_lock.MARK] = mark
        return e

    def child(self, env, wait):
        """Starts a child that takes the lock; returns True when it got the lock within wait seconds."""
        p = subprocess.Popen([sys.executable, "-c", CHILD.format(here=HERE)], env=env, stdout=subprocess.PIPE,
                             text=True)
        try:
            out, _ = p.communicate(timeout=wait)
            return "GOT" in out
        except subprocess.TimeoutExpired:
            p.kill()
            p.communicate()
            return False

    def test_a_child_of_the_holder_goes_on_and_keeps_the_hold(self):
        gpu_lock.acquire("main", "test", poll=0.1)
        mark = os.environ.get(gpu_lock.MARK)
        self.assertEqual(mark, gpu_lock.read_lock()["id"])
        self.assertTrue(self.child(self.env(mark), 30))
        cur = gpu_lock.read_lock()                                    # the release of the child does not free it
        self.assertIsNotNone(cur)
        self.assertEqual(cur["pid"], os.getpid())
        log = self.log()
        self.assertIn("NESTED child", log)

    def test_no_mark_waits_as_before(self):
        gpu_lock.acquire("main", "test", poll=0.1)
        self.assertFalse(self.child(self.env(None), 2.0))

    def test_a_mark_of_another_hold_waits(self):
        gpu_lock.acquire("main", "test", poll=0.1)
        self.assertFalse(self.child(self.env("123:456.000000"), 2.0))

    def test_a_mark_of_a_holder_that_ended_is_not_honored(self):
        p = subprocess.Popen([sys.executable, "-c", "pass"])
        p.wait()
        dead = f"{p.pid}:1.000000"
        os.makedirs(self.dir, exist_ok=True)
        with open(gpu_lock.LOCK, "w", encoding="utf-8") as f:
            json.dump({"who": "old", "what": "ended", "pid": p.pid, "id": dead, "start": "-"}, f)
        self.assertTrue(self.child(self.env(dead), 30))              # the stale lock goes; the child is the holder
        self.assertIn("STALE removed", self.log())
        self.assertNotIn("NESTED", self.log())
        self.assertIsNone(gpu_lock.read_lock())                     # its release freed the lock

    def test_the_release_of_the_holder_frees_the_lock_and_the_mark(self):
        gpu_lock.acquire("main", "test", poll=0.1)
        gpu_lock.release("main", "test", 0, time.time())
        self.assertIsNone(gpu_lock.read_lock())
        self.assertNotIn(gpu_lock.MARK, os.environ)
        self.assertTrue(self.child(self.env(None), 30))

    def test_a_second_acquire_in_the_holder_process_is_nested(self):
        gpu_lock.acquire("main", "outer", poll=0.1)
        gpu_lock.acquire("main", "inner", poll=0.1)                  # no wait for itself
        gpu_lock.release("main", "inner", 0, time.time())
        self.assertIsNotNone(gpu_lock.read_lock())
        gpu_lock.release("main", "outer", 0, time.time())
        self.assertIsNone(gpu_lock.read_lock())

    def test_run_gives_its_command_the_mark_of_its_hold(self):
        code = ("import os, json\nm = os.environ.get('GPU_LOCK_HELD')\n"
                "l = json.load(open(os.path.join(os.environ['HEAVY_LOCK_DIR'], 'heavy.lock')))\n"
                "print('MARK', m == l['id'] and m is not None)\n")
        out = subprocess.run([sys.executable, os.path.join(HERE, "gpu_lock.py"), "run", "--who", "t", "--what", "t",
                              "--", sys.executable, "-c", code], env=self.env(None), capture_output=True, text=True,
                             timeout=60).stdout
        self.assertIn("MARK True", out)
        self.assertIsNone(gpu_lock.read_lock())


if __name__ == "__main__":
    unittest.main()
