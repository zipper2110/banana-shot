"""Tests of the replay rule of A107 (chain.REPLAY, CHAIN_REPLAY): "r" = SECOND_SERVE also takes a row with REPLAY_SHOTS
or fewer chain shots up to its end, with the side from row_side(); "f" = the shot test of FAULT_SIDE counts only the
chain shots up to the row end.
Usage: python -m unittest test_replay"""
import unittest
import numpy as np
import chain


def ev(t, near, x, kind="serve"):
    return (t, near, kind, {"p0": [x, 11.0 if near else -11.0, 2.5], "v0": [0.0, 20.0, 0.0]})


def row(a, b, shots, side=None, ends=None):
    """A row from a to b; shots: the times of its chain shots; side: its sideServe (A55)."""
    ends = ends or ["in"] * len(shots)
    r = {"start": a, "end": b, "chain": {"shots": [{"t": t, "end": e} for t, e in zip(shots, ends)]},
         "serverNear": None if side is None else side[0], "fault": None}
    if side is not None:
        r["sideServe"] = side
    return r


def flights(*t):
    return [{"t0": x, "t1": x + 0.8} for x in t]


class Replay(unittest.TestCase):
    """The let of m1030 1646.3 (HC01, HC02): the let serve is only a toss event, the let row has 4 chain shots (2 after
    its end), its side comes from the pose; the replay serve has the same server and side."""

    def setUp(self):
        self.old = chain.REPLAY
        self.prob = np.zeros(200, np.float32)
        self.prob[100:106] = 1.0                       # the GRU fires on the let only
        self.let = row(100, 106, [101.4, 102.6, 108.2, 108.4], side=(False, True))
        self.rows = [self.let, row(160, 170, [161, 163, 165, 167, 169], side=(True, True))]
        self.fl = flights(101.0, 113.1, 130.0)
        self.serves = [ev(100.2, False, 2.6, "toss"), ev(113.1, False, 1.7)]

    def tearDown(self):
        chain.REPLAY = self.old

    def segs(self, rows=None):
        return chain.second_serve_segs(rows or self.rows, self.serves, self.fl, self.prob)

    def test_on_by_default(self):
        self.assertEqual(chain.REPLAY, "rf")         # E295: no lab loss; CHAIN_REPLAY="" gives the old way

    def test_end_shots(self):
        self.assertEqual([s["t"] for s in chain.end_shots(self.let)], [101.4, 102.6])

    def test_the_replay_serve_gives_a_new_rally(self):
        got = self.segs()
        self.assertEqual(len(got), 1)
        a, b, _ = got[0]
        self.assertAlmostEqual(a, 113.1 - chain.SS_BEFORE)
        self.assertAlmostEqual(b, 113.1 + 0.8 + chain.SS_AFTER)

    def test_off_gives_nothing(self):
        chain.REPLAY = ""
        self.assertEqual(self.segs(), [])
        chain.REPLAY = "f"
        self.assertEqual(self.segs(), [])

    def test_more_shots_up_to_the_end_give_nothing(self):
        r = row(100, 106, [101.4, 102.6, 104.0], side=(False, True))
        self.assertEqual(self.segs([r, self.rows[1]]), [])

    def test_other_side_or_no_side_gives_nothing(self):
        self.assertEqual(self.segs([row(100, 106, [101.4, 102.6], side=(False, False)), self.rows[1]]), [])
        self.assertEqual(self.segs([row(100, 106, [101.4, 102.6]), self.rows[1]]), [])

    def test_fault_side_counts_the_shots_up_to_the_end(self):
        rep = row(111.6, 114.9, [113.1], side=(False, True))
        chain.REPLAY = "rf"
        self.assertEqual(chain.fault_rallies([self.let, rep], self.serves), [rep])     # the let row is the fault
        chain.REPLAY = "r"
        self.assertEqual(chain.fault_rallies([self.let, rep], self.serves), [self.let, rep])


if __name__ == "__main__":
    unittest.main()
