"""Tests of the rally rule of the work/check split (split_guard.py), with synthetic items only."""
import unittest

import split_guard as sg


def it(i, t0, t1=None, v="PXL_1_1_A.mp4"):
    return dict(id=i, video=v, t0=t0, t1=t0 if t1 is None else t1, part="x")


class Rally(unittest.TestCase):
    def test_chain_by_time_not_by_name(self):
        R = sg.rallies([it("a-2648", 100, 101), it("a-2651", 104), it("c", 113.9), it("d", 124.5), it("e", 100, v="PXL_1_1_B.mp4")])
        self.assertEqual(R["a-2648"], R["a-2651"])
        self.assertEqual(R["a-2651"], R["c"])                      # 9.9 s after the last time of the rally
        self.assertNotEqual(R["c"], R["d"])                        # 10.6 s: a new rally
        self.assertNotEqual(R["a-2648"], R["e"])                   # another video

    def test_mixed_rally_and_no_side_fail(self):
        I = [it("a", 100), it("b", 105), it("c", 200)]
        r = sg.check(I, {"a": "check", "b": "work"})
        self.assertEqual(len(r["mixed"]), 1)
        self.assertEqual(r["noSide"], ["c"])
        self.assertEqual(sg.check(I, {"a": "work", "b": "work", "c": "check"})["mixed"], {})


if __name__ == "__main__":
    unittest.main()
