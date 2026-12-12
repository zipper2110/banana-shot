"""Tests of CHAIN_SERVE_BOX (A31: a serve is judged against the service box). Usage: python -m unittest test_serve_box"""
import os, unittest
import shot_chain as sc


_TOUCH = []


def setUpModule():
    # E414: these tests check the margins from the contact point; the line touch (on by default) has its own tests
    # (test_court_lines.Call)
    _TOUCH.append(sc.LINE_TOUCH)
    sc.LINE_TOUCH = False


def tearDownModule():
    sc.LINE_TOUCH = _TOUCH.pop()


def bounce(t, x, y):
    """y: m from the net, + = the far side of the court."""
    return {"t": t, "kind": "bounce", "court": [x, y], "conf": 0.1}


def shot(t, near, bounces=(), x0=2.0, dur=0.8):
    s = 1.0 if near else -1.0
    fl = {"t0": t, "t1": t + dur, "p0": [x0, -11.8 * s, 2.6], "p1": [-1.0, 5.0 * s, 0.3], "v0": [0.0, 40.0 * s, -1.0], "n": 20}
    return {"t": t, "near": near, "how": "first", "fl": [fl], "bounces": list(bounces), "net": None, "reach": None,
            "weak": False, "serve": None}


def serve_ev(t, near, x0=2.0, kind="serve"):
    return (t, near, kind, {"p0": [x0, -11.8 if near else 11.8, 2.6], "v0": [0.0, 40.0, -1.0]})


class Switch(object):
    def __init__(self, mode):
        self.mode = mode

    def __enter__(self):
        self.old, sc.SERVE_BOX = sc.SERVE_BOX, self.mode

    def __exit__(self, *a):
        sc.SERVE_BOX = self.old


class Default(unittest.TestCase):
    def test_the_default_is_esh(self):
        # E301: "esh" (the box side, the margin of each half, the in-play exemption in both halves) is on by default
        if "CHAIN_SERVE_BOX" not in os.environ:
            self.assertEqual(sc.SERVE_BOX, "esh")
        if "CHAIN_SERVE_PLAY_ALL" not in os.environ:
            self.assertTrue(sc.SB_PLAY_ALL)
        if "CHAIN_SERVE_FAR_M" not in os.environ:
            self.assertEqual(sc.SB_FAR_Y, 0.6)


class ServeMargin(unittest.TestCase):
    def test_depth_always(self):
        self.assertAlmostEqual(sc.serve_margin(-1.0, 6.71), -0.31)       # E170 s008: 0.31 m behind the service line
        self.assertGreater(sc.serve_margin(-1.0, 5.0), 0.0)

    def test_the_side_line(self):
        self.assertLess(sc.serve_margin(-4.3, 5.0), 0.0)

    def test_the_box_side_when_the_side_is_known(self):
        self.assertGreater(sc.serve_margin(-1.0, 5.0, 2.0), 0.0)          # cross-court: the other sign
        self.assertAlmostEqual(sc.serve_margin(1.0, 5.0, 2.0), -1.0)     # the wrong box
        self.assertAlmostEqual(sc.serve_margin(-1.0, 5.0, -2.0), -1.0)

    def test_no_box_side_near_the_middle(self):
        self.assertGreater(sc.serve_margin(1.0, 5.0, sc.SIDE_X - 0.01), 0.0)
        self.assertGreater(sc.serve_margin(1.0, 5.0, None), 0.0)

    def test_no_side_is_the_old_fault_candidate_test(self):
        # chain.py (E39) used min(SW - |x|, SERVICE_LINE - |y|) with SERVICE_LINE 6.40
        for x, y in ((0.5, 3.0), (-3.9, 6.2), (2.0, 7.1), (4.5, 1.0)):
            self.assertAlmostEqual(sc.serve_margin(x, abs(y)), min(sc.SW - abs(x), 6.40 - abs(y)))


class ShotEnd(unittest.TestCase):
    def test_a_long_serve_is_out_only_with_the_switch(self):
        sh = shot(10.0, True, [bounce(10.6, -1.0, 8.0)])
        sh["serve"] = {"x0": 2.0, "ev": True}
        with Switch("0"):
            self.assertEqual(sc.shot_end(sh)[0], "in")
        with Switch("e"):
            k, m = sc.shot_end(sh)
            self.assertEqual(k, "out")
            self.assertAlmostEqual(m, sc.SL - 8.0)

    def test_a_rally_shot_keeps_the_full_court(self):
        sh = shot(10.0, True, [bounce(10.6, -1.0, 8.0)])
        with Switch("e"):
            self.assertEqual(sc.shot_end(sh)[0], "in")

    def test_the_far_server_and_the_wrong_box(self):
        sh = shot(10.0, False, [bounce(10.6, -1.0, -5.0)], x0=-2.0)   # far server at x < 0: the box is at x > 0
        sh["serve"] = {"x0": -2.0, "ev": True}
        with Switch("e"):
            self.assertEqual(sc.shot_end(sh), ("out", -1.0))


