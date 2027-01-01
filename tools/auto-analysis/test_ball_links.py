"""S3 ball_links.py (lab plug): HIT_SPLIT, the joint fit of the two flights at a hit."""
import copy
import unittest

import numpy as np

import ball_3d
import ball_links as bl


def cam():
    """A camera behind the near baseline: 20 m behind the net, 3.4 m high, looking at the court centre."""
    C = np.array([0.0, -20.0, 3.4])
    fwd = -C / np.linalg.norm(C)
    x = np.array([1.0, 0, 0])
    y = np.cross(fwd, x)
    R = np.stack([x, y, fwd])
    K = np.array([[1690.0, 0, 960], [0, 1690, 540], [0, 0, 1]])
    return K @ np.concatenate([R, (-R @ C)[:, None]], 1)


def rally(P, noise=0.3, seed=1):
    """Path rows (frame, x, y) of a hit from the near end to the far player, who hits it back at frame 50."""
    rng = np.random.default_rng(seed)
    pA, vA = np.array([1.0, -11.0, 1.0]), np.array([-1.0, 24.0, 4.0])
    fa = np.arange(0, 50)
    XA = ball_3d.simulate(pA, vA, fa / 60.0)
    pc = ball_3d.simulate(pA, vA, [50 / 60.0])[0]
    vB = np.array([0.5, -20.0, 3.0])
    fb = np.arange(50, 100)
    XB = ball_3d.simulate(pc, vB, (fb - 50) / 60.0)
    X = np.concatenate([XA, XB])
    xy = ball_3d.project(P, X) + rng.normal(0, noise, (len(X), 2))
    return np.c_[np.r_[fa, fb], xy].astype(np.float64), pc


def separate(P, path, cut):
    """As ball_3d.flights: two segments that leave out the frames within 1 of the cut, each fitted alone."""
    out = []
    for a, b in ((-1e9, cut), (cut, 1e9)):
        seg = path[(path[:, 0] > a + 1) & (path[:, 0] < b - 1)]
        ts = (seg[:, 0] - seg[0, 0]) / 60.0
        p0, v0, rms = ball_3d.fit_flight(P, ts, seg[:, 1:3])
        out.append({"f0": float(seg[0, 0]), "f1": float(seg[-1, 0]), "n": len(seg), "p0": p0, "v0": v0, "rms": rms,
                    "p1": ball_3d.simulate(p0, v0, [ts[-1]])[0], "cut0": a, "cut1": b, "anchored": 0})
    return out


class HitSplit(unittest.TestCase):
    def test_joint_fit_finds_the_contact(self):
        P = cam()
        path, pc = rally(P)
        r = bl.joint_fit(P, path, 50 / 60.0, (np.array([1.0, -11, 1]), np.array([-1.0, 24, 4])))
        self.assertLess(np.linalg.norm(r[2] - pc), 0.3)
        self.assertLess(r[4], 1.0)

    def test_the_wrapper_joins_a_hit_and_keeps_a_bounce(self):
        P = cam()
        path, pc = rally(P)
        fake = lambda path, kk, P, Hm=None, min_pts=8, free=None: (lambda o: (free.extend(copy.deepcopy(o)) if free is not None else None, o)[1])(separate(P, path, 50))
        free = []
        out = bl.hit_split(fake)(path, None, P, None, 8, free)
        self.assertTrue(out[0].get("hitSplit") and out[1].get("hitSplit") and free[0].get("hitSplit"))
        self.assertAlmostEqual(out[0]["hitT"], 50, delta=2.5)          # frames
        # the end of A and the start of B meet the contact point now
        end_a = ball_3d.simulate(out[0]["p0"], out[0]["v0"], [(out[0]["hitT"] - out[0]["f0"]) / 60])[0]
        self.assertLess(np.linalg.norm(end_a - pc), 0.3)
        # a bounce: the same direction along the court after the kink; the wrapper does not change it
        bounce = separate(P, path, 50)
        bounce[1]["v0"] = np.abs(bounce[1]["v0"]) * [1, 1, 1]
        bounce[0]["v0"] = np.abs(bounce[0]["v0"])
        out = bl.hit_split(lambda *a, **k: copy.deepcopy(bounce))(path, None, P)
        self.assertFalse(any(o.get("hitSplit") for o in out))

    def test_install_with_the_switch_off_changes_nothing(self):
        before = ball_3d.flights
        old = bl.HIT_SPLIT
        try:
            bl.HIT_SPLIT = False
            bl.install()
            self.assertIs(ball_3d.flights, before)
        finally:
            bl.HIT_SPLIT = old



def piece(f0, n, x0, y0, vx, vy):
    """A track (frame, x, y, peak) of n finds from frame f0."""
    f = np.arange(f0, f0 + n, dtype=np.float32)
    return np.c_[f, x0 + vx * (f - f0), y0 + vy * (f - f0), np.ones(n)].astype(np.float32)


class LastLink(unittest.TestCase):
    def setUp(self):
        import ball_tracks
        self.moving = bl.last_link(ball_tracks._moving)

    def test_the_slow_end_of_the_last_flight_joins_it(self):
        fast = piece(0, 40, 900, 700, 0, -8)                     # the last shot: fast, then slow pieces after it
        slow1, slow2 = piece(43, 4, 900, 380, 1.5, -1.5), piece(50, 5, 913, 367, 1.5, -1.0)
        out = self.moving([fast, slow1, slow2])
        self.assertEqual(len(out), 1)
        self.assertEqual(len(out[0]), 49)

    def test_the_middle_of_a_rally_does_not_change(self):
        fast = piece(0, 40, 900, 700, 0, -8)
        slow = piece(43, 4, 900, 380, 1.5, -1.5)
        nxt = piece(70, 30, 920, 360, 0, 9)                      # the next hit 0.5 s later
        out = self.moving([fast, slow, nxt])
        self.assertEqual(sorted(len(t) for t in out), [30, 40])

    def test_a_still_ball_stops_the_chain(self):
        fast = piece(0, 40, 900, 700, 0, -8)
        still = piece(43, 6, 900, 380, 0.05, 0.05)
        self.assertEqual(len(self.moving([fast, still])[0]), 40)

if __name__ == "__main__":
    unittest.main()
