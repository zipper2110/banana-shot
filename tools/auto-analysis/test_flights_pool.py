"""Tests of A130 (ball_full.fit_chunks, FLIGHTS_WORKERS): the chunks of the flights stage are fitted in a process pool.
The workers must see the state of this process (the folder and the entry of the match, the switches of the modules),
give the results in the chunk order, and give the same values as the fit in one process. probe and boom stand for
ball_3d.fit_window (a worker imports them by name).
A133: the number of workers from the free commit memory (a fake value: ball_full.free_mb), one BLAS thread in a worker,
and a chunk with a memory error in a worker is fitted again in this process.
FLIGHTS_POOL_WORK=<work folder> (with fullflights_s0.35.json and the inputs of ball_full.run, a copy): also compares the
output file of run() with 1 and 3 workers byte for byte (a full fit: some minutes).
Usage: python -m unittest test_flights_pool"""
import contextlib, io, os, shutil, tempfile, unittest
import numpy as np
import lab
import ball_3d
import ball_events
import ball_full

MID = "pooltest"


def probe(mid, rows, w0, w1, t_ref):
    """The state that a worker sees, and values of the inputs."""
    return {"folder": lab.mdir(mid), "match": lab.MATCHES.get(mid), "court": ball_events.COURT_TRACK,
            "events": ball_3d.EVENTS, "tag": lab.BLOB_TAG, "sum": float(np.asarray(rows).sum()), "w0": w0, "w1": w1,
            "tRef": t_ref, "pid": os.getpid()}


def env(mid, rows, w0, w1, t_ref):
    return {"blas": os.environ.get("OPENBLAS_NUM_THREADS"), "pid": os.getpid()}


def lowmem(mid, rows, w0, w1, t_ref):
    """A memory error in each worker; the fit in the test process works."""
    if str(os.getpid()) != os.environ.get("POOLTEST_PARENT"):
        raise MemoryError("Unable to allocate 1.00 GiB")
    return {"w0": w0, "pid": os.getpid()}


def boom(mid, rows, w0, w1, t_ref):
    if w0 >= 2.0:
        raise ValueError("no usable path")
    return {"flights": [], "kinks": [], "w0": w0}


