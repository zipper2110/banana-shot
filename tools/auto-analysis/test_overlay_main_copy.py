"""The overlay step as the app runs it: detect.py is the main script and the settings have a match range.
Usage: python -m unittest test_overlay_main_copy

Python runs the main script as the module "__main__". Then "import detect" in another module (ball_links, for
example) gives a second copy of detect.py with the values of its first lines: no match range (RANGE is None). So a
step that asks that copy for the ball file gets the file of the full video, which is not there in a run with a range
(the fault of the flight-end places, 2027-01-02: the app showed "No overlay data").
This test makes such a main copy of detect.py, sets the range in it as main() does, and runs write_overlay with the
flight-end places on (FIT_EDGE). Each ball file that the step opens must be the file of the range.
"""
import importlib.util, json, os, shutil, tempfile, unittest
import numpy as np
import ball_coverage, ball_full, detect, lab

HERE = os.path.dirname(os.path.abspath(__file__))
# A court model with a camera (window 1 of the first IMG_0004 court run, as test_overlay_camera.py).
H_CAM = [[-0.020388112686798562, -0.0014043863477343703, 20.75193481306946],
         [-0.002181937917815294, 0.22608350391380141, -168.34667570601877],
         [5.581010638732898e-06, -0.004573149131479982, 1.0]]
N, RANGE = 300, (100, 200)                           # the seconds of the video, the match range of the settings


def main_copy():
    """A copy of detect.py as Python makes it for the main script (a module that is not sys.modules["detect"])."""
    spec = importlib.util.spec_from_file_location("detect_as_main", os.path.join(HERE, "detect.py"))
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    return m


class OverlayOfTheMainScript(unittest.TestCase):
    def setUp(self):
        self.work = tempfile.mkdtemp(prefix="ovmain_")
        self.addCleanup(shutil.rmtree, self.work, True)
        json.dump([{"t0": 0, "t1": N, "H": H_CAM}], open(os.path.join(self.work, "court_track.json"), "w"))
        rows = np.array([[k, 900.0 + k, 500.0, 0, 0.9, 0] for k in range(0, 600, 60)], float)
        np.save(lab.blob_file(self.work, RANGE[0], RANGE[1] - RANGE[0]), rows)      # only the ball file of the range
        self.opened = []

        def stage_rows(work, blobs):                  # the finds of the flight-end step: none, only the file name counts
            self.opened.append(os.path.basename(blobs))
            return np.zeros((0, 6)), np.zeros(0), None, None, np.zeros(0, bool)
        self.patch(ball_coverage, "stage_rows", stage_rows)
        self.patch(ball_full, "clock", lambda mid, start: start + np.arange(RANGE[1] * 60) / 60.0)
        self.patch(detect, "RANGE", None)             # the imported copy: no range, as in the run of the app

    def patch(self, mod, name, value):
        old = getattr(mod, name)
        setattr(mod, name, value)
        self.addCleanup(setattr, mod, name, old)

    def test_the_flight_end_step_opens_the_ball_file_of_the_range(self):
        m = main_copy()
        self.assertIsNot(m, detect)
        m.RANGE = m.match_range(list(RANGE), N)       # as main() sets it
        m.FIT_EDGE = True
        m.write_overlay(self.work, N, {"flights": [], "events": [], "start": RANGE[0]}, [], [])
        ov = json.load(open(os.path.join(self.work, "overlay.json")))
        self.assertEqual(len(ov["ballOther"]), 10)    # the main step read the ball file of the range
        want = os.path.basename(lab.blob_file(self.work, RANGE[0], RANGE[1] - RANGE[0]))
        self.assertEqual(self.opened, [want], "a step of the overlay asked the imported copy of detect.py for the "
                                              "ball file, and got the file of the full video")


if __name__ == "__main__":
    unittest.main()
