"""Ball round 2 (S3, 2026-12-30), lab only, off by default: a track score in place of the hard length limits, and one
best cut of the path into flights.

Idea 3 of docs/auto-analysis/research/ball-tracking-other-fields-2026-12-30.md (BALL_SCORE=1): ball_tracks._moving
drops a piece with fewer than 5 finds, under 8 pictures, a path under 60 px or a mean speed under 2.5 px a picture.
The score keeps a piece on its evidence: the sum of the find gains (a strong find gives more), a motion test against
"it stands still", and a gravity fit in 3D with a place in the court space.
Idea 2 (FLIGHT_CUT=1): ball_3d.flights cuts the path at each kink and drops the find at the kink; a piece under 8
finds gets no flight. The cut chooses the set of cuts with the lowest total cost over the path of the chunk: the fit
error of each piece + a fixed cost for each piece + a cost for each find that is in no flight.
"""
import json, os
import numpy as np

SCORE = os.environ.get("BALL_SCORE", "0") == "1"
CUT = os.environ.get("FLIGHT_CUT", "0") == "1"
G = 9.81


def gravity_fit(P, seg):
    """The fast gravity-only fit in 3D (no drag; as ball_3d._lin_rms): (rms px, X positions n x 3 in m).
    seg: rows frame (1/60 s), x, y, ... ; P: the 3 x 4 camera."""
    t = (seg[:, 0] - seg[0, 0]) / 60.0
    xy = seg[:, 1:3].astype(np.float64)
    m = P[None, :2, :] - xy[:, :, None] * P[None, 2:3, :]
    A = np.concatenate([m[:, :, :3], m[:, :, :3] * t[:, None, None]], 2).reshape(-1, 6)
    rhs = (-m[:, :, 3] + m[:, :, 2] * 0.5 * G * (t * t)[:, None]).ravel()
    sol = np.linalg.lstsq(A, rhs, rcond=None)[0]
    X = sol[:3] + np.outer(t, sol[3:]) - np.outer(0.5 * G * t ** 2, [0, 0, 1])
    h = (P @ np.concatenate([X, np.ones((len(X), 1))], 1).T).T
    r = h[:, :2] / h[:, 2:3] - xy
    return float(np.sqrt((r ** 2).sum(1).mean())), X


def quad_rms(t):
    """rms (px) of a quadratic fit in time of x and y, and of a constant place (the "still" hypothesis)."""
    f = t[:, 0] - t[0, 0]
    deg = min(2, len(t) - 1)
    r2 = 0.0
    r0 = 0.0
    for k in (1, 2):
        c = np.polyfit(f, t[:, k], deg) if len(t) > deg else None
        r2 += float(np.mean((np.polyval(c, f) - t[:, k]) ** 2)) if c is not None else 0.0
        r0 += float(np.var(t[:, k]))
    return np.sqrt(r2), np.sqrt(r0)


def features(t, P=None):
    """The facts of one piece of ball_tracks.link (rows frame, x, y, peak)."""
    n = len(t)
    span = float(t[-1, 0] - t[0, 0])
    path = float(np.hypot(np.diff(t[:, 1]), np.diff(t[:, 2])).sum()) if n > 1 else 0.0
    net = float(np.hypot(t[-1, 1] - t[0, 1], t[-1, 2] - t[0, 2]))
    rq, r0 = quad_rms(t) if n >= 3 else (0.0, 0.0)
    o = dict(n=n, span=span, path=path, speed=path / max(1.0, span), net=net, rq=rq, r0=r0,
             peak=float(np.mean(t[:, 3])), pmax=float(np.max(t[:, 3])))
    if P is not None and n >= 4:
        rms, X = gravity_fit(P, t)
        o.update(g_rms=rms, zmin=float(X[:, 2].min()), zmax=float(X[:, 2].max()), xabs=float(np.abs(X[:, 0]).max()),
                 yabs=float(np.abs(X[:, 1]).max()))
    return o


