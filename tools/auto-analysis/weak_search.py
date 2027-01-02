"""The search for weak places of the ball detector in a new video (case-library-process.md, step 3).

  python weak_search.py <work folder of an Advanced run> <out folder> [--limit 0.5] [--second finds.npy] [--pictures 12 --video V]
  python weak_search.py <work folder> <out folder> --exam <library folder> --match Oksana      (the exam of the tool)

It reads only what an Advanced run saves (the finds of the app, the flights and events, the points). Each item is a
suspicion, not a fault. The signs (the kinds):
  hole        inside a point, 3 or more pictures (up to 0.5 s) with no find over the limit, and the ball found at both ends;
              the place is between the ends
  event       a bounce or a hit of the flights has no find over the limit within 15 px and 3 pictures
  weak        the best find of a picture is just under the limit (limit - 0.15 to the limit), inside a point
  jump        the best finds of two pictures close in time are more than 80 px apart: one of them is probably not the ball
  lone        a find over the limit with no other find over the limit within 60 px and 6 pictures: probably not a ball
  second      (with --second: finds of a second look in the same form) a find of the second look over the limit with no
              find of the app within 7 px
Not possible from the work folder: the comments of the user in the review (no file has them yet).
Items of one kind closer than 1 s in time are one play. The list keeps the --top strongest plays of each kind (20: about
100 small pictures, what a worker can look at for one video). Output: <out>/list.tsv (kind, time, picture, x, y, reason, items),
sorted by kind and time, and with --pictures N: <out>/<kind>.jpg, a sheet of small pictures of the first N plays of each kind
(the moment, 33 ms before and after, at the place).
The exam (--exam): the share of the plays of the library cases of this match that the list finds (within 1 s), and as the
control the share of the time in the points that the list covers in the same way. The exam passes only when the first is
clearly higher than the second.
"""
import argparse, collections, glob, json, os, sys
import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from exam_draw import app_finds, play_parts

MISS = ("hole", "event", "weak", "second")        # kinds that point to a ball that the app does not see
FALSE = ("jump", "lone")                           # kinds that point to a find that is no ball


def best_per_picture(rows):
    """{picture from the range start: (x, y, value)} of the strongest find of each picture"""
    B = {}
    for q in rows[np.argsort(rows[:, 4])]:
        B[int(q[0])] = (float(q[1]), float(q[2]), float(q[4]))
    return B