class FlightsPool(unittest.TestCase):
    def setUp(self):
        self.old = (lab.mdir, dict(lab.MATCHES), ball_events.COURT_TRACK, ball_3d.EVENTS, lab.BLOB_TAG)
        self.dir = tempfile.mkdtemp()
        lab.MATCHES[MID] = {"id": MID, "video": "x.mp4"}
        lab.mdir = lambda m, _o=self.old[0]: self.dir if m == MID else _o(m)
        ball_events.COURT_TRACK = "court_track_test.json"
        ball_3d.EVENTS = not ball_3d.EVENTS
        lab.BLOB_TAG = "_pool_test"
        self.free = ball_full.free_mb
        ball_full.free_mb = lambda: 10 ** 6                                 # much free memory: the memory gives no limit

    def tearDown(self):
        ball_full.free_mb = self.free
        lab.mdir, ball_events.COURT_TRACK, ball_3d.EVENTS, lab.BLOB_TAG = self.old[0], self.old[2], self.old[3], self.old[4]
        lab.MATCHES.clear()
        lab.MATCHES.update(self.old[1])
        shutil.rmtree(self.dir, ignore_errors=True)

    def jobs(self, n):
        return [(np.arange(12.0).reshape(4, 3) + i, float(i), float(i) + 34.0, float(i) + 2.0) for i in range(n)]

    def test_pool_size(self):
        self.assertEqual(ball_full.pool_size(10, 0), 1)
        self.assertEqual(ball_full.pool_size(10, 1), 1)
        self.assertEqual(ball_full.pool_size(2, 6), min(2, (os.cpu_count() or 1) - 1))
        self.assertLessEqual(ball_full.pool_size(100, 64), max(1, (os.cpu_count() or 1) - 1))

    def test_pool_size_from_free_memory(self):
        need, margin, cap = ball_full.WORKER_NEED_MB, ball_full.MARGIN_MB, (os.cpu_count() or 1) - 1
        if cap < 3:
            self.skipTest("fewer than 4 cores")
        self.assertEqual(ball_full.pool_size(100, 3, None), 3)                      # unknown: no memory limit
        self.assertEqual(ball_full.pool_size(100, 3, margin + 100 * need), 3)       # FLIGHTS_WORKERS is the upper limit
        self.assertEqual(ball_full.pool_size(100, 64, margin + 3 * need), 3)
        self.assertEqual(ball_full.pool_size(100, 64, margin + 3 * need - 1), 2)
        self.assertEqual(ball_full.pool_size(100, 64, margin + 2 * need), 2)
        self.assertEqual(ball_full.pool_size(100, 64, margin + 2 * need - 1), 1)    # one worker: no pool
        self.assertEqual(ball_full.pool_size(100, 64, margin), 1)
        self.assertEqual(ball_full.pool_size(100, 64, 300), 1)                      # less than the margin
        self.assertEqual(ball_full.pool_size(100, 64, 0), 1)

    def test_low_memory_fits_here(self):
        """Free memory for one worker only: no pool; the run.log line gives the free memory and the number."""
        ball_full.free_mb = lambda: ball_full.MARGIN_MB + ball_full.WORKER_NEED_MB + 50
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            res = ball_full.fit_chunks(MID, self.jobs(4), workers=6, fn="test_flights_pool:probe")
        self.assertEqual({r["pid"] for _, r in res}, {os.getpid()})
        line = out.getvalue()
        self.assertIn(f"{MID}: flights workers 1 (no pool; FLIGHTS_WORKERS 6, 4 chunks", line)
        self.assertIn(f"free commit memory {ball_full.MARGIN_MB + ball_full.WORKER_NEED_MB + 50} MB", line)

    def test_memory_for_two_workers(self):
        if ball_full.pool_size(4, 2) < 2:
            self.skipTest("one core")
        ball_full.free_mb = lambda: ball_full.MARGIN_MB + 2 * ball_full.WORKER_NEED_MB + 50
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            res = ball_full.fit_chunks(MID, self.jobs(6), workers=6, fn="test_flights_pool:probe")
        self.assertIn(f"{MID}: flights workers 2 (pool;", out.getvalue())
        pids = {r["pid"] for _, r in res}
        self.assertNotIn(os.getpid(), pids)
        self.assertLessEqual(len(pids), 2)

    def test_worker_has_one_blas_thread(self):
        if ball_full.pool_size(3, 2) < 2:
            self.skipTest("one core")
        before = os.environ.get("OPENBLAS_NUM_THREADS")
        res = ball_full.fit_chunks(MID, self.jobs(3), workers=2, fn="test_flights_pool:env")
        self.assertEqual({r["blas"] for _, r in res}, {"1"})
        self.assertEqual(os.environ.get("OPENBLAS_NUM_THREADS"), before)            # this process: as before

    def test_memory_error_in_a_worker_is_fitted_here(self):
        if ball_full.pool_size(3, 2) < 2:
            self.skipTest("one core")
        os.environ["POOLTEST_PARENT"] = str(os.getpid())
        try:
            res = ball_full.fit_chunks(MID, self.jobs(3), workers=2, fn="test_flights_pool:lowmem")
        finally:
            os.environ.pop("POOLTEST_PARENT", None)
        self.assertEqual([s for s, _ in res], ["ok", "ok", "ok"])
        self.assertEqual([r["w0"] for _, r in res], [0.0, 1.0, 2.0])
        self.assertEqual({r["pid"] for _, r in res}, {os.getpid()})

    def test_workers_see_the_state_and_keep_the_order(self):
        if ball_full.pool_size(5, 2) < 2:
            self.skipTest("one core")
        one = ball_full.fit_chunks(MID, self.jobs(5), workers=1, fn="test_flights_pool:probe")
        pool = ball_full.fit_chunks(MID, self.jobs(5), workers=2, fn="test_flights_pool:probe")
        self.assertTrue(all(s == "ok" for s, _ in pool))
        self.assertNotIn(os.getpid(), {r["pid"] for _, r in pool})          # the pool fitted them
        strip = lambda res: [(s, {k: v for k, v in r.items() if k != "pid"}) for s, r in res]
        self.assertEqual(strip(pool), strip(one))
        r = pool[0][1]
        self.assertEqual((r["folder"], r["court"], r["events"], r["tag"]),
                         (self.dir, "court_track_test.json", ball_3d.EVENTS, "_pool_test"))
        self.assertEqual(r["match"], lab.MATCHES[MID])
        self.assertEqual([x["w0"] for _, x in pool], [0.0, 1.0, 2.0, 3.0, 4.0])

    def test_error_of_a_chunk(self):
        for w in (1, 2):
            res = ball_full.fit_chunks(MID, self.jobs(4), workers=w, fn="test_flights_pool:boom")
            self.assertEqual([s for s, _ in res], ["ok", "ok", "error", "error"])
            self.assertEqual(res[2][1], "ValueError no usable path")

    def test_no_jobs(self):
        self.assertEqual(ball_full.fit_chunks(MID, [], workers=4, fn="test_flights_pool:probe"), [])

    def test_script_without_main_guard(self):
        """A worker imports the main script again. A script with no main guard must not run its work again in each
        worker: the worker stops at its start, and the chunks are fitted once, in the script process."""
        if ball_full.pool_size(3, 2) < 2:
            self.skipTest("one core")
        import subprocess, sys
        here = os.path.dirname(os.path.abspath(__file__))
        script = os.path.join(self.dir, "no_guard.py")
        with open(script, "w", encoding="utf-8") as f:
            f.write("import sys\n"
                    f"sys.path.insert(0, {here!r})\n"
                    "import numpy as np, ball_full\n"
                    "ball_full.free_mb = lambda: None\n"
                    "jobs = [(np.zeros((8, 3)) + i, float(i), float(i) + 34.0, float(i) + 2.0) for i in range(3)]\n"
                    "res = ball_full.fit_chunks('pooltest', jobs, workers=2, fn='test_flights_pool:probe')\n"
                    "print('RESULT', [s for s, _ in res], [r['w0'] for _, r in res])\n")
        p = subprocess.run([sys.executable, script], cwd=here, capture_output=True, text=True, timeout=300)
        self.assertEqual(p.returncode, 0, p.stderr[-2000:])
        self.assertEqual([ln for ln in p.stdout.splitlines() if ln.startswith("RESULT")],
                         ["RESULT ['ok', 'ok', 'ok'] [0.0, 1.0, 2.0]"])
        self.assertIn("guard", p.stderr + p.stdout)

    @unittest.skipUnless(os.environ.get("FLIGHTS_POOL_WORK"), "FLIGHTS_POOL_WORK is not set")
    def test_run_same_bytes(self):
        work = os.environ["FLIGHTS_POOL_WORK"]
        lab.MATCHES[MID] = {"id": MID, "video": "x.mp4"}
        lab.mdir = lambda m, _o=self.old[0]: work if m == MID else _o(m)
        ball_events.COURT_TRACK, ball_3d.EVENTS, lab.BLOB_TAG = self.old[2], self.old[3], os.environ.get("BLOB_TAG", self.old[4])
        n = int(np.ceil(len(np.load(os.path.join(work, "pts.npy"))) / 60.0)) if os.path.exists(os.path.join(work, "pts.npy")) else None
        ball_full.WINDOWS[MID] = (0, n) if n else ball_full.WINDOWS[MID]
        out = {}
        old_w = ball_full.WORKERS
        try:
            for w in (1, 3):
                ball_full.WORKERS = w
                name = f"fullflights_pooltest_w{w}.json"
                ball_full.run(MID, name)
                out[w] = open(os.path.join(work, name), "rb").read()
        finally:
            ball_full.WORKERS = old_w
        self.assertEqual(out[1], out[3])


