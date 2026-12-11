"""A170 (S3; the user's m001 labels, S4 E379): the end change in the long pause. The players change ends only at a
changeover (after games 1, 3, 5 ... and at a set end), with a pause: in the lab the 39 true changes come 35 s or more
after the row before; 449 of the 497 other gaps are shorter than 30 s. With one P_SWITCH for each gap, m1015 put the
change at 44:52 (13 s pause; two weak color rows) and not at 47:50 (81 s pause): a tie of 2 wrong signs each.
identity.ID_GAP: a gap shorter than SWITCH_GAP s gets the switch probability P_SWITCH_SHORT.
Usage: python -m unittest test_identity_gap"""
import unittest
import numpy as np
import identity

A, B = np.array([0.0, 0.0, -10.0]), np.array([0.0, 0.0, 10.0])
# player 1 near for 10 rallies; the true change at the long pause before rally 10; rallies 12 and 13 have wrong signs
SEQ = [A] * 10 + [B, B, A, A] + [B] * 8
GAPS = [None] + [15.0] * 9 + [81.0] + [12.0] * 11
TRUE = [True] * 10 + [False] * 12


class Defaults(unittest.TestCase):
    def test_on_with_30_s(self):
        import importlib, os
        keep = os.environ.pop("CHAIN_ID_GAP", None)
        try:
            importlib.reload(identity)
            self.assertTrue(identity.ID_GAP)
            self.assertEqual(identity.SWITCH_GAP, 30.0)
        finally:
            if keep is not None:
                os.environ["CHAIN_ID_GAP"] = keep
            importlib.reload(identity)


class Gap(unittest.TestCase):
    def setUp(self):
        self.keep = identity.ID_GAP

    def tearDown(self):
        identity.ID_GAP = self.keep

    def test_the_change_goes_to_the_long_pause(self):
        identity.ID_GAP = True
        self.assertEqual(identity.p1_near(SEQ, None, GAPS), TRUE)

    def test_off_or_no_gaps_keeps_the_old_way(self):
        identity.ID_GAP = False
        old = identity.p1_near(SEQ, None, GAPS)
        self.assertNotEqual(old, TRUE)
        identity.ID_GAP = True
        self.assertEqual(identity.p1_near(SEQ), old)

    def test_strong_colors_still_change_at_a_short_pause(self):
        identity.ID_GAP = True                                  # a missed long pause: 6 strong rallies of the other sign
        seq = [A] * 10 + [B] * 6
        self.assertEqual(identity.p1_near(seq, None, [None] + [15.0] * 15), [True] * 10 + [False] * 6)


if __name__ == "__main__":
    unittest.main()