def search(work, limit, second=None, windows=None, second_limit=None):
    rows, base, fname = app_finds(work)
    pts = np.load(os.path.join(work, "pts.npy"))
    tt = lambda s: float(pts[min(base + s, len(pts) - 1)])
    r = json.load(open(os.path.join(work, "result.json")))
    pts_in = sorted((p["start"], p["end"]) for p in r.get("rallies", []) + r.get("possible", []))
    if windows:                       # only these pieces [first frame, last frame] count (for example the bench windows)
        pts_in = sorted((float(pts[a]), float(pts[b])) for a, b in windows)
    inside = lambda t: any(a <= t <= b for a, b in pts_in)
    over = rows[rows[:, 4] >= limit]
    B = best_per_picture(over)
    W = best_per_picture(rows)
    items = []
    S = sorted(B)
    # hole
    sup = lambda s, d: any((s + d * k) in B and np.hypot(B[s + d * k][0] - B[s][0], B[s + d * k][1] - B[s][1]) < 60 for k in (1, 2, 3))
    for a, b in zip(S, S[1:]):
        ta, tb = tt(a), tt(b)
        # 3 or more pictures with no find, up to 0.5 s, and the ball found at both ends (a find with a near find before / after)
        if b - a - 1 >= 3 and tb - ta <= 0.5 and inside((ta + tb) / 2) and sup(a, -1) and sup(b, 1):
            m = (a + b) // 2; f = (m - a) / (b - a)
            x = B[a][0] + f * (B[b][0] - B[a][0]); y = B[a][1] + f * (B[b][1] - B[a][1])
            items.append(("hole", tt(m), base + m, x, y, "no find over %.2f for %d pictures (place: between the ends)" % (limit, b - a - 1), b - a - 1))
    # jump
    for a, b in zip(S, S[1:]):
        if b - a <= 3 and inside(tt(a)):
            d = np.hypot(B[a][0] - B[b][0], B[a][1] - B[b][1])
            if d > 80:
                items.append(("jump", tt(b), base + b, B[b][0], B[b][1], "%.0f px from the find %d pictures before" % (d, b - a),
                              min(B[a][2], B[b][2])))
    # lone
    sl = over[:, 0].astype(int)
    for q in over:
        t = tt(int(q[0]))
        if not inside(t):
            continue
        m = (np.abs(sl - int(q[0])) <= 6) & (sl != int(q[0])) & (np.hypot(over[:, 1] - q[1], over[:, 2] - q[2]) <= 60)
        if not m.any():
            items.append(("lone", t, base + int(q[0]), float(q[1]), float(q[2]), "value %.2f, no other find near it" % q[4], float(q[4])))
    # weak
    for s, (x, y, v) in W.items():
        if limit - 0.15 <= v < limit and s not in B and inside(tt(s)):
            items.append(("weak", tt(s), base + s, x, y, "best value %.2f" % v, v))
    # event
    F = json.load(open(glob.glob(os.path.join(work, "fullflights_s0.35*.json"))[0]))
    for e in F.get("events", []):
        if e.get("kind") not in ("bounce", "hit") or not e.get("px") or not inside(e["t"]):
            continue
        p = int(np.searchsorted(pts, e["t"])) - base
        m = (np.abs(sl - p) <= 3) & (np.hypot(over[:, 1] - e["px"][0], over[:, 2] - e["px"][1]) <= 15)
        if not m.any():
            items.append(("event", e["t"], base + p, e["px"][0], e["px"][1], "%s with no find near it" % e["kind"], e.get("conf") or 0.0))
    # second look
    if second:
        R2 = np.load(second)
        for q in R2[R2[:, 4] >= (second_limit or limit)]:
            t = tt(int(q[0]))
            a = rows[rows[:, 0] == q[0]]
            if inside(t) and not (len(a) and (np.hypot(a[:, 1] - q[1], a[:, 2] - q[2]) <= 7).any()):
                items.append(("second", t, base + int(q[0]), float(q[1]), float(q[2]), "second look %.2f, no find of the app" % q[4], float(q[4])))
    # plays: items of one kind closer than 1 s
    plays = []
    for k in sorted({i[0] for i in items}):
        L = sorted([i for i in items if i[0] == k], key=lambda i: i[1])
        grp = []
        for i in L:
            if grp and i[1] - grp[-1][1] > 1.0:
                plays.append((max(grp, key=lambda g: g[6])[:6], len(grp), max(g[6] for g in grp))); grp = []
            grp.append(i)
        if grp:
            plays.append((max(grp, key=lambda g: g[6])[:6], len(grp), max(g[6] for g in grp)))
    return plays, pts_in, fname


def top(plays, n):
    """the n strongest plays of each kind (strength: hole = length, jump = the lower value of the two finds, lone and weak
    and second = value, event = the certainty of the event); n = 0 keeps all"""
    if not n:
        return plays
    out = []
    for k in sorted({p[0][0] for p in plays}):
        out += sorted([p for p in plays if p[0][0] == k], key=lambda p: -p[2])[:n]
    return out


def exam(plays, pts_in, library, match, pts):
    """share of the case plays of this match that a listed play finds (1 s), and the same share for the time in the points"""
    C = collections.defaultdict(list)
    for f in glob.glob(os.path.join(library, "*", "case.json")):
        c = json.load(open(f))
        if c.get("match") != match:
            continue
        C[c["play"]] += [float(pts[p["frame"]]) for p in c["pictures"] if p.get("role") == "judged"]
    T = {k: np.array(sorted(p[0][1] for p in plays if p[0][0] == k)) for k in {p[0][0] for p in plays}}
    near = lambda k, t: len(T.get(k, [])) and np.abs(T[k] - t).min() <= 1.0
    out = {}
    for name, kinds in [("miss kinds", MISS), ("false-find kinds", FALSE), ("all kinds", MISS + FALSE)] + [(k, (k,)) for k in sorted(T)]:
        hit = [p for p, ts in C.items() if any(near(k, t) for t in ts for k in kinds)]
        grid = np.concatenate([np.arange(a, b, 0.1) for a, b in pts_in])
        ctrl = float(np.mean([any(near(k, t) for k in kinds) for t in grid])) if len(grid) else 0.0
        out[name] = dict(found=len(hit), plays=len(C), share=len(hit) / max(1, len(C)), control=ctrl,
                         missed=sorted(set(C) - set(hit)) if name in ("miss kinds", "all kinds") else None)
    return out


