"""Tests of A172 (chain.fault_window): the time window of the fault candidate of a row.
Usage: python -m unittest test_fault_window"""
import unittest
import chain


def ev(t, near=True, kind="serve"):
    return (t, near, kind, {"p0": [0.0, -12.0, 2.5], "v0": [0.0, 25.0, 0.0]})


class FaultWindow(unittest.TestCase):
    def setUp(self):
        self.keep = chain.FAULT_WINDOW

    def tearDown(self):
        chain.FAULT_WINDOW = self.keep

    def test_on_by_default(self):
        self.assertTrue(self.keep)

    def test_old_way(self):
        chain.FAULT_WINDOW = False
        self.assertEqual(chain.fault_window(100.0, 130.0, [ev(131.4)]), (108.0, 128.0))
        self.assertEqual(chain.fault_window(120.0, 130.0, []), (121.0, 128.0))

    def test_start_4_s_after_the_row_before(self):
        # m001 46:08.0 (page time): a ball 2.0 s after the row before is no fault serve. True first-serve faults on the
        # labeled lab fragments come 7.9 s or more after the end of the row before.
        chain.FAULT_WINDOW = True
        lo, hi = chain.fault_window(2766.0, 2773.0, [ev(2774.4)])
        self.assertEqual(lo, 2770.0)
        self.assertFalse(lo <= 2768.0 <= hi)

    def test_anchor_on_the_row_serve(self):
        chain.FAULT_WINDOW = True
        # m001 51:36.114: the row starts at 51:38.0, the second serve at 51:39.1: the fault serve is in the window
        lo, hi = chain.fault_window(3050.0, 3098.0, [ev(3099.1, near=False)])
        self.assertTrue(lo <= 3096.114 <= hi)
        # m001 48:39.473: 22.9 s before the row serve 49:02.4 (the row starts at 49:01.0): out of the window
        lo, hi = chain.fault_window(2913.0, 2941.0, [ev(2942.4)])
        self.assertFalse(lo <= 2919.473 <= hi)
        self.assertEqual((lo, hi), (2920.4, 2940.4))

    def test_no_row_serve_keeps_the_row_start(self):
        chain.FAULT_WINDOW = True
        self.assertEqual(chain.fault_window(100.0, 130.0, []), (108.0, 128.0))


if __name__ == "__main__":
    unittest.main()
