"""The exam of a new video, part 2 (case-library-process.md, step 2): the answers of the readers -> one line of the exam table.

  python exam_score.py <out folder of exam_draw.py> <answers.tsv> [--limit 0.5] [--table <exam table .tsv>] [--label text]

answers.tsv, tab separated, header: id  answer  x  y  sure  note  tags  kinds
  answer: a letter A-H (the ball in play is at the center of the middle cut-out), `outside` (the ball in play has no letter:
          x y = its place in px of the upper picture of the page as it is on the sheet, 960 x 540), `hidden` (in play, not
          visible), `not_in_play`, `cannot_see`. The rules are those of the bench (ws/ball-loop/READ.md).
  tags:   optional, the tags of FORMAT.md for the ball, comma separated ("small and far,pale wall").
  kinds:  optional, what the other letters show, for example "A:racket,D:head". Only letters that are not the ball.
Counted for the app (its saved finds, value >= limit):
  seen     a find within 10 px of the ball (25 px when the reader gave the place as `outside`)
  no ball  a find that is not at the ball, joined at 7 px. Its kind comes from the kinds column when a letter is within 7 px,
           else "not looked at". A find at a real ball that is not in play is a kind too ("real ball"), and not a fault.
  outside  moments in the time outside the points of the app with a ball in play: play that the app missed.
The line goes to stdout and, with --table, is added to the table (one line for each video).
"""
import argparse, collections, csv, datetime, json, os, sys
import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from exam_draw import app_finds

PAGE = 1920 / 960      # px of 1920 for 1 px of the upper picture on the sheet


def place(a, x, y, C):
    a = (a or "").strip()
    if len(a) == 1 and a in "ABCDEFGH" and "ABCDEFGH".index(a) < len(C):
        c = C["ABCDEFGH".index(a)]
        return dict(state="ball", x=c[0], y=c[1], tol=10.0)
    if a == "outside" and x and y:
        return dict(state="ball", x=float(x) * PAGE, y=float(y) * PAGE, tol=25.0)
    return dict(state={"hidden": "hidden", "not_in_play": "none"}.get(a, "open"))


def joined(r):
    """finds of one picture joined at 7 px: [x, y, best value]"""
    J = []
    for q in r[np.argsort(-r[:, 4])]:
        for j in J:
            if np.hypot(q[1] - j[0], q[2] - j[1]) <= 7:
                break
        else:
            J.append([float(q[1]), float(q[2]), float(q[4])])
    return J


def score(out, answers, limit):
    info = json.load(open(os.path.join(out, "moments.json")))
    CD = json.load(open(os.path.join(out, "cand.json")))
    rows, base, fname = app_finds(info["work"])
    A = {int(r["id"]): r for r in csv.DictReader(open(answers, encoding="utf-8-sig"), delimiter="\t")}
    S = collections.Counter(); kinds = collections.Counter(); tags = collections.Counter(); per = []
    for m in info["moments"]:
        r = A.get(m["id"])
        C = CD[str(m["id"])]
        p = place(r["answer"], r.get("x"), r.get("y"), C) if r else dict(state="open")
        F = [f for f in joined(rows[rows[:, 0] == m["pic"] - base]) if f[2] >= limit]
        seen = p["state"] == "ball" and any(np.hypot(f[0] - p["x"], f[1] - p["y"]) <= p["tol"] for f in F)
        S[p["state"]] += 1
        S["seen"] += seen
        if p["state"] == "ball" and m["part"] == "outside":
            S["outside ball"] += 1
        K = {k.split(":", 1)[0].strip(): k.split(":", 1)[1].strip() for k in (r.get("kinds") or "").split(",") if ":" in k} if r else {}
        false = [f for f in F if not (p["state"] == "ball" and np.hypot(f[0] - p["x"], f[1] - p["y"]) <= p["tol"])]
        for f in false:
            L = [l for l, c in zip("ABCDEFGH", C) if np.hypot(c[0] - f[0], c[1] - f[1]) <= 7 and l in K]
            kinds[K[L[0]] if L else "not looked at"] += 1
        for t in (r.get("tags") or "").split(",") if r else []:
            if t.strip():
                tags[t.strip()] += 1
        per.append(dict(id=m["id"], bench=m.get("bench"), state=p["state"], seen=bool(seen), false=len(false),
                        x=p.get("x"), y=p.get("y")))
    real = kinds.pop("real ball", 0)
    line = dict(date=datetime.date.today().isoformat(), video=os.path.basename(info["video"]), detector=fname, limit=limit,
                seed=info["seed"], moments=len(info["moments"]), ball=S["ball"], seen=S["seen"], hidden=S["hidden"],
                noBall=S["none"], open=S["open"], outsideWithBall=S["outside ball"],
                outsideMoments=sum(m["part"] == "outside" for m in info["moments"]),
                findsNoBall=sum(kinds.values()), kinds=dict(kinds), realBall=real, tags=dict(tags))
    return line, per


def text(l):
    return ("%s | %s | %s | seen %d of %d | hidden %d | no ball %d | open %d | outside the points: %d of %d with a ball | "
            "finds with no ball %d (%s) | another real ball %d | tags %s") % (
        l["date"], l["video"], l["detector"], l["seen"], l["ball"], l["hidden"], l["noBall"], l["open"], l["outsideWithBall"],
        l["outsideMoments"], l["findsNoBall"], ", ".join("%s %d" % kv for kv in sorted(l["kinds"].items())) or "-", l["realBall"],
        ", ".join("%s %d" % kv for kv in sorted(l["tags"].items())) or "-")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out"); ap.add_argument("answers")
    ap.add_argument("--limit", type=float, default=0.5)
    ap.add_argument("--table"); ap.add_argument("--label", default="")
    a = ap.parse_args()
    l, per = score(a.out, a.answers, a.limit)
    json.dump(dict(line=l, moments=per), open(os.path.join(a.out, "score.json"), "w"), indent=1)
    t = text(l) + (" | " + a.label if a.label else "")
    print(t)
    if a.table:
        new = not os.path.exists(a.table)
        with open(a.table, "a", encoding="utf-8") as f:
            if new:
                f.write("line\n")
            f.write(t + "\n")


if __name__ == "__main__":
    main()
