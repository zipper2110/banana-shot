"""The link between the exam (exam_draw.py, exam_score.py, exam_library.py) and the blind click page of the user (ball_click.py).

  python exam_click.py list <out folder of exam_draw.py> <list.json>
      The list for `ball_click.py build <list.json> <work>/pts.npy <page folder>`: each moment of the exam once, in an order by
      lot (seed of the exam + 1), so the user cannot tell the moments in the points from the moments outside them.
      n = the id of the exam moment; frame = its picture (index of <work>/pts.npy); group = [frame, frame + 2, frame + 4].
  python exam_click.py answers <out folder of exam_draw.py> <user.json of the page> <answers.tsv>
      The answers table of exam_score.py and exam_library.py (header: id answer x y sure note tags kinds):
        ball    -> answer "place", x y = the click in px of 1920 x 1080 (exam_score: seen = a find within 10 px)
        none    -> not_in_play;  hidden -> hidden;  unsure -> cannot_see;  no answer -> no line (the moment stays open).
      The first answer of a moment counts. A repeat (the page shows some moments two times) only measures how exact the clicks
      are: the distance of the two places is printed, and a different state is printed too.
      Also printed: the time of the user (the steps between two answers, a step over 120 s is a pause and does not count).
"""
import argparse, csv, datetime, json, os, random, statistics, sys

import numpy as np

STATE = {"none": "not_in_play", "hidden": "hidden", "unsure": "cannot_see"}
HEAD = ["id", "answer", "x", "y", "sure", "note", "tags", "kinds"]
PAUSE = 120.0


def make_list(out, dest):
    info = json.load(open(os.path.join(out, "moments.json"), encoding="utf-8"))
    pts = np.load(os.path.join(info["work"], "pts.npy"))
    M = [dict(n=int(m["id"]), t=round(float(pts[m["pic"]]), 6), frame=int(m["pic"]),
              group=[int(m["pic"]), int(m["pic"]) + 2, int(m["pic"]) + 4]) for m in info["moments"]]
    random.Random(int(info["seed"]) + 1).shuffle(M)
    L = {"video": info["video"], "exam": os.path.abspath(out),
         "note": "exam moments (exam_draw.py, seed %s) for the blind click page; n = the exam id; order by lot (seed + 1)" % info["seed"],
         "moments": M}
    json.dump(L, open(dest, "w", encoding="utf-8"), indent=1)
    return L


def user_time(answers):
    T = sorted(datetime.datetime.fromisoformat(a["at"]) for a in answers if a.get("at"))
    steps = [(b - a).total_seconds() for a, b in zip(T, T[1:])]
    work = [s for s in steps if s <= PAUSE]
    return dict(answers=len(T), minutes=round(sum(work) / 60, 1), medianSeconds=round(statistics.median(work), 1) if work else None,
                pauses=len(steps) - len(work))


def make_answers(out, user, dest):
    info = json.load(open(os.path.join(out, "moments.json"), encoding="utf-8"))
    ids = {int(m["id"]) for m in info["moments"]}
    U = json.load(open(user, encoding="utf-8"))
    A = sorted(U.get("answers", {}).values(), key=lambda a: a["k"])
    first, rep, rows = {}, [], []
    for a in A:
        n = int(a["n"])
        if n not in ids:
            raise ValueError("the answer is not a moment of this exam", a)
        if n in first:
            rep.append((first[n], a))
            continue
        first[n] = a
    for n in sorted(first):
        a = first[n]
        if a["state"] == "ball":
            r = dict(id=n, answer="place", x=a["x"], y=a["y"], sure="yes")
        else:
            r = dict(id=n, answer=STATE[a["state"]], sure="no" if a["state"] == "unsure" else "yes")
        r["note"] = "click page, %s" % U.get("reader", "the user")
        rows.append(r)
    with open(dest, "w", encoding="utf-8", newline="") as f:
        w = csv.DictWriter(f, HEAD, delimiter="\t")
        w.writeheader()
        for r in rows:
            w.writerow(r)
    R = []
    for a, b in rep:
        d = None
        if a["state"] == b["state"] == "ball":
            d = round(float(np.hypot(a["x"] - b["x"], a["y"] - b["y"])), 1)
        R.append(dict(id=int(a["n"]), first=a["state"], again=b["state"], px1920=d))
    return dict(moments=len(ids), answered=len(rows), open=len(ids) - len(rows), repeats=R, time=user_time(A))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    a = sub.add_parser("list"); a.add_argument("out"); a.add_argument("dest")
    b = sub.add_parser("answers"); b.add_argument("out"); b.add_argument("user"); b.add_argument("dest")
    x = ap.parse_args()
    if x.cmd == "list":
        L = make_list(x.out, x.dest)
        print("moments", len(L["moments"]), "->", x.dest)
    else:
        print(json.dumps(make_answers(x.out, x.user, x.dest), indent=1))


if __name__ == "__main__":
    main()
