"""Tests of A94 (HC11 to HC13): the three rules for first-serve faults that FAULT_SIDE did not see on the iPhone dev
video: a "fast" event in the court is not a serve (CHAIN_SERVE_END_Y), the feet of the server 1 s before the serve
(CHAIN_STANCE_SIDE), and a short row with no server end (CHAIN_FAULT_NO_END).
Usage: python -m unittest test_fault_a94"""
import unittest
import numpy as np
import chain


def ev(t, near=False, x=2.0, kind="serve", y=None):
    return (t, near, kind, {"p0": [x, y if y is not None else (-11.0 if near else 11.0), 2.5], "v0": [0.0, 20.0, 0.0]})


def box(x):
    """A pose row whose feet (the bottom center of the box) are at court x with the H of the test (identity)."""
    return [0.0, x - 0.2, 0.0, x + 0.2, 5.0]


class Switches(unittest.TestCase):
    def setUp(self):
        self.old = (chain.SERVE_END_Y_ON, chain.STANCE_SIDE, chain.FAULT_NO_END, chain.court_H, chain.near_far)
        chain.court_H = lambda mid, t: np.eye(3)
        self.feet = {}                               # {second: (near x, far x)}

        def nf(p):
            n, f = self.feet.get(int(p[0]), (None, None))
            return (None if n is None else box(n)), (None if f is None else box(f))
        chain.near_far = nf
        self.pose = np.arange(200)[:, None].astype(float)    # pose[s][0] = s

    def tearDown(self):
        chain.SERVE_END_Y_ON, chain.STANCE_SIDE, chain.FAULT_NO_END, chain.court_H, chain.near_far = self.old


class Defaults(unittest.TestCase):
    def test_stance_side_fault_no_end_and_a_3_s_fault_gap_are_on_and_serve_end_y_is_off(self):
        import importlib, os
        names = ("CHAIN_SERVE_END_Y", "CHAIN_STANCE_SIDE", "CHAIN_FAULT_NO_END", "CHAIN_FAULT_GAP")
        keep = {k: os.environ.pop(k) for k in names if k in os.environ}
        try:
            c = importlib.reload(chain)
            self.assertEqual((c.SERVE_END_Y_ON, c.STANCE_SIDE, c.FAULT_NO_END, c.FAULT_GAP), (False, True, True, 3.0))
        finally:
            os.environ.update(keep)
            importlib.reload(chain)


class ServeEndY(Switches):
    def test_a_fast_event_in_the_court_is_not_a_serve_fact(self):
        fast = ev(10.0, near=True, x=0.2, kind="fast", y=-5.9)       # HC13: 1816.65, y -5.94
        chain.SERVE_END_Y_ON = False
        self.assertTrue(chain.serve_fact(fast))
        chain.SERVE_END_Y_ON = True
        self.assertFalse(chain.serve_fact(fast))
        self.assertTrue(chain.serve_fact(ev(10.0, near=True, kind="fast", y=-11.5)))   # behind the baseline
        self.assertTrue(chain.serve_fact(ev(10.0, near=True, kind="serve", y=-8.0)))   # only the "fast" kind
        self.assertFalse(chain.serve_fact(ev(10.0, kind="toss")))

    def test_the_server_end_comes_from_the_pose_when_the_only_event_is_a_fast_hit_in_the_court(self):
        chain.SERVE_END_Y_ON = True
        self.feet = {99: (2.0, -0.4), 100: (2.0, -0.4)}
        serves = [ev(100.6, near=True, x=0.2, kind="fast", y=-5.9)]
        self.assertEqual(chain.serve_pose_side("m", self.pose, serves, 100.0, False), (False, False))
        self.assertIsNone(chain.serve_side(serves, 100.0))
        chain.SERVE_END_Y_ON = False
        self.assertIsNone(chain.serve_side(serves, 100.0))        # |x| 0.2 < SIDE_X: no side, but the near end
        self.assertEqual(chain.serve_pose_side("m", self.pose, serves, 100.0, False), (True, True))


class StanceSide(Switches):
    def test_the_feet_1_s_before_the_serve(self):
        # HC11, the serve 1459.6: the feet -0.62, -0.35 in the two seconds before it, -0.18 in the serve second
        self.feet = {98: (None, -0.62), 99: (None, -0.35), 100: (None, -0.18)}
        serves = [ev(100.6, x=0.51)]
        chain.STANCE_SIDE = False
        self.assertEqual(chain.serve_pose_side("m", self.pose, serves, 99.0, None), (False, True))    # the flight x
        chain.STANCE_SIDE = True
        self.assertEqual(chain.serve_pose_side("m", self.pose, serves, 99.0, None), (False, False))   # the stance

    def test_no_serve_event_keeps_the_row_start(self):
        chain.STANCE_SIDE = True
        self.feet = {99: (None, -0.5), 100: (None, -0.5), 98: (None, 0.9), 97: (None, 0.9)}
        self.assertEqual(chain.serve_pose_side("m", self.pose, [], 100.0, False), (False, False))


