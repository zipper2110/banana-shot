"""Tests of the flight split of ball_3d (A184, E450): one fitted flight across a hit or a bounce is cut into two.
Usage: python -m unittest test_flight_split"""
import importlib, os, unittest
from unittest import mock
import numpy as np
import ball_3d as b3
from test_near_serve import low_camera


class Sc:
    """A scale with 100 px for each meter (Scale(Hm) gives this from the court)."""
    def m(self, y):
        return np.full(np.shape(y), 100.0)


def path_of(P, parts, f0=0):
    """Rows frame, x, y, peak, track of the flights (p0, v0, frames) one after the other (one track)."""
    rows, f = [], f0
    for p0, v0, n in parts:
        X = b3.simulate(np.asarray(p0, float), np.asarray(v0, float), np.arange(n) / 60.0)
        px = b3.project(P, X)
        rows += [[f + k, px[k, 0], px[k, 1], 1.0, 0.0] for k in range(n)]
        f += n
        last = X[-1]
    return np.array(rows)


def far_hit(P):
    """A ball to the far end and a hit back at frame 30: the image speed changes little."""
    X = b3.simulate(np.array([0.5, 4.0, 1.2]), np.array([0.0, 16.0, 3.0]), np.arange(31) / 60.0)
    return path_of(P, [((0.5, 4.0, 1.2), (0.0, 16.0, 3.0), 30), (tuple(X[30]), (1.5, -17.0, 4.0), 30)])


class FlightSplit(unittest.TestCase):
    def test_off_by_default(self):
        # E450: on, the split loses precision on the seen layer
        with mock.patch.dict(os.environ, {}, clear=False):
            os.environ.pop("FLIGHT_SPLIT", None)
            self.assertFalse(importlib.reload(b3).FLIGHT_SPLIT)
        with mock.patch.dict(os.environ, {"FLIGHT_SPLIT": "1"}):
            self.assertTrue(importlib.reload(b3).FLIGHT_SPLIT)
        importlib.reload(b3)

    def test_a_far_hit_is_split_at_the_hit(self):
        P = low_camera()
        path = far_hit(P)
        one, two, i = b3.best_split(P, path)
        self.assertGreater(one, b3.SPLIT_FLOOR)
        self.assertLess(two, b3.SPLIT_RATIO * one)
        self.assertLessEqual(abs(path[i, 0] - 30), 2)
        kk = b3.split_kinks(path, np.zeros((0, 10), np.float32), P, Sc())
        self.assertEqual(len(kk), 1)
        self.assertLessEqual(abs(kk[0, 0] - 30), 2)
        self.assertEqual(kk[0, 9], 0)

    def test_one_flight_is_not_split(self):
        P = low_camera()
        path = path_of(P, [((0.5, -10.0, 1.0), (0.5, 20.0, 4.0), 60)])
        kk = b3.split_kinks(path, np.zeros((0, 10), np.float32), P, Sc())
        self.assertEqual(len(kk), 0)

    def test_a_short_segment_is_not_tested(self):
        P = low_camera()
        self.assertIsNone(b3.best_split(P, far_hit(P)[:2 * b3.SPLIT_MIN_N - 1]))

    def test_the_log_has_each_tested_segment(self):
        P = low_camera()
        log = []
        b3.split_kinks(far_hit(P), np.zeros((0, 10), np.float32), P, Sc(), log=log)
        self.assertTrue(log[0][5])
        self.assertEqual(len(log[0]), 7)


if __name__ == "__main__":
    unittest.main()
