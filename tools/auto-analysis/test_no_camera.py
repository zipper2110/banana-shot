"""Tests of a court window with no camera and of the court fit of a textured picture (A80, M2-I13).
Usage: python -m unittest test_no_camera"""
import types, unittest
from unittest import mock
import numpy as np
import ball_3d
import court_auto
import court_track
import net_events

# Window 0 of the first IMG_0004 court run (E260): a folded model with no camera.
H_NO_CAM = np.array([[0.0211049569841051, 0.010918108164272978, -23.455816570399147],
                     [0.015728078389093316, -0.10365197503302853, 60.70043708827488],
                     [-0.0013046414039637583, 0.002052141201654422, 1.0]])
# Window 1 of the same run: a model with a camera.
H_CAM = np.array([[-0.020388112686798562, -0.0014043863477343703, 20.75193481306946],
                  [-0.002181937917815294, 0.22608350391380141, -168.34667570601877],
                  [5.581010638732898e-06, -0.004573149131479982, 1.0]])


class Camera(unittest.TestCase):
    def test_a_model_with_no_camera_gives_no_camera(self):
        with self.assertRaises(ball_3d.NoCamera):
            ball_3d.camera(H_NO_CAM)
        self.assertTrue(issubclass(ball_3d.NoCamera, ValueError))

    def test_a_model_with_a_camera_is_as_before(self):
        P, f, C = ball_3d.camera(H_CAM)
        self.assertTrue(np.isfinite(f) and np.all(np.isfinite(P)))

    def test_net_plane_of_a_model_with_no_camera(self):
        with self.assertRaises(ball_3d.NoCamera):
            net_events.NetPlane(H_NO_CAM)

    def test_the_court_track_camera_is_the_copy_of_ball_3d(self):
        P1, f1, C1 = court_track.camera(H_CAM)
        P2, f2, C2 = ball_3d.camera(H_CAM)
        np.testing.assert_allclose(P1, P2)
        np.testing.assert_allclose(C1, C2)
        self.assertEqual(f1, f2)
        with self.assertRaises(court_track.NoCamera):
            court_track.camera(H_NO_CAM)
        rng = np.random.default_rng(3)
        for _ in range(20):                                       # the same answer for other models
            H = H_CAM + rng.normal(0, 1, (3, 3)) * np.abs(H_CAM) * 0.2
            try:
                b = ball_3d.camera(H)[0]
            except (ball_3d.NoCamera, np.linalg.LinAlgError):
                b = None
            try:
                c = court_track.camera(H)[0]
            except (court_track.NoCamera, np.linalg.LinAlgError):
                c = None
            self.assertEqual(b is None, c is None)
            if b is not None:
                np.testing.assert_allclose(b, c)

    def test_court_track_does_not_import_ball_3d(self):
        import code_closure, os
        self.assertNotIn("ball_3d.py", [os.path.basename(f) for f in code_closure.files("court_track")])

    def test_court_track_marks_a_window_with_no_camera(self):
        self.assertFalse(court_track.has_camera(court_auto.to_img(H_NO_CAM, court_track.COURT4)))
        self.assertTrue(court_track.has_camera(court_auto.to_img(H_CAM, court_track.COURT4)))


class RunFolder(unittest.TestCase):
    """net_events.run_folder skips the window with no camera and keeps the events of the other windows."""

    def test_the_window_with_no_camera_is_skipped(self):
        src = types.SimpleNamespace(t=np.array([0.0, 59.0]), frame_t=np.arange(0, 60, 1 / 60), dir=None,
                                    rows=lambda a, b: np.zeros((5, 5)), flights=lambda a, b: [],
                                    H=lambda t: H_NO_CAM if t < 30 else H_CAM)
        calls = []

        def fake_events(rows, Hm, flights=(), band=None):
            calls.append(Hm is H_CAM)
            if Hm is H_NO_CAM:
                net_events.NetPlane(Hm)                   # the real error of the first step
            return [{"t": 45.0, "kind": "net"}]

        import tempfile
        src.dir = tempfile.mkdtemp(prefix="nocam_")
        with mock.patch("net_lab.Source", lambda sid: src), mock.patch.object(net_events, "net_events", fake_events):
            path, out = net_events.run_folder("x", step=30.0)
        self.assertEqual(calls, [False, True])
        self.assertEqual([e["t"] for e in out], [45.0])


