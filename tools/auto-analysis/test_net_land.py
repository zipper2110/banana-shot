"""Tests of CHAIN_NET_LAND (A97, E291: a net call must agree with the landing). Usage: python -m unittest test_net_land"""
import os, unittest
import numpy as np
import shot_chain as sc

P = {"margin": 0.0, "net_fwd": 2.0, "net_back": 4.0, "min_speed": 8}


def flight(t0, p0, p1, land=(np.nan, np.nan), net_z=np.nan, n=44, dur=0.7):
    """A flight from p0 to p1 (y: m from the net, + = the far side). v0 points from p0 to p1."""
    v = [(b - a) / dur for a, b in zip(p0, p1)]
    return {"t0": t0, "t1": t0 + dur, "n": n, "rms": 1.0, "p0": list(p0), "p1": list(p1), "v0": v,
            "land": list(land), "netZ": net_z}


def shot(t, near, fl, net=None):
    return {"t": t, "near": near, "how": "back", "fl": list(fl), "bounces": [], "net": net, "reach": None,
            "weak": False, "serve": None}


def quantities(net_z, margin, end_y, end_z, src=1, to_far=False):
    return {"to_far": to_far, "src": src, "net_z": net_z, "margin": margin, "by": margin, "end_y": end_y,
            "end_z": end_z, "t_rel": -3.0, "sigma": np.nan}


class Switch(object):
    def __init__(self, on):
        self.on = on

    def __enter__(self):
        self.old, sc.NET_LAND = sc.NET_LAND, self.on

    def __exit__(self, *a):
        sc.NET_LAND = self.old


# The far player hits to the near end (iPhone point 26, A95): the flight ends 0.76 m past the net at 0.41 m, and
# its fit landing is 1.64 m past the net and 1.93 m inside the sideline.
F26 = flight(2045.62, (-0.2, 7.77, 1.67), (-2.05, -0.76, 0.41), land=(-2.19, -1.64), net_z=0.75)


class Default(unittest.TestCase):
    def test_the_default_is_off(self):
        if "CHAIN_NET_LAND" not in os.environ:
            self.assertFalse(sc.NET_LAND)


class LandedIn(unittest.TestCase):
    def test_in_past_the_net(self):
        self.assertTrue(sc.landed_in(F26, -1.0))

    def test_the_direction_counts(self):
        self.assertFalse(sc.landed_in(F26, 1.0))          # the same landing is on the side of a near hitter

    def test_near_a_line_is_not_in(self):
        f = flight(0.0, (0, 8, 1.5), (0, -1, 0.4), land=(0.0, -(sc.PRED_ERR - 0.1)))
        self.assertFalse(sc.landed_in(f, -1.0))           # less than PRED_ERR past the net
        f = flight(0.0, (0, 8, 1.5), (0, -1, 0.4), land=(sc.SW - sc.PRED_ERR + 0.1, -5.0))
        self.assertFalse(sc.landed_in(f, -1.0))           # less than PRED_ERR inside the sideline

    def test_no_landing_or_short_fit(self):
        self.assertFalse(sc.landed_in(flight(0.0, (0, 8, 1.5), (0, -1, 0.4)), -1.0))
        f = flight(0.0, (0, 8, 1.5), (0, -1, 0.4), land=(-2.19, -5.0), n=sc.OLD_LAND_N - 1)
        self.assertFalse(sc.landed_in(f, -1.0))


class NetStop(unittest.TestCase):
    def test_stop_only_when_off(self):
        sh = shot(2045.62, False, [F26])
        with Switch(False):
            self.assertTrue(sc.net_stop(sh, 2046.0))
        with Switch(True):
            self.assertFalse(sc.net_stop(sh, 2046.0))

    def test_a_landing_before_the_net_still_stops(self):
        f = flight(10.0, (-0.2, 7.77, 1.67), (-2.05, -0.76, 0.41), land=(-2.19, 0.5), net_z=0.75)
        with Switch(True):
            self.assertTrue(sc.net_stop(shot(10.0, False, [f]), 11.0))


