"""Ball round 1: grow() of ball_far.py, and the switches KEEP_NEAR (ball_tracks) and FLIGHT_NEAR (ball_3d).
Usage: python -m unittest test_ball_far"""
import os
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


class AppFar(unittest.TestCase):
    """The far look of the app (detect.py, setting "ballFar")."""
    def test_the_parts_have_whole_groups_and_join_clips_that_touch(self):
        t = np.arange(6000) / 60.0
        self.assertEqual(ball_far.app_plan([(20, 25), (10, 15), (16, 17)], t, 6), [(510, 1080), (1110, 1560)])
        self.assertTrue(all(a % 6 == 0 and b % 6 == 0 for a, b in ball_far.app_plan([(3.333, 4.777), (98, 120)], t, 6)))
        self.assertEqual(ball_far.app_plan([(98, 120)], t, 6)[-1][1], 6000)

    def test_a_long_clip_is_cut_with_no_hole(self):
        plan = ball_far.app_plan([(0, 600)], np.arange(36000) / 60.0, 6)
        self.assertEqual((plan[0][0], plan[-1][1]), (0, 36000))
        self.assertTrue(all(a[1] == b[0] for a, b in zip(plan, plan[1:])))

    def test_join_keeps_the_stronger_find_and_all_other_rows(self):
        near = np.array([[1, 100, 100, 5, 0.6], [1, 500, 500, 5, 0.9], [2, 50, 50, 5, 0.7]], np.float32)
        far = np.array([[1, 102, 101, 9, 0.8], [3, 7, 7, 9, 0.55]], np.float32)
        got = ball_far.app_join(near, far)
        self.assertEqual(got[:, 0].tolist(), [1, 1, 2, 3])
        self.assertEqual(sorted(got[:2, 1].tolist()), [102, 500])
        self.assertTrue(np.array_equal(got[2], near[2]))

    def test_no_far_finds_gives_the_same_rows(self):
        near = np.array([[1, 100, 100, 5, 0.6], [2, 50, 50, 5, 0.7]], np.float32)
        self.assertTrue(np.array_equal(ball_far.app_join(near, near[:0]), near))

    def test_the_own_limit_takes_out_weak_far_finds_and_has_its_own_file(self):
        import tempfile
        import detect, lab
        from unittest import mock
        near = np.array([[1, 100, 100, 5, 0.6], [2, 50, 50, 5, 0.52]], np.float32)
        far = np.array([[1, 300, 300, 9, 0.55], [3, 7, 7, 9, 0.7]], np.float32)
        with tempfile.TemporaryDirectory() as d, mock.patch.object(lab, "BLOB_TAG", "_n"), \
                mock.patch.object(lab, "video_seconds", lambda w: 10), mock.patch.object(detect, "ball_window", lambda n: (0, n)), \
                mock.patch.object(lab, "blob_file", lambda w, a, b: os.path.join(w, "ball%s.npy" % lab.BLOB_TAG)):
            np.save(d + "/near.npy", near)
            np.save(d + "/far.npy", far)
            files = [detect.far_join(d, d + "/near.npy", (d + "/far.npy", "_f"), k) for k in (None, 0.6)]
            self.assertNotEqual(*files)
            self.assertEqual(os.path.basename(files[0]), "ball_f.npy")
            self.assertEqual([np.load(f)[:, 0].tolist() for f in files], [[1, 1, 2, 3], [1, 2, 3]])      # a weak find of the normal look stays


if __name__ == "__main__":
    unittest.main()