class NetLab(unittest.TestCase):
    """The check pictures of net_lab (draw, tile) for a window with no camera: no net lines, no error (A78)."""

    def src(self, H):
        f = {"t0": 1.0, "t1": 2.0, "p0": [0.0, -10.0, 1.0], "v0": [0.0, 15.0, 3.0]}
        return types.SimpleNamespace(video="v", sid="x", H=lambda t: H, rows=lambda a, b: [(1.5, 900.0, 600.0, 1.0, 1.0)],
                                     flights=lambda a, b: [f], kinks=lambda a, b: [])

    def test_camera_p(self):
        import net_lab
        self.assertIsNone(net_lab.camera_P(H_NO_CAM))
        self.assertEqual(net_lab.camera_P(H_CAM).shape, (3, 4))

    def test_draw_and_tile(self):
        import net_lab
        black = lambda video, t: np.zeros((1080, 1920, 3), np.uint8)
        with mock.patch.object(net_lab, "frame_at", black):
            no = net_lab.draw(self.src(H_NO_CAM), 0.0, 3.0, crop=(0, 0, 1920, 1080), zoom=0.5)
            yes = net_lab.draw(self.src(H_CAM), 0.0, 3.0, crop=(0, 0, 1920, 1080), zoom=0.5)
            q = {"t": 1.5, "px": (900.0, 600.0)}
            tn, tc = net_lab.tile(self.src(H_NO_CAM), q), net_lab.tile(self.src(H_CAM), q)
        self.assertLess(no.astype(int).sum(), yes.astype(int).sum())         # the net and flight lines are not drawn
        self.assertGreater(no.sum(), 0)                                      # the ball blob is drawn
        self.assertEqual(tn.shape, tc.shape)


class Texture(unittest.TestCase):
    def test_a_lab_picture_keeps_the_default_threshold(self):
        rng = np.random.default_rng(0)
        img = np.full((270, 480, 3), 100, np.uint8)
        img[100:104, :] = 230                                   # one white line on a flat court
        img += rng.integers(0, 4, img.shape, dtype=np.uint8)    # small texture: median top-hat about 2
        self.assertEqual(court_auto.tex_thr(img), 16.0)

    def test_a_textured_picture_gets_a_higher_threshold(self):
        rng = np.random.default_rng(1)
        img = rng.integers(120, 200, (270, 480, 3)).astype(np.uint8)    # light, rough surface (as IMG_0004)
        t = court_auto.tex_thr(img)
        self.assertGreaterEqual(t, court_auto.TEX_MIN)

    def test_the_switch_off_gives_the_default(self):
        img = np.random.default_rng(2).integers(120, 200, (270, 480, 3)).astype(np.uint8)
        with mock.patch.object(court_auto, "TEX_K", 0.0):
            self.assertEqual(court_auto.tex_thr(img), 16.0)

    def test_detect_keeps_the_better_pass(self):
        ok_bad = (H_NO_CAM, 0.43, {"ok": True})
        ok_good = (H_CAM, 0.15, {"ok": True})
        with mock.patch.object(court_auto, "tex_thr", lambda img: 48.0), \
                mock.patch.object(court_auto, "detect1", side_effect=[ok_bad, ok_good]):
            H, cost, info = court_auto.detect(np.zeros((10, 10, 3), np.uint8))
        self.assertIs(H, H_CAM)
        self.assertEqual(info["texThr"], 48.0)
        with mock.patch.object(court_auto, "tex_thr", lambda img: 16.0), \
                mock.patch.object(court_auto, "detect1", side_effect=[ok_bad]) as d1:
            H, cost, info = court_auto.detect(np.zeros((10, 10, 3), np.uint8))
        self.assertIs(H, H_NO_CAM)
        self.assertEqual(d1.call_count, 1)                       # a lab picture: one pass, as before
        not_ok = (H_CAM, 0.10, {"ok": False})
        with mock.patch.object(court_auto, "tex_thr", lambda img: 48.0), \
                mock.patch.object(court_auto, "detect1", side_effect=[ok_bad, not_ok]):
            H, cost, info = court_auto.detect(np.zeros((10, 10, 3), np.uint8))
        self.assertIs(H, H_NO_CAM)                               # an ok result before one that is not ok


if __name__ == "__main__":
    unittest.main()
