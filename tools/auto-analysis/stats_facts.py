"""The facts for the Stats tab of the Advanced detection (the user, 2026-12-30; manager task to S2; S4 makes the sums
and the screen in the app).

The file has facts keyed by the video time, not by the rally: the user changes the bounds and the winners later, and
the app takes the items inside the bounds of each point. The file gives the END of a player ("near" / "far"), never
the P1 / P2 of the detection: the app maps the end to the player with the nearPlayer of its point (the user can swap
the names). A missing value is null, with its reason in "why"; the file never has a guess in place of a value.

Methods (only measured ones):
- Shots, serve faults and the end of each shot (in, net, long, wide): the shot chain of the result rows
  (result.json "rallies" and "possible": chain.shots, and fault.chain.shots). E507 part 2 measured the end of the
  last shot of a point: right for 76 % of the known ones; an "in" of the chain is the weakest value (a ball that went
  out or into the net is often "in").
- Speed (E507 part 1): the horizontal distance from the hit place to the first bounce, divided by the time.
  Serve: the hit place is fixed (0.9 m from the center mark, on the end line); the hit time is the hit event at the
  serve event (-0.20 to +0.05 s), else the serve event - SERVE_LATE. Rally shot: the hit place is the feet of the
  hitter (1 picture a second, a line between two seconds, serve_gate.feet); the hit time is the hit event within
  0.15 s of the shot, else the start of a flight there. First bounce: the first bounce event 0.15 to 2.5 s after the
  hit time, before the next hit event. E507: no outlier rule is good; "good" only removes values that cannot be a
  speed of this shot (the chain says net, or the bounce is on the half of the hitter).
- Depth (E507): the distance of the first bounce from the end line, for a rally shot that bounces in on the other half.
- Serve direction (E507): the thirds of the service box, |x| under 1.37 m = T, under 2.74 m = body, else wide.
- Positions (S5, ws/s5/players): the feet point B' (x: the middle of the ankles, y: the lower ankle, else the box
  bottom; the ankle 0.10 m above the ground, through the camera of the ground court model), one person for each half
  by the path (the chain of the smallest steps, plus 3 m for each m outside |x| 5.5 m nearer to the net than 9 m),
  once a second in the rows and 5 s around them.

The format is the one of the app (S4, 2026-12-30; see shape()): places in m, x from the left doubles side line seen
from the near end, y from the near end line; shots with side, serve 0 / 1 / 2, kmh, bounce, end and at; positions
once a second (the poses are 1 a second).

Usage (an analysis that is ready, as one_clip.py):
  python stats_facts.py --work <work folder> --result <result json> --out <file>
Output: "@facts <file>" on stdout; an error: "@error <text>", exit 1. It reads only saved files (no ball, pose or court
run), CPU seconds, and writes only --out.
"""
import argparse, json, math, os, re, sys, time
import numpy as np

FORMAT, VERSION = "stats-facts", 1
MID = "job"
BL, SW, SL = 11.885, 4.115, 6.40          # m: half length, singles half width, service line from the net
SERVE_LATE = 0.05                          # s: E507, the serve event is late when no hit event is at the serve
SERVE_TOL, HIT_TOL = 0.30, 0.15            # s: chain serve to serve event; chain shot to hit event / flight start
BOUNCE_AFTER, BOUNCE_MAX = 0.15, 2.5       # s: the first bounce window after the hit time
SAME_SHOT = 0.05                           # s: two chain shots of the same end within this time are one shot
T_LIM, BODY_LIM = 1.37, 2.74               # m: serve direction thirds (E507)
ANKLE = 0.10                               # m: the ankle point above the ground (S5)
POS_MARGIN = 5.0                           # s: positions also this long before and after each row
DIGITS = 3


def r3(v):
    return None if v is None else round(float(v), DIGITS)


def setup(work):
    """The lab paths of the work folder (as one_clip.setup), without the chain settings: the chain does not run."""
    import lab, ball_events, detect
    cfg = detect.run_settings(os.path.join(work, "settings.json") if os.path.exists(os.path.join(work, "settings.json")) else "")
    lab.MATCHES[MID] = {"id": MID, "video": ""}
    lab.mdir = lambda m, _o=lab.mdir: work if m == MID else _o(m)
    ball_events.COURT_TRACK = cfg.get("courtTrack") or None
    return cfg