class MarkServes(unittest.TestCase):
    def test_a_shot_at_a_serve_event(self):
        a, b = shot(10.0, True), shot(11.2, False)
        sc.mark_serves([a, b], [serve_ev(10.1, True, x0=1.5)], "e")
        self.assertEqual(a["serve"], {"x0": 1.5, "ev": True, "kind": "serve"})
        self.assertIsNone(b["serve"])

    def test_a_toss_alone_or_the_other_end_is_no_serve(self):
        a = shot(10.0, True)
        sc.mark_serves([a], [serve_ev(10.1, True, kind="toss"), serve_ev(10.1, False)], "e")
        self.assertIsNone(a["serve"])

    def test_no_serve_after_a_shot_of_the_other_end(self):
        a, b = shot(10.0, True), shot(11.2, False)
        sc.mark_serves([a, b], [serve_ev(11.2, False)], "e")
        self.assertIsNone(b["serve"])

    def test_the_second_serve_of_the_same_end(self):
        a, b = shot(10.0, True), shot(16.0, True)
        sc.mark_serves([a, b], [serve_ev(10.0, True), serve_ev(16.05, True)], "e")
        self.assertIsNotNone(a["serve"])
        self.assertIsNotNone(b["serve"])

    def test_the_first_shot_with_no_event_only_with_f(self):
        a = shot(10.0, True, x0=-1.2)
        sc.mark_serves([a], [], "e")
        self.assertIsNone(a["serve"])
        sc.mark_serves([a], [], "ef")
        self.assertEqual(a["serve"], {"x0": -1.2, "ev": False})

    def test_the_shot_that_serve_start_moved(self):
        a = shot(10.0, True)
        a["tToss"] = 9.2
        sc.mark_serves([a], [], "e")
        self.assertTrue(a["serve"] and not a["serve"]["ev"])

    def test_off_marks_nothing(self):
        a = shot(10.0, True)
        sc.mark_serves([a], [serve_ev(10.0, True)], "0")
        self.assertIsNone(a["serve"])


class ServeStart(unittest.TestCase):
    def run_a(self, mode):
        s0 = shot(10.0, True, [bounce(10.6, -1.0, 8.0)])           # in the court, behind the service line
        s1 = shot(16.0, True, [bounce(16.6, -1.0, 5.0)])
        s2 = shot(17.0, False, [bounce(17.8, 1.0, -9.0)])
        with Switch(mode):
            return sc.serve_start([s0, s1, s2], [], [serve_ev(10.0, True), serve_ev(16.0, True)], mode="a")

    def test_a_long_first_serve_is_a_fault_before_the_serve_in_play(self):
        out = self.run_a("e")
        self.assertEqual(len(out), 2)
        self.assertEqual(out[0]["t"], 16.0)
        self.assertEqual(out[0]["before"]["shot"]["t"], 10.0)      # chain.py makes the fault clip (E164 a)

    def test_off_keeps_the_old_list(self):
        self.assertEqual(len(self.run_a("0")), 3)


class Build(unittest.TestCase):
    def test_off_sets_no_serve(self):
        a = shot(10.0, True, [bounce(10.6, -1.0, 8.0)])
        with Switch("0"):
            sc.mark_serves([a], [serve_ev(10.0, True)])
        self.assertIsNone(a["serve"])
        self.assertEqual(sc.shot_end(a)[0], "in")



