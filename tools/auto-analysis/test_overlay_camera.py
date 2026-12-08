"""Tests of the overlay guard for a court window with no camera (A74, E261, detect.flight_camera).
Usage: python -m unittest test_overlay_camera"""
import unittest
import numpy as np
import detect

# Window 0 of the first IMG_0004 court run (E260): a folded model with no camera (as test_no_camera.py).
H_NO_CAM = np.array([[0.0211049569841051, 0.010918108164272978, -23.455816570399147],
                     [0.015728078389093316, -0.10365197503302853, 60.70043708827488],
                     [-0.0013046414039637583, 0.002052141201654422, 1.0]])
# Window 1 of the same run: a model with a camera.
H_CAM = np.array([[-0.020388112686798562, -0.0014043863477343703, 20.75193481306946],
                  [-0.002181937917815294, 0.22608350391380141, -168.34667570601877],
                  [5.581010638732898e-06, -0.004573149131479982, 1.0]])


class FlightCamera(unittest.TestCase):
    def test_a_model_with_no_camera_gives_none(self):
        self.assertIsNone(detect.flight_camera(H_NO_CAM))

    def test_a_model_with_a_camera_gives_the_camera_of_ball_3d(self):
        import ball_3d
        P = detect.flight_camera(H_CAM)
        self.assertEqual(P.shape, (3, 4))
        np.testing.assert_array_equal(P, ball_3d.camera(H_CAM)[0])

    def test_the_curve_of_the_overlay_uses_the_guard(self):
        import inspect
        src = inspect.getsource(detect.write_overlay)
        self.assertIn("flight_camera(H_at(", src)
        self.assertNotIn("ball_3d.camera(", src)


if __name__ == "__main__":
    unittest.main()
