"""A115: the looks of the players for the app question "who is who".

A clothes change (an identity break of identity.py, A106, CHAIN_ID_BREAK) starts a new look of the players. The
shirt colors then do not link the players of the two looks, so the app asks the user who is at the near end once
for each look (DetectDialog). The chain gives each rally the index of its look ("look"); segments() gives the list
"looks" of result.json: for each look the time span (s of the video) and a "view" (the picture with the near and
far player) of the first rally of the look that has one. One look: no list (the app asks one question, as before).
"""


def index(n_rows, brk):
    """For each of n_rows rallies: the index of its look. brk: the breaks of identity.breaks, [(index, cos)]."""
    starts = sorted(b for b, _ in brk)
    return [sum(1 for b in starts if b <= i) for i in range(n_rows)]


def segments(rallies, video_seconds):
    """The "looks" of result.json, or [] for one look. A look starts at the start of its first rally (the first look
    at 0) and ends at the start of the next look (the last look at the end of the video)."""
    count = 1 + max((r["look"] for r in rallies if r.get("look") is not None), default=0)
    if count < 2:
        return []
    first = {}
    for r in sorted(rallies, key=lambda r: r["start"]):
        if r.get("look") is not None:
            first.setdefault(r["look"], r["start"])
    starts = [0.0 if k == 0 else float(first.get(k, 0.0)) for k in range(count)]
    out = []
    for k in range(count):
        view = next((r["view"] for r in sorted(rallies, key=lambda r: r["start"])
                     if r.get("look") == k and r.get("view") and r.get("p1Near") is not None), None)
        end = starts[k + 1] if k + 1 < count else float(video_seconds)
        out.append({"start": round(starts[k], 2), "end": round(end, 2), "view": view})
    return out
