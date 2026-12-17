"""The labeled test library (A162; design: docs/auto-analysis/test-library.md, journal E347, E348).

A case is one JSON file "case/1" in cases/<kind>/<id>.json: a video, an eval range and a run range, the user labels
that give the expected values, a list of checks, and the baseline verdict of each check. The runner reads stored
outputs: it runs no stage, so it takes seconds.

  python cases.py run [--level unit] [--kind <kind>] [--case <id>] [--bench <run>] [--json <file>]
  python cases.py refresh [--video <video>] [--case <id>] [--yes]
  python cases.py baseline [--case <id>] [--fixed] fill each empty baseline with the verdict now (not stale);
                                                     --fixed: also pass for a check that passes again (A177)
  python cases.py candidates <video> [--bench <run>] [--work <folder>]
                                                     case candidates of a match run: rare kinds, rows that differ
                                                     from the user's marks, rows where the chain doubts
  python cases.py convert-hard                       the cases of hard_cases.json -> cases/<kind>/<id>.json
  python cases.py add-gt <mid> <t> <id> <kind> <found> [--no-row] [--level unit]
                                                     a case from the user's point marks of a lab match (gt.json, ends.json)
  python cases.py add-range <mid> <t0> <t1> <id> <kind> <found> [--level e2e]
                                                     a case with each marked point of the range (L3), and the seen
                                                     labels of the fragments in it
  python cases.py add-fragment <fragment> <id> <kind> <found>
                                                     a case of a labeled case_lib fragment: its labeled events and the
                                                     marked points in its label window
  python cases.py add-integration <fragment> <id> <found> [--hold T TEXT]
                                                     an L2 case of a labeled medium fragment: each marked point with
                                                     the winner, the server end, the server and winner as P1 or P2 and
                                                     the first-serve fault; --hold: a doubtful label gives skip
  python cases.py add-faults <fragment> <prefix> <found> [--hold T TEXT]
                                                     a unit case for each labeled first-serve fault of a fragment
  python cases.py add-judge <prefix> <found> [--hold MATCH:T TEXT]
                                                     a truth_judge case (A161) for each marked point that is fully in
                                                     a label window; --hold: a label conflict gives skip
  python cases.py add-rare <video> <prefix> <found> [--bench <run>] [--work <folder>] [--dry]
                                                     a case for each rare candidate that the user's labels cover

The rows of a video:
  lab  the chain rows of a bench run (rows.json, Lab LOMO: models that did not see the match), as hard_cases.py: the
       run of the refresh state, else the pinned run (labBench of hard_cases.json), else the newest run.
  app  result.json of a detect.py work folder: the folder of the refresh state, else the "output" of the video in
       hard_cases.json.

The stale rule (manager, Q2 of E347): the rows must come from the code under test. A check gives "stale", not pass
or fail, when the judge code (JUDGE_ENTRIES and the modules that they import) changed since the rows were made, when
that code is not known, or when a stored heavy stage of an app video is not of this code (detect.py --plan).
"refresh" makes new rows with the code under test:
  lab  bench.py run --no-heldout from a snapshot of HEAD (the code must be committed; bench.py takes heavy_lock for its
       heavy parts). The run is the lab LOMO set, about 20 min.
  app  the light refresh: the rallies and winners stages of detect.py on the stored files of the work folder of the
       video (cases/videos.json "work"), in a new process; nothing is written into that folder. Seconds, CPU.
       When detect.py --plan says that a heavy stage is stale, --yes gives each case a range run of detect.py on its
       run range, through heavy_lock, in a work copy (WORK_ROOT/<video>/<case id>; the media outputs are hard links and
       the media stage is refused). A video with "noRerun" (the iPhone video: the user's rule) gets no range run.

Check types: the four types of hard_cases.py (no_row, row, shot, fault; the same code); "event" (A160): the seen
labels of the case ("expect.seen": the case_lib label events as they are, with an optional tol; the serve faults from
score_events.serve_faults) against the events that the chain code of now finds in the stored stage outputs
(score_events.match_case, S4; "noExtra": true also fails an event with no label); "truth_judge" (A161, S3): the end
rule of truth_judge on the labeled events of the one marked point in the eval range against "expect.judge.winner"
(the winner end of the marks; truth_judge.match_case). It reads only labels and marks, so it is never stale. A check
with "hold" (a text) gives "skip": a label conflict that waits for the user's decision.

Mode (A164): "mode": "precise" (the default) checks the rows of the full detection (the bench rows of a lab match,
the light refresh of an app video). "mode": "rough" checks the Rough rows: detect.py with ballPass off, that is the
base rally model (audio, mel, dino; the fold model of a lab training match) and chain.segments with no flights. The
runner makes the Rough rows itself (cases.py _rough, in a new process; a few seconds a video) and keeps them in
ROUGH_DIR under the judge code hash and the model files, so they are never stale by the code. For an app video they
read the stored features of its work folder: stale when the light refresh found stale heavy stages.

Rules: the expected values come only from user labels (agents do not label). A case on a held-out video (matches.json
"testOnly") is an error. A BROKEN case (baseline pass, now fail) gives the exit code 1.
"""
import argparse, glob, hashlib, json, os, shutil, subprocess, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import hard_cases

CASE_DIR = os.path.join(HERE, "cases")
FORMAT = "case/1"
LEVELS = ("unit", "integration", "e2e")
STATUS = ("candidate", "open", "regression")
WAITING = {"event": "waits for score_events.match_case (S4, A160)"}
CHECKS = hard_cases.CHECKS + ("event", "truth_judge")
VERDICTS = ("pass", "fail", "skip", "stale")
PAD = (15.0, 5.0)                                   # the run range: the eval range with this pad (s before, s after)
JUDGE_ENTRIES = ("chain", "rally_model", "pipeline")
NOT_JUDGE = {"bench", "heavy_lock", "gpu_lock"}                   # in the closure of pipeline, but no output of the chain
LIGHT = {"rallies", "winners"}                      # the stages that a light refresh may run
LAB = "D:/bananashot-lab"
WORK_ROOT = os.path.join(LAB, "ws", "s5", "cases", "work")
STATE = os.path.join(LAB, "ws", "s5", "cases", "state.json")
LINKED = ("kf", "audio.flac")                       # media outputs: hard links in a work copy (read only)
MODES = ("precise", "rough")                        # A164: the rows that a case checks (default precise)
ROUGH_DIR = os.path.join(LAB, "ws", "s5", "cases", "rough")
# A162 L2 (integration): optional fields of a "row" check for a sequence of points: the server end (serverNear), the
# server and the winner as players (P1, P2: they test the end change and the serve order), and the first-serve fault
# of the point (fault: the row has a fault candidate or not). The values allowed for each field:
SEQ_FIELDS = {"serverNear": (True, False), "server": ("P1", "P2"), "winner": ("P1", "P2"), "fault": (True, False)}


# ---- the case file

def check_form(c, path=""):
    """Raises ValueError when the case is not a complete case/1."""
    where = f"case {c.get('id', path)}"
    for k in ("format", "id", "level", "kind", "video", "range", "labels", "expect", "checks", "baseline", "status", "found"):
        if k not in c:
            raise ValueError(f"{where}: no {k}")
    if c["format"] != FORMAT:
        raise ValueError(f"{where}: format {c['format']}")
    if c["level"] not in LEVELS or c["status"] not in STATUS:
        raise ValueError(f"{where}: level {c['level']} or status {c['status']}")
    if c.get("mode", "precise") not in MODES:
        raise ValueError(f"{where}: mode {c.get('mode')}")
    for k in ("eval", "run"):
        a, b = c["range"].get(k, (None, None))
        if not (isinstance(a, (int, float)) and isinstance(b, (int, float)) and a <= b):
            raise ValueError(f"{where}: range {k}")
    if c["status"] != "candidate" and not c["labels"]:
        raise ValueError(f"{where}: no user labels (only a candidate has none)")
    if len(c["baseline"]) != len(c["checks"]):
        raise ValueError(f"{where}: one baseline for each check")
    for chk, base in zip(c["checks"], c["baseline"]):
        if chk.get("type") not in CHECKS:
            raise ValueError(f"{where}: check type {chk.get('type')}")
        if base not in ("pass", "fail", None):
            raise ValueError(f"{where}: baseline {base}")
        for k, ok in SEQ_FIELDS.items():
            if k in chk and chk[k] not in ok:
                raise ValueError(f"{where}: {k} {chk[k]}")
    return c


def load_all(root=CASE_DIR, level=None, kind=None, ids=None):
    """The cases (sorted by id), with a form check, a check of the ids, and the held-out guard."""
    out, seen = [], set()
    for f in sorted(glob.glob(os.path.join(root, "*", "*.json"))):
        with open(f, encoding="utf-8") as fh:
            c = check_form(json.load(fh), f)
        if c["id"] in seen:
            raise ValueError(f"case {c['id']}: the id is there twice")
        seen.add(c["id"])
        c["_file"] = f
        out.append(c)
    bad = sorted({c["video"] for c in out} & hard_cases.held_out())
    if bad:
        raise ValueError(f"held-out videos must not have cases: {bad}")
    out = [c for c in out if (level is None or c["level"] == level) and (kind is None or c["kind"] == kind)
           and (not ids or c["id"] in ids)]
    return sorted(out, key=lambda c: c["id"])


