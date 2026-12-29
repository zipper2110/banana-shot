"""The setting "rows" of detect.py: an advanced run on the clips of the basic detection (the decision of the manager,
2026-12-29, docs/auto-analysis/advanced-engine-note.md, way B).

The basic detection of the app finds the clips, the servers, the serve sides and the possible points. The run here adds
the winner, the shots, the speeds, the serve faults, the net hits and the near player. The basic detection decides:
no rule of chain.py adds, removes, joins or moves a clip, and none changes a known server or serve side
(chain.winners with given=...).

The file of the setting is the result.json of the basic run (version 2). The run reads these keys:
  rallies   the clips: start, end (s of the video), prob, serverNear, serveSide ("deuce" or "ad"), and other fields that
            the run copies. serverNear or serveSide null: not known; the chain then gives its own value.
  possible  optional: the possible points that the review shows: id, start, end, serverNear, serveSide, and other fields.
            Without this key, the finds of "deepSearch" are the possible points: start = toss - TOSS_LEAD_S (as
            DeepFinds.pointStart in the app), id = "cand:deep:<toss in ms>".
  curve     the rally probability of each second. The rally end detector (rally_end.py) reads it.
  videoId, range, format, parts: for the checks. One video file and singles only.

The chain runs two times (run()). The first pass has only the clips. The second pass has the clips and the possible
points, and only the values of the possible points come from it. So a wrong possible point cannot change a clip.

result.json of such a run has the clips of the file in the same order in "rallies", the possible points with their new
values in "possible", the keys of COPY as they are in the file, and "rowsFrom" (what the run read).
"""
import json, os
import numpy as np

TOSS_LEAD_S = 0.56                    # DeepFinds.TOSS_LEAD_S of the app
COPY = ("curve", "removedRows", "format", "deepSearch")          # keys of the basic result that the new result keeps
KEEP = ("start", "end", "prob", "kind")                          # the basic value always stays, also null
KEEP_KNOWN = ("serverNear", "serveSide")                         # the basic value stays when it is known
SIDES = ("deuce", "ad")


class Given:
    """The content of the file: rows and possible (lists of dicts in time order), prob (one value for each second),
    source (the dict of the file)."""

    def __init__(self, source, rows, possible, prob):
        self.source, self.rows, self.possible, self.prob = source, rows, possible, prob


def _bad(text):
    return RuntimeError("The clips of the basic detection cannot be used: " + text)


def curve(source, n):
    """The rally probability of each second (n values, float32) from "curve" of the basic result. A second with no value
    gets 0 (the curve does not have the seconds far out of the match range)."""
    out = np.zeros(int(n), np.float32)
    c = source.get("curve") or {}
    step = float(c.get("stepS") or 1.0)
    for part in c.get("parts") or []:
        t0 = float(part.get("offsetMs") or 0) / 1000.0
        for i, v in enumerate(part.get("prob") or []):
            s = int(round(t0 + i * step))
            if v is not None and 0 <= s < n:
                out[s] = max(out[s], float(v))
    return out


def _rows(items, n, what):
    """The items (dicts with start and end) in time order. An item with wrong times is an error."""
    out = []
    for r in items:
        a, b = r.get("start"), r.get("end")
        if not all(isinstance(v, (int, float)) and np.isfinite(v) for v in (a, b)) or not 0 <= a < b or a >= n:
            raise _bad(f"{what} has the times {a} to {b} (the video has {n} s).")
        if r.get("serveSide") not in (None,) + SIDES:
            raise _bad(f"{what} at {a} s has the serve side {r['serveSide']!r}.")
        out.append(dict(r))
    return sorted(out, key=lambda r: (r["start"], r["end"]))


def _possible(source):
    if source.get("possible") is not None:
        return source["possible"]
    out = []
    for f in (source.get("deepSearch") or {}).get("finds") or []:
        out.append(dict(f, id="cand:deep:%d" % int(np.floor(f["toss"] * 1000 + 0.5)), start=max(0.0, f["toss"] - TOSS_LEAD_S), end=f["end"]))
    return [f for f in out if f["end"] > f["start"]]


def check(source, video_id):
    """Stops the run when the file is not a basic result of this video that the chain can use."""
    if not isinstance(source, dict) or not isinstance(source.get("rallies"), list):
        raise _bad("the file has no rallies.")
    if source.get("version") != 2:
        raise _bad(f"the file has version {source.get('version')}, not 2.")
    if source.get("videoId") != video_id:
        raise _bad("they are from another video file.")
    if len(source.get("parts") or []) > 1:
        raise _bad("a match of several video files is not supported.")
    if (source.get("format") or {}).get("chosen") == "doubles":
        raise _bad("doubles is not supported.")


