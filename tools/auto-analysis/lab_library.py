"""A186 (the user, gap-program 1dfa2488): the library catalog and the video page of the lab dashboard (lab_dash.py).

Page 1 (/library): all items of the labeled library, grouped by size.
  - a fragment of the case library (case_lib manifest: small and medium) with its measures from the newest case
    history entry of its level (case_history.py), and the change since the entry before;
  - a case of cases.py (cases/<kind>/<id>.json) with its check verdicts from the newest library run, and the change
    since the run before. Size of a case: unit = small, integration = medium, e2e = full match.
Page 2 (/video?item=<id>): one item: the video from the local disk, a timeline of the labels and the detection side
by side, overlays (court lines, ball track, flights, bounces with in/out and the out margin, label marks), the errors
by kind with a likely cause where the lab has one, and comments.

Sources (read only, cached by file time): the history entries (ws/s1/cases/history), the library runs (LIB_RUNS:
<YYYYmmdd-HHMMSS>-<head>.json, the output of "cases.py run --json"), the user's labels (case_lib.labels), the chain
rows of the library (the bench run of cases.py: cases.lab_source), the flights and ball events of the newest history
entry (its "flights" keys), the court track and the ball blobs of the match folder, the A176 sort (ws/s4/a176).
Writes only the comments: COMMENTS (D:/bananashot-lab/lab-comments.json, not in git).
Place names are the user's: label page times (m:ss.fff of source time) and app point numbers (the marked points of
the match in time order, from 1).
"""
import collections
import glob
import json
import os
import re
import shutil
import threading
import time

HERE = os.path.dirname(os.path.abspath(__file__))
LAB = "D:/bananashot-lab"
HIST = os.path.join(LAB, "ws", "s1", "cases", "history")
CASE_ROOT = os.path.join(LAB, "ws", "s1", "cases")
LIB_RUNS = os.path.join(LAB, "ws", "lab-runs", "library")
COMMENTS = os.environ.get("LAB_COMMENTS") or os.path.join(LAB, "lab-comments.json")      # LAB_COMMENTS: a test file
A176 = os.path.join(LAB, "ws", "s4", "a176", "kinds.json")
BENCH_FLIGHTS = (os.path.join(LAB, "ws", "s1", "bench", "flights"), os.path.join(LAB, "bench", "nets"))
SIZE_OF_LEVEL = {"small": "small", "medium": "medium", "unit": "small", "integration": "medium", "e2e": "full"}
SIZES = ("small", "medium", "full")
CATEGORIES = ("points", "serverEnd", "winner", "serves", "faults", "hits", "bouncesSeen", "bouncesHidden", "inOut", "lastEnd")
# the category of a case by its kind (the column where its verdict shows)
KIND_CATEGORY = [(r"truth-judge|winner|control", "winner"), (r"serve-fault|untracked-first-serve|false-serve", "faults"),
                 (r"missed-serve|serve-box|serve-net-cord|far-serve|let", "serves"), (r"shot", "hits"),
                 (r"net-|short-point", "lastEnd"), (r"point|row|games", "points")]
_lock = threading.Lock()
_cache = collections.OrderedDict()
# E463: an LRU limit for the caches that hold one entry per video or file (the flights and events of a match, the blob
# arrays of a match, json files); the other keys are one entry each. A long-running dashboard stays small.
CACHE_LIMIT = {"det": 3, "blobs": 3, "rows": 6, "json": 32}