def write_case(c, root=CASE_DIR):
    """Writes the case to root/<kind>/<id>.json (after the form check)."""
    check_form(c)
    d = os.path.join(root, c["kind"])
    os.makedirs(d, exist_ok=True)
    f = os.path.join(d, c["id"] + ".json")
    body = {k: v for k, v in c.items() if not k.startswith("_")}
    with open(f, "w", encoding="utf-8", newline="\r\n") as fh:
        json.dump(body, fh, indent=1, ensure_ascii=False)
        fh.write("\n")
    return f


def eval_range(check, t):
    if check["type"] == "no_row":
        return [check["from"], check["to"]]
    if "start" in check:
        return [check["start"], check["end"]]
    return list(t) if isinstance(t, (list, tuple)) else [t, t]


def run_range(ev):
    return [round(max(0.0, ev[0] - PAD[0]), 2), round(ev[1] + PAD[1], 2)]


# ---- the converter and new cases

def hard_kind(h):
    """The kind of a hard case from its check: false-row, serve-fault, missed-shot, shot-in-row, winner, missed-point,
    or control (the issue says "control")."""
    c = h["check"]
    if "control" in h["issue"].lower():
        return "control"
    if c["type"] == "no_row":
        return "false-row"
    if c["type"] == "fault":
        return "serve-fault"
    if c["type"] == "shot":
        return "missed-shot"
    return "shot-in-row" if "shot" in c else "winner" if "nearWins" in c else "missed-point"


def from_hard(h):
    """A hard case of hard_cases.json as a case/1 (level unit; the check, the baseline and the id stay)."""
    ev = eval_range(h["check"], h["t"])
    return {"format": FORMAT, "id": h["id"], "level": "unit", "kind": hard_kind(h), "tags": ["hard-case", h["issue"]],
            "video": h["video"], "range": {"eval": ev, "run": run_range(ev)}, "fragment": None,
            "labels": [{"source": h["source"], "labeler": "user"}],
            "expect": {"seen": [], "judge": {"text": h["expected"], "wrong": h["wrong"]}},
            "checks": [h["check"]], "baseline": [h["baseline"]],
            "status": "regression" if h["baseline"] == "pass" else "open", "found": "hard_cases.json (A90)"}


def gt_point(mid, t, data_root=None):
    """(point, end row) of the user's marks of a lab match: the point that has t, or that starts at most 8 s after t
    (a detected start is often before the mark). (None, None) when no point is there."""
    d = os.path.join(data_root or os.path.join(LAB, "data"), mid)
    pts = json.load(open(os.path.join(d, "gt.json"), encoding="utf-8"))["points"]
    ends = {e["id"]: e for e in json.load(open(os.path.join(d, "ends.json"), encoding="utf-8"))}
    for p in sorted(pts, key=lambda p: p["startMs"]):
        a, b = p["startMs"] / 1000, p["endMs"] / 1000
        if a - 0.5 <= t <= b or t <= a <= t + 8:
            return p, ends.get(p["id"])
    return None, None


def from_gt(mid, t, cid, kind, found, no_row=False, level="unit", data_root=None):
    """A case from the user's point marks (gt.json; the winner end from ends.json). no_row: the case expects no row
    at t (a false row), and the marks must have no point within 10 s."""
    p, e = gt_point(mid, t, data_root)
    src = [{"source": f"gt.json and ends.json of {mid} (the user's point marks)", "labeler": "user"}]
    if no_row:
        if p is not None and abs(p["startMs"] / 1000 - t) < 10:
            raise ValueError(f"{mid} {t}: the marks have a point at {p['startMs'] / 1000}: not a false row")
        chk = {"type": "no_row", "from": round(t - 3, 2), "to": round(t + 4, 2)}
        judge = {"text": "no point here (the marks have none)"}
    else:
        if p is None or e is None or e.get("winnerNear") is None:
            raise ValueError(f"{mid} {t}: no marked point with a winner end")
        chk = {"type": "row", "start": p["startMs"] / 1000, "end": p["endMs"] / 1000, "nearWins": e["winnerNear"]}
        judge = {"text": f"a point {chk['start']}-{chk['end']} s, the {'near' if e['winnerNear'] else 'far'} player wins"}
    ev = eval_range(chk, t)
    return {"format": FORMAT, "id": cid, "level": level, "kind": kind, "tags": [], "video": mid,
            "range": {"eval": ev, "run": run_range(ev)}, "fragment": None, "labels": src,
            "expect": {"seen": [], "judge": judge}, "checks": [chk], "baseline": [None], "status": "open",
            "found": found}


_WINDOWS = {}


def label_window(fid, L):
    """The label window of a fragment: the field of the label file, else the case_lib manifest (case_lib.py windows)."""
    if L.get("labelWindow"):
        return L["labelWindow"]
    if not _WINDOWS:
        import case_lib
        try:
            rows = json.load(open(os.path.join(case_lib.ROOT, "manifest.json"), encoding="utf-8"))["fragments"]
        except OSError:
            rows = []
        _WINDOWS.update({r["id"]: r.get("labelWindow") for r in rows})
        _WINDOWS.setdefault("", None)
    return _WINDOWS.get(fid)


def seen_labels(mid, t0, t1, labels=None):
    """(events, fragment ids): the user's event labels (case_lib small fragments of the video mid) with t in [t0, t1],
    as they are (no "rate"). labels: {fragment id: label file}, default case_lib.labels(). The label window of a
    fragment is the part that the user labeled: each event in it has a label, so the events of [t0, t1] inside a label
    window are all labeled."""
    if labels is None:
        import case_lib
        labels = case_lib.labels(warn=lambda *a: None)
    out, ids = [], []
    for fid, L in sorted(labels.items()):
        if L.get("match") != mid or L.get("skip") or L.get("unsure") or L.get("level", "small") != "small":
            continue
        w = label_window(fid, L)
        if not w or min(w[1], t1) <= max(w[0], t0):
            continue                                     # no overlap with the range
        ev = [{k: v for k, v in e.items() if k != "rate"} for e in L["events"] if t0 <= e["t"] <= t1]
        ev = [e for e in ev if not any(x["kind"] == e["kind"] and abs(x["t"] - e["t"]) < 0.05 for x in out)]
        if ev:                                           # two fragments that overlap: each event one time
            out += ev
            ids.append(fid)
    return sorted(out, key=lambda e: e["t"]), ids


def label_cover(mid, t0, t1, labels=None):
    """True when the label windows of the labeled fragments of mid cover all of [t0, t1]."""
    if labels is None:
        import case_lib
        labels = case_lib.labels(warn=lambda *a: None)
    ws = sorted(w for w in (label_window(f, L) for f, L in labels.items() if L.get("match") == mid and not L.get("skip")
                            and not L.get("unsure") and L.get("level", "small") == "small") if w)
    t = t0
    for a, b in ws:
        if a <= t + 1e-6:
            t = max(t, b)
    return t >= t1 - 1e-6


def net_play_after(seen):
    """True when a labeled net event is followed by a shot (play after the net touch)."""
    ev = sorted(seen, key=lambda e: e["t"])
    return any(e["kind"] == "net" and nxt["kind"] == "shot" for e, nxt in zip(ev, ev[1:]))


def _labels_src(ids):
    return [{"source": f"case_lib labels/{f}.events.json (the label page)", "labeler": "user"} for f in ids]


def from_range(mid, t0, t1, cid, kind, found, level="e2e", data_root=None, labels=None, need_rows=True):
    """A case over [t0, t1] of a lab match: a "row" check (with the winner end) for each marked point that is in the
    range, and an "event" check with the seen labels of the fragments in it (A160)."""
    d = os.path.join(data_root or os.path.join(LAB, "data"), mid)
    pts = json.load(open(os.path.join(d, "gt.json"), encoding="utf-8"))["points"]
    ends = {e["id"]: e for e in json.load(open(os.path.join(d, "ends.json"), encoding="utf-8"))}
    checks = []
    for p in sorted(pts, key=lambda p: p["startMs"]):
        a, b = p["startMs"] / 1000, p["endMs"] / 1000
        if a >= t0 and b <= t1:
            chk = {"type": "row", "start": a, "end": b}
            w = (ends.get(p["id"]) or {}).get("winnerNear")
            if w is not None:
                chk["nearWins"] = w
            checks.append(chk)
    if not checks and need_rows:
        raise ValueError(f"{mid} {t0}-{t1}: no marked point in the range")
    seen, ids = seen_labels(mid, t0, t1, labels)
    if seen:
        checks.append({"type": "event"})
    if not checks:
        raise ValueError(f"{mid} {t0}-{t1}: no marked point and no seen labels in the range")
    ev = [t0, t1]
    return {"format": FORMAT, "id": cid, "level": level, "kind": kind, "tags": [], "video": mid,
            "range": {"eval": ev, "run": run_range(ev)}, "fragment": None,
            "labels": [{"source": f"gt.json and ends.json of {mid} (the user's point marks)", "labeler": "user"}] + _labels_src(ids),
            "expect": {"seen": seen, "judge": {"text": f"{sum(c['type'] == 'row' for c in checks)} marked points, each "
                                               "with its row and the winner end of the marks"}},
            "checks": checks, "baseline": [None] * len(checks), "status": "open", "found": found}


JUDGE_PAD = 3.0          # s around the marked point: the run range of a judge case (the check reads no output)