class SideAndPlay(unittest.TestCase):
    """A96: "s" = the box side from the sideServe of the row (A55). A173: a serve in play keeps the box test."""

    def serve(self, x, y, x0=0.1, near=True):
        sh = shot(10.0, near, [bounce(10.6, x, y)], x0=x0)
        return sh

    def test_the_side_comes_from_side_serve(self):
        for x, end in ((1.0, "out"), (-1.0, "in")):              # near server at x > 0: the box is at x < 0
            sh = self.serve(x, 5.0)                               # x0 0.1: the flight gives no side
            with Switch("es"):
                sc.mark_serves([sh], [serve_ev(10.0, True, x0=0.1)], side=(True, True))
                self.assertEqual(sh["serve"]["side"], 1)
                self.assertEqual(sc.shot_end(sh)[0], end, x)

    def test_side_serve_of_the_other_end_does_not_count(self):
        sh = self.serve(-1.0, 5.0, x0=-2.0)
        with Switch("es"):
            sc.mark_serves([sh], [serve_ev(10.0, True, x0=-2.0)], side=(False, True))
            self.assertEqual(sh["serve"]["side"], -1)            # from x0 of the serve flight
            self.assertEqual(sc.shot_end(sh)[0], "out")

    def test_no_side_known(self):
        sh = self.serve(1.0, 5.0)
        with Switch("es"):
            sc.mark_serves([sh], [serve_ev(10.0, True, x0=0.1)])
            self.assertIsNone(sh["serve"]["side"])
            self.assertEqual(sc.shot_end(sh)[0], "in")            # depth and side lines only
            sh2 = self.serve(1.0, 7.0)
            sc.mark_serves([sh2], [serve_ev(10.0, True, x0=0.1)])
            self.assertEqual(sc.shot_end(sh2)[0], "out")

    def test_a_serve_in_play_keeps_the_box_call(self):
        sh, r, n = self.serve(-1.0, 8.0), shot(11.2, False), shot(12.5, True)
        with Switch("es"):
            sc.mark_serves([sh, r, n], [serve_ev(10.0, True)], side=(True, True))
            self.assertTrue(sh["serve"]["play"])
            self.assertEqual(sc.shot_end(sh)[0], "out")            # A173: the play does not change the call
        sh, r = self.serve(-1.0, 8.0), shot(11.2, False)          # a return only: not in play
        with Switch("es"):
            sc.mark_serves([sh, r], [serve_ev(10.0, True)], side=(True, True))
            self.assertFalse(sh["serve"]["play"])
            self.assertEqual(sc.shot_end(sh)[0], "out")

    def test_a_late_shot_does_not_put_the_serve_in_play(self):
        # E300, iPhone 3566: a long far serve, a weak return, then a late shot of the server (ball handling)
        sh, r, late = self.serve(2.68, -7.98, x0=-1.0, near=False), shot(11.0, True), shot(14.6, False)
        with Switch("es"):
            sc.mark_serves([sh, r, late], [serve_ev(10.0, False, x0=-1.0)])
            self.assertTrue(sh["serve"]["play"])                 # all shots: in play
            sc.serve_play_cut([sh, r, late], 1)                    # the last shot before the time cut is r
            self.assertFalse(sh["serve"]["play"])
            self.assertEqual(sc.shot_end(sh)[0], "out")
            sc.serve_play_cut([sh, r, late], None)
            self.assertFalse(sh["serve"]["play"])

    def test_without_s_the_old_way(self):
        sh, r, n = self.serve(-1.0, 8.0), shot(11.2, False), shot(12.5, True)
        with Switch("e"):
            sc.mark_serves([sh, r, n], [serve_ev(10.0, True, x0=0.1)], side=(True, True))
            self.assertEqual(sh["serve"], {"x0": 0.1, "ev": True, "kind": "serve"})
            self.assertEqual(sc.shot_end(sh)[0], "out")

    def test_serve_start_and_build_pass_the_side(self):
        sh = self.serve(1.0, 5.0)
        with Switch("es"):
            sc.serve_start([sh], [], [serve_ev(10.0, True, x0=0.1)], mode="0", side=(True, False))
            self.assertEqual(sh["serve"]["side"], -1)
            self.assertEqual(sc.build([], None, [], serves=[], side=(True, False)), [])


