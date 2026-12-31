"""Ball coverage of each point: how much of the flight of the ball did we SEE?

For each picture from the serve hit to the end of the point, the tool gives the last stage that still has a ball:
  found   the model has a find in this picture (it can be a wrong object),
  linked  a find of this picture is in a moving track (ball_tracks.link + moving),
  path    a find of this picture is in the one selected path (ball_events.select),
  flight  a find of this picture is near a fitted flight ("ball" of overlay.json: the path that the app shows).
"coverage" = flight. Only a seen place counts, never a predicted one. Coverage alone can grow with wrong objects: also
look at a sample of the new places (--new), and count the hand labels again.

The bounds of the points are fixed in one points file, so that a changed serve or end does not change the measure.
A point can have "play": [[hit, dead], ...], the times in which the ball is in play (a serve hit to the deciding bounce,
net hit or last touch). Then only these times count: a clip also holds the time before the serve and the players who
walk after the rally. "missing" = the seconds in play with no seen ball.

Usage:
  python ball_coverage.py points <work> <out points.json> [--edl edl.json] [--overlay o.json] [--result r.json]
  python ball_coverage.py play <points.json> <play.tsv> <out points.json>     (columns: point, hit, dead; "not clear" stays out)
  python ball_coverage.py run <work> <points.json> <out.json> [--overlay o.json] [--blobs file.npy]
  python ball_coverage.py compare <before.json> <after.json> [--new out.json] [--min 0.02]
<work>: a work folder of detect.py (read only). run needs the switches of the run in the environment, because it
links the finds again with the code of now.
"""
import argparse, bisect, glob, json, os
import numpy as np

STAGES = ("found", "linked", "path", "flight")
GAP_S = 0.15            # a gap of the seen ball that we list


def load(p):
    return json.load(open(p, encoding="utf-8"))


def pick(work, given, name):
    return given or os.path.join(work, name)


def make_points(edl, overlay, result):
    """[{point, start, end, near}] : the serve hit (the first detected serve of the server's end, else the row start) to
    the end of the point (the mark or the row, the earlier one). The rule of the first measure of the manager."""
    out = []
    for n, p in enumerate(edl, 1):
        a0, z = p["startMs"] / 1000, p["endMs"] / 1000
        x = min(result["rallies"], key=lambda q: abs(q["start"] - 0.5 - a0))
        s = [v["t"] for v in overlay["serves"] if x["start"] - 1 <= v["t"] <= x["start"] + 3.5 and v["near"] == x["serverNear"]]
        a = s[0] if s else x["start"]
        out.append({"point": n, "start": round(a, 3), "end": round(max(a + 0.5, min(z, x["end"])), 3), "serveSeen": bool(s)})
    return out


def add_play(points, tsv):
    """The points with a clear play time, each with "play". A point with one row that is not clear stays out."""
    import csv
    by, out = {}, []
    for r in csv.DictReader(open(tsv, encoding="utf-8"), delimiter="\t"):
        try:
            by.setdefault(int(r["point"]), []).append([float(r["hit"]), float(r["dead"])])
        except ValueError:
            by.setdefault(int(r["point"]), []).append(None)
    for p in points:
        w = by.get(p["point"])
        if w and all(w):
            out.append(dict(p, play=sorted(w)))
    return out


def inside(t, spans):
    """Which of the sorted times t are in one of the spans."""
    m = np.zeros(len(t), bool)
    for a, z in spans:
        m |= (t >= a - 1e-3) & (t < z - 1e-3)
    return m


