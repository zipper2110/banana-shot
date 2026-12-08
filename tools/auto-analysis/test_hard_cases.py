"""Tests of hard_cases.py and hard_cases.json (A90).
Usage: python -m unittest test_hard_cases"""
import copy, json, os, tempfile, unittest
import hard_cases as hc


def row(start, end, winner=None, p1_near=True, p_near=None, shots=()):
    return {"start": start, "end": end, "winner": winner, "p1Near": p1_near, "pNearWins": p_near,
            "chain": {"shots": list(shots)}}


def case(check, baseline="fail", video="v"):
    return {"id": "X", "video": video, "t": [0, 1], "issue": "I", "wrong": "w", "expected": "e", "source": "s",
            "check": check, "baseline": baseline}


class CaseFile(unittest.TestCase):
    def test_the_file_is_complete_and_has_no_held_out_video(self):
        data = hc.load()
        hc.guard(data)
        self.assertGreaterEqual(len(data["cases"]), 10)
        self.assertEqual("dev", data["videos"]["iphone0317"]["role"])
        self.assertFalse({"m1113", "m1116"} & set(data["videos"]))
        for c in data["cases"]:
            self.assertTrue(c["source"].strip(), c["id"])       # each case has a right answer from the user

    def test_a_held_out_video_is_an_error(self):
        data = hc.load()
        bad = copy.deepcopy(data)
        bad["videos"]["m1116"] = {"kind": "lab", "role": "lab", "output": "x"}
        with self.assertRaises(ValueError):
            hc.guard(bad)

    def test_a_case_that_is_not_complete_is_an_error(self):
        data = hc.load()
        for drop in ("expected", "baseline", "source"):
            bad = copy.deepcopy(data)
            del bad["cases"][0][drop]
            with tempfile.TemporaryDirectory() as d:
                f = os.path.join(d, "c.json")
                json.dump(bad, open(f, "w"))
                with self.assertRaises(ValueError, msg=drop):
                    hc.load(f)
        bad = copy.deepcopy(data)
        bad["cases"].append(copy.deepcopy(bad["cases"][0]))      # the same id twice
        with tempfile.TemporaryDirectory() as d:
            f = os.path.join(d, "c.json")
            json.dump(bad, open(f, "w"))
            with self.assertRaises(ValueError):
                hc.load(f)


