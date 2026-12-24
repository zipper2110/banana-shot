"""Tests of truth.py: the span match (rule 2) and the count check (rule 3).
Usage: python -m unittest test_truth"""
import json, os, tempfile, unittest
from unittest import mock

import truth
from truth import Point


def pts(*spans, winner="P1", first=1):
    return [Point(n=first + i, id=f"{winner}{i}", start=a, end=b, winner=winner, server=None, side="deuce",
                  near=None, serverNear=None, origin="hand") for i, (a, b) in enumerate(spans)]


def have(*mids):
    return all(os.path.exists(truth._path(m)) for m in mids)


class Match(unittest.TestCase):
    def test_a_find_inside_a_long_point_far_from_the_start_matches(self):
        # the old fault: a serve 9 s after the point start was "no truth point within 6 s of the start"
        pairs, missed, extra = truth.match([109.0], pts((100.0, 130.0)))
        self.assertEqual([(i, q.n) for i, q in pairs], [(0, 1)])
        self.assertEqual((missed, extra), ([], []))

    def test_the_tolerance_is_on_both_sides_of_the_span(self):
        p = pts((100.0, 110.0))
        self.assertTrue(truth.match([99.2], p)[0] and truth.match([110.8], p)[0])
        self.assertFalse(truth.match([98.5], p)[0] or truth.match([111.5], p)[0])
        self.assertTrue(truth.match([98.5], p, tol=2.0)[0])

    def test_one_find_for_each_point_and_duplicates_are_named(self):
        pairs, missed, extra = truth.match([(101.0, 109.0), 105.0, 200.0], pts((100.0, 110.0), (120.0, 130.0)))
        self.assertEqual([(i, q.n) for i, q in pairs], [(0, 1)])
        self.assertEqual([q.n for q in missed], [2])
        self.assertEqual([(i, q.n if q else None) for i, q in extra], [(1, 1), (2, None)])

    def test_the_largest_overlap_wins(self):
        pairs, _, _ = truth.match([(108.0, 124.0)], pts((100.0, 110.0), (111.0, 125.0)))
        self.assertEqual(pairs[0][1].n, 2)

    def test_a_find_on_a_none_mark_is_not_found_and_not_false(self):
        p = pts((100.0, 110.0)) + pts((130.0, 140.0), winner="NONE", first=2)
        r = truth.match([105.0, 135.0, 200.0], p)
        self.assertEqual([(i, q.n) for i, q in r.pairs], [(0, 1)])
        self.assertEqual(r.missed, [])                                  # the NONE mark is no miss
        self.assertEqual([(i, q.n if q else None) for i, q in r.extra], [(2, None)])
        self.assertEqual([(i, q.n) for i, q in r.on_none], [(1, 2)])
        pairs, missed, extra = r                                        # the old 3-value form still works
        self.assertEqual(len(pairs), 1)

    def test_none_marks_can_come_apart_from_the_points(self):
        r = truth.match([135.0], pts((100.0, 110.0)), none_marks=pts((130.0, 140.0), winner="NONE", first=2))
        self.assertEqual(([q.n for _, q in r.on_none], r.extra), ([2], []))

    def test_point_at_takes_the_span_that_holds_the_time(self):
        p = pts((100.0, 110.0), (110.5, 120.0))
        self.assertEqual((truth.point_at(110.1, p).n, truth.point_at(110.4, p).n), (1, 2))
        self.assertIsNone(truth.point_at(300, p))


class Serve(unittest.TestCase):
    def setUp(self):
        self.p = [Point(n=1, id="a", start=100.0, end=120.0, winner="P1", server="P1", side="ad", near="P1",
                        serverNear=True, origin="hand")]

    def test_span_takes_the_hit_time_in_the_span(self):
        self.assertTrue(truth.serve_points(98.5, True, "ad", self.p, "span"))       # 98.5 + 0.8 >= 100 - 1
        self.assertFalse(truth.serve_points(97.5, True, "ad", self.p, "span"))

    def test_spanfs_adds_the_first_serve_with_the_same_side_and_end(self):
        self.assertFalse(truth.serve_points(95.0, True, "ad", self.p, "span"))
        self.assertTrue(truth.serve_points(95.0, True, "ad", self.p, "spanfs"))
        self.assertFalse(truth.serve_points(95.0, True, "deuce", self.p, "spanfs"))
        self.assertFalse(truth.serve_points(95.0, False, "ad", self.p, "spanfs"))
        self.assertFalse(truth.serve_points(87.0, True, "ad", self.p, "spanfs"))    # 13 s before the start

    def test_serve_class_puts_a_toss_in_a_none_span_apart(self):
        nm = pts((60.0, 70.0), winner="NONE", first=9)
        self.assertEqual(truth.serve_class(64.0, True, "ad", self.p + nm)[0], "none_mark")
        self.assertEqual(truth.serve_class(64.0, True, "ad", self.p, nm)[0], "none_mark")
        self.assertEqual(truth.serve_class(64.0, True, "ad", self.p, [])[0], "none")
        self.assertEqual(truth.serve_points(64.0, True, "ad", nm, "span"), [])   # NONE marks are no points

    def test_serve_class_keeps_the_first_serve_apart(self):
        self.assertEqual(truth.serve_class(105.0, True, "ad", self.p)[0], "point")
        self.assertEqual(truth.serve_class(95.0, True, "ad", self.p)[0], "first_serve")
        self.assertEqual(truth.serve_class(95.0, True, "deuce", self.p), ("none", []))


