"""A139 (gap program, M3): a simulation of round 1 of the staged detection on cached data. It runs no stage.

Round 1 finds the players on the court once each second (the 1 fps pictures). A stretch of seconds with no player on
the court is not part of a rally, so the later stages (ball, net mask, net band, flights) can skip it. This script
reads the existing pose.npy (YOLOX-m person boxes and RTMPose keypoints on the 1 fps pictures) and the court model, and
gives for each video:
  - the share of the labeled rally seconds where the 1 fps pictures show no player on the court, or no player in one
    half (the misses of round 1);
  - for each skip rule (a stretch of N s or more, a pad of P s at each end) the share of the span that round 1 skips,
    the labeled points (and fault clips) that touch a skipped second (must be 0), and the time it saves in the later
    stages (from stage_times.json, else from the mean seconds of each stage for each video second of the videos that
    have them).

A person is on the court when its foot point (the ankles, else the bottom of the box) is in |x| <= 8 m and
|y| <= 17 m of the court model (the rule of feat_players.py: the court with its run-off). The court model: the window
of court_track.json that holds the second when it is ok, else court.json.

Usage: python round1_skip.py [--json out.json]
"""
import argparse, json, os, sys
import numpy as np
import lab

X_MAX, Y_MAX = 8.0, 17.0
# A143: a person in a serve position: |y| from Y0 to Y1 (around the baseline at 11.885 m), |x| <= X1 (near the center
# mark). A second is kept from PRE s before to KEEP s after each second with a person in a serve position; the rest
# is skipped in stretches of MIN_SKIP s or more ("no point can start here").
SERVE_BOXES = {"loose": (10.5, 15.0, 5.0), "tight": (11.0, 14.0, 4.5)}
SERVE_KEEP = (10, 20, 30)
SERVE_PRE, SERVE_MIN = 3, 10
BENCH = None                                          # (|y| below, |x| above): the chairs at the net post, not on the court
RULES = [(10, 3), (20, 5), (30, 5), (60, 5)]          # (min stretch s, pad s)
LATER = ("ball", "netmask", "netband", "flights")     # the stages that round 1 lets skip seconds
IPHONE = r"D:/bananashot-lab/app/iPhone 2026-03-17 (auto)-00bf91bf"
IPHONE_TRUTH = os.path.join(lab.HERE, "iphone_truth.json")


def court_models(folder):
    """[(t0, t1, H)] of the ok windows of court_track.json, and the H of court.json (or None)."""
    wins = []
    f = os.path.join(folder, "court_track.json")
    if os.path.exists(f):
        for w in json.load(open(f)):
            if w.get("ok"):
                wins.append((w["t0"], w["t1"], np.array(w["H"])))
    c = os.path.join(folder, "court.json")
    base = np.array(json.load(open(c))["H"]) if os.path.exists(c) else None
    return wins, base


def foot(row):
    k = row[6:].reshape(17, 3)
    ank = k[[15, 16]]
    if ank[:, 2].min() > 0.35:
        return ank[:, 0].mean(), ank[:, 1].max()
    return (row[1] + row[3]) / 2, row[4]


def on_court(folder, n):
    """For each second: (persons on the court in the half y < 0, in the half y >= 0), and a mask of the seconds with a
    court model (a second with no model is not known: round 1 never skips it)."""
    wins, base = court_models(folder)
    rows = lab.pose_by_second(folder, n)
    out = np.zeros((n, 2), dtype=np.int16)
    known = np.zeros(n, dtype=bool)
    serve = {k: np.zeros(n, dtype=bool) for k in SERVE_BOXES}
    for s in range(n):
        H = next((h for t0, t1, h in wins if t0 <= s < t1), base)
        if H is None:
            continue
        known[s] = True
        for r in rows[s]:
            fx, fy = foot(r)
            p = H @ np.array([fx, fy, 1.0])
            if abs(p[2]) < 1e-9:
                continue
            x, y = p[0] / p[2], p[1] / p[2]
            for k, (y0, y1, x1) in SERVE_BOXES.items():
                if y0 <= abs(y) <= y1 and abs(x) <= x1:
                    serve[k][s] = True
            if abs(x) <= X_MAX and abs(y) <= Y_MAX and not (BENCH and abs(y) < BENCH[0] and abs(x) > BENCH[1]):
                out[s, 0 if y < 0 else 1] += 1
    return out, known, serve


def stretches(bad, min_len, pad):
    """The seconds to skip: runs of bad seconds of min_len or more, each made shorter by pad at both ends."""
    skip = np.zeros(len(bad), dtype=bool)
    s = 0
    while s < len(bad):
        if not bad[s]:
            s += 1
            continue
        e = s
        while e < len(bad) and bad[e]:
            e += 1
        if e - s >= min_len:
            a, b = s + pad, e - pad
            if b > a:
                skip[a:b] = True
        s = e
    return skip


def per_second_cost(times_by_video):
    """The mean seconds of the later stages for each video second, over the videos that have stage times."""
    vals = [sum(t.get(k, 0.0) for k in LATER) / span for t, span in times_by_video if span > 0]
    return float(np.mean(vals)) if vals else None


