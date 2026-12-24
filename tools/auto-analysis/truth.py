"""One full truth for each match, and one way to match a find to it (gap program, the user, 2026-12-21).

Rules (docs/auto-analysis/gap-program.md, "Scoring method: one full truth for every count"):
  1. Every recall and false-row count uses this truth: all final points of the match (kept rows, kept
     possible-point rows, points added by hand) with a winner. NONE marks (no winner) are used for no training and
     no check (the user, 2026-12-21): load() leaves them out, and a find on a NONE span is its own class, "on a
     NONE mark", not found and not false.
  2. A find matches a point by overlap with the point span [start, end], with a stated tolerance
     (TOL_S, or the tol argument). Never by a distance to the point start.
  3. load() counts the points of the final project again and stops when the truth file differs.
  4. Each report names the truth: use describe(mid), for example
     "truth m1220.json: 157 points with a winner; NONE marks excluded 3 (#119, #120, #160)".

Truth files: <lab>/ws/s4/truth/<mid>.json (BANANASHOT_TRUTH overrides the folder). Each point:
  n        the point number in the app (1 = the first point in time)
  id       the point id of the project
  start    the start in seconds of video time (the final mark)
  end      the end in seconds (the final mark)
  winner   "P1", "P2" or "NONE"
  server   "P1", "P2" or None (no server mark in the project): the app score rules (sides.py port of ScoringEngine)
  side     "deuce" or "ad" (the serve side of the score)
  near     the player at the near end at this point ("P1", "P2" or None when not known)
  serverNear  True when the server is at the near end, None when not known (ENDS_OVERRIDE replaces the rule for
           the points where the players did not change ends as the rule says)
  origin   "row" (a kept detector row), "possible" (a kept possible-point row) or "hand" (added by hand);
           "hand" for all points of the hand-marked lab matches

Sources (the final projects):
  lab matches   <lab>/data/<mid>/gt.json (prep.write_gt from the project edl.json and score.json, with the lab
                fixes after it; fault and let clips are not points). near from <lab>/data/<mid>/ends.json
                (serverNearRules: the score and the ends rule; singles only).
  m1220         <lab>/ws/s3/m1220/edl.json and score.json (the author's final project, E496), and its
                autodetect/import-*.json for the origin. Yana (P2) is near at the start (S3, E496: 95 of 98
                sure reads agree with this and the normal change of ends).

Use:
  import truth
  pts = truth.load("m1220")                       # the 157 points with a winner; stops if the project is not 160
  truth.by_n("m1220")[12]                         # app point #12 (never pts[11]: a position is not an app number)
  pairs, missed, extra = truth.match(finds, pts)  # finds: (start, end) spans or times in seconds
  truth.match(finds, pts).on_none                 # the finds on a NONE mark (not found, not false)
  print(truth.describe("m1220"))
  truth.serve_class(toss, near, side, pts)   # serve finds: "point", "none_mark", "first_serve" or "none"
Build (light CPU, seconds):  python truth.py build [mid ...]      Check all:  python truth.py check
"""
import glob, json, os, sys
from collections import namedtuple

import platform_cfg

LAB = platform_cfg.lab_root()
TRUTH_DIR = os.environ.get("BANANASHOT_TRUTH") or os.path.join(LAB, "ws", "s4", "truth")

# The point count of each final project. load() stops when the truth or the source differs from it.
EXPECTED = {"m1001": 219, "m1015": 98, "m1016": 219, "m1017": 97, "m1020": 153, "m1021": 162, "m1030": 153,
            "m1113": 174, "m1116": 197, "m1220": 160}
FIT6 = ["m1001", "m1015", "m1016", "m1020", "m1021", "m1030"]
LAB_IDS = [m for m in EXPECTED if m != "m1220"]
M1220 = os.path.join(LAB, "ws", "s3", "m1220")
NEAR_AT_START = {"m1220": "P2"}

