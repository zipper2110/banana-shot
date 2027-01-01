"""S3 rules for link and track in the ball fast loop (2027-01-01; docs/auto-analysis/ball-fast-loop.md).
A plug for the bench: track.py <name> A --plug <this file> --env FIT_EDGE=1. install() patches the rules in memory.
Each rule has its own switch; all are off by default, and with all off the result must be equal to v6.
Lab only: nothing here goes into the app without the decision of the user.

FIT_EDGE: the overlay shows a find of a flight only from t0 - 0.02 s to t1 + 0.02 s (the first and the last find of the
  fit). At a hit or a bounce the fit often ends some pictures before the event, and these pictures are lost although the
  path holds the ball (S3 causes on v6: 172 of 179 fit losses are within 0.2 s of an event). The rule: between the
  flight end and its event (at most EDGE_S), a find of the chosen path within EDGE_PX of the curve, continued with a
  parabola in the picture, is a place of the flight. It never crosses the event, and it shows only seen finds.

LINK_BACK: ball_tracks.link goes forward in time only. At the start of a track (after a hit) it has no speed yet, so it
  takes a fast ball with a wide gate or not at all, and the first finds after a hit stay out (S3 causes on v6: 45
  pictures with a strong find that is not linked, 23 linked but not in the path). The rule links the same finds also
  backward in time (the frames reversed). A backward track that shares at least BACK_SHARE finds with a forward track
  gives that forward track its finds in the frames that the forward track does not have. Nothing else changes: no new
  track, and no find of the forward track is replaced.
  REJECTED (lap 3, 2027-01-02): on Oksana set A +23 / -19 places; of 20 added, 11 are a racket (the backward link goes
  from the ball after a hit into the racket). Keep it off; try again only behind a racket guard.
"""
import json, os
import numpy as np

FIT_EDGE = os.environ.get("FIT_EDGE") == "1"
EDGE_S, EDGE_PX, EDGE_FIT = 0.20, float(os.environ.get("EDGE_PX", "6")), 8          # s to the event, px (12 px: rejected, lap 7: 5 of 18 racket), curve points
EDGE_ANY = os.environ.get("EDGE_ANY") == "1"      # FIT_EDGE takes any find, not only a path find. REJECTED (lap 5): 5 of 15 racket or body
LINK_BACK = os.environ.get("LINK_BACK") == "1"
BACK_SHARE = 3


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
            k = np.flatnonzero((ft > a) & (ft < b) & (path | EDGE_ANY))
            if not len(k):
                continue
            dist = np.hypot(*(d[k, 1:3] - _extend(c, ft[k], end)).T)
            for i, r in zip(k, dist):
                t = round(float(ft[i]), 3)
                if r <= EDGE_PX and t not in shown and (t not in add or r < add[t][0]):
                    add[t] = (float(r), [t, round(float(d[i, 1]), 1), round(float(d[i, 2]), 1)])
    ov["ball"] = sorted(ov["ball"] + [v[1] for v in add.values()], key=lambda b: b[0])
    json.dump(ov, open(f, "w"), default=float)


def link_back(orig):
    def link(d, max_disp=90.0):
        fw = orig(d, max_disp)
        if not len(d):
            return fw
        r = np.array(d, np.float64, copy=True)
        r[:, 0] = -r[:, 0]
        bw = [t[::-1].copy() for t in orig(r, max_disp)]
        for t in bw:
            t[:, 0] = -t[:, 0]
        key = lambda a: (float(a[0]), round(float(a[1]), 2), round(float(a[2]), 2))
        import ball_tracks
        # link() puts each find into a track, also a track of one find. "Free" = a find of a track that moving() drops.
        long_ = [len(ball_tracks._moving([t])) > 0 for t in fw]
        own = {}
        for i, t in enumerate(fw):
            if long_[i]:
                for a in t:
                    own[key(a)] = i
        taken = set()
        out = [t for t in fw]
        for t in bw:
            ids = [own.get(key(a)) for a in t]
            hit = [i for i in ids if i is not None]
            if len(hit) < BACK_SHARE:
                continue
            # A run of free finds goes to the forward track next to it in the backward track (before or after the run);
            # a run between two different forward tracks stays free (it can be the turn at a hit or a bounce).
            k = 0
            while k < len(t):
                if ids[k] is not None:
                    k += 1
                    continue
                e = k
                while e < len(t) and ids[e] is None:
                    e += 1
                nb = {ids[k - 1] if k > 0 else None, ids[e] if e < len(t) else None} - {None}
                if len(nb) == 1:
                    i = nb.pop()
                    if hit.count(i) >= BACK_SHARE:
                        have = {float(a[0]) for a in out[i]}
                        add = [a for a in t[k:e] if float(a[0]) not in have]
                        if add:
                            u = np.concatenate([out[i], np.array(add, np.float32)])
                            out[i] = u[np.argsort(u[:, 0], kind="stable")]
                            for a in add:
                                own[key(a)] = i
                                taken.add(key(a))
                k = e
        if taken:
            out = [t if long_[i] else t[np.array([key(a) not in taken for a in t], bool)] for i, t in enumerate(out)]
            out = [t for t in out if len(t)]
        return out
    link._s3 = True
    return link


def install():
    import detect
    if LINK_BACK:
        import ball_tracks, ball_3d, ball_events
        if not getattr(ball_tracks.link, "_s3", False):
            new = link_back(ball_tracks.link)
            ball_tracks.link = ball_3d.link = ball_events.link = new
    if FIT_EDGE and not getattr(detect.write_overlay, "_s3", False):
        orig = detect.write_overlay

        def write_overlay(work, n, full, serves, net_ev=()):
            orig(work, n, full, serves, net_ev)
            fit_edge(work, n)
        write_overlay._s3 = True
        detect.write_overlay = write_overlay