class MacFreeMemory(unittest.TestCase):
    """A148 follow-up: free_memory.commit_free_mb on macOS, with a fake vm_stat."""
    VM_STAT = "\n".join(["Mach Virtual Memory Statistics: (page size of 16384 bytes)",
                         "Pages free:                               12800.",
                         "Pages active:                            200000.",
                         "Pages inactive:                           51200.",
                         "Pages speculative:                         3000."])

    def setUp(self):
        import free_memory
        self.fm = free_memory
        self.saved = (free_memory.sys.platform, free_memory.subprocess.run)
        free_memory.sys.platform = "darwin"

    def tearDown(self):
        self.fm.sys.platform, self.fm.subprocess.run = self.saved

    def fake(self, rc, text):
        import types
        self.fm.subprocess.run = lambda *a, **k: types.SimpleNamespace(returncode=rc, stdout=text)

    def test_free_and_inactive_pages(self):
        self.fake(0, self.VM_STAT)
        self.assertEqual(self.fm.commit_free_mb(), (12800 + 51200) * 16384 // 2 ** 20)     # 1000 MB

    def test_none_when_vm_stat_fails(self):
        self.fake(1, "")
        self.assertIsNone(self.fm.commit_free_mb())
        self.fake(0, "no values")
        self.assertIsNone(self.fm.commit_free_mb())

        def boom(*a, **k):
            raise FileNotFoundError("vm_stat")
        self.fm.subprocess.run = boom
        self.assertIsNone(self.fm.commit_free_mb())


if __name__ == "__main__":
    unittest.main()
