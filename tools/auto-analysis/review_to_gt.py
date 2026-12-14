"""S3 (the Rough retrain, ws/s3/a_bias/design.md): the label file gt.json of a new match from a Rough review in
label mode. Read only on the project folder.

The project gives:
  edl.json                      the points after the review (PointV1: id, startMs, endMs, auto.checked)
  autodetect/import-*.json      the import records: the rally index of each automatic point and its result file
  autodetect/result-*.json      the run results: the rally rows (start, end in s), "model" (S5: 12 hex digits of
                                the model files hash), else "engine" and "rallyModel"
  autodetect/declined.json      the deleted automatic clips, with "reason" ("fault" or "other"; null = "other"), and the
                                records of a rule (removedBy "rule"): fault rows, gap items ("gap"), possible points ("candidate")
  autodetect/gaps.json          label mode (S2, item 31): the items (key, kind "long" | "start" | "end" | "weak",
                                startMs, endMs, state "open" | "closed" | "added", pointIds, changed), "rule",
                                "complete", "completed", "activeMs" and "firstOpened"

gt.json keeps the "points" format of prep.write_gt (id, startMs, endMs, outcome), so lab.gt_points reads it. Rough
has no winners: outcome is "UNKNOWN". New fields: "bounds" of each point ("auto": the bounds of the rally row,
"edited", or "added": a point that the user made), "negatives" (the hard negatives for training: deleted by the user, or
removed by the fault rule and confirmed by the user), "span" (the checked
part of the video, ms: the "start" item to the "end" item), "checked" (the items), "source" "review", "model"
(the "model" hash of the runs, or "<engine>:<rallyModel>" for a result with no hash), "rule" and "reviewMinutes".

Usage: python review_to_gt.py <match id> [--allow-no-model] [--dry-run]
"""
import glob, json, os, sys

BOUNDS_MS = 50          # a point whose start and end are this near to its rally row keeps the bounds of the row
CAND_MARGIN_MS = 1000  # a "candidate" negative is cut where it is within this time of a point (S3: the serve wait, an added point)


class NotReady(Exception):
    """The review is not a complete label: the text says why."""


def _read(path, default=None):
    if not os.path.exists(path):
        if default is not None:
            return default
        raise NotReady(f"no {os.path.basename(path)} in {os.path.dirname(path)}")
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def _rows(auto):
    """{point id: (start s, end s, model)} of the automatic points of all the import records of the project."""
    out = {}
    for f in sorted(glob.glob(os.path.join(auto, "import-*.json"))):
        rec = _read(f)
        res = _read(os.path.join(auto, os.path.basename(rec["resultFile"])), {})
        rallies = res.get("rallies", [])
        for row in rec.get("rows", []):
            pid, r = row.get("pointId"), row.get("rally")
            if pid and r is not None and r < len(rallies):
                model = res.get("model") or (f"{res['engine']}:{res['rallyModel']}"
                                             if res.get("engine") and res.get("rallyModel") else None)
                out[pid] = (rallies[r]["start"], rallies[r]["end"], model)
    return out


