"""S3 rules for link and track in the ball fast loop (2027-01-01; docs/auto-analysis/ball-fast-loop.md).
A plug for the bench: track.py <name> A --plug <this file> --env FIT_EDGE=1. install() patches the rules in memory.
Each rule has its own switch; all are off by default, and with all off the result must be equal to v6.
Lab only: nothing here goes into the app without the decision of the user.

FIT_EDGE: the overlay shows a find of a flight only from t0 - 0.02 s to t1 + 0.02 s (the first and the last find of the
  fit). At a hit or a bounce the fit often ends some pictures before the event, and these pictures are lost although the
  path holds the ball (S3 causes on v6: 172 of 179 fit losses are within 0.2 s of an event). The rule: between the
  flight end and its event (at most EDGE_S), a find of the chosen path within EDGE_PX of the curve, continued with a
  parabola in the picture, is a place of the flight. It never crosses the event, and it shows only seen finds.
"""
import json, os
import numpy as np

FIT_EDGE = os.environ.get("FIT_EDGE") == "1"
EDGE_S, EDGE_PX, EDGE_FIT = 0.20, 6.0, 8          # s to the event, px of the 1920 picture, curve points for the parabola


def _extend(c, t, end):
    """The place of the curve c (rows t, x, y) at the times t; out of its range a parabola through its EDGE_FIT points at
    that end."""
    q = c[-EDGE_FIT:] if end else c[:EDGE_FIT]
    t0 = q[0, 0]
    out = []
    for k in (1, 2):
        p = np.polyfit(q[:, 0] - t0, q[:, k], 2 if len(q) >= 4 else 1)
        inner = np.interp(t, c[:, 0], c[:, k])
        outer = np.polyval(p, t - t0)
        out.append(np.where((t >= c[0, 0]) & (t <= c[-1, 0]), inner, outer))
    return np.stack(out, 1)


def fit_edge(work, n):
    import ball_coverage, detect, lab
    f = os.path.join(work, "overlay.json")
    ov = json.load(open(f))
    start, dur = detect.ball_window(n)
    d, ft, _, _, path = ball_coverage.stage_rows(work, lab.blob_file(work, start, dur))
    shown = {round(b[0], 3) for b in ov["ball"]}
    ev, add = ov["events"], {}
    for fl in ov["flights"]:
        c = np.array([r[:3] for r in fl.get("curve") or []], float).reshape(-1, 3)
        if len(c) < 3:
            continue
        for end, e in ((True, fl.get("ev1")), (False, fl.get("ev0"))):
            if e is None or e >= len(ev):
                continue
            te = ev[e]["t"]
            a, b = (fl["t1"] + 0.02, min(te, fl["t1"] + EDGE_S)) if end else (max(te, fl["t0"] - EDGE_S), fl["t0"] - 0.02)
            k = np.flatnonzero((ft > a) & (ft < b) & path)
            if not len(k):
                continue
            dist = np.hypot(*(d[k, 1:3] - _extend(c, ft[k], end)).T)
            for i, r in zip(k, dist):
                t = round(float(ft[i]), 3)
                if r <= EDGE_PX and t not in shown and (t not in add or r < add[t][0]):
                    add[t] = (float(r), [t, round(float(d[i, 1]), 1), round(float(d[i, 2]), 1)])
    ov["ball"] = sorted(ov["ball"] + [v[1] for v in add.values()], key=lambda b: b[0])
    json.dump(ov, open(f, "w"), default=float)


def install():
    import detect
    if FIT_EDGE and not getattr(detect.write_overlay, "_s3", False):
        orig = detect.write_overlay

        def write_overlay(work, n, full, serves, net_ev=()):
            orig(work, n, full, serves, net_ev)
            fit_edge(work, n)
        write_overlay._s3 = True
        detect.write_overlay = write_overlay
