"""A159 follow-up (gap program, S2): the Basic-light chain ("ballPass" false: the rally model "base" on audio, mel and
DINO; no court, ball or pose) against the chain with the ball pass, scored with the same rules. Read only: it writes
only the --out file.

Arms (the same scoring for both):
  base   rally_model.predict(mid, "base") (lab: the fold model that did not see the match; held out and iPhone: the
         full model, the seeds that exist) and chain.segments(prob, None, cfg) as detect.py does with no ball pass.
  ball   the rows of a bench run (lab, held out) and the result.json of the iPhone work folder (the chain of today).
Scores: lab and held out against gt.json (lab.match_points: overlap >= 50 % of the shorter span): marked points
found, rows, false rows, short points (marked under 5 s) found, start and end error (median). iPhone: iphone_bench
compare (iphone_truth.json): points found, false rows, fault clips given as a point.

Usage: python base_bench.py --lab-bench DIR --heldout-bench DIR --iphone-work DIR --out FILE.json
"""
import argparse, json, os, sys
import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
SHORT_S = 5.0


def gt_score(mid, rows, t0=None, t1=None):
    """Rows against the marked points of mid. t0, t1: only the rows inside this span count (the run range)."""
    import lab
    rows = [r for r in rows if (t0 is None or r["end"] > t0) and (t1 is None or r["start"] < t1)]
    gt = lab.gt_points(mid)
    pairs = lab.match_points([(r["start"], r["end"]) for r in rows], gt)
    hit = {gi for gi, _ in pairs}
    short = [i for i, g in enumerate(gt) if g[1] - g[0] < SHORT_S]
    ds = [abs(rows[j]["start"] - gt[gi][0]) for gi, j in pairs]
    de = [abs(rows[j]["end"] - gt[gi][1]) for gi, j in pairs]
    return {"marked": len(gt), "found": len(pairs), "rows": len(rows), "false": len(rows) - len(pairs),
            "short": len(short), "shortFound": sum(i in hit for i in short),
            "startMed": round(float(np.median(ds)), 2) if ds else None, "endMed": round(float(np.median(de)), 2) if de else None}


def base_rows(mid, fold, t0=0.0, t1=None):
    import rally_model, chain, pipeline
    prob = rally_model.predict(mid, "base", fold=fold)
    seg, _ = chain.segments(prob, None, pipeline.CFG, t0, t1)
    return chain.rally_rows(seg)


def bench_rows(folder, set_name):
    return json.load(open(os.path.join(folder, "rows.json")))[set_name]


def total(per):
    keys = ("marked", "found", "rows", "false", "short", "shortFound")
    return {k: sum(m[k] for m in per.values()) for k in keys}


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("--lab-bench", required=True, help="a bench folder with the Lab LOMO rows (the ball arm)")
    ap.add_argument("--heldout-bench", required=True, help="a bench folder with the Held-out rows (the ball arm)")
    ap.add_argument("--iphone-work", required=True, help="the iPhone work folder (result.json and the features)")
    ap.add_argument("--out", required=True)
    a = ap.parse_args(argv)
    import platform_cfg
    platform_cfg._cache["device"] = "cpu"            # as the lab set of bench.py: the rally model on the CPU
    import lab, pipeline, iphone_bench
    out = {"lab": {}, "heldout": {}, "iphone": {}}

    lab_ball = bench_rows(a.lab_bench, "Lab LOMO")
    for mid in pipeline.WINDOWS:
        s, d = pipeline.WINDOWS[mid]
        out["lab"][mid] = {"base": gt_score(mid, base_rows(mid, mid, s, s + d)), "ball": gt_score(mid, lab_ball[mid])}

    held_ball = bench_rows(a.heldout_bench, "Held-out")
    for mid in held_ball:
        res = json.load(open(os.path.join(lab.mdir(mid), "result.json")))
        rng = res.get("range")
        t0, t1 = (rng[0], rng[1]) if rng else (0.0, None)
        out["heldout"][mid] = {"base": gt_score(mid, base_rows(mid, None, t0, t1), t0, t1),
                               "ball": gt_score(mid, held_ball[mid], t0, t1), "range": rng}

    # iPhone: the features of the app work folder, as detect.py reads them (MID "job"; read only)
    work = os.path.abspath(a.iphone_work)
    res = json.load(open(os.path.join(work, "result.json")))
    lab.MATCHES["job"] = {"id": "job", "video": res["video"]}
    lab.mdir = lambda m, _o=lab.mdir: work if m == "job" else _o(m)
    rng = res.get("range")
    t0, t1 = (rng[0], rng[1]) if rng else (0.0, None)
    truth = iphone_bench.load_json(iphone_bench.TRUTH)
    for arm, rows in (("base", base_rows("job", None, t0, t1)), ("ball", res["rallies"])):
        r, _ = iphone_bench.compare(truth, rows)
        out["iphone"][arm] = r
    out["iphone"]["range"] = rng

    for name in ("lab", "heldout"):
        out[name + "Total"] = {arm: total({m: v[arm] for m, v in out[name].items()}) for arm in ("base", "ball")}
    json.dump(out, open(a.out, "w"), indent=1, default=float)
    for name in ("lab", "heldout"):
        for mid, v in out[name].items():
            print(name, mid, "base", v["base"], "| ball", v["ball"])
        print(name, "TOTAL", out[name + "Total"])
    print("iphone base", json.dumps(out["iphone"]["base"])[:600])
    print("iphone ball", json.dumps(out["iphone"]["ball"])[:600])
    return 0


if __name__ == "__main__":
    sys.exit(main())
