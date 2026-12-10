"""case_lib.index keeps the "ending" of the points of an existing manifest row (the manager, 2026-12-10): the ending is
part of the row hash of the label page, so a winner fix in the truth must not make the user's saved marks stale.
Usage: python -m unittest test_case_lib_index"""
import unittest
import case_lib


def row(fid, t0, *points):
    return {"id": fid, "t0": t0, "points": [{"id": p, "startMs": 1000, "endMs": 2000, "ending": e} for p, e in points]}


class KeepEndings(unittest.TestCase):
    def test_an_existing_row_keeps_its_ending(self):
        new = [row("s006", 4476.3, ("a", "P2"), ("b", "P2"))]
        old = [row("s006", 4476.3, ("a", "P1"), ("b", "P1"))]
        got = case_lib.keep_endings(new, old)
        self.assertEqual([p["ending"] for p in got[0]["points"]], ["P1", "P1"])

    def test_a_new_row_a_new_point_or_a_new_cut_takes_the_truth(self):
        old = [row("s006", 4476.3, ("a", "P1"))]
        self.assertEqual(case_lib.keep_endings([row("s007", 10.0, ("a", "P2"))], old)[0]["points"][0]["ending"], "P2")
        got = case_lib.keep_endings([row("s006", 4476.3, ("a", "P2"), ("c", "P2"))], old)[0]["points"]
        self.assertEqual([p["ending"] for p in got], ["P1", "P2"])
        self.assertEqual(case_lib.keep_endings([row("s006", 4470.0, ("a", "P2"))], old)[0]["points"][0]["ending"], "P2")


if __name__ == "__main__":
    unittest.main()
