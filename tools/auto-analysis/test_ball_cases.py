"""The reason test "plain background" of ball_cases.py: one real color, and a control that must give a find."""
import unittest
import numpy as np
import ball_cases as C


def tests(**v):
    return [dict(what=w, value=v.get(w.replace("+", "_"), 0), control=0, **({"known": v.get("known", 0.9)} if "background" in w else {})) for w in C.TESTS]


class PlainBackground(unittest.TestCase):
    def test_one_color_that_is_in_the_scene(self):
        x = np.zeros((3, 60, 60, 3), np.float32)
        x[:, :30] = (0.2, 0.6, 0.7)                     # wall above, court below: the median of each channel can be in between
        x[:, 30:] = (0.6, 0.3, 0.2)
        c = C.plain_color(x, [(30, 26), (30, 29), (30, 33)])
        self.assertTrue(np.allclose(c, x[0, 0, 0]) or np.allclose(c, x[0, 59, 0]))

    def test_not_valid_if_the_known_ball_is_not_seen(self):
        t = tests(known=0.1)
        bad = [q["what"] for q in t if not C.valid(q, 0.5)]
        self.assertEqual(bad, [w for w in C.TESTS if "background" in w])
        self.assertTrue(all(C.valid(q, 0.5) for q in tests()))

    def test_a_find_of_the_real_ball_is_an_answer_without_the_known_ball(self):
        self.assertTrue(C.valid(dict(what="background", value=0.8, control=0, known=0.1), 0.5))

    def test_an_old_result_without_the_control_stays_valid(self):
        self.assertTrue(C.valid(dict(what="background", value=0.0, control=0), 0.5))

    def test_no_proof_if_the_background_test_is_not_valid(self):
        self.assertEqual(C.reason(tests(size=0.9), 0.5, 3)["proof"], "proven")
        r = C.reason(tests(size=0.9, known=0.1), 0.5, 3)
        self.assertEqual(r["proof"], "likely")
        self.assertIn("not valid", r["text"])


if __name__ == "__main__":
    unittest.main()
