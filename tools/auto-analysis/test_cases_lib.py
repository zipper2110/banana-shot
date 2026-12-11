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


def _writable(func, path, exc):
    os.chmod(path, 0o666)                    # git makes its object files read only
    func(path)


class CaseLibTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp, onexc=_writable)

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

    def marks_and_labels(self):
        d = os.path.join(self.tmp, "m1020")
        os.makedirs(d)
        json.dump({"points": [{"id": "a", "startMs": 100000, "endMs": 110000}, {"id": "b", "startMs": 200000, "endMs": 208000},
                              {"id": "c", "startMs": 300000, "endMs": 309000}]}, open(os.path.join(d, "gt.json"), "w"))
        json.dump([{"id": "a", "winnerNear": True}, {"id": "b", "winnerNear": False}], open(os.path.join(d, "ends.json"), "w"))
        ev = lambda k, t, **kw: dict(kind=k, t=t, rate=0, **kw)
        return {"s1": {"match": "m1020", "labelWindow": [98.0, 112.0], "events": [
                    ev("serve", 101.0, end="near"), ev("net", 101.6, net="stop")]},
                "s2": {"match": "m1020", "labelWindow": [198.0, 204.0], "events": [
                    ev("serve", 201.0, end="far"), ev("net", 202.0, net="cord"), ev("shot", 203.0, end="near")]},
                "s3": {"match": "m1020", "labelWindow": [100.0, 111.0], "events": [ev("serve", 101.02, end="near")]},
                "s4": {"match": "m1030", "labelWindow": [98.0, 112.0], "events": [ev("serve", 101.0, end="near")]}}

    def git_repo(self, files):
        import subprocess
        repo = os.path.join(self.tmp, "repo")
        for n, b in files.items():
            p = os.path.join(repo, "tools", "auto-analysis", n)
            os.makedirs(os.path.dirname(p), exist_ok=True)
            open(p, "wb").write(b)
        g = lambda *a: subprocess.run(["git", "-C", repo, "-c", "core.autocrlf=false", "-c", "user.name=t", "-c",
                                       "user.email=t@t"] + list(a), capture_output=True, check=True).stdout.decode().strip()
        g("init", "-q")
        g("add", "-A")
        g("commit", "-q", "-m", "t")
        return repo, g("rev-parse", "HEAD")

    def test_the_snapshot_has_the_bytes_of_the_checkout(self):
        files = {"a.py": b"x = 1\n", "b.py": b"y = 2\r\n", os.path.join("cases", "c.json"): b"{}\r\n"}
        repo, commit = self.git_repo(files)
        open(os.path.join(repo, "tools", "auto-analysis", "untracked.py"), "w").write("z = 3\n")
        root = os.path.join(self.tmp, "snap")
        code = cases.snapshot(repo, commit, root)
        self.assertTrue(os.path.basename(code).startswith(commit[:8] + "-"))
        for n, b in files.items():
            self.assertEqual(open(os.path.join(code, "tools", "auto-analysis", n), "rb").read(), b)
        self.assertFalse(os.path.exists(os.path.join(code, "tools", "auto-analysis", "untracked.py")))
        self.assertEqual(open(os.path.join(code, "COMMIT")).read().split()[0], commit)
        self.assertEqual(cases.snapshot(repo, commit, root), code)                   # the same bytes: the same folder
        open(os.path.join(repo, "tools", "auto-analysis", "a.py"), "wb").write(b"x = 1\r\n")   # other line endings
        self.assertNotEqual(cases.snapshot(repo, commit, root), code)

    @unittest.skipUnless(os.path.isfile(os.path.join(cases.LAB, "data", "m1030", "gt.json")), "lab data")
    def test_an_lf_checkout_gives_the_flights_key_of_its_event_check(self):
        import subprocess, bench
        names = subprocess.run(["git", "-C", cases.HERE, "ls-files"], capture_output=True, text=True, check=True).stdout.split()
        names = [n for n in names if "/" not in n and n.endswith((".py", ".json", ".txt"))] + ["key_pins/cuda_scale.py.txt"]
        files = {}
        for n in names:
            b = open(os.path.join(cases.HERE, n), "rb").read()
            files[n] = b.replace(b"\r\n", b"\n") if n in ("ball_full.py", "net_events.py") else b   # as the main checkout
        repo, commit = self.git_repo(files)
        code = cases.snapshot(repo, commit, os.path.join(self.tmp, "snap"))
        here = os.path.join(repo, "tools", "auto-analysis")
        key = lambda d: bench.net_key("m1030", d)[3]
        self.assertEqual(key(os.path.join(code, "tools", "auto-analysis")), key(here))
        self.assertNotEqual(key(cases.HERE), key(here))       # git archive gave CRLF files: another key (the stale case)

    def test_seen_labels_cover_and_net_play(self):
        L = self.marks_and_labels()
        seen, ids = cases.seen_labels("m1020", 100.0, 110.0, L)
        self.assertEqual(ids, ["s1"])                                        # s3: the same serve, one time
        self.assertEqual([(e["kind"], e["t"]) for e in seen], [("serve", 101.0), ("net", 101.6)])
        self.assertNotIn("rate", seen[0])
        self.assertTrue(cases.label_cover("m1020", 100.0, 110.0, L))
        self.assertFalse(cases.label_cover("m1020", 200.0, 208.0, L))       # s2 ends at 204
        self.assertFalse(cases.net_play_after(seen))
        self.assertTrue(cases.net_play_after(cases.seen_labels("m1020", 200.0, 208.0, L)[0]))

    def test_cases_of_a_range_a_fragment_and_a_candidate(self):
        L = self.marks_and_labels()
        r = cases.check_form(cases.from_range("m1020", 90.0, 250.0, "L1", "e2e-games", "E1", data_root=self.tmp, labels=L))
        self.assertEqual(r["checks"], [{"type": "row", "start": 100.0, "end": 110.0, "nearWins": True},
                                       {"type": "row", "start": 200.0, "end": 208.0, "nearWins": False}, {"type": "event"}])
        self.assertEqual((r["level"], len(r["expect"]["seen"]), r["baseline"]), ("e2e", 5, [None] * 3))
        f = cases.check_form(cases.from_fragment("s2", "F1", "serve-net-cord", "E1", data_root=self.tmp, labels=L))
        self.assertEqual((f["fragment"], f["checks"], f["range"]["eval"]), ("s2", [{"type": "event"}], [198.0, 204.0]))
        with self.assertRaisesRegex(ValueError, "no marked point"):
            cases.from_range("m1020", 120.0, 190.0, "L2", "e2e-games", "E1", data_root=self.tmp, labels=L)
        cand = {"start": 100.5, "end": 109.0, "signs": ["a net touch and play after it (net cord?)"]}
        c = cases.check_form(cases.from_candidate("m1020", cand, "R1", cases.rare_kind(cand["signs"]), "E1", self.tmp, L))
        self.assertEqual((c["kind"], [k["type"] for k in c["checks"]]), ("false-net-touch", ["row", "event"]))
        cand = dict(cand, start=200.5, end=207.0)                            # labels on a part of the point only
        c = cases.from_candidate("m1020", cand, "R2", "net-touch-play-after", "E1", self.tmp, L)
        self.assertEqual(c["kind"], "net-touch-play-after")
        self.assertIn("not confirmed", " ".join(c["tags"]))
        n = cases.from_candidate("m1020", dict(cand, start=150.0, end=155.0), "R3", "short-point", "E1", self.tmp, L)
        self.assertEqual(n["checks"], [{"type": "no_row", "from": 147.0, "to": 154.0}])   # no mark within 10 s
        self.assertIsNone(cases.from_candidate("m1020", dict(cand, start=192.0, end=196.0), "R4", "short-point", "E1",
                                               self.tmp, L))                 # no matched point, but a mark at 200 s
        truth = {"points": [{"n": 7, "start": 50.0, "end": 60.0, "winnerNear": False}, {"n": 8, "start": 70.0, "end": 72.0, "fault": True}],
                 "deleted": [{"start": 90.0, "end": 95.0}]}
        i = cases.from_candidate("iphone0317", {"start": 51.0, "end": 59.0, "signs": ["short point"]}, "I1", "short-point", "E1", truth=truth)
        self.assertEqual(i["checks"], [{"type": "row", "start": 50.0, "end": 60.0, "nearWins": False}])
        i = cases.from_candidate("iphone0317", {"start": 90.5, "end": 94.0, "signs": ["short point"]}, "I2", "short-point", "E1", truth=truth)
        self.assertEqual(i["checks"], [{"type": "no_row", "from": 88.5, "to": 92.5}])
        self.assertIsNone(cases.from_candidate("iphone0317", {"start": 20.0, "end": 25.0, "signs": []}, "I3", "rare", "E1", truth=truth))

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

    def test_a_rough_case_checks_the_rough_rows(self):
        cases.check_form(case(mode="rough"))
        with self.assertRaises(ValueError):
            cases.check_form(case(mode="fast"))
        no_row = {"type": "no_row", "from": 10.0, "to": 20.0}
        rough = case(id="R1", mode="rough", checks=[no_row], baseline=["fail"], status="open")
        precise = case(id="P1", checks=[no_row], baseline=["pass"], status="open")
        got = []
        with mock.patch.object(cases, "rough_source", lambda v, spec, st: got.append(v) or ([], "rough src", None)):
            r = self.run_lab(rough, [])
            self.assertEqual((r[0]["verdict"], r[0]["mode"], r[0]["source"], r[0]["flag"]), ("pass", "rough", "rough src", "FIXED"))
            r = self.run_lab(precise, [])                       # precise: the bench rows (ROW is in the range)
            self.assertEqual((r[0]["verdict"], r[0]["mode"]), ("fail", "precise"))
        self.assertEqual(got, ["m1020"])
        self.assertIn("by mode: precise 0, rough 1", cases.report([dict(x, mode="rough") for x in r]))

    def test_the_rough_rows_are_made_again_only_when_the_key_changes(self):
        model = os.path.join(self.tmp, "rally_base.pt")
        open(model, "w").write("m")
        calls = []

        def fake_run(argv, **k):
            calls.append(argv)
            json.dump({"rallies": [{"start": 1.0, "end": 2.0}], "models": [model], "fold": "m1020"},
                      open(argv[argv.index("_rough") + 2], "w"))
            return mock.Mock(returncode=0, stdout="", stderr="")
        with mock.patch.object(cases.subprocess, "run", fake_run), mock.patch.object(cases, "judge_hash_now", return_value="h1"):
            rows, src, stale = cases.rough_source("m1020", {"kind": "lab"}, {}, root=self.tmp)
            self.assertEqual((rows, stale), ([{"start": 1.0, "end": 2.0}], None))
            self.assertEqual(calls[0][2:4], ["_rough", "m1020"])
            cases.rough_source("m1020", {"kind": "lab"}, {}, root=self.tmp)
            self.assertEqual(len(calls), 1)                                  # the same key: the stored rows
            os.utime(model, (1, 1))
            cases.rough_source("m1020", {"kind": "lab"}, {}, root=self.tmp)
            self.assertEqual(len(calls), 2)                                  # a model file changed
        with mock.patch.object(cases.subprocess, "run", fake_run), mock.patch.object(cases, "judge_hash_now", return_value="h2"):
            cases.rough_source("m1020", {"kind": "lab"}, {}, root=self.tmp)
            self.assertEqual(len(calls), 3)                                  # the judge code changed
        state = {"app": {"app1": {"light": {"heavyStale": ["image"]}}}}
        with mock.patch.object(cases.subprocess, "run", fake_run), mock.patch.object(cases, "judge_hash_now", return_value="h2"), \
                mock.patch.object(cases, "app_work", return_value=self.tmp):
            rows, src, stale = cases.rough_source("app1", {"kind": "app"}, state, root=self.tmp)
            self.assertEqual(calls[-1][-2:], ["--work", self.tmp])
            self.assertIn("image", stale)

    def test_the_judge_check_calls_truth_judge_and_hold_skips(self):
        import truth_judge
        c = case(checks=[{"type": "truth_judge"}, {"type": "truth_judge", "hold": "a label conflict"}],
                 baseline=["pass", None], status="open", expect={"seen": [], "judge": {"winner": "far"}})
        calls = []
        for answer, want in ((True, "pass"), (False, "fail"), (None, "skip")):
            fake = lambda cs, a=answer: calls.append(cs["id"]) or {"pass": a, "why": "w"}
            with mock.patch.object(truth_judge, "match_case", fake):
                r = self.run_lab(c, None)                          # no rows: the judge check reads no stage output
            self.assertEqual([x["verdict"] for x in r], [want, "skip"])
            self.assertEqual(r[1]["text"], "hold: a label conflict")
        self.assertEqual(len(calls), 3)                            # the held check does not call match_case
        self.assertEqual(r[0]["flag"], "")
        rep = cases.report(r)
        self.assertIn(f"Held (a label conflict; waits for the user's decision): {c['id']}", rep)
        self.assertIn("No baseline yet: none", rep)

    def test_a_judge_case_of_a_measure_row(self):
        r = {"match": "m1021", "fragment": "s006", "start": 4536.79, "end": 4545.0, "truth": False, "case": "net"}
        c = cases.from_judge(r, "TJ99", "test", hold="conflict")
        self.assertEqual(c["expect"]["judge"]["winner"], "far")
        self.assertEqual(c["range"]["eval"], [4536.79, 4545.0])
        self.assertEqual(c["checks"], [{"type": "truth_judge", "hold": "conflict"}])
        cases.check_form(c)
        with self.assertRaises(ValueError):
            cases.from_judge(dict(r, truth=None), "TJ98", "test")

    def test_the_sequence_fields_of_a_row_check(self):
        # A162 L2: the server end, the server and the winner (P1, P2: the end change) and the first-serve fault
        chk = {"type": "row", "start": 10.0, "end": 20.0, "nearWins": True, "serverNear": True, "server": "P1",
               "winner": "P1", "fault": False}
        good = dict(ROW, serverNear=True, server="P1", fault=None)
        self.assertEqual(self.run_lab(case(checks=[chk]), [], [good])[0]["verdict"], "pass")
        r = self.run_lab(case(checks=[chk]), [], [dict(good, server="P2", fault={"t": 5.0})])[0]
        self.assertEqual(r["verdict"], "fail")
        self.assertIn("server P2", r["text"])
        self.assertIn("fault yes", r["text"])
        r = self.run_lab(case(checks=[dict(chk, hold="a doubtful label")]), [], [dict(good, server="P2")])[0]
        self.assertEqual((r["verdict"], r["hold"]), ("skip", True))
        with self.assertRaisesRegex(ValueError, "server"):
            cases.check_form(case(checks=[dict(chk, server="near")]))
        # the names: P1 of the marks can be P2 of the rows (as identity.py); one swap for the case, by the most agreement
        chk2 = dict(chk, start=30.0, end=40.0, winner="P2")
        rows = [dict(good, server="P2", winner="P2"), dict(good, start=30.5, end=39.0, server="P2", winner="P1")]
        r = self.run_lab(case(checks=[chk, chk2], baseline=["pass", "pass"]), [], rows)
        self.assertEqual([x["verdict"] for x in r], ["pass", "pass"])
        self.assertIn("names swapped", r[0]["text"])
        rows[1] = dict(rows[1], winner="P2")                   # one point against the swap of the case
        r = self.run_lab(case(checks=[chk, chk2], baseline=["pass", "pass"]), [], rows)
        self.assertEqual([x["verdict"] for x in r], ["pass", "fail"])

    def test_an_integration_case_of_a_medium_fragment(self):
        d = os.path.join(self.tmp, "m1020")
        os.makedirs(d)
        json.dump({"points": [{"id": "a", "startMs": 100000, "endMs": 110000, "outcome": "P1"},
                              {"id": "b", "startMs": 200000, "endMs": 208000, "outcome": "P2"},
                              {"id": "c", "startMs": 300000, "endMs": 309000, "outcome": "P2"}]},
                  open(os.path.join(d, "gt.json"), "w"))
        json.dump([{"id": "a", "nearPlayer": "P1", "winnerNear": True}, {"id": "b", "nearPlayer": "P1", "winnerNear": False},
                   {"id": "c", "nearPlayer": "P2", "winnerNear": True}], open(os.path.join(d, "ends.json"), "w"))
        ev = lambda k, t, **kw: dict(kind=k, t=t, rate=0, **kw)
        L = {"m9": {"match": "m1020", "level": "medium", "labelWindow": [95.0, 260.0], "events": [
            ev("serve", 101.0, end="near"), ev("shot", 102.0, end="far"),
            ev("serve", 196.0, end="far"), ev("net", 196.6, net="stop"), ev("serve", 201.0, end="far"),
            ev("shot", 202.0, end="near")]}}
        c = cases.check_form(cases.from_integration("m9", "L2X", "E1", data_root=self.tmp, labels=L,
                                                    holds=[(205.0, "a doubtful label")]))
        self.assertEqual((c["level"], c["kind"], c["fragment"], c["range"]["eval"]), ("integration", "games-sequence", "m9", [95.0, 260.0]))
        self.assertEqual(c["checks"], [
            {"type": "row", "start": 100.0, "end": 110.0, "nearWins": True, "serverNear": True, "server": "P1", "winner": "P1", "fault": False},
            {"type": "row", "start": 200.0, "end": 208.0, "nearWins": False, "serverNear": False, "server": "P2", "winner": "P2", "fault": True,
             "hold": "a doubtful label"},
            {"type": "event"}])
        self.assertEqual(len(c["expect"]["seen"]), 6)
        self.assertNotIn("rate", c["expect"]["seen"][0])
        with self.assertRaisesRegex(ValueError, "no labels"):
            cases.from_integration("m8", "L2Y", "E1", data_root=self.tmp, labels=L, manifest={})
        # marks only (a medium fragment with no event labels): the server end of ends.json serverNearRules, no fault
        json.dump([{"id": "a", "nearPlayer": "P1", "winnerNear": True, "serverNearRules": True},
                   {"id": "b", "nearPlayer": "P1", "winnerNear": False, "serverNearRules": False}],
                  open(os.path.join(d, "ends.json"), "w"))
        man = {"m7": {"id": "m7", "match": "m1020", "level": "medium", "labelWindow": [95.0, 260.0], "kinds": ["end-change"]}}
        m = cases.check_form(cases.from_integration("m7", "L2M", "E1", data_root=self.tmp, labels=L, manifest=man))
        self.assertEqual(m["checks"], [
            {"type": "row", "start": 100.0, "end": 110.0, "nearWins": True, "serverNear": True, "server": "P1", "winner": "P1"},
            {"type": "row", "start": 200.0, "end": 208.0, "nearWins": False, "serverNear": False, "server": "P2", "winner": "P2"}])
        self.assertEqual((m["expect"]["seen"], m["tags"]), ([], ["end-change", "marks only"]))

    def test_unit_cases_of_the_labeled_fault_serves(self):
        ev = lambda k, t, **kw: dict(kind=k, t=t, rate=0, **kw)
        L = {"m9": {"match": "m1020", "level": "medium", "labelWindow": [95.0, 260.0], "events": [
            ev("serve", 101.0, end="near"), ev("shot", 102.0, end="far"),
            ev("serve", 196.0, end="far"), ev("net", 196.6, net="stop"), ev("serve", 201.0, end="far"),
            ev("shot", 202.0, end="near"),
            ev("serve", 230.0, end="near"), ev("bounce", 230.8, out=True, seen=True), ev("serve", 236.0, end="near")]}}
        cs = cases.from_fault_serves("m9", "FX", "E1", labels=L, holds=[(230.0, "doubtful")])
        self.assertEqual([c["id"] for c in cs], ["FX01", "FX02"])
        a, b = (cases.check_form(c) for c in cs)
        self.assertEqual((a["level"], a["kind"], a["fragment"]), ("unit", "serve-fault", "m9"))
        self.assertEqual(a["checks"], [{"type": "fault", "start": 195.0, "end": 197.5}, {"type": "event"}])
        self.assertEqual(a["range"]["eval"], [195.0, 200.8])
        self.assertEqual([(e["kind"], e["t"]) for e in a["expect"]["seen"]], [("serve", 196.0), ("net", 196.6)])
        self.assertIn("net stop", a["tags"])
        self.assertEqual([k.get("hold") for k in b["checks"]], ["doubtful", "doubtful"])

    def test_new_baselines(self):
        got = {0: "pass", 1: "fail", 2: "stale", 3: "pass", 4: "pass"}
        old = [None, None, None, "fail", "pass"]
        self.assertEqual(cases.new_baseline(old, got), ["pass", "fail", None, "fail", "pass"])
        # A177 --fixed: a check that passes again (baseline fail, now pass) gets the baseline pass
        self.assertEqual(cases.new_baseline(old, got, fixed=True), ["pass", "fail", None, "pass", "pass"])
        self.assertEqual(cases.new_baseline(["pass"], {0: "fail"}, fixed=True), ["pass"])     # BROKEN stays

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
