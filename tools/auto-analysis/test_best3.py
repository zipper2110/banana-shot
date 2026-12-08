"""Tests of the best of 3 models for a weak court window (A78, court_track.best3, E243).
Usage: python -m unittest test_best3"""
import importlib, os, unittest
from unittest import mock
import numpy as np
import cv2
import court_auto
import court_track
from test_no_camera import H_CAM


def shifted(H, dx, dy=0.0):
    """The model H moved by dx, dy px in the picture."""
    return (np.array([[1, 0, dx], [0, 1, dy], [0, 0, 1]], np.float64) @ np.asarray(H)).tolist()


def dist_map(H, shape=(1080, 1920)):
    """The distance map of a picture with the court lines of H (one px wide) as the only bright thin pixels."""
    mask = np.zeros(shape, np.uint8)
    p = np.round(court_auto.to_img(np.asarray(H, np.float64), court_auto.SAMPLES)).astype(int)
    for (x0, y0), (x1, y1) in zip(p[:-1], p[1:]):
        if abs(x1 - x0) + abs(y1 - y0) < 60:                        # the samples of one line segment
            cv2.line(mask, (x0, y0), (x1, y1), 1, 1)
    return cv2.distanceTransform((1 - mask).astype(np.uint8), cv2.DIST_L2, 3)


def win(t0, H, cost, ok=True):
    return {"t0": t0, "t1": t0 + 60, "H": [list(r) for r in np.asarray(H).tolist()], "cost": cost, "ok": ok,
            "corners": [[t0, 0.0]] * 4}


class Fit(unittest.TestCase):
    def test_the_fit_is_small_for_the_true_model_and_grows_with_a_shift(self):
        dt = dist_map(H_CAM)
        f0, f5 = court_track.best3_fit(dt, H_CAM), court_track.best3_fit(dt, shifted(H_CAM, 0, 5))
        self.assertLess(f0, 0.5)
        self.assertGreater(f5, 2.0)
        self.assertLessEqual(court_track.best3_fit(dt, shifted(H_CAM, 0, 400)), court_track.BEST3_CAP)

    def test_a_model_out_of_the_frame_gets_the_cap(self):
        self.assertEqual(court_track.best3_fit(dist_map(H_CAM), shifted(H_CAM, 5000, 5000)), court_track.BEST3_CAP)


class Rule(unittest.TestCase):
    def track(self, w_model):
        return [win(0, shifted(H_CAM, 0, 6), 0.5), win(60, w_model, 1.6), win(120, shifted(H_CAM, 0, -6), 0.4)]

    def test_a_weak_window_takes_the_model_that_fits_its_pictures(self):
        tr = self.track(shifted(H_CAM, 0, 15))
        tr[0]["H"] = [list(r) for r in np.asarray(H_CAM).tolist()]                 # B is the true model
        before = [dict(w) for w in tr]
        ch = court_track.best3("m", tr, 180, dts_of=lambda t0, t1: [dist_map(H_CAM)] * 2)
        self.assertEqual(ch, [60])
        self.assertEqual(tr[1]["H"], tr[0]["H"])
        self.assertEqual(tr[1]["corners"], tr[0]["corners"])
        self.assertEqual(tr[1]["cost"], 1.6)                                         # the cost stays
        self.assertEqual(tr[1]["best3"]["from"], 0)
        self.assertEqual(set(tr[1]["best3"]["fit"]), {"W", "B", "A"})
        self.assertEqual(tr[0], before[0])                                           # trusted windows stay
        self.assertEqual(tr[2], before[2])

    def test_a_weak_window_keeps_its_model_when_it_fits_best(self):
        tr = self.track(H_CAM)
        h = [list(r) for r in tr[1]["H"]]
        ch = court_track.best3("m", tr, 180, dts_of=lambda t0, t1: [dist_map(H_CAM)])
        self.assertEqual(ch, [])
        self.assertEqual(tr[1]["H"], h)
        self.assertIsNone(tr[1]["best3"]["from"])

    def fake(self, fits):
        """best3_fit from a table: the fit of each picture for the model with this H[0][2]."""
        return mock.patch.object(court_track, "best3_fit", lambda dt, H: fits[round(H[0][2])][dt])

    def margin_track(self):
        tr = [win(0, np.eye(3), 0.5), win(60, np.eye(3), 1.2), win(120, np.eye(3), 0.9)]
        for w, x in zip(tr, (1, 2, 3)):
            w["H"][0][2] = float(x)                                                  # B: 1, W: 2, A: 3
        return tr

    def test_the_margin_and_the_median(self):
        cases = [({1: [1.8] * 3, 2: [2.0] * 3, 3: [5.0] * 3}, None),               # B better by 0.2: keep
                 ({1: [1.6] * 3, 2: [2.0] * 3, 3: [5.0] * 3}, 0),                  # B better by 0.4: B
                 ({1: [1.6] * 3, 2: [2.0] * 3, 3: [1.0] * 3}, 120),                # A is the best
                 ({1: [0.1, 9.0, 9.0], 2: [2.0] * 3, 3: [5.0] * 3}, None)]         # median, not the minimum
        for fits, src in cases:
            tr = self.margin_track()
            with self.fake(fits):
                court_track.best3("m", tr, 180, dts_of=lambda t0, t1: [0, 1, 2])
            self.assertEqual(tr[1]["best3"]["from"], src, fits)
            self.assertEqual(tr[1]["H"][0][2], 2.0 if src is None else {0: 1.0, 120: 3.0}[src])

    def test_only_weak_ok_windows_get_pictures(self):
        tr = self.margin_track()
        tr[1]["ok"] = False                                                          # not ok: not weak
        tr.append(win(180, np.eye(3), 2.5))                                          # weak, with only B
        tr[3]["H"][0][2] = 4.0
        seen = []
        with self.fake({1: [1.0], 3: [0.5], 4: [3.0]}):
            court_track.best3("m", tr, 240, dts_of=lambda t0, t1: seen.append(t0) or [0])
        self.assertEqual(seen, [180])
        self.assertNotIn("best3", tr[1])
        self.assertEqual(tr[3]["best3"]["from"], 120)                                # the trusted window before
        self.assertEqual(set(tr[3]["best3"]["fit"]), {"W", "B"})

    def test_no_trusted_window_or_no_picture_changes_nothing(self):
        tr = [win(0, np.eye(3), 1.5), win(60, np.eye(3), 2.0)]
        self.assertEqual(court_track.best3("m", tr, 120, dts_of=lambda t0, t1: self.fail("no pictures needed")), [])
        tr = self.margin_track()
        self.assertEqual(court_track.best3("m", tr, 180, dts_of=lambda t0, t1: []), [])
        self.assertNotIn("best3", tr[1])


class Switch(unittest.TestCase):
    def test_the_switch(self):
        try:
            with mock.patch.dict(os.environ, {"COURT_BEST3": "0"}):
                self.assertFalse(importlib.reload(court_track).BEST3)
            with mock.patch.dict(os.environ, {}, clear=False):
                os.environ.pop("COURT_BEST3", None)
                self.assertTrue(importlib.reload(court_track).BEST3)
        finally:
            importlib.reload(court_track)


if __name__ == "__main__":
    unittest.main()
