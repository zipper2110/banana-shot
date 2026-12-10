"""Tests of A164 (E360): the Rough model switch rally_model.ROUGH_DELTA.
Usage: python -m unittest test_rough_model"""
import unittest
import rally_model


class RoughModel(unittest.TestCase):
    def test_off_by_default_and_the_name(self):
        self.assertFalse(rally_model.ROUGH_DELTA)
        self.assertEqual(rally_model.rough_name(), "base")
        old, rally_model.ROUGH_DELTA = rally_model.ROUGH_DELTA, True
        try:
            self.assertEqual(rally_model.rough_name(), "basedelta")
        finally:
            rally_model.ROUGH_DELTA = old

    def test_basedelta_is_base_plus_dinodelta_with_no_ball_input(self):
        self.assertEqual(rally_model.MODELS["basedelta"], rally_model.MODELS["base"] + ["dinodelta"])
        self.assertFalse(rally_model.uses_players("basedelta"))
        self.assertEqual(rally_model.input_tag("basedelta"), "")          # no "_h": no wasbf head input

    def test_the_model_files_have_their_own_name(self):
        self.assertNotEqual(rally_model.path("basedelta"), rally_model.path("base"))
        self.assertTrue(rally_model.path("basedelta", "m1015", 2).endswith("rally_basedelta_t2_xm1015_s2.pt"))


if __name__ == "__main__":
    unittest.main()
