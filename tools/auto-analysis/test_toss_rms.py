"""Tests of A125 (SERVE_TOSS_RMS): a serve after a near toss with a fit rms of 5 to 8 px is a serve event (lab m1030
2320.2: the near toss 2320.41, the serve 2321.48 with rms 6.2 px).
Usage: python -m unittest test_toss_rms"""
import unittest
import numpy as np
import serve_ball as sb


def flight(t0, p0, v0, rms, n=40, dur=0.6):
    p0, v0 = np.array(p0, float), np.array(v0, float)
    return {"t0": t0, "t1": t0 + dur, "p0": list(p0), "p1": list(p0 + v0 * dur), "v0": list(v0), "rms": rms, "n": n}


TOSS = flight(2320.41, [0.4, -12.2, 1.9], [0.0, 0.3, 5.5], 1.9, n=61, dur=1.0)        # slow and up: a toss
SERVE = flight(2321.48, [0.2, -14.2, 2.6], [0.0, 26.0, -1.5], 6.2, n=62, dur=1.0)    # 94 km/h toward the far end


class Defaults(unittest.TestCase):
    def test_on(self):
        import importlib, os
        keep = os.environ.pop("SERVE_TOSS_RMS", None)
        try:
            importlib.reload(sb)
            self.assertTrue(sb.SERVE_TOSS_RMS)
        finally:
            if keep is not None:
                os.environ["SERVE_TOSS_RMS"] = keep
            importlib.reload(sb)


class TossServe(unittest.TestCase):
    def setUp(self):
        self.keep = sb.SERVE_TOSS_RMS

    def tearDown(self):
        sb.SERVE_TOSS_RMS = self.keep

    def test_the_inputs(self):
        self.assertTrue(sb.is_toss(TOSS))
        self.assertFalse(sb.is_serve(SERVE))                  # only the rms is over the limit
        self.assertTrue(sb.is_serve(dict(SERVE, rms=1.0)))

    def test_m1030_2320(self):
        sb.SERVE_TOSS_RMS = False
        self.assertEqual(sb.serve_events([TOSS, SERVE], 2300, 2330), [])
        sb.SERVE_TOSS_RMS = True
        ev = sb.serve_events([TOSS, SERVE], 2300, 2330)
        self.assertEqual([(round(e[0], 2), e[1], e[2]) for e in ev], [(2321.48, True, "toss+serve")])

    def test_no_toss_or_a_late_toss_or_a_large_rms(self):
        sb.SERVE_TOSS_RMS = True
        self.assertEqual(sb.serve_events([SERVE], 2300, 2330), [])
        late = dict(TOSS, t0=2319.8, t1=2320.0)               # the toss starts 1.68 s before the serve
        self.assertEqual(sb.serve_events([late, SERVE], 2300, 2330), [])
        self.assertEqual(sb.serve_events([TOSS, dict(SERVE, rms=8.0)], 2300, 2330), [])

    def test_a_far_toss_does_not_anchor_a_near_flight(self):
        sb.SERVE_TOSS_RMS = True
        far_toss = dict(TOSS, p0=[0.4, 12.2, 1.9])
        self.assertEqual([e[2] for e in sb.serve_events([far_toss, SERVE], 2300, 2330)], ["toss"])


if __name__ == "__main__":
    unittest.main()