def sheets(plays, out, video, work, n):
    import cv2
    sys.path.insert(0, "D:/bananashot-lab/cases/tools")
    import common
    common.VID["search"] = video; common._P["search"] = np.load(os.path.join(work, "pts.npy"))
    for k in sorted({p[0][0] for p in plays}):
        L = [p for p in plays if p[0][0] == k][:n]
        T = []
        for (kind, t, pic, x, y, why), cnt, _ in L:
            g = {f: z for f, z in common.decode("search", pic - 2, pic + 2, want={pic - 2, pic, pic + 2})}
            row = []
            for q in (pic - 2, pic, pic + 2):
                X = int(min(max(0, 2 * x - 80), 3840 - 160)); Y = int(min(max(0, 2 * y - 60), 2160 - 120))
                row.append(cv2.resize(g[q][Y:Y + 120, X:X + 160], (200, 150), interpolation=cv2.INTER_CUBIC))
            im = np.hstack(row)
            cv2.putText(im, "%.2f s  %s  (%d)" % (t, why[:40], cnt), (4, 14), 0, 0.42, (0, 0, 0), 3)
            cv2.putText(im, "%.2f s  %s  (%d)" % (t, why[:40], cnt), (4, 14), 0, 0.42, (0, 255, 255), 1)
            T.append(im)
        if T:
            if len(T) % 2:
                T.append(np.zeros_like(T[0]))
            cv2.imwrite(os.path.join(out, "%s.jpg" % k), np.vstack([np.hstack(T[i:i + 2]) for i in range(0, len(T), 2)]),
                        [cv2.IMWRITE_JPEG_QUALITY, 85])



def net_line(work):
    """the image line of the net on the ground (1920 px): two points, from the court homography (image -> court, the net at
    court y = 0); None without a court"""
    f = os.path.join(work, "court.json")
    if not os.path.exists(f):
        return None
    Hi = np.linalg.inv(np.array(json.load(open(f))["H"]))
    P = [Hi @ np.array([x, 0.0, 1.0]) for x in (-6.0, 6.0)]
    return [(q[0] / q[2], q[1] / q[2]) for q in P]


def measures(plays, work, video):
    """simple measures of each place, for the groups: the width of the yellow part (1920 px; 0 = no yellow part), the
    brightness of the place against the ring around it, the distance to the nearest player box (pose of the nearest second)
    and the distance to the net line"""
    import cv2
    sys.path.insert(0, "D:/bananashot-lab/cases/tools")
    import common
    common.VID["search"] = video; common._P["search"] = np.load(os.path.join(work, "pts.npy"))
    pts = common._P["search"]
    pose = np.load(os.path.join(work, "pose.npy")) if os.path.exists(os.path.join(work, "pose.npy")) else None
    kf = np.loadtxt(os.path.join(work, "kf_times.csv")) if pose is not None else None
    net = net_line(work)
    out = []
    for (k, t, pic, x, y, why), n, st in plays:
        im = next(common.decode("search", pic, pic))[1]
        X, Y = int(round(2 * x)), int(round(2 * y))
        c = im[max(0, Y - 30):Y + 31, max(0, X - 30):X + 31]
        h = cv2.cvtColor(c, cv2.COLOR_BGR2HSV)
        m = ((h[:, :, 0] >= 20) & (h[:, :, 0] <= 50) & (h[:, :, 1] >= 60) & (h[:, :, 2] >= 80)).astype(np.uint8)
        nn, lab_, stt, cen = cv2.connectedComponentsWithStats(m)
        cy, cx = Y - max(0, Y - 30), X - max(0, X - 30)
        best = [i for i in range(1, nn) if np.hypot(cen[i][0] - cx, cen[i][1] - cy) <= 12]
        width = max((stt[i, 2] + stt[i, 3]) / 4 for i in best) if best else 0.0          # mean side / 2 = 1920 px
        g = cv2.cvtColor(c, cv2.COLOR_BGR2GRAY).astype(float)
        yy, xx = np.mgrid[:g.shape[0], :g.shape[1]]
        r = np.hypot(yy - cy, xx - cx)
        bright = float(g[r <= 5].mean() - g[(r >= 12) & (r <= 24)].mean())
        dp = None
        if pose is not None:
            sec = int(np.argmin(np.abs(kf - t))) + 1          # kf/00001.jpg = the first line of kf_times.csv = pose number 1
            P = pose[(pose[:, 0] == sec) & (pose[:, 5] >= 0.3)]
            if len(P):
                dx = np.maximum(np.maximum(P[:, 1] - x, 0), x - P[:, 3]); dy = np.maximum(np.maximum(P[:, 2] - y, 0), y - P[:, 4])
                dp = float(np.hypot(dx, dy).min())
        dn = None
        if net:
            (ax, ay), (bx, by) = net
            dn = float(abs((by - ay) * x - (bx - ax) * y + bx * ay - by * ax) / np.hypot(bx - ax, by - ay))
        out.append(dict(kind=k, t=round(t, 2), pic=pic, x=round(x, 1), y=round(y, 1), why=why, items=n, strength=st,
                        width=round(width, 1), bright=round(bright, 1), player=None if dp is None else round(dp),
                        net=None if dn is None else round(dn)))
    return out