class FaultNoEnd(Switches):
    def rows(self, far_x):
        # HC12: a 1-shot row with no server end and no side, then the second-serve point of the far player
        r = {"start": 100.0, "end": 105.0, "fault": None, "serverNear": None, "sideServe": None, "poseSide": None,
             "feetX": (2.4, far_x), "chain": {"shots": [{"t": 101.15, "near": False, "end": "in", "kmh": 136}]}}
        nxt = {"start": 119.0, "end": 134.0, "fault": None, "serverNear": False, "sideServe": (False, False),
               "chain": {"shots": [{"t": 120.2, "end": "in"}] * 5}}
        return chain.fault_rallies([r, nxt], [ev(120.25, x=0.52)])

    def test_off_keeps_the_row(self):
        chain.FAULT_NO_END = False
        self.assertEqual(len(self.rows(-0.59)), 2)

    def test_on_takes_the_server_end_of_the_next_row_and_the_first_shot_as_the_fault(self):
        chain.FAULT_NO_END = True
        got = self.rows(-0.59)
        self.assertEqual([r["start"] for r in got], [119.0])
        self.assertEqual(got[0]["fault"]["t"], 101.15)
        self.assertEqual(got[0]["fault"]["kind"], "chain")
        self.assertEqual(got[0]["fault"]["speed"], 136)

    def test_on_needs_a_server_stance_and_the_same_side(self):
        chain.FAULT_NO_END = True
        self.assertEqual(len(self.rows(-2.4)), 2)       # wide: a receiver stance
        self.assertEqual(len(self.rows(-0.1)), 2)       # |x| < SIDE_X: no side
        self.assertEqual(len(self.rows(0.6)), 2)        # the other side
        self.assertEqual(len(self.rows(None)), 2)       # no pose


class FaultGap(Switches):
    def setUp(self):
        super().setUp()
        self.replay, chain.REPLAY = chain.REPLAY, ""     # A107 "f" counts only the shots up to the row end (test_replay)

    def tearDown(self):
        chain.REPLAY = self.replay
        super().tearDown()

    def test_replay_f_counts_the_shots_up_to_the_row_end(self):
        chain.REPLAY = "f"                               # the shot at 3571.36 is after the row end: 2 shots
        self.assertEqual(len(self.rows(6.0)), 1)

    def rows(self, gap, x2=3.81):
        # point 74: a 3-shot far serve row (the first shot "in": no FAULT_SIDE shot test), then the second serve
        r = {"start": 3566.0, "end": 3568.0, "fault": None, "serverNear": False, "sideServe": (False, True),
             "chain": {"shots": [{"t": 3566.75, "end": "in"}, {"t": 3567.83, "end": "own"},
                                 {"t": 3571.36, "end": "none"}]}}
        nxt = {"start": 3568.0 + gap, "end": 3580.0, "fault": None, "serverNear": False,
               "sideServe": (False, x2 > 0), "chain": {"shots": [{"t": 3573.39, "end": "in"}] * 4}}
        return chain.fault_rallies([r, nxt], [ev(3566.75, x=2.68), ev(3568.0 + gap + 1.4, x=x2)])

    def test_off_keeps_the_row(self):
        old, chain.FAULT_GAP = chain.FAULT_GAP, 0.0
        try:
            self.assertEqual(len(self.rows(4.0)), 2)
        finally:
            chain.FAULT_GAP = old

    def test_a_short_gap_needs_no_shot_test(self):
        old, chain.FAULT_GAP = chain.FAULT_GAP, 5.0
        try:
            got = self.rows(4.0)
            self.assertEqual([r["start"] for r in got], [3572.0])
            self.assertEqual(got[0]["fault"]["t"], 3566.75)
            self.assertEqual(len(self.rows(6.0)), 2)              # a longer gap: the shot test again
            self.assertEqual(len(self.rows(4.0, x2=-3.8)), 2)     # the other side: a new point
        finally:
            chain.FAULT_GAP = old

    def test_a_row_with_long_play_is_not_a_fault(self):
        # A161 (iPhone point 122, plite curves): a real point of 7 shots over 8 s ends 1.9 s before a false serve row.
        # A fault serve ends at once (59 labeled faults: the last event 1.6 s or less after the serve), so the short gap
        # does not remove a row with play long after its first shot.
        r = {"start": 5247.0, "end": 5255.0, "fault": None, "serverNear": False, "sideServe": (False, True),
             "chain": {"shots": [{"t": 5247.3 + 1.2 * k, "end": "in"} for k in range(7)]}}
        nxt = {"start": 5256.86, "end": 5261.86, "fault": None, "serverNear": False, "sideServe": (False, True),
               "chain": {"shots": [{"t": 5256.9, "end": "none"}]}}
        got = chain.fault_rallies([r, nxt], [ev(5247.3, x=2.68), ev(5256.9, x=2.7)])
        self.assertEqual([x["start"] for x in got], [5247.0, 5256.86])


if __name__ == "__main__":
    unittest.main()
