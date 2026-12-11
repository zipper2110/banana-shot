"""Tests of A179: SERVE_CONTACT_END (serve_ball: the end and the return test of a far serve with a toss anchor from its
contact; lab m1021 106:58.33 page time: the contact y 11.4 m, p0 y -1.1 m 0.5 s later) and CHAIN_BOX_CONTACT (chain:
the fault serve box side from side_x).
Usage: python -m unittest test_contact_end"""
import unittest
import numpy as np
import serve_ball as sb
import chain

# the far serve: first sample past the net, the contact 0.51 s before it (toss anchor, prior 3)
SERVE = {"t0": 6418.846, "t1": 6419.2, "p0": [0.1, -1.1, 1.2], "p1": [0.7, -4.5, 0.1], "v0": [0.3, -20.0, -1.0],
         "rms": 0.9, "n": 11, "dRow": 152.0, "prior": 3, "contact": [6418.33, -1.77, 11.4, 2.65]}
# a slow far flight that ends just before the first sample (a ball of the far server before the serve)
BEFORE = {"t0": 6417.613, "t1": 6418.58, "p0": [-1.4, 12.2, 2.4], "p1": [-1.4, 22.4, 1.5], "v0": [0.0, 11.7, 0.5],
          "rms": 4.7, "n": 53, "dRow": 22.0}


def times(ev):
    return [(round(e[0], 2), e[1], e[2]) for e in ev]


class ContactEnd(unittest.TestCase):
    def setUp(self):
        self.keep = sb.SERVE_CONTACT_END

    def tearDown(self):
        sb.SERVE_CONTACT_END = self.keep

    def test_the_defaults(self):
        self.assertFalse(self.keep)                            # E397: XS01 broken with it on
        self.assertTrue(chain.BOX_CONTACT)

    def test_the_inputs(self):
        self.assertTrue(sb.is_serve(SERVE))                    # the serve tests use the contact
        self.assertEqual(sb.start_of(SERVE)[0], 6418.33)

    def test_m1021_10658(self):
        sb.SERVE_CONTACT_END = False
        self.assertEqual(times(sb.serve_events([BEFORE, SERVE], 6410, 6420, rally_filter=False)), [(6418.33, True, "serve")])
        self.assertEqual(sb.serve_events([BEFORE, SERVE], 6410, 6420), [])      # BEFORE seen as a return
        sb.SERVE_CONTACT_END = True
        self.assertEqual(times(sb.serve_events([BEFORE, SERVE], 6410, 6420)), [(6418.33, False, "serve")])

    def test_a_real_return_still_drops_it(self):
        sb.SERVE_CONTACT_END = True
        ret = {"t0": 6417.4, "t1": 6418.0, "p0": [0.0, -11.0, 1.0], "p1": [0.0, 9.0, 1.0], "v0": [0.0, 30.0, 2.0],
               "rms": 1.0, "n": 20}
        self.assertEqual(sb.serve_events([ret, SERVE], 6410, 6420), [])

    def test_a_flight_with_no_contact_is_the_same(self):
        f = {k: v for k, v in SERVE.items() if k not in ("contact", "prior")}
        self.assertIs(sb.contact_view(f), f)


if __name__ == "__main__":
    unittest.main()
