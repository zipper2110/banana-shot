"""Tests of CHAIN_NET_WEAK (A103, E293: net calls from weak evidence). Usage: python -m unittest test_net_weak"""
import os, unittest
import numpy as np
import shot_chain as sc

P = {"margin": 0.0, "net_fwd": 2.0, "net_back": 4.0, "min_speed": 8}


def flight(t0, p0, p1, dur=0.6, n=30):
    v = [(b - a) / dur for a, b in zip(p0, p1)]
    return {"t0": t0, "t1": t0 + dur, "n": n, "rms": 1.0, "p0": list(p0), "p1": list(p1), "v0": v,
            "land": [np.nan, np.nan], "netZ": np.nan}


def quantities(net_z, margin, end_y, end_z=0.5, src=1, to_far=True):
    return {"to_far": to_far, "src": src, "net_z": net_z, "margin": margin, "by": margin, "end_y": end_y,
            "end_z": end_z, "t_rel": -3.0, "sigma": np.nan}


class Mode(object):
    def __init__(self, mode):
        self.mode = mode

    def __enter__(self):
        self.old, sc.NET_WEAK = sc.NET_WEAK, self.mode

    def __exit__(self, *a):
        sc.NET_WEAK = self.old


class Default(unittest.TestCase):
    def test_x_on_p_off(self):
        if "CHAIN_NET_WEAK" not in os.environ:
            self.assertIn("x", sc.NET_WEAK)
            self.assertNotIn("p", sc.NET_WEAK)


class Extrapolated(unittest.TestCase):
    def test_no_decision_from_an_extrapolated_height_alone(self):
        q = quantities(0.70, 2.5, -3.0, end_z=2.0)        # the samples end 3 m before the net, the landing is in
        with Mode(""):
            self.assertFalse(sc.old_decide(q, P))          # "not in": the near hitter loses
        with Mode("x"):
            self.assertIsNone(sc.old_decide(q, P))

    def test_samples_past_the_net_still_decide(self):
        q = quantities(0.70, 2.5, 6.0)
        keep = sc.NET_CALL
        sc.NET_CALL = ""                                    # A118 "y" off: this test checks NET_WEAK "x" alone
        try:
            with Mode("x"):
                self.assertFalse(sc.old_decide(q, P))
        finally:
            sc.NET_CALL = keep

    def test_out_landing_and_high_crossing_do_not_change(self):
        with Mode("x"):
            self.assertFalse(sc.old_decide(quantities(0.70, -1.0, -3.0, end_z=2.0), P))   # out: the hitter loses
            self.assertTrue(sc.old_decide(quantities(1.20, 2.5, -3.0, end_z=2.0), P))     # in: the hitter wins


class NetPass(unittest.TestCase):
    NET = {"t": 10.7, "kind": "net", "conf": 0.9, "dirConf": 1.0, "toFar": True}

    def shot(self, p1_y):
        f = flight(10.0, (0.5, -10.0, 1.0), (0.8, p1_y, 0.8))
        return {"t": 10.0, "near": True, "how": "first", "fl": [f], "bounces": [], "net": dict(self.NET),
                "reach": None, "weak": False, "serve": None}

    def test_a_flight_that_spans_the_net(self):
        self.assertTrue(sc.net_pass(self.shot(1.5)))
        self.assertFalse(sc.net_pass(self.shot(0.3)))       # ends near the net plane
        self.assertFalse(sc.net_pass(self.shot(-1.0)))      # ends before the net

    def evidence(self, mode, p1_y):
        shots = [self.shot(p1_y)]
        pt = {"end": 16.0, "flights": shots[0]["fl"], "events": []}
        build, sc.build = sc.build, (lambda *a, **k: shots)
        try:
            with Mode(mode):
                return sc._evidence(pt, [], -2.5, None, None, None)
        finally:
            sc.build = build

    def test_the_net_event_decides_unless_p(self):
        self.assertEqual(self.evidence("x", 1.5)["case"], "net_hi")
        self.assertEqual(self.evidence("p", 1.5)["case"], "none")
        self.assertEqual(self.evidence("p", -1.0)["case"], "net_hi")


if __name__ == "__main__":
    unittest.main()
