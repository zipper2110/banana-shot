"""Tests of the hitDoubt field (E333, A112 P1): a doubt about the hitter of the deciding shot. No decision reads it.
Usage: python -m unittest test_hit_doubt"""
import unittest
import numpy as np
import shot_chain as sc


def shot(t, near, how="hit"):
    return {"t": t, "near": near, "how": how, "fl": [], "bounces": [], "net": None, "weak": False}


def hits(*rows):
    """hits.npy rows: time, onset dB (the other columns are not used)."""
    return np.array([[t, db, 0.0, 0.0] for t, db in rows], np.float32)


class HitDoubt(unittest.TestCase):
    def test_fast_contact(self):
        # 0.5 s between 2 contacts: the ball cannot cross the court in that time.
        shots = [shot(10.0, True), shot(10.5, False)]
        self.assertEqual(sc.hit_doubt(shots, 1, None), "fast")
        self.assertIsNone(sc.hit_doubt([shot(10.0, True), shot(11.2, False)], 1, None))

    def test_quiet_near_hit(self):
        shots = [shot(8.5, False), shot(10.0, True)]
        self.assertEqual(sc.hit_doubt(shots, 1, hits((10.05, 11.0))), "quiet")
        self.assertEqual(sc.hit_doubt(shots, 1, hits((10.3, 25.0))), "quiet")     # a loud hit, but not at the shot time
        self.assertIsNone(sc.hit_doubt(shots, 1, hits((10.05, 18.0))))
        self.assertIsNone(sc.hit_doubt(shots, 1, hits((9.9, 14.0))))

    def test_far_hit_and_no_data(self):
        far = [shot(8.5, True), shot(10.0, False)]
        self.assertIsNone(sc.hit_doubt(far, 1, hits((10.05, 5.0))))       # a far hit is often quiet: no doubt
        near = [shot(8.5, False), shot(10.0, True)]
        self.assertIsNone(sc.hit_doubt(near, 1, None))                    # no audio: no "quiet"
        self.assertIsNone(sc.hit_doubt(near, 1, hits()))
        self.assertIsNone(sc.hit_doubt(near, None, hits((10.0, 30.0))))   # no deciding shot
        self.assertIsNone(sc.hit_doubt([shot(10.0, True)], 0, hits((10.0, 20.0))))

    def test_export_has_the_field(self):
        r = {"case": "none", "nearWins": None, "last": None, "shots": [shot(1.0, True)], "events": None}
        self.assertIsNone(sc.export(r, 5.0, 1.0, False)["hitDoubt"])
        self.assertEqual(sc.export(dict(r, hitDoubt="fast"), 5.0, 1.0, False)["hitDoubt"], "fast")


if __name__ == "__main__":
    unittest.main()
