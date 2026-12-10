"""A161: the judgement layer on the true events (gap program, the user principle: events true to the court plus a correct
judgement). The chain rules that give the winner of a point are applied to the user's event labels (case_lib
labels/<id>.events.json, the A160 format of score_events.py) in place of the detected events. A wrong winner here is
an error of a judgement rule, not of the detection.

The rules (the same order of facts as shot_chain._evidence; the true events replace the flights and the events):
  1. Serves. A serve is a fault when the marks after it say so (score_events.serve_faults: a net stop or an out
     bounce next within FAULT_NEXT s, after a net cord too; no fault flag). The lab marks start at the second serve after a first-serve fault, so a fault
     serve that is the last serve of the point is a double fault: the server loses (case "double").
  2. The deciding shot. The contacts (serve, shot) from the last serve on. The last contact that starts before the
     marked end + T_CUT (shot_chain.last_shot; later contacts are ball handling). No contact before the cut: the last
     contact before the marked end ("late_", as the chain).
  3. Its end. The events after it, up to the next contact: a net stop: the hitter loses ("net"); a net cord: the ball
     goes on, the bounce decides; the first bounce out: the hitter loses ("out"); the first bounce in: the hitter wins
     ("in"). No net stop and no bounce: no winner ("none").

Truth: the winner of each marked point (ends.json "winnerNear", a lab file of the marks; manifest point ids).
Held-out matches have no event labels (A160): no measure there.

Use: python truth_judge.py [match ...]        the measure and the list of the errors (lab fragments)
     judge(events, t_end) -> {"nearWins", "case", "last", "shots"}; point_judge(lb, point) -> the same with "truth";
     match_case(...) -> the "truth_judge" check of the case library."""
import json, os, sys
import case_lib
import lab
import score_events as se
import shot_chain as sc
import winner_ball as wb

T_CUT = wb.T_CUT          # s: the cut of the chain (later contacts are ball handling)
PRE, POST = 2.0, 1.0      # s: the label events of a marked point: from its start - PRE to its end + POST
EDGE = 0.5                # s: a point inside the label window of its fragment with this margin is labeled
CONTACT = ("serve", "shot")


def contacts(events):
    """The shots of the true events: [{"t", "near", "serve", "fault", "net", "bounces"}], in time order. The events
    after a contact up to the next contact belong to it (net: the first net event; bounces: all)."""
    out = []
    for e in sorted(events, key=lambda e: e["t"]):
        if e["kind"] in CONTACT:
            out.append({"t": float(e["t"]), "near": e.get("end") == "near", "serve": e["kind"] == "serve",
                        "fault": bool(e.get("fault")), "net": None, "bounces": [], "fl": []})
        elif out and e["kind"] == "net" and out[-1]["net"] is None:
            out[-1]["net"] = {"t": float(e["t"]), "kind": e.get("net")}
        elif out and e["kind"] == "bounce":
            out[-1]["bounces"].append({"t": float(e["t"]), "out": e.get("out"), "court": e.get("court")})
    return out


def shot_end(sh):
    """The end of a true shot: "net" (a net stop), "out", "in" or "none". A net cord does not end the shot: the bounce
    after it decides (a net cord that goes over is in play)."""
    if sh["net"] is not None and sh["net"]["kind"] == "stop":
        return "net"
    b = sh["bounces"][0] if sh["bounces"] else None
    if b is None or b["out"] is None:
        return "none"
    return "out" if b["out"] else "in"


def judge(events, t_end, t_cut=T_CUT):
    """The winner of a point from its true events (module rules). events: the label events of the point (with the
    serve faults of score_events.serve_faults); t_end: the marked end (s). Returns {"nearWins": bool or None, "case",
    "last": index or None, "shots"}."""
    shots = contacts(events)
    srv = [i for i, s in enumerate(shots) if s["serve"]]
    if srv:
        k = srv[-1]
        if shots[k]["fault"]:
            return {"nearWins": not shots[k]["near"], "case": "double", "last": k, "shots": shots}
        play = shots[k:]
    else:
        k, play = 0, shots
    li = sc.last_shot(play, t_end, t_cut)
    late = ""
    if li is None:
        li, late = sc.last_shot(play, t_end, 0.0), "late_"
    if li is None:
        return {"nearWins": None, "case": "none", "last": None, "shots": shots}
    sh = play[li]
    kind = shot_end(sh)
    w = None if kind == "none" else (sh["near"] if kind == "in" else not sh["near"])
    return {"nearWins": w, "case": late + kind, "last": k + li, "shots": shots}


