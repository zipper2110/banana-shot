"""The exam of a new video, part 1 (case-library-process.md, step 2): draw the moments and make the blind sheets.

  python exam_draw.py <video> <work folder of an Advanced run> <out folder> --seed N [--n 40] [--outside 10]
  python exam_draw.py <video> <work folder> <out folder> --seed N --bench A --bench-match Oksana     (a test on moments that readers read already)

Play time (the app can miss a point, so we do not draw only inside the points of the app):
  inside  = the points and the possible points of the app (result.json "rallies" and "possible"), each 1 s longer at both ends;
  outside = the rest of the analysed range (result.json "range").
  The script draws n - outside moments in the inside time and `outside` moments in the outside time, each at an equal chance
  in time. moments.json keeps the seconds of both parts, so a result can be weighted. A ball in play at an outside moment is
  play that the app missed.
A moment is a picture of the video (the app reads each picture of a 60 fps video). Videos with uneven picture times
(pts_video.npy, Vlad) are not supported.

Candidates on a page (no model names, random order): the saved finds of the app at this picture (all values, joined at 7 px,
the strongest first), and places that move (ball size, round, brighter or darker than both pictures 33 ms before and after; ball colour first).
Up to 8 letters. The page is the page of the bench (pages.py, the same reader rules: ws/ball-loop/READ.md), made smaller
to the real 4K detail, 2 pages on one sheet.
Output: moments.json, cand.json (the letters), pages/NNNN.jpg, sheets/sheet_NN.jpg, list.txt. Nothing is written elsewhere.
"""
import argparse, ast, glob, json, os, random, subprocess, sys
import numpy as np, cv2

LAB = "D:/bananashot-lab/"
PAGES = LAB + "ws/ball-loop/pages.py"            # the bench pages (S5): page() and cands() are used, not written again
COMMON = LAB + "cases/tools"                      # the case builder (S3): decode()


def bench_functions():
    """page() and cands() of pages.py, without its main part (the file is a script)."""
    src = open(PAGES, encoding="utf-8").read()
    mod = ast.parse(src)
    keep = [n for n in mod.body if isinstance(n, ast.FunctionDef) and n.name in ("page", "cands")]
    g = {"np": np, "cv2": cv2, "os": os}
    exec(compile(ast.Module(body=keep, type_ignores=[]), PAGES, "exec"), g)
    return g


def app_finds(work):
    """(rows, first picture): rows = [picture from the range start, x, y, support, value] of the saved finds of the app."""
    S = sorted(glob.glob(os.path.join(work, "wasb_*_s0.35_ball_*_k2.npy")))
    if not S:
        sys.exit("no saved finds of the app in " + work)
    start = float(os.path.basename(S[-1]).split("_")[1])
    pts = np.load(os.path.join(work, "pts.npy"))
    return np.load(S[-1]), int(np.searchsorted(pts, start - 1e-6)) if start > 0 else 0, os.path.basename(S[-1])


def play_parts(work):
    r = json.load(open(os.path.join(work, "result.json")))
    a, z = r["range"]
    iv = sorted((max(a, p["start"] - 1), min(z, p["end"] + 1)) for p in r.get("rallies", []) + r.get("possible", []))
    inside = []
    for s, e in iv:
        if inside and s <= inside[-1][1]:
            inside[-1][1] = max(inside[-1][1], e)
        else:
            inside.append([s, e])
    outside, t = [], a
    for s, e in inside:
        if s > t:
            outside.append([t, s])
        t = max(t, e)
    if t < z:
        outside.append([t, z])
    return inside, outside


def draw_in(parts, n, rng):
    L = np.array([e - s for s, e in parts])
    if n == 0 or L.sum() <= 0:
        return []
    u = np.sort(rng.random(n)) * L.sum()
    c = np.concatenate([[0], np.cumsum(L)])
    out = []
    for v in u:
        i = int(np.searchsorted(c, v, side="right") - 1)
        out.append(parts[i][0] + v - c[i])
    return out


