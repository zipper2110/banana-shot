"""The event measure of the chain (gap program, priority 2; journal E75).

The user's rule (2026-11-26): the outcome of each rally is measured by its events, not by the winner. A right
winner from wrong events is luck. This module matches the events of the chain to the hand labels and gives, for
each match, the measures with their counts:

  hits        user labels hit_labels_<match>.json (label_hits.html, E70): recall, precision, time error; hitter
              right; shot count right. The chain is built on the window of each labeled clip with the same calls
              as chain.py (shot_chain.build on the flights with a start in the window), so the measure does not
              depend on the rally detection (priority 1 has its own measure).
  bounces     bounce_labels.json (E17d): recall, time error, place error (px and court m); false bounce events at
              the labels "hit" and "none".
  nets        net_labels.json (E16f): net touch recall (label net or cord) and false touches at the labels "no".
  lastShot    the error details of a project in the advanced scoring mode (Igor): the end of the last shot of each
              point (net, out, in) against the end of the last chain shot before the marked end + T_CUT.

Rules:
  - A chain hit is a shot of shot_chain.build with a flight; its time is the shot time (the hit event, else the
    start of its first flight). Match: one to one, the nearest pairs first, within TOL_HIT.
  - Double touch (decision 2026-11-26, hit-labels-howto.md): a run of labeled hits of the same player is one shot
    for the shot count; the hit times keep all touches. A point with only two serves (a double fault) is two shots.
  - Shot count of the chain: all its shots in the clip window (also a shot that has only a net event).
  - m1116 is test only (lab.TEST_ONLY): measure only.

Use: python score_events.py [match ...]        default: all matches with labels
     score_events.score(mid) -> dict with the sections hits, bounces, nets, lastShot; total([...]) -> dict;
     lines(d) -> list of str. measures(mid) gives the same as a flat list of rates {name, k, n} and values.
     Fixed interface (manager and S1, 2026-11-26; send a message to the manager before a change):
       bench.py calls measures(mid) and load(mid)["files"]; it pools k and n by the name, and its "optimistic" note
       finds the names that start with "Bounces found" and "Net touches found". score(mid) = detail(mid) = the
       section dict; total() and lines() take that dict (the CLI).
"""
import glob, hashlib, json, os, sys
import numpy as np
import lab
import shot_chain as sc
import winner_ball as wb

HERE = os.path.dirname(os.path.abspath(__file__))
HIT_LABELS_DIR = os.environ.get("HIT_LABELS_DIR", HERE)
TOL_HIT, TOL_BOUNCE, TOL_NET = 0.30, 0.10, 0.50       # s
NEAR_HIT = 0.05                                       # s: a bounce event this near to a labeled hit is a false bounce
CLIP_PRE, CLIP_POST = 1.5, 0.5                        # s: the window of a labeled clip (label_clips.py PRE, POST)
MIN_SPEED = 8.0                                       # km/h (chain.PARAMS)
T_CUT = wb.T_CUT                                      # s: the cut of the winner rule for a marked end (-1.5; S3 E69: not set on Igor)
END_OF = {"NET": "net", "LONG": "out", "WIDE": "out"}  # errorKind -> end of the last shot; WINNER, ACE -> in


def work_folder(mid):
    """The folder with the flights of a match: the lab folder, else the app folder (m0913)."""
    d = lab.mdir(mid)
    if glob.glob(os.path.join(d, "fullflights_s0.35*.json")):
        return d
    return os.path.join(os.path.dirname(lab.ROOT.rstrip("/\\")), "app", mid)


