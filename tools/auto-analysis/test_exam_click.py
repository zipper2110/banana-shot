"""Tests of the link between the exam and the click page (exam_click.py), with synthetic files only."""
import csv, json, os, tempfile, unittest

import numpy as np

import ball_click as bc
import exam_click as ec
import exam_score as es


class Link(unittest.TestCase):
    def setUp(self):
        self.d = tempfile.mkdtemp()
        work = os.path.join(self.d, "work"); os.makedirs(work)
        np.save(os.path.join(work, "pts.npy"), np.arange(1000) / 60.0)
        M = [dict(id=i + 1, pic=100 + 50 * i, part="inside" if i < 6 else "outside") for i in range(8)]
        json.dump(dict(video="v.mp4", work=work, seed=5, moments=M), open(os.path.join(self.d, "moments.json"), "w"))

    def test_list_has_each_moment_once_with_its_time(self):
        L = ec.make_list(self.d, os.path.join(self.d, "list.json"))
        self.assertEqual(sorted(m["n"] for m in L["moments"]), list(range(1, 9)))
        for m in L["moments"]:
            self.assertAlmostEqual(m["t"], m["frame"] / 60.0, places=5)
            self.assertEqual(m["group"], [m["frame"], m["frame"] + 2, m["frame"] + 4])

    def test_answers_first_counts_and_repeat_measures(self):
        L = ec.make_list(self.d, os.path.join(self.d, "list.json"))
        meta = {"coords": "c", "video": "v", "slots": bc.slots(L["moments"], 2, 1)}
        u = {}
        for s in meta["slots"]:
            n = s["n"]
            if n == 8:
                continue                                                  # no answer: the moment stays open
            e = {"k": s["k"], "state": "ball", "x4k": 2 * (500 + (4 if s["repeat"] else 0)), "y4k": 600} if n <= 5 else \
                {"k": s["k"], "state": {6: "none", 7: "unsure"}[n]}
            u = bc.answer(u, meta, e, "2027-01-02T20:00:%02d" % min(59, 5 * s["k"]))
        json.dump(u, open(os.path.join(self.d, "user.json"), "w"))
        r = ec.make_answers(self.d, os.path.join(self.d, "user.json"), os.path.join(self.d, "a.tsv"))
        self.assertEqual((r["moments"], r["answered"], r["open"]), (8, 7, 1))
        rows = {int(x["id"]): x for x in csv.DictReader(open(os.path.join(self.d, "a.tsv")), delimiter="\t")}
        self.assertEqual((rows[1]["answer"], float(rows[1]["x"]), float(rows[1]["y"])), ("place", 500.0, 300.0))
        self.assertEqual((rows[6]["answer"], rows[7]["answer"]), ("not_in_play", "cannot_see"))
        for q in r["repeats"]:
            if q["first"] == "ball":
                self.assertEqual(q["px1920"], 4.0)
        self.assertEqual(es.place("place", "500", "300", []), dict(state="ball", x=500.0, y=300.0, tol=10.0))


if __name__ == "__main__":
    unittest.main()