# ---- Idea 2: one best cut of the path of a chunk into flights (FLIGHT_CUT=1) ----
# ball_events.kinks and ball_3d.more_kinks give the cuts of today: a velocity change over a limit, each gap between two
# tracks of the path, and the strongest weak kink of a segment with a bad fit. A false kink cuts one flight in two; a
# short piece between two kinks (under 8 finds) gets no flight. The cut keeps the subset of these kinks with the lowest
# total cost over the path of the chunk (dynamic program over the kinks in time order):
#   cost = sum over the pieces of n * log(rms^2 + CUT_S0^2) + CUT_LAMBDA for each piece + CUT_SHORT for each find of a
#   piece under 8 finds (no flight).
# rms: the fast gravity fit in 3D (gravity_fit). CUT_S0: the fit error that a normal flight has (no drag in this fit).
# A true hit or bounce: one fit across it has an error of tens of px or more, so the kink stays. A false kink: one fit
# across it has about the error of the two parts, so the kink goes when it saves more than CUT_LAMBDA.
# The kinks that go are also not events (ball_bounce.events gets the same kinks).
# CUT_RMAX: a piece across a kink that goes must have a fit error of CUT_RMAX px or less (the "good" limit of a flight in
# detect.write_overlay). Without it, the cost of a short piece joined a toss of 3 finds to its serve (fit error 15 px).
CUT_S0 = float(os.environ.get("CUT_S0", "3.0"))
CUT_LAMBDA = float(os.environ.get("CUT_LAMBDA", "25"))
CUT_SHORT = float(os.environ.get("CUT_SHORT", "2.0"))
CUT_RMAX = float(os.environ.get("CUT_RMAX", "5.0"))
CUT_SPAN = 8            # kinks that one piece can go across, at most
CUT_MAX_F = 150         # pictures (1/60 s) of one piece, at most (2.5 s); a longer piece keeps its kinks
MIN_PTS = 8             # ball_3d.flights: a segment with fewer finds gets no flight


def piece_cost(P, path, a, b, cache, across, s0=None, rmax=None):
    """The cost of one piece: the finds between the cuts a and b (as ball_3d.flights: frame > a + 1 and < b - 1).
    across: the piece goes across a kink of today (then its fit error must be rmax or less). s0, rmax: px (default
    CUT_S0, CUT_RMAX)."""
    s0 = CUT_S0 if s0 is None else s0
    rmax = CUT_RMAX if rmax is None else rmax
    key = (a, b)
    if key not in cache:
        seg = path[(path[:, 0] > a + 1) & (path[:, 0] < b - 1)]
        n = len(seg)
        rms = gravity_fit(P, seg)[0] if n >= 4 else 0.0
        cache[key] = (rms, n * np.log(rms * rms + s0 * s0) + CUT_LAMBDA + (CUT_SHORT * n if n < MIN_PTS else 0.0))
    rms, c = cache[key]
    return np.inf if across and rms > rmax else c


# Round 3 (S3, 2026-12-30). Two changes of the cut, switches off by default:
# FLIGHT_NOISE=1: the px limits come from the fit noise of the window, so they do not depend on the scale or the
#   precision of the finds. noise = the median gravity rms of the segments between today's kinks with NOISE_MIN finds
#   or more (at least 3 segments; else NOISE_MIN_SHORT finds; else NOISE_PX). s0 = CUT_S0_K * noise, rmax =
#   CUT_RMAX_K * noise. The factors keep the px values of round 2 at the median noise of Oksana (1.71 px; Igor 1.81).
# FLIGHT_AUDIO=1: a kink with an audio hit near it is not removed. Round 2 kink check: 3 of 30 removed kinks were a sure
#   hit; the joined fit (0.65 to 2.3 px), the kink size and the 3D place did not separate them from flights. An audio hit
#   (AUD_DB or more, hits.npy as ball_3d.phys_hits) from AUD_W s before the last find before the kink to AUD_W s after
#   the first find after it: 3 of 3 sure hits, 3 of 5 one-reader events, 7 of 22 flights (tuned on these 30).
NOISE = os.environ.get("FLIGHT_NOISE") == "1"
AUDIO = os.environ.get("FLIGHT_AUDIO") == "1"
CUT_S0_K, CUT_RMAX_K = 1.75, 2.9
NOISE_MIN, NOISE_MIN_SHORT, NOISE_PX = 20, 8, 1.71
AUD_DB, AUD_W = 9.0, 0.08


