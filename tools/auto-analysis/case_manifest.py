"""Input of the event label page label_events.html (gap program S4 item 10): manifest.js and the page in one folder.

A page on file:// cannot read a JSON file. Thus this script writes the fragment manifest as manifest.js
(window.CASES = ...) next to a copy of label_events.html. Each fragment row gets "rowHash" (sha256 of the row), so a
label file records the exact manifest row that it was made on.

The fragment manifest (S1 item 8, the case library) is one JSON file: {"version", "fragments": [row, ...]}. A row:
  id        unique; also the name of the label file <id>.events.json
  match     the match id; testOnly: true for a test-only video
  clip      the clip path, relative to the folder of the page
  t0        source time (s) of clip time 0: source time = t0 + clip time
  fps, size the frame rate and [width, height] of the clip
  courtH    3x3, image px of a 1920-wide frame -> court m (x across, y along, far end > 0). If it is missing and the
            row has "match", the script takes the court of the full video at the span start (ball_events.court_H).
  points    the marked points in the span: [{id, startMs, endMs, ending}], source ms
  span      [a, b] source s: the part to label
  labelWindow [a, b] source s: the part that the user labels and that the measures use (A32, case_lib.label_window);
            a row with no field: the whole clip. Not in rowHash (a measure rule, not a property of the cut).
  level, kinds, control
  clipDur   added here: the duration (s) of the clip file (ffprobe). The page compares it with the loaded clip: a
            clip that changed after the page was opened blocks the marks. Not in rowHash.
  courtTrack added here (manager, after S4 E388): the court windows of the match, [{t0, t1, H}] in source s, around
            the label window (court_track). The page takes the court of a mark at its time (the window that holds the
            time, else the nearest: ball_events.court_H), as case_lib.label_court; courtH stays for a row with no
            track. Not in rowHash: a court fix must not make the saved marks stale.

Usage:
  python case_manifest.py <manifest.json> <page folder>     the manifest of S1; the clip paths become relative to the page folder
  python case_manifest.py --test <page folder>             a test manifest: 2 rally clips of the hit label work
                                                           (one lab match, one Igor clip), for a function test
"""
import hashlib, json, os, shutil, subprocess, sys
import numpy as np

PAGE_ONLY = ("rowHash", "clipDur", "labelWindow", "courtTrack")     # row fields that are not in rowHash
TRACK_PAD = 60.0        # s: the court windows of the page row reach this far past the label window (and the span)

HERE = os.path.dirname(os.path.abspath(__file__))
HIT_LABEL_DIR = r"D:\bananashot-lab\ws\s4\label"


def court(mid, t):
    import ball_events
    return np.asarray(ball_events.court_H(mid, t), np.float64).tolist()


def court_track(mid, r):
    """The court windows of the match mid (ball_events.court_windows of its lab folder: the ok windows, with the refined
    H where it is selected) that meet the label window and the span of the row r, with TRACK_PAD s: [{t0, t1, H}],
    source s. [] when the match has no court track."""
    import ball_events, lab
    try:
        ws = ball_events.court_windows(lab.mdir(mid))
    except (OSError, ValueError, KeyError):
        return []
    parts = [x for x in (r.get("labelWindow"), r.get("span")) if x]
    a = min([p[0] for p in parts] or [r["t0"]]) - TRACK_PAD
    b = max([p[1] for p in parts] or [r["t0"]]) + TRACK_PAD
    return [{"t0": w["t0"], "t1": w["t1"], "H": np.asarray(w["H"], np.float64).tolist()} for w in ws if w["t1"] > a and w["t0"] < b]


def clip_dur(path):
    try:
        o = subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", path],
                           capture_output=True, text=True, check=True).stdout.strip()
        return round(float(o), 3)
    except Exception:
        return None


def finish(man, out):
    for r in man["fragments"]:
        if "courtH" not in r and r.get("match"):
            r["courtH"] = court(r["match"], r["span"][0] if r.get("span") else r["t0"])
        if "courtTrack" not in r and r.get("match"):
            ct = court_track(r["match"], r)
            if ct:
                r["courtTrack"] = ct
        row = {k: v for k, v in r.items() if k not in PAGE_ONLY}
        cd = clip_dur(os.path.join(out, r["clip"]))
        if cd:
            r["clipDur"] = cd
        r["rowHash"] = hashlib.sha256(json.dumps(row, sort_keys=True).encode()).hexdigest()[:16]
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, "manifest.js"), "w", encoding="utf-8") as f:
        f.write("window.CASES = " + json.dumps(man) + ";\n")
    shutil.copy2(os.path.join(HERE, "label_events.html"), os.path.join(out, "label_events.html"))
    print(f"{len(man['fragments'])} fragments -> {out}")


def test_manifest(out):
    """Two clips of the hit label work: the first lab clip and the first Igor clip that exist."""
    wl = json.loads(open(os.path.join(HIT_LABEL_DIR, "worklist.js"), encoding="utf-8").read().split("=", 1)[1].rstrip().rstrip(";"))
    rows = []
    for want in ("m1015", "m1116"):
        it = next(x for x in wl["items"] if x["match"] == want and x.get("t0") is not None
                  and os.path.exists(os.path.join(HIT_LABEL_DIR, x["clip"])))
        clip = os.path.relpath(os.path.join(HIT_LABEL_DIR, it["clip"]), out).replace("\\", "/")
        a = it["startMs"] / 1000 - (12.0 if it.get("faultCheck") else 1.5)
        rows.append({"id": f"test-{it['match']}-{it['n']:03d}", "match": it["match"], "testOnly": it["match"] == "m1116",
                     "clip": clip, "t0": it["t0"], "fps": 60, "size": [1920, 1080],
                     "points": [{"id": it["point"], "startMs": it["startMs"], "endMs": it["endMs"], "ending": it.get("ending")}],
                     "span": [max(it["t0"], a), it["endMs"] / 1000 + 0.5], "level": "small", "kinds": ["function-test"],
                     "control": False})
    return {"version": 1, "created": "test", "fragments": rows}


if __name__ == "__main__":
    a = sys.argv[1:]
    if a and a[0] == "--test":
        finish(test_manifest(os.path.abspath(a[1])), os.path.abspath(a[1]))
    elif len(a) == 2:
        man, out = json.load(open(a[0], encoding="utf-8")), os.path.abspath(a[1])
        base = os.path.dirname(os.path.abspath(a[0]))
        for r in man["fragments"]:                  # clip paths: relative to the manifest folder -> to the page folder
            if not os.path.isabs(r["clip"]):
                r["clip"] = os.path.relpath(os.path.join(base, r["clip"]), out).replace("\\", "/")
        finish(man, out)
    else:
        print(__doc__)
