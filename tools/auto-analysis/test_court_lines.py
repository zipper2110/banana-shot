"""Tests of A190 (E414): the court lines with their width (court_lines) and the line call with the ball (shot_chain,
CHAIN_LINE_TOUCH). Usage: python -m unittest test_court_lines"""
import unittest
import court_lines as cl
import shot_chain as sc


class Model(unittest.TestCase):
    def test_the_court_numbers_are_the_outer_edges(self):
        # the rules measure the court to the outer edge of each line; the centre service line is on the middle
        e = cl.edges()
        self.assertEqual(e["right_sgl"]["outer"], 4.115)
        self.assertAlmostEqual(e["right_sgl"]["inner"], 4.115 - 0.05)
        self.assertEqual(e["far_base"]["outer"], 11.885)
        self.assertAlmostEqual(e["far_base"]["inner"], 11.885 - 0.05)
        self.assertEqual(e["near_base"]["outer"], -11.885)
        self.assertAlmostEqual(e["near_base"]["inner"], -11.885 + 0.05)
        self.assertEqual((e["center"]["inner"], e["center"]["outer"]), (-0.025, 0.025))

    def test_a_wider_baseline(self):
        e = cl.edges(base=0.10)
        self.assertAlmostEqual(e["far_base"]["inner"], 11.785)
        self.assertAlmostEqual(e["near_serv"]["inner"], -6.40 + 0.05)     # the other lines keep 5 cm

    def test_each_line_is_a_rectangle_in_court_metres(self):
        r = cl.rects()
        self.assertEqual(len(r), 11)                         # 9 lines and the 2 centre marks
        (x0, y0), (x1, y1) = r["right_sgl"]
        self.assertAlmostEqual(x0, 4.065)
        self.assertEqual((x1, y0, y1), (4.115, -11.885, 11.885))
        (x0, y0), (x1, y1) = r["near_serv"]
        self.assertEqual((x0, x1), (-4.115, 4.115))
        self.assertAlmostEqual(y0, -6.40)
        self.assertAlmostEqual(y1, -6.35)
        (x0, y0), (x1, y1) = r["center"]
        self.assertEqual((x0, x1, y0, y1), (-0.025, 0.025, -6.40, 6.40))


class Call(unittest.TestCase):
    def setUp(self):
        self.keep = sc.LINE_TOUCH

    def tearDown(self):
        sc.LINE_TOUCH = self.keep

    def test_off_by_default(self):
        self.assertFalse(sc.LINE_TOUCH)

    def test_off_the_margin_is_from_the_contact_point(self):
        sc.LINE_TOUCH = False
        self.assertAlmostEqual(sc.touch(-0.02), -0.02)
        self.assertAlmostEqual(sc.serve_margin(0.5, 6.42), -0.02)

    def test_on_a_ball_that_touches_the_line_is_in(self):
        # the contact point 2 cm behind the outer edge: the ball (radius 3.3 cm) still touches the line
        sc.LINE_TOUCH = True
        self.assertAlmostEqual(sc.touch(-0.02), 0.013)
        self.assertAlmostEqual(sc.serve_margin(0.5, 6.42), 0.013)
        self.assertLess(sc.serve_margin(0.5, 6.45), 0.0)                  # 5 cm behind: out

    def test_on_the_centre_line_is_part_of_the_box(self):
        # a serve from the right half (x0 > 0) goes to x < 0; a bounce at x = +0.04 touches the centre line (to +0.025)
        sc.LINE_TOUCH = False
        self.assertAlmostEqual(sc.serve_margin(0.04, 4.0, x0=2.0, side_x=1.0), -0.04)
        sc.LINE_TOUCH = True
        self.assertAlmostEqual(sc.serve_margin(0.04, 4.0, x0=2.0, side_x=1.0), -0.04 + 0.025 + 0.033)


if __name__ == "__main__":
    unittest.main()