def build(project_dir, allow_no_model=False):
    """The gt.json dict of the project, or NotReady when the review is not a complete label."""
    auto = os.path.join(project_dir, "autodetect")
    gaps = _read(os.path.join(auto, "gaps.json"))
    if not gaps.get("complete"):
        raise NotReady("the review is not complete (gaps.json)")
    pts = sorted(_read(os.path.join(project_dir, "edl.json"))["points"], key=lambda p: p["startMs"])
    unchecked = [p for p in pts if p.get("auto") and not p["auto"].get("checked")]
    if unchecked:
        raise NotReady(f"{len(unchecked)} automatic point(s) not checked")
    items = gaps.get("items", [])                   # "complete" covers the current items; an old item keeps its last state
    rows = _rows(auto)
    models = {m for _, _, m in rows.values()}
    model = next(iter(models)) if len(models) == 1 else None
    if model is None and not allow_no_model:
        raise NotReady(f"the run results give no single model: {sorted(map(str, models))}")
    points = []
    for p in pts:
        if not p.get("auto"):
            bounds = "added"
        else:
            r = rows.get(p["id"])
            same = r is not None and abs(r[0] * 1000 - p["startMs"]) <= BOUNDS_MS and abs(r[1] * 1000 - p["endMs"]) <= BOUNDS_MS
            bounds = "auto" if same else "edited"
        points.append({"id": p["id"], "startMs": p["startMs"], "endMs": p["endMs"], "outcome": "UNKNOWN", "bounds": bounds})
    declined = _read(os.path.join(auto, "declined.json"), {"points": []}).get("points", [])
    # S2 item 32: "removedBy" "rule" = the same-side fault rule removed the row at import; it is a negative only when
    # the user confirmed it ("kept": true). A row that the user brought back has no record (it is a point again).
    # A gap item (removedBy "rule", reason "gap") is a long gap between the rows, not a clip: never a negative, also when
    # the user closed it ("kept": true). A possible point of a warning gap (reason "candidate", idea 6, E484): "Not a point"
    # ("kept": true) is a negative over its curve stretch; a candidate that the user made a point ("addedId") never is.
    negatives = [{"startMs": d["pointStartMs"], "endMs": d["pointEndMs"], "reason": d.get("reason") or "other",
                  "by": "rule" if d.get("removedBy") == "rule" else "user"}
                 for d in sorted(declined, key=lambda d: d["pointStartMs"])
                 if d.get("removedBy") != "rule" or (d.get("kept") and d.get("reason") != "gap" and not d.get("addedId"))]
    negatives = sorted((x for n in negatives for x in (cut(n, points) if n["reason"] == "candidate" else [n])),
                       key=lambda x: x["startMs"])
    starts = [i["startMs"] for i in items if i.get("kind") == "start"]
    ends = [i["endMs"] for i in items if i.get("kind") == "end"]
    span = [min(starts) if starts else max(0, pts[0]["startMs"] - 20000) if pts else 0,
            max(ends) if ends else pts[-1]["endMs"] + 20000 if pts else 0]
    active = gaps.get("activeMs")
    return {"points": points, "negatives": negatives, "span": span, "checked": items, "source": "review",
            "model": model, "rule": gaps.get("rule"), "reviewMinutes": None if active is None else round(active / 60000, 1)}


def cut(neg, points, margin=CAND_MARGIN_MS):
    """The parts of a negative that are more than margin ms from each point (S3: a candidate stretch often touches the
    serve wait before a point, or a point that the user added next to it)."""
    parts = [(neg["startMs"], neg["endMs"])]
    for p in points:
        a, b = p["startMs"] - margin, p["endMs"] + margin
        parts = [q for s, e in parts for q in ((s, min(e, a)), (max(s, b), e)) if q[1] > q[0]]
    return [dict(neg, startMs=s, endMs=e) for s, e in parts]


def write(out_dir, g):
    """Writes <out_dir>/gt.json. A gt.json that did not come from a review (a full manual label) is never replaced."""
    path = os.path.join(out_dir, "gt.json")
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            if json.load(f).get("source") != "review":
                raise NotReady(f"{path} is not from a review: it stays")
    os.makedirs(out_dir, exist_ok=True)
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(g, f, indent=1)
    os.replace(tmp, path)


def main(argv):
    import lab, prep
    mid = argv[0]
    m = next((x for x in lab.CFG["matches"] if x["id"] == mid), None)
    if m is None or not m.get("project"):
        raise SystemExit(f"{mid}: no match with a project in matches.json")
    g = build(os.path.join(prep.PROJECTS, m["project"]), allow_no_model="--allow-no-model" in argv)
    n = {k: sum(1 for p in g["points"] if p["bounds"] == k) for k in ("auto", "edited", "added")}
    print(f"{mid}: {len(g['points'])} points ({n}), {len(g['negatives'])} negatives "
          f"({sum(1 for x in g['negatives'] if x['reason'] == 'fault')} fault), {len(g['checked'])} gap items, "
          f"span {g['span'][0] / 1000:.0f}-{g['span'][1] / 1000:.0f} s, {g['reviewMinutes']} min, model {g['model']}")
    if "--dry-run" not in argv:
        write(lab.mdir(mid), g)


if __name__ == "__main__":
    try:
        main(sys.argv[1:])
    except NotReady as e:
        raise SystemExit(f"not written: {e}")