# ---------------------------------------------------------------- shots of the chain
def chain_shots(res):
    """[(shot dict, row, is a fault)] of all rows, possible rows and first-serve faults, sorted by time, one for each
    shot (two of the same end within SAME_SHOT s are one: a fault can be in two rows)."""
    out = []
    for row in (res.get("rallies") or []) + (res.get("possible") or []):
        for s in (row.get("chain") or {}).get("shots") or []:
            out.append((s, row, False))
        f = row.get("fault")
        if f and f.get("chain"):
            for s in f["chain"].get("shots") or []:
                out.append((s, row, True))
    out.sort(key=lambda q: q[0]["t"])
    keep = []
    for q in out:
        if keep and keep[-1][0]["near"] == q[0]["near"] and abs(keep[-1][0]["t"] - q[0]["t"]) <= SAME_SHOT:
            continue
        keep.append(q)
    return keep


def result_of(s):
    """in / net / long / wide / unknown: the end of the chain shot s (E507 part 2; out: the larger excess decides)."""
    e = s.get("end")
    if e in ("net", "own"):
        return "net"
    if e == "in":
        return "in"
    if e == "out" and s.get("court") is not None:
        c = s["court"]
        ex, ey = abs(c[0]) - SW, abs(c[1]) - (SL if "serve" in s else BL)
        return "long" if ey >= ex else "wide"
    return "unknown"


# ---------------------------------------------------------------- positions (S5)
class Court:
    """The ground court model of each window (ball_events.court_windows) with the camera of its refine."""

    def __init__(self, work):
        import ball_events
        self.w = ball_events.court_windows(work)
        self.t0 = np.array([w["t0"] for w in self.w], float)
        self.t1 = np.array([w["t1"] for w in self.w], float)
        self.H = np.array([(w["ground"] if "ground" in w else w)["H"] for w in self.w], float)
        cam = [w["ground"]["refine"]["cam_m"] if "ground" in w and w["ground"].get("refine", {}).get("cam_m") else [np.nan] * 3
               for w in self.w]
        self.cam = np.array(cam, float)
        med = np.nanmedian(self.cam, 0) if np.isfinite(self.cam).any() else np.array([0.0, -20.0, 3.5])
        self.cam = np.where(np.isnan(self.cam), med, self.cam)

    def idx(self, t):
        t = np.asarray(t, float)
        d = np.minimum(abs(t[:, None] - self.t0), abs(t[:, None] - self.t1))
        d[(t[:, None] >= self.t0) & (t[:, None] < self.t1)] = -1
        return d.argmin(1)

    def ground(self, t, xy, z=0.0):
        i = self.idx(t)
        q = np.einsum("nij,nj->ni", self.H[i], np.c_[xy, np.ones(len(xy))])
        g = q[:, :2] / q[:, 2:]
        c = self.cam[i]
        return g + (c[:, :2] - g) * (z / c[:, 2:])


def feet_px(p, ankles):
    """The feet pixel of the pose rows p (columns: k, box x1 y1 x2 y2, score, 17 x 3 keypoints): x the middle of the
    ankles, y the lower ankle when both ankles are seen (score over 0.35), else the box bottom middle."""
    k = p[:, -51:].reshape(-1, 17, 3)
    a = k[:, 15:17]
    box = p[:, 1:5]
    ok = a[:, :, 2].min(1) > 0.35
    x = np.where(ok, a[:, :, 0].mean(1), (box[:, 0] + box[:, 2]) / 2)
    y = np.where(ok, a[:, :, 1].max(1), box[:, 3])
    return np.c_[x, y], ok if ankles else np.zeros(len(p), bool)


def windows(res, n):
    """The merged time windows of the rows (POS_MARGIN s around each)."""
    w = sorted((max(0.0, r["start"] - POS_MARGIN), min(float(n), r["end"] + POS_MARGIN))
               for r in (res.get("rallies") or []) + (res.get("possible") or []))
    out = []
    for a, b in w:
        if out and a <= out[-1][1]:
            out[-1][1] = max(out[-1][1], b)
        else:
            out.append([a, b])
    return out


def track(t, k, xy, a, b, near):
    """The chain of persons of one half in a..b (S5 dist.track): [(t, x, y)]."""
    j = np.where((t >= a) & (t <= b) & ((xy[:, 1] < 0) == near))[0]
    if not len(j):
        return []
    un = np.where(abs(xy[j, 1]) < 9, 3 * np.maximum(0, abs(xy[j, 0]) - 5.5), 0)
    prev, back, cp = None, [], None
    for f in sorted(set(k[j])):
        m = np.where(k[j] == f)[0]
        if prev is None:
            c, b0 = un[m], np.full(len(m), -1)
        else:
            D = np.hypot(*(xy[j[m]][:, None] - xy[j[prev]][None]).transpose(2, 0, 1)) + cp[None]
            b0, c = D.argmin(1), D.min(1) + un[m]
        back.append((m, b0))
        prev, cp = m, c
    i, out = int(cp.argmin()), []
    for m, b0 in back[::-1]:
        out.append(j[m[i]])
        i = b0[i]
    return [(float(t[q]), float(xy[q, 0]), float(xy[q, 1])) for q in out[::-1]]