def stage_rows(work, blobs):
    """(rows, times of the rows, linked, path): the finds, and for each find if it is in a moving track and in the path.
    The chunks are those of ball_full.run; a find belongs to the chunk of its own time."""
    import ball_3d, ball_events, ball_full, ball_tracks, lab
    name = os.path.basename(blobs)
    start = int(name.split("_")[1])
    old = lab.mdir
    lab.mdir = lambda m: work if m == "job" else old(m)
    try:
        tt = ball_full.clock("job", start)
    finally:
        lab.mdir = old
    d = np.load(blobs)
    d = d[np.argsort(d[:, 0], kind="stable")]
    fr = np.minimum(d[:, 0].astype(int), len(tt) - 1)
    ft = tt[fr]
    linked, path = np.zeros(len(d), bool), np.zeros(len(d), bool)
    dur = int(name.split("_")[2])
    for c in np.arange(0.0, dur, ball_full.CHUNK):
        a, b = max(0.0, c - ball_full.PAD), min(float(dur), c + ball_full.CHUNK + ball_full.PAD)
        i0, i1 = np.searchsorted(ft, start + a), np.searchsorted(ft, start + b)
        if i1 - i0 < 8:
            continue
        rows = d[i0:i1]
        keep = ball_3d.still_mask(rows) if ball_3d.STILL_MASK else np.ones(len(rows), bool)
        key = {(float(r[0]), float(r[1]), float(r[2])): i0 + i for i, r in enumerate(rows) if keep[i]}
        mv = ball_tracks.moving(ball_tracks.link(rows[keep]))
        own = lambda i: start + c <= ft[i] < start + c + ball_full.CHUNK
        for flag, tracks in ((linked, mv), (path, [ball_events.select(mv)] if mv else [])):
            for t in tracks:
                for r in t:
                    i = key.get((float(r[0]), float(r[1]), float(r[2])))
                    if i is not None and own(i):
                        flag[i] = True
    return d, ft, tt, linked, path


def gaps(times, a, z):
    """The times with no seen ball: [(from, to)] of GAP_S or more between a and z."""
    e = [a] + list(times) + [z]
    return [(round(x, 3), round(y, 3)) for x, y in zip(e, e[1:]) if y - x >= GAP_S]


def longest_gap(seen, spans):
    """The longest time with no seen ball in play, also when it is shorter than GAP_S. One picture step is no gap."""
    d = [y - x for a, z in spans for e in [[a] + [t for t in seen if a - 1e-3 <= t < z - 1e-3] + [z]] for x, y in zip(e, e[1:])]
    return round(max([v for v in d if v > 0.025], default=0.0), 2)


def run(work, points, overlay, blobs):
    d, ft, tt, linked, path = stage_rows(work, blobs)
    # The app shows a place of one of the finds: the time (ms) and the place identify the picture.
    ball = np.array([r[:3] for r in overlay["ball"]], float).reshape(-1, 3)
    out = []
    for p in points:
        spans = p.get("play") or [[p["start"], p["end"]]]
        a, z = spans[0][0], spans[-1][1]
        pics = tt[np.searchsorted(tt, a - 1e-3):np.searchsorted(tt, z - 1e-3)]
        pics = pics[inside(pics, spans)]
        n = len(pics)
        if not n:
            continue
        i0, i1 = np.searchsorted(ft, a - 1e-3), np.searchsorted(ft, z - 1e-3)
        T = {"found": np.unique(ft[i0:i1]), "linked": np.unique(ft[i0:i1][linked[i0:i1]]), "path": np.unique(ft[i0:i1][path[i0:i1]])}
        T = {s: v[inside(v, spans)] for s, v in T.items()}
        seen = ball[inside(ball[:, 0], spans)]
        T["flight"] = seen[:, 0]
        g = [x for u, v in spans for x in gaps(T["flight"][inside(T["flight"], [[u, v]])], u, v)]
        row = dict(p, pictures=n, longest=longest_gap(T["flight"], spans))
        for s in STAGES:
            row[s] = round(min(1.0, len(T[s]) / n), 4)
        row["seconds"] = round(sum(v - u for u, v in spans), 2)
        row["missing"] = round((1 - row["flight"]) * row["seconds"], 2)
        row["gaps"] = [dict(t0=x, t1=y, s=round(y - x, 2), **{s: round(min(1.0, float(((T[s] > x + 1e-3) & (T[s] < y - 1e-3)).sum() / max(1, ((pics > x + 1e-3) & (pics < y - 1e-3)).sum()))), 2)
                                                             for s in STAGES[:3]}) for x, y in g]
        row["seen"] = [[round(float(t), 3), round(float(x), 1), round(float(y), 1)] for t, x, y in seen]
        out.append(row)
    return out


