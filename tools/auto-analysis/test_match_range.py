"""Tests of the match range of detect.py (A81, E262): the settings range, the ball file of the range, the parts of
the ball stage, the cut of a full-video ball file, the keys, and the rallies only inside the range.
Usage: python -m unittest test_match_range"""
import os, tempfile, unittest
import numpy as np
import detect


class MatchRange(unittest.TestCase):
    def test_no_range_and_the_full_video_give_none(self):
        self.assertIsNone(detect.match_range(None, 600))
        self.assertIsNone(detect.match_range([], 600))
        self.assertIsNone(detect.match_range([0, 600], 600))
        self.assertIsNone(detect.match_range([0, 900.5], 600))           # the end after the video: the full video

    def test_whole_seconds_start_down_end_up_inside_the_video(self):
        self.assertEqual(detect.match_range([554.6, 5320.2], 5546), (554, 5321))
        self.assertEqual(detect.match_range([12.0, 900], 600), (12, 600))

    def test_a_range_of_less_than_10_s_is_an_error(self):
        with self.assertRaises(RuntimeError):
            detect.match_range([100, 105], 600)


class Window(unittest.TestCase):
    def tearDown(self):
        detect.RANGE = None

    def test_the_ball_window_is_the_range_or_the_full_video(self):
        self.assertEqual(detect.ball_window(600), (0, 600))
        detect.RANGE = (120, 480)
        self.assertEqual(detect.ball_window(600), (120, 360))
        self.assertEqual(detect.ball_window(600, rng=False), (0, 600))

    def test_range_frames_start_at_the_first_frame_at_or_after_the_start(self):
        pts = np.arange(0, 60, 1 / 60) + 0.004
        i0, i1 = detect.range_frames(pts, (10, 20))
        self.assertGreaterEqual(pts[i0], 10 - 1e-4)
        self.assertLess(pts[i0 - 1], 10)
        self.assertLess(pts[i1 - 1], 20)
        self.assertGreaterEqual(pts[i1], 20 - 1e-4)
        self.assertEqual(detect.range_frames(pts, None), (0, len(pts)))


class Plan(unittest.TestCase):
    PTS = np.arange(0, 600, 1 / 60.0) + 0.002

    def test_no_range_gives_the_plan_of_before(self):
        self.assertEqual(detect.ball_plan(600, 60, self.PTS, part_s=120), detect.ball_plan(600, 60, self.PTS, part_s=120, rng=None))
        self.assertEqual(detect.ball_plan(600, 30, self.PTS, part_s=120), [(0, None, 0, 600)])

    def test_the_parts_cover_the_frames_of_the_range(self):
        rng = (100, 400)
        plan = detect.ball_plan(600, 60, self.PTS, part_s=120, rng=rng)
        i0, i1 = detect.range_frames(self.PTS, rng)
        self.assertEqual(plan[0][0], 0)
        self.assertIsNone(plan[-1][1])
        for (a0, a1, _, _), (b0, _, _, _) in zip(plan, plan[1:]):
            self.assertEqual(a1, b0)                                     # the parts are contiguous
        # the first seek is between the frame before the range and frame 0 of the range
        self.assertTrue(self.PTS[i0 - 1] < plan[0][2] < self.PTS[i0])
        # the last part ends at the range end, and the frames of the plan are the frames of the range
        f0, _, ss, dur = plan[-1]
        self.assertAlmostEqual(ss + dur, 400)
        self.assertLess(f0, i1 - i0)
        for f0, f1, ss, dur in plan[:-1]:
            self.assertTrue(self.PTS[i0 + f0 - 1] < ss < self.PTS[i0 + f0])

    def test_a_30_fps_video_is_one_part_of_the_range(self):
        self.assertEqual(detect.ball_plan(600, 30, self.PTS, rng=(100, 400)), [(0, None, 100, 300)])


class Cut(unittest.TestCase):
    def test_the_cut_keeps_the_rows_of_the_range_with_frame_0_at_the_range_start(self):
        pts = np.arange(0, 100, 1 / 60.0)
        frames = np.arange(0, len(pts), 7)
        d = np.column_stack([frames, frames * 0.5, frames * 0.25, np.ones(len(frames)), np.ones(len(frames))]).astype(np.float32)
        w = tempfile.mkdtemp(prefix="cut_")
        full, blob = os.path.join(w, "full.npy"), os.path.join(w, "range.npy")
        np.save(full, d)
        n = detect.cut_ball(full, blob, pts, (20, 50))
        out = np.load(blob)
        i0, i1 = detect.range_frames(pts, (20, 50))
        want = d[(d[:, 0] >= i0) & (d[:, 0] < i1)]
        self.assertEqual(n, len(want))
        np.testing.assert_array_equal(out[:, 0], want[:, 0] - i0)
        np.testing.assert_array_equal(out[:, 1:], want[:, 1:])
        self.assertFalse(os.path.exists(blob[:-4] + ".tmp.npy"))


class Keys(unittest.TestCase):
    def setUp(self):
        self.w = tempfile.mkdtemp(prefix="rk_")
        open(os.path.join(self.w, "court.json"), "w").write('{"H": [[1, 0, 0], [0, 1, 0], [0, 0, 1]]}')
        self.saved = dict(detect.VIDEO)
        detect.VIDEO.update(bits=8, rotation=0)

    def tearDown(self):
        detect.VIDEO.clear()
        detect.VIDEO.update(self.saved)
        detect.RANGE = None

    def test_no_range_keeps_the_ball_tag_of_before(self):
        before = detect.ball_tag("ball_e38.pth", "dim", 600, self.w)
        self.assertEqual(detect.ball_tag("ball_e38.pth", "dim", 600, self.w, rng=False), before)

    def test_a_range_gives_its_own_tag_and_the_full_tag_stays(self):
        full = detect.ball_tag("ball_e38.pth", "dim", 600, self.w)
        detect.RANGE = (100, 400)
        ranged = detect.ball_tag("ball_e38.pth", "dim", 600, self.w)
        self.assertNotEqual(ranged, full)
        self.assertNotEqual(ranged, detect.ball_tag("ball_e38.pth", "dim", 600, self.w, rng=(100, 401)))
        self.assertEqual(detect.ball_tag("ball_e38.pth", "dim", 600, self.w, rng=False), full)
        # the netmask key (and with it the netband and flights keys) follows the tag
        self.assertNotEqual(detect.netmask_key(ranged), detect.netmask_key(full))


class Rallies(unittest.TestCase):
    def test_the_segments_of_a_range_are_inside_it(self):
        import chain
        prob = np.zeros(200)
        prob[20:40] = 0.9                                                # a "warm-up" rally
        prob[120:150] = 0.9                                              # a match rally
        full = {"flights": []}
        all_seg, _ = chain.segments(prob, full, {"threshold": 0.5})
        seg, _ = chain.segments(prob, full, {"threshold": 0.5}, 100, 200)
        self.assertTrue(any(a < 100 for a, _, _ in all_seg))
        self.assertTrue(seg)
        self.assertTrue(all(a >= 100 for a, _, _ in seg))


if __name__ == "__main__":
    unittest.main()