def positions(work, res, n, court):
    """{"near": [[t, x, y]], "far": [...]} or None (no pose.npy); the S5 method."""
    if not os.path.exists(os.path.join(work, "pose.npy")) or not os.path.exists(os.path.join(work, "kf_times.csv")):
        return None
    p = np.load(os.path.join(work, "pose.npy")).astype(float)
    kt = np.atleast_1d(np.loadtxt(os.path.join(work, "kf_times.csv"), delimiter=",", usecols=0))
    p = p[(p[:, 5] >= 0.3) & (p[:, 0] < len(kt))]
    if not len(p):
        return {"near": [], "far": []}
    t = kt[p[:, 0].astype(int)]
    box, _ = feet_px(p, False)                              # the half and the court area: box bottom on the ground
    g = court.ground(t, box)
    keep = (abs(g[:, 0]) <= 8) & (abs(g[:, 1]) <= 17)
    p, t = p[keep], t[keep]
    q, _ = feet_px(p, True)
    xy = court.ground(t, q, ANKLE)
    k = p[:, 0].astype(int)
    out = {"near": [], "far": []}
    for a, b in windows(res, n):
        for end in ("near", "far"):
            out[end] += [[r3(v) for v in row] for row in track(t, k, xy, a, b, end == "near")]
    return out


def pos_at(pos, end, t, gap=1.5):
    """The position [x, y] of the end at time t: the line between the two positions around t (each within gap s)."""
    if not pos or not pos[end]:
        return None
    P = pos[end]
    ts = [r[0] for r in P]
    i = int(np.searchsorted(ts, t))
    a = P[i - 1] if i > 0 else None
    b = P[i] if i < len(P) else None
    if a is not None and b is not None and t - a[0] <= gap and b[0] - t <= gap and b[0] > a[0]:
        w = (t - a[0]) / (b[0] - a[0])
        return [r3(a[1] + w * (b[1] - a[1])), r3(a[2] + w * (b[2] - a[2]))]
    for c in (a, b):
        if c is not None and abs(c[0] - t) <= 0.5:
            return [c[1], c[2]]
    return None


