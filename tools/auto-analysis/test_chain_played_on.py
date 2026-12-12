"""A173 (S3; the user's decision on the m001 labels: follow the play as the players did). An out bounce (a serve or any
shot) followed by play does not end the point and is not a fault, unless it is a clear out: past OUT_MARGIN of its half
(the sure-out margin inside the user's 30 to 50 cm band, from the line-call error of E378: near p95 0.19 m, far p95
0.43 m). A clear out ends the point; a hit after it is a likely false hit. The user's guard: "played on" changes only
the point flow, never the call: the shot keeps "end": "out" and its margin, and gets "playedOn", "outMargin" and
"callError" (the review contract).
Usage: python -m unittest test_chain_played_on"""
import unittest
import shot_chain as sc
from test_serve_box import bounce, shot, serve_ev, Switch


def far_serve(x, y_along, t=10.0):
    """A far server: the bounce is in the near half (raw court y = -y_along)."""
    return shot(t, False, [bounce(t + 0.6, x, -y_along)], x0=-1.0)


def evidence(shots, at=(0,)):
    old = sc.build
    try:
        sc.build = lambda *a, **k: shots
        with Switch("esh"):
            sc.mark_serves(shots, [serve_ev(shots[i]["t"], shots[i]["near"], x0=shots[i]["fl"][0]["p0"][0]) for i in at])
            r = sc._evidence({"end": 14.0, "flights": [], "events": None}, [], 2.0, None, None, None)
            return r, sc.export(r, 14.0, 2.0, True)
    finally:
        sc.build = old


def rally(y_serve):
    """A far serve that lands y_serve m from the net in the near half, a near return in, a far shot in."""
    return [far_serve(2.0, y_serve), shot(11.0, True, [bounce(11.7, 1.0, 5.0)]),
            shot(12.4, False, [bounce(13.1, -1.0, -5.0)], x0=-1.0)]


class Switches(unittest.TestCase):
    def setUp(self):
        self.keep = (sc.PLAYED_ON, sc.SB_PLAY_ALL, sc.PO_CUT, sc.PO_CUT_M, sc.LINE_TOUCH)
        sc.PLAYED_ON, sc.SB_PLAY_ALL, sc.PO_CUT, sc.PO_CUT_M, sc.LINE_TOUCH = True, True, "", 0.0, False   # E414: contact point

    def tearDown(self):
        sc.PLAYED_ON, sc.SB_PLAY_ALL, sc.PO_CUT, sc.PO_CUT_M, sc.LINE_TOUCH = self.keep


class Default(unittest.TestCase):
    def test_on_with_the_margins(self):
        import importlib, os
        keep = os.environ.pop("CHAIN_PLAYED_ON", None)
        try:
            importlib.reload(sc)
            self.assertTrue(sc.PLAYED_ON)
            self.assertEqual(sc.OUT_MARGIN, {"near": 0.30, "far": 0.45})
            self.assertEqual(sc.CALL_ERROR, {"near": 0.19, "far": 0.43})
            self.assertEqual(sc.PO_CUT, "")                     # E386: the clear-out cut loses on the lab
            self.assertEqual(sc.PO_CUT_M, 0.0)                  # E413: 0 = the margins of the halves (OUT_MARGIN)
        finally:
            if keep is not None:
                os.environ["CHAIN_PLAYED_ON"] = keep
            importlib.reload(sc)