def group_of(m):
    """the group of a place by the simple measures (no reason of a fault, only what the picture shows)"""
    size = "no yellow" if m["width"] == 0 else ("small" if m["width"] < 4 else "large")
    light = "bright" if m["bright"] > 15 else ("dark" if m["bright"] < -15 else "even")
    where = "player" if m["player"] is not None and m["player"] < 30 else ("net" if m["net"] is not None and m["net"] < 40 else "open")
    return "%s / %s / %s" % (size, light, where)


def pick(M, n):
    """n places: the strongest of each group (strength as a rank inside its kind), group by group in turn"""
    for k in {m["kind"] for m in M}:
        L = sorted([m for m in M if m["kind"] == k], key=lambda m: -m["strength"])
        for i, m in enumerate(L):
            m["rank"] = i / max(1, len(L))
    G = collections.defaultdict(list)
    for m in M:
        m["group"] = group_of(m); G[m["group"]].append(m)
    for g in G.values():
        g.sort(key=lambda m: m["rank"])
    out = []
    while len(out) < n and any(G.values()):
        for g in sorted(G, key=lambda g: -len(G[g])):
            if G[g] and len(out) < n:
                out.append(G[g].pop(0))
    return out

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("work"); ap.add_argument("out")
    ap.add_argument("--limit", type=float, default=0.5)
    ap.add_argument("--second")
    ap.add_argument("--pictures", type=int, default=0); ap.add_argument("--video")
    ap.add_argument("--exam"); ap.add_argument("--match")
    ap.add_argument("--windows", help="a JSON list of [first frame, last frame]: only these pieces count")
    ap.add_argument("--second-limit", type=float)
    ap.add_argument("--pick", type=int, default=0, help="measure all places, group them and pick this number for a look (pick.json)")
    ap.add_argument("--top", type=int, default=20, help="the strongest plays of each kind that the list keeps (0 = all)")
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    plays, pts_in, fname = search(a.work, a.limit, a.second, json.load(open(a.windows)) if a.windows else None, a.second_limit)
    every = plays
    plays = top(plays, a.top)
    with open(os.path.join(a.out, "list.tsv"), "w", encoding="utf-8") as f:
        f.write("kind\ttime\tpicture\tx\ty\treason\titems\n")
        for (k, t, pic, x, y, why), n, _ in plays:
            f.write("%s\t%.2f\t%d\t%.1f\t%.1f\t%s\t%d\n" % (k, t, pic, x, y, why, n))
    c = collections.Counter(p[0][0] for p in plays)
    print("finds:", fname, "| plays by kind:", dict(sorted(collections.Counter(p[0][0] for p in every).items())),
          "| kept (top %d of each kind):" % a.top, dict(sorted(c.items())), "| points:", len(pts_in))
    if a.exam:
        E = exam(plays, pts_in, a.exam, a.match, np.load(os.path.join(a.work, "pts.npy")))
        json.dump(E, open(os.path.join(a.out, "exam.json"), "w"), indent=1)
        for k, v in E.items():
            print("EXAM %-17s case plays found %2d of %2d = %3.0f %% | control (time in the points covered) %3.0f %%%s" % (
                k, v["found"], v["plays"], 100 * v["share"], 100 * v["control"], " | not found: " + ", ".join(v["missed"]) if v["missed"] else ""))
    if a.pictures:
        sheets(plays, a.out, a.video, a.work, a.pictures)
    if a.pick:
        M = measures(every, a.work, a.video)
        json.dump(M, open(os.path.join(a.out, "measures.json"), "w"), indent=0)
        P = pick(M, a.pick)
        json.dump(P, open(os.path.join(a.out, "pick.json"), "w"), indent=1)
        print("groups:", dict(collections.Counter(m["group"] for m in M)))
        print("picked:", dict(collections.Counter(m["group"] for m in P)))


if __name__ == "__main__":
    main()