class OldRule(unittest.TestCase):
    def test_low_net_height_with_an_in_landing(self):
        q = quantities(0.71, 2.51, 5.0, 0.86)              # as iPhone point 11: net height 0.71 m, the run ends 5 m past the net
        keep = sc.NET_CALL
        sc.NET_CALL = ""                                    # A118 "y" off: this test checks NET_LAND alone
        try:
            with Switch(False):
                self.assertTrue(sc.old_decide(q, P))       # "not in": the hitter (far) loses
                self.assertEqual(sc.old_case_key(q, P), "out")
            with Switch(True):
                self.assertFalse(sc.old_decide(q, P))      # in: the hitter wins
                self.assertEqual(sc.old_case_key(q, P), "in")
        finally:
            sc.NET_CALL = keep

    def test_the_net_test_with_an_in_landing(self):
        q = quantities(0.75, 1.64, 0.76, 0.41)              # iPhone point 26: the run ends at the net
        with Switch(False):
            self.assertTrue(sc.old_decide(q, P))
            self.assertEqual(sc.old_case_key(q, P), "net")
        with Switch(True):
            self.assertFalse(sc.old_decide(q, P))
            self.assertEqual(sc.old_case_key(q, P), "in")

    def test_no_change_near_a_line_or_with_no_landing(self):
        for q in (quantities(0.75, sc.PRED_ERR - 0.1, 0.76, 0.41), quantities(0.75, np.nan, 0.76, 0.41, src=0)):
            with Switch(False):
                off = sc.old_decide(q, P)
            with Switch(True):
                self.assertEqual(sc.old_decide(q, P), off)


class CrossedHigh(unittest.TestCase):
    # iPhone point 9: a net event at 1497.075, then a flight over the net at 2.55 m.
    HI = flight(1497.18, (2.8, -4.81, 2.0), (-1.2, 8.97, 1.05), land=(-1.87, 11.28), net_z=2.55, n=55, dur=0.9)

    def test_a_high_crossing(self):
        self.assertTrue(sc.crossed_high([self.HI], 1497.075, 1499.5))

    def test_low_or_same_side_or_out_of_time(self):
        low = dict(self.HI, netZ=sc.NET_HI_Z - 0.05)
        side = dict(self.HI, p1=[-1.2, -0.5, 1.05])
        self.assertFalse(sc.crossed_high([low, side], 1497.075, 1499.5))
        self.assertFalse(sc.crossed_high([self.HI], 1497.2, 1499.5))     # starts before the net event
        self.assertFalse(sc.crossed_high([self.HI], 1497.075, 1497.1))   # starts after the time cut
        self.assertFalse(sc.crossed_high([dict(self.HI, netZ=None)], 1497.075, 1499.5))


class NetLo(unittest.TestCase):
    """_evidence with a given shot list (build() is replaced)."""
    def evidence(self, dir_conf, on):
        net = {"t": 1497.075, "kind": "net", "conf": 0.5, "dirConf": dir_conf, "toFar": True}
        hit = flight(1496.21, (0.5, -10.0, 1.0), (1.0, -1.0, 0.9), n=40, dur=0.5)
        shots = [shot(1496.21, True, [hit], net=net)]
        pt = {"end": 1502.0, "flights": [hit, CrossedHigh.HI], "events": []}
        build, sc.build = sc.build, (lambda *a, **k: shots)
        try:
            with Switch(on):
                return sc._evidence(pt, [], -2.5, None, None, None)
        finally:
            sc.build = build

    def test_net_lo_with_a_later_high_crossing(self):
        self.assertEqual(self.evidence(0.33, False)["case"], "net_lo")
        self.assertEqual(self.evidence(0.33, True)["case"], "none")        # the old rule decides (here: no decision)

    def test_net_hi_stays(self):
        self.assertEqual(self.evidence(0.8, True)["case"], "net_hi")


if __name__ == "__main__":
    unittest.main()