class Serve(Switches):
    def test_a_close_out_serve_played_on_stays_out_and_the_point_goes_on(self):
        r, ex = evidence(rally(6.40 + 0.22))                    # 0.22 m long: out (past 0.16 m), not a clear out
        self.assertEqual(r["last"], 2)
        self.assertFalse(r["nearWins"])                         # the last shot (far, in) decides
        s0 = ex["shots"][0]
        self.assertEqual(s0["end"], "out")                      # the guard: the call stays out
        self.assertAlmostEqual(s0["margin"], -0.22, places=2)
        self.assertEqual((s0["playedOn"], s0["outMargin"], s0["callError"]), (True, 0.30, 0.19))

    def test_a_clear_out_serve_played_on_stays_out_and_the_point_goes_on(self):
        r, ex = evidence(rally(7.86))                           # 1.46 m long, in play: the default follows the play
        self.assertEqual(r["last"], 2)
        self.assertEqual((ex["shots"][0]["end"], ex["shots"][0]["playedOn"]), ("out", True))

    def test_the_cut_ends_the_point_at_a_clear_out_serve(self):
        sc.PO_CUT = "s"
        r, ex = evidence(rally(7.86))                           # iPhone point 75: 1.46 m long
        self.assertEqual(r["last"], 0)
        self.assertTrue(r["nearWins"])                          # the far server loses
        self.assertEqual((ex["shots"][0]["end"], ex["shots"][0]["playedOn"]), ("out", False))

    def test_the_cut_margin_is_one_setting_for_the_serves(self):
        # A173 (E413, the user's decision): the cut only past CHAIN_PLAYED_ON_CUT_M m, the same for both halves
        sc.PO_CUT, sc.PO_CUT_M = "s", 0.6
        self.assertEqual(evidence(rally(6.40 + 0.5))[0]["last"], 2)      # 0.5 m long: played on
        self.assertEqual(evidence(rally(6.40 + 0.7))[0]["last"], 0)      # 0.7 m long: the point ends

    def test_an_out_serve_with_no_play_ends_the_point(self):
        shots = rally(6.40 + 0.22)[:2]                          # one return only: not in play (A96)
        r, ex = evidence(shots)
        self.assertEqual(r["last"], 0)
        self.assertFalse(ex["shots"][0]["playedOn"])

    def test_off_keeps_the_in_play_exemption(self):
        sc.PLAYED_ON = False
        r, ex = evidence(rally(6.40 + 0.22))
        self.assertEqual(ex["shots"][0]["end"], "in")           # E301: a serve in play gets the full court
        self.assertNotIn("playedOn", ex["shots"][0])


class RallyShot(Switches):
    def shots(self, y_out):
        """A far serve in, a near return out y_out m past the far baseline, a far shot in."""
        return [far_serve(2.0, 5.0), shot(11.0, True, [bounce(11.7, 1.0, sc.BL + y_out)]),
                shot(12.4, False, [bounce(13.1, -1.0, -5.0)], x0=-1.0)]

    def test_a_close_out_is_played_on(self):
        r, ex = evidence(self.shots(0.30))                      # far half: 0.30 m < 0.45 m
        self.assertEqual(r["last"], 2)
        s1 = ex["shots"][1]
        self.assertEqual((s1["end"], s1["playedOn"], s1["outMargin"], s1["callError"]), ("out", True, 0.45, 0.43))

    def test_a_clear_out_is_played_on_by_default(self):
        r, ex = evidence(self.shots(1.0))
        self.assertEqual(r["last"], 2)
        self.assertEqual((ex["shots"][1]["end"], ex["shots"][1]["playedOn"]), ("out", True))

    def test_the_cut_ends_the_point_at_a_clear_out(self):
        sc.PO_CUT = "r"
        r, ex = evidence(self.shots(1.0))
        self.assertEqual(r["last"], 1)
        self.assertFalse(r["nearWins"])                         # the near hitter's ball is out
        self.assertFalse(ex["shots"][1]["playedOn"])

    def test_the_cut_margin_is_one_setting_for_the_rally_shots(self):
        sc.PO_CUT, sc.PO_CUT_M = "r", 0.6
        self.assertEqual(evidence(self.shots(0.5))[0]["last"], 2)       # past the far margin 0.45 m, under 0.6 m
        r, ex = evidence(self.shots(0.7))
        self.assertEqual(r["last"], 1)
        self.assertEqual((ex["shots"][1]["end"], ex["shots"][1]["outMargin"]), ("out", 0.45))   # the call does not change

    def test_a_zero_cut_margin_keeps_the_margins_of_the_halves(self):
        sc.PO_CUT, sc.PO_CUT_M = "r", 0.0
        self.assertEqual(evidence(self.shots(0.5))[0]["last"], 1)       # far half: 0.5 m >= 0.45 m

    def test_off_keeps_the_last_shot(self):
        sc.PLAYED_ON = False
        r, ex = evidence(self.shots(1.0))
        self.assertEqual(r["last"], 2)
        self.assertNotIn("playedOn", ex["shots"][1])


if __name__ == "__main__":
    unittest.main()
