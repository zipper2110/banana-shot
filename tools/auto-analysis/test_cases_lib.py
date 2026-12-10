"""A162: the labeled test library (cases.py). The case form, the converter of hard cases, the cases from the user's
point marks, the stale rule, the waiting check types and the baseline. Fake rows and fake marks; CPU only, seconds."""
import json, os, shutil, tempfile, unittest
from unittest import mock

import cases
import hard_cases


def case(**kw):
    c = {"format": "case/1", "id": "T1", "level": "unit", "kind": "winner", "tags": [], "video": "m1020",
         "range": {"eval": [10.0, 20.0], "run": [0.0, 25.0]}, "fragment": None,
         "labels": [{"source": "test", "labeler": "user"}], "expect": {"seen": [], "judge": {}},
         "checks": [{"type": "row", "start": 10.0, "end": 20.0, "nearWins": True}], "baseline": ["pass"],
         "status": "regression", "found": "test"}
    c.update(kw)
    return c


ROW = {"start": 10.5, "end": 19.0, "winner": "P1", "pNearWins": 0.9, "p1Near": True}
HC = {"labBench": "", "videos": {"m1020": {"kind": "lab"}, "app1": {"kind": "app", "output": "x"}}}


class CaseLibTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp)

    def test_the_form_check(self):
        cases.check_form(case())
        for bad in (dict(format="case/0"), dict(level="big"), dict(range={"eval": [5, 1], "run": [0, 9]}),
                    dict(baseline=["pass", "pass"]), dict(checks=[{"type": "guess"}]), dict(labels=[])):
            with self.assertRaises(ValueError, msg=str(bad)):
                cases.check_form(case(**bad))
        cases.check_form(case(labels=[], status="candidate", baseline=[None]))   # a candidate has no labels yet

    def test_write_and_load_with_the_guards(self):
        cases.write_case(case(), self.tmp)
        cases.write_case(case(id="T2", kind="control"), self.tmp)
        with mock.patch.object(hard_cases, "held_out", return_value={"m1113"}):
            self.assertEqual([c["id"] for c in cases.load_all(self.tmp)], ["T1", "T2"])
            self.assertEqual([c["id"] for c in cases.load_all(self.tmp, kind="control")], ["T2"])
            cases.write_case(case(id="T3", video="m1113"), self.tmp)
            with self.assertRaisesRegex(ValueError, "held-out"):
                cases.load_all(self.tmp)
            os.remove(os.path.join(self.tmp, "winner", "T3.json"))
            cases.write_case(case(id="T1", kind="other"), self.tmp)
            with self.assertRaisesRegex(ValueError, "twice"):
                cases.load_all(self.tmp)

    def test_the_converter_keeps_the_check_and_gives_a_kind(self):
        h = {"id": "HC99", "video": "app1", "t": [100.0, 110.0], "issue": "A90 winner (review)", "wrong": "w",
             "expected": "e", "source": "the user's review", "check": {"type": "row", "start": 100.0, "end": 110.0,
                                                                     "nearWins": False}, "baseline": "fail"}
        c = cases.check_form(cases.from_hard(h))
        self.assertEqual((c["kind"], c["status"], c["baseline"]), ("winner", "open", ["fail"]))
        self.assertEqual(c["checks"], [h["check"]])
        self.assertEqual(c["range"], {"eval": [100.0, 110.0], "run": [85.0, 115.0]})
        for chk, kind in (({"type": "no_row", "from": 1, "to": 2}, "false-row"), ({"type": "fault", "start": 1, "end": 2}, "serve-fault"),
                          ({"type": "shot", "near": True, "start": 1, "end": 2}, "missed-shot"),
                          ({"type": "row", "start": 1, "end": 2}, "missed-point")):
            self.assertEqual(cases.hard_kind(dict(h, check=chk)), kind)
        self.assertEqual(cases.hard_kind(dict(h, issue="A90 control (review)")), "control")

    def test_a_case_from_the_point_marks(self):
        d = os.path.join(self.tmp, "m1020")
        os.makedirs(d)
        json.dump({"points": [{"id": "a", "startMs": 100000, "endMs": 110000, "outcome": "P1"},
                              {"id": "b", "startMs": 200000, "endMs": 208000, "outcome": "P2"}]}, open(os.path.join(d, "gt.json"), "w"))
        json.dump([{"id": "a", "winnerNear": True}, {"id": "b", "winnerNear": False}], open(os.path.join(d, "ends.json"), "w"))
        c = cases.check_form(cases.from_gt("m1020", 195.0, "N1", "net-cord", "E1", data_root=self.tmp))
        self.assertEqual(c["checks"], [{"type": "row", "start": 200.0, "end": 208.0, "nearWins": False}])
        self.assertEqual(c["baseline"], [None])
        f = cases.from_gt("m1020", 150.0, "F1", "false-row", "E1", no_row=True, data_root=self.tmp)
        self.assertEqual(f["checks"], [{"type": "no_row", "from": 147.0, "to": 154.0}])
        with self.assertRaisesRegex(ValueError, "not a false row"):
            cases.from_gt("m1020", 104.0, "F2", "false-row", "E1", no_row=True, data_root=self.tmp)
        with self.assertRaisesRegex(ValueError, "no marked point"):
            cases.from_gt("m1020", 150.0, "N2", "net-cord", "E1", data_root=self.tmp)

    def run_lab(self, c, diff, rows=(ROW,)):
        with mock.patch.object(hard_cases, "lab_rows", return_value=(list(rows), "D:/b/run1 (Lab LOMO)")), \
                mock.patch.object(cases, "changed_since", return_value=diff):
            return cases.run([c], state={"lab": None, "app": {}}, hc=HC)

    def test_the_stale_rule_on_lab_rows(self):
        self.assertEqual(self.run_lab(case(), [])[0]["verdict"], "pass")
        r = self.run_lab(case(), ["chain.py"])[0]
        self.assertEqual(r["verdict"], "stale")
        self.assertIn("chain.py", r["text"])
        self.assertIn("with these rows: pass", r["text"])
        self.assertEqual(self.run_lab(case(), None)[0]["verdict"], "stale")      # the code of the rows is not known

    def test_broken_fixed_and_waiting_checks(self):
        far = dict(ROW, pNearWins=0.1)
        self.assertEqual(self.run_lab(case(), [], [far])[0]["flag"], "BROKEN")
        self.assertEqual(self.run_lab(case(baseline=["fail"], status="open"), [])[0]["flag"], "FIXED")
        r = self.run_lab(case(checks=[{"type": "event"}, {"type": "truth_judge"}], baseline=[None, None], status="open"), [])
        self.assertEqual([x["verdict"] for x in r], ["skip", "skip"])
        self.assertIn("skip", r[0]["verdict"])

    def test_the_event_check_calls_match_case(self):
        import score_events
        c = case(checks=[{"type": "event", "noExtra": True}], baseline=[None], status="open",
                 expect={"seen": [{"kind": "shot", "t": 12.0, "end": "near"}], "judge": {}})
        got = {}

        def fake(seen, folder, run_range, eval_range=None, no_extra=False, data=None):
            got.update(folder=folder, run=run_range, eval=eval_range, no_extra=no_extra)
            return {"items": [{"label": seen[0], "detected": None, "ok": False, "why": "not found"}], "pass": False, "extra": []}
        with mock.patch.object(score_events, "match_case", fake, create=True),                 mock.patch.object(score_events, "load", return_value={}, create=True), \
                mock.patch.object(score_events, "key_data", return_value={}, create=True):   # E366: the code-key flights
            r = self.run_lab(c, [])[0]
        self.assertEqual(r["verdict"], "fail")
        self.assertIn("shot 12.00: not found", r["text"])
        self.assertEqual(got, {"folder": os.path.join(cases.LAB, "data", "m1020"), "run": [0.0, 25.0], "eval": [10.0, 20.0],
                               "no_extra": True})

    def test_app_rows_from_the_light_refresh(self):
        out = os.path.join(self.tmp, "light")
        os.makedirs(out)
        json.dump({"rallies": [ROW], "range": None}, open(os.path.join(out, "result.json"), "w"))
        entry = {"folder": out, "ok": True, "heavyStale": [], "judgeHash": "h1", "time": "t"}
        state = {"lab": None, "app": {"app1": {"light": entry}}}
        c = case(video="app1")
        with mock.patch.object(cases, "judge_hash_now", return_value="h1"), mock.patch.object(cases, "videos", return_value=HC["videos"]):
            self.assertEqual(cases.run([c], state=state, hc=HC)[0]["verdict"], "pass")
            entry["heavyStale"] = ["court"]
            r = cases.run([c], state=state, hc=HC)[0]
            self.assertEqual(r["verdict"], "stale")
            self.assertIn("court", r["text"])
            entry["heavyStale"], entry["judgeHash"] = [], "h0"
            self.assertEqual(cases.run([c], state=state, hc=HC)[0]["verdict"], "stale")

    def test_candidates_of_a_match_run(self):
        d = os.path.join(self.tmp, "m1020")
        os.makedirs(d)
        json.dump({"points": [{"id": "a", "startMs": 10000, "endMs": 20000}, {"id": "b", "startMs": 50000, "endMs": 60000},
                              {"id": "c", "startMs": 80000, "endMs": 90000}]}, open(os.path.join(d, "gt.json"), "w"))
        json.dump([{"id": "a", "winnerNear": True}, {"id": "b", "winnerNear": True}, {"id": "c", "winnerNear": True}],
                  open(os.path.join(d, "ends.json"), "w"))
        cord = {"shots": [{"t": 51.0, "near": True, "end": "net"}, {"t": 52.0, "near": False, "end": "in"},
                          {"t": 53.0, "near": True, "end": "in"}]}
        double = {"shots": [{"t": 81.0, "near": True, "end": "in"}, {"t": 81.2, "near": True, "end": "in"}]}
        rows = [dict(ROW, confidentLevel=3),                                     # right: no candidate
                dict(ROW, start=30.0, end=35.0, confidentLevel=3),               # no marked point
                dict(ROW, start=50.0, end=60.0, pNearWins=0.2, chain=cord),     # net cord, winner differs
                dict(ROW, start=80.0, end=90.0, chain=double, confidentLevel=0)]
        got = cases.candidates(rows, "m1020", data_root=self.tmp)
        self.assertEqual([(c["group"], c["start"]) for c in got], [(0, 50.0), (0, 80.0), (1, 30.0)])
        self.assertIn("the winner differs from the marks", got[0]["signs"])
        self.assertTrue(any("double contact" in x for x in got[1]["signs"]))
        lib = [case(range={"eval": [49.0, 61.0], "run": [34.0, 66.0]})]          # a library case covers 50-60
        self.assertEqual([c["start"] for c in cases.candidates(rows, "m1020", lib, self.tmp)], [80.0, 30.0])
        self.assertEqual([c["start"] for c in cases.candidates(rows[:1], "m1020", data_root=self.tmp)], [50.0, 80.0])  # missed points


    def test_heavy_stale_ignores_the_light_stages(self):
        states = {"media": "valid", "court": "rerun", "flights": "missing", "rallies": "rerun", "winners": "rerun", "pose": "valid"}
        self.assertEqual(cases.heavy_stale(states), ["court", "flights"])

    def test_the_library_files_are_valid(self):
        """The cases in the repository: form, ids, no held-out video, and labels from the user."""
        lib = cases.load_all()
        self.assertGreaterEqual(len(lib), 53)
        for c in lib:
            self.assertTrue(all(x.get("labeler") == "user" for x in c["labels"]), c["id"])
            self.assertIn(c["video"], cases.videos())


if __name__ == "__main__":
    unittest.main()
