"""Tests of A106 (a clothes change): the break of the shirt identity (identity.breaks, identity.ID_BREAK) and the link of
the two sides by the serve end.
Usage: python -m unittest test_a106"""
import unittest
import numpy as np
import identity

D0 = np.array([50.0, 30.0, -30.0])      # near minus far with the old shirts, player 1 near
D1 = np.array([40.0, 60.0, 30.0])       # with the new shirts, as seen when player 1 is far (weak cos to D0: 0.41)


def feats(n0=6, n1=6):
    """n0 rallies with the old shirts (player 1 near), then n1 rallies with the new shirts; a small color noise."""
    rng = np.random.default_rng(7)
    return [D0 + rng.normal(0, 2, 3) for _ in range(n0)] + [D1 + rng.normal(0, 2, 3) for _ in range(n1)]


def gaps(n0=6, n1=6, pause=50.0):
    return [None] + [20.0] * (n0 - 1) + [pause] + [20.0] * (n1 - 1)


class Defaults(unittest.TestCase):
    def test_break_is_on(self):
        import importlib, os
        keep = os.environ.pop("CHAIN_ID_BREAK", None)
        try:
            importlib.reload(identity)
            self.assertTrue(identity.ID_BREAK)
        finally:
            if keep is not None:
                os.environ["CHAIN_ID_BREAK"] = keep
            importlib.reload(identity)


class Break(unittest.TestCase):
    def setUp(self):
        self.keep = identity.ID_BREAK
        identity.ID_BREAK = True

    def tearDown(self):
        identity.ID_BREAK = self.keep

    def test_break_is_at_the_first_rally_with_the_new_shirts(self):
        b = identity.breaks(feats(), gaps())
        self.assertEqual([i for i, _ in b], [6])
        self.assertLess(abs(b[0][1]), identity.BREAK_COS)

    def test_same_server_end_across_the_break_is_an_end_change(self):
        srv = [False] * 12                  # iPhone point 108: the server end stays, so the players changed ends
        self.assertEqual(identity.p1_near(feats(), srv, gaps()), [True] * 6 + [False] * 6)

    def test_other_server_end_across_the_break_is_no_end_change(self):
        srv = [False] * 6 + [True] * 6
        self.assertEqual(identity.p1_near(feats(), srv, gaps()), [True] * 12)

    def test_a_short_pause_is_no_break(self):
        self.assertEqual(identity.breaks(feats(), gaps(pause=identity.BREAK_GAP - 15)), [])
        self.assertEqual(identity.p1_near(feats(), [False] * 12, gaps(pause=identity.BREAK_GAP - 15)), [True] * 12)

    def test_no_serve_uses_the_sign_of_the_weak_cosine(self):
        self.assertEqual(identity.p1_near(feats(), [None] * 12, gaps()), [True] * 12)

    def test_one_bad_color_is_no_break(self):
        f = feats(6, 6)
        f = f[:6] + [D1] + [D0 + 1.0] * 5    # one odd rally, then the old shirts again
        self.assertEqual(identity.breaks(f, gaps()), [])

    def test_switch_off_is_the_old_identity(self):
        identity.ID_BREAK = False
        self.assertEqual(identity.p1_near(feats(), [False] * 12, gaps()), identity._p1_near(feats()))
        self.assertEqual(identity.p1_near(feats(), [False] * 12, gaps()), [True] * 12)


if __name__ == "__main__":
    unittest.main()