# The server end of points where the players did not do what the ends rule says ({match: {app number: serverNear}}):
# build() sets serverNear and near from these, in place of the rule. m1220 (the manager, 2026-12-24, the pictures of
# each point): the players did not change ends after 6 points of the two tiebreaks (points 69 to 79 and 152 to 159),
# so Yana (P2) stays near. The same values are in S5's grid override (ws/s5/a_grid/truth_override.json, piece A).
ENDS_OVERRIDE = {"m1220": {75: False, 76: True, 77: True, 78: False, 79: False, 158: False, 159: True}}

# The default tolerance of a match, in seconds: a find may start up to TOL_S after the point end or end up to
# TOL_S before the point start. 1 s is one rally-model step. A report that uses another value says so.
TOL_S = 1.0

Point = namedtuple("Point", "n id start end winner server side near serverNear origin")


class TruthError(RuntimeError):
    pass


def _j(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def _path(mid):
    return os.path.join(TRUTH_DIR, mid + ".json")


def source_files(mid):
    if mid == "m1220":
        return [os.path.join(M1220, "edl.json"), os.path.join(M1220, "score.json")]
    return [os.path.join(LAB, "data", mid, "gt.json")]


def _source_gt(mid):
    """The final points of the project as gt.json rows (id, startMs, endMs, outcome) and its score, in time order."""
    if mid != "m1220":
        return _j(source_files(mid)[0])
    edl, score = (_j(p) for p in source_files(mid))
    details = score.get("details") or {}
    pts = []
    for p in sorted(edl["points"], key=lambda p: p["startMs"]):
        ending = (details.get(p["id"]) or {}).get("ending")
        o = score.get("outcomes", {}).get(p["id"], "NONE")
        if (ending == "SERVE_FAULT" and o not in ("P1", "P2")) or ending == "LET":
            continue                                   # not a point (prep.write_gt does the same)
        pts.append({"id": p["id"], "startMs": p["startMs"], "endMs": p["endMs"], "outcome": o})
    sc = {k: v for k, v in score.items() if k not in ("outcomes", "details")}
    return {"points": pts, "score": sc}


def _origins(mid, gt):
    if mid != "m1220":
        return {p["id"]: "hand" for p in gt["points"]}
    imp = _j(sorted(glob.glob(os.path.join(M1220, "autodetect", "import-*.json")))[-1])
    rows = {x["pointId"] for x in imp["rows"]}
    edl = {p["id"]: p for p in _j(source_files(mid)[0])["points"]}
    return {p["id"]: "row" if p["id"] in rows else "possible" if edl[p["id"]].get("auto") else "hand"
            for p in gt["points"]}


def _nears(mid, entries):
    """The near player of each point: ends.json of the lab (singles), or the player near at the start and the
    end changes of the score."""
    if mid in NEAR_AT_START:
        a = NEAR_AT_START[mid]
        b = "P1" if a == "P2" else "P2"
        return {e["id"]: (b if e["endsSwapped"] else a) for e in entries}
    f = os.path.join(LAB, "data", mid, "ends.json")
    if not os.path.exists(f):
        return {}
    return {e["id"]: e.get("nearPlayer") for e in _j(f)}


def build(mid):
    from sides import replay                           # the port of the app score rules
    gt = _source_gt(mid)
    entries, notes, _ = replay(gt)
    origin, near = _origins(mid, gt), _nears(mid, entries)
    out = []
    fixed = ENDS_OVERRIDE.get(mid, {})
    for n, (p, e) in enumerate(zip(gt["points"], entries), 1):
        assert p["id"] == e["id"]
        nr = near.get(p["id"])
        sn = None if nr is None or e["server"] is None else nr == e["server"]
        if n in fixed:
            if e["server"] is None:
                raise TruthError(f"{mid}: ENDS_OVERRIDE has point {n}, but the point has no server")
            sn = fixed[n]
            nr = e["server"] if sn else ("P1" if e["server"] == "P2" else "P2")
            notes.append(f"point {n}: server end from ENDS_OVERRIDE ({'near' if sn else 'far'}), not from the ends rule")
        out.append(dict(n=n, id=p["id"], start=p["startMs"] / 1000.0, end=p["endMs"] / 1000.0,
                        winner=p.get("outcome") or "NONE", server=e["server"], side=e["serveSide"], near=nr,
                        serverNear=sn, origin=origin[p["id"]]))
    doc = {"match": mid, "sources": [os.path.abspath(f).replace("\\", "/") for f in source_files(mid)],
           "count": len(out), "winners": sum(1 for p in out if p["winner"] != "NONE"),
           "origins": {k: sum(1 for p in out if p["origin"] == k) for k in ("row", "possible", "hand")},
           "notes": notes, "points": out}
    if len(out) != EXPECTED[mid]:
        raise TruthError(f"{mid}: the project has {len(out)} points, EXPECTED says {EXPECTED[mid]}")
    os.makedirs(TRUTH_DIR, exist_ok=True)
    with open(_path(mid), "w", encoding="utf-8") as f:
        json.dump(doc, f, indent=0)
    return doc


def load(mid, winners_only=True):
    """The final points of match mid, in time order: by default only the points with a winner (the user, 2026-12-21:
    NONE marks are used for no training and no check). winners_only=False gives all points, NONE marks included.
    Stops (TruthError) when the truth file, the final project and EXPECTED do not have the same points."""
    if mid not in EXPECTED:
        raise TruthError(f"{mid}: no truth (known: {', '.join(EXPECTED)})")
    doc = _j(_path(mid))
    src = _source_gt(mid)["points"]
    ids = [p["id"] for p in doc["points"]]
    if len(ids) != EXPECTED[mid] or len(src) != EXPECTED[mid] or doc["count"] != EXPECTED[mid]:
        raise TruthError(f"{mid}: truth {len(ids)} points, project {len(src)}, expected {EXPECTED[mid]}: "
                         f"run 'python truth.py build {mid}' and check the project")
    if ids != [p["id"] for p in src] or any(
            abs(t["start"] - s["startMs"] / 1000.0) > 1e-6 or abs(t["end"] - s["endMs"] / 1000.0) > 1e-6
            or t["winner"] != (s.get("outcome") or "NONE") for t, s in zip(doc["points"], src)):
        raise TruthError(f"{mid}: the truth file differs from the project (a mark changed): "
                         f"run 'python truth.py build {mid}'")
    pts = [Point(**p) for p in doc["points"]]
    if any(p.n != i + 1 for i, p in enumerate(pts)):
        raise TruthError(f"{mid}: the point numbers are not 1..{len(pts)} in time order: run 'python truth.py build {mid}'")
    _MATCH_OF.update({p.id: mid for p in pts})
    return PointList(p for p in pts if p.winner != "NONE") if winners_only else pts


class PointList(list):
    """The points with a winner (load(mid)). A list position here is NOT the app number, because the NONE marks are
    left out: so pts[i] with an int stops with a clear error (S3 rate_score.case, 2026-12-21, counted the wrong
    points by pts[n - 1]). Use by_n(mid)[n] for an app number, or a loop (for, enumerate, zip, len, slices work).
    For a real list position use pts.at(i)."""
    def __getitem__(self, i):
        if isinstance(i, int):
            raise TruthError("a position in load(mid) is not the app number (the NONE marks are left out): use "
                             "truth.by_n(mid)[n] for app number n, or .at(i) for list position i")
        return list.__getitem__(self, i)

    def at(self, i):
        return list.__getitem__(self, i)


def by_n(mid):
    """{app number: point} of all points of match mid, NONE marks included (the app numbers count them)."""
    return {p.n: p for p in load(mid, winners_only=False)}


def nones(mid):
    """The NONE marks of match mid (no winner: handshakes, breaks, no rally). A find on one is "on a NONE mark"."""
    return [p for p in load(mid, winners_only=False) if p.winner == "NONE"]


_MATCH_OF = {}      # point id -> match id, filled by load()


def _split(points, none_marks):
    """(points with a winner, NONE marks). The NONE marks come from the list, from none_marks, or (when both have
    none) from the match of the points: so a caller that passes load(mid) gets the NONE class too."""
    won = [p for p in points if p.winner != "NONE"]
    nm = [p for p in points if p.winner == "NONE"]
    if none_marks is not None:
        nm += [p for p in none_marks if p.n not in {q.n for q in nm}]
    elif not nm and points and next(iter(points)).id in _MATCH_OF:
        nm = nones(_MATCH_OF[next(iter(points)).id])
    return won, nm


def describe(mid, serve_finds=None):
    """The truth line of a report (rule 4), with the NONE marks that the counts exclude. serve_finds: [(toss, near,
    side)] adds the count of each serve class (serve_class): on a point, first serve of a point, on a NONE mark,
    not a point."""
    won, nm = load(mid), nones(mid)
    text = (f"truth {os.path.basename(_path(mid))}: {len(won)} points with a winner; NONE marks excluded "
            f"{len(nm)}" + (f" (#{', #'.join(str(p.n) for p in nm)})" if nm else ""))
    if serve_finds is not None:
        c = {k: 0 for k in SERVE_CLASSES}
        for toss, near, side in serve_finds:
            c[serve_class(toss, near, side, won, nm)[0]] += 1
        text += (f"; serve finds {len(serve_finds)}: on a point {c['point']}, first serve of a point "
                 f"{c['first_serve']}, on a NONE mark {c['none_mark']}, not a point {c['none']}")
    return text


def _span(f):
    if isinstance(f, (int, float)):
        return float(f), float(f)
    return float(f[0]), float(f[1])


def overlap(find, point, tol=TOL_S):
    """The overlap in seconds of a find with the point span widened by tol on each side (a time find: 0 when it is
    inside, else negative). None when they do not touch."""
    a, b = _span(find)
    lo, hi = point.start - tol, point.end + tol
    if b < lo or a > hi:
        return None
    return min(b, hi) - max(a, lo)


class MatchResult(tuple):
    """(pairs, missed, extra), with .on_none: the finds on a NONE mark."""
    def __new__(cls, pairs, missed, extra, on_none):
        r = super().__new__(cls, (pairs, missed, extra))
        r.pairs, r.missed, r.extra, r.on_none = pairs, missed, extra, on_none
        return r


def match(finds, points, tol=TOL_S, none_marks=None):
    """One-to-one match of finds to the points with a winner, by overlap with the point span (rule 2).

    finds: (start, end) spans or times, in seconds. A find can match a point when it touches [start - tol,
    end + tol]; the pair with the largest overlap goes first (a time find inside a span counts 0, a span pair
    its overlap). NONE marks are never matched: their NONE spans come from points, none_marks or the match of
    the points (see _split). Returns (pairs, missed, extra), and .on_none:
      pairs    [(find index, point)]
      missed   the points with a winner and no find
      extra    [(find index, point or None)]: finds with no free point. The point is the touched point that an
               other find already has (a duplicate), None when the find touches no point (a false find).
      on_none  [(find index, NONE mark)]: a find with no free point that touches a NONE span. It is its own
               class: not found and not false (the user, 2026-12-21).
    """
    points, nm = _split(points, none_marks)
    cand = []
    for i, f in enumerate(finds):
        for p in points:
            ov = overlap(f, p, tol)
            if ov is not None:
                cand.append((-ov, i, p.n, p))
    cand.sort(key=lambda c: (c[0], c[1], c[2]))
    used_f, used_p, pairs = set(), set(), []
    for _, i, n, p in cand:
        if i in used_f or n in used_p:
            continue
        used_f.add(i); used_p.add(n); pairs.append((i, p))
    pairs.sort(key=lambda x: x[0])
    missed = [p for p in points if p.n not in used_p]
    extra, on_none = [], []
    for i, f in enumerate(finds):
        if i in used_f:
            continue
        touched = [p for p in points if overlap(f, p, tol) is not None]
        if touched:
            extra.append((i, touched[0]))
            continue
        on = [p for p in nm if overlap(f, p, tol) is not None]
        if on:
            on_none.append((i, on[0]))
        else:
            extra.append((i, None))
    return MatchResult(pairs, missed, extra, on_none)


def point_at(t, points, tol=TOL_S):
    """The point whose span (widened by tol) holds time t, or None. The nearest span wins when two touch."""
    best = None
    for p in points:
        ov = overlap(t, p, tol)
        if ov is not None:
            d = 0.0 if p.start <= t <= p.end else min(abs(t - p.start), abs(t - p.end))
            if best is None or d < best[0]:
                best = (d, p)
    return best[1] if best else None


# Serve finds (a toss time with the server end and the serve side), S5 span.py (manager, 2026-12-21).
SERVE_LAG_S = 0.8          # toss peak to the serve hit (S5 dense.LAG; the lab median is 0.63 s)
FIRST_SERVE_S = (1.8, 12.0)  # "spanfs": the point starts this many seconds after the toss (a fault before it)


def serve_points(toss, near, side, points, mode="spanfs", lag=SERVE_LAG_S, pad=TOL_S):
    """The truth points with a winner of a serve find (NONE marks in points are skipped). toss: the toss time (s);
    near: the server at the near end (True/False/None); side: "deuce"/"ad"/None. Modes:
      span    the serve hit is in the point span: start - pad <= toss + lag <= end (S3 r4_trig.py, S5 span.py)
      spanfs  span; else the toss is the first serve (a fault) of a point that the author starts at the second
              serve: the point starts FIRST_SERVE_S after the toss, with the same side and the same server end
              (when both are known).
    A first-serve find is not a find on a point (rule 2 has no exception): count it apart with serve_class.
    """
    points = [p for p in points if p.winner != "NONE"]
    hit = [p for p in points if p.start - pad <= toss + lag <= p.end]
    if hit or mode == "span":
        return hit
    if mode != "spanfs":
        raise ValueError(f"mode {mode}: use span or spanfs")
    lo, hi = FIRST_SERVE_S
    return [p for p in points if lo < p.start - toss <= hi and p.side == side
            and (p.serverNear is None or near is None or p.serverNear == near)]


SERVE_CLASSES = ("point", "first_serve", "none_mark", "none")


def serve_class(toss, near, side, points, none_marks=None, lag=SERVE_LAG_S, pad=TOL_S):
    """The class of a serve find (manager and user, 2026-12-21), in this order:
      ("point", [points])          the serve hit is in the span of a point with a winner (the span mode)
      ("none_mark", [NONE marks])  the serve hit is in a NONE span: not found and not false
      ("first_serve", [points])    the first serve (a fault) of a point with a winner that starts FIRST_SERVE_S
                                   after the toss, with the same side and server end
      ("none", [])                 not a point: a false find
    The NONE spans come from points, none_marks or the match of the points (see _split). Report the counts apart."""
    won, nm = _split(points, none_marks)
    hit = serve_points(toss, near, side, won, "span", lag, pad)
    if hit:
        return "point", hit
    on = [p for p in nm if p.start - pad <= toss + lag <= p.end]
    if on:
        return "none_mark", on
    fs = serve_points(toss, near, side, won, "spanfs", lag, pad)
    return ("first_serve", fs) if fs else ("none", [])


def _main(argv):
    cmd, ids = (argv[0] if argv else "check"), (argv[1:] or list(EXPECTED))
    for mid in ids:
        if cmd == "build":
            d = build(mid)
            print(f"{mid}: {d['count']} points, {d['winners']} with a winner, origins {d['origins']}, "
                  f"notes {len(d['notes'])} -> {_path(mid)}")
        else:
            print(describe(mid))


if __name__ == "__main__":
    _main(sys.argv[1:])
