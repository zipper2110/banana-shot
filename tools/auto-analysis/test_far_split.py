"""Tests of A178 (SERVE_FAR_SPLIT): a far serve seen as two flights. The event of the first, partial flight (it moves
down the image less than TOSS_BALL_DOWN_PX and stops before the net) moves to the serve flight after it (lab m001
51:36.4 page time, MF04: the partial flight 3096.13 s, the serve flight 3096.45 s; the label 3096.43 s).
Usage: python -m unittest test_far_split"""
import unittest
import numpy as np
import serve_ball as sb


def flight(t0, p0, v0, dur, d_row, p1y=None):
    p0, v0 = np.array(p0, float), np.array(v0, float)
    p1 = p0 + v0 * dur
    if p1y is not None:
        p1[1] = p1y
    return {"t0": t0, "t1": t0 + dur, "p0": list(p0), "p1": list(p1), "v0": list(v0), "rms": 1.0, "n": 20, "dRow": d_row}


PART = flight(3096.128, [1.4, 11.7, 2.4], [-0.5, -19.5, 0.5], 0.25, 21.0)              # stops at y 6.8 m
SERVE = flight(3096.445, [1.2, 11.7, 1.9], [-0.4, -20.5, 0.7], 0.62, 138.0, p1y=0.7)   # into the net
# m1021 75:57.7 page time: the first flight is the serve (it crosses the net); the flight after it is not deeper
WHOLE = flight(4557.77, [0.0, 11.7, 2.6], [0.0, -27.0, 3.4], 0.62, 24.0, p1y=-5.0)
AFTER = flight(4558.29, [0.0, 11.4, 2.8], [0.0, -24.0, -5.5], 0.40, 322.0, p1y=-3.7)


def times(ev):
    return [(round(e[0], 3), e[1], e[2]) for e in ev]


class FarSplit(unittest.TestCase):
    def setUp(self):
        self.keep = sb.SERVE_FAR_SPLIT

    def tearDown(self):
        sb.SERVE_FAR_SPLIT = self.keep

    def test_on_by_default(self):
        self.assertTrue(self.keep)

    def test_the_inputs(self):
        for f in (PART, SERVE, WHOLE, AFTER):
            self.assertTrue(sb.is_serve(f))

    def test_m001_5136(self):
        sb.SERVE_FAR_SPLIT = False
        self.assertEqual(times(sb.serve_events([PART, SERVE], 3090, 3100)), [(3096.128, False, "serve")])
        sb.SERVE_FAR_SPLIT = True
        ev = sb.serve_events([PART, SERVE], 3090, 3100)
        self.assertEqual(times(ev), [(3096.445, False, "serve")])
        self.assertIs(ev[0][3], SERVE)

    def test_not_when_the_first_flight_crosses_the_net(self):
        sb.SERVE_FAR_SPLIT = True
        self.assertEqual(times(sb.serve_events([WHOLE, AFTER], 4550, 4560)), [(4557.77, False, "serve")])

    def test_only_a_down_flight_soon_after(self):
        sb.SERVE_FAR_SPLIT = True
        late = dict(SERVE, t0=3096.8, t1=3097.4)                  # 0.67 s after the partial flight
        self.assertEqual(times(sb.serve_events([PART, late], 3090, 3100)), [(3096.128, False, "serve")])
        flat = dict(SERVE, dRow=90.0)
        self.assertEqual(times(sb.serve_events([PART, flat], 3090, 3100)), [(3096.128, False, "serve")])
        down = dict(PART, dRow=120.0)                              # the first flight already goes down the image
        self.assertEqual(times(sb.serve_events([down, SERVE], 3090, 3100)), [(3096.128, False, "serve")])

    def test_not_at_the_near_end(self):
        sb.SERVE_FAR_SPLIT = True
        mirror = lambda f: dict(f, p0=[f["p0"][0], -f["p0"][1], f["p0"][2]], p1=[f["p1"][0], -f["p1"][1], f["p1"][2]],
                                v0=[f["v0"][0], -f["v0"][1], f["v0"][2]])
        self.assertEqual(times(sb.serve_events([mirror(PART), mirror(SERVE)], 3090, 3100)), [(3096.128, True, "serve")])


if __name__ == "__main__":
    unittest.main()
