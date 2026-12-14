"""Tests of review_to_gt: the label file of a match from a Rough review in label mode (S3, the Rough retrain)."""
import json, os, shutil, tempfile, unittest

import review_to_gt as rg


def project(tmp, points, rallies, rows, declined=(), items=None, complete=True, model="basedelta"):
    """A project folder with edl.json, an import record and its result, declined.json and gaps.json (S2 item 31)."""
    auto = os.path.join(tmp, "autodetect")
    os.makedirs(auto)
    json.dump({"points": points}, open(os.path.join(tmp, "edl.json"), "w"))
    result = {"version": 2, "rallies": [{"start": a, "end": b, "kind": "rally", "prob": 0.9} for a, b in rallies]}
    if model:
        result.update(engine="onnx-rough-1", rallyModel=model)
    json.dump(result, open(os.path.join(auto, "result-20261214-100000.json"), "w"))
    json.dump({"created": "2026-12-14T10:00:00", "resultFile": "result-20261214-100000.json", "settings": {},
               "rows": [{"rally": r, "pointId": p} for r, p in rows]}, open(os.path.join(auto, "import-20261214-100000.json"), "w"))
    json.dump({"version": 1, "points": list(declined)}, open(os.path.join(auto, "declined.json"), "w"))
    json.dump({"version": 1, "rule": "median1.5x>20s+ends;weak>=0.15>=1s",
               "items": items if items is not None else [
                   {"key": "start:|a", "kind": "start", "startMs": 0, "endMs": 10000, "state": "closed", "pointIds": []},
                   {"key": "end:c|", "kind": "end", "startMs": 60000, "endMs": 90000, "state": "closed", "pointIds": []}],
               "complete": complete, "completed": "2026-12-14T11:00:00" if complete else None, "activeMs": 750000,
               "firstOpened": "2026-12-14T10:30:00"}, open(os.path.join(auto, "gaps.json"), "w"))


def auto_point(pid, a, b):
    return {"id": pid, "startMs": a, "endMs": b, "auto": {"kind": "RALLY", "checked": True}}


