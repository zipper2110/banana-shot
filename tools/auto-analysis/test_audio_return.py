"""Tests of CHAIN_AUDIO_RETURN (A105, E294: a flight back after an audio hit is the return of the other player).
Usage: python -m unittest test_audio_return"""
import os, unittest
import numpy as np
import shot_chain as sc


def flight(t0, t1, p0, p1, n):
    dur = t1 - t0
    return {"t0": t0, "t1": t1, "n": n, "rms": 1.5, "p0": list(p0), "p1": list(p1),
            "v0": [(b - a) / dur for a, b in zip(p0, p1)], "land": [np.nan, np.nan], "netZ": np.nan}


# As iPhone point 100: a near shot to the far end, then a flight back that starts 11 m from the end of the shot
# 0.28 s later (continuous() rejects it), with an audio hit of 18.2 dB in the gap.
SHOT = flight(10.0, 11.0, (-2.0, -11.0, 1.9), (-0.5, 8.8, 1.6), 60)
BACK = flight(11.28, 11.8, (0.0, -2.2, 2.1), (-0.4, -7.6, 0.4), 27)
AUDIO = np.array([[11.10, 18.2, -43.0, 5.0, 0.0, 0.0]], np.float32)


class Switch(object):
    def __init__(self, on):
        self.on = on

    def __enter__(self):
        self.old, sc.AUDIO_RETURN = sc.AUDIO_RETURN, self.on

    def __exit__(self, *a):
        sc.AUDIO_RETURN = self.old


class Default(unittest.TestCase):
    def test_the_default_is_off(self):
        if "CHAIN_AUDIO_RETURN" not in os.environ:
            self.assertFalse(sc.AUDIO_RETURN)


class AudioReturn(unittest.TestCase):
    def cur(self):
        return {"t": 10.0, "near": True, "fl": [SHOT], "bounces": [], "reach": 8.8}

    def test_the_continuity_check_rejects_the_flight(self):
        self.assertFalse(sc.continuous(self.cur(), BACK, None))

    def test_a_hit_in_the_gap(self):
        self.assertTrue(sc.audio_return(self.cur(), BACK, AUDIO))

    def test_no_hit_a_weak_hit_or_a_hit_after_the_start(self):
        self.assertFalse(sc.audio_return(self.cur(), BACK, None))
        self.assertFalse(sc.audio_return(self.cur(), BACK, AUDIO[:0]))
        self.assertFalse(sc.audio_return(self.cur(), BACK, AUDIO * [1, 0.9, 1, 1, 1, 1]))      # 16.4 dB
        self.assertFalse(sc.audio_return(self.cur(), BACK, AUDIO + [0.3, 0, 0, 0, 0, 0]))      # 11.40 s

    def test_an_implausible_fit(self):
        far = flight(11.28, 11.8, (0.0, -9.0, 2.1), (-0.4, -14.4, 0.4), 27)                  # starts 17.8 m away
        fast = flight(11.28, 11.5, (0.0, -2.2, 2.1), (-0.4, -7.6, 0.4), 27)                  # 93 km/h
        self.assertFalse(sc.audio_return(self.cur(), far, AUDIO))
        self.assertFalse(sc.audio_return(self.cur(), fast, AUDIO))

    def test_build_adds_the_return_only_when_on(self):
        with Switch(False):
            self.assertEqual([True], [s["near"] for s in sc.build([SHOT, BACK], None, audio=AUDIO)])
        with Switch(True):
            self.assertEqual([True, False], [s["near"] for s in sc.build([SHOT, BACK], None, audio=AUDIO)])
            self.assertEqual([True], [s["near"] for s in sc.build([SHOT, BACK], None, audio=None)])


if __name__ == "__main__":
    unittest.main()
