"""The hard-case regression bench (gap program A90, the user 2026-12-08).

A hard case is a point that the detection got wrong at first, with a right answer from the user (labels, marks or
the review). hard_cases.json lists the cases. This bench reads the detection output of each video and gives pass or
fail for each case and a total. It runs no stage: it only reads rows, so it takes seconds.

The output of a video:
  lab  the chain rows of a bench run (bench.py run: <lab>/bench/<run>/rows.json). Default: the pinned run
       ("labBench" of hard_cases.json, A114), so that the bench run of a stream that is not merged does not make
       cases FIXED or BROKEN. --bench <run folder> selects another run. With no pin: the newest bench run with rows
       of the match. The report header gives the run and how it was chosen.
       The pin rule (A114): the manager updates "labBench" at each merge that changes the lab rows, to a bench run
       of the merged code with no switch set (bench.py snapshot of the merge, then bench.py run).
  app  result.json of a detect.py work folder. Default: the "output" folder of the video in hard_cases.json.
       --work <video>=<folder> selects another folder (for example a copy with a new run).

Each case has a "baseline": its verdict when it was added. The report marks a case BROKEN when the baseline is pass
and the verdict is fail, and FIXED for the other way. The rule (gap program): a fix of a hard case adds the case; a
change that breaks a passing case needs a manager decision. The exit code is 1 when a case is BROKEN.

A case on a test-only video (matches.json "testOnly": Misha, Igor) is an error: the held-out sets stay clean.

Checks ("check" of a case; times in seconds of the video):
  no_row  {"from", "to"}: no row starts in [from, to] (a false row).
  row     {"start", "end", "nearWins"?, "shot"?}: a row matches [start, end] (overlap at least 50 % of the shorter
          span, as lab.match_points). nearWins: the near player wins in that row. shot: the chain of that row has a
          shot with "near" (true or false) and t in "t" [t0, t1]; "first": it is the first shot; "end": its end
          ("in", "out", ...); "court": {"x": [lo, hi], "y": [lo, hi]}, its end place on the court (m; y < 0 is the
          near half).
  shot    {"near", "start", "end"}: the chain of a row has a shot of the given end ("near" true or false) with t in
          [start, end] (A105: a missed shot of a rally).
  fault   {"start", "end"}: a first-serve fault in [start, end]: a row has a "fault" with t in the span (the import
          makes a fault clip from it), and no row with a winner starts in the span, except the row with that fault.

Usage: python hard_cases.py [--bench <run folder>] [--work <video>=<folder>] [--json <out file>]
"""
import argparse, glob, json, os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
CASES = os.path.join(HERE, "hard_cases.json")
CHECKS = ("no_row", "row", "shot", "fault")
VERDICTS = ("pass", "fail", "skip")


def load(path=CASES):
    """The case file, with a check of its form. Raises ValueError for a case that is not complete."""
    data = json.load(open(path, encoding="utf-8"))
    videos, ids = data["videos"], set()
    for c in data["cases"]:
        for k in ("id", "video", "t", "issue", "wrong", "expected", "source", "check", "baseline"):
            if k not in c:
                raise ValueError(f"case {c.get('id')}: no {k}")
        if c["id"] in ids:
            raise ValueError(f"case {c['id']}: the id is there twice")
        ids.add(c["id"])
        if c["video"] not in videos:
            raise ValueError(f"case {c['id']}: video {c['video']} is not in videos")
        if c["check"].get("type") not in CHECKS:
            raise ValueError(f"case {c['id']}: check type {c['check'].get('type')}")
        if c["baseline"] not in ("pass", "fail"):
            raise ValueError(f"case {c['id']}: baseline {c['baseline']}")
    if not isinstance(data.get("labBench", ""), str):
        raise ValueError("labBench must be the path of a bench run folder")
    return data


def held_out():
    """The test-only videos of matches.json (the held-out sets)."""
    cfg = json.load(open(os.path.join(HERE, "matches.json"), encoding="utf-8"))
    return {m["id"] for m in cfg["matches"] if m.get("testOnly")}


def guard(data):
    """No case and no video of the case file may be a held-out video."""
    bad = sorted(set(data["videos"]) & held_out())
    if bad:
        raise ValueError(f"held-out videos must not be hard cases: {bad}")


def bench_runs(root):
    """The bench run folders with rows, newest first."""
    return sorted((os.path.dirname(f) for f in glob.glob(os.path.join(root, "*", "rows.json"))), reverse=True)


def lab_rows(mid, run=None, root=None):
    """(rows, source) of a lab match from a bench run; (None, reason) when no run has the match."""
    if run and not os.path.isfile(os.path.join(run, "rows.json")):
        return None, f"no rows.json in {run}"
    runs = [run] if run else bench_runs(root)
    for d in runs:
        sets = json.load(open(os.path.join(d, "rows.json")))
        for name, per in sets.items():
            if mid in per:
                return per[mid], f"{d} ({name})"
    return None, "no bench run with rows of this match"