def noise(path, kk, P):
    """The fit noise (px) of the window: see FLIGHT_NOISE."""
    cuts = [-1e9] + [float(k[0]) for k in kk.reshape(-1, 10)] + [1e9]
    segs = [path[(path[:, 0] > a + 1) & (path[:, 0] < b - 1)] for a, b in zip(cuts[:-1], cuts[1:])]
    for m in (NOISE_MIN, NOISE_MIN_SHORT):
        r = [gravity_fit(P, x)[0] for x in segs if len(x) >= m]
        if len(r) >= 3:
            return float(np.median(r))
    return NOISE_PX


def cut_args(path, kk, P, mid=None, w0=None):
    """The keyword arguments of cut() for the switches FLIGHT_NOISE and FLIGHT_AUDIO (mid, w0: the window; the audio
    guard needs them)."""
    args = {}
    if NOISE:
        nz = noise(path, kk, P)
        args.update(s0=CUT_S0_K * nz, rmax=CUT_RMAX_K * nz)
    if AUDIO and mid is not None:
        import ball_3d
        args["fixed"] = audio_kept(path, kk, ball_3d.phys_hits(mid), w0)
    return args


def audio_kept(path, kk, hits, w0):
    """True for each kink of kk with an audio hit near it (see FLIGHT_AUDIO). hits: sorted times (s); w0: the time (s) of
    frame 0 of the window."""
    out = np.zeros(len(kk), bool)
    f = path[:, 0]
    for i, k in enumerate(kk.reshape(-1, 10)):
        jb = max(0, int(np.searchsorted(f, k[0], side="right")) - 1)
        ja = min(len(f) - 1, jb + 1) if f[jb] < k[0] else jb
        t0, t1 = w0 + float(f[jb]) / 60.0 - AUD_W, w0 + float(f[ja]) / 60.0 + AUD_W
        a = int(np.searchsorted(hits, t0))
        out[i] = a < len(hits) and hits[a] <= t1
    return out


def cut(path, kk, P, log=None, s0=None, rmax=None, fixed=None):
    """The subset of the kinks kk (rows as ball_events.kinks) with the lowest total cost. log: a list; each kink adds
    (frame, kept). s0, rmax: px limits (default CUT_S0, CUT_RMAX). fixed: True for each kink that must stay."""
    kk = kk.reshape(-1, 10)
    if len(kk) == 0 or len(path) < 2:
        return kk
    m = len(kk)
    fixed = np.zeros(m, bool) if fixed is None else np.asarray(fixed, bool)
    cuts = [-1e9] + [float(k[0]) for k in kk] + [1e9]       # cut 0 and cut m + 1: the ends of the path
    cache = {}
    best = [0.0] + [np.inf] * (m + 1)
    prev = [-1] * (m + 2)
    for j in range(1, m + 2):
        for i in range(max(0, j - CUT_SPAN - 1), j):
            if i > 0 and j < m + 1 and cuts[j] - cuts[i] > CUT_MAX_F and j - i > 1:
                continue
            if j - i > 1 and fixed[i:j - 1].any():           # a fixed kink (kink index i .. j - 2) must stay
                continue
            if j - i > 1:                                    # a piece across a kink: also the time limit at the ends
                a0 = cuts[i] if i > 0 else float(path[0, 0]) - 2
                b0 = cuts[j] if j < m + 1 else float(path[-1, 0]) + 2
                if b0 - a0 > CUT_MAX_F:
                    continue
            c = best[i] + piece_cost(P, path, cuts[i], cuts[j], cache, j - i > 1, s0, rmax)
            if c < best[j]:
                best[j], prev[j] = c, i
    keep, j = [], prev[m + 1]
    while j > 0:
        keep.append(j - 1)
        j = prev[j]
    keep = sorted(keep)
    if log is not None:
        log.extend((float(kk[i, 0]), i in keep) for i in range(m))
    return kk[keep]