# ---------------------------------------------------------------- the facts
def facts(work, res):
    import lab, serve_gate
    from serve_ball import serve_events
    full = json.load(open(os.path.join(work, "fullflights_s0.35.json")))
    E = sorted(full["events"], key=lambda e: e["t"])
    hits = np.array([e["t"] for e in E if e["kind"] == "hit"], float)
    B = [e for e in E if e["kind"] == "bounce" and e.get("court") is not None]
    F = full["flights"]
    n = float(res.get("videoSeconds") or 0)
    a0, a1 = res.get("range") or (0.0, n)
    S = serve_events(F, a0, a1)
    pose = lab.pose_by_second(work) if os.path.exists(os.path.join(work, "pose.npy")) else None
    memo = {}

    def feet_at(t, near):
        """E507: the feet (x, y) of the player of that end at time t (1 fps, a line between two seconds), or None."""
        if pose is None:
            return None

        def fs(s):
            if s not in memo:
                memo[s] = serve_gate.feet(MID, pose, s)
            return memo[s]
        a, b = fs(int(t)), fs(int(t) + 1)
        pa = None if a is None else a[0 if near else 1]
        pb = None if b is None else b[0 if near else 1]
        if pa is None or pb is None:
            return None
        w = t - int(t)
        q = (1 - w) * np.asarray(pa) + w * np.asarray(pb)
        return (float(q[0]), float(q[1])) if np.all(np.isfinite(q)) else None

    def feet_ok(f, near):
        return f is not None and (f[1] < 0) == near and abs(f[0]) <= 7 and 4 <= abs(f[1]) <= 17

    def next_hit(t):
        k = np.searchsorted(hits, t + BOUNCE_AFTER, side="right")
        return float(hits[k]) if k < len(hits) else t + 99

    def first_bounce(t):
        tn = next_hit(t)
        for j, e in enumerate(B):
            if t + BOUNCE_AFTER < e["t"] < min(tn, t + BOUNCE_MAX):
                return j
        return None

    court = Court(work)
    pos = positions(work, res, n, court)
    shots, used = [], {}
    for s, row, is_fault in chain_shots(res):
        near = bool(s["near"])
        serve = "serve" in s
        why = {}
        sh = {"t": r3(s["t"]), "end": "near" if near else "far", "kind": "serve" if serve else "shot"}
        if is_fault:
            sh["fault"] = True
        if serve:                                           # 2: the serve of a row with a first-serve fault before it
            sh["serveN"] = 1 if is_fault or not row.get("fault") else 2
        # the hit time of the speed (E507)
        th = t_b = src = None
        if serve:
            c = [q for q in S if abs(q[0] - s["t"]) <= SERVE_TOL and bool(q[1]) == near]
            if c:
                ts = float(min(c, key=lambda q: abs(q[0] - s["t"]))[0])
                h = hits[(hits >= ts - 0.20) & (hits <= ts + 0.05)]
                th, src = (float(h[np.argmin(abs(h - ts))]), "serveHit") if len(h) else (ts - SERVE_LATE, "serveEvent")
                t_b = ts
            else:
                why["speed"] = "noServeEvent"
        else:
            h = hits[abs(hits - s["t"]) <= HIT_TOL]
            if len(h):
                th = float(h[np.argmin(abs(h - s["t"]))])
            else:
                fl = [f for f in F if abs(f["t0"] - s["t"]) <= HIT_TOL]
                th = float(min(fl, key=lambda f: abs(f["t0"] - s["t"]))["t0"]) if fl else None
            t_b, src = th, "feet"
            if th is None:
                why["speed"] = "noHit"
        j = first_bounce(t_b) if t_b is not None else None
        sh["bounce"] = j
        if j is not None:
            used.setdefault(j, len(shots))
        elif t_b is not None:
            why["bounce"] = "noBounce"
        sp = None
        if j is not None and th is not None:
            bc, dt = B[j]["court"], B[j]["t"] - th
            if serve:
                place = (-math.copysign(0.9, bc[0]), -11.9 if near else 11.9)
            else:
                f = feet_at(th, near)
                place = f if feet_ok(f, near) else None
                if place is None:
                    why["speed"] = "noHitPlace"
            if place is not None and dt > 0.05:
                sp = 3.6 * math.hypot(place[0] - bc[0], place[1] - bc[1]) / dt
        elif "speed" not in why and th is not None:
            why["speed"] = "noBounce"
        res_ = result_of(s)
        how = s.get("how")
        bad = None if sp is None else ("net" if res_ == "net" else "otherHalf" if (B[j]["court"][1] < 0) == near else
                                       "maybeServe" if how == "first" and not serve else "gap" if how == "gap" else None)
        good = sp is not None and bad is None
        if bad:
            why["good"] = bad
        sh["speed"] = {"kmh": r3(sp), "src": src if sp is not None else None, "good": bool(good)}
        sh["result"] = res_
        # depth (rally shots in, the other half) and serve side and direction
        sh["depth"] = None
        if not serve:
            if j is not None:
                c = B[j]["court"]
                if (c[1] > 0) == near and abs(c[0]) <= SW and abs(c[1]) <= BL:
                    sh["depth"] = r3(BL - abs(c[1]))
                else:
                    why["depth"] = "notIn"
            else:
                why["depth"] = "noBounce"
        else:
            side = row.get("serveSide")
            d = None
            if j is not None:
                c = B[j]["court"]
                if side is None:
                    side = "deuce" if (c[0] > 0) != near else "ad"
                if (c[1] > 0) == near and abs(c[0]) <= SW and abs(c[1]) <= SL:
                    ax = abs(c[0])
                    d = "T" if ax < T_LIM else ("body" if ax < BODY_LIM else "wide")
                else:
                    why["dir"] = "notIn"
            else:
                why["dir"] = "noBounce"
            sh["serve"] = {"side": side, "dir": d}
        sh["pos"] = {"near": pos_at(pos, "near", s["t"]), "far": pos_at(pos, "far", s["t"])}
        if pos is None:
            why["pos"] = "noPose"
        if why:
            sh["why"] = why
        shots.append(sh)
    bounces = []
    lo, hi = (min(r["start"] for r in res["rallies"]) - POS_MARGIN, max(r["end"] for r in res["rallies"]) + POS_MARGIN) \
        if res.get("rallies") else (a0, a1)
    keep = [j for j, e in enumerate(B) if lo <= e["t"] <= hi or j in used]
    new = {j: i for i, j in enumerate(keep)}
    for j in keep:
        c = B[j]["court"]
        shot = used.get(j)
        if shot is None:                                    # the last shot before it, within BOUNCE_MAX s
            c2 = [i for i, sh in enumerate(shots) if 0 < B[j]["t"] - sh["t"] <= BOUNCE_MAX]
            shot = c2[-1] if c2 else None
        bounces.append({"t": r3(B[j]["t"]), "x": r3(c[0]), "y": r3(c[1]),
                        "in": bool(abs(c[0]) <= SW and abs(c[1]) <= BL), "shot": shot})
    for sh in shots:
        if sh["bounce"] is not None:
            sh["bounce"] = new[sh["bounce"]]
    missing = {}
    for sh in shots:
        for k, v in (sh.get("why") or {}).items():
            missing[f"{k}:{v}"] = missing.get(f"{k}:{v}", 0) + 1
    return {"shots": shots, "bounces": bounces, "positions": pos, "missing": missing}