def app_rows(folder):
    """(rows, range, source) from result.json of a detect.py work folder; (None, None, reason) when it is missing."""
    f = os.path.join(folder, "result.json")
    if not os.path.isfile(f):
        return None, None, f"no {f}"
    r = json.load(open(f, encoding="utf-8"))
    return r.get("rallies") or [], r.get("range"), f


def near_wins(row):
    """True when the near player wins the row, False for the far player, None when the row has no winner."""
    if row.get("pNearWins") is not None and row.get("winner"):
        return row["pNearWins"] > 0.5
    if row.get("winner") in ("P1", "P2") and row.get("p1Near") is not None:
        return (row["winner"] == "P1") == row["p1Near"]
    return None


def matched_row(rows, start, end):
    """The row with the most overlap with [start, end], when the overlap is at least 50 % of the shorter span."""
    best, out = 0.0, None
    for r in rows:
        ov = min(r["end"], end) - max(r["start"], start)
        short = min(r["end"] - r["start"], end - start)
        if short > 0 and ov / short >= 0.5 and ov > best:
            best, out = ov, r
    return out


def shot_ok(row, want):
    """(ok, text): the chain of row has the shot of want."""
    shots = (row.get("chain") or {}).get("shots") or []
    pool = shots[:1] if want.get("first") else shots
    t0, t1 = want["t"]
    for s in pool:
        if s.get("near") != want["near"] or not t0 <= s.get("t", -1) <= t1:
            continue
        if "end" in want and s.get("end") != want["end"]:
            return False, f"shot {s['t']:.2f}: end {s.get('end')}, not {want['end']}"
        if "court" in want:
            c = s.get("court")
            if c is None:
                return False, f"shot {s['t']:.2f}: no end place on the court"
            (x0, x1), (y0, y1) = want["court"]["x"], want["court"]["y"]
            if not (x0 <= c[0] <= x1 and y0 <= c[1] <= y1):
                return False, f"shot {s['t']:.2f}: end at {c[0]:.2f}, {c[1]:.2f}"
        return True, f"shot {s['t']:.2f}"
    side = "near" if want["near"] else "far"
    seen = ", ".join(f"{'near' if s.get('near') else 'far'} {s.get('t', 0):.2f}" for s in shots) or "none"
    return False, f"no {'first ' if want.get('first') else ''}{side} shot in {t0}-{t1} (shots: {seen})"


def covers(rng, check):
    """True when the output covers the time of the check. rng: [start, end] of a range run, or None (full video)."""
    if rng is None:
        return True
    a, b = (check["from"], check["to"]) if check["type"] == "no_row" else (check["start"], check["end"])
    return a >= rng[0] and b <= rng[1]


def fault_verdict(rows, start, end):
    """(verdict, text) of a first-serve fault in [start, end]: a row has a "fault" with t in the span (the import makes
    a fault clip from it), and no row with a winner starts in the span, except the row with that fault."""
    carrier = next((r for r in rows if (r.get("fault") or {}).get("t") is not None and start <= r["fault"]["t"] <= end), None)
    points = [r for r in rows if start <= r["start"] <= end and r.get("winner") and r is not carrier]
    if points:
        return "fail", "a point with a winner: " + ", ".join(f"{r['start']:.1f}-{r['end']:.1f} {r['winner']}" for r in points[:3])
    if carrier is None:
        return "fail", "no fault in the span (no row has a fault with t there)"
    return "pass", f"fault {carrier['fault']['t']:.2f} before the row {carrier['start']:.1f}"


def shot_verdict(rows, near, start, end):
    """(verdict, text) of a "shot" check: the chain of a row has a shot of the given end with t in [start, end]."""
    side = "near" if near else "far"
    for r in rows:
        for s in (r.get("chain") or {}).get("shots") or []:
            if s.get("near") == near and start <= s.get("t", -1) <= end:
                return "pass", f"{side} shot {s['t']:.2f} in row {r['start']:.1f}-{r['end']:.1f}"
    seen = ", ".join(f"{'near' if s.get('near') else 'far'} {s.get('t', 0):.2f}" for r in rows
                     for s in (r.get("chain") or {}).get("shots") or [] if start - 3 <= s.get("t", -99) <= end + 3) or "none"
    return "fail", f"no {side} shot in {start}-{end} (shots near it: {seen})"


