"""heavy_lock (before: gpu_lock): the holder mark (HEAVY_LOCK_HELD, and GPU_LOCK_HELD for the older copies) for the
process tree of the holder (manager, 2026-12-12: library and bench runs take the lock inside, so a job that holds the
lock must not wait for itself), and the gpu_lock.py alias (the user, 2026-12-17). A temp lock folder."""
import json, os, subprocess, sys, tempfile, time, unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import heavy_lock

CHILD = ("import sys, time\nsys.path.insert(0, {here!r})\nimport heavy_lock\n"
         "heavy_lock.acquire('child', 'test', poll=0.1)\n"
         "print('GOT', flush=True)\n"
         "heavy_lock.release('child', 'test', 0, time.time())\n")


MARK_CHECK = ("import os, json, sys\nl = json.load(open(os.path.join(os.environ['HEAVY_LOCK_DIR'], 'heavy.lock')))\n"
              "print('MARKS', os.environ.get('HEAVY_LOCK_HELD') == os.environ.get('GPU_LOCK_HELD') == l['id'])\n"
              "sys.exit(7)\n")
# The held_by_mark rule of gpu_lock.py before the rename (5bc1275f), for a child that only knows the old mark.
OLD_RULE = ("import os, json, sys\nsys.path.insert(0, {here!r})\nfrom heavy_lock import alive\n"
            "cur = json.load(open(os.path.join(os.environ['HEAVY_LOCK_DIR'], 'heavy.lock')))\n"
            "mark = os.environ.get('GPU_LOCK_HELD')\n"
            "print('OLD NESTED', bool(mark) and cur.get('id') == mark and alive(int(cur['pid'])))\n").format(here=HERE)