def ball_model(res):
    f = (res.get("cache") or {}).get("ballFile") or ""
    m = re.search(r"_(ball_[a-z0-9]+(?:_dim)?)_", f) or re.search(r"_(wasb[a-z0-9_]*?)_[0-9a-f]{8}", f)
    return m.group(1) if m else (f or None)


def build(work, res, paths=True):
    """The facts dict of the work folder and its result dict. paths=False: the lab paths are set already (detect.py)."""
    if paths:
        setup(work)
    out = {"format": FORMAT, "version": VERSION, "created": time.strftime("%Y-%m-%dT%H:%M:%S"),
           "result": res.get("created"), "videoId": res.get("videoId"), "ballModel": ball_model(res),
           "court": {"frame": "m; x from the left doubles side line seen from the near end (0 to 10.97), y from the near end line (0 to 23.77; below 0 = behind it)"},
           "methods": "E507 part 1 (speed, depth, serve direction), E507 part 2 (shot end, not reviewed), S5 positions B'"}
    out.update(shape(facts(work, res)))
    return out


DX, DY = 5.485, BL                         # m: the frame of the app: x from the left doubles side line (seen from the
                                           # near end), y from the near end line


def xy(x, y):
    return {"x": r3(x + DX), "y": r3(y + DY)}


def shape(f):
    """The facts in the format of the app (S4, 2026-12-30): shots with side, serve 0/1/2, kmh (good values only),
    bounce {t, x, y}, end, at (the place of the hitter); positions [{t, near, far}]; places in the frame of the app.
    The fields that the app does not read stay as extra fields (the app ignores them)."""
    B = f["bounces"]
    shots = []
    for sh in f["shots"]:
        b = None if sh["bounce"] is None else B[sh["bounce"]]
        p = sh["pos"][sh["end"]]
        o = {"t": sh["t"], "side": sh["end"], "serve": sh.get("serveN", 0) if sh["kind"] == "serve" else 0,
             "kmh": sh["speed"]["kmh"] if sh["speed"]["good"] else None,
             "bounce": None if b is None else dict(t=b["t"], **xy(b["x"], b["y"])),
             "end": None if sh["result"] == "unknown" else sh["result"],
             "at": None if p is None else xy(*p),
             "fault": bool(sh.get("fault")), "speed": sh["speed"], "depth": sh["depth"], "bounceIndex": sh["bounce"],
             "other": None if sh["pos"][("far" if sh["end"] == "near" else "near")] is None else xy(*sh["pos"]["far" if sh["end"] == "near" else "near"])}
        if sh["kind"] == "serve":
            o["serveSide"], o["dir"] = sh["serve"]["side"], sh["serve"]["dir"]
        if sh.get("why"):
            o["why"] = sh["why"]
        shots.append(o)
    pos = None
    if f["positions"] is not None:
        at = {}
        for end in ("near", "far"):
            for t, x, y in f["positions"][end]:
                at.setdefault(t, {"t": t, "near": None, "far": None})[end] = xy(x, y)
        pos = [at[t] for t in sorted(at)]
    bounces = [dict(t=b["t"], **xy(b["x"], b["y"]), **{"in": b["in"], "shot": b["shot"]}) for b in B]
    return {"shots": shots, "bounces": bounces, "positions": pos, "missing": f["missing"]}


def write(work, res, path, paths=True):
    data = build(work, res, paths)
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(data, f, separators=(",", ":"))
    os.replace(tmp, path)
    return data


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--work", required=True)
    ap.add_argument("--result", required=True)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    try:
        res = json.load(open(a.result, encoding="utf-8"))
        write(os.path.abspath(a.work), res, a.out)
        print("@facts", a.out, flush=True)
    except Exception as e:
        import traceback
        traceback.print_exc()
        print("@error", f"{type(e).__name__}: {e}", flush=True)
        sys.exit(1)


if __name__ == "__main__":
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    main()
