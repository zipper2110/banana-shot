"""Tests of A104 (S4 A95 classes 2 and 5): the ball handling after the point (CHAIN_HANDLING) and the graded winner of a
predicted landing near a line (CHAIN_PRED_LINE).
Usage: python -m unittest test_a104"""
import unittest
import chain
import shot_chain as sc


def shot(t, near, court=None, weak=False):
    """A chain shot with one flight and, with court (x, y of the video court), one bounce event."""
    b = [] if court is None else [{"t": t + 0.8, "court": list(court), "conf": 0.05}]
    return {"t": t, "near": near, "how": "back", "fl": [{"t0": t, "t1": t + 1.0}], "bounces": b, "net": None, "weak": weak}


class Defaults(unittest.TestCase):
    def test_pred_line_is_on_and_handling_is_off(self):
        import importlib, os
        names = ("CHAIN_HANDLING", "CHAIN_PRED_LINE")
        keep = {k: os.environ.pop(k) for k in names if k in os.environ}
        try:
            s = importlib.reload(sc)
            self.assertEqual((s.HANDLING, s.PRED_LINE), (False, True))
        finally:
            os.environ.update(keep)
            importlib.reload(sc)
            importlib.reload(chain)


class HandlingStart(unittest.TestCase):
    def test_point_21_a_bounce_far_behind_the_baseline(self):
        # the near serve; the far return out by 0.07 m; a near ball 6.9 m behind the far baseline; a weak own shot
        shots = [shot(1849.3, True), shot(1850.1, False, (-4.19, -6.42)), shot(1851.7, True, (3.63, 18.8)),
                 shot(1855.2, True, (0.86, -8.4), weak=True), shot(1858.1, False)]
        self.assertEqual(sc.handling_start(shots, 4), 2)
        self.assertIsNone(sc.handling_start(shots, 1))

    def test_a_weak_own_shot(self):
        shots = [shot(10.0, True), shot(11.0, False, (1.0, -5.0)), shot(12.5, True, (0.5, -8.0), weak=True)]
        self.assertEqual(sc.handling_start(shots, 2), 2)
        shots[2]["weak"] = False                    # a own shot that is not weak: the point ends with it
        self.assertIsNone(sc.handling_start(shots, 2))

    def test_not_a_ball_out_by_less_than_3_m_or_the_serve(self):
        shots = [shot(10.0, True, (0.0, 16.0)), shot(11.0, False, (1.0, -14.5))]
        self.assertIsNone(sc.handling_start(shots, 1))           # 2.6 m behind the baseline; the serve is not tested


class Evidence(unittest.TestCase):
    """evidence() with a fixed _evidence: the rules only change what happens after it."""

    def setUp(self):
        self.keep = (sc.HANDLING, sc.PRED_LINE, sc._evidence, sc.predicted_end, sc.old_rule, sc.HANDLE_OUT)
        self.calls = []

        def ev(pt, nets, t_cut, q, w, case, m=8.0):
            self.calls.append(pt["end"])
            last = sc.last_shot(self.shots, pt["end"], t_cut)
            return {"nearWins": self.wins.get(last), "case": self.cases.get(last, "none"), "shots": self.shots, "last": last}
        sc._evidence = ev
        sc.old_rule = lambda pt, t_cut, p: (None, None, None)

    def tearDown(self):
        sc.HANDLING, sc.PRED_LINE, sc._evidence, sc.predicted_end, sc.old_rule, sc.HANDLE_OUT = self.keep

    def test_handling_decides_from_the_shot_before_it(self):
        self.shots = [shot(1849.3, True), shot(1850.1, False, (-4.19, -6.42)), shot(1851.7, True, (3.63, 18.8)),
                      shot(1858.1, False)]
        self.wins, self.cases = {1: True, 3: False}, {1: "out_line_early", 3: "back_in"}
        sc.HANDLING, sc.HANDLE_OUT = False, False
        self.assertEqual(sc.evidence({"end": 1863.0}, [], -2.5, p={})["case"], "back_in")
        sc.HANDLE_OUT = True                                       # A111: the far return 1850.1 is out
        r = sc.evidence({"end": 1863.0}, [], -2.5, p={})
        self.assertEqual((r["last"], r["case"], r["handling"]), (1, "out_line", 2))
        sc.HANDLING = True
        r = sc.evidence({"end": 1863.0}, [], -2.5, p={})
        self.assertEqual((r["last"], r["nearWins"], r["case"], r["handling"]), (1, True, "out_line", 2))
        self.assertAlmostEqual(self.calls[-1], 1851.7 + 2.5)     # the time cut is at the start of the handling shot

    def test_a_predicted_landing_near_a_line(self):
        # point 12: the last near shot has no seen end; its fit lands 0.94 m inside
        self.shots = [shot(1595.0, False), shot(1597.6, True)]
        self.wins, self.cases = {}, {}
        sc.predicted_end = lambda sh, events: {"end": "line", "margin": 0.94}
        sc.PRED_LINE = False
        self.assertEqual(sc.evidence({"end": 1600.2}, [], -2.5, p={})["case"], "none")
        sc.PRED_LINE = True
        r = sc.evidence({"end": 1600.2}, [], -2.5, p={})
        self.assertEqual((r["nearWins"], r["case"]), (True, "pred_line"))
        self.assertAlmostEqual(r["pGraded"], sc.phi(0.94 / 1.2), places=6)
        self.assertAlmostEqual(r["pGraded"], 0.783, places=3)
        sc.predicted_end = lambda sh, events: {"end": "line", "margin": -0.3}
        r = sc.evidence({"end": 1600.2}, [], -2.5, p={})
        self.assertEqual(r["nearWins"], False)                      # out: the hitter loses
        sc.predicted_end = lambda sh, events: {"end": "in", "margin": 2.0}
        self.assertEqual(sc.evidence({"end": 1600.2}, [], -2.5, p={})["case"], "none")   # only the line zone

    def test_the_doubt_letter_of_a_predicted_landing(self):
        row = {"case": "pred_line", "nearWins": True, "last": 0, "shots": [{"t": 1.0, "how": "back", "end": "none"}]}
        self.assertEqual(chain.doubt(row, 10.0), "c")


if __name__ == "__main__":
    unittest.main()
