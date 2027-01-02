"""Tests of the ball case page (ball_case_page.py): the cases in the format of the case library, the join of the model
results, the table of conditions and the review file. Usage: python -m unittest test_ball_case_page"""
import json, os, shutil, tempfile, unittest
import ball_case_page as page


def save(obj, path):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(obj, f)


def pic(frame, role="judged", truth=(100.0, 200.0), tags=(), looks=()):
    return {"frame": frame, "t": frame / 60, "file": f"p{frame}.png", "role": role,
            "truth": None if truth is None else {"x": truth[0], "y": truth[1]}, "seen": "yes", "tags": list(tags),
            "lookalikes": [{"what": w, "x": 1, "y": 2} for w in looks]}


class CasePage(unittest.TestCase):
    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="cases_")
        self.addCleanup(shutil.rmtree, self.root, True)

    def case(self, cid, pictures, results=None, **more):
        d = os.path.join(self.root, cid)
        os.makedirs(os.path.join(d, "results"))
        save(dict(id=cid, title=cid, match="A", pictures=pictures, **more), os.path.join(d, "case.json"))
        for m, rows in (results or {}).items():
            save({"model": m, "name": m, "summary": "s", "pictures": rows}, os.path.join(d, "results", m + ".json"))

    def test_judged_pictures_get_the_context_pictures_before_and_after(self):
        self.case("a", [pic(9, "context"), pic(10, tags=["racket"]), pic(11, "context")])
        cases, _ = page.read_root(self.root)
        p = cases[0]["pictures"]
        self.assertEqual([x["frame"] for x in p], [10])
        self.assertEqual((p[0]["before"], p[0]["after"]), ("p9.png", "p11.png"))

    def test_results_join_by_frame_and_count_seen_missed_and_false_finds(self):
        self.case("a", [pic(10), pic(11), pic(12, truth=None)], {
            "today": [{"frame": 10, "find": {"x": 103, "y": 204, "value": 0.9}},          # 5 px away: seen
                      {"frame": 11, "find": {"x": 130, "y": 200, "value": 0.8}},          # 30 px away: not seen
                      {"frame": 12, "find": {"x": 5, "y": 5, "value": 0.4}}]})            # no ball: a false find
        cases, models = page.read_root(self.root)
        c = cases[0]
        self.assertEqual([p["res"]["today"]["state"] for p in c["pictures"]], ["seen", "missed", "false"])
        self.assertEqual(c["models"]["today"], {"summary": "s", "seen": 1, "of": 2, "false": 1, "echo": 0, "kinds": {"other": 1}})
        self.assertEqual(models, [{"model": "today", "name": "today"}])

    def test_a_find_on_another_ball_is_not_wrong(self):
        lying = [{"x": 500.0, "y": 500.0, "what": "a ball on the ground"}]
        self.case("a", [dict(pic(10, truth=None), otherBalls=lying), dict(pic(11), otherBalls=lying)], {
            "today": [{"frame": 10, "find": {"x": 505, "y": 503, "value": 0.7}},
                      {"frame": 11, "find": {"x": 100, "y": 200, "value": 0.9}, "seen": True,
                       "falseFinds": [{"x": 498, "y": 502, "value": 0.6}, {"x": 900, "y": 900, "value": 0.55}]}]})
        cases, _ = page.read_root(self.root)
        a, b = (p["res"]["today"] for p in cases[0]["pictures"])
        self.assertEqual(a["state"], "other")
        self.assertEqual((len(b["falseFinds"]), len(b["otherFinds"])), (1, 1))
        self.assertEqual(cases[0]["models"]["today"]["false"], 1)        # only the find at 900, 900 is wrong

    def test_the_other_finds_of_the_result_are_not_wrong(self):
        # The model result marks a find on another real ball (otherFinds); the case does not list that ball.
        self.case("a", [pic(10, truth=None), pic(11)], {
            "today": [{"frame": 10, "find": {"x": 700, "y": 300, "value": 0.7}, "otherFinds": [{"x": 700, "y": 300, "value": 0.7}],
                       "otherBallsKnown": False},
                      {"frame": 11, "find": {"x": 100, "y": 200, "value": 0.9}, "seen": True, "seenWithin": 6.0,
                       "falseFinds": [{"x": 900, "y": 900, "value": 0.55}], "otherFinds": [{"x": 40, "y": 40, "value": 0.6}]}]})
        cases, _ = page.read_root(self.root)
        a, b = (p["res"]["today"] for p in cases[0]["pictures"])
        self.assertEqual((a["state"], a["otherBallsKnown"], a["otherFinds"]), ("other", False, []))
        self.assertEqual((len(b["falseFinds"]), len(b["otherFinds"]), b["seenWithin"]), (1, 1, 6.0))
        self.assertEqual(cases[0]["models"]["today"]["false"], 1)        # only the find at 900, 900 is wrong

    def test_a_hidden_ball_counts_neither_as_seen_nor_missed_nor_no_ball(self):
        hid = dict(pic(11, truth=None), truthSource="hidden behind the body of the player")
        self.case("a", [pic(10), hid], {"today": [{"frame": 10, "find": {"x": 100, "y": 200, "value": 0.9}, "seen": True},
                                                  {"frame": 11, "find": {"x": 5, "y": 5, "value": 0.8},
                                                   "falseFinds": [{"x": 5, "y": 5, "value": 0.8}]}]})
        cases, _ = page.read_root(self.root)
        c = cases[0]
        self.assertEqual([p["res"]["today"]["state"] for p in c["pictures"]], ["seen", "hidden"])
        self.assertEqual((c["pictures"][1]["hidden"], c["pictures"][0]["hidden"]), (True, False))
        self.assertEqual(c["models"]["today"], {"summary": "s", "seen": 1, "of": 1, "false": 0, "echo": 0, "kinds": {}})

    def test_a_result_with_other_frames_than_the_case_is_old(self):
        self.case("a", [pic(10), pic(12)], {"today": [{"frame": 10, "find": None}, {"frame": 11, "find": None}],
                                            "new": [{"frame": 10, "find": None}, {"frame": 12, "find": None}]})
        cases, _ = page.read_root(self.root)
        self.assertEqual((cases[0]["models"]["today"].get("old"), cases[0]["models"]["new"].get("old")), (True, None))

    def test_case_state_decides_old_and_the_fold_is_judged(self):
        pics = [pic(10), pic(12)]
        self.case("a", pics, {"today": [{"frame": 10, "find": None}, {"frame": 12, "find": None}],
                              "new": [{"frame": 10, "find": None}, {"frame": 12, "find": None}]})
        with open(os.path.join(self.root, "a", "case.json"), encoding="utf-8") as o:
            raw = json.load(o)["pictures"]
        for m, st in (("today", page.used(raw)), ("new", "000000000000")):
            f = os.path.join(self.root, "a", "results", m + ".json")
            with open(f, encoding="utf-8") as o:
                r = json.load(o)
            r["caseState"] = st
            r["fold"] = [{"frame": 10, "find": {"x": 100, "y": 200, "value": 0.9}, "seen": True}, {"frame": 12, "find": None}]
            with open(f, "w", encoding="utf-8") as o:
                json.dump(r, o)
        cases, _ = page.read_root(self.root)
        c = cases[0]
        self.assertEqual((c["models"]["today"].get("old"), c["models"]["new"].get("old")), (None, True))
        self.assertEqual(c["models"]["today"]["fold"], {"seen": 1, "of": 2})
        self.assertEqual([p["res"]["today"]["fold"] for p in c["pictures"]], ["seen", "missed"])

    def test_an_empty_result_is_not_run_yet(self):
        self.case("a", [pic(10)], {"today": []})
        cases, _ = page.read_root(self.root)
        self.assertTrue(cases[0]["models"]["today"]["notRun"])

    def test_conditions_use_the_case_lists_and_the_tags_of_the_pictures(self):
        self.case("a", [pic(10, tags=("racket",)), pic(12)], conditions={"light": "sun, hard shadows"})
        self.case("b", [pic(10, tags=("racket", "blur"))], conditions={"light": "sun, hard shadows"})
        rows = [{"condition": "light", "value": "sun with hard shadows", "cases": ["a", "b", "gone"]},
                {"condition": "around the ball", "value": "racket"},
                {"condition": "around the ball", "value": "free (no tag)"},
                {"condition": "around the ball", "value": "clutter (chairs, bags)"}]
        with open(os.path.join(self.root, "conditions.json"), "w", encoding="utf-8") as o:
            json.dump(rows, o)
        cases, _ = page.read_root(self.root)
        got = {r["value"]: (r["cases"], r["ids"], r["few"]) for r in page.conditions(self.root, cases)}
        self.assertEqual(got["sun with hard shadows"], (2, ["a", "b"], True))
        self.assertEqual(got["racket"], (2, ["a", "b"], True))
        self.assertEqual(got["free (no tag)"], (1, ["a"], True))
        self.assertEqual(got["clutter (chairs, bags)"], (0, [], False))

    def test_the_zoom_cut_puts_the_place_in_the_middle(self):
        import numpy as np
        im = np.zeros((2160, 3840, 3), np.uint8)
        im[1000:1004, 2000:2004] = 255                  # a spot at x 1001, y 501 of 1920 x 1080
        z = page.zoom_cut(im, 1001.0, 501.0)
        ys, xs = np.nonzero(z[:, :, 0] > 128)
        self.assertEqual(z.shape, (520, 520, 3))
        self.assertAlmostEqual(xs.mean(), 259.5, delta=1.0)
        self.assertAlmostEqual(ys.mean(), 259.5, delta=1.0)
        self.assertEqual(int(page.zoom_cut(im, 5.0, 5.0)[0, 0, 0]), 0)      # outside the picture: black

    def test_the_frequency_table_counts_the_moments_of_each_tag(self):
        os.makedirs(os.path.join(self.root, "freq"))
        save([{"match": "A", "tags": ["racket", "blur"], "today": True, "K1": False},
              {"match": "B", "tags": ["racket"], "today": False, "K1": True},
              {"match": "A", "tags": [], "today": True, "K1": True}], os.path.join(self.root, "freq", "tagged.json"))
        f = page.frequency(os.path.join(self.root, "ball"))
        self.assertEqual((f["moments"], f["matches"]), (3, ["A", "B"]))
        self.assertEqual([(r["tag"], r["n"], r["today"], r["new"]) for r in f["rows"]],
                         [("racket", 2, 1, 1), ("blur", 1, 1, 0), ("no tag", 1, 1, 1), ("all", 3, 2, 2)])
        self.assertIsNone(page.frequency(os.path.join(self.root, "nothing", "ball")))

    def test_the_find_of_a_picture_with_no_ball_is_one_false_find(self):
        self.case("a", [pic(10, truth=None)], {"today": [{"frame": 10, "find": {"x": 5, "y": 5, "value": 0.8}, "seen": False,
                                                         "falseFinds": [{"x": 5, "y": 5, "value": 0.8}, {"x": 9, "y": 9, "value": 0.6}]}]})
        cases, _ = page.read_root(self.root)
        self.assertEqual(cases[0]["models"]["today"]["false"], 2)

    def test_the_seen_of_the_result_wins_over_the_distance(self):
        self.case("a", [pic(10)], {"today": [{"frame": 10, "find": {"x": 115, "y": 200, "value": 0.9}, "seen": True}]})
        cases, _ = page.read_root(self.root)
        self.assertEqual(cases[0]["pictures"][0]["res"]["today"]["state"], "seen")

    def test_a_result_by_time_joins_a_picture_with_a_frame(self):
        self.case("a", [pic(60)], {"k1": [{"t": 1.0, "find": None}]})
        cases, _ = page.read_root(self.root)
        self.assertEqual(cases[0]["pictures"][0]["res"]["k1"]["state"], "missed")

    def test_the_table_of_conditions_counts_the_cases_and_keeps_the_gaps(self):
        self.case("a", [pic(1)], conditions={"light": "sun"})
        self.case("b", [pic(1)], conditions={"light": "sun"})
        cases, _ = page.read_root(self.root)
        self.assertEqual(page.conditions(self.root, cases), [{"condition": "light", "value": "sun", "videos": ["A"], "ids": ["a", "b"], "cases": 2, "few": True}])
        save([{"condition": "light", "value": "evening lamps", "videos": []}], os.path.join(self.root, "conditions.json"))
        self.assertEqual(page.conditions(self.root, cases)[0]["cases"], 0)

    def test_the_review_keeps_tag_changes_apart_from_the_case(self):
        r = page.review_update({}, {"case": "a", "t": 1.5, "tag": "shadow", "op": "add"}, "now")
        r = page.review_update(r, {"case": "a", "t": 1.5, "tag": "racket", "op": "remove"}, "now")
        self.assertEqual(r["cases"]["a"]["tags"]["1.5000"], {"add": ["shadow"], "remove": ["racket"]})
        r = page.review_update(r, {"case": "a", "t": 1.5, "tag": "racket", "op": "clear"}, "now")
        self.assertEqual(r["cases"]["a"]["tags"]["1.5000"]["remove"], [])
        r = page.review_update(r, {"case": "a", "comment": "c", "descriptionWrong": True}, "now")
        self.assertEqual((r["cases"]["a"]["comment"], r["cases"]["a"]["descriptionWrong"]), ("c", True))
        r = page.review_update(r, {"own": {"match": "A", "time": "1:00", "text": "x"}}, "now")
        self.assertEqual(r["own"][0]["text"], "x")

    def test_only_pictures_of_a_case_folder_are_served(self):
        self.case("a", [pic(1)])
        save("x", os.path.join(self.root, "a", "p1.png"))
        self.assertTrue(page.safe(self.root, "a/p1.png"))
        for bad in ("a/case.json", "../x/p1.png", "a/../../p1.png", "review.json"):
            self.assertIsNone(page.safe(self.root, bad), bad)


if __name__ == "__main__":
    unittest.main()
