"""A168 (S3; S4 E375: m1116 points 74 and 75 with the far toss guard 6bcef702): the side for the first-serve fault rule
(fault_rallies, E122) from a serve flight only when the flight starts FAULT_FLIGHT_M (sc.SB_SIDE_M, 1.0 m) or more
from the middle (E193: sides from a flight start 0.35 to 0.90 m from the middle are often wrong); else the feet of the
server (A55); else no side. The exported side (sideServe, serveSide) does not change.
Usage: python -m unittest test_fault_flight_side"""
import unittest
import numpy as np
import chain
import shot_chain as sc
from test_fault_a94 import ev, Switches


class Default(unittest.TestCase):
    def test_on_with_the_box_side_distance(self):
        self.assertEqual(chain.FAULT_FLIGHT_M, sc.SB_SIDE_M)


class PoseSideFlightMin(Switches):
    def test_the_flight_fallback_needs_the_distance(self):
        e = [ev(100.2, near=False, x=-0.37)]                       # m1116 3182.64: the flight starts 0.37 m from the middle
        self.assertEqual(chain.serve_pose_side("m", self.pose, e, 100.0, None), (False, False))      # the old way
        self.assertIsNone(chain.serve_pose_side("m", self.pose, e, 100.0, None, flight_min=1.0))
        far = [ev(100.2, near=False, x=-1.2)]
        self.assertEqual(chain.serve_pose_side("m", self.pose, far, 100.0, None, flight_min=1.0), (False, False))

    def test_the_feet_still_give_the_side(self):
        self.feet = {98: (None, 2.0), 99: (None, 2.0), 100: (None, 2.0)}
        e = [ev(100.2, near=False, x=-0.37)]
        self.assertEqual(chain.serve_pose_side("m", self.pose, e, 100.0, None, flight_min=1.0), (False, True))

    def test_serve_side_needs_the_distance(self):
        self.assertEqual(chain.serve_side([ev(100.2, x=-0.37)], 100.0), (False, False))
        self.assertIsNone(chain.serve_side([ev(100.2, x=-0.37)], 100.0, flight_min=1.0))


class FaultRule(Switches):
    def rows(self, fault_side):
        """Points 74 and 75 of m1116 with the guard: a short far row and the next far row, both with the side (far,
        x < 0) from a serve flight 0.37 m from the middle. fault_side: the side of the fault rule of each row."""
        r = {"start": 3162.5, "end": 3166.0, "fault": None, "serverNear": False, "sideServe": (False, False),
             "chain": {"shots": [{"t": 3163.2, "end": "in"}, {"t": 3164.3, "end": "in"}]}}
        nxt = {"start": 3181.7, "end": 3190.0, "fault": None, "serverNear": False, "sideServe": (False, False),
               "chain": {"shots": [{"t": 3182.64, "end": "in"}] * 4}}
        if fault_side is not None:
            r["sideFault"], nxt["sideFault"] = fault_side
        return chain.fault_rallies([r, nxt], [ev(3163.0, x=-0.37), ev(3182.64, x=-0.37)])

    def test_a_flight_side_near_the_middle_makes_no_fault(self):
        self.assertEqual(len(self.rows((None, None))), 2)

    def test_a_known_side_still_makes_the_fault(self):
        self.assertEqual([r["start"] for r in self.rows(((False, False), (False, False)))], [3181.7])

    def test_rows_with_no_fault_side_keep_the_old_way(self):
        self.assertEqual(len(self.rows(None)), 1)


if __name__ == "__main__":
    unittest.main()
