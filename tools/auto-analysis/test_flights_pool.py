"""Tests of A130 (ball_full.fit_chunks, FLIGHTS_WORKERS): the chunks of the flights stage are fitted in a process pool.
The workers must see the state of this process (the folder and the entry of the match, the switches of the modules),
give the results in the chunk order, and give the same values as the fit in one process. probe and boom stand for
ball_3d.fit_window (a worker imports them by name).
FLIGHTS_POOL_WORK=<work folder> (with fullflights_s0.35.json and the inputs of ball_full.run, a copy): also compares the
output file of run() with 1 and 3 workers byte for byte (a full fit: some minutes).
Usage: python -m unittest test_flights_pool"""
import os, shutil, tempfile, unittest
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

    def tearDown(self):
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


if __name__ == "__main__":
    unittest.main()