def from_judge(r, cid, found, hold=None):
    """A "truth_judge" case (A161) of one marked point that is fully in a label window: r is a truth_judge.measure row.
    The expected winner is the winner end of the marks (ends.json winnerNear); the events are the fragment labels,
    which match_case reads. hold: a text that makes the check "skip" (a label conflict)."""
    if r["truth"] is None:
        raise ValueError(f"{r['match']} {r['start']:.1f}: no winner end in the marks")
    chk = {"type": "truth_judge"}
    if hold:
        chk["hold"] = hold
    win = "near" if r["truth"] else "far"
    return {"format": FORMAT, "id": cid, "level": "unit", "kind": "truth-judge", "tags": [r["case"]] if r.get("case") else [],
            "video": r["match"], "range": {"eval": [round(r["start"], 2), round(r["end"], 2)],
                                           "run": [round(r["start"] - JUDGE_PAD, 2), round(r["end"] + JUDGE_PAD, 2)]},
            "fragment": r["fragment"],
            "labels": [{"source": f"ends.json of {r['match']} (the user's winner end)", "labeler": "user"},
                       {"source": f"case_lib labels/{r['fragment']}.events.json (the label page)", "labeler": "user"}],
            "expect": {"seen": [], "judge": {"winner": win, "text": "the end rule of truth_judge on the labeled events "
                                             "gives the winner end of the marks"}},
            "checks": [chk], "baseline": [None], "status": "open", "found": found}


def from_fragment(fid, cid, kind, found, data_root=None, labels=None, manifest=None):
    """A case of a labeled case_lib fragment: the "event" check of its labeled events, and a "row" check for each
    marked point in its label window (from_range on the label window). A fragment of a first-serve fault often has no
    marked point in its window (the marks start at the second serve): then only the event check."""
    import case_lib
    labels = case_lib.labels(warn=lambda *a: None) if labels is None else labels
    if fid not in labels:
        raise ValueError(f"{fid}: no labels")
    L = labels[fid]
    w = label_window(fid, L)
    c = from_range(L["match"], round(w[0], 2), round(w[1], 2), cid, kind, found, "unit", data_root, {fid: L}, False)
    c["fragment"] = fid
    c["tags"] = list(L.get("kinds") or [])
    return c


def from_integration(fid, cid, found, data_root=None, labels=None, holds=(), manifest=None):
    """A162 L2: a case of a labeled medium fragment (a sequence of games, across an end change). For each marked point
    fully in the label window a "row" check with the winner end (ends.json), the server end (the user's serve labels,
    label_faults.infer_faults: the last serve that is no fault before the point end), the server and the winner as
    players (ends.json nearPlayer, gt.json outcome) and the first-serve fault (a fault serve before the serve in play;
    no field when a serve of the point is "unsure"). An "event" check with all the labeled events of the window.
    holds: [(t, text)]: the row check of the point with t (from the end of the point before to its end) gets
    "hold" (a doubtful label that waits for the user: the check gives skip).
    Marks only: a medium fragment of the case_lib manifest with no event labels (manifest: {id: row}, default the
    case_lib manifest). Then the server end is ends.json "serverNearRules" (the tennis rules on the user's point marks;
    the same as the serve labels on all 19 points of m001, E392), with no fault field and no event check."""
    import case_lib, label_faults
    labels = case_lib.labels(warn=lambda *a: None) if labels is None else labels
    if fid in labels:
        L = labels[fid]
        mid, (w0, w1) = L["match"], label_window(fid, L)
        F = label_faults.infer_faults(L["events"], label_faults.user_check(fid))
    else:
        if manifest is None:
            manifest = {r["id"]: r for r in json.load(open(os.path.join(case_lib.ROOT, "manifest.json"), encoding="utf-8"))["fragments"]}
        if fid not in manifest or manifest[fid].get("level") != "medium":
            raise ValueError(f"{fid}: no labels")
        L = {"match": manifest[fid]["match"], "events": [], "kinds": list(manifest[fid].get("kinds") or []) + ["marks only"]}
        mid, (w0, w1), F = L["match"], manifest[fid]["labelWindow"], None
    d = os.path.join(data_root or os.path.join(LAB, "data"), mid)
    pts = sorted(json.load(open(os.path.join(d, "gt.json"), encoding="utf-8"))["points"], key=lambda p: p["startMs"])
    ends = {e["id"]: e for e in json.load(open(os.path.join(d, "ends.json"), encoding="utf-8"))}
    checks = []
    for p in pts:
        a, b = p["startMs"] / 1000, p["endMs"] / 1000
        if not (a >= w0 and b <= w1):
            continue
        prev = max([q["endMs"] / 1000 for q in pts if q["endMs"] / 1000 < a] or [w0 - 30.0])
        sv = [f for f in F if prev < f["t"] <= b] if F is not None else []
        play = [f for f in sv if f["fault"] is not True]
        e = ends.get(p["id"]) or {}
        chk = {"type": "row", "start": a, "end": b}
        if e.get("winnerNear") is not None:
            chk["nearWins"] = e["winnerNear"]
        srv = play[-1] if play else (sv[-1] if sv else None)
        if F is None and e.get("serverNearRules") is not None:
            chk["serverNear"] = bool(e["serverNearRules"])
        elif srv is not None:
            chk["serverNear"] = srv["end"] == "near"
        if "serverNear" in chk:
            if e.get("nearPlayer") in ("P1", "P2"):
                other = "P2" if e["nearPlayer"] == "P1" else "P1"
                chk["server"] = e["nearPlayer"] if chk["serverNear"] else other
        if p.get("outcome") in ("P1", "P2"):
            chk["winner"] = p["outcome"]
        if sv and not any(f["fault"] == "unsure" for f in sv):
            chk["fault"] = any(f["fault"] is True for f in sv if not play or f["t"] < play[-1]["t"])
        hold = [text for t, text in holds if prev < t <= b]
        if hold:
            chk["hold"] = "; ".join(hold)
        checks.append(chk)
    if not checks:
        raise ValueError(f"{fid}: no marked point in the label window")
    seen = sorted(({k: v for k, v in x.items() if k != "rate"} for x in L["events"] if w0 <= x["t"] <= w1), key=lambda x: x["t"])
    if seen:
        checks.append({"type": "event"})
    ev = [round(w0, 2), round(w1, 2)]
    return {"format": FORMAT, "id": cid, "level": "integration", "kind": "games-sequence", "tags": list(L.get("kinds") or []),
            "video": mid, "range": {"eval": ev, "run": run_range(ev)}, "fragment": fid,
            "labels": [{"source": f"gt.json and ends.json of {mid} (the user's point marks)", "labeler": "user"}]
            + (_labels_src([fid]) if F is not None else []),
            "expect": {"seen": seen, "judge": {"text": f"{sum(c['type'] == 'row' for c in checks)} marked points in a sequence: "
                                               "each row with the winner end, the server end, the server and the winner "
                                               "(P1, P2) and the first-serve fault"}},
            "checks": checks, "baseline": [None] * len(checks), "status": "open", "found": found}


FAULT_SPAN = (1.0, 1.5)          # s before and after a labeled fault serve: the span of the "fault" check of a unit case


def from_fault_serves(fid, prefix, found, labels=None, holds=()):
    """A162 L1: a unit case for each labeled first-serve fault of a fragment (label_faults.infer_faults: fault True;
    an "unsure" serve gives no case). Checks: "fault" in FAULT_SPAN around the serve, and "event" with the labeled
    events from the fault serve to the next serve (eval range: 1 s before the serve to 0.2 s before the next serve).
    holds: [(t, text)]: a case with a hold time in its eval range gets "hold" on both checks."""
    import case_lib, label_faults
    labels = case_lib.labels(warn=lambda *a: None) if labels is None else labels
    if fid not in labels:
        raise ValueError(f"{fid}: no labels")
    L = labels[fid]
    E = sorted(({k: v for k, v in e.items() if k != "rate"} for e in L["events"]), key=lambda e: e["t"])
    F = label_faults.infer_faults(L["events"], label_faults.user_check(fid))
    out = []
    for f in F:
        if f["fault"] is not True:
            continue
        t = f["t"]
        nxt = min([e["t"] for e in E if e["kind"] == "serve" and e["t"] > t + 0.05] or [t + 6.0])
        ev = [round(t - FAULT_SPAN[0], 2), round(nxt - 0.2, 2)]
        seen = [e for e in E if t - 0.05 <= e["t"] <= ev[1]]
        after = next((e for e in seen if e["kind"] != "serve"), None)
        tags = [f"{f['end']} serve"] + (["net stop"] if after and after["kind"] == "net" and after.get("net") == "stop" else
                                        ["net cord"] if after and after["kind"] == "net" else
                                        ["bounce out"] if after and after["kind"] == "bounce" and after.get("out") else [])
        checks = [{"type": "fault", "start": round(t - FAULT_SPAN[0], 2), "end": round(t + FAULT_SPAN[1], 2)}, {"type": "event"}]
        hold = [text for h, text in holds if ev[0] <= h <= ev[1]]
        if hold:
            for k in checks:
                k["hold"] = "; ".join(hold)
        out.append({"format": FORMAT, "id": f"{prefix}{len(out) + 1:02d}", "level": "unit", "kind": "serve-fault",
                    "tags": tags, "video": L["match"], "range": {"eval": ev, "run": run_range(ev)}, "fragment": fid,
                    "labels": _labels_src([fid]),
                    "expect": {"seen": seen, "judge": {"text": f"a first-serve fault ({f['end']} serve, label_faults: "
                                                       f"{f.get('reason')}): a fault clip, and no point with a winner"}},
                    "checks": checks, "baseline": [None] * len(checks), "status": "open", "found": found})
    return out


