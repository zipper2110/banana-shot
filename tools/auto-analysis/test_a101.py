"""Tests of A101 (S4 A95 classes 3 and 4): a slow flight right after a bounce is not a shot of the old rule
(CHAIN_BOUNCE_FLIGHT), an "_early" chain case yields to a later flight of the old rule (CHAIN_EARLY_OLD), and the
"Not sure" reasons of the chain winner (CHAIN_DOUBT).
Usage: python -m unittest test_a101"""
import unittest
import chain
import shot_chain as sc


def flight(t0, t1, vy, bounce=None, n=24):
    """A flight along the court with vy m/s (the speed is |vy|), and the index of a bounce event at its end."""
    return {"t0": t0, "t1": t1, "v0": [0.0, vy, 0.0], "n": n, "bounceEv": bounce}


class Defaults(unittest.TestCase):
    def test_all_three_rules_are_off(self):
        # E282: no rule has a lab gain with no loss (the journal row has the counts)
        import importlib, os
        names = ("CHAIN_BOUNCE_FLIGHT", "CHAIN_EARLY_OLD", "CHAIN_DOUBT")
        keep = {k: os.environ.pop(k) for k in names if k in os.environ}
        try:
            s, c = importlib.reload(sc), importlib.reload(chain)
            self.assertEqual((s.BOUNCE_FLIGHT, s.EARLY_OLD, c.DOUBT), (False, False, "0"))
        finally:
            os.environ.update(keep)
            importlib.reload(sc)
            importlib.reload(chain)


class BounceFlight(unittest.TestCase):
    # point 61: the far shot bounces at 3095.888; a flight of 16.6 km/h starts 0.04 s later
    EVENTS = [{"t": 3095.888, "kind": "bounce"}]

    def test_a_slow_flight_right_after_the_bounce(self):
        fl = [flight(3094.225, 3095.858, -16.1, bounce=0), flight(3095.925, 3096.31, 4.6)]
        self.assertTrue(sc.post_bounce(fl, 1, self.EVENTS))

    def test_not_fast_late_or_with_no_bounce_before_it(self):
        far = flight(3094.2, 3095.8, -16.1, bounce=0)
        self.assertFalse(sc.post_bounce([far, flight(3095.925, 3096.3, 8.3)], 1, self.EVENTS))      # 30 km/h
        self.assertFalse(sc.post_bounce([far, flight(3096.0, 3096.3, 4.6)], 1, self.EVENTS))        # 0.11 s after
        self.assertFalse(sc.post_bounce([flight(3094.2, 3095.8, -16.1), flight(3095.925, 3096.3, 4.6)], 1, self.EVENTS))
        self.assertFalse(sc.post_bounce([flight(3095.925, 3096.3, 4.6)], 0, self.EVENTS))
        self.assertFalse(sc.post_bounce([far, flight(3095.925, 3096.3, 4.6)], 1, None))

    def test_the_switch_of_the_old_rule(self):
        def full(f, p0y, p1y):
            f.update(p0=[0.0, p0y, 1.0], p1=[0.0, p1y, 0.3], land=[0.0, p1y], landT=f["t1"], netZ=1.2, rms=1.0)
            return f
        fl = [full(flight(3094.225, 3095.858, -16.1, bounce=0), 17.4, -4.5),
              full(flight(3095.925, 3096.31, 4.6), -4.1, -3.3)]
        ev = [{"t": 3095.888, "kind": "bounce", "court": [-0.99, -4.52]}]
        old = sc.BOUNCE_FLIGHT
        try:
            sc.BOUNCE_FLIGHT = False
            q = sc.old_quantities({"end": 3100.0, "flights": fl, "events": ev, "coverage": 1.0}, -2.5)
            self.assertAlmostEqual(q["t_rel"], 3095.925 - 3100.0)          # the ball after the bounce is the last shot
            sc.BOUNCE_FLIGHT = True
            q = sc.old_quantities({"end": 3100.0, "flights": fl, "events": ev, "coverage": 1.0}, -2.5)
            self.assertAlmostEqual(q["t_rel"], 3094.225 - 3100.0)          # the far shot, with its bounce event
            self.assertEqual(q["src"], 2)
        finally:
            sc.BOUNCE_FLIGHT = old


