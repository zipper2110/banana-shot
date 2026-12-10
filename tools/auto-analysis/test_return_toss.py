"""E369: a return candidate that is the far server's toss (or ball bounce) seen with a wrong depth does not make the
serve flight a rally shot (serve_ball.RETURN_TOSS). The flights are the m1020 2636.2 s case (MS06).
Usage: python -m unittest test_return_toss"""
import json, os, unittest
import serve_ball as sb

# the toss of the far server, fitted 11 m behind the near baseline (start y -22.9 m, end y -16.1 m: no net crossing)
TOSS = {"t0": 2636.004767, "t1": 2636.171411, "n": 11, "rms": 1.64, "p0": [-0.06, -22.92, 3.75], "v0": [-0.65, 43.77, -0.65],
        "p1": [-0.16, -16.11, 3.52], "dRow": 32.9, "prior": 0}
SERVE = {"t0": 2636.238067, "t1": 2636.937956, "n": 42, "rms": 4.39, "p0": [-0.21, 11.68, 2.29], "v0": [2.66, -22.45, 0.02],
         "p1": [1.40, -1.94, 0.11], "dRow": 235.2, "prior": 1}
# a real ball from the near player to the far end: it starts behind the near baseline and crosses the net
REAL = dict(TOSS, p0=[1.0, -12.5, 1.2], v0=[-0.5, 25.0, 3.0], p1=[0.8, 9.5, 1.0])
# a junk fit far off the court (m1021 2062.6: x 99 m): it stays a return candidate (the chain shot is in a rally)
JUNK = dict(TOSS, p0=[99.1, -234.6, 22.9], v0=[-5.0, 30.0, 0.0], p1=[109.9, -220.2, 24.1])


def kinds(flights):
    return [(round(e[0], 2), e[2]) for e in sb.serve_events(flights, 2630.0, 2640.0)]


class ReturnToss(unittest.TestCase):
    def setUp(self):
        self.old = sb.RETURN_TOSS

    def tearDown(self):
        sb.RETURN_TOSS = self.old

    def test_the_toss_is_a_return_candidate_of_before(self):
        sb.RETURN_TOSS = False
        self.assertTrue(sb.is_return(SERVE, [TOSS]))
        self.assertEqual(kinds([TOSS, SERVE]), [])

    def test_on_the_toss_with_a_wrong_depth_is_not_a_return(self):
        sb.RETURN_TOSS = True
        self.assertFalse(sb.is_return(SERVE, [TOSS]))
        self.assertEqual(kinds([TOSS, SERVE]), [(2636.24, "serve")])

    def test_a_ball_that_crosses_the_net_is_still_a_return(self):
        sb.RETURN_TOSS = True
        self.assertTrue(sb.is_return(SERVE, [REAL]))

    def test_a_far_start_that_crosses_the_net_is_still_a_return(self):
        sb.RETURN_TOSS = True
        self.assertTrue(sb.is_return(SERVE, [dict(TOSS, p1=[0.0, 2.0, 1.5])]))

    def test_a_start_off_the_center_is_still_a_return(self):
        sb.RETURN_TOSS = True
        self.assertTrue(sb.is_return(SERVE, [dict(TOSS, p0=[4.0, -22.9, 3.75])]))

    def test_the_guard_junk_fit_is_still_a_return(self):
        sb.RETURN_TOSS = True
        self.assertTrue(sb.is_return(dict(SERVE, p0=[-2.0, 7.2, 2.7]), [JUNK]))


class ServeMarkAfterTheToss(unittest.TestCase):
    """E376 (manager, way d): the far toss seen with a wrong depth (the RETURN_TOSS test) is no shot of the other end
    for shot_chain.mark_serves, so the far serve after it gets its serve mark (lab MS06: the app row m1020 2635.0 had
    the shots far 2634.94, near 2635.84 = the toss, far 2636.20 = the serve, and the serve had no serve mark)."""

    def setUp(self):
        self.old = sb.RETURN_TOSS
        sb.RETURN_TOSS = True

    def tearDown(self):
        sb.RETURN_TOSS = self.old

    def marks(self, first):
        import shot_chain as sc
        a = {"t": first["t0"], "near": first["p0"][1] < 0, "fl": [first]}
        b = {"t": SERVE["t0"], "near": False, "fl": [SERVE]}
        sc.mark_serves([a, b], [(SERVE["t0"], False, "serve", SERVE)], "e")
        return b.get("serve")

    def test_the_serve_after_the_toss_with_a_wrong_depth(self):
        self.assertEqual(self.marks(TOSS), {"x0": SERVE["p0"][0], "ev": True, "kind": "serve"})

    def test_no_serve_after_a_real_shot_of_the_other_end(self):
        self.assertIsNone(self.marks(REAL))

    def test_the_toss_counts_as_a_shot_with_the_guard_off(self):
        sb.RETURN_TOSS = False
        self.assertIsNone(self.marks(TOSS))

class MissedServeCases(unittest.TestCase):
    """MS06 to MS08 on the flights of the code key (the bench cache): a serve event within 0.3 s of the label.
    Skipped with no bench cache."""

    def test_ms06_ms07_ms08(self):
        import score_events as se
        here = os.path.dirname(os.path.abspath(__file__))
        for cid in ("MS06", "MS07", "MS08"):
            c = json.load(open(os.path.join(here, "cases", "missed-serve", cid + ".json")))
            data = se.key_data(c["video"])
            if data is None:
                self.skipTest("no bench cache of the code key")
            t = c["expect"]["seen"][0]["t"]
            ev = sb.serve_events(sorted(data["full"]["flights"], key=lambda f: f["t0"]), t - 2.5, t + 1.5)
            self.assertTrue(any(abs(e[0] - t) <= 0.3 for e in ev), (cid, [round(e[0] - t, 2) for e in ev]))


if __name__ == "__main__":
    unittest.main()
