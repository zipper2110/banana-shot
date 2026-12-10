"""Tests of the audio serve fit (E368, ball_3d.phys_serves): the batched fit, the contact time from the audio, no
change with no hit, the toss-fall skip. A synthetic camera 20 m behind the near baseline and a far serve.
Usage: python -m unittest test_serve_phys"""
import unittest
from unittest import mock
import numpy as np
import ball_3d as b3


def camera():
    C = np.array([0.0, -20.0, 3.5])
    z = np.array([0.0, 25.0, -3.5]); z /= np.linalg.norm(z)
    x = np.cross(z, [0.0, 0.0, 1.0]); x /= np.linalg.norm(x)
    y = np.cross(z, x)
    R = np.stack([x, y, z])
    K = np.array([[1500.0, 0, 960], [0, 1500.0, 540], [0, 0, 1]])
    return K @ np.concatenate([R, (-R @ C)[:, None]], 1), C


P, CAM = camera()
CONTACT, V = np.array([0.4, 11.9, 2.7]), np.array([-1.0, -33.0, -3.0])      # a far serve of about 120 km/h
F0, F1, W0 = 12, 40, 100.0                         # the samples: frames 12..40 after the contact (frame 0 = W0 s)
X = b3.sim_batch(np.concatenate([CONTACT, V])[None], F1)[0]
SEG = np.array([[f, *b3.project(P, X[f:f + 1])[0]] for f in range(F0, F1 + 1)])
LAG = float(np.linalg.norm(CAM - np.array([0.0, 11.9, 2.7]))) / b3.PHYS_SOUND
HIT = W0 + LAG                                       # the sound of the contact at the camera


def bad_fit():
    """A wrong free fit of the serve segment (the wrong depth and speed: not a plausible far serve)."""
    return {"f0": float(F0), "f1": float(F1), "n": len(SEG), "p0": np.array([0.3, 4.0, 2.6]), "v0": np.array([-0.5, -12.0, 0.0]),
            "rms": 3.0, "dRow": float(SEG[-1, 2] - SEG[0, 2]), "prior": 0}


class Batch(unittest.TestCase):
    def test_sim_batch_is_simulate(self):
        q = np.concatenate([CONTACT, V])
        self.assertLess(np.abs(b3.sim_batch(q[None], 30)[0] - b3.simulate(CONTACT, V, np.arange(31) / 60)).max(), 1e-9)

    def test_fit_batch_is_fit_flight(self):
        xy = SEG[:, 1:3]
        fr = np.array([SEG[:, 0].astype(int), SEG[:, 0].astype(int) - 4])
        anc = np.array([CONTACT, CONTACT + [0, 0.5, -0.4]])
        q, rms = b3.fit_batch(P, fr, xy, anc, b3.free_init(P, xy, fr))
        for i in range(2):
            p0, v0, r = b3.fit_flight(P, fr[i] / 60.0, xy, [(0.0, *anc[i])])
            self.assertLess(abs(rms[i] - r), 0.1)
        self.assertLess(rms[0], 0.1)
        self.assertLess(np.abs(q[0, 3:] - V).max(), 0.3)


class Audio(unittest.TestCase):
    def setUp(self):
        b3.PHYS_CTX.update(mid="test", w0=W0)

    def tearDown(self):
        b3.PHYS_CTX.clear()

    def run_serves(self, hits, out=None):
        out = out or [bad_fit()]
        with mock.patch.object(b3, "phys_hits", return_value=np.array(hits)):
            b3.phys_serves(P, [(0, 1e9, SEG)], out)
        return out

    def test_the_contact_frames_from_the_audio(self):
        with mock.patch.object(b3, "phys_hits", return_value=np.array([HIT, HIT + 0.9])):
            self.assertEqual(b3.phys_contacts(P, SEG), [F0])
        with mock.patch.object(b3, "phys_hits", return_value=np.array([])):
            self.assertEqual(b3.phys_contacts(P, SEG), [])

    def test_a_hit_gives_the_serve_flight(self):
        fl = self.run_serves([HIT])[0]
        self.assertEqual((fl["prior"], fl["phys"]), (3, 1))
        self.assertAlmostEqual(fl["contact"][0], -F0 / 60.0, places=3)
        self.assertLess(abs(fl["contact"][2] - 11.9), 0.6)
        v_true = (X[F0 + 1] - X[F0 - 1]) * 30.0             # the velocity at the first sample
        self.assertLess(np.abs(np.asarray(fl["v0"]) - v_true).max(), 2.0)

    def test_no_hit_keeps_the_flight(self):
        fl = self.run_serves([])[0]
        self.assertEqual(fl["prior"], 0)
        self.assertNotIn("phys", fl)

    def test_a_far_hit_keeps_the_flight(self):
        fl = self.run_serves([W0 - 2.0])[0]
        self.assertNotIn("phys", fl)

    def test_not_on_the_toss_fall_before_a_serve_fit(self):
        nxt = dict(bad_fit(), f0=F1 + 3.0, f1=F1 + 30.0, prior=1)
        out = self.run_serves([HIT], [bad_fit(), nxt])
        self.assertNotIn("phys", out[0])

    def test_no_window_context_no_fit(self):
        b3.PHYS_CTX.clear()
        fl = self.run_serves([HIT])[0]
        self.assertNotIn("phys", fl)


if __name__ == "__main__":
    unittest.main()
