"""A167 (S3, the user's iPhone point 23): the box side test of "h" with the side from the feet of the server
(shot_chain.SB_FEET_SIDE, chain.serve_pose_side with feet=True). Usage: python -m unittest test_serve_feet_side"""
import unittest
import numpy as np
import shot_chain as sc
import chain
from test_serve_box import bounce, shot, serve_ev, Switch


def serve(x0=-0.62, bx=0.36, by=4.08):
    """A near serve (point 23): the flight starts x0 from the middle, the first bounce at (bx, by) in the far half."""
    return shot(10.0, True, [bounce(10.6, bx, by)], x0=x0)


class FeetSide(unittest.TestCase):
    def end(self, sh, side, kind="toss+serve", x0=-0.62):
        with Switch("esh"):
            sc.mark_serves([sh], [serve_ev(10.0, True, x0=x0, kind=kind)], side=side)
            return sc.shot_end(sh)[0]

    def test_on_by_default(self):
        self.assertTrue(sc.SB_FEET_SIDE)

    def test_the_feet_side_counts_near_the_middle(self):
        # point 23: deuce side (+1) from the feet, the flight starts 0.62 m from the middle on the other side, the
        # bounce 0.36 m in the wrong box (the same sign as the server): out
        self.assertEqual(self.end(serve(), (True, True, True)), "out")
        self.assertEqual(self.end(serve(bx=-0.36), (True, True, True)), "in")     # the right box

    def test_a_side_from_the_flight_keeps_the_old_rule(self):
        self.assertEqual(self.end(serve(), (True, True)), "in")                   # no third value: not from the feet
        self.assertEqual(self.end(serve(), (True, True, False)), "in")            # the flight fallback of A55

    def test_a_plain_fast_event_keeps_the_old_rule(self):
        # lab m1021 2278.8: the return of a missed serve took a "fast" event
        self.assertEqual(self.end(serve(), (True, True, True), kind="fast"), "in")

    def test_a_far_flight_start_on_the_other_side_wins(self):
        sh = serve(x0=-1.5)
        self.assertEqual(self.end(sh, (True, True, True), x0=-1.5), "in")         # no side test: the two disagree

    def test_the_feet_of_the_other_end_do_not_count(self):
        sh = serve()
        self.assertEqual(self.end(sh, (False, True, True)), "in")
        self.assertFalse(sh["serve"]["feet"])

    def test_the_switch_off_is_the_old_rule(self):
        old, sc.SB_FEET_SIDE = sc.SB_FEET_SIDE, False
        try:
            self.assertEqual(self.end(serve(), (True, True, True)), "in")
        finally:
            sc.SB_FEET_SIDE = old


class PoseSideSource(unittest.TestCase):
    def test_the_third_value_says_where_the_side_is_from(self):
        ev = [(100.2, True, "toss+serve", {"p0": [-0.62, -11.8, 2.6], "v0": [0.0, 40.0, -1.0]})]
        old = chain.pose_feet_x
        try:
            chain.pose_feet_x = lambda mid, pose, t, near: 1.2
            self.assertEqual(chain.serve_pose_side("m", np.zeros(1), ev, 100.0, None, feet=True), (True, True, True))
            self.assertEqual(chain.serve_pose_side("m", np.zeros(1), ev, 100.0, None), (True, True))
            chain.pose_feet_x = lambda mid, pose, t, near: None
            self.assertEqual(chain.serve_pose_side("m", np.zeros(1), ev, 100.0, None, feet=True), (True, False, False))
        finally:
            chain.pose_feet_x = old


if __name__ == "__main__":
    unittest.main()
