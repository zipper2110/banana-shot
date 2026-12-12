"""Tests of A180 (BOUNCE_GROUND_FIT): the ground test (GROUND_UP) does not reject a bounce when the free fit of the
flight before is a wrong fit: the ball more than FIT_Z m above the ground at the vertex and FIT_VY m/s along the court
(lab m1015 44:59.704 page time: z 10.6 m, 57.3 m/s; labeled bounce). A real high ball at a vertex (a hit in the air) is
slow along the court, and a faster fit than FIT_VY is a junk fit.
Usage: python -m unittest test_ground_fit"""
import unittest
import ball_bounce as bb


def fa(vy):
    return {"v0": [0.0, vy, -2.0]}


class GroundFit(unittest.TestCase):
    def setUp(self):
        self.keep = bb.GROUND_FIT, bb.GROUND_UP

    def tearDown(self):
        bb.GROUND_FIT, bb.GROUND_UP = self.keep

    def test_on_by_default(self):
        self.assertTrue(self.keep[0])
        self.assertEqual(self.keep[1], 0.51)

    def test_on_the_ground_or_below(self):
        self.assertFalse(bb.ground_reject(0.3, fa(20.0)))
        self.assertFalse(bb.ground_reject(-0.4, fa(20.0)))

    def test_in_the_air(self):
        bb.GROUND_FIT = True
        self.assertTrue(bb.ground_reject(0.78, fa(6.8)))          # m1021 76:10.55: a labeled hit
        self.assertTrue(bb.ground_reject(2.24, fa(0.2)))          # m1021 45:17.51: a labeled hit
        self.assertTrue(bb.ground_reject(2.28, fa(39.4)))         # under FIT_Z
        self.assertTrue(bb.ground_reject(3.91, fa(157.1)))        # a junk fit, faster than FIT_VY

    def test_a_wrong_fit_before(self):
        bb.GROUND_FIT = True
        self.assertFalse(bb.ground_reject(10.61, fa(57.3)))       # m1015 44:59.70: a labeled bounce
        self.assertFalse(bb.ground_reject(2.56, fa(-34.3)))       # m1030 15:57.89: a labeled bounce
        bb.GROUND_FIT = False
        self.assertTrue(bb.ground_reject(10.61, fa(57.3)))

    def test_off(self):
        bb.GROUND_UP = 0.0
        self.assertFalse(bb.ground_reject(5.0, fa(1.0)))


if __name__ == "__main__":
    unittest.main()