# A kink that is missing (S2's review of round 1, point 67 at 2705.06: one flight goes over two arcs, fit error 20 px).
# add_cuts: after cut(), each piece with a fit error over CUT_RMAX gets its best split into two parts (CUT_ADD_MIN finds
# or more each) as a new kink, when the same cost (with CUT_LAMBDA for the new piece) is lower. Two rounds.
# Switch FLIGHT_ADD=1 (with FLIGHT_CUT=1); off: it repairs point 67, but in the hand labels it put 2 of 2 new kinks in the
# middle of a serve toss (Vika 1715, Edvard 4154: a false event), and neither the part fit nor the speed jump in the
# picture (0.56 and 1.16 px per frame at the tosses, 0.7 at the lost kink of 67) separates them.
ADD = os.environ.get("FLIGHT_ADD") == "1"
CUT_ADD_MIN = 8  # each part keeps a flight (8 finds or more); 4 split short segments and lost their flights (build: 97, 109)
CUT_ADD_LOOK = 4  # the best split is searched with parts of 4 or more; a serve toss with a short shot after the hit
                  # then splits at the hit and is rejected, not at a false place in the toss (Vika 1715, Edvard 4154)


def _cost(P, seg):
    n = len(seg)
    rms = gravity_fit(P, seg)[0] if n >= 4 else 0.0
    return n * np.log(rms * rms + CUT_S0 * CUT_S0) + (CUT_SHORT * n if n < MIN_PTS else 0.0), rms


def speed_jump(seg, i, m=4):
    """Change of the picture speed (px per frame) at find i: a line fit to the m finds before i and to the m finds from i."""
    def v(s):
        f = s[:, 0] - s[0, 0]
        return np.array([np.polyfit(f, s[:, 1], 1)[0], np.polyfit(f, s[:, 2], 1)[0]])
    return float(np.hypot(*(v(seg[max(0, i - m):i]) - v(seg[i:i + m]))))


def add_cuts(path, kk, P, sc, rounds=2, log=None):
    import ball_3d
    kk = kk.reshape(-1, 10)
    for _ in range(rounds):
        cuts = [-1e9] + [float(k[0]) for k in kk] + [1e9]
        add = []
        for a, b in zip(cuts[:-1], cuts[1:]):
            seg = path[(path[:, 0] > a + 1) & (path[:, 0] < b - 1)]
            if len(seg) < 2 * CUT_ADD_MIN:
                continue
            one, rms = _cost(P, seg)
            if rms <= CUT_RMAX:
                continue
            best = min(((_cost(P, seg[:i])[0] + _cost(P, seg[i:])[0] + CUT_LAMBDA, i)
                        for i in range(CUT_ADD_LOOK, len(seg) - CUT_ADD_LOOK + 1)), default=(np.inf, 0))
            if best[0] < one and CUT_ADD_MIN <= best[1] <= len(seg) - CUT_ADD_MIN:
                add.append(ball_3d.kink_row(seg, best[1], sc))
                if log is not None:
                    log.append((float(seg[best[1], 0]), round(float(rms), 1), len(seg),
                                round(float(_cost(P, seg[:best[1]])[1]), 1), round(float(_cost(P, seg[best[1]:])[1]), 1),
                                round(speed_jump(seg, best[1]), 2)))
        if not add:
            break
        kk = np.concatenate([kk, np.array(add, np.float32)])
        kk = kk[np.argsort(kk[:, 0])]
    return kk