@unittest.skipUnless(have(*truth.EXPECTED), "no lab data")
class Counts(unittest.TestCase):
    def test_load_stops_when_the_truth_has_another_count(self):
        doc = json.load(open(truth._path("m1015"), encoding="utf-8"))
        doc["points"] = doc["points"][:-1]
        doc["count"] -= 1
        with tempfile.TemporaryDirectory() as d, mock.patch.object(truth, "TRUTH_DIR", d):
            json.dump(doc, open(os.path.join(d, "m1015.json"), "w", encoding="utf-8"))
            with self.assertRaises(truth.TruthError):
                truth.load("m1015")

    def test_each_truth_has_the_count_of_its_project(self):
        for mid, n in truth.EXPECTED.items():
            self.assertEqual(len(truth.load(mid, winners_only=False)), n, mid)

    def test_load_gives_only_the_points_with_a_winner(self):
        self.assertEqual(sum(len(truth.load(m)) for m in truth.FIT6), 984)
        self.assertEqual(sum(len(truth.nones(m)) for m in truth.FIT6), 20)
        self.assertTrue(all(p.winner != "NONE" for m in truth.EXPECTED for p in truth.load(m)))
        self.assertEqual([p.n for p in truth.nones("m1220")], [119, 120, 160])

    def test_a_position_in_the_winner_list_is_no_app_number(self):
        pts = truth.load("m1220")
        with self.assertRaises(truth.TruthError):
            pts[118]                                   # app #119 is a NONE mark: pts[118] would be #121
        self.assertEqual(pts.at(118).n, 121)
        self.assertEqual(truth.by_n("m1220")[121], pts.at(118))
        self.assertEqual(truth.by_n("m1220")[119].winner, "NONE")
        self.assertEqual([p.n for p in pts[:2]], [1, 2])          # slices and loops still work
        self.assertEqual(len([p for p in pts]), 157)

    def test_the_list_of_all_points_keeps_position_equal_to_app_number_minus_1(self):
        for mid in truth.EXPECTED:
            allp = truth.load(mid, winners_only=False)
            self.assertTrue(all(allp[i].n == i + 1 for i in range(len(allp))), mid)

    def test_describe_names_the_excluded_none_marks(self):
        self.assertEqual(truth.describe("m1220"),
                         "truth m1220.json: 157 points with a winner; NONE marks excluded 3 (#119, #120, #160)")

    def test_match_finds_the_none_marks_of_the_match_by_itself(self):
        nm = truth.nones("m1220")[0]
        r = truth.match([(nm.start, nm.end)], truth.load("m1220"))
        self.assertEqual(([q.n for _, q in r.on_none], r.extra), ([nm.n], []))

    def test_fit6_and_m1220_counts_of_the_decisions(self):
        self.assertEqual(sum(len(truth.load(m, winners_only=False)) for m in truth.FIT6), 1004)
        self.assertEqual([p.n for p in truth.load("m1220", winners_only=False) if p.origin != "row"],
                         [12, 28, 33, 71, 73, 74, 100, 149, 153, 160])

    def test_m1220_tiebreak_ends_come_from_the_pictures_not_from_the_rule(self):
        # the players did not change ends after 6 points of the tiebreaks: Yana (P2) stays near
        pts = truth.by_n("m1220")
        want = {75: False, 76: True, 77: True, 78: False, 79: False, 158: False, 159: True}
        self.assertEqual({n: pts[n].serverNear for n in want}, want)
        self.assertEqual({pts[n].near for n in want}, {"P2"})
        self.assertEqual(truth.ENDS_OVERRIDE["m1220"], want)
        # S5's grid override of piece A has the same values
        grid = os.path.join(truth.LAB, "ws", "s5", "a_grid", "truth_override.json")
        if os.path.exists(grid):
            with open(grid, encoding="utf-8") as f:
                a = json.load(f)["A"]["serverNear"]
            self.assertEqual({int(k): v for k, v in a.items()}, {n: want[n] for n in range(75, 80)})


if __name__ == "__main__":
    unittest.main()
