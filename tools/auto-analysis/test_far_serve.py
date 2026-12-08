"""Tests of the A98 far toss rule (ball_3d.far_serves, SERVE_PRIOR_FAR_TOSS) and of the contact in serve_ball
(SERVE_FAR_CONTACT), with a synthetic low camera as in the iPhone video IMG_0004 (3.3 m high, 20.2 m behind the net).
Usage: python -m unittest test_far_serve"""
import importlib, os, unittest
import numpy as np
import ball_3d as b3
import serve_ball as sb


def low_camera():
    """P (3x4) of a camera at (0, -20.2, 3.3) that looks along +y, a little down, f 1857 px, 1920 x 1080."""
    C = np.array([0.0, -20.2, 3.3])
    f = np.array([0.0, 1.0, -0.06])
    f /= np.linalg.norm(f)
    r = np.array([1.0, 0.0, 0.0])
    u = np.cross(r, f)
    R = np.stack([r, -u, f])
    K = np.array([[1857.0, 0, 960], [0, 1857.0, 540], [0, 0, 1]])
    return K @ np.hstack([R, (-R @ C).reshape(3, 1)])


P = low_camera()
CONTACT = np.array([0.2, b3.SERVE_Y, 2.6])
V0 = np.array([0.0, -33.0, -3.0])                 # 119 km/h to the near end


def pixels(points):
    return b3.project(P, np.asarray(points, float))


def serve_seg(k_after, n=14, f0=853.0):
    """The image samples of the far serve (CONTACT, V0) from k_after frames after the contact: rows frame, x, y."""
    ts = (k_after + np.arange(n)) / 60.0
    xy = pixels(b3.simulate(CONTACT, V0, ts))
    return np.column_stack([f0 + np.arange(n), xy])


def toss_seg(f1=841.0, n=40):
    """A toss in the image: up from the hand (1.0 m) to the toss point (CONTACT + 0.1 m)."""
    zs = np.linspace(1.0, CONTACT[2] + 0.1, n)
    xy = pixels([[CONTACT[0], CONTACT[1], z] for z in zs])
    return np.column_stack([f1 - n + 1 + np.arange(n), xy])


def free(seg, a, b):
    """The fit dict of flights() for seg with the free fit."""
    ts = (seg[:, 0] - seg[0, 0]) / 60.0
    p0, v0, rms = b3.fit_flight(P, ts, seg[:, 1:3].astype(np.float64))
    return {"f0": float(seg[0, 0]), "f1": float(seg[-1, 0]), "n": len(seg), "p0": p0, "v0": v0, "rms": rms,
            "p1": b3.simulate(p0, v0, [ts[-1]])[0], "cut0": a, "cut1": b, "anchored": 0, "dRow": float(seg[-1, 2] - seg[0, 2])}


