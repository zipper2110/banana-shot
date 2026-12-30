"""Tests of the guard of the ball path (ball_guard.py)."""
import unittest
import numpy as np
import ball_3d
import ball_guard

# a camera 3 m high behind the near baseline that looks along the court (square pixels)
F, C = 1500.0, np.array([0.0, -20.0, 3.0])
R = np.array([[1, 0, 0], [0, 0, -1], [0, 1, 0]], float)
P = np.diag([F, F, 1.0]) @ np.concatenate([R, (-R @ C)[:, None]], 1)
P = np.array([[1, 0, 960], [0, 1, 540], [0, 0, 1.0]]) @ P


def flight(f0, f1, p0, v0):
    end = ball_3d.simulate(np.array(p0, float), np.array(v0, float), [(f1 - f0) / 60.0])[0]
    return {"f0": f0, "f1": f1, "p0": np.array(p0, float), "v0": np.array(v0, float), "p1": end}


class GuardTest(unittest.TestCase):
    def test_a_rolling_ball_is_out_and_a_flying_ball_stays(self):
        t = np.arange(0, 1.0, 1 / 30)
        roll = ball_3d.project(P, np.column_stack([1.5 * t - 1, 6 + 0 * t, 0.033 + 0 * t]))
        p0, v0, _ = ball_3d.fit_flight(P, t, roll)
        a = {"f0": 0, "f1": 58, "p0": p0, "v0": v0, "p1": ball_3d.simulate(p0, v0, [t[-1]])[0]}
        self.assertEqual(ball_guard.judge([a], P), ["A"])
        self.assertEqual(ball_guard.judge([flight(0, 58, (0, -11, 1), (1, 18, 5))], P), [""])

    def test_a_short_piece_must_meet_both_neighbors(self):
        a = flight(0, 40, (0, 8, 1.0), (0, -15, 5))
        hit = ball_guard.place(a, [42 / 60.0])[0]
        b = flight(52, 100, hit + np.array([0, 2.0, 0.6]), (0, 18, 3))
        start = b["p0"] - 10 / 60.0 * b["v0"]
        ball = flight(43, 50, start + np.array([0, 0.3, 0]), b["v0"])
        racket = flight(43, 50, hit, (9.0, 1.0, -6.0))
        self.assertEqual(ball_guard.judge([a, ball, b], P), ["", "", ""])
        self.assertEqual(ball_guard.judge([a, racket, b], P), ["", "B", ""])

    def test_a_short_piece_alone_stays(self):
        self.assertEqual(ball_guard.judge([flight(0, 8, (0, -11, 1), (3, 3, 0))], P), [""])

    def test_drop_removes_only_the_finds_of_the_path(self):
        rows = np.array([[0, 10, 10, 1, 1], [0, 50, 50, 1, 1], [9, 12, 12, 1, 1]], np.float32)
        path = rows[[0, 2]]
        out = ball_guard.drop(rows, path, [{"f0": 0, "f1": 2}], ["B"])
        self.assertEqual(out[:, 1].tolist(), [50, 12])


if __name__ == "__main__":
    unittest.main()
