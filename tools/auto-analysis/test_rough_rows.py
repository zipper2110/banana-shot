"""Tests of A193 (E416) and E482: the row settings of the Rough level (chain.segments with no flights): threshold 0.15,
low 0.05, join gap 3.5 s, minimum length 3 s (the app values of claude/s5-rows). The ball path keeps the "threshold"
setting and JOIN_GAP. Usage: python -m unittest test_rough_rows"""
import unittest
import numpy as np
import chain

CFG = {"threshold": 0.5, "shortPoints": False}


def curve(n, parts):
    """A rally curve of n s: parts = [(start, end, value)], 0.0 elsewhere."""
    p = np.zeros(n, np.float32)
    for a, b, v in parts:
        p[a:b] = v
    return p


def rough(p):
    return [(a, b) for a, b, _ in chain.segments(p, None, CFG)[0]]


class RoughRows(unittest.TestCase):
    def test_the_settings(self):
        self.assertEqual((chain.ROUGH_HI, chain.ROUGH_LO, chain.ROUGH_JOIN, chain.ROUGH_MIN_LEN), (0.15, 0.05, 3.5, 3.0))

    def test_a_weak_point_over_015_is_a_row(self):
        # the "threshold" of the settings (0.5, the app value) does not change the Rough level
        self.assertEqual(rough(curve(40, [(10, 16, 0.17)])), [(10.0, 16.0)])
        self.assertEqual(rough(curve(40, [(10, 16, 0.13)])), [])

    def test_the_start_goes_back_while_the_curve_is_005_or_more(self):
        self.assertEqual(rough(curve(40, [(6, 10, 0.07), (10, 16, 0.9)])), [(6.0, 16.0)])
        self.assertEqual(rough(curve(40, [(6, 10, 0.03), (10, 16, 0.9)])), [(10.0, 16.0)])

    def test_a_row_under_3_s_is_dropped(self):
        self.assertEqual(rough(curve(40, [(10, 12, 0.9)])), [])
        self.assertEqual(rough(curve(40, [(10, 13, 0.9)])), [(10.0, 13.0)])

    def test_rows_with_a_gap_under_35_s_are_one_row(self):
        self.assertEqual(rough(curve(60, [(10, 16, 0.9), (19, 25, 0.9)])), [(10.0, 25.0)])     # gap 3 s
        self.assertEqual(rough(curve(60, [(10, 16, 0.9), (20, 26, 0.9)])), [(10.0, 16.0), (20.0, 26.0)])   # gap 4 s

    def test_the_ball_path_keeps_the_threshold_setting(self):
        p = curve(40, [(10, 16, 0.47)])
        rows, _ = chain.segments(p, {"flights": []}, CFG)
        self.assertEqual(rows, [])                                     # 0.47 < 0.5: no row with the ball pass


if __name__ == "__main__":
    unittest.main()
