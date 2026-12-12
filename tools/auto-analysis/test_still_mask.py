"""Tests of the still-blob mask of ball_3d (A189, E452): a ball that lies still on the court must not take the tracker.
Usage: python -m unittest test_still_mask"""
import importlib, os, unittest
from unittest import mock
import numpy as np
import ball_3d as b3
from ball_tracks import link, moving
from ball_events import select


def rows_of(pts):
    """Rows frame, x, y, score, peak of the points (frame, x, y)."""
    return np.array([[f, x, y, 10.0, 0.8] for f, x, y in pts], np.float32)


def still(f0, f1, x=1018.0, y=757.0, seed=1):
    r = np.random.default_rng(seed)
    return [(f, x + r.normal(0, 0.6), y + r.normal(0, 0.6)) for f in range(f0, f1)]


def flight(f0, n, x0, y0, vx, vy, g=0.0):
    return [(f0 + k, x0 + vx * k, y0 + vy * k + 0.5 * g * k * k) for k in range(n)]


class StillMask(unittest.TestCase):
    def test_on_by_default(self):
        with mock.patch.dict(os.environ, {}, clear=False):
            os.environ.pop("STILL_MASK", None)
            self.assertTrue(importlib.reload(b3).STILL_MASK)
        with mock.patch.dict(os.environ, {"STILL_MASK": "0"}):
            self.assertFalse(importlib.reload(b3).STILL_MASK)
        importlib.reload(b3)

    def test_a_still_ball_goes_and_the_moving_ball_stays(self):
        # m001 point 67 (m1015 45:20.8): a ball lies on the court for 18 s; the serve flies near it
        lie = still(0, 1100)
        serve = flight(600, 80, 760.0, 680.0, 3.0, -2.5)
        r = rows_of(lie + serve)
        k = b3.still_mask(r)
        self.assertLess(k[:len(lie)].sum(), 5)                 # the still ball is masked (its first and last frames may stay)
        self.assertTrue(k[len(lie):].all())                    # each sample of the serve stays

    def test_the_serve_wins_after_the_mask(self):
        lie = still(0, 1100)
        serve = flight(600, 80, 900.0, 700.0, 3.0, -2.5)
        r = rows_of(lie + serve)
        after = select(moving(link(r[b3.still_mask(r)])))
        on = after[np.isin(after[:, 0], np.arange(600, 680))]
        self.assertGreater(len(on), 70)
        self.assertTrue((np.hypot(on[:, 1] - 1018, on[:, 2] - 757) > 50).all())

    def test_a_toss_apex_stays(self):
        # a far toss: up and down in 0.9 s, about 20 px for each meter (slow near the top)
        toss = [(k, 980.0, 300.0 - 20 * (4.5 * k / 60 - 0.5 * 9.81 * (k / 60) ** 2)) for k in range(55)]
        self.assertTrue(b3.still_mask(rows_of(toss)).all())

    def test_a_ball_rolling_slowly_stays(self):
        roll = flight(0, 120, 500.0, 600.0, 0.5, 0.0)              # 30 px/s
        self.assertTrue(b3.still_mask(rows_of(roll)).all())

    def test_a_ball_rolling_to_a_stop_goes(self):
        # m1021 14:52 to 14:59 (library RC06): a ball rolls 13 px/s for 7 s, then lies still
        roll = flight(0, 420, 959.0, 518.0, -0.22, 0.2) + still(420, 800, 867.0, 602.0)
        k = b3.still_mask(rows_of(roll))
        self.assertLess(k.sum(), 0.05 * len(roll))

    def test_a_flight_past_a_still_ball_stays(self):
        lie = still(0, 600, 900.0, 600.0)
        fl = flight(300, 60, 700.0, 400.0, 6.0, 6.0)            # passes the still ball at frame 333
        k = b3.still_mask(rows_of(lie + fl))
        self.assertGreaterEqual(k[len(lie):].sum(), 54)

    def test_no_rows(self):
        self.assertEqual(len(b3.still_mask(np.zeros((0, 5), np.float32))), 0)


if __name__ == "__main__":
    unittest.main()
