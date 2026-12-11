"""A175 (S3; the end of the last shot on the labeled fragments): a mishit that comes down on the side of the hitter
far outside a sideline never reached the net. The user's labels call it out (label_measure E170: a bounce on the half of
the hitter is out), and the chain called it "own" (the ball touched the net and dropped). OWN_WIDE: a bounce on the
side of the hitter OWN_WIDE m or more outside a sideline is "out" (margin SW - |x|). Labeled points: m1021 34:17.95
(x 5.64), m1030 70:30.63 (x 6.18), m1021 48:49.14 (x 6.49). CHAIN_OWN_WIDE=0 gives the old way.
Usage: python -m unittest test_own_wide"""
import importlib, os, unittest
import shot_chain as sc
from test_serve_box import bounce, shot


class OwnWide(unittest.TestCase):
    def setUp(self):
        self.keep = sc.OWN_WIDE
        sc.OWN_WIDE = 1.0

    def tearDown(self):
        sc.OWN_WIDE = self.keep

    def test_a_wide_bounce_on_the_side_of_the_hitter_is_out(self):
        sh = shot(10.0, True, [bounce(10.6, 5.64, -0.63)])           # m1021 34:17.95: near hitter, x 5.64, own half
        kind, m = sc.shot_end(sh)
        self.assertEqual(kind, "out")
        self.assertAlmostEqual(m, sc.SW - 5.64, places=6)

    def test_the_far_hitter_too(self):
        sh = shot(10.0, False, [bounce(10.6, -6.18, 3.67)], x0=-1.0)  # m1030 70:30.63: far hitter, raw y 3.67
        self.assertEqual(sc.shot_end(sh)[0], "out")

    def test_near_the_sideline_and_inside_stay_own(self):
        for x in (4.45, 5.0, 2.9, 0.3):                                # under 1.0 m outside, or inside (s008: the net)
            self.assertEqual(sc.shot_end(shot(10.0, True, [bounce(10.6, x, -3.0)]))[0], "own", x)

    def test_a_net_event_keeps_net(self):
        sh = shot(10.0, True, [bounce(10.6, 6.0, -1.0)])
        sh["net"] = {"t": 10.4, "kind": "net", "dirConf": 1.0}
        self.assertEqual(sc.shot_end(sh)[0], "net")

    def test_the_winner_does_not_change(self):
        sh = shot(10.0, True, [bounce(10.6, 6.0, -1.0)])
        self.assertTrue(sc.dead(sh))

    def test_off(self):
        sc.OWN_WIDE = 0.0
        self.assertEqual(sc.shot_end(shot(10.0, True, [bounce(10.6, 6.0, -1.0)]))[0], "own")

    def test_default(self):
        keep = os.environ.pop("CHAIN_OWN_WIDE", None)
        try:
            importlib.reload(sc)
            self.assertEqual(sc.OWN_WIDE, 1.0)
        finally:
            if keep is not None:
                os.environ["CHAIN_OWN_WIDE"] = keep
            importlib.reload(sc)


if __name__ == "__main__":
    unittest.main()