class FarToss(unittest.TestCase):
    def test_the_switch(self):
        old = os.environ.pop("SERVE_PRIOR_FAR_TOSS", None)
        try:
            for env, on in ((None, True), ("1", True), ("0", False)):
                if env is None:
                    os.environ.pop("SERVE_PRIOR_FAR_TOSS", None)
                else:
                    os.environ["SERVE_PRIOR_FAR_TOSS"] = env
                self.assertEqual(on, importlib.reload(b3).SERVE_PRIOR_FAR_TOSS, env)
        finally:
            if old is not None:
                os.environ["SERVE_PRIOR_FAR_TOSS"] = old
            else:
                os.environ.pop("SERVE_PRIOR_FAR_TOSS", None)
            importlib.reload(b3)

    def test_the_old_anchor_misses_on_this_camera(self):
        # The first serve sample 10 frames after the contact: its ray at y = SERVE_Y is under the contact zone.
        self.assertIsNone(b3._anchored_serve(P, serve_seg(10)))

    def test_the_toss_point_gives_the_contact(self):
        X = b3.far_toss_contact(P, toss_seg())
        self.assertIsNotNone(X)
        self.assertAlmostEqual(CONTACT[2] + 0.1, X[2], delta=0.05)
        low = toss_seg()[:5]                                         # a toss that ends at 1.2 m: not a contact
        self.assertIsNone(b3.far_toss_contact(P, low))

    def test_far_serves_anchors_the_serve_at_the_toss_point(self):
        toss, serve = toss_seg(), serve_seg(10)
        segs = [(-1e9, 847.0, toss), (847.0, 1e9, serve)]
        out = [free(toss, -1e9, 847.0), free(serve, 847.0, 1e9)]
        self.assertFalse(b3.plausible_far_serve(out[1]))              # the free fit has the wrong depth
        b3.far_serves(P, segs, out)
        fl = out[1]
        self.assertEqual(3, fl["prior"])
        tc, x, y, z = fl["contact"]
        self.assertLess(tc, 0)
        self.assertAlmostEqual(CONTACT[2], z, delta=b3.CONTACT_DZ)
        self.assertAlmostEqual(b3.SERVE_Y, y, delta=1.5)
        self.assertLess(fl["v0"][1], 0)
        self.assertTrue(45 < 3.6 * float(np.linalg.norm(fl["v0"])) < 240)

    def test_no_anchor_without_a_toss_or_after_a_long_gap(self):
        toss, serve = toss_seg(), serve_seg(10)
        flat = toss.copy()
        flat[:, 2] = flat[-1, 2]                                     # no move up the image: not a toss
        for prev, f0 in ((flat, 853.0), (toss, 841.0 + b3.FAR_TOSS_GAP_F + 2)):
            s = serve.copy()
            s[:, 0] += f0 - s[0, 0]
            segs = [(-1e9, 847.0, prev), (847.0, 1e9, s)]
            out = [free(prev, -1e9, 847.0), free(s, 847.0, 1e9)]
            b3.far_serves(P, segs, out)
            self.assertEqual(0, out[1].get("prior", 0))

    def test_no_anchor_after_a_near_toss(self):
        # The copy run: the near toss 2060.86 s (y -11.4 m, 2.6 m high, 12 km/h) and a near flight after it.
        toss, serve = toss_seg(), serve_seg(10)
        segs = [(-1e9, 847.0, toss), (847.0, 1e9, serve)]
        out = [free(toss, -1e9, 847.0), free(serve, 847.0, 1e9)]
        out[0].update(n=24, rms=1.15, p0=np.array([-1.3, -11.4, 2.6]), v0=np.array([-0.3, 0.6, 3.3]))
        self.assertTrue(b3.near_toss(out[0]))
        b3.far_serves(P, segs, out)
        self.assertEqual(0, out[1].get("prior", 0))


class Contact(unittest.TestCase):
    def flight(self, contact=True):
        f = {"t0": 3402.24, "n": 13, "rms": 2.2, "p0": [0.0, 7.9, 1.6], "v0": [-0.9, -31.7, -5.7], "dRow": 134.0,
             "prior": 3 if contact else 0}
        if contact:
            f["contact"] = [3402.07, 0.2, 11.7, 2.5]
        return f

    def test_a_far_serve_with_a_toss_anchor_is_a_serve_at_its_contact(self):
        f = self.flight()
        self.assertTrue(sb.is_serve(f))
        self.assertFalse(sb.is_serve(self.flight(contact=False)))    # p0 is 7.9 m from the net
        ev = sb.serve_events([f], 3390.0, 3410.0)
        self.assertEqual([(3402.07, False, "serve")], [(e[0], e[1], e[2]) for e in ev])

    def test_the_switch_gives_the_tests_of_before(self):
        old = os.environ.get("SERVE_FAR_CONTACT")
        try:
            os.environ["SERVE_FAR_CONTACT"] = "0"
            self.assertFalse(importlib.reload(sb).is_serve(self.flight()))
        finally:
            if old is None:
                os.environ.pop("SERVE_FAR_CONTACT", None)
            else:
                os.environ["SERVE_FAR_CONTACT"] = old
            importlib.reload(sb)


if __name__ == "__main__":
    unittest.main()
