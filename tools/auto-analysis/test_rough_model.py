"""Tests of A164 (E380): the Rough model switch rally_model.ROUGH_DELTA.
Usage: python -m unittest test_rough_model"""
import unittest
import rally_model


class RoughModel(unittest.TestCase):
    def test_on_and_the_name(self):
        self.assertTrue(rally_model.ROUGH_DELTA)              # manager decision "A164 result"
        old = rally_model.ROUGH_DELTA
        try:
            rally_model.ROUGH_DELTA = True
            self.assertEqual(rally_model.rough_name(), "basedelta")
            rally_model.ROUGH_DELTA = False
            self.assertEqual(rally_model.rough_name(), "base")
        finally:
            rally_model.ROUGH_DELTA = old

    def test_the_shipped_model_files_exist(self):
        """The full model and the 4 fold models, each with all SEEDS seed files (15 files)."""
        for fold in [None] + rally_model.TRAIN:
            self.assertEqual(rally_model.seeds("basedelta", fold), list(range(rally_model.SEEDS)), fold)

    def test_basedelta_is_base_plus_dinodelta_with_no_ball_input(self):
        self.assertEqual(rally_model.MODELS["basedelta"], rally_model.MODELS["base"] + ["dinodelta"])
        self.assertFalse(rally_model.uses_players("basedelta"))
        self.assertEqual(rally_model.input_tag("basedelta"), "")          # no "_h": no wasbf head input

    def test_the_model_files_have_their_own_name(self):
        self.assertNotEqual(rally_model.path("basedelta"), rally_model.path("base"))
        self.assertTrue(rally_model.path("basedelta", "m1015", 2).endswith("rally_basedelta_t2_xm1015_s2.pt"))


class DetectFallback(unittest.TestCase):
    def test_detect_falls_back_to_base(self):
        """detect.py: with no feat_dinodelta.npy or no basedelta model file, a warning and the base model."""
        import os
        src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "detect.py"), encoding="utf-8").read()
        i = src.index("model_name = rally_model.rough_name()")
        part = src[i:i + 700]
        self.assertIn('not os.path.exists(W("feat_dinodelta.npy"))', part)
        self.assertIn("not os.path.exists(rally_model.path(model_name))", part)
        self.assertEqual(part.count('model_name = "base"'), 2)


if __name__ == "__main__":
    unittest.main()
