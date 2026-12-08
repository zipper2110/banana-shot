"""Tests of the near serve rule of ball_3d (A89, M2-I16): a near serve seen from a low camera behind the near end.
Usage: python -m unittest test_near_serve"""
import importlib, os, unittest
from unittest import mock
import numpy as np
import ball_3d as b3

G = 9.81


def low_camera(C=(0.0, -20.2, 3.3), f=1500.0):
    """P (3 x 4) of a camera at C that looks at the court center (as the iPhone camera of IMG_0004)."""
    C = np.asarray(C, float)
    z = -C / np.linalg.norm(C)
    x = np.array([1.0, 0.0, 0.0])
    y = np.cross(z, x)
    R = np.stack([x, y, z])
    K = np.array([[f, 0, 960.0], [0, f, 540.0], [0, 0, 1.0]])
    return K @ np.concatenate([R, (-R @ C)[:, None]], 1)


def samples(P, p0, v0, frames, f_start):
    """Rows frame, x, y, peak, track of a gravity flight that starts at frame f_start."""
    ts = (np.asarray(frames, float) - f_start) / 60.0
    X = np.asarray(p0, float) + np.outer(ts, v0) - np.outer(0.5 * G * ts ** 2, [0, 0, 1])
    px = b3.project(P, X)
    return np.column_stack([frames, px, np.ones(len(ts)), np.zeros(len(ts))])


TOSS_P, TOSS_V = (0.05, -11.8, 1.9), (0.0, 0.2, 5.6)          # the toss passes (0.05, -11.6, 2.6) at frame 60
SERVE_P, SERVE_V = (0.05, -11.6, 2.6), (-0.3, 30.0, -3.0)      # 108 km/h; lands at about 0.49 s, y 3.1


def case(P, part1_free, part2_free=None, part2_back=False, first=60):
    """segs and free fits: toss (frames 0 to 56), kink 58, serve part 1 (first to 68; the contact is at frame 60),
    kink 71, part 2 (74 to 88), end."""
    toss = samples(P, TOSS_P, TOSS_V, np.arange(0, 57), 0)
    p1 = samples(P, SERVE_P, SERVE_V, np.arange(first, 69), 60)
    p2 = samples(P, SERVE_P, SERVE_V, np.arange(74, 89), 60)
    tp0, tv0, trms = b3.fit_flight(P, toss[:, 0] / 60.0, toss[:, 1:3])
    segs = [(-1e9, 58.0, toss), (58.0, 71.0, p1), (71.0, 1e9, p2)]
    out = [{"f0": 0.0, "f1": 56.0, "n": len(toss), "p0": tp0, "v0": tv0, "p1": b3.simulate(tp0, tv0, [56 / 60.0])[0], "rms": trms,
            "cut0": -1e9, "cut1": 58.0, "anchored": 0},
           dict(part1_free, f0=float(first), f1=68.0, n=len(p1), cut0=58.0, cut1=71.0, anchored=0),
           dict(part2_free or {"p0": np.array([-0.05, -51.2, 6.1]), "v0": np.array([0.5, -81.6 if part2_back else 81.6, -4.0]),
                               "p1": np.zeros(3), "rms": 1.0}, f0=74.0, f1=88.0, n=len(p2), cut0=71.0, cut1=1e9, anchored=0)]
    return segs, out


WRONG = {"p0": np.array([0.06, -14.6, 2.86]), "v0": np.array([0.7, 28.5, -1.8]), "p1": np.zeros(3), "rms": 1.6}   # point 25


class Toss(unittest.TestCase):
    def test_a_toss(self):
        P = low_camera()
        segs, out = case(P, WRONG)
        self.assertTrue(b3.is_toss(out[0]))
        self.assertFalse(b3.is_toss(out[1]))                       # a fast flight
        far = dict(out[0], p1=np.array([0.0, 11.6, 2.7]))
        self.assertFalse(b3.is_toss(far))                          # a toss at the far end: E10d is for that end

    def test_the_contacts_are_the_toss_points_or_the_view_ray(self):
        P = low_camera()
        segs, out = case(P, WRONG)
        c = dict(b3.near_anchors(P, segs[1][2], out[0]))
        self.assertEqual(sorted(c), [-4 / 60.0, -3 / 60.0, -2 / 60.0, -1 / 60.0, 0.0])   # each frame from the end of the toss
        np.testing.assert_allclose(c[0.0][1:], SERVE_P, atol=0.15)   # the toss point at frame 60 (the toss fit has a weak depth too)
        off = dict(out[0], p0=np.array([0.05, -15.0, 1.9]))      # a toss fit with a wrong depth: the view ray
        (tc, X2), = b3.near_anchors(P, segs[1][2], off)
        self.assertEqual((tc, X2[2]), (0.0, -b3.SERVE_Y))
        self.assertTrue(1.8 <= X2[3] <= 3.3)
        late = dict(off, f1=50.0)                                  # 10 frames after the toss: no view ray anchor
        self.assertEqual(b3.near_anchors(P, segs[1][2], late), [])
        front = low_camera(C=(0.0, -5.0, 3.3))                    # a camera in front of the contact plane: no ray anchor
        self.assertEqual(b3.near_anchors(front, segs[1][2], off), [])