def truth_point(t0, t1, truth=None):
    """("point", clip) for the clip of the iPhone review (iphone_truth.json) that a row [t0, t1] matches, ("none",
    deleted row or fault clip) for a row that the user deleted or made a fault clip, else (None, None)."""
    truth = truth or json.load(open(os.path.join(HERE, "iphone_truth.json"), encoding="utf-8"))
    p = hard_cases.matched_row([q for q in truth["points"] if not q.get("fault")], t0, t1)
    if p is not None:
        return "point", p
    q = hard_cases.matched_row([q for q in truth["points"] if q.get("fault")] + truth.get("deleted", []), t0, t1)
    return ("none", q) if q is not None else (None, None)


def from_candidate(video, cand, cid, kind, found, data_root=None, labels=None, truth=None):
    """A case of a rare candidate (cases.py candidates) when the user's labels cover it, else None. A lab match: the
    marked point that the row matches (row and winner end, gt.json and ends.json), or no row when the marks have no
    point within 10 s (from_gt). The iPhone video: the clip of the review (iphone_truth.json), or no row for a row
    that the user deleted. The kind comes from the sign of the chain; the expected values come from the labels."""
    a, b = cand["start"], cand["end"]
    if video in ("iphone0317",):
        how, p = truth_point(a, b, truth)
        if how is None:
            return None
        src = [{"source": "iphone_truth.json (the user's review, 2026-12-08: all 133 points)", "labeler": "user"}]
        if how == "point" and p.get("winnerNear") is not None:
            chk = {"type": "row", "start": p["start"], "end": p["end"], "nearWins": p["winnerNear"]}
            judge = {"text": f"point {p['n']}: a row, the {'near' if p['winnerNear'] else 'far'} player wins"}
        elif how == "none":
            chk = {"type": "no_row", "from": round(a - 2, 2), "to": round(a + 2, 2)}
            judge = {"text": "no point (the user deleted the row, or it is a fault clip)"}
        else:
            return None
        ev = eval_range(chk, a)
        seen, ids = [], []
    else:
        d = os.path.join(data_root or os.path.join(LAB, "data"), video)
        pts = json.load(open(os.path.join(d, "gt.json"), encoding="utf-8"))["points"]
        m = hard_cases.matched_row([{"start": p["startMs"] / 1000, "end": p["endMs"] / 1000, "p": p} for p in pts], a, b)
        try:
            c = from_gt(video, (m["start"] + m["end"]) / 2 if m else a, cid, kind, found, m is None, "unit", data_root)
        except ValueError:
            return None
        chk, judge, src, ev = c["checks"][0], c["expect"]["judge"], c["labels"], c["range"]["eval"]
        seen, ids = seen_labels(video, ev[0], ev[1], labels)
    checks = [chk] + ([{"type": "event"}] if seen else [])
    tags = ["candidate: " + "; ".join(cand["signs"])]
    if kind == "net-touch-play-after":
        if seen and video != "iphone0317" and label_cover(video, ev[0], ev[1], labels):
            if not net_play_after(seen):
                kind = "false-net-touch"                 # the user's events have no play after a net touch
                tags.append("the event labels have no net touch with play after it (the chain sign is false)")
        else:
            tags.append("kind not confirmed: no event labels over all of the point")
    return {"format": FORMAT, "id": cid, "level": "unit", "kind": kind, "tags": tags,
            "video": video, "range": {"eval": ev, "run": run_range(ev)}, "fragment": ids[0] if len(ids) == 1 else None,
            "labels": src + _labels_src(ids), "expect": {"seen": seen, "judge": judge}, "checks": checks,
            "baseline": [None] * len(checks), "status": "open", "found": found}


RARE_KIND = (("net touch", "net-touch-play-after"), ("short point", "short-point"), ("double contact", "double-contact"))


def rare_kind(signs):
    return next((k for s in signs for key, k in RARE_KIND if key in s), "rare")


# ---- the rows and the stale rule

def judge_files(folder=HERE):
    import code_closure
    return sorted(f for f in code_closure.files(*JUDGE_ENTRIES, folder=folder)
                  if os.path.splitext(os.path.basename(f))[0] not in NOT_JUDGE)


def judge_hash(folder=HERE):
    """A hash of the judge code as it is in the folder now."""
    h = hashlib.sha256()
    for f in judge_files(folder):
        h.update(os.path.basename(f).encode() + b"\0" + open(f, "rb").read().replace(b"\r\n", b"\n"))
    return h.hexdigest()[:16]


def changed_since(commit, folder=HERE):
    """The judge files that differ between the commit and the folder now; None when the commit is not known."""
    if not commit:
        return None
    files = [os.path.relpath(f, folder) for f in judge_files(folder)]
    r = subprocess.run(["git", "-C", folder, "diff", "--name-only", commit, "--", *files], capture_output=True, text=True)
    if r.returncode != 0:
        return None
    return [os.path.basename(x) for x in r.stdout.split()]


_HASH = []


def judge_hash_now():
    if not _HASH:
        _HASH.append(judge_hash())
    return _HASH[0]


def videos(hc=None):
    """The videos of the cases: the "videos" of hard_cases.json and the lab matches of matches.json, with the fields of cases/videos.json (for an app
    video: "work", the detect.py work folder of the light refresh, and "noRerun", why no range run is allowed)."""
    hc = hc or hard_cases.load()
    out = {k: dict(v) for k, v in hc["videos"].items()}
    cfg = json.load(open(os.path.join(HERE, "matches.json"), encoding="utf-8"))
    for m in cfg["matches"]:
        if not m.get("testOnly"):
            out.setdefault(m["id"], {"kind": "lab"})
    f = os.path.join(CASE_DIR, "videos.json")
    if os.path.isfile(f):
        for k, v in json.load(open(f, encoding="utf-8")).items():
            if not k.startswith("_"):
                out.setdefault(k, {"kind": "lab"}).update(v)
    return out


def read_state(path=STATE):
    try:
        return json.load(open(path, encoding="utf-8"))
    except (OSError, ValueError):
        return {"lab": None, "app": {}}


def lab_source(mid, bench, state, hc):
    """(rows, source text, stale text or None) of a lab match."""
    run, how = (bench, "--bench") if bench else ((state.get("lab") or {}).get("run"), "refresh state") \
        if (state.get("lab") or {}).get("run") else (hc.get("labBench"), "pinned labBench")
    rows, src = hard_cases.lab_rows(mid, run, os.path.join(LAB, "bench"))
    if rows is None:
        return None, src, None
    folder = src.split(" (")[0]
    try:
        with open(os.path.join(folder, "manifest.json"), encoding="utf-8") as f:
            man = json.load(f)
        commit = None if man.get("dirty") else man.get("commit")       # a run of code that is not committed: not known
    except (OSError, ValueError):
        commit = None
    diff = changed_since(commit)
    stale = ("the code of the rows is not known" if diff is None else
             f"the judge code changed since {str(commit)[:8]}: {', '.join(diff[:6])}" if diff else None)
    return rows, f"{src}, {how}, commit {str(commit)[:8]}", stale


def app_source(video, spec, case, state):
    """(rows, range, source text, stale text or None) of an app video: the range run of the case, the light run of
    the refresh state, else the "output" folder of hard_cases.json (code not known: stale)."""
    st = state.get("app", {}).get(video, {})
    for key, entry in (("case " + case["id"], st.get("cases", {}).get(case["id"])), ("light", st.get("light"))):
        if entry and entry.get("ok"):
            rows, rng, src = hard_cases.app_rows(entry["folder"])
            stale = None
            if entry.get("judgeHash") != judge_hash_now():
                stale = "the judge code changed since the refresh"
            elif entry.get("heavyStale"):
                stale = "the stored heavy stages are not of this code: " + ", ".join(entry["heavyStale"])
            return rows, rng, f"{src} ({key} refresh {entry.get('time')})", stale
    rows, rng, src = hard_cases.app_rows(spec["output"])
    return rows, rng, src, "the code of the rows is not known (no refresh yet)"


def event_verdict(case, chk, folder, cache, stale):
    """(verdict, text) of an "event" check (A160): score_events.match_case of the seen labels in the eval range against
    the events that the chain code of now finds in the stored stage outputs of the run range. stale: the stored heavy
    stages are not of this code (an app video), as for the rows."""
    import score_events
    if not hasattr(score_events, "match_case"):
        return "skip", WAITING["event"]
    if not case["expect"]["seen"]:
        return "skip", "the case has no seen labels"
    if folder not in cache:
        lab_video = os.path.normpath(folder) == os.path.normpath(os.path.join(LAB, "data", case["video"]))
        cache[folder] = score_events.key_data(case["video"]) if lab_video else score_events.load(None, folder)   # E366 fix
    if cache[folder] is None:
        return "stale", "no flights of the code key of now in the bench cache (run cases.py refresh)"
    r = score_events.match_case(case["expect"]["seen"], folder, case["range"]["run"], case["range"]["eval"],
                                chk.get("noExtra", False), data=cache[folder])
    bad = [x for x in r["items"] if not x["ok"]]
    text = (f"{len(r['items']) - len(bad)} of {len(r['items'])} labeled events right"
            + "".join(f"; {x['label'].get('kind')} {x['label'].get('t', 0):.2f}: {x.get('why')}" for x in bad[:4])
            + (f"; {len(r['extra'])} extra" if r.get("extra") else "") + (f"; {r['why']}" if r.get("why") else ""))
    v = "pass" if r["pass"] else "fail"
    return ("stale", f"{stale} (with these inputs: {v}, {text})") if stale else (v, text)


