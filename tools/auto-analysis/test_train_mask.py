"""Tests of the training mask without the NONE points (lab.none_steps, lab.train_mask; the user's rule of 2026-12-21:
the points with no winner are not used for training).
Usage: python -m unittest test_train_mask"""
import unittest
from unittest import mock

import numpy as np

import lab


class NoneSteps(unittest.TestCase):
    def test_each_second_that_touches_a_none_point_is_marked(self):
        m = lab.none_steps([(2.5, 4.2, "NONE")], 8)
        self.assertEqual(list(np.flatnonzero(m)), [2, 3, 4])

    def test_points_with_a_winner_are_not_marked(self):
        m = lab.none_steps([(1.0, 3.0, "P1"), (5.0, 6.0, "P2"), (6.5, 7.0, "")], 8)
        self.assertFalse(m.any())

    def test_steps_of_another_rate_and_start(self):
        # steps of 0.25 s from t0 = 10: [10.75, 11.1] touches the steps 3 and 4
        m = lab.none_steps([(10.75, 11.1, "NONE")], 8, step=0.25, t0=10.0)
        self.assertEqual(list(np.flatnonzero(m)), [3, 4])

    def test_a_point_outside_the_steps_is_ignored(self):
        self.assertFalse(lab.none_steps([(20.0, 25.0, "NONE"), (-5.0, -1.0, "NONE")], 8).any())


class TrainMask(unittest.TestCase):
    def test_the_none_seconds_leave_the_span_mask(self):
        pts = [(2.0, 3.5, "P1"), (5.2, 6.0, "NONE")]
        span = np.ones(10, dtype=bool)
        with mock.patch.object(lab, "span_mask", lambda mid: span.copy()), \
                mock.patch.object(lab, "gt_points", lambda mid: pts):
            m = lab.train_mask("x")
        self.assertEqual(list(np.flatnonzero(~m)), [5])

    def test_the_rally_model_trains_with_the_train_mask(self):
        import inspect
        import rally_model
        self.assertIn("lab.train_mask(m)", inspect.getsource(rally_model.train))

    def test_no_training_or_check_in_the_tools_uses_the_plain_span_mask(self):
        # seq_eval.py and train_eval.py train and compute the AUC on this mask; the rule covers both
        import glob, os
        here = os.path.dirname(os.path.abspath(__file__))
        for f in glob.glob(os.path.join(here, "*.py")):
            if os.path.basename(f) in ("lab.py", "test_train_mask.py"):
                continue
            with open(f, encoding="utf-8", errors="replace") as fh:
                self.assertNotIn("lab.span_mask(", fh.read(), os.path.basename(f))


if __name__ == "__main__":
    unittest.main()