def moving(a, b, c, near, k=8):
    """Places (x, y in px of 1920) where b differs from both a and c in the same direction: a round spot of ball size."""
    g = [cv2.resize(cv2.cvtColor(z, cv2.COLOR_BGR2GRAY), (1920, 1080), interpolation=cv2.INTER_AREA).astype(np.int16) for z in (a, b, c)]
    hsv = cv2.cvtColor(cv2.resize(b, (1920, 1080), interpolation=cv2.INTER_AREA), cv2.COLOR_BGR2HSV)
    yellow = (hsv[..., 0] >= 20) & (hsv[..., 0] <= 50) & (hsv[..., 1] >= 50) & (hsv[..., 2] >= 80)      # ball colour
    d1, d2 = g[1] - g[0], g[1] - g[2]
    same = np.sign(d1) == np.sign(d2)
    d = np.where(same, np.minimum(np.abs(d1), np.abs(d2)), 0).astype(np.uint8)
    m = (d >= 18).astype(np.uint8)
    n, lab, st, ce = cv2.connectedComponentsWithStats(m)
    C = []
    for i in range(1, n):
        x, y, w, h, area = st[i]
        if not (3 <= area <= 500) or max(w, h) > 3 * max(1, min(w, h)) + 2:
            continue
        if any(np.hypot(ce[i][0] - p[0], ce[i][1] - p[1]) <= 7 for p in near):
            continue
        sel = lab == i
        C.append([float(ce[i][0]), float(ce[i][1]), float(d[sel].mean()) * (0.1 + float(yellow[sel].mean())) / (1 + area / 60)])
    return sorted(C, key=lambda q: -q[2])[:k]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("video"); ap.add_argument("work"); ap.add_argument("out")
    ap.add_argument("--seed", type=int, required=True)
    ap.add_argument("--n", type=int, default=40)
    ap.add_argument("--outside", type=int, default=10)
    ap.add_argument("--bench", help="draw from the read moments of this bench set (a test with known answers)")
    ap.add_argument("--bench-match", help="with --bench: the match of this video in bench.json (for example Oksana)")
    ap.add_argument("--finds", type=int, default=4, help="at most this many letters from the finds; the rest: moving places")
    A = ap.parse_args()
    if os.path.exists(os.path.join(A.work, "pts_video.npy")):
        sys.exit("uneven picture times (pts_video.npy): not supported")
    os.makedirs(os.path.join(A.out, "pages"), exist_ok=True); os.makedirs(os.path.join(A.out, "sheets"), exist_ok=True)
    rng = np.random.default_rng(A.seed)
    pts = np.load(os.path.join(A.work, "pts.npy"))
    rows, base, fname = app_finds(A.work)
    inside, outside = play_parts(A.work)
    if A.bench:
        J = json.load(open(LAB + "ws/ball-loop/bench.json"))
        if not A.bench_match:
            sys.exit("--bench needs --bench-match")
        B = [m for m in J["moments"] if m["set"] == A.bench and m["match"] == A.bench_match]
        B = [B[i] for i in sorted(rng.permutation(len(B))[:A.n])]
        M = [dict(id=i + 1, pic=int(m["pic"]), t=float(pts[m["pic"]]), part="bench", bench=m["id"]) for i, m in enumerate(B)]
    else:
        T = [(t, "inside") for t in draw_in(inside, A.n - A.outside, rng)] + [(t, "outside") for t in draw_in(outside, A.outside, rng)]
        T.sort()
        M = [dict(id=i + 1, pic=int(np.argmin(np.abs(pts - t))), t=float(t), part=p) for i, (t, p) in enumerate(T)]
        for m in M:
            m["t"] = float(pts[m["pic"]])
    info = dict(video=A.video, work=A.work, finds=fname, seed=A.seed, n=A.n, bench=A.bench,
                insideSeconds=sum(e - s for s, e in inside), outsideSeconds=sum(e - s for s, e in outside), moments=M)
    json.dump(info, open(os.path.join(A.out, "moments.json"), "w"), indent=1)
    sys.path.insert(0, COMMON)
    import common
    common.VID["exam"] = A.video; common._P["exam"] = pts
    G = bench_functions(); G["out"] = os.path.join(A.out, "pages"); G["ROWS"] = [rows]
    CD = {}
    for m in M:
        p = m["pic"]
        pics = {f: z for f, z in common.decode("exam", p - 2, p + 2, want={p - 2, p, p + 2})}
        a, b, c = pics[p - 2], pics[p], pics[p + 2]
        F = G["cands"]({"i0": base}, p)[:A.finds]
        C = [[x, y] for x, y, _ in F] + [[x, y] for x, y, _ in moving(a, b, c, [q[:2] for q in F], 8 - len(F))]
        random.Random(A.seed * 100000 + m["id"]).shuffle(C)
        CD[str(m["id"])] = C
        G["page"](dict(id=m["id"], win="exam", t=m["t"]), a, b, c, [q + [0] for q in C])
        print("moment", m["id"], "picture", p, "letters", len(C), flush=True)
    json.dump(CD, open(os.path.join(A.out, "cand.json"), "w"))
    L = []
    for k in range(0, len(M), 2):
        two = [cv2.resize(cv2.imread(os.path.join(A.out, "pages", "%04d.jpg" % m["id"])), (960, 1020), interpolation=cv2.INTER_AREA) for m in M[k:k + 2]]
        if len(two) == 1:
            two.append(np.full_like(two[0], 40))
        s = np.hstack([two[0], np.full((1020, 8, 3), 255, np.uint8), two[1]])
        f = "sheet_%02d.jpg" % (k // 2 + 1); cv2.imwrite(os.path.join(A.out, "sheets", f), s, [cv2.IMWRITE_JPEG_QUALITY, 90])
        L.append("%s\t%s" % (f, " ".join("%04d" % m["id"] for m in M[k:k + 2])))
    open(os.path.join(A.out, "list.txt"), "w").write("\n".join(L) + "\n")
    print("moments", len(M), "sheets", len(L), "| inside %.0f s, outside %.0f s" % (info["insideSeconds"], info["outsideSeconds"]))


if __name__ == "__main__":
    main()
