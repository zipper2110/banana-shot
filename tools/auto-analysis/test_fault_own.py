"""Tests of A127 (chain.side_fault_segs, switch CHAIN_FAULT_OWN): a fault candidate whose serve has the other side
(sign of v0 x) than the serve of its row is a short point of its own, when both abs(v0 x) >= FAULT_OWN_V and the gap
is FAULT_OWN_GAP s or more. The values are the iPhone point 117 case (fault 5111.59, row 5119) and the lab case
m1020 3585.27 (a real fault with small v0 x).
Usage: python -m unittest test_fault_own"""
import unittest
import chain


def flight(t0, vx):
    return {"t0": t0, "v0": [vx, -20.0, 1.0], "p0": [0.0, 11.0, 2.5]}


def row(start, fault_t, shot_t, prob=0.9, end=None):
    return {"start": start, "end": start + 10.0 if end is None else end, "prob": prob, "serverNear": True,
            "fault": None if fault_t is None else {"t": fault_t, "kind": "serve"},
            "chain": {"shots": [] if shot_t is None else [{"t": shot_t, "near": True}]}}


class FaultOwn(unittest.TestCase):
    def test_point_117_other_side(self):
        fl = [flight(5111.59, -3.12), flight(5120.63, 3.08)]
        self.assertEqual(chain.side_fault_segs([row(5119.0, 5111.59, 5120.63)], fl), [(5111.09, 5116.09, -1.0)])

    def test_same_side_is_a_fault(self):
        fl = [flight(5111.59, 3.5), flight(5120.63, 4.0)]
        self.assertEqual(chain.side_fault_segs([row(5119.0, 5111.59, 5120.63)], fl), [])

    def test_small_v0_x_is_not_known(self):
        """m1020 3585.27: a real first-serve fault; v0 x -1.0 and +1.02 give a wrong side."""
        fl = [flight(3585.27, -1.0), flight(3592.9, 1.02)]
        self.assertEqual(chain.side_fault_segs([row(3592.0, 3585.27, 3592.9)], fl), [])

    def test_short_gap_is_a_fault(self):
        fl = [flight(100.0, -4.0), flight(106.0, 4.0)]
        self.assertEqual(chain.side_fault_segs([row(105.5, 100.0, 106.0)], fl), [])

    def test_no_flight_or_no_shot(self):
        self.assertEqual(chain.side_fault_segs([row(119.0, 100.0, 120.0)], [flight(150.0, 4.0)]), [])
        self.assertEqual(chain.side_fault_segs([row(119.0, 100.0, None)], [flight(100.0, -4.0)]), [])
        self.assertEqual(chain.side_fault_segs([row(119.0, None, 120.0)], [flight(120.0, 4.0)]), [])

    def test_fault_rallies_keeps_an_own_serve_row(self):
        """A row marked ownServe is not taken as the first-serve fault of the next row."""
        short = row(5111.09, None, 5111.6, prob=-1.0, end=5116.09)
        nxt = row(5119.0, None, 5120.63)
        old = chain.row_side
        chain.row_side = lambda r, serves: (True, True)      # the same server end and side
        try:
            self.assertEqual(len(chain.fault_rallies([dict(short), dict(nxt)], [])), 1)
            self.assertEqual(len(chain.fault_rallies([dict(short, ownServe=True), dict(nxt)], [])), 2)
        finally:
            chain.row_side = old


if __name__ == "__main__":
    unittest.main()