# ---- Idea 3: the flight score of a piece (BALL_SCORE=1) ----
# A piece that the rules of today drop (ball_tracks._moving) stays when it passes all three tests:
#   find evidence: the sum of 2 * peak over its finds is SC_EVID or more (5 finds of peak 0.5, or 4 strong finds);
#   motion: the "moving" fit explains the places much better than "it stands still":
#           n / 2 * log((r0^2 + s^2) / (rq^2 + s^2)) >= SC_MOTION  (r0: spread around one place; rq: error of a
#           quadratic in time; s = SC_JITTER px, the jitter of a find);
#   flight: the gravity fit in 3D has an error of SC_GRMS px or less, and all its places are in the space of a flight
#           over the court: height SC_ZMIN to SC_ZMAX m, |x| <= SC_XMAX m, |y| <= SC_YMAX m.
# The facts of the 20 studied points (blind check of 134 dropped pieces): length, path and speed do not separate a
# flying ball from a racket, a shoe, a shadow or a ball that lies or rolls. The flight test does: a short piece of a
# racket or a shoe near the camera fits only with places behind the near baseline; a ball on the ground fits with no
# place, or with a large jump in height.
# A new piece never takes time from a piece of today: score_select chooses the path of today first, then adds the new
# pieces only in the free time (the parts of a new piece that are at the time of a chosen piece are cut off, and each
# part must pass the score again). So a long wrong piece cannot win over the ball as "the longest track".
SC_EVID = float(os.environ.get("SC_EVID", "5.0"))
SC_MOTION = float(os.environ.get("SC_MOTION", "6.0"))
SC_JITTER = 1.5
SC_GRMS = float(os.environ.get("SC_GRMS", "2.5"))
SC_ZMIN, SC_ZMAX = -0.3, 6.0
SC_XMAX, SC_YMAX = 11.0, 13.0
SC_MIN_N = 4


def score_ok(t, P):
    """True if piece t (rows frame, x, y, peak) passes the flight score."""
    n = len(t)
    if n < SC_MIN_N or P is None:
        return False
    if 2.0 * float(t[:, 3].sum()) < SC_EVID:
        return False
    rq, r0 = quad_rms(t)
    s2 = SC_JITTER * SC_JITTER
    if n / 2.0 * np.log((r0 * r0 + s2) / (rq * rq + s2)) < SC_MOTION:
        return False
    rms, X = gravity_fit(P, t)
    return bool(rms <= SC_GRMS and X[:, 2].min() >= SC_ZMIN and X[:, 2].max() <= SC_ZMAX
                and np.abs(X[:, 0]).max() <= SC_XMAX and np.abs(X[:, 1]).max() <= SC_YMAX)


def score_moving(tracks):
    """The pieces of today (ball_tracks.moving), then the new pieces of the score, marked in CTX["new"]."""
    import ball_tracks
    old = ball_tracks.moving(tracks)
    ids = {id(t) for t in old}
    new = [t for t in tracks if id(t) not in ids and score_ok(t, CTX.get("P"))]
    CTX["new"] = {id(t) for t in new}
    return old + new


def score_select(tracks):
    """ball_events.select on the pieces of today; then the new pieces in the free time only."""
    import ball_events
    new_ids = CTX.get("new", set())
    old = [t for t in tracks if id(t) not in new_ids]
    new = [t for t in tracks if id(t) in new_ids]
    path = ball_events.select(old) if old else np.zeros((0, 5), np.float32)
    busy = [(float(p[0, 0]), float(p[-1, 0])) for p in np.split(path, np.flatnonzero(np.diff(path[:, 4])) + 1)] if len(path) else []
    parts = []
    for t in sorted(new, key=lambda t: -len(t)):
        free = np.ones(len(t), bool)
        for c, d in busy:
            free &= (t[:, 0] <= c - 3) | (t[:, 0] >= d + 3)
        edges = np.flatnonzero(np.diff(np.concatenate([[0], free.astype(np.int8), [0]])))
        for i0, i1 in zip(edges[::2], edges[1::2]):
            q = t[i0:i1]
            if score_ok(q, CTX.get("P")):
                parts.append(q)
                busy.append((float(q[0, 0]), float(q[-1, 0])))
    if not parts:
        return path
    chosen = [p[:, :4] for p in np.split(path, np.flatnonzero(np.diff(path[:, 4])) + 1)] if len(path) else []
    chosen = sorted(chosen + parts, key=lambda t: t[0, 0])
    return np.concatenate([np.concatenate([t, np.full((len(t), 1), i, np.float32)], 1) for i, t in enumerate(chosen)])


