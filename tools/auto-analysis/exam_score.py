"""The exam of a new video, part 2 (case-library-process.md, step 2): the answers of the readers -> one line of the exam table.

  python exam_score.py <out folder of exam_draw.py> <answers.tsv> [--limit 0.5] [--table <exam table .tsv>] [--label text]

answers.tsv, tab separated, header: id  answer  x  y  sure  note  tags  kinds
  answer: a letter A-H (the ball in play is at the center of the middle cut-out), `outside` (the ball in play has no letter:
          x y = its place in px of the upper picture of the page as it is on the sheet, 960 x 540), `hidden` (in play, not
          visible), `not_in_play`, `cannot_see`, or `place` (a click of the user on the click page, exam_click.py: x y in px
          of 1920 x 1080, seen = a find within 10 px). The rules are those of the bench (ws/ball-loop/READ.md).
  tags:   optional, the tags of FORMAT.md for the ball, comma separated ("small and far,pale wall").
  kinds:  optional, what the other letters show, for example "A:racket,D:head". Only letters that are not the ball.
Counted for the app (its saved finds, value >= limit):
  seen     a find within 10 px of the ball (25 px when the reader gave the place as `outside`)
  no ball  a find that is not at the ball, joined at 7 px. Its kind comes from the kinds column when a letter is within 7 px,
           else "not looked at". A find at a real ball that is not in play is a kind too ("real ball"), and not a fault.
The moments in the points of the app and the moments outside them are drawn with other chances (30 in about a third of the
time, 10 in the rest), so each part has its own line, and they are never added. The main number is the one in the points.
A ball in play at an outside moment is play that the app missed.
The lines go to stdout and, with --table, are added to the table.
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
    if a == "place" and x and y:                    # a click on the page of the user (exam_click.py): px of 1920 x 1080
        return dict(state="ball", x=float(x), y=float(y), tol=10.0)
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
    per = []
    for m in info["moments"]:
        r = A.get(m["id"])
        C = CD[str(m["id"])]
        p = place(r["answer"], r.get("x"), r.get("y"), C) if r else dict(state="open")
        F = [f for f in joined(rows[rows[:, 0] == m["pic"] - base]) if f[2] >= limit]
        seen = p["state"] == "ball" and any(np.hypot(f[0] - p["x"], f[1] - p["y"]) <= p["tol"] for f in F)
        K = {k.split(":", 1)[0].strip(): k.split(":", 1)[1].strip() for k in (r.get("kinds") or "").split(",") if ":" in k} if r else {}
        false = [f for f in F if not (p["state"] == "ball" and np.hypot(f[0] - p["x"], f[1] - p["y"]) <= p["tol"])]
        kinds = []
        for f in false:
            L = [l for l, c in zip("ABCDEFGH", C) if np.hypot(c[0] - f[0], c[1] - f[1]) <= 7 and l in K]
            kinds.append(K[L[0]] if L else "not looked at")
        tags = [t.strip() for t in (r.get("tags") or "").split(",") if t.strip()] if r else []
        per.append(dict(id=m["id"], bench=m.get("bench"), part=m["part"], state=p["state"], seen=bool(seen), kinds=kinds,
                        tags=tags, x=p.get("x"), y=p.get("y")))
    head = dict(date=datetime.date.today().isoformat(), video=os.path.basename(info["video"]), detector=fname, limit=limit,
                seed=info["seed"], insideSeconds=info.get("insideSeconds"), outsideSeconds=info.get("outsideSeconds"))
    parts = {}
    for part in ("inside", "outside", "bench"):
        P = [q for q in per if q["part"] == part]
        if not P:
            continue
        S = collections.Counter(q["state"] for q in P)
        kinds = collections.Counter(k for q in P for k in q["kinds"])
        real = kinds.pop("real ball", 0)
        parts[part] = dict(moments=len(P), ball=S["ball"], seen=sum(q["seen"] for q in P), hidden=S["hidden"], noBall=S["none"],
                           open=S["open"], findsNoBall=sum(kinds.values()), kinds=dict(kinds), realBall=real,
                           tags=dict(collections.Counter(t for q in P for t in q["tags"])))
    return dict(head, parts=parts), per


NAME = {"inside": "IN THE POINTS of the app (main number)", "outside": "OUTSIDE the points (missed play)",
        "bench": "BENCH moments (test)"}


def text(l):
    """One line for each part: the parts are drawn with other chances, so they are never added."""
    L = []
    for part, v in l["parts"].items():
        L.append(("%s | %s | %s | %s: seen %d of %d | hidden %d | no ball %d | open %d | finds with no ball %d (%s) | "
                  "another real ball %d | tags %s") % (
            l["date"], l["video"], l["detector"], NAME[part], v["seen"], v["ball"], v["hidden"], v["noBall"], v["open"],
            v["findsNoBall"], ", ".join("%s %d" % kv for kv in sorted(v["kinds"].items())) or "-", v["realBall"],
            ", ".join("%s %d" % kv for kv in sorted(v["tags"].items())) or "-"))
    return "\n".join(L)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out"); ap.add_argument("answers")
    ap.add_argument("--limit", type=float, default=0.5)
    ap.add_argument("--table"); ap.add_argument("--label", default="")
    a = ap.parse_args()
    l, per = score(a.out, a.answers, a.limit)
    json.dump(dict(line=l, moments=per), open(os.path.join(a.out, "score.json"), "w"), indent=1)
    t = "\n".join(x + (" | " + a.label if a.label else "") for x in text(l).split("\n"))
    print(t)
    if a.table:
        new = not os.path.exists(a.table)
        with open(a.table, "a", encoding="utf-8") as f:
            if new:
                f.write("line\n")
            f.write(t + "\n")


if __name__ == "__main__":
    main()