class Checks(unittest.TestCase):
    def test_no_row(self):
        c = case({"type": "no_row", "from": 1644.0, "to": 1652.0})
        self.assertEqual("fail", hc.judge(c, [row(1645.0, 1651.0)])[0])
        self.assertEqual("pass", hc.judge(c, [row(1640.0, 1650.0), row(1653.0, 1660.0)])[0])

    def test_row_matches_with_half_of_the_shorter_span(self):
        c = case({"type": "row", "start": 1656.68, "end": 1661.32})
        self.assertEqual("pass", hc.judge(c, [row(1657.0, 1662.0)])[0])
        self.assertEqual("fail", hc.judge(c, [row(1659.5, 1670.0)])[0])

    def test_near_wins(self):
        self.assertTrue(hc.near_wins(row(0, 1, "P1", p1_near=True)))
        self.assertFalse(hc.near_wins(row(0, 1, "P1", p1_near=False)))
        self.assertTrue(hc.near_wins(row(0, 1, "P2", p1_near=True, p_near=0.8)))   # pNearWins first
        self.assertIsNone(hc.near_wins(row(0, 1, None, p_near=0.5)))               # no winner
        c = case({"type": "row", "start": 0, "end": 10, "nearWins": False})
        self.assertEqual("pass", hc.judge(c, [row(0, 10, "P2", p1_near=True)])[0])
        self.assertEqual("fail", hc.judge(c, [row(0, 10, None)])[0])

    def test_shot(self):
        serve = {"t": 1990.3, "near": True, "end": "in", "court": [1.0, 5.0]}
        late = {"t": 1990.87, "near": True, "end": "none"}
        want = {"near": True, "first": True, "t": [1990.0, 1990.5], "end": "in",
                "court": {"x": [-4.12, 4.12], "y": [0.0, 6.4]}}
        c = case({"type": "row", "start": 1988.0, "end": 1996.0, "shot": want})
        self.assertEqual("pass", hc.judge(c, [row(1989.0, 1995.0, shots=[serve])])[0])
        self.assertEqual("fail", hc.judge(c, [row(1989.0, 1995.0, shots=[late])])[0])
        long_serve = dict(serve, court=[0.15, 8.21])                              # behind the service line
        self.assertEqual("fail", hc.judge(c, [row(1989.0, 1995.0, shots=[long_serve])])[0])
        any_far = case({"type": "row", "start": 0, "end": 20, "shot": {"near": False, "t": [8.6, 9.2]}})
        self.assertEqual("pass", hc.judge(any_far, [row(0, 20, shots=[late, {"t": 8.9, "near": False}])])[0])

    def test_shot_check(self):
        """A105: a chain shot of the given end in a time span, in any row (iPhone point 100, HC19)."""
        c = case({"type": "shot", "near": False, "start": 4424.3, "end": 4427.1})
        near = [{"t": 4424.07, "near": True}, {"t": 4427.21, "near": True}]
        self.assertEqual("fail", hc.judge(c, [row(4418.0, 4430.0, shots=near)])[0])                  # as now
        self.assertEqual("pass", hc.judge(c, [row(4418.0, 4430.0, shots=near + [{"t": 4426.47, "near": False}])])[0])
        self.assertEqual("fail", hc.judge(c, [row(4418.0, 4430.0, shots=near + [{"t": 4427.5, "near": False}])])[0])
        self.assertEqual("fail", hc.judge(c, [])[0])
        self.assertEqual("skip", hc.judge(c, [], [0, 4000])[0])                                     # outside the range

    def test_fault(self):
        c = case({"type": "fault", "start": 1447.0, "end": 1455.0})
        point = row(1448.0, 1454.0, "P1")
        second = dict(row(1458.0, 1464.0, "P1"), fault={"t": 1449.2})
        self.assertEqual("fail", hc.judge(c, [point, row(1458.0, 1464.0, "P1")])[0])   # a point, as now
        self.assertEqual("fail", hc.judge(c, [point, second])[0])                       # a fault, but still a point
        self.assertEqual("fail", hc.judge(c, [row(1458.0, 1464.0, "P1")])[0])          # no point and no fault
        self.assertEqual("pass", hc.judge(c, [second])[0])
        self.assertEqual("pass", hc.judge(c, [row(1448.0, 1454.0), second])[0])        # a row with no winner
        early = dict(row(1452.0, 1460.0, "P2"), fault={"t": 1448.0})                   # the row of the fault itself
        self.assertEqual("pass", hc.judge(c, [early])[0])

    def test_skip_with_no_output_or_outside_the_range(self):
        c = case({"type": "no_row", "from": 0.0, "to": 1219.0})
        self.assertEqual("skip", hc.judge(c, None)[0])
        self.assertEqual("skip", hc.judge(c, [], [1200, 5546])[0])
        self.assertEqual("pass", hc.judge(c, [], [0, 5546])[0])