class Mark(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp(prefix="gl_")
        self.old = {k: getattr(heavy_lock, k) for k in ("LOCK_DIR", "LOCK", "LOG", "QUEUE", "PAUSE")}
        heavy_lock.LOCK_DIR = self.dir
        heavy_lock.LOCK = os.path.join(self.dir, "heavy.lock")
        heavy_lock.LOG = os.path.join(self.dir, "heavy.log")
        heavy_lock.QUEUE = os.path.join(self.dir, "queue")
        heavy_lock.PAUSE = os.path.join(self.dir, "pause.json")
        self.marks = {m: os.environ.pop(m, None) for m in heavy_lock.MARKS}
        self.addCleanup(self.restore)

    def restore(self):
        while heavy_lock._DEPTH[0]:
            heavy_lock.release("test", "cleanup", 0, time.time())
        for k, v in self.old.items():
            setattr(heavy_lock, k, v)
        for m, v in self.marks.items():
            os.environ.pop(m, None)
            if v is not None:
                os.environ[m] = v

    def log(self):
        with open(heavy_lock.LOG, encoding="utf-8") as f:
            return f.read()

    def env(self, mark=None, names=None):
        """The environment of a child: the temp lock folder, and mark under each name of names (default: both)."""
        e = dict(os.environ, HEAVY_LOCK_DIR=self.dir)
        for m in heavy_lock.MARKS:
            e.pop(m, None)
        if mark is not None:
            for m in names or heavy_lock.MARKS:
                e[m] = mark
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
        heavy_lock.acquire("main", "test", poll=0.1)
        mark = os.environ.get(heavy_lock.MARK)
        self.assertEqual(mark, heavy_lock.read_lock()["id"])
        self.assertTrue(self.child(self.env(mark), 30))
        cur = heavy_lock.read_lock()                                    # the release of the child does not free it
        self.assertIsNotNone(cur)
        self.assertEqual(cur["pid"], os.getpid())
        log = self.log()
        self.assertIn("NESTED child", log)

    def test_no_mark_waits_as_before(self):
        heavy_lock.acquire("main", "test", poll=0.1)
        self.assertFalse(self.child(self.env(None), 2.0))

    def test_a_mark_of_another_hold_waits(self):
        heavy_lock.acquire("main", "test", poll=0.1)
        self.assertFalse(self.child(self.env("123:456.000000"), 2.0))

    def test_a_mark_of_a_holder_that_ended_is_not_honored(self):
        p = subprocess.Popen([sys.executable, "-c", "pass"])
        p.wait()
        dead = f"{p.pid}:1.000000"
        os.makedirs(self.dir, exist_ok=True)
        with open(heavy_lock.LOCK, "w", encoding="utf-8") as f:
            json.dump({"who": "old", "what": "ended", "pid": p.pid, "id": dead, "start": "-"}, f)
        self.assertTrue(self.child(self.env(dead), 30))              # the stale lock goes; the child is the holder
        self.assertIn("STALE removed", self.log())
        self.assertNotIn("NESTED", self.log())
        self.assertIsNone(heavy_lock.read_lock())                     # its release freed the lock

    def test_the_release_of_the_holder_frees_the_lock_and_the_mark(self):
        heavy_lock.acquire("main", "test", poll=0.1)
        heavy_lock.release("main", "test", 0, time.time())
        self.assertIsNone(heavy_lock.read_lock())
        for m in heavy_lock.MARKS:
            self.assertNotIn(m, os.environ)
        self.assertTrue(self.child(self.env(None), 30))

    def test_a_second_acquire_in_the_holder_process_is_nested(self):
        heavy_lock.acquire("main", "outer", poll=0.1)
        heavy_lock.acquire("main", "inner", poll=0.1)                  # no wait for itself
        heavy_lock.release("main", "inner", 0, time.time())
        self.assertIsNotNone(heavy_lock.read_lock())
        heavy_lock.release("main", "outer", 0, time.time())
        self.assertIsNone(heavy_lock.read_lock())

    def test_run_gives_its_command_the_mark_of_its_hold(self):
        for script in ("heavy_lock.py", "gpu_lock.py"):
            r = subprocess.run([sys.executable, os.path.join(HERE, script), "run", "--who", "t", "--what", "t",
                                "--", sys.executable, "-c", MARK_CHECK], env=self.env(None), capture_output=True,
                               text=True, timeout=60)
            self.assertIn("MARKS True", r.stdout, script)
            self.assertEqual(r.returncode, 7, script)                  # the exit code of the command
            self.assertIsNone(heavy_lock.read_lock(), script)

    def test_the_holder_sets_both_marks(self):
        heavy_lock.acquire("main", "test", poll=0.1)
        hid = heavy_lock.read_lock()["id"]
        self.assertEqual(os.environ.get("HEAVY_LOCK_HELD"), hid)
        self.assertEqual(os.environ.get("GPU_LOCK_HELD"), hid)

    def test_an_old_outer_holder_nests_a_new_inner_acquire(self):
        heavy_lock.acquire("main", "test", poll=0.1)
        hid = heavy_lock.read_lock()["id"]
        self.assertTrue(self.child(self.env(hid, ["GPU_LOCK_HELD"]), 30))   # an old holder sets only the old mark
        self.assertIn("NESTED child", self.log())
        self.assertEqual(heavy_lock.read_lock()["pid"], os.getpid())

    def test_the_new_mark_alone_nests_too(self):
        heavy_lock.acquire("main", "test", poll=0.1)
        hid = heavy_lock.read_lock()["id"]
        self.assertTrue(self.child(self.env(hid, ["HEAVY_LOCK_HELD"]), 30))
        self.assertIn("NESTED child", self.log())

    def test_a_new_holder_nests_an_old_inner_acquire(self):
        """The rule of the older copies: only GPU_LOCK_HELD, equal to the id in heavy.lock, with a live holder."""
        heavy_lock.acquire("main", "test", poll=0.1)
        out = subprocess.run([sys.executable, "-c", OLD_RULE], env=self.env(None) | {
            "GPU_LOCK_HELD": os.environ["GPU_LOCK_HELD"]}, capture_output=True, text=True, timeout=60).stdout
        self.assertIn("OLD NESTED True", out)

    def test_the_alias_module_is_the_same_lock(self):
        import gpu_lock
        self.assertIs(gpu_lock.acquire, heavy_lock.acquire)
        self.assertIs(gpu_lock._DEPTH, heavy_lock._DEPTH)
        self.assertEqual(gpu_lock.MARK, "HEAVY_LOCK_HELD")

    def test_the_alias_status_works(self):
        r = subprocess.run([sys.executable, os.path.join(HERE, "gpu_lock.py"), "status"], env=self.env(None),
                           capture_output=True, text=True, timeout=60)
        self.assertEqual(r.returncode, 0)
        self.assertIn("free", r.stdout)


if __name__ == "__main__":
    unittest.main()