# ---- Connection to the chain (lab) ----
# install() puts the switched functions into ball_3d (only the switches that are on). fit_window: the function that
# ball_full.fit_chunks calls in each worker ("ball_score:fit_window"); it installs, then calls ball_3d.fit_window.
CTX = {}
_ORIG = {}


def _more_kinks(path, kk, P, sc, *a, **k):
    out = _ORIG["more_kinks"](path, kk, P, sc, *a, **k)
    if not CUT:
        return out
    out = cut(path, out, P, **cut_args(path, out, P, CTX.get("mid"), CTX.get("w0")))
    return add_cuts(path, out, P, sc) if ADD else out



# ---- Hit kind from the local direction (HIT_LOCAL=1; S3, 2026-12-30; off by default) ----
# ball_bounce.events calls a vertex event a "hit" when the flight before it and the flight after it go in opposite
# directions along the court (v0[1] of each flight: the speed at the START of the flight). After the cut, the flight
# before a far-player hit is often joined with an earlier piece; its start speed is then about 0 or has the wrong sign,
# and the event stays "other" (build data: 6 of the 7 real hits that the plain cut lost; blind event check).
# Physics: a ball that turns back along the court in the air can only come from a racket. So an "other" vertex event
# also becomes a hit when the LOCAL pieces next to it go in opposite directions along the court: the last finds before
# the event and the first finds after it (LOC_WS seconds: the longest that fits; LOC_MIN finds or more each, never across the event before or
# after: a far player hits soon after the bounce), each with the gravity fit, and
# each with a speed along the court of LOC_V m/s or more. A bounce keeps the direction along the court, so it does not
# pass this test.
# Status (build data, Oksana, preliminary): version 1 (one 0.30 s piece) on today's chain: +28 hit events, 9 real for
# two blind readers, 0 false, 19 NOT READ yet. This version 3 (shorter pieces) with the plain cut: 2 of the 7 lost
# far-player hits come back; on today's chain not measured yet (the run was stopped). Not for the app yet.
# CLOSED (2026-12-31, manager): no test that separates hit from bounce works at this stage. Height from the local fits:
# wrong (bounces at 2.2-2.4 m). Reach to the nearest player (pose10 box, 0.8 x body height, rule written before) on
# the user's label marks: hits inside 83 % (limit 90), bounces outside 57 % (limit 70). The facts for hit against
# bounce are in the chain stage with the dense poses (pose10: the swing and the hitter), not in the flight stage.
HIT_LOCAL = os.environ.get("HIT_LOCAL") == "1"
LOC_WS, LOC_MIN, LOC_V, LOC_RMS = (0.30, 0.20, 0.13), 5, 2.0, 5.0
LOC_LOG = os.environ.get("HIT_LOCAL_LOG")
# The bounce test (2026-12-31, from physics, not tuned): a hit is in the air, a bounce is on the ground. The mean height
# of the two local fits at the event (the last sample before, the first sample after) must be LOC_Z m or more.
# RESULT (build data, Oksana): it FAILS. The short local fits give a wrong height: the 3 read bounces get 2.2 to 2.4 m,
# and the test removes 15 of the 19 real new hits. So it is off (HIT_LOCAL_AIR=1 turns it on); a height needs a fit
# anchored on the ground or the poses (near a player), not these short pieces.
LOC_AIR = os.environ.get("HIT_LOCAL_AIR") == "1"
LOC_Z = 0.30