def video(name, folder, n, span, points, faults, times):
    oc, known, serve = on_court(folder, n)
    total = oc.sum(1)
    both = (oc[:, 0] > 0) & (oc[:, 1] > 0)
    s = np.arange(n)
    in_span = (s >= span[0]) & (s < span[1]) & known
    rally = np.zeros(n, dtype=bool)
    for a, b in points:
        rally[int(a):min(n, int(np.ceil(b)))] = True
    rally &= in_span
    res = {"video": name, "seconds": int(in_span.sum()), "rallySeconds": int(rally.sum()),
           "missNone": round(float((total[rally] == 0).mean()), 4) if rally.any() else None,
           "missHalf": round(float((~both[rally]).mean()), 4) if rally.any() else None,
           "times": times, "rules": []}
    starts = [int(a) for a, b in points] + [int(a) for a, b in faults]
    res["serveMiss"] = {k: round(float(np.mean([not v[max(0, t - SERVE_PRE):t + 2].any() for t in starts])), 4)
                        for k, v in serve.items()} if starts else None
    variants = [(kind, bad, min_len, pad) for kind, bad in (("none", total == 0), ("half", ~both)) for min_len, pad in RULES]
    for k, v in serve.items():
        for keep in SERVE_KEEP:
            kept = np.zeros(n, dtype=bool)
            for t in np.flatnonzero(v):
                kept[max(0, t - SERVE_PRE):t + keep + 1] = True
            variants.append((f"serve-{k}-keep{keep}", ~kept, SERVE_MIN, 0))
    for kind, bad, min_len, pad in variants:
        if True:
            skip = stretches(bad & in_span, min_len, pad)
            hit = [i for i, (a, b) in enumerate(points) if skip[int(a):min(n, int(np.ceil(b)))].any()]
            fhit = [i for i, (a, b) in enumerate(faults) if skip[int(a):min(n, int(np.ceil(b)) + 1)].any()]
            res["rules"].append({"kind": kind, "min": min_len, "pad": pad, "skip": int(skip.sum()),
                                 "share": round(float(skip.sum() / max(1, in_span.sum())), 4),
                                 "pointsHit": len(hit), "faultsHit": len(fhit), "hitStarts": [points[i][0] for i in hit][:8]})
    return res


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--json")
    ap.add_argument("--box", help="X_MAX,Y_MAX in meters (default 8,17: the court with its run-off)")
    ap.add_argument("--bench", help="|y| below,|x| above: a person there sits at the net post (for example 2.5,5.6)")
    a = ap.parse_args(argv)
    global X_MAX, Y_MAX, BENCH
    if a.box:
        X_MAX, Y_MAX = map(float, a.box.split(","))
    if a.bench:
        BENCH = tuple(map(float, a.bench.split(",")))
    out = []
    for mid in [m for m in lab.MATCHES if lab.MATCHES[m].get("project")]:
        folder = lab.mdir(mid)
        if not (os.path.exists(os.path.join(folder, "pose.npy")) and os.path.exists(os.path.join(folder, "gt.json"))):
            print(mid, "skipped: no pose.npy or gt.json")
            continue
        if not any(os.path.exists(os.path.join(folder, f)) for f in ("court.json", "court_track.json")):
            print(mid, "skipped: no court model")
            continue
        n = lab.n_seconds(mid)
        pts = [(p[0], p[1]) for p in lab.gt_points(mid)]
        tf = os.path.join(folder, "stage_times.json")
        times = json.load(open(tf)) if os.path.exists(tf) else None
        g = json.load(open(os.path.join(folder, "gt.json"), encoding="utf-8"))
        fl = [(f["startMs"] / 1000.0, f["endMs"] / 1000.0) for f in g.get("faults", [])]
        r = video(mid + (" (held out)" if mid in lab.TEST_ONLY else ""), folder, n, lab.eval_span(mid), pts, fl, times)
        r["fullSeconds"] = n
        out.append(r)
    if os.path.exists(os.path.join(IPHONE, "pose.npy")):
        truth = json.load(open(IPHONE_TRUTH, encoding="utf-8"))
        n = lab.video_seconds(IPHONE)
        res = json.load(open(os.path.join(IPHONE, "result.json"), encoding="utf-8"))
        span = tuple(res.get("range") or (0, n))
        pts = [(p["start"], p["end"]) for p in truth["points"] if not p.get("fault")]
        faults = [(p["start"], p["end"]) for p in truth["points"] if p.get("fault")]
        r = video("iPhone IMG_0004", IPHONE, n, span, pts, faults, json.load(open(os.path.join(IPHONE, "stage_times.json"))))
        r["fullSeconds"] = n
        r["ballSpan"] = list(span)
        out.append(r)
    # The cost of the later stages for each second of the span that the ball stage ran on.
    cost = per_second_cost([(r["times"], r.get("ballSpan", [0, r["fullSeconds"]])[1] - r.get("ballSpan", [0, 0])[0])
                            for r in out if r["times"]])
    for r in out:
        span = r.get("ballSpan", [0, r["fullSeconds"]])
        own = sum(r["times"].get(k, 0.0) for k in LATER) / (span[1] - span[0]) if r["times"] else cost
        r["laterPerSecond"] = round(own, 3) if own else None
        for rule in r["rules"]:
            rule["savedS"] = round(rule["skip"] * own) if own else None
        print(f'{r["video"]}: serve-position miss at the point starts {r["serveMiss"]}')
        print(f'{r["video"]}: span {r["seconds"]} s, rally {r["rallySeconds"]} s; rally seconds with no player on the '
              f'court {r["missNone"]}, with a half empty {r["missHalf"]}; later stages {r["laterPerSecond"]} s/s')
        for rule in r["rules"]:
            print(f'  {rule["kind"]:4} >= {rule["min"]:2} s pad {rule["pad"]}: skip {rule["skip"]} s ({rule["share"]:.1%}), '
                  f'saved {rule["savedS"]} s, points hit {rule["pointsHit"]} {rule["hitStarts"]}, faults hit {rule["faultsHit"]}')
    if a.json:
        json.dump(out, open(a.json, "w"), indent=1)


if __name__ == "__main__":
    sys.exit(main())
