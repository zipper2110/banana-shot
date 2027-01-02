"""The moments of an exam go into the case library as ordinary play (cases/ball/FORMAT.md, version 3).

  python exam_library.py <exam out folder> <answers.tsv> <dest folder> --prefix oks [--reader S2] [--training K1=false,e38=false]

For each read moment (not "open") it writes <dest>/<prefix>-exam-<id>/case.json and piece.mp4 (a stream copy of the video,
checked picture by picture with framemd5 against the full video). dest is a folder of the worker; the owner of the library
copies the cases in. Heavy: it decodes about 2 s of 4K video for each moment; run it in the heavy lock.
Places:
- the reader's place (a letter = the place of the candidate; outside = a click on the sheet) is moved to the centre of the
  yellow part within 8 px, if there is one (tol 3 px); else it stays (tol 6 px). widthPx = the yellow part (0 if none).
- the 2 other pictures of the app group (p+2, p+4) are not read: their ball is the yellow part nearest to the read place within
  40 px with 0.6 to 1.6 times the width of the read ball ("truthSource": "script, not read", tol 6), else "state": "unread". A find there is then neither right nor false.
"""
import argparse, csv, hashlib, json, os, subprocess, sys
import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, "D:/bananashot-lab/cases/tools")
import common
from exam_score import place

STATE = {"hidden": "hidden", "not_in_play": "none", "cannot_see": "unseen"}


def yellow(im, x, y, r):
    """centre (1920 px) and width (1920 px) of the yellow part nearest to (x, y) within r px, or None"""
    import cv2
    X, Y, R = int(2 * x), int(2 * y), int(2 * r)
    x0, y0 = max(0, X - R), max(0, Y - R)
    c = im[y0:Y + R + 1, x0:X + R + 1]
    h = cv2.cvtColor(c, cv2.COLOR_BGR2HSV)
    m = ((h[:, :, 0] >= 20) & (h[:, :, 0] <= 50) & (h[:, :, 1] >= 60) & (h[:, :, 2] >= 80)).astype(np.uint8)
    n, _, st, cen = cv2.connectedComponentsWithStats(m)
    best = None
    for i in range(1, n):
        if st[i, 4] < 3:
            continue
        d = np.hypot(cen[i][0] + x0 - X, cen[i][1] + y0 - Y) / 2
        if d <= r and (best is None or d < best[0]):
            best = (d, (cen[i][0] + x0) / 2, (cen[i][1] + y0) / 2, max(st[i, 2], st[i, 3]) / 2)
    return best


def key_before(video, t):
    """the time of the last key picture at t or earlier"""
    out = subprocess.run(["ffprobe", "-v", "error", "-select_streams", "v:0", "-skip_frame", "nokey", "-read_intervals",
                          "%.3f%%%.3f" % (max(0, t - 8), t + 0.01), "-show_entries", "frame=pts_time", "-of", "csv=p=0", video],
                         capture_output=True, text=True).stdout.split()
    K = [float(k) for k in out if k and float(k) <= t + 1e-6]
    return max(K)


def md5s(cmd, n):
    """framemd5 lines of the first n pictures that the ffmpeg input part cmd gives"""
    out = subprocess.run(cmd + ["-an", "-frames:v", str(n), "-f", "framemd5", "-"], capture_output=True, text=True).stdout
    return [l.split(",")[-1].strip() for l in out.splitlines() if l and not l.startswith("#") and l.split(",")[0].strip() == "0"]