class Export(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp()

    def tearDown(self):
        shutil.rmtree(self.tmp)

    def test_points_bounds_negatives_and_span(self):
        project(self.tmp,
                [auto_point("a", 10000, 20000), auto_point("b", 31000, 40000), {"id": "c", "startMs": 50000, "endMs": 55000}],
                rallies=[(10.0, 20.0), (30.0, 40.0), (44.0, 47.0)], rows=[(0, "a"), (1, "b"), (2, "x")],
                declined=[{"pointId": "x", "pointStartMs": 44000, "pointEndMs": 47000, "reason": "fault"},
                          {"pointId": "y", "pointStartMs": 70000, "pointEndMs": 75000}])
        g = rg.build(self.tmp)
        self.assertEqual([(p["id"], p["startMs"], p["endMs"], p["bounds"]) for p in g["points"]],
                         [("a", 10000, 20000, "auto"), ("b", 31000, 40000, "edited"), ("c", 50000, 55000, "added")])
        self.assertTrue(all(p["outcome"] == "UNKNOWN" for p in g["points"]))
        self.assertEqual(g["negatives"], [{"startMs": 44000, "endMs": 47000, "reason": "fault", "by": "user"},
                                          {"startMs": 70000, "endMs": 75000, "reason": "other", "by": "user"}])
        self.assertEqual(g["span"], [0, 90000])
        self.assertEqual((g["source"], g["model"], g["reviewMinutes"]), ("review", "onnx-rough-1:basedelta", 12.5))

    def test_a_rule_row_is_a_negative_only_when_the_user_confirmed_it(self):
        project(self.tmp, [auto_point("a", 10000, 20000)], [(10.0, 20.0)], [(0, "a")],
                declined=[{"pointId": "r1", "pointStartMs": 30000, "pointEndMs": 35000, "reason": "fault", "removedBy": "rule",
                           "kept": True},
                          {"pointId": "r2", "pointStartMs": 40000, "pointEndMs": 45000, "reason": "fault", "removedBy": "rule"}])
        self.assertEqual(rg.build(self.tmp)["negatives"], [{"startMs": 30000, "endMs": 35000, "reason": "fault", "by": "rule"}])

    def test_a_candidate_is_a_negative_only_when_the_user_said_not_a_point(self):
        project(self.tmp, [auto_point("a", 10000, 20000), {"id": "p", "startMs": 30000, "endMs": 34000}], [(10.0, 20.0)],
                [(0, "a")],
                declined=[{"pointId": "c1", "pointStartMs": 30000, "pointEndMs": 34000, "reason": "candidate", "removedBy": "rule",
                           "kept": True, "addedId": "p"},
                          {"pointId": "c2", "pointStartMs": 50000, "pointEndMs": 54000, "reason": "candidate", "removedBy": "rule",
                           "kept": True}])
        self.assertEqual(rg.build(self.tmp)["negatives"], [{"startMs": 50000, "endMs": 54000, "reason": "candidate", "by": "rule"}])

    def test_a_candidate_negative_is_cut_one_second_from_each_point(self):
        project(self.tmp, [auto_point("a", 10000, 20000), auto_point("b", 26000, 30000)], [(10.0, 20.0), (26.0, 30.0)],
                [(0, "a"), (1, "b")],
                declined=[{"pointId": "c1", "pointStartMs": 18000, "pointEndMs": 34000, "reason": "candidate", "removedBy": "rule",
                           "kept": True},
                          {"pointId": "c2", "pointStartMs": 9500, "pointEndMs": 20500, "reason": "candidate", "removedBy": "rule",
                           "kept": True},
                          {"pointId": "f1", "pointStartMs": 19000, "pointEndMs": 23000, "reason": "fault"}])
        self.assertEqual(rg.build(self.tmp)["negatives"], [
            {"startMs": 19000, "endMs": 23000, "reason": "fault", "by": "user"},          # not a candidate: not cut
            {"startMs": 21000, "endMs": 25000, "reason": "candidate", "by": "rule"},
            {"startMs": 31000, "endMs": 34000, "reason": "candidate", "by": "rule"}])     # c2 is all within 1 s of a point

    def test_a_gap_item_is_never_a_negative(self):
        project(self.tmp, [auto_point("a", 10000, 20000), {"id": "g", "startMs": 30000, "endMs": 34000}], [(10.0, 20.0)],
                [(0, "a")],
                declined=[{"pointId": "gap1", "pointStartMs": 20000, "pointEndMs": 50000, "reason": "gap", "removedBy": "rule",
                           "kept": True, "addedId": "g"},
                          {"pointId": "gap2", "pointStartMs": 60000, "pointEndMs": 80000, "reason": "gap", "removedBy": "rule",
                           "kept": True},
                          {"pointId": "gap3", "pointStartMs": 82000, "pointEndMs": 88000, "reason": "gap", "removedBy": "rule"}])
        self.assertEqual(rg.build(self.tmp)["negatives"], [])

    def test_not_complete_is_refused(self):
        project(self.tmp, [auto_point("a", 10000, 20000)], [(10.0, 20.0)], [(0, "a")], complete=False)
        with self.assertRaisesRegex(rg.NotReady, "not complete"):
            rg.build(self.tmp)

    def test_an_old_open_item_is_kept_and_an_unchecked_point_is_refused(self):
        project(self.tmp, [auto_point("a", 10000, 20000)], [(10.0, 20.0)], [(0, "a")],
                items=[{"key": "long:a|b", "kind": "long", "startMs": 20000, "endMs": 50000, "state": "open", "pointIds": []}])
        self.assertEqual(rg.build(self.tmp)["checked"][0]["state"], "open")     # "complete" covers the current items
        shutil.rmtree(self.tmp)
        os.makedirs(self.tmp)
        p = auto_point("a", 10000, 20000)
        p["auto"]["checked"] = False
        project(self.tmp, [p], [(10.0, 20.0)], [(0, "a")])
        with self.assertRaisesRegex(rg.NotReady, "1 automatic point"):
            rg.build(self.tmp)

    def test_no_model_hash_is_refused_unless_allowed(self):
        project(self.tmp, [auto_point("a", 10000, 20000)], [(10.0, 20.0)], [(0, "a")], model=None)
        with self.assertRaisesRegex(rg.NotReady, "model"):
            rg.build(self.tmp)
        self.assertIsNone(rg.build(self.tmp, allow_no_model=True)["model"])

    def test_the_model_hash_comes_first(self):
        project(self.tmp, [auto_point("a", 10000, 20000)], [(10.0, 20.0)], [(0, "a")])
        res = os.path.join(self.tmp, "autodetect", "result-20261214-100000.json")
        r = json.load(open(res))
        r["model"] = "0123456789ab"
        json.dump(r, open(res, "w"))
        self.assertEqual(rg.build(self.tmp)["model"], "0123456789ab")

    def test_the_points_keep_the_lab_format(self):
        project(self.tmp, [auto_point("b", 31000, 40000), auto_point("a", 10000, 20000)],
                [(10.0, 20.0), (30.0, 40.0)], [(0, "a"), (1, "b")])
        g = rg.build(self.tmp)
        self.assertEqual([p["id"] for p in g["points"]], ["a", "b"])            # time order, as prep.write_gt
        for p in g["points"]:
            self.assertTrue({"id", "startMs", "endMs", "outcome"} <= set(p))

    def test_write_keeps_a_hand_label_file(self):
        out = os.path.join(self.tmp, "data")
        os.makedirs(out)
        json.dump({"points": []}, open(os.path.join(out, "gt.json"), "w"))     # an old full manual label file
        with self.assertRaisesRegex(rg.NotReady, "not from a review"):
            rg.write(out, {"points": [], "source": "review"})
        json.dump({"points": [], "source": "review"}, open(os.path.join(out, "gt.json"), "w"))
        rg.write(out, {"points": [{"id": "a"}], "source": "review"})           # a review file can be written again
        self.assertEqual(json.load(open(os.path.join(out, "gt.json")))["points"], [{"id": "a"}])


if __name__ == "__main__":
    unittest.main()
