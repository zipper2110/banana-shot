"""Tests of the refined neighbor models of BEST3 (A146, court_track.best3, E289).
Usage: python -m unittest test_best3_refine"""
import importlib, os, unittest
from unittest import mock
import numpy as np
import court_track
from test_best3 import dist_map, shifted, win
from test_no_camera import H_CAM


def fake_fits(fits):
    """best3_fit from a table: the fit of each picture for the model with this H[0][2]."""
    return mock.patch.object(court_track, "best3_fit", lambda dt, H: fits[round(H[0][2])][dt])


def track3():
    """B (H[0][2] = 1), W (2), A (3): W is weak."""
    tr = [win(0, np.eye(3), 0.5), win(60, np.eye(3), 1.5), win(120, np.eye(3), 0.4)]
    for w, x in zip(tr, (1, 2, 3)):
        w["H"][0][2] = float(x)
    return tr


def refined(x):
    """A refine_of that gives each neighbor as a model with H[0][2] = x + its own H[0][2] * 10."""
    def refine_of(w, m):
        H = np.eye(3)
        H[0][2] = x + m["H"][0][2] * 10
        return {"t0": m["t0"], "H": H.tolist(), "corners": [[1.0, 2.0]] * 4}
    return refine_of


class Refined(unittest.TestCase):
    def test_a_refined_neighbor_wins_over_a_wrong_weak_model(self):
        # m1113 1860 s: the stale B and A fit worse than W, the refined A fits much better.
        tr = track3()
        fits = {1: [1.78] * 3, 2: [0.86] * 3, 3: [1.29] * 3, 10: [0.72] * 3, 30: [0.48] * 3}
        with fake_fits(fits):
            ch = court_track.best3("m", tr, 180, dts_of=lambda t0, t1: [0, 1, 2], refine_of=refined(0))
        self.assertEqual(ch, [60])
        self.assertEqual(tr[1]["best3"]["from"], 120)
        self.assertTrue(tr[1]["best3"]["refined"])
        self.assertEqual(tr[1]["H"][0][2], 30.0)
        self.assertEqual(tr[1]["corners"], [[1.0, 2.0]] * 4)
        self.assertEqual(tr[1]["cost"], 1.5)                                         # the cost stays
        self.assertEqual(set(tr[1]["best3"]["fit"]), {"W", "B", "A", "B'", "A'"})

    def test_the_refined_margin(self):
        for gain, src in ((0.05, None), (0.15, 0)):
            tr = track3()
            fits = {1: [5.0], 2: [1.0], 3: [5.0], 10: [1.0 - gain], 30: [5.0]}
            with fake_fits(fits):
                court_track.best3("m", tr, 180, dts_of=lambda t0, t1: [0], refine_of=refined(0))
            self.assertEqual(tr[1]["best3"]["from"], src, gain)
            self.assertEqual("refined" in tr[1]["best3"], src is not None)

    def test_a_stale_neighbor_still_needs_the_margin_of_A78(self):
        # The A145 clip on the PC: B fits better than W by 0.28 px, under 0.3; no refined candidate.
        tr = track3()
        with fake_fits({1: [0.623], 2: [0.904], 3: [9.0]}):
            court_track.best3("m", tr, 180, dts_of=lambda t0, t1: [0], refine_of=lambda w, m: None)
        self.assertIsNone(tr[1]["best3"]["from"])
        self.assertEqual(set(tr[1]["best3"]["fit"]), {"W", "B", "A"})                # no refined model: no candidate

    def test_the_refined_model_is_found_on_the_true_picture(self):
        # The pictures show H_CAM; W is 15 px off, B and A are stale by 6 px; the refined B is H_CAM.
        tr = [win(0, shifted(H_CAM, 0, 6), 0.5), win(60, shifted(H_CAM, 0, 15), 1.6), win(120, shifted(H_CAM, 0, -6), 0.4)]
        ch = court_track.best3("m", tr, 180, dts_of=lambda t0, t1: [dist_map(H_CAM)] * 2,
                               refine_of=lambda w, m: dict(m, H=H_CAM) if m["t0"] == 0 else None)
        self.assertEqual(ch, [60])
        self.assertTrue(tr[1]["best3"]["refined"])
        self.assertEqual(np.asarray(tr[1]["H"]).tolist(), np.asarray(H_CAM).tolist())

    def test_tests_with_their_own_pictures_get_no_refined_candidates(self):
        tr = track3()
        with fake_fits({1: [5.0], 2: [1.0], 3: [5.0]}), mock.patch.object(court_track, "best3_refine", lambda *a: self.fail("no refine")):
            court_track.best3("m", tr, 180, dts_of=lambda t0, t1: [0])
        self.assertEqual(set(tr[1]["best3"]["fit"]), {"W", "B", "A"})


class Switch(unittest.TestCase):
    def test_the_switch(self):
        try:
            with mock.patch.dict(os.environ, {"COURT_BEST3_REFINE": "0"}):
                ct = importlib.reload(court_track)
                self.assertFalse(ct.BEST3_REFINE)
                tr = track3()
                with fake_fits({1: [5.0], 2: [1.0], 3: [5.0], 10: [0.1]}):
                    ct.best3("m", tr, 180, dts_of=lambda t0, t1: [0], refine_of=refined(0))
                self.assertIsNone(tr[1]["best3"]["from"])
            os.environ.pop("COURT_BEST3_REFINE", None)
            self.assertTrue(importlib.reload(court_track).BEST3_REFINE)
        finally:
            importlib.reload(court_track)


if __name__ == "__main__":
    unittest.main()