def rough_run(video, out, work=None):
    """A164: the Rough rows of a video, as detect.py with ballPass off: rally_model.predict(rough_name()) and
    chain.segments(prob, None, cfg), then chain.rally_rows. A lab match: its fold model when it is a training match
    (LOMO), RUN_DEFAULTS. work: the detect.py work folder of an app video (its stored features and settings; nothing
    is written there). Writes out: {"rallies", "models": the model files that were read}. Call it in a new process
    (cases.py _rough): it changes module state."""
    import detect, lab, rally_model, chain
    if work:
        st = os.path.join(work, "settings.json")
        cfg = detect.run_settings(st if os.path.isfile(st) else "")
        vf = json.load(open(os.path.join(work, "video.json"), encoding="utf-8")).get("video", "")
        lab.MATCHES[detect.MID] = {"id": detect.MID, "video": vf}
        lab.mdir = lambda m, _o=lab.mdir: work if m == detect.MID else _o(m)
        mid, fold = detect.MID, None
    else:
        cfg, mid = dict(detect.RUN_DEFAULTS), video
        fold = video if video in rally_model.TRAIN else None
    chain.CHAIN, chain.END_MODEL = bool(cfg["chain"]), bool(cfg["endModel"])
    name = rally_model.rough_name()                  # A164 E380: "basedelta" with ROUGH_DELTA
    prob = rally_model.predict(mid, name, fold=fold)
    seg, _ = chain.segments(prob, None, cfg)
    rows = chain.rally_rows(seg)
    models = [rally_model.path(name, fold, k) for k in rally_model.seeds(name, fold)]
    os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
    with open(out, "w", encoding="utf-8") as f:
        json.dump({"rallies": rows, "models": models, "fold": fold}, f, default=float)
    print("rough rows", len(rows), flush=True)


def _stamp_of(paths):
    return [[p, os.path.getsize(p), os.path.getmtime(p)] if os.path.isfile(p) else [p, None, None] for p in paths]


def rough_source(video, spec, state, root=ROUGH_DIR):
    """(rows, source text, stale text or None) of the Rough rows of a video (A164). The rows of ROUGH_DIR/<video>.json
    when their judge hash, work folder and model files are those of now; else cases.py _rough makes them again."""
    work = app_work(video, spec, state) if spec.get("kind") == "app" else None
    f = os.path.join(root, video + ".json")
    key = {"judgeHash": judge_hash_now(), "work": work}
    try:
        with open(f, encoding="utf-8") as fh:
            old = json.load(fh)
    except (OSError, ValueError):
        old = {}
    if not (old.get("key") == key and old.get("modelFiles") == _stamp_of(old.get("models", [])) and "rallies" in old):
        t0 = time.time()
        r = subprocess.run([sys.executable, os.path.abspath(__file__), "_rough", video, f + ".new"]
                           + (["--work", work] if work else []), env=clean_env(), capture_output=True, text=True,
                           encoding="utf-8", errors="replace")
        if r.returncode != 0 or not os.path.isfile(f + ".new"):
            return None, f"Rough rows of {video}: _rough FAILED: {(r.stderr or r.stdout)[-300:]}", None
        with open(f + ".new", encoding="utf-8") as fh:
            old = json.load(fh)
        old.update(key=key, modelFiles=_stamp_of(old["models"]), time=stamp(), seconds=round(time.time() - t0, 1))
        with open(f, "w", encoding="utf-8") as fh:
            json.dump(old, fh, indent=1)
        os.remove(f + ".new")
    src = f"Rough rows {f} ({old.get('time')}, {len(old['rallies'])} rows)"
    stale = None
    if work:
        light = state.get("app", {}).get(video, {}).get("light") or {}
        stale = ("the stored heavy stages are not of this code: " + ", ".join(light["heavyStale"])
                 if light.get("heavyStale") else None if light else "the stored heavy stages are not checked (no refresh)")
    return old["rallies"], src, stale


def judge_verdict(case, chk):
    """(verdict, text) of a "truth_judge" check (A161): truth_judge.match_case; "hold" gives "skip"."""
    if chk.get("hold"):
        return "skip", "hold: " + chk["hold"]
    import truth_judge
    r = truth_judge.match_case(case)
    return ("skip" if r["pass"] is None else "pass" if r["pass"] else "fail"), r["why"]


NAMES = ("server", "winner")       # the fields with player names: P1 of the marks can be P2 of the rows (identity.py)
OTHER = {"P1": "P2", "P2": "P1"}


def name_swap(case, rows):
    """True when the names of the rows are swapped against the labels of the case: P1 of the marks is the player that
    the rows call P2 (as the lab measure of identity.py: one swap for the whole case). The choice with the most
    agreement of the name fields over the row checks that are not held (a tie: no swap)."""
    same = swapped = 0
    for chk in case["checks"]:
        if chk["type"] != "row" or chk.get("hold") or not set(NAMES) & set(chk) or rows is None:
            continue
        row = hard_cases.matched_row(rows, chk["start"], chk["end"])
        if row is None:
            continue
        for k in NAMES:
            if k in chk and row.get(k) in OTHER:
                same += row[k] == chk[k]
                swapped += row[k] == OTHER[chk[k]]
    return swapped > same


def new_baseline(old, got, fixed=False):
    """The baselines of a case: an empty one gets the verdict now (pass or fail, not stale or skip); with fixed (A177)
    also a "fail" baseline whose check passes now gets "pass". got: {check index: verdict}."""
    return [got.get(i) if b is None and got.get(i) in ("pass", "fail") else
            "pass" if fixed and b == "fail" and got.get(i) == "pass" else b for i, b in enumerate(old)]


def seq_wrong(chk, row, swap=False):
    """The texts of the sequence fields (SEQ_FIELDS) of a row check that the matched row does not have. swap: the
    names of the rows are swapped (name_swap)."""
    got = {"serverNear": row.get("serverNear"), "server": row.get("server"), "winner": row.get("winner"),
           "fault": row.get("fault") is not None}
    if swap:
        got.update({k: OTHER.get(got[k], got[k]) for k in NAMES})
    show = lambda k, v: ("yes" if v else "no") if k == "fault" else ("near" if v else "far") if k == "serverNear" else v
    return [f"{'server end' if k == 'serverNear' else k} {show(k, got[k])} (labels {show(k, chk[k])})"
            for k in SEQ_FIELDS if k in chk and got[k] != chk[k]]


def verdict(case, chk, rows, rng, stale, swap=False):
    """(verdict, text) of one check. swap: the player names of the rows are swapped (name_swap)."""
    if chk.get("hold"):
        return "skip", "hold: " + chk["hold"]
    if chk["type"] in WAITING:
        return "skip", WAITING[chk["type"]]
    if rows is None:
        return "skip", "no output"
    v, text = hard_cases.judge({"check": chk}, rows, rng)
    if chk["type"] == "row" and v != "skip" and set(SEQ_FIELDS) & set(chk):
        row = hard_cases.matched_row(rows, chk["start"], chk["end"])
        bad = seq_wrong(chk, row, swap) if row is not None else []
        if bad:
            v, text = "fail", text + "; " + ", ".join(bad)
        if swap and set(NAMES) & set(chk):
            text += " (names swapped: P1 of the labels = P2 of the rows)"
    if stale and v != "skip":
        return "stale", f"{stale} (with these rows: {v}, {text})"
    return v, text


def run(cases, bench=None, state=None, hc=None):
    """The results: one dict for each check (id, check index, verdict, baseline, flag, text, source)."""
    state = read_state() if state is None else state
    hc = hc or hard_cases.load()
    vids = videos(hc)
    out, lab_cache, ev_cache, rough_cache = [], {}, {}, {}
    for c in cases:
        v = c["video"]
        if c.get("mode", "precise") == "rough":                 # A164: the Rough rows (ballPass off)
            if v not in rough_cache:
                rough_cache[v] = rough_source(v, vids.get(v, {}), state)
            rows, src, stale = rough_cache[v]
            rng, folder, heavy = None, None, stale
        elif vids.get(v, {}).get("kind") == "app":
            rows, rng, src, stale = app_source(v, vids[v], c, state)
            folder = app_work(v, vids[v], state) if vids[v].get("work") else None
            light = state.get("app", {}).get(v, {}).get("light") or {}
            heavy = ("the stored heavy stages are not of this code: " + ", ".join(light["heavyStale"])
                     if light.get("heavyStale") else None if light else "the stored heavy stages are not checked (no refresh)")
        else:
            if v not in lab_cache:
                lab_cache[v] = lab_source(v, bench, state, hc)
            rows, src, stale = lab_cache[v]
            rng, folder, heavy = None, os.path.join(LAB, "data", v), None
        swap = name_swap(c, rows)
        for i, (chk, base) in enumerate(zip(c["checks"], c["baseline"])):
            if chk["type"] == "truth_judge":
                ver, text = judge_verdict(c, chk)
            elif chk["type"] == "event" and folder:
                ver, text = event_verdict(c, chk, folder, ev_cache, heavy)
            else:
                ver, text = verdict(c, chk, rows, rng, stale, swap)
            flag = "BROKEN" if base == "pass" and ver == "fail" else "FIXED" if base == "fail" and ver == "pass" else ""
            out.append({"id": c["id"], "check": i, "type": chk["type"], "level": c["level"], "kind": c["kind"],
                        "mode": c.get("mode", "precise"),
                        "video": v, "eval": c["range"]["eval"], "verdict": ver, "baseline": base, "flag": flag,
                        "text": text, "source": src, "hold": bool(chk.get("hold"))})
    return out


