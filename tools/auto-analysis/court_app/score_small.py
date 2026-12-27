"""S5 court into the app: the score of the small run (run_small.py). Reads only.
Vika: for each of the 4 marked far serves (labelServes of serve_truth.json), the far player of each app picture from
2.0 s before to 0.3 s after the contact: inside the doubles court = feet at most 0.5 m outside and court y 9 m or more
(the court of the new run). Today = old_vika.json (master build), new = new_vika.json. Found serves apart.
Yana: the rows (the read of today = the context read, the new read, the server end of the user's point) and the deep
finds in the windows (today = a_speed/full_m1220_s12.json), with truth.py (count only).
Usage: score_small.py [out dir]"""
import json, os, sys
import numpy as np

sys.path.insert(0, r"C:\w\banana-shot\.claude\worktrees\s5-truth\tools\auto-analysis")
import truth as T

B = sys.argv[1] if len(sys.argv) > 1 else r"D:\bananashot-lab\ws\s5\courtapp"
HW, HL = 10.97 / 2, 23.77 / 2
SC = [(-8.23 / 2, -6.40), (8.23 / 2, -6.40), (8.23 / 2, 6.40), (-8.23 / 2, 6.40)]


def court_map(c):
    """RoughServeStage.courtMap: the corners c (COURT4 order) as near-left, near-right, far-right, far-left."""
    src = [(c[0], c[1]), (c[2], c[3]), (c[6], c[7]), (c[4], c[5])]
    a, b = [], []
    for (x, y), (u, v) in zip(src, SC):
        a.append([x, y, 1, 0, 0, 0, -x * u, -y * u]); b.append(u)
        a.append([0, 0, 0, x, y, 1, -x * v, -y * v]); b.append(v)
    m = np.linalg.solve(np.array(a, float), np.array(b, float))
    H = np.append(m, 1.0).reshape(3, 3)

    def f(x, y):
        p = H @ np.array([x, y, 1.0])
        return p[0] / p[2], p[1] / p[2]
    return f


def outside(m):
    return float(np.hypot(max(0.0, abs(m[0]) - HW), max(0.0, abs(m[1]) - HL)))


def in_court(o, y):
    return o is not None and o <= 0.5 and y is not None and y >= 9.0


def vika():
    st = json.load(open(r"D:\bananashot-lab\ws\s4\serve\serve_truth.json"))["matches"]["m1015"]["labelServes"]
    serves = [s for s in st if 3086 <= s["t"] <= 3131 and s["end"] == "far"]
    new = json.load(open(os.path.join(B, "new_vika.json")))
    old = json.load(open(os.path.join(B, "old_vika.json")))
    cm = court_map(new["fileCourt"]) if new["fileCourt"] else None
    pics = []  # (path, t, far player [.., outside, y] or None)
    for r in new["rows"]:
        for p in r["first"]:
            pics.append(("new first", p["t"], p["court"], p["middle"]))
    for i, t, n, f in new["dense"]:
        pics.append(("new second", t, f, None))
    for part, t, n, f in new["deepPictures"]:
        pics.append(("new " + part, t, f, None))
    for part in ("trigger", "dense"):
        for t, n, f in old[part]:
            if f and cm:
                m = cm((f[0] + f[2]) / 2, f[3])
                f = f[:5] + [None, outside(m), m[1]]
            pics.append(("today " + part, t, f or None, None))
    out = []
    for s in serves:
        c = s["t"]
        near = [p for p in pics if c - 2.0 <= p[1] <= c + 0.3]
        paths = {}
        for path, t, f, mid in near:
            d = paths.setdefault(path, dict(pictures=0, far=0, inCourt=0, outside=[]))
            d["pictures"] += 1
            if f:
                d["far"] += 1
                if in_court(f[6], f[7]):
                    d["inCourt"] += 1
                else:
                    d["outside"].append([round(t, 2), None if f[6] is None else round(f[6], 1), None if f[7] is None else round(f[7], 1)])
        wr = [round(f[5], 2) for path, t, f, mid in near if path.startswith("new") and f and f[5] is not None and in_court(f[6], f[7])]
        rows = [r for r in new["rows"] if r["start"] - 2 <= c <= r["end"]]
        finds = [f for f in (new["deep"] or {}).get("finds", []) if c - 1.5 <= f["toss"] <= c + 0.5]
        out.append(dict(serve=c, fault=s["fault"], second=s["second"], paths=paths, serverWristMax=max(wr) if wr else None,
                        rowRead=[(r["start"], r["read"]) for r in rows], deepFinds=finds))
    return dict(serves=out, rows=[(r["start"], r["read"], r["court"] is not None) for r in new["rows"]],
                stepSeconds=new["stepSeconds"], courtSeconds=new["courtSeconds"], deep=new["deep"] and {k: new["deep"][k] for k in ("seconds", "finds", "dropped")},
                todayFinds=old["finds"], todayDropped=old["dropped"])


def yana():
    new = json.load(open(os.path.join(B, "new_yana.json")))
    pts = T.load("m1220")
    rows = []
    for r in new["rows"]:
        p = T.point_at(r["start"] + 1, pts)
        tn = None if p is None else p.serverNear
        old, now = r["ctx"], r["read"]
        rows.append(dict(start=r["start"], n=None if p is None else p.n, truthNear=tn, today=old, now=now, court=r["court"] is not None,
                         changedPictures=sum(1 for q in r["first"] if q["changed"]),
                         rightToday=tn is not None and old[0] == tn, rightNow=tn is not None and now[0] == tn,
                         wrongNow=tn is not None and now[0] is not None and now[0] != tn))
    today = json.load(open(r"D:\bananashot-lab\ws\s5\a_speed\full_m1220_s12.json"))["finds"]
    wins = [tuple(g) for g in new["gaps"]]
    finds = []
    nf = new["deep"]["finds"] if new["deep"] else []
    for f in today:
        if not any(a - 10 <= f["toss"] <= b + 10 for a, b in wins):
            continue
        cls = T.serve_class(f["toss"], f["near"], f["side"], pts)
        m = [g for g in nf if abs(g["toss"] - f["toss"]) <= 1.0]
        g = m[0] if m else None
        finds.append(dict(toss=round(f["toss"], 2), today=[f["near"], f["side"]], cls=cls, now=None if g is None else [g["near"], g["side"]],
                          nowClass=None if g is None else T.serve_class(g["toss"], g["near"], g["side"], pts)))
    extra = [g for g in nf if not any(abs(g["toss"] - f["toss"]) <= 1.0 for f in today)]
    return dict(rows=len(rows), rightToday=sum(r["rightToday"] for r in rows), rightNow=sum(r["rightNow"] for r in rows),
                wrongNow=sum(r["wrongNow"] for r in rows), rightToWrong=[r for r in rows if r["rightToday"] and r["wrongNow"]],
                readChanged=[r for r in rows if r["today"] != r["now"]], pictureChangedRows=[r["start"] for r in rows if r["changedPictures"]],
                courtRows=sum(r["court"] for r in rows), finds=finds, extraFinds=extra,
                stepSeconds=new["stepSeconds"], courtSeconds=new["courtSeconds"], deep=new["deep"] and {k: new["deep"][k] for k in ("seconds", "triggerS", "denseS", "gapSeconds")})


if __name__ == "__main__":
    res = {}
    for name, f in (("vika", vika), ("yana", yana)):
        try:
            res[name] = f()
        except FileNotFoundError as e:
            res[name] = "missing: " + str(e)
    json.dump(res, open(os.path.join(B, "score_small.json"), "w"), indent=1, default=str)
    print(json.dumps(res, indent=1, default=str)[:12000])