class Run(unittest.TestCase):
    def test_broken_and_fixed_flags_and_the_exit_code(self):
        with tempfile.TemporaryDirectory() as d:
            json.dump({"rallies": [row(10.0, 20.0, "P1")]}, open(os.path.join(d, "result.json"), "w"))
            data = {"videos": {"v": {"kind": "app", "role": "dev", "output": d}},
                    "cases": [dict(case({"type": "row", "start": 10, "end": 20, "nearWins": True}, "fail"), id="A"),
                              dict(case({"type": "no_row", "from": 9, "to": 11}, "pass"), id="B")]}
            res, sources = hc.run(data)
            flags = {r["id"]: (r["verdict"], r["flag"]) for r in res}
            self.assertEqual({"A": ("pass", "FIXED"), "B": ("fail", "BROKEN")}, flags)
            self.assertIn("Broken (baseline pass, now fail; needs a manager decision): B", hc.report(res, sources))
            f = os.path.join(d, "cases.json")
            json.dump(data, open(f, "w"))
            self.assertEqual(1, hc.main(["--cases", f]))

    def test_the_lab_rows_come_from_the_newest_bench_run_with_the_match(self):
        with tempfile.TemporaryDirectory() as root:
            for name, mids in (("20261201-a", ["m1030"]), ("20261202-b", ["m1015"])):
                os.makedirs(os.path.join(root, name))
                json.dump({"Lab LOMO": {m: [row(1.0, 2.0)] for m in mids}}, open(os.path.join(root, name, "rows.json"), "w"))
            rows, src = hc.lab_rows("m1030", root=root)
            self.assertEqual(1, len(rows))
            self.assertIn("20261201-a", src)
            self.assertIsNone(hc.lab_rows("m1021", root=root)[0])

    def test_the_pinned_lab_run_comes_first_and_bench_overrides_it(self):
        """A114: labBench of the case file, not the newest run; --bench overrides the pin; the header names the run."""
        with tempfile.TemporaryDirectory() as root:
            runs = {}
            for name, start in (("20261201-merged", 1.0), ("20261202-unmerged", 5.0)):
                runs[name] = os.path.join(root, name)
                os.makedirs(runs[name])
                json.dump({"Lab LOMO": {"m1030": [row(start, start + 1.0)]}}, open(os.path.join(runs[name], "rows.json"), "w"))
            data = {"videos": {"m1030": {"kind": "lab", "role": "lab", "output": "x"}},
                    "cases": [dict(case({"type": "row", "start": 1.0, "end": 2.0}, "pass", "m1030"), id="A")]}
            res, src = hc.run(data, root=root)                       # no pin: the newest run
            self.assertEqual(("fail", "BROKEN"), (res[0]["verdict"], res[0]["flag"]))
            data["labBench"] = runs["20261201-merged"]
            res, src = hc.run(data, root=root)                       # the pin
            self.assertEqual(("pass", ""), (res[0]["verdict"], res[0]["flag"]))
            self.assertIn("20261201-merged", src["m1030"])
            res, _ = hc.run(data, bench=runs["20261202-unmerged"], root=root)
            self.assertEqual("fail", res[0]["verdict"])              # --bench overrides the pin
            text = hc.report(res, src, hc.lab_choice(data))
            self.assertIn("Lab bench run: " + runs["20261201-merged"] + " (pinned", text)
            self.assertEqual("--bench", hc.lab_choice(data, "r")[1])
            data["labBench"] = os.path.join(root, "gone")
            res, src = hc.run(data, root=root)                       # a pin that is not on this PC: skip, not newest
            self.assertEqual("skip", res[0]["verdict"])
            self.assertIn("no rows.json", src["m1030"])

    def test_the_case_file_pins_a_lab_run(self):
        data = hc.load()
        self.assertTrue(data.get("labBench"))
        bad = copy.deepcopy(data)
        bad["labBench"] = 3
        with tempfile.TemporaryDirectory() as d:
            f = os.path.join(d, "c.json")
            json.dump(bad, open(f, "w"))
            with self.assertRaises(ValueError):
                hc.load(f)

    def test_the_baselines_hold_on_the_outputs_of_now(self):
        """The recorded baseline of each case is its verdict on the outputs (when they are on this PC)."""
        data = hc.load()
        out = data["videos"]["iphone0317"]["output"]
        if not os.path.isfile(os.path.join(out, "result.json")):
            self.skipTest("no iPhone output on this PC")
        res, _ = hc.run(data)
        for r in res:
            if r["verdict"] != "skip":
                self.assertEqual("", r["flag"], r)


if __name__ == "__main__":
    unittest.main()