class EarlyOld(unittest.TestCase):
    def setUp(self):
        self.old = (sc.EARLY_OLD, sc._evidence)
        # point 67: the chain decides "out_early" from the near shot at 3318.978 (its last flight ends at 3320.997)
        shots = [{"fl": [{"t0": 3318.978, "t1": 3320.997}]}]
        sc._evidence = lambda pt, nets, t_cut, q, w, case, m=8.0: {"nearWins": False, "case": self.case, "last": 0,
                                                                     "shots": shots}
        self.case = "out_early"

    def tearDown(self):
        sc.EARLY_OLD, sc._evidence = self.old

    def run_it(self, t_rel, src=2):
        q = {"src": src, "t_rel": t_rel}
        return sc.evidence({"end": 3328.0, "events": []}, [], -2.5, old=(q, True, "out_seen"))

    def test_off(self):
        sc.EARLY_OLD = False
        self.assertEqual(self.run_it(-3.1)["case"], "out_early")

    def test_a_later_flight_with_a_landing_decides(self):
        sc.EARLY_OLD = True
        r = self.run_it(-3.1)                       # the old rule: a flight at 3324.9, far ball out (out_seen)
        self.assertEqual((r["nearWins"], r["case"]), (True, "old_out_seen"))

    def test_not_an_earlier_flight_a_flight_with_no_landing_or_a_case_that_is_not_early(self):
        sc.EARLY_OLD = True
        self.assertEqual(self.run_it(-7.5)["case"], "out_early")          # 3320.5: before the end of the last shot
        self.assertEqual(self.run_it(-3.1, src=0)["case"], "out_early")
        self.case = "out"
        self.assertEqual(self.run_it(-3.1)["case"], "out")


class Doubt(unittest.TestCase):
    def setUp(self):
        self.old = chain.DOUBT

    def tearDown(self):
        chain.DOUBT = self.old

    @staticmethod
    def row(case, shots):
        return {"case": case, "nearWins": True, "last": len(shots) - 1, "shots": shots}

    def test_an_in_with_no_tracking_after_the_bounce(self):
        # point 40: the near "in" at 2458.93, tracked 0.0 s after the bounce
        r = self.row("in", [{"t": 2456.5, "how": "hit", "end": "in", "after": 0.58},
                            {"t": 2458.93, "how": "back", "end": "in", "tEnd": 2460.38, "after": 0.0}])
        chain.DOUBT = "0"
        self.assertIsNone(chain.doubt(r, 2461.0))
        chain.DOUBT = "ab"
        self.assertEqual(chain.doubt(r, 2461.0), "in, no tracking after the bounce")
        r["shots"][-1]["after"] = 0.1
        self.assertIsNone(chain.doubt(r, 2461.0))

    def test_a_serve_in_and_the_row_goes_on(self):
        # point 60: the far serve "in" at 3072.41, its bounce at 3073.085
        r = self.row("in", [{"t": 3072.41, "how": "first", "end": "in", "tEnd": 3073.085, "after": 0.86}])
        chain.DOUBT = "b"
        self.assertIsNone(chain.doubt(r, 3076.0))                    # 2.9 s after the bounce
        self.assertEqual(chain.doubt(r, 3077.0), "serve in, the row goes on")
        chain.DOUBT = "a"
        self.assertIsNone(chain.doubt(r, 3077.0))

    def test_no_winner_or_no_last_shot(self):
        chain.DOUBT = "ab"
        self.assertIsNone(chain.doubt(None, 10.0))
        self.assertIsNone(chain.doubt({"case": "none", "nearWins": None, "last": None, "shots": []}, 10.0))


if __name__ == "__main__":
    unittest.main()
