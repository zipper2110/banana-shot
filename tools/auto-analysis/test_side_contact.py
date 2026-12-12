"""Tests of A178 (CHAIN_SIDE_CONTACT): the serve side x of a serve event comes from the start of its flight for the
serve tests (serve_ball.start_of: the contact of a far serve with a toss anchor), not from p0. Lab m1021 37:15.95 page
time: the contact x +0.55 m, p0 (0.35 s later) x -1.02 m.
Usage: python -m unittest test_side_contact"""
import unittest
import chain

F = {"t0": 2236.301, "t1": 2236.651, "p0": [-1.02, 5.83, 2.08], "v0": [0.0, -16.0, -3.0], "prior": 3,
     "contact": [2235.95, 0.55, 11.4, 2.84]}
EV = (2235.95, False, "serve", F)


class SideContact(unittest.TestCase):
    def setUp(self):
        self.keep = chain.SIDE_CONTACT

    def tearDown(self):
        chain.SIDE_CONTACT = self.keep

    def test_on_by_default(self):
        self.assertTrue(self.keep)

    def test_the_x_of_the_event(self):
        chain.SIDE_CONTACT = False
        self.assertEqual(chain.side_x(EV), -1.02)
        chain.SIDE_CONTACT = True
        self.assertEqual(chain.side_x(EV), 0.55)
        self.assertEqual(chain.side_x((1.0, True, "serve", {"t0": 1.0, "p0": [0.8, -12.0, 2.0]})), 0.8)

    def test_serve_side(self):
        chain.SIDE_CONTACT = False
        self.assertEqual(chain.serve_side([EV], 2235.0), (False, False))
        chain.SIDE_CONTACT = True
        self.assertEqual(chain.serve_side([EV], 2235.0), (False, True))


if __name__ == "__main__":
    unittest.main()