class HalfMargin(unittest.TestCase):
    """A99: "h" = a margin for each half; past it a serve is out also in play, and the point ends at that serve. These
    tests turn the in-play exemption off (SB_PLAY_ALL False: the rule as the manager ordered it); the default keeps it
    (E301), see PlayAllDefault."""

    def setUp(self):
        self.old_play = sc.SB_PLAY_ALL
        sc.SB_PLAY_ALL = False

    def tearDown(self):
        sc.SB_PLAY_ALL = self.old_play

    def far_serve(self, x, y_along, t=10.0):
        """A far server: the bounce is in the near half (raw court y = -y_along)."""
        return shot(t, False, [bounce(t + 0.6, x, -y_along)], x0=-1.0)

    def near_serve(self, x, y_along, t=10.0):
        return shot(t, True, [bounce(t + 0.6, x, y_along)], x0=1.0)

    def mark(self, shots, near=False):
        sc.mark_serves(shots, [serve_ev(shots[0]["t"], near, x0=shots[0]["fl"][0]["p0"][0])])

    def test_the_near_half_margin(self):
        for y, end in ((7.98, "out"), (7.86, "out"), (6.50, "in"), (6.40 + sc.SB_NEAR_Y + 0.01, "out")):
            sh = self.far_serve(2.68, y)                           # iPhone 3566 and 3572: 1.58 and 1.46 m long
            with Switch("esh"):
                self.mark([sh])
                self.assertEqual(sc.shot_end(sh)[0], end, y)

    def test_the_far_half_margin(self):
        old = sc.SB_FAR_Y
        try:
            sc.SB_FAR_Y = 0.6
            for y, end in ((6.97, "in"), (6.81, "in"), (7.05, "out")):   # E300: 0.41 to 0.57 m long in the far half
                sh = self.near_serve(-1.0, y)
                with Switch("esh"):
                    self.mark([sh], near=True)
                    self.assertEqual(sc.shot_end(sh)[0], end, y)
        finally:
            sc.SB_FAR_Y = old

    def test_past_the_margin_out_also_in_play(self):
        sh, r, n = self.far_serve(3.81, 7.86), shot(11.0, True), shot(12.5, False)
        with Switch("esh"):
            self.mark([sh, r, n])
            self.assertTrue(sh["serve"]["play"])
            self.assertEqual(sc.shot_end(sh)[0], "out")
        with Switch("es"):
            self.assertEqual(sc.shot_end(sh)[0], "out")            # A173: no in-play exemption of the call (the user's guard)

    def test_the_far_play_switch(self):
        sh, r, n = self.near_serve(-1.0, 8.0), shot(11.0, False), shot(12.5, True)
        old = sc.SB_FAR_PLAY
        try:
            with Switch("esh"):
                self.mark([sh, r, n], near=True)
                sc.SB_FAR_PLAY = True                              # A173: the switch does not change the call
                self.assertEqual(sc.shot_end(sh)[0], "out")
                sc.SB_FAR_PLAY = False
                self.assertEqual(sc.shot_end(sh)[0], "out")
        finally:
            sc.SB_FAR_PLAY = old

    def test_the_play_all_switch(self):
        sh, r, n = self.far_serve(3.81, 7.86), shot(11.0, True), shot(12.5, False)
        old = sc.SB_PLAY_ALL
        try:
            with Switch("esh"):
                self.mark([sh, r, n])
                sc.SB_PLAY_ALL = True                              # A173: a played-on serve keeps its box call
                self.assertEqual(sc.shot_end(sh)[0], "out")
                sc.SB_PLAY_ALL = False
                self.assertEqual(sc.shot_end(sh)[0], "out")
                keep, sc.PLAYED_ON, sc.SB_PLAY_ALL = sc.PLAYED_ON, False, True
                try:
                    self.assertEqual(sc.shot_end(sh)[0], "in")         # CHAIN_PLAYED_ON=0: the old exemption (E301)
                finally:
                    sc.PLAYED_ON = keep
        finally:
            sc.SB_PLAY_ALL = old

    def test_the_side_margin(self):
        for x, end in ((-0.03, "in"), (-0.06, "out")):            # far server at x < 0: the box is at x > 0
            sh = self.far_serve(x, 5.0)
            sh["fl"][0]["p0"][0] = -1.2
            with Switch("esh"):
                self.mark([sh])
                self.assertEqual(sh["serve"]["side"], -1)
                self.assertEqual(sc.shot_end(sh)[0], end, x)

    def test_the_side_needs_a_clear_start(self):
        # iPhone 1459.6 (CC07): x0 0.51 m, the side of the row agrees, the bounce 1.12 m in the wrong box; played
        sh = shot(10.0, False, [bounce(10.6, 1.12, -3.22)], x0=0.51)
        with Switch("esh"):
            sc.mark_serves([sh], [serve_ev(10.0, False, x0=0.51)], side=(False, True))
            self.assertEqual(sh["serve"]["side"], 1)
            self.assertIsNone(sc.serve_half_side(sh))
            self.assertEqual(sc.shot_end(sh)[0], "in")
        sh = shot(10.0, False, [bounce(10.6, 1.12, -3.22)], x0=1.3)
        with Switch("esh"):
            sc.mark_serves([sh], [serve_ev(10.0, False, x0=1.3)], side=(False, True))
            self.assertEqual(sc.shot_end(sh)[0], "out")
            sh = shot(10.0, False, [bounce(10.6, 1.12, -3.22)], x0=1.3)
            sc.mark_serves([sh], [serve_ev(10.0, False, x0=1.3)], side=(False, False))
            self.assertIsNone(sc.serve_half_side(sh))              # the row side and the flight do not agree

    def evidence(self, mode, shots, at=(0,)):
        """_evidence of a rally with these shots (build is replaced: the shots are given). at: the serve shots."""
        old = sc.build
        try:
            sc.build = lambda *a, **k: shots
            with Switch(mode):
                if mode != "0":
                    sc.mark_serves(shots, [serve_ev(shots[i]["t"], shots[i]["near"], x0=shots[i]["fl"][0]["p0"][0]) for i in at])
                return sc._evidence({"end": 14.0, "flights": [], "events": None}, [], 2.0, None, None, None)
        finally:
            sc.build = old

    def play_on(self):
        """iPhone point 75: a far second serve 1.46 m long (near half), the near return in, a far shot in."""
        return [self.far_serve(3.81, 7.86), shot(11.0, True, [bounce(11.7, 1.0, 5.0)]),
                shot(12.4, False, [bounce(13.1, -1.0, -5.0)], x0=-1.0)]

    def test_an_out_serve_played_on_gives_the_receiver_the_win(self):
        # A173 (the user's decision): the players played on, so the point goes on; the serve keeps its out call
        r = self.evidence("efsh", self.play_on())
        self.assertEqual(r["last"], 2)
        self.assertFalse(r["nearWins"])                            # the last shot (far, in) decides
        self.assertEqual(sc.shot_end(r["shots"][0])[0], "out")

    def test_a_first_serve_fault_before_the_second_serve_does_not_end_the_point(self):
        """S3 review of A99: a far first serve 1.46 m long, a far second serve in the box, a near return 2 m out: the
        point ends at the return (the near player loses), not at the first serve."""
        shots = [self.far_serve(1.0, 7.86, t=8.0), self.far_serve(2.0, 5.0, t=10.0),
                 shot(11.0, True, [bounce(11.7, 1.0, 13.9)])]
        for mode in ("0", "esh", "efsh"):
            r = self.evidence(mode, shots, at=(0, 1))
            self.assertEqual(r["last"], 2, mode)
            self.assertFalse(r["nearWins"], mode)

    def test_two_out_serves_end_at_the_second_serve(self):
        """A double fault: the point ends at the second serve, and the receiver wins."""
        shots = [self.far_serve(1.0, 7.86, t=8.0), self.far_serve(1.0, 7.86, t=10.0),
                 shot(11.0, True, [bounce(11.7, 1.0, 5.0)])]
        for mode in ("esh", "efsh"):
            r = self.evidence(mode, shots, at=(0, 1))
            self.assertEqual(r["last"], 1, mode)
            self.assertTrue(r["nearWins"], mode)

    def test_off_and_s_keep_the_last_shot(self):
        for mode in ("0", "efs"):
            r = self.evidence(mode, self.play_on())
            self.assertEqual(r["last"], 2, mode)
            self.assertFalse(r["nearWins"], mode)                  # the last shot (far, in) decides, as before

    def test_the_sigma_margin(self):
        old = sc.SB_FAR_K
        try:
            sc.SB_FAR_K = 3.0
            self.assertEqual(sc.serve_half_end(-1.16, 7.26, None, False, 0.19)[0], "out")   # point 82: 0.86 > 0.57
            self.assertEqual(sc.serve_half_end(-1.0, 6.81, None, False, 0.19)[0], "in")    # 0.41 < 0.57
            self.assertEqual(sc.serve_half_end(-1.0, 6.81, None, False, None)[0], "in")    # no sigma: SB_FAR_Y
            self.assertEqual(sc.serve_half_end(-1.0, 6.70, None, True, 0.01)[0], "out")   # the near half: fixed
        finally:
            sc.SB_FAR_K = old

    def test_the_point_ends_at_an_out_serve(self):
        sh, r, n = self.far_serve(3.81, 7.86), shot(11.0, True), shot(12.5, False)
        with Switch("esh"):
            self.mark([sh, r, n])
            self.assertEqual(sc.serve_out_last([sh, r, n], 2), 0)
            self.assertIsNone(sc.serve_out_last([sh, r, n], None))
            ok = self.far_serve(2.0, 5.0)
            self.mark([ok, r, n])
            self.assertEqual(sc.serve_out_last([ok, r, n], 2), 2)


