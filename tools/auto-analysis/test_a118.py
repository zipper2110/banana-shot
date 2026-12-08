"""Tests of A118 (net call winners, A112 class "net call"): "r" = a weak net event does not decide when a later flight
comes back over the net toward the hitter (returned_over_net, iPhone point 9); "y" = the net height of the old rule
does not say "not in" when the run is tracked past the net zone (passed_net, iPhone point 11).
Usage: python -m unittest test_a118"""
import unittest
import numpy as np
import shot_chain as sc

P = {"margin": -0.15, "net_fwd": 2.0, "net_back": 4.0, "min_speed": 8}     # chain.PARAMS


def flight(t0, t1, p0, p1, net_z, kmh=97.0, n=40):
    """A good flight from p0 to p1 with the speed kmh along the line between them."""
    v = np.array(p1, float) - np.array(p0, float)
    v = v / np.linalg.norm(v) * kmh / 3.6
    return {"t0": t0, "t1": t1, "p0": list(p0), "p1": list(p1), "v0": list(v), "netZ": net_z, "n": n, "rms": 1.0,
            "land": [np.nan, np.nan], "landT": np.nan}


class Defaults(unittest.TestCase):
    def test_r_is_on_and_y_is_off(self):
        import importlib, os
        keep = os.environ.pop("CHAIN_NET_CALL", None)
        try:
            importlib.reload(sc)
            self.assertIn("r", sc.NET_CALL)
            self.assertNotIn("y", sc.NET_CALL)
        finally:
            if keep is not None:
                os.environ["CHAIN_NET_CALL"] = keep
            importlib.reload(sc)


class ReturnedOverNet(unittest.TestCase):
    """iPhone point 9: the near shot 1496.21 with a net event at 1497.1 (dirConf 0.33); the far flight 1499.28
    (97 km/h) comes back toward the near end over the net at 1.92 m."""
    SH = {"near": True, "net": {"t": 1497.1, "dirConf": 0.33}}

    def test_point_9(self):
        back = flight(1499.28, 1499.9, [0.5, 6.0, 2.2], [0.3, -1.43, 2.03], 1.92)
        self.assertTrue(sc.usable(back) and sc.pos_ok(back))
        self.assertTrue(sc.returned_over_net([back], self.SH, 1500.5))

    def test_a_crossing_outside_the_net_posts(self):
        # lab m1030 3635.4: a slow ball at x -10.9 m crosses the net plane beside the court
        side = flight(1499.28, 1499.9, [-10.94, 1.42, 1.62], [-10.94, -0.38, 0.8], 1.07, kmh=24.0)
        self.assertFalse(sc.returned_over_net([side], self.SH, 1500.5))

    def test_a_low_or_late_flight_or_a_flight_away_from_the_hitter(self):
        low = flight(1499.28, 1499.9, [0.5, 6.0, 1.0], [0.3, -1.43, 0.9], 0.95)
        late = flight(1501.0, 1501.6, [0.5, 6.0, 2.2], [0.3, -1.43, 2.03], 1.92)
        away = flight(1499.28, 1499.9, [0.3, -1.43, 2.03], [0.5, 6.0, 2.2], 1.92)
        before = flight(1496.5, 1497.0, [0.5, 6.0, 2.2], [0.3, -1.43, 2.03], 1.92)
        for f in (low, late, away, before):
            self.assertFalse(sc.returned_over_net([f], self.SH, 1500.5))

    def test_a_far_hitter(self):
        sh = {"near": False, "net": {"t": 10.0, "dirConf": 0.2}}
        back = flight(11.0, 11.6, [0.0, -6.0, 2.0], [0.0, 2.0, 1.8], 1.5)
        self.assertTrue(sc.returned_over_net([back], sh, 12.0))


class PassedNet(unittest.TestCase):
    def setUp(self):
        self.keep = sc.NET_CALL

    def tearDown(self):
        sc.NET_CALL = self.keep

    def q_11(self):
        """iPhone point 11: the far shot 1561.17, net height 0.71 m, the run ends 7.78 m past the net at 0.55 m, the fit
        landing 8.71 m past the net (in by 1.92 m)."""
        return {"to_far": False, "src": 1, "net_z": 0.71, "end_y": 7.78, "end_z": 0.55, "margin": 1.92, "t_rel": -3.8}

    def test_point_11(self):
        sc.NET_CALL = "r"
        self.assertTrue(sc.old_decide(self.q_11(), P))            # "not in": the hitter (far) loses, near wins
        self.assertEqual(sc.old_case_key(self.q_11(), P), "out")
        sc.NET_CALL = "ry"
        self.assertFalse(sc.old_decide(self.q_11(), P))           # in: far wins (the user)
        self.assertEqual(sc.old_case_key(self.q_11(), P), "in")

    def test_a_run_that_ends_in_the_net_zone(self):
        sc.NET_CALL = "ry"
        q = dict(self.q_11(), end_y=1.5)                         # not past net_fwd (2 m): the net height still decides
        self.assertFalse(sc.passed_net(q, P))
        q = dict(self.q_11(), end_y=1.5, end_z=1.9)
        self.assertTrue(sc.old_decide(q, P))


if __name__ == "__main__":
    unittest.main()
