"""Tests of A111 (A109 triage): the server end of a hit in the court only in the fault rule (CHAIN_FAULT_END_Y, HC13),
the narrow ball handling after an "out" (CHAIN_HANDLE_OUT, HC09) and the fit landing that the next flight of the run
contradicts (CHAIN_LAND_CONTRA, HC17).
Usage: python -m unittest test_a111"""
import unittest
import numpy as np
import chain
import shot_chain as sc


def shot(t, near, court=None, weak=False):
    """A chain shot with one flight and, with court (x, y of the video court), one bounce event."""
    b = [] if court is None else [{"t": t + 0.8, "court": list(court), "conf": 0.05}]
    return {"t": t, "near": near, "how": "back", "fl": [{"t0": t, "t1": t + 1.0}], "bounces": b, "net": None, "weak": weak}


def ev(t, near, kind, x0, y0):
    return (t, near, kind, {"p0": [x0, y0, 2.6], "v0": [0.0, 30.0, -1.0]})


class Defaults(unittest.TestCase):
    def test_fault_end_y_and_handle_out_are_on_and_land_contra_is_off(self):
        import importlib, os
        names = ("CHAIN_FAULT_END_Y", "CHAIN_HANDLE_OUT", "CHAIN_LAND_CONTRA")
        keep = {k: os.environ.pop(k) for k in names if k in os.environ}
        try:
            importlib.reload(sc)
            importlib.reload(chain)
            self.assertTrue(chain.FAULT_END_Y)
            self.assertTrue(sc.HANDLE_OUT)
            self.assertFalse(sc.LAND_CONTRA)
        finally:
            os.environ.update(keep)
            importlib.reload(sc)
            importlib.reload(chain)


class FaultEndY(unittest.TestCase):
    def setUp(self):
        self.keep = (chain.FAULT_END_Y, chain.SERVE_END_Y_ON)
        chain.SERVE_END_Y_ON = False

    def tearDown(self):
        chain.FAULT_END_Y, chain.SERVE_END_Y_ON = self.keep

    def test_a_court_hit(self):
        self.assertTrue(chain.court_hit(ev(10.0, True, "fast", 0.21, -5.94)))     # HC13: 5.94 m from the net
        self.assertFalse(chain.court_hit(ev(10.0, True, "fast", 0.21, -11.5)))    # behind the baseline: a serve
        self.assertFalse(chain.court_hit(ev(10.0, True, "serve", 0.21, -5.94)))   # only "fast" events

    def test_side_without_the_court_hit(self):
        serves = [ev(100.6, True, "fast", 0.21, -5.94), ev(101.0, False, "serve", 1.2, 11.6)]
        self.assertEqual(chain.side_without_court_hits("m", None, serves, 100.0, None), (False, True))
        self.assertFalse(chain.SERVE_END_Y_ON)                                     # the switch of all places stays off

    def rows(self):
        """HC13: a one-shot row with the far end; the next row has the near end from a court hit (sideServe) and the
        far end without it (sideServeY)."""
        r1 = {"start": 1800.0, "end": 1805.0, "chain": {"shots": [{"t": 1801.9, "near": False}]},
              "sideServe": (False, False), "serverNear": False}
        r2 = {"start": 1816.0, "end": 1828.0, "chain": {"shots": [{"t": 1817.0, "near": False}] * 8},
              "sideServe": (True, True), "sideServeY": (False, False), "serverNear": True}
        return [r1, r2]

    def test_the_fault_rule_uses_the_side_without_the_court_hit(self):
        chain.FAULT_END_Y = False
        self.assertEqual(len(chain.fault_rallies(self.rows(), [])), 2)
        chain.FAULT_END_Y = True
        out = chain.fault_rallies(self.rows(), [])
        self.assertEqual([r["start"] for r in out], [1816.0])                     # the fault row goes
        self.assertEqual(out[0]["fault"]["t"], 1801.9)                           # its chain shot is the fault clip
        self.assertEqual(out[0]["fault"]["kind"], "chain")

    def test_row_side(self):
        r = self.rows()[1]
        chain.FAULT_END_Y = False
        self.assertEqual(chain.row_side(r, []), (True, True))
        chain.FAULT_END_Y = True
        self.assertEqual(chain.row_side(r, []), (False, False))
        self.assertEqual(chain.row_side(self.rows()[0], []), (False, False))     # no sideServeY: as before


class HandleOut(unittest.TestCase):
    def test_point_21(self):
        # the near serve; the far return out by 0.07 m; a near ball 6.9 m behind the far baseline; a weak own shot
        shots = [shot(1849.3, True), shot(1850.1, False, (-4.19, -6.42)), shot(1851.7, True, (3.63, 18.8)),
                 shot(1855.2, True, (0.86, -8.4), weak=True), shot(1858.1, False)]
        self.assertEqual(sc.handling_out(shots, 4), 2)
        self.assertIsNone(sc.handling_out(shots, 1))

    def test_a_deep_ball_after_a_ball_in_is_the_end(self):
        shots = [shot(10.0, True), shot(11.0, False, (1.0, -6.0)), shot(12.5, True, (1.0, 18.8))]
        self.assertIsNone(sc.handling_out(shots, 2))       # the shot before is in: the deep ball is the real end

    def test_a_weak_own_shot_is_not_used(self):
        shots = [shot(10.0, True), shot(11.0, False, (-4.19, -6.42)), shot(12.5, True, (0.5, -8.0), weak=True)]
        self.assertIsNone(sc.handling_out(shots, 2))


class LandContra(unittest.TestCase):
    def setUp(self):
        self.keep = sc.LAND_CONTRA

    def tearDown(self):
        sc.LAND_CONTRA = self.keep

    def run_61(self):
        """iPhone point 61: the near flight 3096.427 with a fit landing at y -6.68 (3096.993), and the next flight of
        the run, which starts at 3096.96 at y -4.96 (0.84 m high)."""
        f1 = {"t0": 3096.427, "t1": 3096.81, "p0": [-0.44, -11.07, 2.13], "land": [-0.7, -6.68], "landT": 3096.993}
        f2 = {"t0": 3096.96, "t1": 3097.81, "p0": [-0.98, -4.96, 0.84], "land": [-3.16, 4.36], "landT": 3097.939}
        return [f1, f2]

    def test_point_61(self):
        sc.LAND_CONTRA = False
        self.assertEqual(sc.land_flight(self.run_61(), 1.0), 0)
        sc.LAND_CONTRA = True
        self.assertEqual(sc.land_flight(self.run_61(), 1.0), 1)

    def test_a_flight_after_the_landing_is_no_contradiction(self):
        sc.LAND_CONTRA = True
        run = self.run_61()
        run[1]["t0"] = 3097.2                                # after the landing (+ BF_DT): a ball after a bounce
        self.assertEqual(sc.land_flight(run, 1.0), 0)
        run = self.run_61()
        run[1]["p0"][1] = -6.0                               # only 0.68 m past the landing: inside PRED_ERR
        self.assertEqual(sc.land_flight(run, 1.0), 0)

    def test_no_landing(self):
        sc.LAND_CONTRA = True
        run = self.run_61()
        run[0]["land"] = [np.nan, np.nan]
        self.assertEqual(sc.land_flight(run, 1.0), 0)


if __name__ == "__main__":
    unittest.main()