def fragments():
    """(labels, manifest rows) of the case_lib fragments with user labels."""
    L = case_lib.labels(warn=lambda *a: None)
    man = {r["id"]: r for r in json.load(open(os.path.join(case_lib.ROOT, "manifest.json")))["fragments"]}
    return L, man


def ends_of(mid):
    return {e["id"]: e for e in json.load(open(os.path.join(lab.mdir(mid), "ends.json")))}


def point_judge(lb, point, ends):
    """The judge of one marked point of a fragment. point: a manifest point; ends: ends_of(match)."""
    s, e = point["startMs"] / 1000.0, point["endMs"] / 1000.0
    ev = [x for x in se.serve_faults(lb["events"]) if s - PRE <= x["t"] <= e + POST]
    r = judge(ev, e)
    t = ends.get(point["id"], {}).get("winnerNear")
    r.update(match=lb["match"], fragment=lb["fragment"], start=s, end=e, truth=t,
             ok=None if t is None or r["nearWins"] is None else r["nearWins"] == t)
    return r


def measure(mids=None):
    """All marked points of the labeled fragments: [point_judge results]."""
    L, man = fragments()
    out, ends = [], {}
    for fid, lb in sorted(L.items()):
        m = lb["match"]
        if (mids and m not in mids) or lb.get("skip") or fid not in man:
            continue
        ends.setdefault(m, ends_of(m))
        w0, w1 = man[fid]["labelWindow"]
        for p in man[fid]["points"]:
            r = point_judge(lb, p, ends[m])
            # only a point inside the label window has all its events labeled (the window can end in a point)
            r["labeled"] = w0 - EDGE <= r["start"] and r["end"] <= w1 + EDGE and any(s["serve"] for s in r["shots"])
            out.append(r)
    return out


def describe(r):
    """One line of a judgement: the deciding contact and its end."""
    if r["last"] is None:
        return "no contact"
    sh = r["shots"][r["last"]]
    nxt = r["shots"][r["last"] + 1]["t"] if r["last"] + 1 < len(r["shots"]) else None
    return (f"{'serve' if sh['serve'] else 'shot'} {'near' if sh['near'] else 'far'} {sh['t']:.2f}"
            f" -> {r['case']}" + (f", next contact {nxt:.2f}" if nxt is not None else ", no next contact"))


def match_case(case):
    """The "truth_judge" check of a case (case/1, a lab video with a case_lib fragment): the judge of the marked point
    of the fragment that holds the eval range against expect.judge.winner ("near" or "far").
    Returns {"pass": bool or None, "why", "judge"}."""
    L, man = fragments()
    fid = case.get("fragment")
    if fid not in L or fid not in man:
        return {"pass": None, "why": f"no labels for fragment {fid}"}
    e0, e1 = case["range"]["eval"]
    pts = [p for p in man[fid]["points"] if p["startMs"] / 1000.0 < e1 and p["endMs"] / 1000.0 > e0]
    if len(pts) != 1:
        return {"pass": None, "why": f"{len(pts)} marked points in the eval range"}
    r = point_judge(L[fid], pts[0], ends_of(L[fid]["match"]))
    want = case.get("expect", {}).get("judge", {}).get("winner")
    got = None if r["nearWins"] is None else ("near" if r["nearWins"] else "far")
    return {"pass": got == want, "why": describe(r) + f"; winner {got} (expected {want})", "judge": r}


def main(mids):
    every = measure(mids or None)
    rows = [r for r in every if r["labeled"]]
    print(f"{len(every)} marked points in the labeled fragments; {len(every) - len(rows)} not (fully) in a label window")
    n = len(rows)
    ok = sum(r["ok"] is True for r in rows)
    bad = [r for r in rows if r["ok"] is False]
    none = [r for r in rows if r["nearWins"] is None]
    print(f"A161 judge on the true events: {n} marked points, right {ok}, wrong {len(bad)}, no winner {len(none)}"
          f" (winner right {100.0 * ok / max(1, n):.1f} % of all, {100.0 * ok / max(1, ok + len(bad)):.1f} % of decided)")
    for r in bad + none:
        t = None if r["truth"] is None else ("near" if r["truth"] else "far")
        print(f"  {'WRONG' if r['ok'] is False else 'NONE '} {r['match']} {r['fragment']} {r['start']:.1f}-{r['end']:.1f}"
              f" truth {t}: {describe(r)}")


if __name__ == "__main__":
    main(sys.argv[1:])
