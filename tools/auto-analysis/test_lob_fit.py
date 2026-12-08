"""Tests of the A88 lob path of shot_chain.build (E238, CHAIN_LOB_FIT): a long flight with a seen bounce and a fit
rms of 5 to LOB_RMS is a chain shot when its fit crosses the net in the direction of its speed.
Usage: python -m unittest test_lob_fit"""
import importlib, os, unittest
import shot_chain as sc


def flight(t0, t1, n, rms, p0, v0, p1, bounce_ev=None, ev0=None):
    return {"t0": t0, "t1": t1, "n": n, "rms": rms, "p0": p0, "v0": v0, "p1": p1, "ev0": ev0, "ev1": None,
            "bounceEv": bounce_ev, "anchored": 1 if bounce_ev is not None else 0}


EVENTS = [{"t": 1.0, "kind": "bounce", "court": [1.9, 3.7], "px": [0, 0], "src": "fit", "conf": 1.0},
          {"t": 3.45, "kind": "bounce", "court": [4.22, -9.69], "px": [0, 0], "src": "fit", "conf": 1.0}]
NEAR_SHOT = flight(0.0, 0.95, 56, 2.5, [0.36, -10.0, 1.07], [1.8, 16.8, 3.7], [1.84, 3.54, 0.19], bounce_ev=0)
# the iPhone 2026-03-17 lob (1908.91 to 1910.58): rms 5.8, 100 samples, bounce seen at 4.22, -9.69
LOB = flight(1.8, 3.47, 100, 5.79, [2.53, 11.25, 0.65], [1.33, -15.3, 8.56], [4.30, -9.10, 0.16], bounce_ev=1)


class LobFit(unittest.TestCase):
    def test_switch(self):
        old = os.environ.pop("CHAIN_LOB_FIT", None)
        try:
            for env, on in ((None, True), ("1", True), ("0", False)):
                if env is None:
                    os.environ.pop("CHAIN_LOB_FIT", None)
                else:
                    os.environ["CHAIN_LOB_FIT"] = env
                self.assertEqual(importlib.reload(sc).LOB_FIT, on, env)
        finally:
            if old is None:
                os.environ.pop("CHAIN_LOB_FIT", None)
            else:
                os.environ["CHAIN_LOB_FIT"] = old
            importlib.reload(sc)

    def test_usable_does_not_change(self):
        self.assertFalse(sc.usable(LOB))                 # the shot count, the overlay and the old rule keep rms < 5

    def test_lob_ok(self):
        self.assertTrue(sc.lob_ok(LOB, EVENTS))

    def test_lob_needs_each_fact(self):
        self.assertFalse(sc.lob_ok(dict(LOB, bounceEv=None), EVENTS))                     # no seen bounce
        self.assertFalse(sc.lob_ok(dict(LOB, n=20), EVENTS))                              # too short
        self.assertFalse(sc.lob_ok(dict(LOB, rms=sc.LOB_RMS), EVENTS))                    # fit too bad
        self.assertFalse(sc.lob_ok(dict(LOB, rms=3.0), EVENTS))                           # usable() takes it
        self.assertFalse(sc.lob_ok(dict(LOB, p1=[4.3, 9.1, 0.16]), EVENTS))               # does not cross the net
        self.assertFalse(sc.lob_ok(dict(LOB, v0=[1.33, 15.3, 8.56]), EVENTS))             # crosses against its speed
        self.assertFalse(sc.lob_ok(dict(LOB, p0=[2.53, 30.0, 0.65]), EVENTS))             # start outside the court box

    def test_build_makes_the_return_a_shot(self):
        on = sc.build([NEAR_SHOT, LOB], EVENTS)
        self.assertEqual([s["near"] for s in on], [True, False])
        self.assertIs(on[1]["fl"][0], LOB)
        old = sc.LOB_FIT
        try:
            sc.LOB_FIT = False
            self.assertEqual(len(sc.build([NEAR_SHOT, LOB], EVENTS)), 1)
        finally:
            sc.LOB_FIT = old


if __name__ == "__main__":
    unittest.main()