class Rule(unittest.TestCase):
    def test_the_split_serve_is_anchored_and_joined(self):
        P = low_camera()
        segs, out = case(P, WRONG)
        b3.near_serves(P, segs, out)
        self.assertEqual(len(out), 2)
        self.assertEqual(len(segs), 2)
        s = out[1]
        self.assertEqual((s["prior"], s["joined"], s["inner"], s["f0"], s["f1"], s["cut1"]), (2, 2, [71.0], 60.0, 88.0, 1e9))
        np.testing.assert_allclose(s["p0"], SERVE_P, atol=0.1)
        self.assertAlmostEqual(3.6 * np.linalg.norm(s["v0"]), 3.6 * np.linalg.norm(SERVE_V), delta=3.0)
        lx, ly, lt, nz = b3.landing(s["p0"], s["v0"])
        self.assertTrue(0 < ly < 6.4 and abs(lx) < 4.1)            # in the far service box
        self.assertLess(s["rms"], 1.0)

    def test_a_first_sample_after_the_contact(self):
        P = low_camera()
        segs, out = case(P, {"p0": np.array([0.1, -6.7, 2.2]), "v0": np.array([0.4, 27.0, -2.0]), "p1": np.zeros(3), "rms": 1.4},
                         first=66)                                 # lab m1020 1411.1 s: the first sample 0.1 s after the contact
        b3.near_serves(P, segs, out)
        s = out[1]
        self.assertEqual(s["prior"], 2)
        self.assertAlmostEqual(s["contact"][0], -6 / 60.0, delta=1.5 / 60)
        true66 = b3.simulate(np.array(SERVE_P), np.array(SERVE_V), [6 / 60.0])[0]
        np.testing.assert_allclose(s["p0"], true66, atol=0.15)    # the state at the first sample, not at the contact
        lx, ly, lt, nz = b3.landing(s["p0"], s["v0"])
        self.assertTrue(0 < ly < 6.4)

    def test_a_plausible_free_near_serve_does_not_change(self):
        P = low_camera()
        good = {"p0": np.array(SERVE_P), "v0": np.array(SERVE_V), "p1": np.zeros(3), "rms": 0.4}
        segs, out = case(P, good)
        b3.near_serves(P, segs, out)
        self.assertEqual(len(out), 3)
        self.assertNotIn("prior", out[1])

    def test_no_toss_no_change(self):
        P = low_camera()
        segs, out = case(P, WRONG)
        out[0]["v0"] = np.array([0.0, 15.0, 1.0])                  # not a toss: a fast flight before
        b3.near_serves(P, segs, out)
        self.assertEqual(len(out), 3)
        self.assertNotIn("prior", out[1])

    def test_a_far_toss_gap_gives_no_anchor(self):
        P = low_camera()
        segs, out = case(P, WRONG)
        out[1]["f0"] = 56.0 + b3.TOSS_GAP_F + 1                    # too long after the end of the toss
        b3.near_serves(P, segs, out)
        self.assertNotIn("prior", out[1])

    def test_no_join_with_a_flight_back(self):
        P = low_camera()
        segs, out = case(P, WRONG, part2_back=True)
        b3.near_serves(P, segs, out)
        self.assertEqual(len(out), 3)
        self.assertEqual((out[1]["prior"], out[1]["joined"]), (2, 1))   # part 1 is anchored, the flight back stays

    def test_no_join_after_the_landing(self):
        P = low_camera()
        segs, out = case(P, WRONG)
        late = samples(P, (0.0, 3.0, 0.0), (0.0, 12.0, 4.0), np.arange(74, 120), 74)   # a flight up from the ground
        segs[2] = (71.0, 1e9, late)
        out[2].update(f1=119.0, n=len(late), v0=np.array([0.0, 12.0, 4.0]))
        b3.near_serves(P, segs, out)
        self.assertEqual(len(out), 3)
        self.assertEqual(out[1]["joined"], 1)

    def test_event_kinks(self):
        kk = np.array([[58.0] + [0] * 9, [71.0] + [0] * 9, [100.0] + [0] * 9])
        self.assertIs(b3.event_kinks(kk, [{"f0": 0}]), kk)
        np.testing.assert_array_equal(b3.event_kinks(kk, [{"inner": [71.0]}])[:, 0], [58.0, 100.0])


class Switch(unittest.TestCase):
    def test_the_switch(self):
        try:
            with mock.patch.dict(os.environ, {"SERVE_PRIOR_NEAR": "0"}):
                self.assertFalse(importlib.reload(b3).SERVE_PRIOR_NEAR)
            os.environ.pop("SERVE_PRIOR_NEAR", None)
            self.assertTrue(importlib.reload(b3).SERVE_PRIOR_NEAR)
        finally:
            importlib.reload(b3)


if __name__ == "__main__":
    unittest.main()