def judge(case, rows, rng=None):
    """(verdict, text) of one case on the rows of its video."""
    c = case["check"]
    if rows is None:
        return "skip", "no output"
    if not covers(rng, c):
        return "skip", f"the output has the range {rng[0]}-{rng[1]} s"
    if c["type"] == "no_row":
        hits = [r for r in rows if c["from"] <= r["start"] <= c["to"]]
        if hits:
            return "fail", f"{len(hits)} row(s): " + ", ".join(f"{r['start']:.1f}-{r['end']:.1f}" for r in hits[:5])
        return "pass", "no row"
    if c["type"] == "fault":
        return fault_verdict(rows, c["start"], c["end"])
    if c["type"] == "shot":
        return shot_verdict(rows, c["near"], c["start"], c["end"])
    row = matched_row(rows, c["start"], c["end"])
    if row is None:
        return "fail", "no row"
    text = [f"row {row['start']:.1f}-{row['end']:.1f}"]
    if "nearWins" in c:
        got = near_wins(row)
        if got != c["nearWins"]:
            return "fail", f"{text[0]}: winner {'none' if got is None else 'near' if got else 'far'}"
        text.append("winner right")
    if "shot" in c:
        ok, t = shot_ok(row, c["shot"])
        if not ok:
            return "fail", f"{text[0]}: {t}"
        text.append(t)
    return "pass", ", ".join(text)


def lab_choice(data, bench=None):
    """(run folder or None, how): --bench first, then the pinned run of the case file, else the newest run."""
    if bench:
        return bench, "--bench"
    if data.get("labBench"):
        return data["labBench"], "pinned: labBench of hard_cases.json"
    return None, "the newest bench run with the match (no pin)"


def run(data, bench=None, work=None, root=None):
    """The verdicts: a list of dicts (id, video, issue, verdict, baseline, flag, text) and the sources of the rows.
    bench: a run folder for the lab videos; None = the pinned run (labBench), else the newest run."""
    work = work or {}
    bench = lab_choice(data, bench)[0]
    root = root or os.path.join(os.path.dirname(data.get("labRoot", "D:/bananashot-lab/data").rstrip("/\\")), "bench")
    out, sources, cache = [], {}, {}
    for case in data["cases"]:
        v = case["video"]
        if v not in cache:
            spec = data["videos"][v]
            if spec["kind"] == "lab":
                rows, src = lab_rows(v, bench, root)
                cache[v] = (rows, None)
            else:
                rows, rng, src = app_rows(work.get(v, spec["output"]))
                cache[v] = (rows, rng)
            sources[v] = src
        rows, rng = cache[v]
        verdict, text = judge(case, rows, rng)
        flag = ""
        if case["baseline"] == "pass" and verdict == "fail":
            flag = "BROKEN"
        elif case["baseline"] == "fail" and verdict == "pass":
            flag = "FIXED"
        out.append({"id": case["id"], "video": v, "t": case["t"], "issue": case["issue"], "verdict": verdict,
                    "baseline": case["baseline"], "flag": flag, "text": text})
    return out, sources


def report(res, sources, lab=None):
    """The text report. lab: (run, how) of lab_choice for the header."""
    lines = ["Hard cases (A90)", ""]
    if lab is not None:
        lines += [f"Lab bench run: {lab[0] or 'newest'} ({lab[1]})", ""]
    for v, s in sources.items():
        lines.append(f"  {v}: {s}")
    lines.append("")
    for r in res:
        t = r["t"] if isinstance(r["t"], (int, float)) else f"{r['t'][0]}-{r['t'][1]}"
        lines.append(f"{r['id']:<6} {r['verdict'].upper():<5} {r['flag']:<7} {r['video']:<12} {t:<14} {r['issue']:<28} {r['text']}")
    n = {k: sum(r["verdict"] == k for r in res) for k in VERDICTS}
    broken = [r["id"] for r in res if r["flag"] == "BROKEN"]
    fixed = [r["id"] for r in res if r["flag"] == "FIXED"]
    lines += ["", f"Total: {n['pass']} pass, {n['fail']} fail, {n['skip']} skip of {len(res)}",
              f"Broken (baseline pass, now fail; needs a manager decision): {', '.join(broken) or 'none'}",
              f"Fixed (baseline fail, now pass; update the baseline): {', '.join(fixed) or 'none'}"]
    return "\n".join(lines)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--cases", default=CASES)
    ap.add_argument("--bench", help="a bench run folder with rows.json (default: labBench of the case file, else the newest run)")
    ap.add_argument("--work", action="append", default=[], help="<video>=<detect.py work folder>")
    ap.add_argument("--json", help="write the verdicts to this file")
    a = ap.parse_args(argv)
    data = load(a.cases)
    guard(data)
    work = dict(w.split("=", 1) for w in a.work)
    res, sources = run(data, a.bench, work)
    print(report(res, sources, lab_choice(data, a.bench)))
    if a.json:
        json.dump({"labBench": lab_choice(data, a.bench)[0], "sources": sources, "cases": res}, open(a.json, "w", encoding="utf-8"), indent=1)
    return 1 if any(r["flag"] == "BROKEN" for r in res) else 0


if __name__ == "__main__":
    sys.exit(main())
