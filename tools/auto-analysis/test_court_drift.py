"""A171 (S3; the user's m001 labels, S4 E379): a camera that drifts inside a 60 s window. m1015 from 48:05 to about
51:00: the far baseline moves from 519 px to 491 px and back to 520 px, so one model for each window has a check cost of
1.8 to 3.7 px, and the far baseline was about 2 m too near the net (49:41.147). court_track.drift: a weak window (check
cost TRUST or more, or not ok) next to a trusted window gets DRIFT_STEP s sub-windows; each takes the best of the
previous sub-model and the trusted neighbors, refined on one picture of its time, when the check cost is under TRUST.
Usage: python -m unittest test_court_drift"""
import unittest
import numpy as np
import court_track as ct
import ball_events


def win(t0, cost, ok=True, k=0.0):
    H = np.eye(3); H[1, 2] = k
    return {"t0": t0, "t1": t0 + 60, "H": H.tolist(), "corners": [[0, 0]] * 4, "cost": cost, "ok": ok}


class Stub:
    """sub_fit of the tests: the model of picture s has H[1][2] = s / 100; chk by second (default 0.3)."""
    def __init__(self, chk=None):
        self.chk, self.calls = chk or {}, []

    def __call__(self, s, cands):
        self.calls.append((s, sorted(cands)))
        H = np.eye(3); H[1, 2] = s / 100.0
        src = "prev" if "prev" in cands else "B"
        return {"H": H.tolist(), "corners": [[0, 0]] * 4, "fit": 0.3, "chk": self.chk.get(s, 0.3), "from": src}


class Drift(unittest.TestCase):
    def setUp(self):
        self.keep = ct.DRIFT
        ct.DRIFT = True

    def tearDown(self):
        ct.DRIFT = self.keep

    def test_a_weak_window_gets_sub_windows(self):
        track = [win(0, 0.3), win(60, 2.3), win(120, 0.3)]
        st = Stub()
        got = ct.drift(track, st)
        self.assertEqual([(w["t0"], w["t1"]) for w in got],
                         [(0, 60)] + [(60 + 10 * i, 70 + 10 * i) for i in range(6)] + [(120, 180)])
        self.assertEqual([s for s, _ in st.calls], [65, 75, 85, 95, 105, 115])
        self.assertEqual(st.calls[0][1], ["A", "B"])                 # the first sub: the trusted neighbors
        self.assertEqual(st.calls[1][1], ["A", "B", "prev"])         # then also the sub-model before it
        sub = got[1]
        self.assertTrue(sub["ok"])
        self.assertAlmostEqual(sub["cost"], 0.3)
        self.assertEqual(sub["drift"]["from"], "B")
        self.assertAlmostEqual(ball_events.window_at(got, 98.0)["H"][1][2], 0.95)

    def test_a_sub_window_with_a_high_check_cost_keeps_the_window_model(self):
        track = [win(0, 0.3), win(60, 2.3, k=7.0), win(120, 0.3)]
        got = ct.drift(track, Stub({75: 1.4}))
        bad = [w for w in got if w["t0"] == 70][0]
        self.assertEqual(bad["H"][1][2], 7.0)
        self.assertAlmostEqual(bad["cost"], 2.3)
        self.assertNotIn("drift", bad)

    def test_no_good_sub_window_keeps_the_window(self):
        track = [win(0, 0.3), win(60, 2.3, ok=False), win(120, 0.3)]
        got = ct.drift(track, Stub({s: 2.0 for s in range(65, 120, 10)}))
        self.assertEqual(got, track)

    def test_a_not_ok_window_becomes_ok(self):
        got = ct.drift([win(0, 0.3), win(60, 3.7, ok=False)], Stub())
        self.assertTrue(all(w["ok"] for w in got))
        self.assertEqual(len(got), 7)

    def test_trusted_windows_and_no_trusted_neighbor_do_not_change(self):
        track = [win(0, 0.3), win(60, 0.9)]
        self.assertEqual(ct.drift(track, Stub()), track)
        weak = [win(0, 2.0), win(60, 2.5)]
        self.assertEqual(ct.drift(weak, Stub()), weak)

    def test_the_sub_model_before_carries_to_the_next_weak_window(self):
        # S5 (m001 49:06): m1015 2940-3000 had only far trusted neighbors (2820-2880 is not trusted), so its first
        # sub-windows failed from B and A; the last sub-model of 2880-2940 fits them at 0.3 px
        st = Stub()
        ct.drift([win(0, 0.3), win(60, 2.3), win(120, 2.3), win(180, 0.3)], st)
        first = [c for s, c in st.calls if s == 125][0]
        self.assertIn("prev", first)

    def test_a_failed_sub_window_is_fitted_again_from_the_next_sub_model(self):
        calls = []

        def fit(s, cands):
            calls.append((s, sorted(cands)))
            H = np.eye(3); H[1, 2] = s / 100.0
            ok = s >= 85 or "next" in cands                         # the start of the window fits only from later
            return {"H": H.tolist(), "corners": [[0, 0]] * 4, "fit": 0.3, "chk": 0.3 if ok else 2.0, "from": "x"}
        got = ct.drift([win(0, 0.3, k=7.0), win(60, 2.3, k=7.0), win(120, 2.3, k=7.0)], fit)
        subs = [w for w in got if 60 <= w["t0"] < 120]
        self.assertEqual(len(subs), 6)
        self.assertTrue(all("drift" in w for w in subs))
        self.assertEqual([w["drift"]["from"] for w in subs[:2]], ["next", "next"])
        self.assertAlmostEqual(subs[0]["H"][1][2], 0.65)
        self.assertEqual([c for s, c in calls if s == 75][-1], ["next"])

    def test_off(self):
        ct.DRIFT = False
        track = [win(0, 0.3), win(60, 2.3), win(120, 0.3)]
        self.assertEqual(ct.drift(track, Stub()), track)


class Edge(unittest.TestCase):
    """m1015 52:05 to 52:25: a move inside a window with a low median cost (0.76): its model fits the picture of 52:00
    at 6.8 px. edge_fit(s, H): the picture fit of model H at second s."""
    def setUp(self):
        self.keep = ct.DRIFT
        ct.DRIFT = True

    def tearDown(self):
        ct.DRIFT = self.keep

    def test_a_bad_fit_at_a_window_edge_makes_it_weak(self):
        track = [win(0, 0.3), win(60, 0.76), win(120, 0.3)]
        seen = []

        def edge(s, H):
            seen.append(s)
            return 6.8 if s == 62 else 0.4
        got = ct.drift(track, Stub(), edge)
        self.assertEqual(len(got), 8)
        self.assertIn(62, seen)
        self.assertIn(117, seen)

    def test_good_edges_keep_the_window(self):
        track = [win(0, 0.3), win(60, 0.76), win(120, 0.3)]
        self.assertEqual(ct.drift(track, Stub(), lambda s, H: 0.4), track)


class Default(unittest.TestCase):
    def test_on_with_10_s(self):
        import importlib, os
        keep = os.environ.pop("COURT_DRIFT", None)
        try:
            importlib.reload(ct)
            self.assertTrue(ct.DRIFT)
            self.assertEqual((ct.DRIFT_STEP, ct.DRIFT_FIT), (10, 1.0))
        finally:
            if keep is not None:
                os.environ["COURT_DRIFT"] = keep
            importlib.reload(ct)


if __name__ == "__main__":
    unittest.main()
