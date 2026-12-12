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
        self.assertAlmostEqual(e["far_base"]["inner"], 11.885 - 0.10)     # the default baseline: 10 cm
        self.assertEqual(e["near_base"]["outer"], -11.885)
        self.assertAlmostEqual(e["near_base"]["inner"], -11.885 + 0.10)
        self.assertEqual((e["center"]["inner"], e["center"]["outer"]), (-0.025, 0.025))

    def test_measured_widths(self):
        e = cl.edges({"near_base": 0.07, "right_sgl": 0.035})
        self.assertAlmostEqual(e["near_base"]["inner"], -11.815)
        self.assertAlmostEqual(e["right_sgl"]["inner"], 4.08)
        self.assertAlmostEqual(e["far_base"]["inner"], 11.785)                # not measured: the default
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

    def test_on_by_default_with_a_small_contact(self):
        # E414 user decision: the touch is on with 1.5 cm (3.3 cm lost 2 lab winners and library case L2D)
        self.assertTrue(sc.LINE_TOUCH)
        self.assertEqual(sc.BALL_TOUCH, 0.015)

    def test_off_the_margin_is_from_the_contact_point(self):
        sc.LINE_TOUCH = False
        self.assertAlmostEqual(sc.touch(-0.02), -0.02)
        self.assertAlmostEqual(sc.serve_margin(0.5, 6.42), -0.02)

    def test_on_a_ball_that_touches_the_line_is_in(self):
        # the contact point 1 cm behind the outer edge: the ball (contact 1.5 cm) still touches the line
        sc.LINE_TOUCH = True
        self.assertAlmostEqual(sc.touch(-0.01), -0.01 + sc.BALL_TOUCH)
        self.assertAlmostEqual(sc.serve_margin(0.5, 6.41), 0.005)        # the default 1.5 cm
        self.assertLess(sc.serve_margin(0.5, 6.42), 0.0)                  # 2 cm behind: out

    def test_on_the_centre_line_is_part_of_the_box(self):
        # a serve from the right half (x0 > 0) goes to x < 0; a bounce at x = +0.04 touches the centre line (to +0.025)
        sc.LINE_TOUCH = False
        self.assertAlmostEqual(sc.serve_margin(0.04, 4.0, x0=2.0, side_x=1.0), -0.04)
        sc.LINE_TOUCH = True
        self.assertAlmostEqual(sc.serve_margin(0.04, 4.0, x0=2.0, side_x=1.0), -0.04 + 0.025 + sc.BALL_TOUCH)


class Measure(unittest.TestCase):
    def obs(self, name, width, px5, n=60, part="near"):
        return [(name, part, width + (0.002 if i % 2 else -0.002), px5) for i in range(n)]

    def test_a_line_with_enough_pixels_is_sure(self):
        r = cl.decide(self.obs("right_sgl", 0.036, 5.0))
        self.assertEqual(r["right_sgl"]["flag"], "sure")
        self.assertAlmostEqual(r["right_sgl"]["width"], 0.036, places=3)

    def test_a_line_with_few_pixels_is_not_sure(self):
        # far lines at low resolution: 5 cm is under MIN_PX5 px across the line
        r = cl.decide(self.obs("far_serv", 0.06, 0.5))
        self.assertEqual((r["far_serv"]["flag"], r["far_serv"]["width"]), ("default", 0.05))

    def test_a_line_with_a_wide_spread_is_not_sure(self):
        o = [("center", "near", w, 5.0) for w in (0.02, 0.08) * 30]
        self.assertEqual(cl.decide(o)["center"]["flag"], "default")

    def test_the_far_line_takes_the_width_of_the_near_line(self):
        r = cl.decide(self.obs("near_base", 0.073, 5.8) + self.obs("far_base", 0.11, 0.3))
        self.assertEqual(r["far_base"]["flag"], "copied")
        self.assertAlmostEqual(r["far_base"]["width"], 0.073, places=3)
        self.assertEqual(r["far_base"]["from"], "near_base")

    def test_the_sure_part_of_a_side_line_decides(self):
        r = cl.decide(self.obs("left_sgl", 0.038, 5.0) + self.obs("left_sgl", 0.015, 3.4, part="far"))
        self.assertEqual(r["left_sgl"]["flag"], "sure")
        self.assertAlmostEqual(r["left_sgl"]["width"], 0.038, places=3)

    def test_no_data_gives_the_defaults(self):
        r = cl.decide([])
        self.assertEqual((r["near_base"]["width"], r["near_base"]["flag"]), (0.10, "default"))
        self.assertEqual((r["left_dbl"]["width"], r["left_dbl"]["flag"]), (0.05, "default"))


if __name__ == "__main__":
    unittest.main()