def load(path, video_id):
    """The dict of the file path after check(). The clips need the length of the video: see given()."""
    if not os.path.isfile(path):
        raise _bad(f"the file {path} is not there.")
    try:
        with open(path, encoding="utf-8") as f:
            source = json.load(f)
    except ValueError as e:
        raise _bad(f"the file is not correct JSON ({e}).")
    check(source, video_id)
    return source


def given(source, n):
    """The Given of the dict of the file for a video of n seconds."""
    prob = curve(source, n)
    return Given(source, _rows(source["rallies"], n, "a clip"), _rows(_possible(source), n, "a possible point"), prob)


def seg(row, prob):
    """The rally segment (start, end, probability) of a row for the chain. With no probability in the row: the mean of
    the curve. Never negative: -1 means a short point in the chain."""
    a, b = float(row["start"]), float(row["end"])
    p = row.get("prob")
    if p is None:
        w = prob[int(a):int(b) + 1]
        p = float(w.mean()) if len(w) else 0.0
    return a, b, max(0.0, float(p))


def serve(row):
    """What the chain must keep of a row: (server near?, x side of the server > 0?). None for a value that is not known.
    The deuce side is x > 0 for the near server and x < 0 for the far server (chain.serve_side_name)."""
    near, side = row.get("serverNear"), row.get("serveSide")
    if near is None:
        return None, None
    return bool(near), None if side is None else bool(near) == (side == "deuce")


def merge(row, found):
    """The row of the basic detection with the values of the chain (found, a row of chain.winners). See KEEP, KEEP_KNOWN.
    "pNotPoint" goes: chain.p_null was measured on the probabilities of the rally model of the ball pass."""
    out = dict(found)
    for k, v in row.items():
        if k in KEEP or k not in found or (k in KEEP_KNOWN and v is not None):
            out[k] = v
    for k in KEEP:
        if k not in row:
            out.pop(k, None)
    out.pop("pNotPoint", None)
    return out


def swap_players(r):
    """Player 1 and player 2 of a chain row change their names (changed in place)."""
    other = {"P1": "P2", "P2": "P1"}
    for k in ("winner", "server"):
        r[k] = other.get(r.get(k), r.get(k))
    if r.get("p1Near") is not None:
        r["p1Near"] = not r["p1Near"]


def same_players(first, second, where):
    """The rows of the second pass get the player names of the first pass. Player 1 is the player at the near end in the
    first row of a pass, so a possible point before the first clip can change the names, and one near a change of clothes
    too. first: the rows of the clips in the first pass; second: all rows of the second pass; where: for each row of
    second the index in first, or None for a possible point. Each possible point takes the relation and the look of the
    nearest clip (in time). With no clip: no change. Returns the possible points."""
    clips = [(k, i) for k, i in enumerate(where) if i is not None]
    out = []
    for k, i in enumerate(where):
        if i is not None:
            continue
        r = second[k]
        if clips:
            q, j = min(clips, key=lambda c: max(second[c[0]]["start"] - r["end"], r["start"] - second[c[0]]["end"]))
            a, b = second[q].get("p1Near"), first[j].get("p1Near")
            if a is not None and b is not None and bool(a) != bool(b):
                swap_players(r)
            r["look"] = first[j].get("look")
        r["endChangeBefore"] = None                 # the row before it can be another possible point
        out.append(r)
    return out


def run(g, winners):
    """The two passes. winners(segs, serves) -> the rows of chain.winners, one for each segment in the same order.
    Returns (rallies, possible) in the format of result.json."""
    def one(rows):
        found = winners([seg(r, g.prob) for r in rows], [serve(r) for r in rows]) if rows else []
        if len(found) != len(rows):
            raise RuntimeError(f"The chain gave {len(found)} rows for {len(rows)} clips.")
        return found
    first = one(g.rows)
    rallies = [merge(r, f) for r, f in zip(g.rows, first)]
    if not g.possible:
        return rallies, []
    both = sorted([(r["start"], r["end"], i, r) for i, r in enumerate(g.rows)] +
                  [(r["start"], r["end"], len(g.rows) + i, r) for i, r in enumerate(g.possible)], key=lambda q: q[:3])
    second = one([r for _, _, _, r in both])
    where = [i if i < len(g.rows) else None for _, _, i, _ in both]
    return rallies, [merge(r, f) for r, f in zip(g.possible, same_players(first, second, where))]


def record(g, path):
    """"rowsFrom" of result.json."""
    return {"file": os.path.abspath(path), "created": g.source.get("created"), "engine": g.source.get("engine"),
            "model": g.source.get("model"), "clips": len(g.rows), "possible": len(g.possible)}
