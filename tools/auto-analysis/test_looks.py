"""Tests of looks.py (A115).
Usage: python -m unittest test_looks"""
import unittest
import looks

VIEW = {"second": 1500, "picture": 1490, "near": [800.0, 500.0, 1000.0, 1000.0], "far": [900.0, 300.0, 950.0, 400.0]}


def rally(start, look, view=None, p1_near=True):
    r = {"start": start, "end": start + 8, "look": look, "p1Near": p1_near}
    if view:
        r["view"] = view
    return r


class Looks(unittest.TestCase):
    def test_the_index_of_each_rally_counts_the_breaks_before_it(self):
        self.assertEqual([0, 0, 1, 1, 2], looks.index(5, [(2, -0.3), (4, 0.1)]))
        self.assertEqual([0, 0, 0], looks.index(3, []))

    def test_two_looks_give_two_segments_with_the_view_of_the_first_rally_that_has_one(self):
        rallies = [rally(10, 0, VIEW), rally(30, 0), rally(1490, 1), rally(1530, 1, dict(VIEW, second=1531)),
                   rally(1560, 1, VIEW)]
        rallies[2]["p1Near"] = None                       # no end: the app cannot ask about it
        rallies[2]["view"] = VIEW
        out = looks.segments(rallies, 3600)
        self.assertEqual([(0.0, 1490.0), (1490.0, 3600.0)], [(s["start"], s["end"]) for s in out])
        self.assertEqual(1500, out[0]["view"]["second"])
        self.assertEqual(1531, out[1]["view"]["second"])

    def test_one_look_or_an_old_chain_gives_no_list(self):
        self.assertEqual([], looks.segments([rally(10, 0), rally(30, 0)], 600))
        self.assertEqual([], looks.segments([{"start": 10, "end": 20}], 600))

    def test_a_look_with_no_view_has_none(self):
        out = looks.segments([rally(10, 0), rally(400, 1)], 600)
        self.assertEqual([None, None], [s["view"] for s in out])


if __name__ == "__main__":
    unittest.main()
