"""A86 (S3, E237; M2-I14, the user 2026-12-08: serves of the same server from the same side are one point, so each
serve before the last one is a fault, a let or a replay). A basic, conservative same-side rule, a step after the
decoder of chain.winners (it only removes result rows). Switch CHAIN_LET_RULE: "1" = on; default "0" = off (E237: on
the lab it removes the let row m1030 1645 but loses 2 real points, so by the rule of the user it stays off).
A row r is removed when all of these hold:
  1. r has its own first serve event e0 (not a toss alone, from start - 1 to start + 2.5 s) and the side of e0 (the
     serve flight x, |x| >= SIDE_X) is the sideServe of r (A55): two facts give the same server end and side;
  2. the first serve event e1 (not a toss alone) after the end of r (a new serve, not a shot of the row) comes
     LET_NEXT s or less after that end;
  3. e1 has the same server end and side as r from two facts: its serve flight x and the court x of the feet of
     that server at e1 (chain.pose_feet_x), each |x| >= SIDE_X.
Any shot count (a let serve lands in and the players can play on). FAULT_SIDE (E122) does not change.
"""
import os

MODE = os.environ.get("CHAIN_LET_RULE", "0") not in ("0", "")
LET_NEXT = 10.0          # s after the end of the row (set before the count, E237)
SIDE_X = 0.3             # m: chain.SIDE_X (shot_chain.SIDE_X); a test checks it


def ev_side(e, side_x=SIDE_X):
    """(server near?, x > 0?) of a serve event (t, near, kind, flight), or None when |x| < side_x."""
    x = float(e[3]["p0"][0])
    return None if abs(x) < side_x else (bool(e[1]), x > 0)


def drop(rows, sides, serves, pose_side, next_s=LET_NEXT):
    """The indices of the rows to remove. rows: the result rows ("start", "end") in time order; sides: the sideServe
    of each row ((server near, x > 0) or None); serves: the serve events (t, near, kind, flight) in time order;
    pose_side(t, near) -> (near, x > 0) of the feet of that server at t, or None."""
    out = set()
    sv = [e for e in serves if e[2] != "toss"]
    for i, (r, s1) in enumerate(zip(rows, sides)):
        if s1 is None:
            continue
        s1 = (bool(s1[0]), bool(s1[1]))
        e0 = [e for e in sv if r["start"] - 1.0 <= e[0] <= r["start"] + 2.5]
        if not e0 or ev_side(e0[0]) != s1:
            continue
        e1 = [e for e in sv if e[0] > r["end"]]
        if not e1 or e1[0][0] - r["end"] > next_s:
            continue
        if ev_side(e1[0]) == s1 and pose_side(float(e1[0][0]), s1[0]) == s1:
            out.add(i)
    return out


def apply(mid, out, sides, serves):
    """(the result rows without the removed rows, their sides). No pose.npy or no court.json: no pose facts, so
    nothing is removed."""
    import lab
    import chain
    d = lab.mdir(mid)
    if not (os.path.exists(os.path.join(d, "pose.npy")) and os.path.exists(os.path.join(d, "court.json"))):
        return out, sides
    pose = lab.pose_by_second(d)

    def pose_side(t, near):
        x = chain.pose_feet_x(mid, pose, t, near)
        return None if x is None or abs(x) < SIDE_X else (bool(near), x > 0)
    k = drop(out, sides, serves, pose_side)
    return [r for i, r in enumerate(out) if i not in k], [s for i, s in enumerate(sides) if i not in k]