def fmt(t):
    """A label page time: m:ss.fff of source time (label_faults._fmt)."""
    if t is None:
        return "-"
    m = int(t // 60)
    return f"{m}:{t - 60 * m:06.3f}"


def _cached(key, paths, make):
    """make() again when a file of paths changed (time and size)."""
    stamp = tuple((p, os.path.getmtime(p), os.path.getsize(p)) if os.path.exists(p) else (p, None, None) for p in paths)
    with _lock:
        hit = _cache.get(key)
        if hit and hit[0] == stamp:
            _cache.move_to_end(key)
            return hit[1]
    val = make()
    with _lock:
        _cache[key] = (stamp, val)
        _cache.move_to_end(key)
        lim = CACHE_LIMIT.get(key[0])
        if lim is not None:
            same = [k for k in _cache if k[0] == key[0]]
            for k in same[:max(0, len(same) - lim)]:          # the least recently used first
                del _cache[k]
    return val


def dumps(obj):
    """JSON for the browser: a float that is not finite (NaN, inf) becomes null (JSON has no NaN)."""
    import math

    def clean(o):
        if isinstance(o, float):
            return o if math.isfinite(o) else None
        if isinstance(o, dict):
            return {k: clean(v) for k, v in o.items()}
        if isinstance(o, (list, tuple)):
            return [clean(v) for v in o]
        return o
    return json.dumps(clean(obj), default=str, allow_nan=False)


def _json(path):
    return _cached(("json", path), [path], lambda: json.load(open(path, encoding="utf-8")))


# ------------------------------------------------------------------ sources
def history_entries(level):
    """(newest, before) history entries of a level (dicts), from history.jsonl; None where there is none. Only the
    entries of committed code ("dirty" false): a trial run of a stream with a switch on is not the state of the lab."""
    hj = os.path.join(HIST, "history.jsonl")

    def make():
        lines = [json.loads(x) for x in open(hj, encoding="utf-8") if x.strip()]
        names = [x["entry"] for x in lines if x.get("level") == level and not x.get("dirty")]
        return names[-2:]
    names = _cached(("hist", level), [hj], make)
    out = [_json(os.path.join(HIST, n + ".json")) if os.path.exists(os.path.join(HIST, n + ".json")) else None for n in names]
    out = [None] * (2 - len(out)) + out
    return out[1], out[0]


def library_runs():
    """[(name, results)] of the two newest library runs in LIB_RUNS, newest first. name: <time>-<head>."""
    files = sorted(glob.glob(os.path.join(LIB_RUNS, "*.json")))[-2:][::-1]
    return [(os.path.splitext(os.path.basename(f))[0], _json(f)) for f in files]


def run_stamp(name):
    """'20261212-071338-42249133' -> ('2026-12-12 07:13:38', '42249133')."""
    m = re.match(r"(\d{4})(\d\d)(\d\d)-(\d\d)(\d\d)(\d\d)-(\w+)", name or "")
    if not m:
        return name, None
    y, mo, d, h, mi, s, head = m.groups()
    return f"{y}-{mo}-{d} {h}:{mi}:{s}", head


def manifest():
    p = os.path.join(CASE_ROOT, "manifest.json")
    return {r["id"]: r for r in _json(p)["fragments"]}


def matches():
    p = os.path.join(HERE, "matches.json")
    return {m["id"]: m for m in _json(p)["matches"]}


def conditions(video):
    """The known conditions of a video: camera (from the file name), place, format. "-" = not known."""
    m = matches().get(video)
    if m is None:
        hc = _json(os.path.join(HERE, "hard_cases.json"))["videos"].get(video, {})
        path = hc.get("video", "")
        return {"camera": camera_of(path), "place": "-", "format": "-", "project": hc.get("project", video)}
    return {"camera": camera_of(m.get("video", "")), "place": m.get("place", "-"), "format": m.get("format", "-"),
            "project": m.get("project", video)}


def camera_of(path):
    b = os.path.basename(path).upper()
    return "Pixel" if b.startswith("PXL") else "iPhone" if b.startswith("IMG") else "-"


def video_file(video):
    m = matches().get(video)
    if m:
        return m["video"]
    return _json(os.path.join(HERE, "hard_cases.json"))["videos"].get(video, {}).get("video")


def gt_points(video):
    """The marked points of a lab match: [(start, end)] in time order (app point number = index + 1)."""
    p = os.path.join(LAB, "data", video, "gt.json")
    if not os.path.exists(p):
        return []
    g = _json(p)
    return sorted((x["startMs"] / 1000.0, x["endMs"] / 1000.0, x.get("id")) for x in g["points"])


def point_numbers(video, a, b):
    """The app point numbers that meet [a, b]: "points 12-18", "point 7", or "" when there is none."""
    n = [i + 1 for i, (s, e, _) in enumerate(gt_points(video)) if e > a and s < b]
    if not n:
        return ""
    return f"point {n[0]}" if len(n) == 1 else f"points {n[0]}-{n[-1]}"


def labels():
    import case_lib
    files = sorted(glob.glob(os.path.join(case_lib.LABELS, "*.events.json")))
    return _cached(("labels",), files, lambda: case_lib.labels(lambda *a: None))


def match_labels(L, video, a, b, own=None):
    """E448: the user's marks of the video in [a, b], each user moment once. Label files of the same match can overlap
    (m001 and the small fragments s024, s036): the user marked the same hits again, sometimes 1-3 frames apart, so a
    merge by the time does not find all copies. Rule: the label file of the item itself first, then the newest saved
    file; a file adds only its marks outside the label windows of the files before it (in a label window each event
    has a mark of that file)."""
    import cases
    files = sorted(((fid, lb) for fid, lb in L.items() if lb.get("match") == video), key=lambda x: x[1].get("savedAt") or "",
                   reverse=True)
    files.sort(key=lambda x: x[0] != own)
    out, taken = [], []
    for fid, lb in files:
        evs = lb.get("events", [])
        w = cases.label_window(fid, lb) or ([min(e["t"] for e in evs), max(e["t"] for e in evs)] if evs else None)
        out += [e for e in evs if a <= e["t"] <= b and not any(c0 <= e["t"] <= c1 for c0, c1 in taken)]
        if w:
            taken.append(w)
    return sorted(out, key=lambda e: e["t"])


def label_counts(evs):
    c = {"serves": 0, "shots": 0, "bouncesSeen": 0, "bouncesHidden": 0, "nets": 0}
    for e in evs:
        k = e["kind"]
        if k == "serve":
            c["serves"] += 1
        elif k == "shot":
            c["shots"] += 1
        elif k == "bounce":
            c["bouncesHidden" if e.get("seen") is False else "bouncesSeen"] += 1
        elif k == "net":
            c["nets"] += 1
    return c


def comments():
    try:
        return json.load(open(COMMENTS, encoding="utf-8"))
    except (OSError, ValueError):
        return []


def add_comment(item, t, text):
    """A comment of the user: at the video time t (source s; None = a general comment of the item)."""
    text = (text or "").strip()
    if not item or not text:
        raise ValueError("item and text are needed")
    if len(text) > 4000:
        raise ValueError("the text is too long")
    with _lock:
        cs = comments()
        c = {"id": f"c{int(time.time() * 1000)}-{len(cs)}", "item": item, "t": None if t is None else round(float(t), 3),
             "time": None if t is None else fmt(float(t)), "text": text, "at": time.strftime("%Y-%m-%d %H:%M:%S"), "seen": False}
        cs.append(c)
        tmp = COMMENTS + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(cs, f, indent=1, ensure_ascii=False)
        os.replace(tmp, COMMENTS)
    return c


# ------------------------------------------------------------------ page 1: the catalog
def _pct(a, n):
    return None if not n else [a, n]


def fragment_measures(f):
    """The category measures of a history fragment: {category: [right, of]} (None = not measured)."""
    if not f or not f.get("labeled"):
        return {}
    h, b, s = f["hits"], f["bounces"], f["serves"]
    er = f.get("errors") or {}
    return {"points": _pct(f["rallies"]["matched"], f["rallies"]["marked"]),
            "serverEnd": _pct(s["serverOk"], s["points"]),
            "winner": None,
            "serves": None,                            # catalog(): the labeled serves minus the missed serves
            "faults": _pct(s["faultOk"], s["faultN"]),
            "hits": _pct(h["matched"], h["labeled"]),
            "bouncesSeen": _pct(b.get("seenMatched", 0), b.get("seenLabeled", 0)) if "seenLabeled" in b else None,
            "bouncesHidden": _pct(b.get("hiddenMatched", 0), b.get("hiddenLabeled", 0)) if "hiddenLabeled" in b else None,
            "inOut": _pct(er.get("inOutOk", 0), er.get("inOutN", 0)) if er else None,
            "lastEnd": _pct(s["lastOk"], s["lastN"])}


# E444 (manager): a fragment labels only some event kinds and only up to its last mark. A false extra counts only for the
# kinds and the time that the fragment labels; the rest is "not labeled" (a detection the labels cannot judge).
GROUP_OF = {"serve": "hits", "shot": "hits", "bounce": "bounces", "net": "nets"}
END_PAD = 1.0                                          # s after the last mark that the labels still cover


def label_scope(evs, start):
    """The labeled part of a label file: [{"from", "to", "groups"}] (no marks: nothing is labeled). start = the label
    window start (source s); "to" = the last mark + END_PAD; groups = the event groups (hits, bounces, nets) with a mark."""
    ts = [e["t"] for e in evs if e.get("kind") in GROUP_OF]
    if not ts:
        return []
    return [{"from": min(start, min(ts)), "to": max(ts) + END_PAD, "groups": sorted({GROUP_OF[e["kind"]] for e in evs if e.get("kind") in GROUP_OF})}]


def in_scope(scopes, group, t):
    return any(s["from"] <= t <= s["to"] and group in s["groups"] for s in scopes)


# E445 (manager): a detection outside every labeled point (the dead time between points) is "between points", not an
# error, unless the app makes a row or a shot from it (it is inside a detected point): the user sees it, so it stays a
# false extra. A labeled point = the marks from a serve mark to the mark before the next serve (a first-serve fault is
# its own short point; the marks before the first serve are one point too).
POINT_PRE = 0.5                                        # s before the first mark of a labeled point
ROW_PAD = 0.3                                          # s around a detected row (the hit tolerance)


def point_spans(evs):
    """The labeled points of the marks evs: [[from, to]] = the first mark - POINT_PRE to the last mark + END_PAD."""
    spans = []
    for e in sorted((e for e in evs if e.get("kind") in GROUP_OF), key=lambda e: e["t"]):
        if not spans or e["kind"] == "serve":
            spans.append([e["t"] - POINT_PRE, e["t"] + END_PAD])
        else:
            spans[-1][1] = e["t"] + END_PAD
    return spans


def false_kind(group, t, scopes, spans, rows):
    """The kind of a detection with no label match: notLabeled (kind or time not labeled), betweenPoints (outside every
    labeled point and every detected row) or falseExtra. rows None = the detected rows are not known (no betweenPoints).
    A false hit is a chain shot: the app made a shot from it, so it is never betweenPoints."""
    if scopes is not None and not in_scope(scopes, group, t):
        return "notLabeled"
    if rows is not None and group != "hits" and not any(a <= t <= b for a, b in spans) and \
            not any(r["start"] - ROW_PAD <= t <= r["end"] + ROW_PAD for r in rows):
        return "betweenPoints"
    return "falseExtra"


def fragment_errors(f, evs=None, rows=None):
    """The counts of the error kinds of a history fragment: missed, wrong name, wrong in/out, false extra (inside the
    labeled kinds and time, E444, and inside a labeled point or a detected row, E445), not labeled and between points.
    evs = the label marks of the fragment (None: all counts as labeled); rows = the detected rows of the match."""
    if not f or not f.get("labeled"):
        return {}
    h, b, n = f["hits"], f["bounces"], f["nets"]
    er = f.get("errors") or {}
    falses = [(g, t) for g, x in (("hits", h), ("bounces", b), ("nets", n)) for t in x["false"]]
    win = [e for e in (evs or []) if f["window"][0] <= e["t"] <= f["window"][1]]
    sc = None if evs is None else label_scope(win, f["window"][0])
    kinds = [false_kind(g, t, sc, point_spans(win), None if evs is None else rows) for g, t in falses]
    return {"missed": len(h["missed"]) + len(b["missed"]) + len(n["missed"]),
            "wrongName": (h["matched"] - h["hitterOk"]) + (n["matched"] - n.get("kindOk", n["matched"])),
            "wrongInOut": er.get("inOutN", 0) - er.get("inOutOk", 0) if er else 0,
            "falseExtra": kinds.count("falseExtra"), "notLabeled": kinds.count("notLabeled"),
            "betweenPoints": kinds.count("betweenPoints")}


def serve_found(f, evs):
    """Serves found: the labeled serves in the window minus the missed serves of the history fragment."""
    a, b = f["window"]
    serves = [e["t"] for e in evs if e["kind"] == "serve" and a <= e["t"] <= b]
    missed = set(round(t, 3) for t in f["hits"]["missed"])
    return _pct(sum(round(t, 3) not in missed for t in serves), len(serves))


def case_category(kind):
    for pat, cat in KIND_CATEGORY:
        if re.search(pat, kind):
            return cat
    return "points"


def case_status(verdicts):
    if not verdicts:
        return "no run"
    for v in ("fail", "stale", "skip"):
        if v in verdicts:
            return v
    return "pass"


def catalog():
    import cases
    man = manifest()
    L = labels()
    cs = comments()
    ncom = {}
    for c in cs:
        ncom[c["item"]] = ncom.get(c["item"], 0) + 1
    items, runs_info = [], {}
    # fragments: the newest history entry of each level
    for level in ("small", "medium"):
        new, old = history_entries(level)
        runs_info[level] = {"entry": (new or {}).get("time"), "commit": ((new or {}).get("commit") or "")[:8],
                            "before": (old or {}).get("time"), "beforeCommit": ((old or {}).get("commit") or "")[:8],
                            "note": (new or {}).get("note", "")}
        olds = {f["id"]: f for f in (old or {}).get("fragments", [])}
        for f in (new or {}).get("fragments", []):
            r = man.get(f["id"], {})
            evs = (L.get(f["id"]) or {}).get("events", [])
            a, b = f["window"]
            win = [e for e in evs if a <= e["t"] <= b]
            ms = fragment_measures(f)
            ms["serves"] = serve_found(f, evs) if f.get("labeled") else None
            mo = fragment_measures(olds.get(f["id"]))
            if olds.get(f["id"]) and olds[f["id"]].get("labeled"):
                mo["serves"] = serve_found(olds[f["id"]], evs)
            items.append({"id": f["id"], "type": "fragment", "size": SIZE_OF_LEVEL[level], "video": f["match"],
                          "name": f"{conditions(f['match'])['project']}: {fmt(a)}-{fmt(b)}",
                          "points": point_numbers(f["match"], a, b), "range": [a, b], "duration": round(b - a, 1),
                          "conditions": conditions(f["match"]), "kinds": f.get("kinds", []),
                          "labels": label_counts(win), "labeled": f.get("labeled", False),
                          "status": "measured" if f.get("labeled") else "no labels",
                          "measures": ms, "before": mo, "errors": fragment_errors(f, evs, _rows(f["match"])[0]),
                          "comments": ncom.get(f["id"], 0), "testOnly": r.get("testOnly", False)})
    # cases: the newest library run, and the run before for the change
    runs = library_runs()
    res_new = {}
    res_old = {}
    if runs:
        for r in runs[0][1]:
            res_new.setdefault(r["id"], []).append(r)
    if len(runs) > 1:
        for r in runs[1][1]:
            res_old.setdefault(r["id"], []).append(r)
    when, head = run_stamp(runs[0][0]) if runs else (None, None)
    bwhen, bhead = run_stamp(runs[1][0]) if len(runs) > 1 else (None, None)
    runs_info["library"] = {"entry": when, "commit": head, "before": bwhen, "beforeCommit": bhead}
    for c in cases.load_all():
        a, b = c["range"]["eval"]
        rs = res_new.get(c["id"], [])
        ro = res_old.get(c["id"], [])
        evs = match_labels(L, c["video"], a, b)                  # E448: each user mark once
        cat = case_category(c["kind"])
        items.append({"id": c["id"], "type": "case", "size": SIZE_OF_LEVEL[c["level"]], "video": c["video"],
                      "name": f"{conditions(c['video'])['project']}: {fmt(a)}-{fmt(b)}",
                      "points": point_numbers(c["video"], a, b), "range": [a, b], "duration": round(b - a, 1),
                      "conditions": conditions(c["video"]), "kinds": [c["kind"]], "mode": c.get("mode", "precise"),
                      "labels": label_counts(evs), "labeled": True, "category": cat,
                      "status": case_status([r["verdict"] for r in rs]),
                      "statusBefore": case_status([r["verdict"] for r in ro]) if ro else None,
                      "checks": [{"verdict": r["verdict"], "baseline": r["baseline"], "flag": r["flag"], "text": r["text"],
                                  "type": r["type"]} for r in rs],
                      "comments": ncom.get(c["id"], 0)})
    return {"items": items, "runs": runs_info, "totals": totals(items), "categories": CATEGORIES, "sizes": SIZES,
            "newComments": [c for c in cs if not c.get("seen")][-50:], "time": time.strftime("%Y-%m-%d %H:%M:%S")}


def totals(items):
    """Per size: the sum of each category over the fragments, the case verdicts, the error kinds."""
    out = {}
    for s in SIZES:
        its = [i for i in items if i["size"] == s]
        cat = {}
        for k in CATEGORIES:
            vals = [i["measures"][k] for i in its if i["type"] == "fragment" and i.get("measures", {}).get(k)]
            olds = [i["before"][k] for i in its if i["type"] == "fragment" and (i.get("before") or {}).get(k)]
            caseN = [i for i in its if i["type"] == "case" and i.get("category") == k]
            cat[k] = {"right": sum(v[0] for v in vals), "of": sum(v[1] for v in vals),
                      "rightBefore": sum(v[0] for v in olds), "ofBefore": sum(v[1] for v in olds),
                      "casesPass": sum(i["status"] == "pass" for i in caseN), "cases": len(caseN)}
        err = {k: sum(i.get("errors", {}).get(k, 0) for i in its) for k in ("missed", "wrongName", "wrongInOut", "falseExtra", "notLabeled", "betweenPoints")}
        st = {}
        for i in its:
            if i["type"] == "case":
                st[i["status"]] = st.get(i["status"], 0) + 1
        out[s] = {"fragments": sum(i["type"] == "fragment" for i in its), "cases": sum(i["type"] == "case" for i in its),
                  "categories": cat, "errors": err, "caseStatus": st}
    return out


# ------------------------------------------------------------------ page 2: one item
def _flights_folder(video):
    """The folder of the flights and net events of the newest history entry that has this match."""
    for level in ("small", "medium"):
        new, _ = history_entries(level)
        key = ((new or {}).get("flights") or {}).get(video)
        if key:
            for root in BENCH_FLIGHTS:
                for d in (os.path.join(root, key, f"lab_{video}"), os.path.join(root, key, video), os.path.join(root, key)):
                    if os.path.exists(os.path.join(d, "fullflights_s0.35.json")):
                        return d
    d = os.path.join(LAB, "data", video)
    if os.path.exists(os.path.join(d, "fullflights_s0.35_ev.json")):
        return d
    return _app_folder(video)                          # an app video (iPhone): its stored heavy stages (E446)


def _detection(video):
    """(flights, ball events, net events, folder) of a lab match, cached by file time."""
    d = _flights_folder(video)
    if d is None:
        return [], [], [], None
    fp = next((os.path.join(d, n) for n in ("fullflights_s0.35_ev.json", "fullflights_s0.35.json") if os.path.exists(os.path.join(d, n))), None)
    npth = os.path.join(d, "net_events.json")

    def make():
        full = json.load(open(fp))
        nets = json.load(open(npth))["events"] if os.path.exists(npth) else []
        fl = [{"t0": x["t0"], "t1": x["t1"], "land": x.get("land"), "landT": x.get("landT")} for x in full["flights"]]
        return fl, full.get("events") or [], nets
    fl, ev, nets = _cached(("det", fp), [fp, npth], make)
    return fl, ev, nets, d


def _rows(video):
    """(rows, source) of the library: the bench run of cases.py for a lab match, the app result for an app video."""
    import cases, hard_cases

    def make():
        hc = hard_cases.load()
        vids = cases.videos(hc)
        st = cases.read_state()
        if vids.get(video, {}).get("kind") == "app":
            rows, rng, src, stale = cases.app_source(video, vids[video], {"id": "-"}, st)
            return rows or [], src
        rows, src, stale = cases.lab_source(video, None, st, hc)
        return rows or [], src
    return _cached(("rows", video), [cases.STATE, os.path.join(HERE, "hard_cases.json")], make)


BALL_PAD = 3.0                                         # s around the shown range for the linked path (A187)


def _app_folder(video):
    """The work folder of the stored heavy stages of an app video (the "full" refresh, else the "light" one), or None."""
    import cases
    st = cases.read_state().get("app", {}).get(video, {})
    for key in ("full", "light"):
        d = (st.get(key) or {}).get("folder")
        if d and os.path.exists(os.path.join(d, "fullflights_s0.35.json")):
            return d
    return None


def blob_source(video):
    """(blob file, start s, folder) that the detection of this video used (A187, E446), or None.
    A lab match: the _e27 file of the bench flights (bench.LAB_BLOB_TAG; the default lab.BLOB_TAG file is the old pre-E27
    one). An app video: the file of the ball tag in the "flights" stage key of its work folder (stage_keys.json)."""
    import glob
    import ball_full, bench, lab
    if video in ball_full.WINDOWS:
        start, dur = ball_full.WINDOWS[video]
        p = os.path.join(lab.mdir(video), f"wasb_{int(start)}_{int(dur)}_s0.35{bench.LAB_BLOB_TAG}_k2.npy")
        return (p, float(start), lab.mdir(video)) if os.path.exists(p) else None
    d = _app_folder(video)
    if d is None:
        return None
    key = (_json(os.path.join(d, "stage_keys.json")) or {}).get("flights") or ""
    tag = key.rsplit("_", 1)[0] if key.count("_") >= 2 else ""
    hits = sorted(glob.glob(os.path.join(d, f"wasb_*_s0.35{tag}_k2.npy")))
    if not hits:
        return None
    start = float(os.path.basename(hits[0]).split("_")[1])
    return hits[0], start, d


def _clock(folder, start):
    """The true time of each frame index of a blob file of this folder (ball_full.clock with the folder given)."""
    import numpy as np
    import ball_full
    pv = os.path.join(folder, "pts_video.npy")
    if os.path.exists(pv):
        tv = np.load(pv)
        n30 = len(np.load(os.path.join(folder, "pts.npy"))) // 2 + 1
        tt = np.repeat(tv[ball_full.slot_frames(tv, n30)], 2)
        tt[1::2] += 1 / 60.0
        return tt[int(round(start * 60)):]
    t = np.load(os.path.join(folder, "pts.npy"))
    return t[np.searchsorted(t, start - 1e-4):]


def linked_path(rows):
    """The ball path of the flights: ball_events.select(moving(link(rows))) (rows: frame, x, y, score, peak).
    Returns an array (frame, x, y, peak, track id)."""
    import numpy as np
    from ball_tracks import link, moving
    from ball_events import select
    if len(rows) < 2:
        return np.zeros((0, 5))
    return np.asarray(select(moving(link(rows))))


def _ball_track(video, a, b):
    """The ball path in [a, b] (A187, E446): the linked path of the blob file that the detection used, over [a, b] +-
    BALL_PAD s. [[t, x, y, track id]] in px of the 1920 frame. (Before E446: the best blob of each frame of the old file:
    one-frame spikes that the flights do not have.)"""
    import numpy as np
    src = blob_source(video)
    if src is None:
        return []
    path, start, folder = src

    def make():
        d = np.load(path)
        d = d[np.argsort(d[:, 0], kind="stable")]
        tt = _clock(folder, start)
        ft = tt[np.minimum(d[:, 0].astype(int), len(tt) - 1)]
        return d, ft, tt
    d, ft, tt = _cached(("blobs", path), [path], make)
    i0, i1 = np.searchsorted(ft, a - BALL_PAD), np.searchsorted(ft, b + BALL_PAD)
    p = linked_path(d[i0:i1])
    out = []
    for fr, x, y, _peak, tid in p:
        t = float(tt[min(int(fr), len(tt) - 1)])
        if a <= t <= b:
            out.append([round(t, 4), round(float(x), 1), round(float(y), 1), int(tid)])
    out.sort(key=lambda r: r[0])
    return out


def _court_track(video, a, b):
    import numpy as np
    import ball_events
    try:
        ws = ball_events.court_windows(os.path.join(LAB, "data", video))
    except (OSError, ValueError):
        return []
    def ground(w):
        # E461: the refined model of the window (court_refine; the bounce places use it through ball_events.ground_fix):
        # its H and the half models (near, far) when it has them; the court lines are drawn through it
        g = w.get("ground")
        return None if not g else {k: np.asarray(g[k], float).tolist() for k in ("H", "H_near", "H_far") if k in g}
    return [dict({"t0": w["t0"], "t1": w["t1"], "H": np.asarray(w["H"], float).tolist()}, **({"ground": ground(w)} if ground(w) else {}))
            for w in ws if w["t1"] > a - 5 and w["t0"] < b + 5]


def _match(pred, true, tol):
    import score_events as se
    return se.match(pred, true, tol)


# A188: the banner of the video page (the error at the playhead) and the pixel of a hit for the overlay
def side_of(court):
    """near or far of a court place (y in m, the far end > 0), or None."""
    return None if not court else ("far" if court[1] > 0 else "near")


def _par(*parts):
    parts = [p for p in parts if p]
    return f" ({', '.join(parts)})" if parts else ""


FALSE_WORD = {"falseExtra": "false", "notLabeled": "not labeled:", "betweenPoints": "between points:"}


def error_banner(kind, what, lab=None, det=None, text=""):
    """The short banner text of an error: the kind and the event, for example "missed bounce (near, out)" or
    "wrong in/out: label in, detection out". lab = the label mark, det = the detection (shot, bounce or net event)."""
    lab, det = lab or {}, det or {}
    if kind == "missed":
        if what == "hit":
            return f"missed {lab.get('kind', 'hit')}" + _par(lab.get("end"))
        if what == "bounce":
            return "missed bounce" + _par(side_of(lab.get("court")), "out" if lab.get("out") else None,
                                          "hidden" if lab.get("seen") is False else None)
        return "missed net" + _par(lab.get("net"))
    if kind in FALSE_WORD:
        w = FALSE_WORD[kind]
        if what == "hit":
            return f"{w} hit" + _par("near" if det.get("near") else "far")
        if what == "bounce":
            c = det.get("court")
            out = c is not None and not (abs(c[0]) <= 4.115 and abs(c[1]) <= 11.885)
            return f"{w} bounce" + _par(side_of(c), "out" if out else None)
        return f"{w} net" + _par(det.get("kind"))
    if kind == "wrongName":
        if what == "hit":
            return f"wrong hitter: label {lab.get('end')}, detection {'near' if det.get('near') else 'far'}"
        return f"wrong net kind: label {lab.get('net')}, detection {det.get('kind')}"
    if kind == "wrongInOut":
        c = det.get("court")
        inside = c is not None and abs(c[0]) <= 4.115 and abs(c[1]) <= 11.885
        return f"wrong in/out: label {'out' if lab.get('out') else 'in'}, detection {'in' if inside else 'out'}"
    return f"failed check: {text}"


def path_px(ball, t, tol=0.05):
    """The ball path point nearest to the time t (within tol s), as [x, y] px, or None. ball: [[t, x, y, id]] sorted by t."""
    import bisect
    if not ball:
        return None
    k = bisect.bisect_left([p[0] for p in ball], t)
    near = [p for p in ball[max(0, k - 1):k + 1] if abs(p[0] - t) <= tol]
    if not near:
        return None
    p = min(near, key=lambda p: abs(p[0] - t))
    return [p[1], p[2]]


LINES_LAB = os.path.join(LAB, "ws", "s3", "a190", "lines")    # S3 A190: the measured line widths of each lab court (<match>.json)


def court_line_rects(video):
    """E461: {"rects": [[name, x0, y0, x1, y1]], "source", "widths": {name: [m, flag]}}: each court line and centre mark
    as a rectangle in court metres (court_lines.rects of S3: the paint inside the outer edges). The widths are the
    measure of this court: the app stage court_lines.json in the work folder of the video, else the lab file of S3,
    else the defaults of court_lines. The page maps the 4 corners to the picture."""
    import court_lines
    lines, source = None, "defaults"
    app = _app_folder(video)
    for p in ([os.path.join(app, "court_lines.json")] if app else []) + [os.path.join(LINES_LAB, f"{video}.json")]:
        if os.path.isfile(p):
            with open(p, encoding="utf-8") as f:
                lines, source = json.load(f).get("lines"), p
            break
    rects = [[n, x0, y0, x1, y1] for n, ((x0, y0), (x1, y1)) in court_lines.rects(lines).items()]
    widths = {n: [court_lines.width_of(n, lines), ((lines or {}).get(n) or {}).get("flag", "default")
                  if isinstance((lines or {}).get(n), dict) else "default"] for n in court_lines.LINES}
    return {"rects": rects, "source": source, "widths": widths}


def one_mark(labels, shots, bounces):
    """A188 (user): a clean match (found, with no wrong in/out or wrong hitter) draws ONE mark on the video overlay: the
    detection, at its place. Both marks stay for a pair with an error (to compare), and the label mark stays for a miss
    and when the detection has no pixel. Sets "oneMark" on the label and on its detection. labels: "pair" = the index
    of the matched detection in shots (serve, shot) or bounces (bounce); "pairError" = the pair has an error. A net
    keeps its label mark (the overlay draws no detection net mark)."""
    for e in labels:
        det = {"serve": shots, "shot": shots, "bounce": bounces}.get(e["kind"])
        d = det[e["pair"]] if det is not None and e.get("pair") is not None else None
        e["oneMark"] = bool(d is not None and e.get("res") == "found" and not e.get("pairError") and d.get("px"))
        if d is not None:
            d["oneMark"] = e["oneMark"]
    return labels


def _causes():
    """{(fragment, round(t, 3)): text} of the A176 sort (the stage and the event at the miss)."""
    if not os.path.exists(A176):
        return {}

    def make():
        out = {}
        for r in json.load(open(A176)):
            txt = {"no row": "no rally row of the chain here", "no track": "the ball tracker has no ball here",
                   "no candidate": "a ball track, but no ball event of this kind (A176: often a wrong event kind)",
                   "dropped": "the ball event is there; the chain did not take it"}[r["stage"]]
            if r.get("near"):
                txt += "; events near it: " + ", ".join(f"{k} {dt:+.2f} s" for k, dt in r["near"][:3])
            out[(r["fragment"], round(r["t"], 3))] = f"A176 {r['sort']}: {txt}"
        return out
    return _cached(("a176",), [A176], make)


def item(item_id):
    """The data of page 2 for one item."""
    import score_events as se
    import shot_chain as sc
    man = manifest()
    L = labels()
    if item_id in man:
        r = man[item_id]
        video, typ = r["match"], "fragment"
        new = next((f for lv in ("small", "medium") for f in (history_entries(lv)[0] or {}).get("fragments", []) if f["id"] == item_id), None)
        a, b = new["window"] if new else r.get("labelWindow") or r["span"]
        clip = os.path.join(CASE_ROOT, r["clip"])
        media = {"file": clip, "t0": r["t0"], "kind": "fragment clip"} if os.path.exists(clip) else \
            {"file": video_file(video), "t0": 0.0, "kind": "full video"}
        title = item_id
        checks = []
    else:
        import cases
        c = next((x for x in cases.load_all() if x["id"] == item_id), None)
        if c is None:
            raise KeyError(item_id)
        video, typ = c["video"], "case"
        a, b = c["range"]["run"]
        # a fragment clip that holds the whole run range, else the full video
        fr = next((r for r in man.values() if r["match"] == video and r["t0"] <= a and
                   os.path.exists(os.path.join(CASE_ROOT, r["clip"])) and r.get("clipDur", 1e9) >= 0 and
                   (r.get("labelWindow") or r["span"])[1] >= b), None)
        media = {"file": os.path.join(CASE_ROOT, fr["clip"]), "t0": fr["t0"], "kind": f"fragment clip {fr['id']}"} if fr else \
            {"file": video_file(video), "t0": 0.0, "kind": "full video"}
        runs = library_runs()
        checks = [r for r in (runs[0][1] if runs else []) if r["id"] == item_id]
        title = f"{item_id} ({c['kind']})"
    # E448: two label files of the match can overlap (m001 and s024): each user mark once, the item's own file first
    evs = match_labels(L, video, a, b, own=item_id if typ == "fragment" else None)
    # E444: the labeled kinds and time of each label file of this match that overlaps the item
    scopes = []
    for fid, lbf in L.items():
        if lbf.get("match") != video:
            continue
        fe = [e for e in lbf.get("events", []) if a - END_PAD <= e["t"] <= b + END_PAD]
        lw = (man.get(fid) or {}).get("labelWindow")
        scopes += label_scope(fe, lw[0] if lw else min([e["t"] for e in fe], default=a))
    rows, rows_src = _rows(video)
    spans = point_spans(evs)
    fl, bev, nets, ffolder = _detection(video)
    rws = [x for x in rows if x["end"] > a and x["start"] < b]
    shots = sorted([dict(s, rowStart=x["start"]) for x in rows if x["start"] - 1.0 <= b and x["end"] + 2.5 >= a and isinstance(x.get("chain"), dict)
                    for s in x["chain"].get("shots") or [] if a - se.TOL_HIT <= s["t"] <= b + se.TOL_HIT], key=lambda s: s["t"])
    dbounce = [e for e in bev if e["kind"] == "bounce" and a <= e["t"] <= b]
    dnet = [e for e in nets if e["kind"] in ("net", "cord") and e.get("conf", 0) >= sc.NET_CONF and a <= e["t"] <= b]
    lh = [e for e in evs if e["kind"] in ("serve", "shot")]
    lb = [e for e in evs if e["kind"] == "bounce"]
    ln = [e for e in evs if e["kind"] == "net"]
    mh = _match([s["t"] for s in shots], [e["t"] for e in lh], se.TOL_HIT)
    mb = _match([e["t"] for e in dbounce], [e["t"] for e in lb], se.TOL_BOUNCE)
    mn = _match([e["t"] for e in dnet], [e["t"] for e in ln], se.TOL_NET)
    causes = _causes()
    errors = []

    def lane(evlist, pairs, pred, kind):
        got = {j: i for i, j in pairs}
        for j, e in enumerate(evlist):
            e["_res"] = "found" if j in got else "missed"
            e["_pair"] = got.get(j)
            if j not in got:
                errors.append({"kind": "missed", "what": kind, "t": e["t"], "time": fmt(e["t"]), "banner": error_banner("missed", kind, lab=e),
                               "text": f"missed {kind}" + (f" ({e.get('kind')} {e.get('end', '')})".rstrip() if kind == "hit" else
                                                          (" (hidden: the I key)" if e.get("seen") is False else "") if kind == "bounce" else ""),
                               "cause": causes.get((item_id, round(e["t"], 3)), "")})
        used = {i for i, _ in pairs}
        for i, p in enumerate(pred):
            if i in used:
                p["_res"] = "found"
            elif (fk := false_kind(kind + "s", p["t"], scopes, spans, rows)) == "falseExtra":
                p["_res"] = "false"
                errors.append({"kind": "falseExtra", "what": kind, "t": p["t"], "time": fmt(p["t"]), "text": f"false {kind} (no label)", "cause": "",
                               "banner": error_banner("falseExtra", kind, det=p)})
            elif fk == "betweenPoints":
                p["_res"] = "between"
                errors.append({"kind": "betweenPoints", "what": kind, "t": p["t"], "time": fmt(p["t"]), "cause": "",
                               "banner": error_banner("betweenPoints", kind, det=p),
                               "text": f"{kind} detection between points (outside every labeled point and every detected row)"})
            else:
                p["_res"] = "unlabeled"
                why = ("outside the time that the labels cover (after the last mark or before the label window)"
                       if any(kind + "s" in x["groups"] for x in scopes) else f"the labels of this part have no {kind}s")
                errors.append({"kind": "notLabeled", "what": kind, "t": p["t"], "time": fmt(p["t"]), "cause": "",
                               "banner": error_banner("notLabeled", kind, det=p),
                               "text": f"{kind} detection, not labeled: {why}"})
        return got
    gh = lane(lh, mh, shots, "hit")
    lane(lb, mb, dbounce, "bounce")
    gn = lane(ln, mn, dnet, "net")
    for j, i in gh.items():                            # wrong name: the hitter end
        if ("near" if shots[i]["near"] else "far") != lh[j].get("end"):
            lh[j]["_pairErr"] = True
            errors.append({"kind": "wrongName", "what": "hit", "t": lh[j]["t"], "time": fmt(lh[j]["t"]),
                           "banner": error_banner("wrongName", "hit", lab=lh[j], det=shots[i]),
                           "text": f"hitter: label {lh[j].get('end')}, chain {'near' if shots[i]['near'] else 'far'}", "cause": ""})
    for j, i in gn.items():
        k = "cord" if ln[j].get("net") == "cord" else "net"
        if dnet[i]["kind"] != k:
            errors.append({"kind": "wrongName", "what": "net", "t": ln[j]["t"], "time": fmt(ln[j]["t"]),
                           "banner": error_banner("wrongName", "net", lab=ln[j], det=dnet[i]),
                           "text": f"net: label {ln[j].get('net')}, detection {dnet[i]['kind']}", "cause": ""})
    # the user's in/out against the detection place (singles court; the serve box after a serve is not checked here)
    for j, e in enumerate(lb):
        i = next((i for i, jj in mb if jj == j), None)
        if i is None or not dbounce[i].get("court"):
            continue
        x, y = dbounce[i]["court"]
        inside = abs(x) <= 4.115 and abs(y) <= 11.885
        if inside == bool(e.get("out")):
            e["_pairErr"] = True
            errors.append({"kind": "wrongInOut", "what": "bounce", "t": e["t"], "time": fmt(e["t"]),
                           "banner": error_banner("wrongInOut", "bounce", lab=e, det=dbounce[i]),
                           "text": f"label {'out' if e.get('out') else 'in'}, detection place x {x:+.2f} y {y:+.2f} m", "cause": ""})
    for ch in checks:
        if ch["verdict"] in ("fail", "stale"):
            errors.append({"kind": "check", "what": ch["type"], "t": a, "time": fmt(a), "text": f"{ch['verdict']}: {ch['text']}", "cause": "",
                           "banner": error_banner("check", ch["type"], text=f"{ch['verdict']}: {ch['text']}")})
    errors.sort(key=lambda e: e["t"])
    pts = [{"n": k + 1, "start": s, "end": e} for k, (s, e, _) in enumerate(gt_points(video)) if e > a and s < b]
    cm = [c for c in comments() if c["item"] == item_id]
    margin = lambda c: None if not c else round(min(4.115 - abs(c[0]), 11.885 - abs(c[1])), 2)
    ball = _ball_track(video, a, b)
    hit_px = lambda e: e.get("px") or (path_px(ball, e["t"]) if e["kind"] in ("serve", "shot") else None)
    out = {"id": item_id, "title": title, "type": typ, "video": video, "conditions": conditions(video),
            "range": [a, b], "rangeText": f"{fmt(a)}-{fmt(b)}", "points": pts, "pointText": point_numbers(video, a, b),
            "media": {"t0": media["t0"], "kind": media["kind"], "name": os.path.basename(media["file"] or ""),
                      "exists": bool(media["file"]) and os.path.exists(media["file"])},
            "labels": [{"t": e["t"], "kind": e["kind"], "end": e.get("end"), "out": e.get("out"), "seen": e.get("seen"),
                        "net": e.get("net"), "px": hit_px(e), "pxFromPath": not e.get("px") and hit_px(e) is not None,
                        "court": e.get("court"), "margin": margin(e.get("court")), "res": e.get("_res"),
                        "pair": e.get("_pair"), "pairError": bool(e.get("_pairErr"))} for e in evs],
            "rows": [{"start": x["start"], "end": x["end"], "serverNear": x.get("serverNear"),
                      "case": (x.get("chain") or {}).get("case") if isinstance(x.get("chain"), dict) else None,
                      "nearWins": x.get("chainNearWins", x.get("nearWins")), "fault": bool(x.get("fault"))} for x in rws],
            "shots": [{"t": s["t"], "near": s["near"], "end": s.get("end"), "serve": s.get("how") == "first" or "serve" in s,
                       "px": path_px(ball, s["t"]), "res": s.get("_res")} for s in shots],
            "bounces": [{"t": e["t"], "px": e.get("px"), "court": e.get("court"), "margin": margin(e.get("court")),
                         "res": e.get("_res")} for e in dbounce],
            "nets": [{"t": e["t"], "kind": e["kind"], "px": e.get("px"), "res": e.get("_res")} for e in dnet],
            "flights": [f for f in fl if f["t1"] > a and f["t0"] < b],
            "ball": ball, "court": _court_track(video, a, b), "courtLines": court_line_rects(video),
            "errors": errors, "comments": cm, "checks": checks, "labeledScope": scopes,
            "sources": {"rows": rows_src, "flights": ffolder, "labels": "case_lib.labels (the truth: played on, track court)"}}
    one_mark(out["labels"], out["shots"], out["bounces"])
    return out


def media_path(item_id):
    """The local file of the video of an item (never a path from the request)."""
    man = manifest()
    if item_id in man:
        p = os.path.join(CASE_ROOT, man[item_id]["clip"])
        return p if os.path.exists(p) else video_file(man[item_id]["match"])
    import cases
    c = next((x for x in cases.load_all() if x["id"] == item_id), None)
    if c is None:
        return None
    a, b = c["range"]["run"]
    fr = next((r for r in man.values() if r["match"] == c["video"] and r["t0"] <= a and
               os.path.exists(os.path.join(CASE_ROOT, r["clip"])) and (r.get("labelWindow") or r["span"])[1] >= b), None)
    return os.path.join(CASE_ROOT, fr["clip"]) if fr else video_file(c["video"])


# A188: the label page from the lab dashboard (the video page opens it at the same time; an http page cannot open a
# file:// page). /lab-ws/<rel> maps to D:/bananashot-lab/ws/<rel> for these files only, so the relative clip paths of
# manifest.js (../../s1/cases/frags/<id>/clip.mp4) work. The page itself is the git copy (the same as the user's copy).
WS = os.path.join(LAB, "ws")
LABEL_WS = [(re.compile(r"s4/events/label_events\.html"), lambda rel: os.path.join(HERE, "label_events.html"), "text/html; charset=utf-8"),
            (re.compile(r"s4/events/(manifest|faults|sides)\.js"), lambda rel: os.path.join(WS, rel), "text/javascript; charset=utf-8"),
            (re.compile(r"s\d+/cases/frags/[A-Za-z0-9_-]+/clip\.mp4"), lambda rel: os.path.join(WS, rel), "video/mp4")]


def label_ws_file(rel):
    """(path, content type) of an allowed file of the label page, or None (any other path: not served)."""
    for pat, where, ctype in LABEL_WS:
        if pat.fullmatch(rel):
            p = where(rel)
            return (p, ctype) if os.path.isfile(p) else None
    return None


# A188: the label page on the lab dashboard reads and writes the event label files through the server (a browser
# cannot get a folder path, so no folder pick). Only <id>.events.json (read and write) and <id>.mapped.json (read)
# of the fragment ids of manifest.js, in the one label folder; the name never becomes a path by itself. A write
# keeps the savedAt rule of the page: a doc older than the file on the disk is refused (409), so an old browser copy
# never overwrites a newer file. Before an overwrite the old file goes to <label folder>-backup/<id>.events.<time>.json.
LABEL_DIR = os.environ.get("LAB_LABELS") or os.path.join(WS, "s1", "cases", "labels")
LABEL_NAME = re.compile(r"([A-Za-z0-9_-]+)\.(events|mapped)\.json")


def label_ids():
    """The fragment ids of the label page (manifest.js of ws/s4/events)."""
    with open(os.path.join(WS, "s4", "events", "manifest.js"), encoding="utf-8") as f:
        s = f.read()
    return {x["id"] for x in json.loads(s[s.index("{"):s.rindex("}") + 1])["fragments"]}


def label_backup_dir():
    return LABEL_DIR.rstrip("/\\") + "-backup"


def _label_path(name, kinds):
    m = LABEL_NAME.fullmatch(name or "")
    if not m or m.group(2) not in kinds or m.group(1) not in label_ids():
        return None
    return os.path.join(LABEL_DIR, f"{m.group(1)}.{m.group(2)}.json"), m.group(1)


def read_label(name):
    """The bytes of a label file, or None (no such file, or not a label file of a known fragment)."""
    p = _label_path(name, ("events", "mapped"))
    if p is None or not os.path.isfile(p[0]):
        return None
    with open(p[0], "rb") as f:
        return f.read()


def write_label(name, text):
    """(HTTP code, JSON body). Writes the text of the page as it is, after the checks."""
    p = _label_path(name, ("events",))
    if p is None:
        return 400, json.dumps({"error": "not an event label file of a known fragment"})
    path, fid = p
    try:
        doc = json.loads(text)
    except (TypeError, ValueError):
        return 400, json.dumps({"error": "not JSON"})
    if not isinstance(doc, dict) or doc.get("kind") != "bananashot-event-labels" or doc.get("fragment") != fid \
            or not isinstance(doc.get("savedAt"), str):
        return 400, json.dumps({"error": f"not an event label doc of {fid} with savedAt"})
    if os.path.isfile(path):
        with open(path, encoding="utf-8", newline="") as f:
            old_text = f.read()
        if old_text == text:
            return 200, json.dumps({"ok": True, "same": True})
        try:
            old_at = json.loads(old_text).get("savedAt") or ""
        except ValueError:
            old_at = ""
        if old_at > doc["savedAt"]:
            return 409, json.dumps({"error": "the file on the disk is newer", "savedAt": old_at})
        os.makedirs(label_backup_dir(), exist_ok=True)
        stamp = time.strftime("%Y%m%d-%H%M%S") + f"-{int(time.time() * 1000) % 1000:03d}"
        shutil.copy2(path, os.path.join(label_backup_dir(), f"{fid}.events.{stamp}.json"))
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8", newline="") as f:
        f.write(text)
    os.replace(tmp, path)
    return 200, json.dumps({"ok": True})


def send_media(h, item_id):
    """The video file of a known item with HTTP range support (seek)."""
    return send_file(h, media_path(item_id))


def send_file(h, path):
    """A local video file with HTTP range support (seek). path comes from the code, never from the request."""
    if not path or not os.path.isfile(path):
        return h._send(404, "no video file", "text/plain")
    size = os.path.getsize(path)
    rng = h.headers.get("Range")
    a, b = 0, size - 1
    if rng:
        m = re.match(r"bytes=(\d*)-(\d*)", rng)
        if m:
            if m.group(1):
                a = int(m.group(1))
                b = int(m.group(2)) if m.group(2) else min(size - 1, a + 8 * 2 ** 20 - 1)
            else:
                a = max(0, size - int(m.group(2)))
    b = min(b, size - 1)
    ctype = "video/quicktime" if path.lower().endswith(".mov") else "video/mp4"
    h.send_response(206 if rng else 200)
    h.send_header("Content-Type", ctype)
    h.send_header("Accept-Ranges", "bytes")
    h.send_header("Content-Length", str(b - a + 1))
    if rng:
        h.send_header("Content-Range", f"bytes {a}-{b}/{size}")
    h.end_headers()
    with open(path, "rb") as f:
        f.seek(a)
        left = b - a + 1
        try:
            while left > 0:
                chunk = f.read(min(1 << 20, left))
                if not chunk:
                    break
                h.wfile.write(chunk)
                left -= len(chunk)
        except (ConnectionError, OSError):
            pass


def send_frame(h, item_id, t):
    """One frame of the video at source time t as JPEG (ffmpeg; for a browser that cannot decode the video)."""
    import subprocess
    path = media_path(item_id)
    if not path:
        return h._send(404, "no video", "text/plain")
    man = manifest()
    t0 = man[item_id]["t0"] if item_id in man and path.endswith("clip.mp4") else 0.0
    if item_id not in man and path.endswith("clip.mp4"):
        fr = next((r for r in man.values() if os.path.join(CASE_ROOT, r["clip"]) == path), None)
        t0 = fr["t0"] if fr else 0.0
    ss = max(0.0, float(t) - t0)
    p = subprocess.run(["ffmpeg", "-v", "error", "-ss", f"{ss:.3f}", "-i", path, "-frames:v", "1", "-vf", "scale=1280:-2",
                        "-f", "image2", "-c:v", "mjpeg", "-q:v", "4", "pipe:1"], capture_output=True, timeout=60)
    if p.returncode or not p.stdout:
        return h._send(500, p.stderr.decode("utf-8", "replace")[-400:] or "ffmpeg failed", "text/plain")
    return h._send(200, p.stdout, "image/jpeg")
