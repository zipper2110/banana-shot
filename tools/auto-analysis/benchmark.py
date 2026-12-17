"""Held-out benchmark cases (gap program, 2026-12-17; docs/auto-analysis/test-library.md section 16).

A benchmark case is a "case/1" file in benchmarks/<kind>/<id>.json. It has the same form as a library case
(cases.check_form), but it is not in cases/: the library runs (cases.py run) and their averages do not read it. The
field "use" says what the case is for (a held-out test, or training data); the user decides it.

The truth is the user's own review of an app project: a "row" check for each reviewed point (start and end of the
user) and a "no_row" check for each run row that the user declined. This script gives the numbers of a set of rows
against that truth: recall, precision, and the start and end errors.

  python benchmark.py [--case <id>] [--rows <result.json>] [--json <file>]

--rows: the result.json of a new run (an app run or detect.py); default: case["run"]["rows"], the stored run.
"""
import argparse, json, os, statistics, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import cases, hard_cases

BENCH_DIR = os.path.join(HERE, "benchmarks")
PAD = 0.5                     # the app import pad (point = rally +- pad); a case gives its own in "run"."pad"


def load(ids=None, root=BENCH_DIR):
    """The benchmark cases (the form check of cases.py and the held-out guard)."""
    return cases.load_all(root=root, ids=ids)


def read_rows(path):
    with open(path, encoding="utf-8") as f:
        r = json.load(f)
    return r.get("rallies") or []


def measure(case, rows):
    """The numbers of rows against the truth of a benchmark case (a dict)."""
    a, b = case["range"]["eval"]
    pad = case.get("run", {}).get("pad", PAD)
    rows = [r for r in rows if a <= r["start"] <= b]
    truth = [c for c in case["checks"] if c["type"] == "row"]
    used, miss, start_err, end_err = set(), [], [], []
    for c in truth:
        r = hard_cases.matched_row(rows, c["start"], c["end"])
        if r is None:
            miss.append(c)
            continue
        used.add(id(r))
        start_err.append(r["start"] - pad - c["start"])
        end_err.append(r["end"] + pad - c["end"])
    false = [r for r in rows if id(r) not in used]
    no_row = [c for c in case["checks"] if c["type"] == "no_row"]
    declined_back = [c for c in no_row if hard_cases.judge({"check": c}, rows)[0] == "fail"]

    def errs(e):
        if not e:
            return {}
        ab = [abs(x) for x in e]
        return {"median": round(statistics.median(e), 2), "within1s": round(sum(x <= 1 for x in ab) / len(e), 3),
                "within2s": round(sum(x <= 2 for x in ab) / len(e), 3), "over3s": sum(x > 3 for x in ab)}

    verdicts = [cases.verdict(case, c, rows, None, None)[0] for c in case["checks"]]
    flags = {"BROKEN": sum(1 for v, base in zip(verdicts, case["baseline"]) if base == "pass" and v == "fail"),
             "FIXED": sum(1 for v, base in zip(verdicts, case["baseline"]) if base == "fail" and v == "pass")}
    return {"id": case["id"], "pad": pad, "truth": len(truth), "rows": len(rows), "found": len(truth) - len(miss),
            "recall": round((len(truth) - len(miss)) / len(truth), 3) if truth else None,
            "precision": round(len(used) / len(rows), 3) if rows else None,
            "falseRows": len(false), "declinedRowsBack": len(declined_back), "declined": len(no_row),
            "start": errs(start_err), "end": errs(end_err), **flags,
            "miss": [[c["start"], c["end"]] for c in miss],
            "false": [[round(r["start"], 1), round(r["end"], 1)] for r in false]}


def report(m):
    s, e = m["start"], m["end"]
    pc = lambda x: "-" if x is None else f"{x:.1%}"
    return "\n".join([
        f"{m['id']}: truth {m['truth']}, rows {m['rows']}: recall {pc(m['recall'])}, precision {pc(m['precision'])}",
        f"  misses {len(m['miss'])}, false rows {m['falseRows']} ({m['declinedRowsBack']} of the {m['declined']} rows "
        f"that the user declined)",
        f"  start error (row - {m['pad']} s): median {s.get('median')} s, within 1 s {s.get('within1s', 0):.0%}, "
        f"within 2 s {s.get('within2s', 0):.0%}, over 3 s {s.get('over3s')}",
        f"  end error (row + {m['pad']} s): median {e.get('median')} s, within 1 s {e.get('within1s', 0):.0%}, "
        f"within 2 s {e.get('within2s', 0):.0%}, over 3 s {e.get('over3s')}",
        f"  against the baseline: BROKEN {m['BROKEN']}, FIXED {m['FIXED']}"])


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    p.add_argument("--case", action="append")
    p.add_argument("--rows", help="result.json of a new run (default: the stored run of the case)")
    p.add_argument("--json")
    a = p.parse_args(argv)
    out = []
    for c in load(a.case):
        m = measure(c, read_rows(a.rows or c["run"]["rows"]))
        out.append(m)
        print(report(m))
    if a.json:
        with open(a.json, "w", encoding="utf-8") as f:
            json.dump(out, f, indent=1)
    return 0


if __name__ == "__main__":
    sys.exit(main())