def summary(rows, name=""):
    c = np.array([r["flight"] for r in rows])
    s = " ".join(f"{k} {100 * np.mean([r[k] for r in rows]):.1f} %" for k in STAGES)
    t = sum(r["pictures"] for r in rows)
    print(f"{name}points {len(rows)} | mean of the points: {s} | coverage median {100 * np.median(c):.1f} %, by pictures "
          f"{100 * sum(r['flight'] * r['pictures'] for r in rows) / t:.1f} % | 80 % or more: {(c >= .8).sum()}, under 40 %: {(c < .4).sum()}"
          + (f" | {sum(r['seconds'] for r in rows):.0f} s, missing {sum(r['missing'] for r in rows):.0f} s" if "missing" in rows[0] else ""))


def new_places(b, a, px=15.0):
    """The seen places of a (after) with no place of b (before) within 10 ms and px pixels: [point, t, x, y, moved]."""
    out = []
    for q, r in zip(b, a):
        tb = [s[0] for s in q["seen"]]
        for t, x, y in r["seen"]:
            i = bisect.bisect_left(tb, t - 0.010)
            near = [s for s in q["seen"][i:i + 3] if abs(s[0] - t) <= 0.010]
            if not any(np.hypot(s[1] - x, s[2] - y) <= px for s in near):
                out.append([r["point"], t, x, y, bool(near)])
    return out


def compare(b, a, least=0.02):
    by = {r["point"]: r for r in a}
    b = [r for r in b if r["point"] in by]
    a = [by[r["point"]] for r in b]
    summary(b, "before: "); summary(a, "after:  ")
    d = sorted(((r["flight"] - q["flight"], q, r) for q, r in zip(b, a)), key=lambda x: x[0])
    worse = [x for x in d if x[0] <= -least]
    print(f"better by {100 * least:.0f} % or more: {sum(x[0] >= least for x in d)} | worse: {len(worse)}")
    for v, q, r in worse + d[::-1][:15]:
        print(f"  point {r['point']:3d} at {int(r['start'] // 60)}:{r['start'] % 60:04.1f}  {100 * q['flight']:5.1f} -> {100 * r['flight']:5.1f} %  ({100 * v:+.1f})  longest gap {q['longest']:.1f} -> {r['longest']:.1f} s")
    nw = new_places(b, a)
    print(f"new places: {len(nw)} (in a picture with another place before: {sum(x[4] for x in nw)})")
    return nw


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("cmd", choices=["points", "play", "run", "compare"]); ap.add_argument("files", nargs="+")
    for o in ("--edl", "--overlay", "--result", "--blobs", "--new"):
        ap.add_argument(o)
    ap.add_argument("--min", type=float, default=0.02)
    o = ap.parse_args()
    if o.cmd == "points":
        w, out = o.files
        json.dump(make_points(load(o.edl)["points"], load(pick(w, o.overlay, "overlay.json")), load(pick(w, o.result, "result.json"))), open(out, "w"), indent=1)
    elif o.cmd == "play":
        pts, tsv, out = o.files
        r = add_play(load(pts), tsv)
        json.dump(r, open(out, "w"), indent=1)
        print(f"points with a clear play time: {len(r)}, {sum(z - a for p in r for a, z in p['play']):.0f} s in play")
    elif o.cmd == "run":
        w, pts, out = o.files
        r = run(w, load(pts), load(pick(w, o.overlay, "overlay.json")), o.blobs or sorted(glob.glob(os.path.join(w, "wasb_*_k2.npy")))[-1])
        json.dump(r, open(out, "w"))
        summary(r)
        for q in sorted(r, key=lambda q: -q["missing"])[:22]:
            print(f"  point {q['point']:3d} at {int(q['start'] // 60)}:{q['start'] % 60:04.1f}  {q['seconds']:4.1f} s, missing {q['missing']:4.1f} s  " + "  ".join(f"{s} {100 * q[s]:3.0f} %" for s in STAGES) + f"  longest gap {q['longest']:.1f} s")
    else:
        nw = compare(load(o.files[0]), load(o.files[1]), o.min)
        if o.new:
            json.dump(nw, open(o.new, "w"))
