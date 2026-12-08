"""Tests of the return-in rule of A120 (shot_chain.return_in, CHAIN_RETURN_IN): after a shot that bounces in, a bounce
event inside the court lines in the half of the hitter 0.3 to 2.5 s later is a return of the receiver that was not
tracked; the receiver wins (case "ret_in").
Usage: python -m unittest test_return_in"""
import unittest
import shot_chain as sc


def shot(near=False, t=4761.22, bounce=(2.46, -9.59), tb=4762.36):
    """A shot of iPhone point 108: the far player hits, the ball bounces in on the near half at tb."""
    return {"t": t, "near": near, "how": "back", "net": None, "weak": False, "serve": None,
            "bounces": [{"t": tb, "court": list(bounce), "conf": 0.06}],
            "fl": [{"t0": t, "t1": tb - 0.1, "n": 30}]}


def bounce(t, x, y):
    return {"t": t, "kind": "bounce", "court": [x, y], "conf": 0.06}


class ReturnIn(unittest.TestCase):
    def setUp(self):
        self.old = (sc.RETURN_IN, sc.build, sc.last_shot)

    def tearDown(self):
        sc.RETURN_IN, sc.build, sc.last_shot = self.old

    def test_on_by_default(self):
        self.assertTrue(sc.RETURN_IN)               # E298: manager decision; CHAIN_RETURN_IN=0 gives the old way

    def test_a_bounce_in_the_half_of_the_hitter_is_a_return(self):
        self.assertTrue(sc.return_in(shot(), [bounce(4763.96, -0.12, 8.27)]))       # point 108

    def test_out_place_half_or_time_is_no_return(self):
        self.assertFalse(sc.return_in(shot(), [bounce(4763.96, -5.9, 8.27)]))       # wide: the return is out
        self.assertFalse(sc.return_in(shot(), [bounce(4763.96, 0.0, 12.5)]))        # long
        self.assertFalse(sc.return_in(shot(), [bounce(4763.96, 0.0, -8.0)]))        # the half of the receiver
        self.assertFalse(sc.return_in(shot(), [bounce(4763.96, 0.0, 0.3)]))         # at the net
        self.assertFalse(sc.return_in(shot(), [bounce(4762.50, 0.0, 8.27)]))        # less than RI_T0 after the bounce
        self.assertFalse(sc.return_in(shot(), [bounce(4765.00, 0.0, 8.27)]))        # more than RI_T1 after the bounce
        self.assertFalse(sc.return_in(shot(), [dict(bounce(4763.96, 0.0, 8.27), kind="hit")]))
        self.assertFalse(sc.return_in(shot(), None))

    def test_the_near_hitter_uses_the_near_half(self):
        sh = shot(near=True, bounce=(1.0, 8.0))
        self.assertTrue(sc.return_in(sh, [bounce(4763.5, 1.0, -7.0)]))
        self.assertFalse(sc.return_in(sh, [bounce(4763.5, 1.0, 7.0)]))

    def evidence(self, events):
        sh = shot()
        sc.build = lambda *a, **k: [sh]
        sc.last_shot = lambda shots, t_end, t_cut: 0
        pt = {"end": 4763.5, "flights": [], "events": events}
        return sc._evidence(pt, [], -2.5, None, None, None)

    def test_the_receiver_wins(self):
        r = self.evidence([bounce(4763.96, -0.12, 8.27)])
        self.assertEqual(r["case"], "ret_in")
        self.assertTrue(r["nearWins"])                 # the far player hit the shot that bounced in
        self.assertIn("return that was not tracked", sc.explain(r, 4763.5, -2.5))
        self.assertEqual(sc.CASE_P["ret_in"], 0.75)

    def test_off_or_no_bounce_keeps_in(self):
        self.assertEqual(self.evidence([])["case"], "in")
        sc.RETURN_IN = False
        r = self.evidence([bounce(4763.96, -0.12, 8.27)])
        self.assertEqual((r["case"], r["nearWins"]), ("in", False))


if __name__ == "__main__":
    unittest.main()
