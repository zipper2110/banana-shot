"""Ball round 1: grow() of ball_far.py, and the switches KEEP_NEAR (ball_tracks) and FLIGHT_NEAR (ball_3d).
Usage: python -m unittest test_ball_far"""
import unittest
import numpy as np
import ball_far, ball_tracks


def line(f0, n, x0, y0, vx, vy, peak):
    f = np.arange(f0, f0 + n)
    return np.column_stack([f, x0 + vx * (f - f0), y0 + vy * (f - f0), np.full(n, 5.0), np.full(n, peak)]).astype(np.float32)


class Grow(unittest.TestCase):
    def test_weak_finds_continue_a_piece_at_both_ends(self):
        strong, weak = line(10, 8, 130, 100, 3, 1, 0.8), np.concatenate([line(4, 6, 112, 94, 3, 1, 0.3), line(18, 5, 154, 108, 3, 1, 0.3)])
        self.assertEqual(len(ball_far.grow(strong, weak)), 19)

    def test_weak_finds_never_start_a_piece(self):
        strong, weak = line(10, 8, 130, 100, 3, 1, 0.8), line(4, 30, 900, 500, 3, 1, 0.45)
        self.assertEqual(len(ball_far.grow(strong, weak)), 8)

    def test_a_piece_stops_after_a_quarter_second_of_weak_finds(self):
        strong, weak = line(10, 8, 130, 100, 3, 1, 0.8), line(18, 60, 154, 108, 3, 1, 0.3)
        self.assertLessEqual(len(ball_far.grow(strong, weak)) - 8, ball_far.GROW_BLIND)

    def test_no_weak_finds_gives_the_same_finds(self):
        strong = line(10, 8, 130, 100, 3, 1, 0.8)
        self.assertIs(ball_far.grow(strong, strong[:0]), strong)


class KeepNear(unittest.TestCase):
    def pieces(self):
        piece = lambda *a: line(*a)[:, [0, 1, 2, 4]]
        return [piece(10, 20, 100, 100, 6, 0, 0.8), piece(34, 6, 244, 100, 6, 0, 0.8), piece(34, 6, 900, 600, 6, 0, 0.8)]

    def tearDown(self):
        ball_tracks.KEEP_NEAR = False

    def test_off_drops_both_short_pieces(self):
        ball_tracks.KEEP_NEAR = False
        self.assertEqual(len(ball_tracks.moving(self.pieces())), 1)

    def test_on_keeps_only_the_piece_that_continues_a_kept_one(self):
        ball_tracks.KEEP_NEAR = True
        got = ball_tracks.moving(self.pieces())
        self.assertEqual([float(t[0, 1]) for t in got], [100.0, 244.0])


if __name__ == "__main__":
    unittest.main()
