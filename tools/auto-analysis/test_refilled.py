"""E341: detect.refilled, the frames function of the netmask fill-in with a count and a new decode of a short window
(a failed CUDA decoder start gave windows with no pictures in the resumed iPhone run of 2026-12-10)."""
import unittest
import detect, platform_cfg


class Fake:
    """A frames function: each call gives the pictures 0..n-1 of the window, cut to the length in `plan` (one length
    for each call; the last length for the next calls). It notes the decode mode of each call."""

    def __init__(self, n, plan):
        self.n, self.plan, self.calls, self.modes = n, list(plan), 0, []

    def __call__(self, mid, start, dur, scale):
        cut = self.plan[min(self.calls, len(self.plan) - 1)]
        self.calls += 1
        self.modes.append(platform_cfg._cache.get("decode"))
        for i in range(min(cut, self.n)):
            yield (start, i)


def run(fake, n=20):
    warnings, frees = [], []
    f = detect.refilled(fake, lambda s, d: n, warnings.append, free=lambda: frees.append(1), wait_s=0)
    return list(f("m", 3.0, 1.0, 0.35)), warnings, frees


class RefilledTest(unittest.TestCase):
    def setUp(self):
        self.saved = dict(platform_cfg._cache)
        platform_cfg._cache["decode"] = "cuda"

    def tearDown(self):
        platform_cfg._cache.clear()
        platform_cfg._cache.update(self.saved)

    def test_a_good_decode_is_not_changed(self):
        fake = Fake(20, [20])
        out, warnings, frees = run(fake)
        self.assertEqual([(3.0, i) for i in range(20)], out)
        self.assertEqual((1, [], []), (fake.calls, warnings, frees))

    def test_a_window_with_no_picture_is_decoded_again(self):
        fake = Fake(20, [0, 20])
        out, warnings, frees = run(fake)
        self.assertEqual([(3.0, i) for i in range(20)], out)
        self.assertEqual((2, [], 1), (fake.calls, warnings, len(frees)))

    def test_a_decode_that_stops_in_the_middle_gives_each_picture_once(self):
        fake = Fake(20, [7, 12, 20])
        out, warnings, _ = run(fake)
        self.assertEqual([(3.0, i) for i in range(20)], out)
        self.assertEqual((3, []), (fake.calls, warnings))

    def test_the_last_try_is_the_cpu_path_and_the_mode_comes_back(self):
        fake = Fake(20, [0, 0, 0, 20])
        out, warnings, _ = run(fake)
        self.assertEqual([(3.0, i) for i in range(20)], out)
        self.assertEqual(["cuda", "cuda", "cuda", "software"], fake.modes)
        self.assertEqual("cuda", platform_cfg._cache["decode"])
        self.assertEqual([], warnings)

    def test_a_window_that_stays_short_gives_one_warning(self):
        fake = Fake(20, [3])
        out, warnings, _ = run(fake)
        self.assertEqual([(3.0, i) for i in range(3)], out)
        self.assertEqual(4, fake.calls)
        self.assertEqual(1, len(warnings))
        self.assertIn("3 pictures of about 20", warnings[0])

    def test_a_small_shortfall_inside_the_rule_is_no_retry(self):
        fake = Fake(20, [16])                                    # 0.9 * 20 - 3 = 15
        out, warnings, _ = run(fake)
        self.assertEqual((16, 1, []), (len(out), fake.calls, warnings))


if __name__ == "__main__":
    unittest.main()