def local_vy(P, seg, end=None):
    """The speed along the court (m/s) of a short piece from the gravity fit, or None if it does not fit. With end
    ("last" or "first"): (speed, the height in m of that sample of the fit)."""
    if len(seg) < LOC_MIN:
        return None if end is None else (None, None)
    rms, X = gravity_fit(P, seg)
    dt = (seg[-1, 0] - seg[0, 0]) / 60.0
    if rms > LOC_RMS or dt <= 0:
        return None if end is None else (None, None)
    v = float((X[-1, 1] - X[0, 1]) / dt)
    return v if end is None else (v, float(X[-1 if end == "last" else 0, 2]))


def local_hits(path, evs, P):
    """Changes kind "other" to "hit" for the vertex events of evs that pass the local direction test (see HIT_LOCAL)."""
    f = path[:, 0]
    fs = sorted(float(x["f"]) for x in evs if "f" in x and x.get("kind") != "end")
    for e in evs:
        if e.get("kind") != "other" or "f" not in e:
            continue
        fe = float(e["f"])
        lo = max([x for x in fs if x < fe - 0.5], default=-1e9)       # the piece stops at the event before (often the bounce
        hi = min([x for x in fs if x > fe + 0.5], default=1e9)        # just before a far-player hit) and at the event after
        va = vb = za = zb = None
        for w in LOC_WS:       # the longest piece that fits: the cut can join the far bounce into the flight before the hit
            a = path[(f < fe - 0.5) & (f >= fe - w * 60) & (f > lo + 1.5)]
            va, za = local_vy(P, a, "last")
            if va is not None:
                break
        for w in LOC_WS:
            b = path[(f > fe + 0.5) & (f <= fe + w * 60) & (f < hi - 1.5)]
            vb, zb = local_vy(P, b, "first")
            if vb is not None:
                break
        if LOC_LOG:
            ra = gravity_fit(P, a)[0] if len(a) >= 3 else None
            rb = gravity_fit(P, b)[0] if len(b) >= 3 else None
            with open(LOC_LOG, "a") as fh:
                fh.write(json.dumps(dict(t=CTX.get("w0", 0) + fe / 60, na=len(a), nb=len(b), va=va, vb=vb, ra=ra, rb=rb, za=za, zb=zb,
                                         ya=[float(a[0, 2]), float(a[-1, 2])] if len(a) else None,
                                         yb=[float(b[0, 2]), float(b[-1, 2])] if len(b) else None)) + "\n")
        up = not LOC_AIR or (za is not None and zb is not None and (za + zb) / 2 >= LOC_Z)
        if va is not None and vb is not None and va * vb < 0 and min(abs(va), abs(vb)) >= LOC_V and up:
            e["kind"], e["by_local"] = "hit", [round(va, 1), round(vb, 1)]
    return evs


def _events(path, kk, fls, P, Hm, debug=None):
    evs = _ORIG["events"](path, kk, fls, P, Hm, debug)
    return local_hits(path, evs, P) if HIT_LOCAL else evs

def install():
    import ball_3d
    if "more_kinks" not in _ORIG:
        _ORIG.update(more_kinks=ball_3d.more_kinks, moving=ball_3d.moving, select=ball_3d.select)
    ball_3d.more_kinks = _more_kinks if CUT else _ORIG["more_kinks"]
    import ball_bounce
    if "events" not in _ORIG:
        _ORIG["events"] = ball_bounce.events
    ball_bounce.events = _events if HIT_LOCAL else _ORIG["events"]
    if SCORE:
        ball_3d.moving, ball_3d.select = score_moving, score_select
    else:
        ball_3d.moving, ball_3d.select = _ORIG["moving"], _ORIG["select"]


def fit_window(mid, rows, w0, w1, t_ref, debug=None):
    import ball_3d, ball_events
    install()
    CTX["P"] = ball_3d.camera(ball_events.court_H(mid, t_ref))[0]
    CTX["mid"], CTX["w0"] = mid, float(w0)
    return ball_3d.fit_window(mid, rows, w0, w1, t_ref, debug)