def report(res):
    lines = ["Labeled test library (A162)", ""]
    for src in sorted({r["source"] for r in res}):
        lines.append(f"  rows: {src}")
    lines.append("")
    for r in res:
        ev = f"{r['eval'][0]:.1f}-{r['eval'][1]:.1f}"
        lines.append(f"{r['id']:<6} {r['verdict'].upper():<6} {r['flag']:<7} {r['level']:<5} {r['video']:<11} {ev:<14} "
                     f"{r['kind'][:26]:<26} {r['text'][:160]}")
    n = {k: sum(r["verdict"] == k for r in res) for k in VERDICTS}
    lines += ["", f"Total: {n['pass']} pass, {n['fail']} fail, {n['skip']} skip, {n['stale']} stale of {len(res)} checks",
              f"By level: " + ", ".join(f"{lv} {sum(r['level'] == lv for r in res)}" for lv in LEVELS)
              + "; by mode: " + ", ".join(f"{m} {sum(r.get('mode', 'precise') == m for r in res)}" for m in MODES),
              f"Broken (baseline pass, now fail; needs a manager decision): "
              f"{', '.join(r['id'] for r in res if r['flag'] == 'BROKEN') or 'none'}",
              f"Fixed (baseline fail, now pass; update the baseline): "
              f"{', '.join(r['id'] for r in res if r['flag'] == 'FIXED') or 'none'}",
              f"Held (a label conflict; waits for the user's decision): "
              f"{', '.join(r['id'] for r in res if r.get('hold')) or 'none'}",
              f"No baseline yet: {', '.join(r['id'] for r in res if r['baseline'] is None and not r.get('hold')) or 'none'}"]
    return "\n".join(lines)


# ---- candidates (the user's rule "Library workflow" (2): each new match gives its useful cases, rare kinds first)

RARE_GAP = 0.35          # two shots of the same player closer than this (s): a possible double contact


def marks(mid, data_root=None):
    """The user's point marks of a lab match: [(start, end, winnerNear or None)], or None when there are none."""
    d = os.path.join(data_root or os.path.join(LAB, "data"), mid)
    try:
        pts = json.load(open(os.path.join(d, "gt.json"), encoding="utf-8"))["points"]
    except OSError:
        return None
    try:
        ends = {e["id"]: e.get("winnerNear") for e in json.load(open(os.path.join(d, "ends.json"), encoding="utf-8"))}
    except OSError:
        ends = {}
    return [(p["startMs"] / 1000, p["endMs"] / 1000, ends.get(p["id"])) for p in pts]


def row_signs(r):
    """The rare-event signs and the doubt signs of a chain row."""
    rare, doubt = [], []
    shots = (r.get("chain") or {}).get("shots") or []
    if any(x.get("end") == "net" for x in shots[:-1]):
        rare.append("a net touch and play after it (net cord?)")
    if r.get("kind") == "short":
        rare.append("short point")
    for a, b in zip(shots, shots[1:]):
        if a.get("near") == b.get("near") and abs(b.get("t", 0) - a.get("t", 0)) < RARE_GAP:
            rare.append(f"two shots of one player in {abs(b['t'] - a['t']):.2f} s (double contact?)")
            break
    if r.get("confidentLevel") == 0:
        doubt.append("confidence level 0")
    if r.get("look"):
        doubt.append("look")
    return rare, doubt


def candidates(rows, mid=None, library=(), data_root=None):
    """Case candidates of a match run: rare kinds first, then the rows that differ from the user's marks (a known
    failure: a test-first case), then the rows where the chain doubts. In a group, a candidate with more signs comes
    first. A time that a library case of the video covers is left out."""
    have = [c["range"]["eval"] for c in library if c["video"] == mid]
    known = lambda a, b: any(min(b, y) - max(a, x) > 0 for x, y in have)
    pts = marks(mid, data_root) if mid else None
    out = []
    for r in rows:
        if known(r["start"], r["end"]):
            continue
        rare, doubt = row_signs(r)
        diff = []
        if pts is not None:
            m = hard_cases.matched_row([{"start": a, "end": b, "w": w} for a, b, w in pts], r["start"], r["end"])
            if m is None:
                diff.append("no marked point (a false row?)")
            elif m["w"] is not None and hard_cases.near_wins(r) is not None and hard_cases.near_wins(r) != m["w"]:
                diff.append("the winner differs from the marks")
        group = 0 if rare else 1 if diff else 2 if doubt else None
        if group is not None:
            out.append({"group": group, "start": r["start"], "end": r["end"], "signs": rare + diff + doubt})
    if pts is not None:
        for a, b, w in pts:
            if not known(a, b) and hard_cases.matched_row(rows, a, b) is None:
                out.append({"group": 1, "start": a, "end": b, "signs": ["a marked point with no row (missed)"]})
    return sorted(out, key=lambda c: (c["group"], -len(c["signs"]), c["start"]))


# ---- refresh

def lab_env_names():
    """The lab switches that detect.py removes from the environment (detect.LAB_ENV), and all CHAIN_* names."""
    import detect
    return {k for k in os.environ if k.upper() in detect.LAB_ENV or k.upper().startswith("CHAIN_")}


def clean_env():
    return {k: v for k, v in os.environ.items() if k not in lab_env_names()}


def plan(video_file, work):
    """detect.py --plan of this code on the work folder (read only): {stage: state}."""
    r = subprocess.run([sys.executable, os.path.join(HERE, "detect.py"), "--plan", "--video", video_file, "--work", work,
                        "--settings", os.path.join(work, "settings.json")], capture_output=True, text=True,
                       encoding="utf-8", errors="replace", env=clean_env())
    rows = [json.loads(l.split(" ", 1)[1]) for l in r.stdout.splitlines() if l.startswith("@plan ")]
    if r.returncode != 0 or not rows:
        raise RuntimeError(f"detect.py --plan failed (rc {r.returncode}): {(r.stderr or r.stdout)[-400:]}")
    return {x["stage"]: x["state"] for x in rows}


def heavy_stale(states):
    """The stages that must run again (rerun or missing), other than the light stages and media."""
    return sorted(k for k, v in states.items() if v in ("rerun", "missing") and k not in LIGHT | {"media"})


def chain_run(work, out):
    """The rallies and winners stages of detect.py (rally_model.predict, chain.segments, chain.winners) on the stored
    files of work, in this process. Nothing is written into work: a write there goes to out/redir, and np.save there
    stops the run. Writes out/result.json. Call it in a new process (cases.py _chain): it changes module state."""
    import builtins
    import numpy as np
    os.makedirs(os.path.join(out, "redir"), exist_ok=True)
    root, _open, _save = os.path.normcase(os.path.abspath(work)), builtins.open, np.save

    def guard(f, mode="r", *x, **k):
        q = os.path.normcase(os.path.abspath(str(f)))
        if q.startswith(root) and any(c in mode for c in "wax+"):
            f = os.path.join(out, "redir", os.path.basename(q))
        return _open(f, mode, *x, **k)

    def np_guard(f, *x, **k):
        if os.path.normcase(os.path.abspath(str(f))).startswith(root):
            f = os.path.join(out, "redir", os.path.basename(str(f)))
        return _save(f, *x, **k)

    builtins.open, np.save = guard, np_guard
    import detect, lab, ball_events, rally_model, chain
    chain.open = guard
    cfg = detect.run_settings(os.path.join(work, "settings.json") if os.path.isfile(os.path.join(work, "settings.json")) else "")
    video = json.load(_open(os.path.join(work, "video.json"), encoding="utf-8")).get("video", "")
    lab.MATCHES[detect.MID] = {"id": detect.MID, "video": video}
    lab.mdir = lambda m, _o=lab.mdir: work if m == detect.MID else _o(m)
    ball_events.COURT_TRACK = cfg["courtTrack"] or None
    chain.CHAIN, chain.END_MODEL = bool(cfg["chain"]), bool(cfg["endModel"])
    full = json.load(_open(os.path.join(work, "fullflights_s0.35.json")))
    prob = rally_model.predict(detect.MID, rally_model.ball_name(), flights=full["flights"])
    seg, serves = chain.segments(prob, full, cfg)
    chain.FAULTS.clear()
    rows = chain.winners(detect.MID, seg, full, serves, prob=prob) if seg else chain.rally_rows(seg)
    with _open(os.path.join(out, "result.json"), "w", encoding="utf-8") as f:
        json.dump({"rallies": rows, "range": None, "source": work}, f, default=float)
    print("rows", len(rows), flush=True)