def _sha(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()[:16]


def load(mid, folder=None):
    """The chain inputs of a match: flights with events (the _ev file of the lab, else the file of detect.py), net events."""
    d = folder or work_folder(mid)
    fp = next((os.path.join(d, n) for n in ("fullflights_s0.35_ev.json", "fullflights_s0.35.json") if os.path.exists(os.path.join(d, n))), None)
    if fp is None:
        return None
    full = json.load(open(fp))
    np_ = os.path.join(d, "net_events.json")
    nets = json.load(open(np_))["events"] if os.path.exists(np_) else []
    files = {os.path.basename(fp): _sha(fp)}
    if os.path.exists(np_):
        files["net_events.json"] = _sha(np_)
    hp = os.path.join(d, "hits.npy")                   # audio hit candidates (shot_chain.back_time, item 7)
    audio = np.load(hp) if os.path.exists(hp) else None
    if audio is not None:
        files["hits.npy"] = _sha(hp)
    return {"folder": d, "full": full, "nets": nets, "t0": np.array([f["t0"] for f in full["flights"]]), "files": files, "audio": audio}


def chain_shots(data, a, b):
    """The shots of the chain for the window a..b (s), with the flights and net events of a - 1 s to b + 2.5 s (chain.py)."""
    sel = np.nonzero((data["t0"] >= a - 1.0) & (data["t0"] <= b + 2.5))[0]
    fls = [data["full"]["flights"][i] for i in sel]
    nets = [e for e in data["nets"] if a - 1.0 <= e["t"] <= b + 2.5]
    return sc.build(fls, data["full"].get("events"), nets, MIN_SPEED, audio=data.get("audio"))


def match(pred, true, tol):
    """One-to-one pairs (i pred, j true) with |pred - true| <= tol, the nearest pairs first."""
    c = sorted((abs(p - t), i, j) for i, p in enumerate(pred) for j, t in enumerate(true) if abs(p - t) <= tol)
    used_i, used_j, out = set(), set(), []
    for d, i, j in c:
        if i not in used_i and j not in used_j:
            used_i.add(i); used_j.add(j); out.append((i, j))
    return out


def shots_of(hits):
    """Shot count and the player of each shot of the labeled hits (double touch rule)."""
    p = [h["player"] for h in hits]
    if len(p) == 2 and p[0] == p[1]:
        return p                                      # the two serves of a double fault
    out = []
    for x in p:
        if not out or out[-1] != x:
            out.append(x)
    return out


def _pct(a, b):
    return None if not b else a / b


def _err(x):
    x = np.abs(np.asarray(x, float))
    return {"med": float(np.median(x)), "p90": float(np.percentile(x, 90)), "n": int(len(x))} if len(x) else None


# ---------------------------------------------------------------- hits, hitter, shot count

def hit_labels(mid):
    """The user's hit labels: HIT_LABELS_DIR, else this folder, else the match folder."""
    for d in (HIT_LABELS_DIR, HERE, work_folder(mid)):
        p = os.path.join(d, f"hit_labels_{mid}.json")
        if os.path.exists(p):
            return json.load(open(p, encoding="utf-8"))
    return None


def hits(mid, data, doc):
    n_lab = n_pred = n_match = hitter_ok = cnt_ok = 0
    dt, dt_paused, cnt_diff, rallies, double = [], [], [], [], []
    for r in doc["rallies"]:
        if r.get("skip"):
            continue
        a, b = r["startMs"] / 1000 - CLIP_PRE, r["endMs"] / 1000 + CLIP_POST
        shots = chain_shots(data, a, b)
        sh = [s for s in shots if a <= s["t"] <= b]
        ph = [s for s in sh if s["fl"]]
        lt = [h["t"] for h in r["hits"]]
        m = match([s["t"] for s in ph], lt, TOL_HIT)
        n_lab += len(lt); n_pred += len(ph); n_match += len(m)
        for i, j in m:
            d = ph[i]["t"] - lt[j]
            dt.append(d)
            if r["hits"][j].get("paused"):
                dt_paused.append(d)
            hitter_ok += int(("near" if ph[i]["near"] else "far") == r["hits"][j]["player"])
        lab_shots = shots_of(r["hits"])
        if len(lab_shots) < len(r["hits"]):
            double.append(r["n"])
        cnt_ok += int(len(sh) == len(lab_shots))
        cnt_diff.append(len(sh) - len(lab_shots))
        rallies.append({"n": r["n"], "point": r["point"], "label": "".join(x[0] for x in lab_shots),
                        "chain": "".join(("n" if s["near"] else "f") + ("" if s["fl"] else "*") for s in sh),
                        "matched": len(m), "labeledHits": len(lt), "chainHits": len(ph)})
    k = len(rallies)
    return {"rallies": k, "labeled": n_lab, "chain": n_pred, "matched": n_match, "recall": _pct(n_match, n_lab),
            "precision": _pct(n_match, n_pred), "timeErr": _err(dt), "timeSignedMed": float(np.median(dt)) if dt else None,
            "timeErrPaused": _err(dt_paused), "hitterRight": _pct(hitter_ok, n_match), "hitterN": n_match,
            "hitterOk": hitter_ok, "shotCountOk": cnt_ok, "shotCountRight": _pct(cnt_ok, k), "shotCountDiff": {str(x): cnt_diff.count(x) for x in sorted(set(cnt_diff))},
            "doubleTouch": double, "perRally": rallies, "raw": {"dt": dt}}


# ---------------------------------------------------------------- bounces

def court_H(folder, t):
    import ball_events
    ws = ball_events.court_windows(folder)
    return np.array(ball_events.window_at(ws, t)["H"], np.float64) if ws else None


def bounces(mid, data, labels):
    import ball_events
    ev = [e for e in (data["full"].get("events") or []) if e["kind"] == "bounce"]
    et = np.array([e["t"] for e in ev]) if ev else np.zeros(0)
    pos = [l for l in labels if l["kind"] == "bounce" and l.get("t") is not None]
    m = match(list(et), [l["t"] for l in pos], TOL_BOUNCE)
    dt, dpx, dm = [], [], []
    for i, j in m:
        e, l = ev[i], pos[j]
        dt.append(e["t"] - l["t"])
        if not l.get("px") or not e.get("px"):
            continue                                  # a label with no pixel (the ball is not seen): time only
        dpx.append(float(np.hypot(e["px"][0] - l["px"][0], e["px"][1] - l["px"][1])))
        H = court_H(data["folder"], l["t"])
        if H is not None and e.get("court") is not None:
            # the label pixel through the same transform as the event (ball_bounce.ground has the ball radius
            # correction; the plain homography of both pixels compares them in the same way)
            g = ball_events.to_court([l["px"], e["px"]], H)
            dm.append(float(np.hypot(*(g[0] - g[1]))))
    false = 0
    neg = [l for l in labels if l["kind"] in ("hit", "none")]
    for l in neg:
        if l["kind"] == "hit" and l.get("t") is not None:
            false += int(np.any(np.abs(et - l["t"]) <= NEAR_HIT))
        elif l.get("t0") is not None:
            false += int(np.any((et >= l["t0"]) & (et <= l["t1"])))
    return {"labeled": len(pos), "matched": len(m), "recall": _pct(len(m), len(pos)), "timeErr": _err(dt),
            "pxErr": _err(dpx), "courtErr": _err(dm), "negLabels": len(neg), "falseAtNeg": false, "raw": {"dt": dt, "dm": dm}}


# ---------------------------------------------------------------- net touches

def nets(mid, data, labels):
    ev = [e for e in data["nets"] if e["kind"] in ("net", "cord") and e["conf"] >= sc.NET_CONF]
    et = np.array([e["t"] for e in ev]) if ev else np.zeros(0)
    pos = [l for l in labels if l["label"] in ("net", "cord")]
    neg = [l for l in labels if l["label"] == "no"]
    m = match(list(et), [l["t"] for l in pos], TOL_NET)
    kind_ok = int(sum(ev[i]["kind"] == pos[j]["label"] for i, j in m))
    false = sum(int(np.any(np.abs(et - l["t"]) <= TOL_NET)) for l in neg)
    return {"labeled": len(pos), "matched": len(m), "recall": _pct(len(m), len(pos)), "kindOk": kind_ok, "kindRight": _pct(kind_ok, len(m)),
            "negLabels": len(neg), "falseAtNeg": false}


# ---------------------------------------------------------------- end of the last shot (projects with error details)

def end_truth(mid):
    """{point id: "net" / "out" / "in"} from the error details of the project (advanced scoring mode), else None."""
    m = lab.MATCHES.get(mid) or {}
    if not m.get("project"):
        return None
    root = os.path.expandvars(lab.CFG["projectsRoot"]).replace("%APPDATA%", os.environ.get("APPDATA", ""))
    p = os.path.join(root, m["project"], "score.json")
    if not os.path.exists(p):
        return None
    det = json.load(open(p, encoding="utf-8")).get("details") or {}
    out = {}
    for pid, d in det.items():
        d = d or {}
        if d.get("ending") in ("WINNER", "ACE"):
            out[pid] = "in"
        elif d.get("ending") in ("UNFORCED_ERROR", "FORCED_ERROR") and d.get("errorKind") in END_OF:
            out[pid] = END_OF[d["errorKind"]]
    return out or None


def last_shot(mid, data, truth):
    g = json.load(open(os.path.join(lab.mdir(mid), "gt.json"), encoding="utf-8"))
    tab, n, stop = {}, 0, 0
    for p in g["points"]:
        y = truth.get(p["id"])
        if y is None:
            continue
        a, b = p["startMs"] / 1000, p["endMs"] / 1000
        shots = chain_shots(data, a, b)
        li = sc.last_shot(shots, b, T_CUT)
        k = sc.shot_end(shots[li])[0] if li is not None else "no shot"
        k = {"own": "net"}.get(k, k)              # a bounce on the side of the hitter: the ball did not pass the net
        if k == "none" and sc.NET_STOP and sc.net_stop(shots[li], b + T_CUT):
            k = "net"                             # the E74 test of the chain: the last flight stopped at the net
            stop += 1
        tab.setdefault(y, {}).setdefault(k, 0)
        tab[y][k] += 1
        n += 1
    ok = sum(tab.get(y, {}).get(y, 0) for y in tab)
    seen = sum(v for y in tab for k, v in tab[y].items() if k in ("net", "out", "in"))
    return {"points": n, "ok": ok, "right": _pct(ok, n), "seen": seen, "rightOfSeen": _pct(ok, seen), "netByStop": stop, "table": tab}


# ---------------------------------------------------------------- per match, total, report

def score(mid, folder=None):
    """All event measures of a match that has labels, with the details (bench.py reads this). Returns {} if the match
    has no flights."""
    data = load(mid, folder)
    if data is None:
        return {}
    out = {"match": mid, "files": data["files"], "testOnly": mid in lab.TEST_ONLY}
    doc = hit_labels(mid)
    if doc:
        out["hits"] = hits(mid, data, doc)
    bl = [l for l in json.load(open(os.path.join(HERE, "bounce_labels.json"), encoding="utf-8"))["labels"] if l["vid"] == mid]
    if bl:
        out["bounces"] = bounces(mid, data, bl)
    nl = [l for l in json.load(open(os.path.join(HERE, "net_labels.json"), encoding="utf-8"))["labels"] if l["video"] == mid]
    if nl:
        out["nets"] = nets(mid, data, nl)
    tr = end_truth(mid)
    if tr and os.path.exists(os.path.join(lab.mdir(mid), "gt.json")):
        out["lastShot"] = last_shot(mid, data, tr)
    return out


detail = score   # the name of the E75 contract commit (0c6e79a4)


def measures(mid, rows=None, folder=None):
    """The measures of score() as a flat list: None when the match has no event labels (or no flights), else
    rates {"name", "k", "n"} (k and n can be pooled over matches) and values {"name", "value", "unit"} (one match).
    `rows` is not used: the hits are measured on the window of each labeled clip, so the event measure does not
    depend on the rally detection (priority 1)."""
    d = score(mid, folder)
    if not any(k in d for k in ("hits", "bounces", "nets", "lastShot")):
        return None
    out = []
    def rate(name, k, n):
        if n:
            out.append({"name": name, "k": int(k), "n": int(n)})
    def value(name, e, key, scale, unit):
        if e:
            out.append({"name": name, "value": float(scale * e[key]), "unit": unit})
    h = d.get("hits")
    if h:
        rate("Hits found (recall)", h["matched"], h["labeled"])
        rate("Chain hits right (precision)", h["matched"], h["chain"])
        rate("Hitter right (matched hits)", h["hitterOk"], h["hitterN"])
        rate("Shot count right (rallies)", h["shotCountOk"], h["rallies"])
        value("Hit time error, median", h["timeErr"], "med", 1000, "ms")
    b = d.get("bounces")
    if b:
        rate("Bounces found (recall)", b["matched"], b["labeled"])
        rate("False bounces at hit/none labels", b["falseAtNeg"], b["negLabels"])
        value("Bounce time error, median", b["timeErr"], "med", 1000, "ms")
        value("Bounce place error, median", b["courtErr"], "med", 1, "m")
        value("Bounce place error, p90", b["courtErr"], "p90", 1, "m")
    n = d.get("nets")
    if n:
        rate("Net touches found (recall)", n["matched"], n["labeled"])
        rate("Net touch kind right (net/cord)", n["kindOk"], n["matched"])
        rate("False net touches at 'no' labels", n["falseAtNeg"], n["negLabels"])
    s = d.get("lastShot")
    if s:
        rate("End of the last shot right (in/out/net)", s["ok"], s["points"])
    return out


def total(per):
    """Sums of the counts over matches (a list of score() results)."""
    t = {}
    for sec, keys in (("hits", ("rallies", "labeled", "chain", "matched", "hitterN")), ("bounces", ("labeled", "matched", "negLabels", "falseAtNeg")),
                      ("nets", ("labeled", "matched", "negLabels", "falseAtNeg")), ("lastShot", ("points", "seen"))):
        rows = [p[sec] for p in per if sec in p]
        if not rows:
            continue
        s = {k: sum(r[k] for r in rows) for k in keys}
        if sec == "hits":
            s["recall"], s["precision"] = _pct(s["matched"], s["labeled"]), _pct(s["matched"], s["chain"])
            s["hitterRight"] = _pct(sum(r["hitterRight"] * r["hitterN"] for r in rows if r["hitterRight"] is not None), s["hitterN"])
            s["shotCountRight"] = _pct(sum(r["shotCountRight"] * r["rallies"] for r in rows if r["shotCountRight"] is not None), s["rallies"])
        elif sec == "lastShot":
            s["right"] = _pct(sum(r["right"] * r["points"] for r in rows), s["points"])
        else:
            s["recall"] = _pct(s["matched"], s["labeled"])
        if sec in ("hits", "bounces"):
            s["timeErr"] = _err([x for r in rows for x in r["raw"]["dt"]])
        if sec == "bounces":
            s["courtErr"] = _err([x for r in rows for x in r["raw"]["dm"]])
        s["matches"] = [p["match"] for p in per if sec in p]
        t[sec] = s
    return t


def _f(x):
    return "-" if x is None else f"{100 * x:.1f} %"


def lines(d):
    """Short report lines of one score() or total() result."""
    out = []
    h = d.get("hits")
    if h:
        e = h.get("timeErr")
        out.append(f"hits: {h['rallies']} rallies, labeled {h['labeled']}, chain {h['chain']}, recall {_f(h['recall'])}, precision {_f(h['precision'])}"
                   + (f", time error med {1000 * e['med']:.0f} ms (p90 {1000 * e['p90']:.0f})" if e else "")
                   + f"; hitter right {_f(h['hitterRight'])}; shot count right {_f(h['shotCountRight'])}")
    b = d.get("bounces")
    if b:
        e, c = b.get("timeErr"), b.get("courtErr")
        out.append(f"bounces: labeled {b['labeled']}, recall {_f(b['recall'])}" + (f", time error med {1000 * e['med']:.0f} ms" if e else "")
                   + (f", place error med {c['med']:.2f} m (p90 {c['p90']:.2f})" if c else "") + f"; false at {b['falseAtNeg']} of {b['negLabels']} hit/none labels")
    n = d.get("nets")
    if n:
        out.append(f"net touches: labeled {n['labeled']}, recall {_f(n['recall'])}" + (f", kind right {_f(n['kindRight'])}" if "kindRight" in n else "")
                   + f"; false at {n['falseAtNeg']} of {n['negLabels']} 'no' labels")
    s = d.get("lastShot")
    if s:
        out.append(f"last shot end (net/out/in): {s['points']} points, right {_f(s['right'])}" + (f", right of seen {_f(s['rightOfSeen'])} ({s['seen']})" if "rightOfSeen" in s else ""))
    return out


# ---------------------------------------------------------------- A160: the "seen" event layer (case/1 expect.seen)
# The format (agreed with S5, 2026-12-10): a seen item is a case_lib label event as it is: kind (serve | shot | bounce |
# net), t (s of the video); serve: end (near | far), fault (bool); shot: end; bounce: out (bool), seen, court, px; net:
# net (stop | cord); tol (s, optional; default SEEN_TOL). The detected side of a run range r0..r1 (seen_events):
#   serve    the serve events of serve_ball (no toss), as chain.segments gives them; fault = the serve shot of the chain
#            (shot_chain.build with these serves, so the service box rule applies) ends out, in the net or on the own
#            side; None when its end is not seen
#   shot     the shots of shot_chain.build with a flight (also the serve shots: a serve label is also a contact)
#   bounce   the bounce events of the flights file; out = the end of the shot whose first bounce it is (out or own
#            side), else outside the singles lines
#   net      net_events.json, kind net (stop) or cord, conf >= NET_CONF
SEEN_TOL = {"serve": TOL_HIT, "shot": TOL_HIT, "bounce": TOL_BOUNCE, "net": TOL_NET}
SEEN_PAD = (15.0, 5.0)                                # s: the run range of a fragment: the eval range with this pad
SEEN_GAP = 2.0                                        # s: a gap between two flights that starts a new chain
SEEN_EDGE = 1.0                                       # s: the eval range of a fragment: its labeled events with this margin
SEEN_SPLIT = 4.0                                      # s: a gap between two labeled events that splits the eval range
FAULT_NEXT = 3.0                                      # s: serve_faults looks this far after a labeled serve


def key_data(mid):
    """The chain inputs of a lab match with the flights and net events of the code key of now (the bench cache,
    bench.net_key: ws/s1/bench/flights/<key>/lab_<mid>), and hits.npy of the lab folder. The lab file of load(mid)
    is the E41 fit (2026-11-25), older than the serve priors E127, E150, A89, A98 (E366 fix). None when the match
    is not a lab match or the cache has no flights of this code (run the bench first)."""
    import bench
    if mid not in lab.MATCHES:
        return None
    kind, _, _, dst = bench.net_key(mid, bench.HERE)
    if kind != "lab" or not os.path.exists(os.path.join(dst, "fullflights_s0.35.json")):
        return None
    d = load(None, dst)
    hp = os.path.join(lab.mdir(mid), "hits.npy")
    if os.path.exists(hp):
        d["audio"] = np.load(hp)
        d["files"]["hits.npy"] = _sha(hp)
    return d


def assert_key(data, mid):
    """Raises ValueError when data (key_data, load) of the lab match mid has flights that are not of the code key of
    now (E366: the seen layer read the E41 lab file). The guard of seen_layer."""
    import bench
    want = os.path.normcase(os.path.normpath(bench.net_key(mid, bench.HERE)[3]))
    if os.path.normcase(os.path.normpath(data["folder"])) != want:
        raise ValueError(f"{mid}: the flights of {data['folder']} are not of the code key of now ({want})")


def seen_events(data, r0, r1):
    """The detected events of the run range r0..r1 (s): {kind: [{"t", fields}]} (see the A160 format)."""
    from serve_ball import serve_events
    fl = data["full"]["flights"]
    srv = serve_events(fl, r0 - 1.0, r1 + 2.5)
    sel = sorted(np.nonzero((data["t0"] >= r0 - 1.0) & (data["t0"] <= r1 + 2.5))[0], key=lambda i: fl[i]["t0"])
    # one chain for each group of flights (a gap of SEEN_GAP s or more between two flights: a new point). One chain over
    # several points stops at the first dead ball (shot_chain.dead_stop), as the chain of a rally window should.
    # E376: the flight of a serve event (not a toss) also starts a new group. The app has one chain for each rally row
    # (chain.evidence: the flights from the row start - 1 s to its end + 2.5 s), so its chain does not start with the
    # shots of the point before; a group here did (MS07: the group from 1053.77 s had a near shot before the far serve,
    # and shot_chain.mark_serves gives no serve mark after a shot of the other end).
    srv_fl = {id(e[3]) for e in srv if e[2] != "toss" and e[3] is not None}
    groups, shots = [], []
    for i in sel:
        if groups and fl[i]["t0"] - max(fl[j]["t1"] for j in groups[-1]) < SEEN_GAP and id(fl[i]) not in srv_fl:
            groups[-1].append(i)
        else:
            groups.append([i])
    for g in groups:
        g0, g1 = fl[g[0]]["t0"] - 1.0, max(fl[j]["t1"] for j in g) + 1.0
        nets = [e for e in data["nets"] if g0 <= e["t"] <= g1]
        shots += sc.build([fl[i] for i in g], data["full"].get("events"), nets, MIN_SPEED, audio=data.get("audio"),
                          serves=[e for e in srv if g0 <= e[0] <= g1])
    inr = lambda t: r0 <= t <= r1
    out = {"serve": [], "shot": [], "bounce": [], "net": []}
    first = {}
    for sh in shots:
        b = sc.first_bounce(sh)
        if b is not None:
            first[round(b[2], 4)] = sc.shot_end(sh)[0]
        if sh["fl"] and inr(sh["t"]):
            out["shot"].append({"t": float(sh["t"]), "end": "near" if sh["near"] else "far"})
    for e in srv:
        if e[2] == "toss" or not inr(e[0]):
            continue
        sh = next((x for x in shots if x.get("serve") and x["fl"] and bool(x["near"]) == bool(e[1])
                   and min(abs(x["fl"][0]["t0"] - e[0]), abs(x["t"] - e[0])) <= TOL_HIT), None)
        k = sc.shot_end(sh)[0] if sh is not None else "none"
        out["serve"].append({"t": float(e[0]), "end": "near" if e[1] else "far",
                             "fault": None if k == "none" else k in ("out", "net", "own")})
    for e in data["full"].get("events") or []:
        if e["kind"] != "bounce" or not inr(e["t"]):
            continue
        k = first.get(round(e["t"], 4))
        c = e.get("court")
        if k in ("in", "out", "own"):
            out_ = k != "in"
        elif c is not None and c[0] is not None and c[1] is not None:
            out_ = not (abs(c[0]) <= sc.SW and abs(c[1]) <= sc.BL)
        else:
            out_ = None
        out["bounce"].append({"t": float(e["t"]), "out": out_, "court": c})
    for e in data["nets"]:
        if e["kind"] in ("net", "cord") and e["conf"] >= sc.NET_CONF and inr(e["t"]):
            out["net"].append({"t": float(e["t"]), "net": "stop" if e["kind"] == "net" else "cord"})
    return out


SEEN_FIELDS = {"serve": ("end", "fault"), "shot": ("end",), "bounce": ("out",), "net": ("net",)}


def serve_faults(events):
    """The label events with the fault of each serve from the marks after it (a fixed mapping, no judgement; the user,
    2026-12-10, gap-program.md "No fault flag"): a serve is a fault when its next labeled event within FAULT_NEXT s,
    after any net cord, is a net stop or an out bounce. A "fault" field of an old label file is not read. Returns new
    dicts; the input stays."""
    ev = sorted((dict(e) for e in events), key=lambda e: e["t"])
    for i, e in enumerate(ev):
        if e.get("kind") != "serve":
            continue
        nx = next((x for x in ev[i + 1:] if x["t"] - e["t"] <= FAULT_NEXT
                   and not (x["kind"] == "net" and x.get("net") == "cord")), None)
        e["fault"] = nx is not None and ((nx["kind"] == "net" and nx.get("net") == "stop")
                                         or (nx["kind"] == "bounce" and bool(nx.get("out")) and not nx.get("playedOn")))
    return ev


def seen_match(seen, det):
    """The pairs of the seen items and the detected events, kind by kind (match, within the tol of each item).
    Returns (items, extra): items = [{"label", "detected" or None, "ok", "why"}] in the order of seen; extra = the
    detected events with no label, {kind: [event]}."""
    items, extra = [None] * len(seen), {}
    for kind in ("serve", "shot", "bounce", "net"):
        idx = [i for i, x in enumerate(seen) if x.get("kind") == kind]
        d = det.get(kind, [])
        tol = max([seen[i].get("tol", SEEN_TOL[kind]) for i in idx] or [SEEN_TOL[kind]])
        pairs = [(i, j) for i, j in match([e["t"] for e in d], [seen[k]["t"] for k in idx], tol)
                 if abs(d[i]["t"] - seen[idx[j]]["t"]) <= seen[idx[j]].get("tol", SEEN_TOL[kind])]
        got = {idx[j]: d[i] for i, j in pairs}
        extra[kind] = [e for i, e in enumerate(d) if i not in {i for i, _ in pairs}]
        if kind == "shot":                            # the shot of a labeled serve is a contact, not an extra shot
            st = [x["t"] for x in seen if x.get("kind") == "serve"]
            extra[kind] = [e for e in extra[kind] if not any(abs(e["t"] - t) <= SEEN_TOL["serve"] for t in st)]
        for k in idx:
            e, lab_ = got.get(k), seen[k]
            if e is None:
                items[k] = {"label": lab_, "detected": None, "ok": False, "why": "not seen"}
                continue
            bad = [f for f in SEEN_FIELDS[kind] if f in lab_ and lab_[f] is not None and e.get(f) != lab_[f]]
            items[k] = {"label": lab_, "detected": e, "ok": not bad,
                        "why": None if not bad else ", ".join(f"{f} {e.get(f)} (label {lab_[f]})" for f in bad)}
    return [x for x in items if x is not None], extra


def match_case(seen, work_folder, run_range, eval_range=None, no_extra=False, data=None):
    """The "event" check of a library case (S5 cases.py): the seen items in the eval range against the detected events
    of the run range (the work folder: the stored stage outputs; the chain code of now). Passes when each item has a
    match with the right fields and, with no_extra, no detected event with no label is in the eval range.
    Returns {"items": [{label, detected, ok, why}], "pass": bool, "extra": [...]}."""
    data = data or load(None, work_folder)
    if data is None:
        return {"items": [], "pass": False, "extra": [], "why": "no flights file in " + str(work_folder)}
    r0, r1 = run_range
    e0, e1 = eval_range or run_range
    det = seen_events(data, r0, r1)
    items, extra = seen_match([x for x in seen if e0 <= x["t"] <= e1], det)
    ex = [dict(e, kind=k) for k, v in extra.items() for e in v if e0 <= e["t"] <= e1]
    return {"items": items, "pass": all(x["ok"] for x in items) and not (no_extra and ex), "extra": ex}


def seen_layer(mids=None, key=True):
    """The A160 bench measure on the case_lib fragments (the user's event labels; the eval range = the first to the
    last labeled event of the fragment, SEEN_EDGE s larger: the label window can also have a point with no labels): for each kind, the labels, the found ones (recall), the detected events in the eval
    ranges (precision), and the field right among the found ones. mids: only these matches. key: the flights of the code key
    (key_data), else the old lab file."""
    import case_lib
    L = case_lib.labels(warn=lambda *a: None)
    man = {r["id"]: r for r in json.load(open(os.path.join(case_lib.ROOT, "manifest.json")))["fragments"]}
    agg = {k: {"labels": 0, "found": 0, "detected": 0, "fieldOk": 0, "dt": [], "fields": {f: [0, 0, 0] for f in SEEN_FIELDS[k]}}
           for k in SEEN_FIELDS}                     # fields: f -> [right, wrong, not seen (None)] of the found ones
    cache = {}
    for fid, lb in sorted(L.items()):
        m = lb["match"]
        if (mids and m not in mids) or lb.get("skip") or fid not in man:
            continue
        if m not in cache:
            cache[m] = key_data(m) if key else load(m)
            if cache[m] is None and key:
                print(f"{m}: no flights of the code key in the bench cache (run the bench first)")
            elif key:
                assert_key(cache[m], m)
        if cache[m] is None:
            continue
        a, b = man[fid]["labelWindow"]
        seen = [e for e in serve_faults(lb["events"]) if a <= e["t"] <= b]
        if not seen:
            continue
        ts = sorted(e["t"] for e in seen)               # the labeled rallies: no ball handling between them is labeled
        parts = [[ts[0], ts[0]]]
        for t in ts[1:]:
            if t - parts[-1][1] >= SEEN_SPLIT:
                parts.append([t, t])
            else:
                parts[-1][1] = t
        inside = lambda t: any(p0 - SEEN_EDGE <= t <= p1 + SEEN_EDGE for p0, p1 in parts)
        det = seen_events(cache[m], ts[0] - SEEN_PAD[0], ts[-1] + SEEN_PAD[1])
        det = {k: [e for e in v if inside(e["t"])] for k, v in det.items()}
        items, extra = seen_match(seen, det)
        for k in SEEN_FIELDS:
            agg[k]["detected"] += sum(x["detected"] is not None for x in items if x["label"]["kind"] == k) + len(extra[k])
        for x in items:
            g = agg[x["label"]["kind"]]
            g["labels"] += 1
            if x["detected"] is not None:
                g["found"] += 1
                g["fieldOk"] += int(x["ok"])
                for f, c in g["fields"].items():
                    lv, dv = x["label"].get(f), x["detected"].get(f)
                    if lv is not None:
                        c[0 if dv == lv else 2 if dv is None else 1] += 1
                g["dt"].append(x["detected"]["t"] - x["label"]["t"])
    for g in agg.values():
        g["recall"], g["precision"] = _pct(g["found"], g["labels"]), _pct(g["found"], g["detected"])
        g["fieldRight"], g["timeErr"] = _pct(g["fieldOk"], g["found"]), _err(g.pop("dt"))
    return agg


def seen_line(agg, name="lab"):
    """One line of the A160 measure for a bench result."""
    fld = lambda g: ", ".join(f"{f} right {c[0]}/{sum(c)}" + (f" ({c[2]} not seen)" if c[2] else "") for f, c in g["fields"].items())
    part = lambda k, g: f"{k} {g['found']}/{g['labels']} found, prec {_f(g['precision'])}, {fld(g)}"
    return f"A160 seen layer, {name}: " + "; ".join(part(k, g) for k, g in agg.items())


def main(mids):
    labels = {l["vid"] for l in json.load(open(os.path.join(HERE, "bounce_labels.json"), encoding="utf-8"))["labels"]}
    labels |= {l["video"] for l in json.load(open(os.path.join(HERE, "net_labels.json"), encoding="utf-8"))["labels"]}
    labels |= {os.path.basename(p)[11:-5] for p in glob.glob(os.path.join(HIT_LABELS_DIR, "hit_labels_*.json"))}
    labels |= {m for m in lab.MATCHES if end_truth(m)}
    per = []
    for mid in mids or sorted(labels):
        r = score(mid)
        if not r:
            print(f"{mid}: no flights file")
            continue
        per.append(r)
        print(f"{mid}{' (test only)' if r['testOnly'] else ''}:")
        for ln in lines(r):
            print("  " + ln)
    tot = total(per)
    print("ALL:")
    for ln in lines(tot):
        print("  " + ln)
    return per, tot


if __name__ == "__main__":
    main(sys.argv[1:])
