"""Tests of chain.serve_side_name (A86): the serve side of a result row from sideServe (A55).
Usage: python -m unittest test_serve_side_name"""
import unittest
import chain


class ServeSideName(unittest.TestCase):
    def test_near_server(self):
        # the near server faces the far end: right of the center mark is x > 0 (serve_ball.py, E10 side check)
        self.assertEqual(chain.serve_side_name((True, True)), "deuce")
        self.assertEqual(chain.serve_side_name((True, False)), "ad")

    def test_far_server(self):
        # the far server faces the camera: right of the center mark is x < 0
        self.assertEqual(chain.serve_side_name((False, False)), "deuce")
        self.assertEqual(chain.serve_side_name((False, True)), "ad")

    def test_not_known(self):
        self.assertIsNone(chain.serve_side_name(None))

    def test_json_lists(self):
        # a sideServe read back from JSON is a list
        self.assertEqual(chain.serve_side_name([True, True]), "deuce")

    def test_same_sign_as_serve_ball(self):
        # serve_ball.box_margin: the deuce box of a near server is on the receiver's right (x < 0 at the far end),
        # cross court from a near deuce server at x > 0
        import serve_ball
        self.assertGreater(serve_ball.box_margin(-2.0, 3.0, True, "deuce"), 0)
        self.assertLess(serve_ball.box_margin(-2.0, 3.0, True, "ad"), 0)
        self.assertGreater(serve_ball.box_margin(2.0, -3.0, False, "deuce"), 0)


if __name__ == "__main__":
    unittest.main()