def piece(video, pts, f0, f1, folder):
    """stream copy from the last key picture 0.3 s or more before f0 to 0.3 s after f1; returns the fields of case.json"""
    k = key_before(video, float(pts[f0]) - 0.3)
    first = int(np.searchsorted(pts, k - 1e-4))
    last = int(np.searchsorted(pts, float(pts[f1]) + 0.3))
    path = os.path.join(folder, "piece.mp4")
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-ss", "%.3f" % (k + 0.002), "-i", video, "-t", "%.3f" % (pts[last] - k + 0.05),
                    "-map", "0:v:0", "-c", "copy", "-avoid_negative_ts", "make_zero", path], check=True)
    n = last - first + 1
    full = md5s(common.ffmpeg_exact(video, float(pts[first]), n)[:-7], n)
    got = md5s(["ffmpeg", "-v", "error", "-i", path, "-map", "0:v:0"], n)
    assert full == got[:len(full)] and len(full) == n, ("piece differs", folder, len(full), len(got))
    return {"piece": "piece.mp4", "pieceFirst": first, "pieceTimes": [round(float(t), 6) for t in pts[first:last + 1]],
            "pieceMd5": full}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out"); ap.add_argument("answers"); ap.add_argument("dest")
    ap.add_argument("--prefix", required=True); ap.add_argument("--reader", default="S2")
    ap.add_argument("--training", default="", help="for example K1=false,e38=false (not given = null)")
    a = ap.parse_args()
    info = json.load(open(os.path.join(a.out, "moments.json")))
    CD = json.load(open(os.path.join(a.out, "cand.json")))
    A = {int(r["id"]): r for r in csv.DictReader(open(a.answers, encoding="utf-8-sig"), delimiter="\t")}
    video = info["video"]; pts = np.load(os.path.join(info["work"], "pts.npy"))
    common.VID["exam"] = video; common._P["exam"] = pts
    training = {k: {"true": True, "false": False}.get(v) for k, v in (x.split("=") for x in a.training.split(",") if "=" in x)}
    n = 0
    for m in info["moments"]:
        r = A.get(m["id"])
        if not r:
            continue
        C = CD[str(m["id"])]
        p = dict(state="unseen") if r["answer"] == "cannot_see" else place(r["answer"], r.get("x"), r.get("y"), C)
        if p["state"] == "open":
            continue
        f = m["pic"]; grp = [f, f + 2, f + 4]
        G = dict(common.decode("exam", f, f + 4, want=set(grp)))
        K = {k.split(":", 1)[0].strip(): k.split(":", 1)[1].strip() for k in (r.get("kinds") or "").split(",") if ":" in k}
        others = [{"what": "another real ball (reader)", "x": round(c[0], 1), "y": round(c[1], 1)}
                  for l, c in zip("ABCDEFGH", C) if K.get(l) == "real ball"]
        pics = []
        for q in grp:
            d = {"frame": q, "t": round(float(pts[q]), 6), "role": "judged" if q == f else "context"}
            if p["state"] != "ball":
                d["truth"] = {"state": STATE.get(r["answer"], "none")} if q == f else {"state": "unread"}
                d["truthSource"] = "reader" if q == f else "not read"
            elif q == f:
                y = yellow(G[q], p["x"], p["y"], 8)
                x0, y0 = (y[1], y[2]) if y else (p["x"], p["y"])
                d["truth"] = {"state": "ball", "x": round(x0, 1), "y": round(y0, 1), "tol": 3 if y else 6}
                d["truthSource"] = "reader (blind sheet), moved to the centre of the yellow part" if y else "reader (blind sheet)"
                d["widthPx"] = round(y[3], 1) if y else 0
                last = (x0, y0); w0 = y[3] if y else 0
            else:
                y = yellow(G[q], last[0], last[1], 40)
                if y and w0 and 0.6 * w0 <= y[3] <= 1.6 * w0:      # the same ball: a yellow part of about the same width
                    d["truth"] = {"state": "ball", "x": round(y[1], 1), "y": round(y[2], 1), "tol": 6}
                    d["truthSource"] = "script, not read: the yellow part nearest to the read place"
                    d["widthPx"] = round(y[3], 1); last = (y[1], y[2])
                else:
                    d["truth"] = {"state": "unread"}; d["truthSource"] = "not read"
            if q == f:
                d["otherBalls"] = others
                d["tags"] = [t.strip() for t in (r.get("tags") or "").split(",") if t.strip()]
                if r.get("note"):
                    d["note"] = r["note"]
            pics.append(d)
        cid = "%s-exam-%02d" % (a.prefix, m["id"])
        folder = os.path.join(a.dest, cid); os.makedirs(folder, exist_ok=True)
        case = {"id": cid, "play": cid, "part": "ordinary", "title": "exam moment %d of %s" % (m["id"], os.path.basename(video)),
                "match": info.get("match") or a.prefix, "video": os.path.basename(video), "size": [3840, 2160],
                "fps": 60, "group": grp, "training": training, "choseLimit": [],
                "chosen": {"how": "by lot", "seed": info["seed"], "inPoint": m["part"] == "inside", "tool": "exam_draw.py"},
                "reader": a.reader, "blind": True, "pictures": pics}
        case.update(piece(video, pts, grp[0], grp[-1], folder))
        json.dump(case, open(os.path.join(folder, "case.json"), "w"), indent=1)
        n += 1
    print("cases", n, "->", a.dest)


if __name__ == "__main__":
    main()
