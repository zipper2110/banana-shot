"""A67 (S4, E226): a confident or questionable mark for each result row (the user, 2026-11-29: the confident points must
be as close to 100 % correct as possible for the bounds and the winner). A step after chain.winners (and after
server_rule): it adds "confidentLevel" (0 to 3) and "confident" (level >= CONF_LEVEL) to each row; nothing else
changes. Default "1" (on: manager decision after E226; the E226 null check: it only adds the 2 fields); "0" gives the
old way (CHAIN_CONFIDENT).

The levels (nested; fitted on the 4 lab matches, checked on Igor, E226):
  1  the chain case of the row is a seen end: not "none", not an early case (*_early), not an old-rule case (old_*),
     not "late_*"
  2  level 1, the winner margin max(pNearWins, 1 - pNearWins) >= 0.8, and a serve event (not a toss alone) from
     START_BAND[0] to START_BAND[1] s after the row start (the first serve event from start - 1 to start + 4 s)
  3  level 2 with the winner margin >= 0.9
E226 (a row is right when it is a marked real point with the start within 1 s, the end within 2 s and the right
winner): level 3 = 19 % of the lab rows, 87 % right (Igor 21 %, 91 %); level 2 = 34 %, 83 % (Igor 35 %, 85 %);
level 1 = 56 %, 80 % (Igor 55 %, 82 %); all rows 69 % (Igor 70 %). The chain data does not give 98 % right on 60 %
of the rows: the errors at level 3 are wrong bounds (a start at a first-serve fault, a late start) and wrong winners
with a margin of 0.93 or more.
"""
import os

FLAG = os.environ.get("CHAIN_CONFIDENT", "1") != "0"
CONF_LEVEL = 3
START_BAND = (0.5, 2.1)
MARGIN = {2: 0.8, 3: 0.9}


def seen_case(case):
    c = case or "none"
    return not (c == "none" or c.endswith("_early") or c.startswith("old_") or c.startswith("late"))


def level(row, serves):
    """The level (0 to 3) of a result row. serves: the serve events of chain.serve_events (time, near, kind, flight)."""
    if not seen_case((row.get("chain") or {}).get("case")):
        return 0
    p = row.get("pNearWins")
    margin = 0.5 if p is None else max(p, 1 - p)
    a = row["start"]
    ev = [e[0] for e in serves or () if a - 1.0 <= e[0] <= a + 4.0 and e[2] != "toss"]
    if not ev or not START_BAND[0] <= ev[0] - a <= START_BAND[1] or margin < MARGIN[2]:
        return 1
    return 3 if margin >= MARGIN[3] else 2


def apply(rows, serves):
    """With FLAG: "confidentLevel" and "confident" for each row (changed in place). Returns rows."""
    if not FLAG:
        return rows
    for r in rows:
        r["confidentLevel"] = level(r, serves)
        r["confident"] = r["confidentLevel"] >= CONF_LEVEL
    return rows
