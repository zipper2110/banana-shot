"""Tests of benchmark.py (held-out benchmark cases; test-library.md section 16)."""
import json, os, sys, tempfile, unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import benchmark, cases


def case(checks, baseline):
    return {"format": "case/1", "id": "BX01", "level": "e2e", "kind": "broadcast-match", "mode": "rough",
            "video": "bx", "range": {"eval": [0, 100], "run": [0, 100]}, "labels": [{"source": "t", "labeler": "user"}],
            "expect": {"seen": [], "judge": []}, "checks": checks, "baseline": baseline, "status": "open", "found": "t"}


class BenchmarkTest(unittest.TestCase):
    def test_the_stored_cases_load_and_stay_out_of_the_library(self):
        bench = benchmark.load()
        self.assertTrue(bench)
        lib = {c["id"] for c in cases.load_all()}
        for c in bench:
            self.assertNotIn(c["id"], lib)
            self.assertTrue(c.get("use"), c["id"] + ": a benchmark case says what it is for")
            self.assertTrue(all(lab["labeler"] == "user" for lab in c["labels"]))

    def test_measure(self):
        checks = [{"type": "row", "start": 10.0, "end": 20.0}, {"type": "row", "start": 40.0, "end": 45.0},
                  {"type": "no_row", "from": 60.0, "to": 64.0}]
        rows = [{"start": 10.5, "end": 23.5}, {"start": 62.0, "end": 66.0}, {"start": 150.0, "end": 155.0}]
        m = benchmark.measure(case(checks, ["pass", "pass", "pass"]), rows)
        self.assertEqual(m["pad"], 0.5)
        self.assertEqual((m["truth"], m["rows"], m["found"]), (2, 2, 1))       # the row at 150 s is out of the range
        self.assertEqual((m["recall"], m["precision"]), (0.5, 0.5))
        self.assertEqual(m["start"]["median"], 0.0)                            # 10.5 - 0.5 pad = the truth start
        self.assertEqual(m["end"]["median"], 4.0)                              # 23.5 + 0.5 - 20
        self.assertEqual((m["declinedRowsBack"], m["BROKEN"], m["FIXED"]), (1, 2, 0))
        self.assertEqual(m["miss"], [[40.0, 45.0]])
        c = case(checks, ["pass", "pass", "pass"])
        c["run"] = {"pad": 1.0}                                                # BC02: the import pad is 1 s
        self.assertEqual(benchmark.measure(c, rows)["start"]["median"], -0.5)

    def test_main_with_rows_file(self):
        d = tempfile.mkdtemp()
        f = os.path.join(d, "result.json")
        with open(f, "w", encoding="utf-8") as fh:
            json.dump({"rallies": []}, fh)
        out = os.path.join(d, "m.json")
        self.assertEqual(benchmark.main(["--rows", f, "--json", out]), 0)
        with open(out, encoding="utf-8") as fh:
            self.assertEqual(json.load(fh)[0]["found"], 0)


if __name__ == "__main__":
    unittest.main()
