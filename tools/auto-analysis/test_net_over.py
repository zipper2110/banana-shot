"""Tests of CHAIN_NET_OVER (A157, E339): a net call with a bounce past the net soon after the net touch is a net cord,
and the hitter wins. Usage: python -m unittest test_net_over"""
import unittest
import shot_chain as sc


def shot(near=True, t_net=10.0):
    return {"near": near, "net": {"t": t_net, "dirConf": 1.0}}


def bounce(t, x, y):
    return {"kind": "bounce", "t": t, "court": [x, y]}


class NetOver(unittest.TestCase):
    def test_bounce_past_the_net_soon_after_the_touch(self):
        self.assertTrue(sc.net_over(shot(near=True), [bounce(10.7, -6.0, 10.4)]))
        self.assertTrue(sc.net_over(shot(near=False), [bounce(11.1, 6.4, -5.9)]))

    def test_no_bounce_past_the_net(self):
        self.assertFalse(sc.net_over(shot(near=True), [bounce(10.7, 0.0, -3.0)]))   # on the side of the hitter
        self.assertFalse(sc.net_over(shot(near=True), [bounce(10.7, 0.0, 0.5)]))    # too near the net
        self.assertFalse(sc.net_over(shot(near=True), [bounce(10.7, 0.0, 14.0)]))   # too far
        self.assertFalse(sc.net_over(shot(near=True), [bounce(10.7, 7.0, 8.0)]))    # too wide
        self.assertFalse(sc.net_over(shot(near=True), [bounce(11.6, 0.0, 8.0)]))    # too late
        self.assertFalse(sc.net_over(shot(near=True), [bounce(9.9, 0.0, 8.0)]))     # before the touch
        self.assertFalse(sc.net_over(shot(near=True), [{"kind": "hit", "t": 10.5, "court": [0.0, 8.0]}]))
        self.assertFalse(sc.net_over(shot(near=True), [{"kind": "bounce", "t": 10.5, "court": None}]))
        self.assertFalse(sc.net_over(shot(near=True), None))

    def test_case_prob_uses_the_replaced_net_case(self):
        old = sc.CASES_BY_MATCH
        try:
            sc.CASES_BY_MATCH = None
            self.assertEqual(sc.case_prob("net_over_hi"), sc.CASE_P["net_hi"])
            self.assertEqual(sc.case_prob("net_over_lo"), sc.CASE_P["net_lo"])
        finally:
            sc.CASES_BY_MATCH = old

    def test_off_by_default(self):
        import importlib, os
        os.environ.pop("CHAIN_NET_OVER", None)
        self.assertFalse(importlib.reload(sc).NET_OVER)


if __name__ == "__main__":
    unittest.main()
