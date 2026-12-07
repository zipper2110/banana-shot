"""Tests of serve_gate.py (A71, E232): the server position gate and the serve-side parity rule (CHAIN_SERVE_GATE).
Usage: python -m unittest test_serve_gate"""
import unittest
import serve_gate as sg

NEAR_SERVE, FAR_SERVE = (2.0, -12.5), (-2.0, 12.3)       # feet behind the baseline of that end


def row(a, b):
    return {"start": a, "end": b}


class Gate(unittest.TestCase):
    def test_switch(self):
        # E233 (manager decision): the gate "g" is on by default; "0" or "" turns it off; parity "p" only when selected
        import importlib, os
        old = os.environ.pop("CHAIN_SERVE_GATE", None)
        try:
            for env, mode in ((None, "g"), ("0", ""), ("", ""), ("gp", "gp"), ("p", "p")):
                if env is None:
                    os.environ.pop("CHAIN_SERVE_GATE", None)
                else:
                    os.environ["CHAIN_SERVE_GATE"] = env
                self.assertEqual(importlib.reload(sg).MODE, mode, env)
        finally:
            if old is None:
                os.environ.pop("CHAIN_SERVE_GATE", None)
            else:
                os.environ["CHAIN_SERVE_GATE"] = old
            importlib.reload(sg)

    def test_position(self):
        self.assertTrue(sg.in_position(NEAR_SERVE, True))
        self.assertTrue(sg.in_position(FAR_SERVE, False))
        self.assertTrue(sg.in_position((0.5, -11.0), True))       # 0.9 m inside the baseline: the place error
        self.assertFalse(sg.in_position((0.5, -9.0), True))       # inside the court: ball play
        self.assertFalse(sg.in_position((7.0, -12.0), True))      # out to the side
        self.assertFalse(sg.in_position(NEAR_SERVE, False))       # the other end
        self.assertFalse(sg.in_position(None, True))

    def test_gate_window(self):
        feet = {11: [None, FAR_SERVE]}
        f = lambda s: feet.get(s, [None, None])
        self.assertTrue(sg.gate(f, 9.4))                            # seconds 9, 10, 11
        self.assertFalse(sg.gate(f, 12.0))

    def test_untrusted_court_gives_no_facts(self):
        # E233: a second with no trusted court model (feet_of -> None) does not count
        self.assertTrue(sg.gate(lambda s: None, 9.0))                                    # no trusted picture: keep
        f = lambda s: None if s == 10 else [(0.0, -5.0), (0.0, 6.0)]                     # trusted pictures, no server
        self.assertFalse(sg.gate(f, 9.0))
        g = lambda s: [None, FAR_SERVE] if s == 11 else None
        self.assertTrue(sg.gate(g, 9.0))

    def test_trust_limit_is_the_court_track_limit(self):
        import court_track
        self.assertEqual(sg.COURT_TRUST, court_track.TRUST)

    def test_drop_gate(self):
        feet = {10: [NEAR_SERVE, None]}
        f = lambda s: feet.get(s, [(0.0, -5.0), (0.0, 6.0)])       # both players in the court
        self.assertEqual(sg.drop([row(10.2, 20), row(40, 50)], [None, None], f, "g"), {1})
        self.assertEqual(sg.drop([row(10.2, 20), row(40, 50)], [None, None], f, ""), set())

    def test_drop_parity(self):
        f = lambda s: [NEAR_SERVE, None]
        rows = [row(10, 15), row(30, 40), row(60, 70), row(120, 130)]
        sides = [(True, True), (True, True), (True, False), (True, False)]
        # 0 and 1: the same server end and side, 15 s apart: 0 goes; 1 and 2 change the side; 2 and 3 are 50 s apart
        self.assertEqual(sg.drop(rows, sides, f, "p"), {0})
        self.assertEqual(sg.drop(rows, [None, (True, True), (True, False), None], f, "p"), set())


if __name__ == "__main__":
    unittest.main()