class PlayAllDefault(HalfMargin):
    """E301: the default (SB_PLAY_ALL): a serve in play keeps the full court in both halves; one return before the time
    cut is not play (iPhone points 75 and 82)."""

    def setUp(self):
        self.old_play = sc.SB_PLAY_ALL
        sc.SB_PLAY_ALL = True

    def test_past_the_margin_out_also_in_play(self):
        pass

    def test_the_far_play_switch(self):
        pass

    def test_an_out_serve_played_on_gives_the_receiver_the_win(self):
        r = self.evidence("esh", self.play_on())                  # a return and one more shot: in play
        self.assertEqual(r["last"], 2)
        self.assertFalse(r["nearWins"])

    def test_one_return_is_not_play(self):
        shots = [self.far_serve(3.81, 7.86), shot(11.0, True, [bounce(11.7, 1.0, 5.0)])]
        r = self.evidence("esh", shots)
        self.assertEqual(r["last"], 0)
        self.assertTrue(r["nearWins"])                             # the far server loses (point 75)

    def test_the_point_ends_at_an_out_serve(self):
        pass


class Margins(unittest.TestCase):
    """A34: "m" = out only beyond the place error, the box side only with a clear start, the first bounce only."""

    def serve(self, x, y, x0=2.0, sigma=0.0, fl2=None):
        b = bounce(10.6, x, y)
        b["conf"] = sigma
        sh = shot(10.0, True, [b], x0=x0)
        if fl2 is not None:                      # a second flight of the shot that starts at fl2
            f = dict(sh["fl"][0], t0=fl2, t1=fl2 + 0.5)
            sh["fl"][0]["t1"] = fl2
            sh["fl"].append(f)
        sh["serve"] = {"x0": x0, "ev": True}
        return sh

    def test_out_only_beyond_the_place_error(self):
        sh = self.serve(-1.0, sc.SL + 0.2)                      # no sigma: LINE_M (0.3 m)
        with Switch("e"):
            self.assertEqual(sc.shot_end(sh)[0], "out")
        with Switch("em"):
            self.assertEqual(sc.shot_end(sh)[0], "in")
        sh = self.serve(-1.0, sc.SL + 0.2, sigma=0.1)            # the sigma of the bounce
        with Switch("em"):
            self.assertEqual(sc.shot_end(sh), ("out", sc.SL - (sc.SL + 0.2)))

    def test_the_box_side_needs_a_clear_start(self):
        sh = self.serve(1.0, 5.0, x0=0.8)                        # the wrong box, but the start is 0.8 m from the middle
        with Switch("e"):
            self.assertEqual(sc.shot_end(sh)[0], "out")
        with Switch("em"):
            self.assertEqual(sc.shot_end(sh)[0], "in")
        sh = self.serve(1.0, 5.0, x0=1.2)
        with Switch("em"):
            self.assertEqual(sc.shot_end(sh)[0], "out")

    def test_only_the_first_bounce_after_the_contact(self):
        sh = self.serve(-1.0, 9.0, fl2=10.4)                     # a flight starts before the bounce: a bounce not seen
        with Switch("e"):
            self.assertEqual(sc.shot_end(sh)[0], "out")
        with Switch("em"):
            self.assertEqual(sc.shot_end(sh)[0], "in")            # the full court
        sh = self.serve(-1.0, 9.0, fl2=10.62)                    # the flight starts at the bounce
        with Switch("em"):
            self.assertEqual(sc.shot_end(sh)[0], "out")

    def test_without_m_no_tolerance(self):
        with Switch("e"):
            self.assertEqual(sc.serve_tol(0.2), 0.0)
            self.assertEqual(sc.serve_end(0.0, 0.2), "out")      # the old test of chain.py: margin > 0
            self.assertEqual(sc.serve_side_x(), sc.SIDE_X)
        with Switch("0"):
            self.assertEqual(sc.serve_end(0.01, None), "in")
            self.assertEqual(sc.serve_end(0.0, None), "out")
        with Switch("em"):
            self.assertEqual(sc.serve_tol(None), sc.LINE_M)
            self.assertEqual(sc.serve_side_x(), sc.SB_SIDE_M)


if __name__ == "__main__":
    unittest.main()