def work_copy(src, dst):
    """A work copy of a detect.py work folder for a range run: copies of the files, hard links for LINKED (the media
    outputs; the media stage is refused, so nothing writes them)."""
    if os.path.exists(dst):
        shutil.rmtree(dst)
    os.makedirs(dst)
    for name in os.listdir(src):
        s, d = os.path.join(src, name), os.path.join(dst, name)
        if name in LINKED and os.path.isdir(s):
            os.makedirs(d)
            for f in os.listdir(s):
                os.link(os.path.join(s, f), os.path.join(d, f))
        elif name in LINKED:
            os.link(s, d)
        elif os.path.isdir(s):
            shutil.copytree(s, d)
        elif name not in ("result.json", "overlay.json", "run.log", "recover.json"):
            shutil.copy2(s, d)


def range_run(video_file, folder, rng, who="s5", what="cases.py refresh: range run"):
    """detect.py of this code (bench.detect_cmd: the guard at level 0) on the range in folder, under heavy_lock. The
    media stage is refused (a stop). Gives (ok, text)."""
    import bench, heavy_lock
    settings = os.path.join(folder, "settings.json")
    cfg = json.load(open(settings, encoding="utf-8")) if os.path.isfile(settings) else {}
    json.dump(dict(cfg, range=rng), open(settings, "w", encoding="utf-8"))
    cmd = bench.detect_cmd(HERE, video_file, folder) + ["--settings", settings]
    rc, t0, refused = -1, time.time(), False
    if rng is None:
        cfg.pop("range", None)
        json.dump(cfg, open(settings, "w", encoding="utf-8"))
    heavy_lock.acquire(who, what)
    try:
        with open(os.path.join(folder, "run.log"), "w", encoding="utf-8") as log:
            p = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8",
                                 errors="replace", env=clean_env())
            for line in p.stdout:
                log.write(line)
                if line.startswith("@stage media start"):
                    refused = True
                    import detect_guard
                    detect_guard.kill_tree(p.pid)
                    break
            rc = p.wait()
    finally:
        heavy_lock.release(who, what, rc, t0)
    if refused:
        return False, "the media stage is stale: refused"
    ok = rc == 0 and os.path.isfile(os.path.join(folder, "result.json"))
    return ok, f"rc {rc}, {round(time.time() - t0)} s"


def stamp():
    return time.strftime("%Y-%m-%d %H:%M")


def app_work(video, spec, state):
    """The work folder of an app video: the lab copy of a full refresh (state, else its record file full.json), else
    "work" of cases/videos.json."""
    full = state.get("app", {}).get(video, {}).get("full")
    if full is None:
        try:
            full = json.load(open(os.path.join(WORK_ROOT, video, "full.json"), encoding="utf-8"))
        except (OSError, ValueError):
            full = {}
    return full.get("folder") or spec["work"]


def refresh_full(video, spec, state):
    """A full refresh (manager decision, one run): a lab copy of the work folder (WORK_ROOT/<video>/full) and a run
    of detect.py of this code in it, through heavy_lock: only the stale stages run; the media stage is refused. The copy
    is then the work folder of the video. Gives True when the run is ok."""
    src = app_work(video, spec, state)
    video_file = json.load(open(os.path.join(src, "video.json"), encoding="utf-8"))["video"]
    dst = os.path.join(WORK_ROOT, video, "full")
    if os.path.normcase(os.path.abspath(src)) != os.path.normcase(os.path.abspath(dst)):
        print(f"{video}: lab copy {src} -> {dst}", flush=True)
        work_copy(src, dst)
    ok, text = range_run(video_file, dst, None, what=f"cases.py refresh --full {video}: the stale heavy stages in a lab copy")
    state.setdefault("app", {}).setdefault(video, {})["full"] = {"folder": dst, "ok": ok, "text": text, "from": src,
                                                                  "time": stamp()}
    print(f"{video}: full run in the lab copy {'ok' if ok else 'FAILED'} ({text})", flush=True)
    if not ok:
        state["app"][video]["full"]["folder"] = None
    json.dump(state["app"][video]["full"], open(os.path.join(WORK_ROOT, video, "full.json"), "w", encoding="utf-8"), indent=1)
    return ok


def refresh_app(video, spec, cases, state, yes=False):
    """The light refresh of an app video (the chain on the stored files), the stale check of its heavy stages, and with
    yes a range run for each case when a heavy stage is stale (not for a video with "noRerun")."""
    work = app_work(video, spec, state)
    video_file = json.load(open(os.path.join(work, "video.json"), encoding="utf-8"))["video"]
    st = state.setdefault("app", {}).setdefault(video, {})
    stale = heavy_stale(plan(video_file, work))
    out = os.path.join(WORK_ROOT, video, "light")
    t0 = time.time()
    r = subprocess.run([sys.executable, os.path.abspath(__file__), "_chain", work, out], env=clean_env(),
                       capture_output=True, text=True, encoding="utf-8", errors="replace")
    ok = r.returncode == 0 and os.path.isfile(os.path.join(out, "result.json"))
    st["light"] = {"folder": out, "ok": ok, "heavyStale": stale, "judgeHash": judge_hash(), "time": stamp(),
                   "seconds": round(time.time() - t0, 1)}
    print(f"{video}: light refresh {'ok' if ok else 'FAILED'} in {st['light']['seconds']} s; stale heavy stages: "
          f"{', '.join(stale) or 'none'}", flush=True)
    if not ok:
        print((r.stderr or r.stdout)[-1500:])
    if not stale:
        return
    if spec.get("noRerun"):
        print(f"{video}: no range run: {spec['noRerun']}. The cases of the video stay stale.", flush=True)
        return
    if not yes:
        print(f"{video}: {len(cases)} range runs are needed (GPU, through heavy_lock): give --yes", flush=True)
        return
    for c in cases:
        d = os.path.join(WORK_ROOT, video, c["id"])
        work_copy(work, d)
        ok, text = range_run(video_file, d, c["range"]["run"], what=f"cases.py refresh {video} {c['id']}")
        st.setdefault("cases", {})[c["id"]] = {"folder": d, "ok": ok, "text": text, "judgeHash": judge_hash(),
                                               "time": stamp()}
        print(f"{video} {c['id']}: range run {'ok' if ok else 'stopped'} ({text})", flush=True)


def snapshot(repo, commit, root=os.path.join(LAB, "ws", "s5", "cases", "code")):
    """The folder of a snapshot of tools/auto-analysis for the bench: the files that git tracks, copied with the bytes
    of this checkout (E371). Not git archive: a stage key hashes the bytes of a file, and the line endings of a
    checkout are those of its last checkout of each file (the main checkout has LF files where a new checkout has
    CRLF). With the bytes of this checkout, the bench makes the flights under the key that the event check of this
    checkout reads (score_events.key_data). The caller makes sure that the files are committed. The folder name has
    the commit and a hash of the bytes, so two checkouts with other line endings do not share a snapshot."""
    out = subprocess.run(["git", "-C", repo, "ls-files", "-z", "--", "tools/auto-analysis"], capture_output=True, check=True).stdout
    names = sorted(n for n in out.decode("utf-8").split(chr(0)) if n and os.path.isfile(os.path.join(repo, n)))
    h = hashlib.sha256()
    for n in names:
        with open(os.path.join(repo, n), "rb") as f:
            h.update(n.encode() + bytes(1) + hashlib.sha256(f.read()).digest())
    code = os.path.join(root, f"{commit[:8]}-{h.hexdigest()[:8]}")
    if not os.path.isfile(os.path.join(code, "COMMIT")):
        for n in names:
            dst = os.path.join(code, n)
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            shutil.copyfile(os.path.join(repo, n), dst)
        with open(os.path.join(code, "COMMIT"), "w") as f:
            f.write(commit + "\n")
    return code


def refresh_lab(state, who="s5"):
    """The lab rows of the code under test: bench.py run --no-heldout (the lab LOMO set; bench.py takes heavy_lock for
    its heavy parts) from a snapshot of HEAD (snapshot: the bytes of this checkout)."""
    repo = os.path.dirname(os.path.dirname(HERE))
    if subprocess.run(["git", "-C", repo, "status", "--porcelain", "--", "tools/auto-analysis"], capture_output=True,
                      text=True).stdout.strip():
        print("lab: tools/auto-analysis has changes that are not committed: commit them first (the bench runs a snapshot)")
        return
    commit = subprocess.run(["git", "-C", repo, "rev-parse", "HEAD"], capture_output=True, text=True, check=True).stdout.strip()
    code = snapshot(repo, commit)
    before = set(glob.glob(os.path.join(LAB, "bench", "*")))
    r = subprocess.run([sys.executable, os.path.join(code, "tools", "auto-analysis", "bench.py"), "--who", who, "run",
                        "--no-heldout", "--tag", "cases"], env=clean_env())
    new = sorted(d for d in set(glob.glob(os.path.join(LAB, "bench", "*"))) - before
                 if os.path.isfile(os.path.join(d, "rows.json")))
    if r.returncode == 0 and new:
        state["lab"] = {"run": new[-1], "commit": commit, "time": stamp()}
        print(f"lab: rows of {new[-1]}")
    else:
        print(f"lab: the bench run failed (rc {r.returncode})")


# ---- the command

def main(argv=None):
    ap = argparse.ArgumentParser(description="The labeled test library (A162).")
    sub = ap.add_subparsers(dest="cmd", required=True)
    r = sub.add_parser("run")
    r.add_argument("--level", choices=LEVELS)
    r.add_argument("--kind")
    r.add_argument("--case", action="append")
    r.add_argument("--bench", help="a bench run folder for the lab videos")
    r.add_argument("--json")
    f = sub.add_parser("refresh")
    f.add_argument("--video", action="append")
    f.add_argument("--case", action="append")
    f.add_argument("--yes", action="store_true", help="also the range runs of the cases (GPU)")
    f.add_argument("--full", action="store_true", help="an app video: first a run of the stale heavy stages in a lab "
                   "copy of its work folder (GPU; also for a noRerun video: only with a decision of the manager)")
    cd = sub.add_parser("candidates", help="case candidates of a match run (the user's rule: each new match)")
    cd.add_argument("video")
    cd.add_argument("--bench", help="a bench run folder (lab rows); default: as run")
    cd.add_argument("--work", help="a detect.py work folder (result.json)")
    cd.add_argument("--top", type=int, default=30, help="the number of candidates to show (0 = all)")
    sub.add_parser("convert-hard")
    bl = sub.add_parser("baseline", help="fill each empty baseline with the verdict now (pass or fail, not stale)")
    bl.add_argument("--case", action="append")
    bl.add_argument("--fixed", action="store_true", help="also set pass for a check that passes again (FIXED; A177)")
    bl.add_argument("--bench")
    ch = sub.add_parser("_chain")                  # internal: the light refresh in a new process
    ch.add_argument("work")
    ch.add_argument("out")
    ro = sub.add_parser("_rough")                  # internal: the Rough rows of a video in a new process (A164)
    ro.add_argument("video")
    ro.add_argument("out")
    ro.add_argument("--work")
    g = sub.add_parser("add-gt")
    for k in ("mid", "t", "id", "kind", "found"):
        g.add_argument(k)
    g.add_argument("--no-row", action="store_true")
    g.add_argument("--level", choices=LEVELS, default="unit")
    rg = sub.add_parser("add-range")
    for k in ("mid", "t0", "t1", "id", "kind", "found"):
        rg.add_argument(k)
    rg.add_argument("--level", choices=LEVELS, default="e2e")
    fr = sub.add_parser("add-fragment")
    for k in ("fragment", "id", "kind", "found"):
        fr.add_argument(k)
    aj = sub.add_parser("add-judge", help="a truth_judge case for each marked point fully in a label window (A161)")
    for k in ("prefix", "found"):
        aj.add_argument(k)
    aj.add_argument("--hold", nargs=2, action="append", default=[], metavar=("MATCH:T", "TEXT"),
                    help="the point that starts at T s (0.5 s) of MATCH gets a hold (a label conflict)")
    ai = sub.add_parser("add-integration", help="an L2 case of a labeled medium fragment (A162)")
    for k in ("fragment", "id", "found"):
        ai.add_argument(k)
    ai.add_argument("--hold", nargs=2, action="append", default=[], metavar=("T", "TEXT"),
                    help="the row check of the point with the time T s gets a hold (a doubtful label)")
    af = sub.add_parser("add-faults", help="a unit case for each labeled first-serve fault of a fragment (A162 L1)")
    for k in ("fragment", "prefix", "found"):
        af.add_argument(k)
    af.add_argument("--hold", nargs=2, action="append", default=[], metavar=("T", "TEXT"),
                    help="the case with the time T s in its range gets a hold (a doubtful label)")
    ar = sub.add_parser("add-rare")
    for k in ("video", "prefix", "found"):
        ar.add_argument(k)
    ar.add_argument("--bench")
    ar.add_argument("--work")
    ar.add_argument("--dry", action="store_true")
    a = ap.parse_args(argv)
    if a.cmd == "_chain":
        chain_run(a.work, a.out)
        return 0
    if a.cmd == "_rough":
        rough_run(a.video, a.out, a.work)
        return 0
    if a.cmd == "candidates":
        if a.work:
            rows = hard_cases.app_rows(a.work)[0]
        else:
            rows = lab_source(a.video, a.bench, read_state(), hard_cases.load())[0]
        if rows is None:
            print("no rows")
            return 1
        names = ("rare", "differs from the marks", "doubt")
        lib = load_all()
        found = candidates(rows, a.video, lib)
        print(f"{len(found)} candidates: " + ", ".join(f"{sum(c['group'] == g for c in found)} {n}" for g, n in enumerate(names)))
        for c in found[:a.top or None]:
            print(f"{names[c['group']]:<23} {c['start']:8.1f}-{c['end']:8.1f}  {'; '.join(c['signs'])}")
        print("A candidate needs the user's labels (cases.py add-gt for a marked point, else the label page), then a case "
              "file with status open (test first).")
        return 0
    if a.cmd == "convert-hard":
        for h in hard_cases.load()["cases"]:
            print(write_case(from_hard(h)))
        return 0
    if a.cmd == "add-gt":
        print(write_case(from_gt(a.mid, float(a.t), a.id, a.kind, a.found, a.no_row, a.level)))
        return 0
    if a.cmd == "add-range":
        print(write_case(from_range(a.mid, float(a.t0), float(a.t1), a.id, a.kind, a.found, a.level)))
        return 0
    if a.cmd == "add-fragment":
        lib = load_all()
        c = from_fragment(a.fragment, a.id, a.kind, a.found)
        if any(x["video"] == c["video"] and min(x["range"]["eval"][1], c["range"]["eval"][1])
               - max(x["range"]["eval"][0], c["range"]["eval"][0]) > 0 for x in lib):
            print(f"note: a library case of {c['video']} overlaps {c['range']['eval']}")
        print(write_case(c))
        return 0
    if a.cmd == "add-integration":
        print(write_case(from_integration(a.fragment, a.id, a.found, holds=[(float(t), text) for t, text in a.hold])))
        return 0
    if a.cmd == "add-faults":
        for c in from_fault_serves(a.fragment, a.prefix, a.found, holds=[(float(t), text) for t, text in a.hold]):
            print(write_case(c))
        return 0
    if a.cmd == "add-judge":
        import truth_judge
        rows = sorted((r for r in truth_judge.measure() if r["labeled"]), key=lambda r: (r["match"], r["start"]))
        holds = [(k.split(":")[0], float(k.split(":")[1]), text) for k, text in a.hold]
        used = set()
        for i, r in enumerate(rows):
            h = [x for x in holds if x[0] == r["match"] and abs(x[1] - r["start"]) <= 0.5]
            used.update(x[:2] for x in h)
            print(write_case(from_judge(r, f"{a.prefix}{i + 1:02d}", a.found, h[0][2] if h else None)))
        for x in holds:
            if x[:2] not in used:
                print(f"no labeled point at {x[0]} {x[1]}")
        return 0
    if a.cmd == "add-rare":
        rows = hard_cases.app_rows(a.work)[0] if a.work else lab_source(a.video, a.bench, read_state(), hard_cases.load())[0]
        lib = load_all()
        n = 0
        for cand in [c for c in candidates(rows, a.video, lib) if c["group"] == 0]:
            kind = rare_kind(cand["signs"])
            cid = f"{a.prefix}{n + 1:02d}"
            c = from_candidate(a.video, cand, cid, kind, a.found)
            if c is None:
                print(f"{cand['start']:8.1f}-{cand['end']:8.1f} not covered by labels: {'; '.join(cand['signs'])}")
                continue
            if any(x["video"] == a.video and x["checks"] == c["checks"] for x in lib):
                print(f"{cand['start']:8.1f}-{cand['end']:8.1f} the same check is in the library")
                continue
            n += 1
            lib.append(c)
            print(f"{cid} {c['kind']:<22} {c['range']['eval']} {[k['type'] for k in c['checks']]} {c['expect']['judge']['text']}"
                  + ("" if a.dry else "  -> " + write_case(c)))
        return 0
    cases = load_all(ids=a.case, level=getattr(a, "level", None), kind=getattr(a, "kind", None))
    if not cases:
        print("no case")
        return 0
    if a.cmd == "refresh":
        state, vids = read_state(), videos()
        todo = sorted({c["video"] for c in cases if not a.video or c["video"] in a.video})
        for v in todo:
            if vids.get(v, {}).get("kind") == "app":
                if a.full and not refresh_full(v, vids[v], state):
                    continue
                refresh_app(v, vids[v], [c for c in cases if c["video"] == v], state, a.yes)
        if any(vids.get(v, {}).get("kind") != "app" for v in todo):
            refresh_lab(state)
        fresh = read_state()               # another refresh may have written the file meanwhile: keep its entries
        if any(vids.get(v, {}).get("kind") != "app" for v in todo):
            fresh["lab"] = state.get("lab")
        for v in todo:
            if v in state.get("app", {}):
                fresh.setdefault("app", {})[v] = state["app"][v]
        os.makedirs(os.path.dirname(STATE), exist_ok=True)
        json.dump(fresh, open(STATE, "w", encoding="utf-8"), indent=1)
        return 0
    res = run(cases, a.bench)
    if a.cmd == "baseline":
        for c in cases:
            got = {r["check"]: r["verdict"] for r in res if r["id"] == c["id"]}
            new = new_baseline(c["baseline"], got, a.fixed)
            if new != c["baseline"]:
                c["baseline"] = new
                c["status"] = "regression" if all(b == "pass" for b in new) else "open"
                print(f"{c['id']}: baseline {new}")
                write_case(c)
        return 0
    print(report(res))
    if a.json:
        json.dump(res, open(a.json, "w", encoding="utf-8"), indent=1)
    return 1 if any(r["flag"] == "BROKEN" for r in res) else 0


if __name__ == "__main__":
    sys.exit(main())
