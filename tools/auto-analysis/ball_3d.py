"""3D ball flight from one camera.

1. camera(Hm): full camera matrix from the court homography. Assumptions:
   square pixels, principal point at the frame center, no lens distortion.
   The focal length comes from the two constraints on the first two
   columns of the homography (orthogonal, equal length).
2. fit_flight: a flight segment between two kinks is one ballistic path.
   Unknowns: position and velocity at the segment start (6 numbers).
   Start value: linear least squares with gravity only (each frame gives
   2 linear equations). Then a nonlinear fit with air drag.
   One camera is enough because gravity gives the scale.
Court axes: x right, y to the far side, z up, meters, origin at the net center.
"""
import os, sys
import numpy as np
import cv2
from scipy.optimize import least_squares
import lab
import ball_guard
from ball_tracks import link, moving
import ball_events
from ball_events import select, kinks, court_H, Scale

G = 9.81
DRAG = 0.5 * 1.2 * 0.55 * (np.pi * 0.0335 ** 2) / 0.0577     # 1/m: deceleration = DRAG * v^2
W, HGT = 1920, 1080


class NoCamera(ValueError):
    """A80: the court model gives no camera (no real focal length). Before, the SVD below stopped with "LinAlgError:
    SVD did not converge"; the callers now skip such a window with a warning (net_events.run_folder; ball_full
    catches the error of each chunk)."""


def camera(Hm, w=W, h=HGT):
    """Returns P (3x4, court meters -> px of the 1920-wide frame), f (px), camera center (m). A model with no camera:
    NoCamera."""
    Gm = np.linalg.inv(Hm)
    T = np.array([[1, 0, w / 2], [0, 1, h / 2], [0, 0, 1.0]])
    A = np.linalg.inv(T) @ Gm
    h1, h2, h3 = A[:, 0], A[:, 1], A[:, 2]
    a = np.array([h1[0] * h2[0] + h1[1] * h2[1], h1[0] ** 2 + h1[1] ** 2 - h2[0] ** 2 - h2[1] ** 2])
    b = np.array([-h1[2] * h2[2], h2[2] ** 2 - h1[2] ** 2])
    u = float(a @ b / (a @ a))
    f = 1.0 / np.sqrt(u) if u > 0 else float("nan")
    if not np.isfinite(f):
        raise NoCamera(f"the court model gives no camera (u = {u:.3g}, no real focal length)")
    Ki = np.diag([1 / f, 1 / f, 1.0])
    lam = 2.0 / (np.linalg.norm(Ki @ h1) + np.linalg.norm(Ki @ h2))
    r1, r2, t = lam * Ki @ h1, lam * Ki @ h2, lam * Ki @ h3
    if t[2] < 0:                                   # the court center must be in front of the camera
        r1, r2, t = -r1, -r2, -t
    U, _, Vt = np.linalg.svd(np.stack([r1, r2, np.cross(r1, r2)], 1))
    R = U @ Vt
    C = -R.T @ t
    if C[2] < 0:                                   # camera below the ground: mirror solution
        R[:, 2] = -R[:, 2]
        C = -R.T @ t
    P = T @ np.diag([f, f, 1.0]) @ np.concatenate([R, t[:, None]], 1)
    return P, f, C


# CAMERA_TIME: the fit of a window (30 s) uses one camera, the court model at t_ref. Where the phone moves, the finds of
# the later seconds are then up to 24 px beside that camera (Oksana: 17 % of the flights over 5 px). With 1, the finds
# move into the picture of the camera at t_ref before the fit, and the picture places of the result move back.
# On by default (held repair 1 of the manager, 2027-01-02; record: ws/ball-loop/cam/plan.md). 0 = the fit of before,
# bit for bit (controls O-00 and T-00 of S5).
CAMERA_TIME = os.environ.get("CAMERA_TIME", "1") == "1"


class Steady:
    """The movement of the camera in the picture, from the court models of the match. A phone that turns or zooms, and
    does not change its place, moves each point of the picture with the homography of the ground, at each height."""
    EDGE = 5.0                                     # s: a court model is exact from EDGE after its start to EDGE before its end

    def __init__(self, ws, t_ref):
        inv = np.linalg.inv(np.array(ball_events.window_at(ws, t_ref)["H"], np.float64))
        nodes = []
        for w in sorted(ws, key=lambda w: w["t0"]):
            M, e = inv @ np.array(w["H"], np.float64), min(self.EDGE, (w["t1"] - w["t0"]) / 2)
            nodes += [(w["t0"] + e, M)] if w["t0"] + e >= w["t1"] - e else [(w["t0"] + e, M), (w["t1"] - e, M)]
        self.t = np.array([t for t, _ in nodes])
        self.M = np.array([M for _, M in nodes])
        self.back = np.linalg.inv(self.M)

    def _move(self, M, t, xy):
        t, xy = np.asarray(t, np.float64), np.asarray(xy, np.float64).reshape(-1, 2)
        j = np.clip(np.searchsorted(self.t, t), 1, max(1, len(self.t) - 1))
        if len(self.t) < 2:
            i, j, a = np.zeros(len(xy), int), np.zeros(len(xy), int), np.zeros(len(xy))
        else:
            i = j - 1
            a = np.clip((t - self.t[i]) / np.maximum(self.t[j] - self.t[i], 1e-9), 0, 1)
        h = np.concatenate([xy, np.ones((len(xy), 1))], 1)
        p, q = np.einsum("nij,nj->ni", M[i], h), np.einsum("nij,nj->ni", M[j], h)
        return (1 - a)[:, None] * p[:, :2] / p[:, 2:] + a[:, None] * q[:, :2] / q[:, 2:]

    def to_ref(self, t, xy):
        """Places of the picture at the times t -> the picture of the camera at t_ref."""
        return self._move(self.M, t, xy)

    def to_picture(self, t, xy):
        """The way back (the error against to_ref is far below 1 px)."""
        return self._move(self.back, t, xy)


def steady(mid, t_ref):
    """The camera movement for a fit with the court model at t_ref, or None: no court track, or the switch is off."""
    p = os.path.join(lab.mdir(mid), ball_events.COURT_TRACK or "court_track.json")
    if not CAMERA_TIME or not os.path.exists(p):
        return None
    court_H(mid, t_ref)                            # reads the court models of the match
    return Steady(ball_events._TRACK[mid], t_ref) if ball_events._TRACK.get(mid) else None


def project(P, X):
    x = (P @ np.concatenate([X, np.ones((len(X), 1))], 1).T).T
    return x[:, :2] / x[:, 2:3]


def simulate(p0, v0, ts, drag=DRAG, dt=1 / 60):
    """Positions at the times ts (sorted, s). Midpoint steps with gravity and drag."""
    out, p, v, t = [], np.array(p0, float), np.array(v0, float), 0.0
    gz = np.array([0, 0, G])
    for tt in ts:
        while t < tt - 1e-9:
            h = min(dt, tt - t)
            a1 = -drag * np.sqrt(v @ v) * v - gz
            vm = v + 0.5 * h * a1
            a2 = -drag * np.sqrt(vm @ vm) * vm - gz
            p = p + h * vm
            v = v + h * a2
            t += h
        out.append(p.copy())
    return np.array(out)


def landing(p0, v0, tmax=3.0):
    """Follows the flight to the ground. Returns (x, y, t) of the landing (nan if none in tmax)
    and the height at the net plane y = 0 (nan if the flight does not cross it before the landing)."""
    ts = np.arange(0, tmax, 1 / 60)
    q = simulate(p0, v0, ts)
    net_z = float("nan")
    for i in range(1, len(q)):
        if np.isnan(net_z) and q[i - 1, 1] * q[i, 1] <= 0 and q[i - 1, 1] != q[i, 1]:
            w = q[i - 1, 1] / (q[i - 1, 1] - q[i, 1])
            net_z = float(q[i - 1, 2] + w * (q[i, 2] - q[i - 1, 2]))
        if q[i, 2] <= 0 < q[i - 1, 2]:
            w = q[i - 1, 2] / (q[i - 1, 2] - q[i, 2])
            x, y = q[i - 1, :2] + w * (q[i, :2] - q[i - 1, :2])
            return float(x), float(y), float(ts[i - 1] + w / 60), net_z
    return float("nan"), float("nan"), float("nan"), net_z


def fit_flight(P, ts, xy, anchors=(), init=None):
    """ts: times from the segment start (s), xy: px. anchors: list of (t, x, y, z): known ball
    positions (a bounce on the ground, from the homography). init: (p0, v0) to start the solver from (A89), else
    the linear gravity-only solution. Returns p0, v0, rms px."""
    rows, rhs = [], []
    for t, (x, y) in zip(ts, xy):
        for q, r in ((x, 0), (y, 1)):
            m = P[r] - q * P[2]                    # m . (X, 1) = 0
            rows.append(np.concatenate([m[:3], m[:3] * t]))
            rhs.append(-m[3] + m[2] * 0.5 * G * t * t)
    sol = np.linalg.lstsq(np.array(rows), np.array(rhs), rcond=None)[0]
    if init is not None:
        sol = np.concatenate([np.asarray(init[0], float), np.asarray(init[1], float)])
    at = sorted(set([0.0] + [float(a[0]) for a in anchors if a[0] >= 0]))
    t_all = np.array(sorted(set(list(ts) + at)))
    i_obs = np.searchsorted(t_all, ts)

    def res(q, full=True):
        if anchors and min(a[0] for a in anchors) < 0:       # an anchor before the segment start: go back in time
            raise ValueError("anchor before the segment start")
        X = simulate(q[:3], q[3:], t_all)
        e = (project(P, X[i_obs]) - xy).ravel()
        if not full or not anchors:
            return e
        ea = [ANCHOR_W * (X[np.searchsorted(t_all, a[0])] - np.array(a[1:4])) for a in anchors]
        return np.concatenate([e] + ea)
    r = least_squares(res, sol, loss="soft_l1", f_scale=3.0, max_nfev=25)
    e = res(r.x, False).reshape(-1, 2)
    return r.x[:3], r.x[3:], float(np.sqrt((e ** 2).sum(1).mean()))


ANCHOR_W = 25.0        # px of residual for 1 m of distance to an anchor


def lin_rms(P, ts, xy):
    """Fit error (px) of the fast gravity-only fit."""
    rows, rhs = [], []
    for t, (x, y) in zip(ts, xy):
        for q, r in ((x, 0), (y, 1)):
            m = P[r] - q * P[2]
            rows.append(np.concatenate([m[:3], m[:3] * t]))
            rhs.append(-m[3] + m[2] * 0.5 * G * t * t)
    sol = np.linalg.lstsq(np.array(rows), np.array(rhs), rcond=None)[0]
    X = sol[:3] + np.outer(ts, sol[3:]) - np.outer(0.5 * G * ts ** 2, [0, 0, 1])
    return float(np.sqrt(((project(P, X) - xy) ** 2).sum(1).mean()))


def more_kinks(path, kk, P, sc, bad=5.0, rounds=2):
    """A segment with a bad fit has a kink that the threshold did not find. This adds the
    strongest weak kink (threshold KINK / 3) of each bad segment."""
    for _ in range(rounds):
        cuts = [-1e9] + [k[0] for k in kk] + [1e9]
        add = []
        for a, b in zip(cuts[:-1], cuts[1:]):
            seg = path[(path[:, 0] > a + 1) & (path[:, 0] < b - 1)]
            if len(seg) < 24:
                continue
            if lin_rms(P, (seg[:, 0] - seg[0, 0]) / 60.0, seg[:, 1:3].astype(np.float64)) < bad:
                continue
            k2 = kinks(seg, sc, thr=2.0)
            k2 = k2[(k2[:, 0] > seg[0, 0] + 5) & (k2[:, 0] < seg[-1, 0] - 5)] if len(k2) else k2
            if len(k2):
                add.append(k2[np.argmax(np.hypot(k2[:, 3], k2[:, 4]))])
        if not add:
            break
        kk = np.concatenate([kk.reshape(-1, 10), np.array(add)])
        kk = kk[np.argsort(kk[:, 0])]
    return kk


# A184 (S5, E450): a flight across a hit or a bounce. A183 (E399) found 15 misses where one fitted flight goes across
# the event time: the image speed of a far ball changes little at a hit or a bounce, so no kink passes the limits of
# kinks() and more_kinks(). split_kinks: for each segment between two kinks, the best split into two ballistic fits
# (each part SPLIT_MIN_N samples or more). If the one fit has an rms of SPLIT_FLOOR px or more and the two fits
# together have SPLIT_RATIO of it or less, a kink goes at the first sample of the second part. Two rounds.
# Off by default (E450): in the label windows the test splits 259 segments and only 11 are at a labeled event; a normal
# flight with a fit error of 2 to 4 px (drag, camera) also fits better in two parts. The 3D speeds of the two free
# fits do not help (one camera: the two short fits are often 20 m or more apart), and the image kink and turn at the
# split are the same for true and false splits. Bench: on, 10 library checks broke; with the gates kink >= 1 and
# turn >= 40, +1 serve, +1 shot, +1 bounce, but bounce precision 85.2 to 83.9 % and net 80.0 to 78.6 %.
# FLIGHT_SPLIT=1: on (lab only).
FLIGHT_SPLIT = os.environ.get("FLIGHT_SPLIT", "0") == "1"
SPLIT_MIN_N, SPLIT_FLOOR, SPLIT_RATIO = 8, 2.0, 0.5
SPLIT_CANDS = 24       # split points of the coarse pass; then each sample near the best one
# Lab gates (E450): the image kink (local m/s, as kinks()) and the turn of the image direction (degrees) at the split
SPLIT_KINK_MIN = float(os.environ.get("FLIGHT_SPLIT_KINK", "0"))
SPLIT_TURN_MIN = float(os.environ.get("FLIGHT_SPLIT_TURN", "0"))


def _rms(P, s):
    return fit_flight(P, (s[:, 0] - s[0, 0]) / 60.0, s[:, 1:3].astype(np.float64))[2]


def _lin_rms(P, s):
    """lin_rms with numpy arrays (the fast gravity-only fit; the split scan calls it for each split point)."""
    t = (s[:, 0] - s[0, 0]) / 60.0
    xy = s[:, 1:3].astype(np.float64)
    m = P[None, :2, :] - xy[:, :, None] * P[None, 2:3, :]                       # n, 2, 4: m . (X, 1) = 0
    A = np.concatenate([m[:, :, :3], m[:, :, :3] * t[:, None, None]], 2).reshape(-1, 6)
    rhs = (-m[:, :, 3] + m[:, :, 2] * 0.5 * G * (t * t)[:, None]).ravel()
    sol = np.linalg.lstsq(A, rhs, rcond=None)[0]
    X = sol[:3] + np.outer(t, sol[3:]) - np.outer(0.5 * G * t ** 2, [0, 0, 1])
    return float(np.sqrt(((project(P, X) - xy) ** 2).sum(1).mean()))


BEST_STATE = {}       # the last best_split with two fits: vA (m/s at the end of the first fit), vB (start of the second), dP (m)


def best_split(P, seg):
    """(rms of the one fit, rms of the two fits, index of the first sample of the second part) or None. The one fit
    and the two fits are fit_flight (with drag); the split point is the best one of the fast fit (_lin_rms). With a
    one fit below SPLIT_FLOOR, the two fits are not made (two = one)."""
    n = len(seg)
    if n < 2 * SPLIT_MIN_N:
        return None
    one = _rms(P, seg)
    if one < SPLIT_FLOOR:
        BEST_STATE.clear()
        return one, one, n // 2

    def lin2(i):
        a, b = _lin_rms(P, seg[:i]), _lin_rms(P, seg[i:])
        return float(np.sqrt((a * a * i + b * b * (n - i)) / n))
    step = max(1, (n - 2 * SPLIT_MIN_N) // SPLIT_CANDS)
    r, i = min((lin2(i), i) for i in range(SPLIT_MIN_N, n - SPLIT_MIN_N + 1, step))
    if step > 1:
        r, i = min([(r, i)] + [(lin2(j), j) for j in range(max(SPLIT_MIN_N, i - step + 1), min(n - SPLIT_MIN_N, i + step - 1) + 1) if j != i])
    sa, sb = seg[:i], seg[i:]
    pa, va, a = fit_flight(P, (sa[:, 0] - sa[0, 0]) / 60.0, sa[:, 1:3].astype(np.float64))
    pb, vb, b = fit_flight(P, (sb[:, 0] - sb[0, 0]) / 60.0, sb[:, 1:3].astype(np.float64))
    tb = (sb[0, 0] - sa[0, 0]) / 60.0                       # the time of the split in the fit of the first part
    X = simulate(pa, va, [tb - 1 / 60, tb])
    BEST_STATE.update(vA=(X[1] - X[0]) * 60, vB=np.asarray(vb), dP=float(np.linalg.norm(X[1] - np.asarray(pb))))
    return one, float(np.sqrt((a * a * i + b * b * (n - i)) / n)), i


def kink_row(seg, i, sc):
    """A kink row as kinks() gives it (frame, x, y, dvx, dvy, vbx, vby, vax, vay, gap) at sample i of seg."""
    from ball_events import HALF
    f, x, y = seg[:, 0], seg[:, 1], seg[:, 2]
    ppm = sc.m(np.array([y[i]]))[0]
    b, a = np.arange(max(0, i - HALF), i), np.arange(i, min(len(seg), i + HALF))
    vel = lambda k: (np.polyfit(f[k], x[k], 1)[0] * 60 / ppm, np.polyfit(f[k], y[k], 1)[0] * 60 / ppm)
    vb, va = vel(b), vel(a)
    return np.array([f[i], x[i], y[i], va[0] - vb[0], va[1] - vb[1], *vb, *va, 0], np.float32)


def split_kinks(path, kk, P, sc, rounds=2, log=None):
    """A184: kk with the split kinks added. log: a list; each tested segment adds (f0, f1, one, two, frame, added)."""
    kk = kk.reshape(-1, 10)
    for _ in range(rounds):
        cuts = [-1e9] + [k[0] for k in kk] + [1e9]
        add = []
        for a, b in zip(cuts[:-1], cuts[1:]):
            seg = path[(path[:, 0] > a + 1) & (path[:, 0] < b - 1)]
            r = best_split(P, seg)
            if r is None:
                continue
            one, two, i = r
            ok = one >= SPLIT_FLOOR and two <= SPLIT_RATIO * one
            st = None
            if two < one:
                k = kink_row(seg, i, sc)
                st = dict(BEST_STATE, kink=float(np.hypot(k[3], k[4])), turn=float(np.degrees(abs(np.arctan2(
                    k[5] * k[8] - k[6] * k[7], k[5] * k[7] + k[6] * k[8])))))
                ok = ok and st["kink"] >= SPLIT_KINK_MIN and st["turn"] >= SPLIT_TURN_MIN
            if log is not None:
                log.append((float(seg[0, 0]), float(seg[-1, 0]), one, two, float(seg[i, 0]), ok, st))
            if ok:
                add.append(k)
        if not add:
            break
        kk = np.concatenate([kk, np.array(add)])
        kk = kk[np.argsort(kk[:, 0])]
    return kk


# A189 (S5, E452): a ball that lies still on the court takes the tracker. m001 point 67 (m1015 45:04 to 45:23): one track
# of 18.7 s holds a still ball at (1018, 757) px and some flight parts; select() keeps the longest track first, so the
# serve tracks at 45:19.8 to 45:21.8 lose their samples and the serve and its bounce are missed (E396: one 11.6 s flight).
# still_mask: a blob with STILL_N or more blobs within STILL_R px in the frames f - STILL_F to f + STILL_F (itself too)
# stands still; it goes before the linking. A flying ball moves more than STILL_R px in a few frames; a toss stays near
# its top for about 0.3 s, less than STILL_N frames. A second, wider rule (SLOW_R, SLOW_F, SLOW_N) removes a ball that
# rolls slowly to a stop: m1021 14:52 to 14:59 rolls 13 px/s; with only the first rule the mask cut its still end, and
# the rolling part passed moving() and took the tracker from the serve (library RC06). The second rule removes a blob
# slower than about 1.5 x SLOW_R px/s over 3 s; a far toss (10 px/m) stays within SLOW_R px for 1.1 s, 68 frames.
# STILL_MASK=0: the old way.
STILL_MASK = os.environ.get("STILL_MASK", "1") == "1"
STILL_R, STILL_F, STILL_N = 5.0, 45, 40       # px of the 1920 frame; frames of 1/60 s; blobs
SLOW_R, SLOW_F, SLOW_N = 16.0, 90, 80


def still_mask(rows):
    """rows: frame, x, y, score, peak. Returns a bool array: True = keep (the blob does not stand still)."""
    from scipy.spatial import cKDTree
    if len(rows) == 0:
        return np.ones(0, bool)
    keep = np.ones(len(rows), bool)
    for r, f, n in ((STILL_R, STILL_F, STILL_N), (SLOW_R, SLOW_F, SLOW_N)):
        q = np.column_stack([rows[:, 1] / r, rows[:, 2] / r, rows[:, 0] / f]).astype(np.float64)
        keep &= np.asarray(cKDTree(q).query_ball_point(q, r=1.0, p=np.inf, return_length=True)) < n
    return keep


SERVE_Y = 11.7        # m from the net: contact point of a serve (a little inside the baseline)
# E127: the second pass of flights() (the bounce anchor at the end of a segment) also keeps the serve start anchor
# of serve_prior. Before, the fit with only the bounce anchor put the start of 11 far serves of the lab starts back at
# 18 to 32 m from the net (no serve event). SERVE_PRIOR_KEEP=0 gives the old fit.
SERVE_PRIOR_KEEP = os.environ.get("SERVE_PRIOR_KEEP", "1") == "1"
# E150: a wider trigger. The free fit of a far serve can pass the plausibility test and still have the wrong depth
# (the start 2 to 10 m from the net, or slow). With SERVE_PRIOR_WIDE=1 the anchor is also tried when the free fit
# flies to the near end and does not start at the contact plane (|y0 - SERVE_Y| > 1.5 m). The gate and the checks
# of the anchored fit do not change. On by default after E151 (far serve events at the starts 170 to 197 of 291,
# the paired bench inside the noise). SERVE_PRIOR_WIDE=0 gives the old fit.
SERVE_PRIOR_WIDE = os.environ.get("SERVE_PRIOR_WIDE", "1") == "1"


# E152 (b): a flight can hold the falling toss and the serve (no kink between them: the toss falls slowly in the image).
# Then the anchored fit of the whole flight has an image residual over 5 px (m1020 p5 5.4 px, m1030 p127 5.8 px), but
# the part after the contact fits (2.1 and 0.9 px). With SERVE_PRIOR_SPLIT=1, when the anchored fit of the whole flight
# fails, serve_prior tries the part after each weak kink (threshold SPLIT_KINK) above the net row, from the last kink
# to the first, and keeps the first part that is a plausible serve. The flight then starts at that kink (f0, n).
# SPLIT_KINK 1.0: at threshold 2 (more_kinks) the contact of m1030 p127 has no kink; at 1.0 the kink is at the serve
# start (m1030 p127) or 0.1 s before the contact (m1020 p5). Off by default until the measure.
SERVE_PRIOR_SPLIT = os.environ.get("SERVE_PRIOR_SPLIT", "0") == "1"
SPLIT_KINK = 1.0


def _anchored_serve(P, seg):
    """The E10d anchored fit of seg with the start at the far serve contact zone, or None if it is not a plausible serve."""
    M, C = P[:, :3], -np.linalg.inv(P[:, :3]) @ P[:, 3]
    d = np.linalg.inv(M) @ np.array([seg[0, 1], seg[0, 2], 1.0])
    ts = (seg[:, 0] - seg[0, 0]) / 60.0
    best = None
    for yp in (SERVE_Y,):          # far end only. By eye (E10d): 6 of 6 new far candidates are real serves, 1 of 6 at the near end
        k = (yp - C[1]) / d[1]
        X = C + k * d
        if k <= 0 or not (1.8 <= X[2] <= 3.3) or abs(X[0]) > 5:
            continue
        try:
            q0, v0, rms = fit_flight(P, ts, seg[:, 1:3].astype(np.float64), [(0.0, X[0], yp, X[2])])
        except Exception:
            continue
        s2 = 3.6 * float(np.linalg.norm(v0))
        if rms < 5 and 45 < s2 < 240 and v0[1] * yp < 0 and abs(q0[1] - yp) < 1.5 and (best is None or rms < best[2]):
            best = (q0, v0, rms, (0.0, float(X[0]), yp, float(X[2])), ts)
    return best


def serve_prior(P, seg, fl, sc=None):
    """E10d. A serve that flies along the view direction has a weak depth: the free fit can put the
    start far behind the court. If the free fit is not plausible and the view ray of the first ball
    position passes the serve contact zone of the far end (plane y = SERVE_Y, height 1.8 to 3.3 m, |x| < 5 m),
    fit again with the start anchored there. Keeps the new fit only if it is a plausible serve.
    SERVE_PRIOR_WIDE (E150): also when the free fit is plausible but flies to the near end from another depth.
    SERVE_PRIOR_SPLIT (E152, needs sc = Scale of the court): also the part of the flight after a weak kink."""
    sp = 3.6 * float(np.linalg.norm(fl["v0"]))
    p0 = fl["p0"]
    if abs(p0[1]) <= 16 and sp <= 240 and -0.5 <= p0[2] <= 3.6 and fl["rms"] <= 5 and not np.isnan(sp)             and not (SERVE_PRIOR_WIDE and fl["v0"][1] < 0 and abs(p0[1] - SERVE_Y) > 1.5):
        return
    best = _anchored_serve(P, seg)
    if best is None and SERVE_PRIOR_SPLIT and sc is not None and len(seg) >= 16:
        net_row = float(project(P, np.array([[0.0, 0.0, 0.914]]))[0][1])
        k2 = kinks(seg, sc, thr=SPLIT_KINK)
        for kf in sorted((float(k[0]) for k in k2 if k[2] < net_row), reverse=True):
            sub = seg[seg[:, 0] >= kf]
            if len(sub) < 8 or kf <= seg[0, 0]:
                continue
            best = _anchored_serve(P, sub)
            if best is not None:
                fl.update(f0=float(sub[0, 0]), n=len(sub), split=1, dRow=float(sub[-1, 2] - sub[0, 2]))
                break
    if best:
        fl.update(p0=best[0], v0=best[1], rms=best[2], p1=simulate(best[0], best[1], [best[4][-1]])[0], prior=1, prior_at=best[3])


# A89 (S5, M2-I16): a near serve. A camera low behind the near end (the iPhone video IMG_0004: 3.3 m high, 8.5 m
# behind the baseline) sees a near serve fly along the view direction, so its depth is weak, as for a far serve in
# E10d. Point 25 (an ace at 1990.2 s): the free fit starts at y -14.6 (part 1, 0.13 s) and the next part at y -51 with
# 294 km/h; the chain uses neither (too short, too fast). The near rule needs a seen ball toss (a slow flight that goes
# up, its end at the near contact zone) just before the segment: the start is anchored at the toss point at the start
# time of the segment (or, if that is not in the contact zone, where the view ray of the first ball crosses the plane
# y = -SERVE_Y at a height of 1.8 to 3.3 m). Then the next parts join while the anchored fit of all parts is a plausible
# serve and the ball does not land before the end of a part. A near serve with a plausible free fit (start at the
# near contact zone) does not change. Fields: prior 2, prior_at, joined (count of parts). SERVE_PRIOR_NEAR=0 gives the
# fit of before.
SERVE_PRIOR_NEAR = os.environ.get("SERVE_PRIOR_NEAR", "1") == "1"
TOSS_GAP_F = 12        # frames (1/60 s) from the end of the toss to the start of the serve segment
JOIN_GAP_F = 9         # frames from the end of a serve part to the start of the next part


def is_toss(fl):
    """True when the free fit fl is a ball toss at the near end: slow along the court, going up, and its end
    (p1) at the near contact zone."""
    return (fl.get("prior", 0) == 0 and fl["rms"] < 5 and float(np.hypot(fl["v0"][0], fl["v0"][1])) < 3.0 and fl["v0"][2] > 2.0
            and abs(fl["p1"][0]) < 6 and abs(fl["p1"][1] + SERVE_Y) < 3.0 and 1.5 <= fl["p1"][2] <= 4.5)


def near_anchors(P, seg, toss):
    """The candidate contacts (tc, (0, x, y, z)) of a near serve segment after the toss flight. tc (s, 0 or less) is
    the contact time from the first sample of seg: each frame from the end of the toss to the first sample (lab
    m1020 1411.1 s: the first sample is 0.1 s after the contact). The contact is the toss position at tc if it is in
    the near contact zone (|x| < 5, |y + SERVE_Y| < 2, z 1.8 to 3.3 m). If no toss position is in the zone and the
    first sample is at most 4 frames after the toss: the point of the view ray of the first sample at y = -SERVE_Y
    (z 1.8 to 3.3 m, |x| < 5) at tc = 0."""
    out = []
    n_back = int(max(0.0, seg[0, 0] - toss["f1"]))
    for k in range(n_back + 1):
        tc = -k / 60.0
        X = simulate(np.asarray(toss["p0"], float), np.asarray(toss["v0"], float), [(seg[0, 0] - toss["f0"]) / 60.0 + tc])[0]
        if abs(X[0]) < 5 and abs(X[1] + SERVE_Y) < 2 and 1.8 <= X[2] <= 3.3:
            out.append((tc, (0.0, float(X[0]), float(X[1]), float(X[2]))))
    if out or n_back > 4:
        return out
    M, C = P[:, :3], -np.linalg.inv(P[:, :3]) @ P[:, 3]
    d = np.linalg.inv(M) @ np.array([seg[0, 1], seg[0, 2], 1.0])
    if abs(d[1]) < 1e-9:
        return []
    k = (-SERVE_Y - C[1]) / d[1]
    X = C + k * d
    if k <= 0 or not (1.8 <= X[2] <= 3.3) or abs(X[0]) > 5:
        return []
    return [(0.0, (0.0, float(X[0]), -SERVE_Y, float(X[2])))]


def state_at(q0, v0, t):
    """Position and velocity of the flight (q0, v0 at time 0) at time t >= 0 (simulate; the velocity by a central
    difference of 1/240 s)."""
    h = 1 / 240.0
    a, b, c = simulate(q0, v0, [max(0.0, t - h), t, t + h])
    return b, (c - a) / (t + h - max(0.0, t - h))


def near_fit(P, seg, cands, init=None):
    """The best fit of seg with the contact at one of cands ((tc, X) from near_anchors): (p0, v0, rms, ts, tc, X,
    q0, w0), p0 and v0 at the first sample, q0 and w0 at the contact, if it is a plausible near serve, else None.
    init: {tc: (q0, w0)} to start the solver from (the fit of the parts before, for a join)."""
    best = None
    for tc, X in cands:
        ts = (seg[:, 0] - seg[0, 0]) / 60.0
        try:
            q0, w0, rms = fit_flight(P, ts - tc, seg[:, 1:3].astype(np.float64), [X], (init or {}).get(tc))
        except Exception:
            continue
        sp = 3.6 * float(np.linalg.norm(w0))
        if rms < 5 and 45 < sp < 240 and w0[1] > 0 and abs(q0[1] - X[2]) < 1.5 and (best is None or rms < best[2]):
            p0, v0 = state_at(q0, w0, -tc) if tc < 0 else (q0, w0)
            best = (p0, v0, rms, ts, tc, X, q0, w0)
    return best


def near_serves(P, segs, out):
    """A89: the near serve rule (see SERVE_PRIOR_NEAR) on the free fits out of the segments segs (lists of the same
    length, changed in place: a joined part leaves both lists)."""
    i = 1
    while i < len(out):
        fl, prev = out[i], out[i - 1]
        a, b, seg = segs[i]
        if fl.get("prior") or prev["cut1"] != a or fl["f0"] - prev["f1"] > TOSS_GAP_F or not is_toss(prev):
            i += 1
            continue
        sp, p0 = 3.6 * float(np.linalg.norm(fl["v0"])), fl["p0"]
        if fl["rms"] < 5 and 45 < sp < 240 and fl["v0"][1] > 0 and abs(p0[1] + SERVE_Y) <= 1.5 and 1.8 <= p0[2] <= 3.3:
            i += 1                                   # the free fit is a near serve from the contact zone already
            continue
        cands = near_anchors(P, seg, prev)
        best = near_fit(P, seg, cands) if cands else None
        if best is None or best[2] > fl["rms"] * 1.5 + 1.0:
            i += 1
            continue
        p0, v0, rms, ts, tc, X, q0, w0 = best
        fl.update(p0=p0, v0=v0, rms=rms, p1=simulate(p0, v0, [ts[-1]])[0], prior=2, prior_at=(0.0, *map(float, p0)),
                  contact=(float(tc), *X[1:]), joined=1)
        while i + 1 < len(out):
            nxt = out[i + 1]
            if nxt["cut0"] != b or nxt["f0"] - fl["f1"] > JOIN_GAP_F or nxt["v0"][1] <= 0 or nxt.get("prior"):
                break
            both = np.concatenate([seg, segs[i + 1][2]])
            j = near_fit(P, both, [(tc, X)], {tc: (q0, w0)})
            if j is None:
                break
            lt = landing(j[6], j[7])[2]                  # from the contact
            if not (np.isfinite(lt) and (lt + tc) * 60.0 >= both[-1, 0] - both[0, 0] - 3):
                break                                # the ball lands before the end of the next part: not the same flight
            p0, v0, rms, ts, tc, X, q0, w0 = j
            seg = both
            fl.update(f1=float(seg[-1, 0]), n=len(seg), p0=p0, v0=v0, rms=rms, p1=simulate(p0, v0, [ts[-1]])[0], cut1=segs[i + 1][1],
                      dRow=float(seg[-1, 2] - seg[0, 2]), joined=fl["joined"] + 1, inner=fl.get("inner", []) + [b],
                      prior_at=(0.0, *map(float, p0)))
            b = segs[i + 1][1]
            segs[i] = (a, b, seg)
            del segs[i + 1], out[i + 1]
        i += 1


# A98 (S2, M2-I17): a far serve on a low camera. The camera of the iPhone video IMG_0004 is 3.3 m high and 20.2 m
# behind the net. The view ray of a ball at the far contact (plane y = SERVE_Y, 2.7 m high) is close to the ray of a
# ball 1.3 m high, so a serve sample after the contact has its ray at y = SERVE_Y under the contact zone and E10d
# (_anchored_serve) does not try the anchor. Point 69 (the first serve 3402.2 s, a fault): the free fits are y -16.1
# with 16 km/h and y 42.1 with 292 km/h, no serve event, so the rally has no fault. The rule: a far toss (a segment
# that goes up the image by TOSS_UP_PX or more, adjacent to the serve segment, at most FAR_TOSS_GAP_F frames before it)
# gives the contact point: the view ray of its last sample at y = SERVE_Y (z 1.8 to 3.3 m, |x| < 5 m). The contact
# time is each frame from the end of the toss to the first serve sample. The fit with the start anchored there must
# be a plausible far serve (rms < 5 px, 45 to 240 km/h, to the near end, the fitted contact at most CONTACT_DZ from the
# toss point in height) and the serve segment must go down the image.
# The 3D fit of a far toss is not used (it is weak on this camera), except that a fit of a near toss stops the rule. Fields: prior 3, prior_at, contact (tc, x, y, z;
# tc <= 0 s from the first sample). SERVE_PRIOR_FAR_TOSS=0 gives the fit of before.
SERVE_PRIOR_FAR_TOSS = os.environ.get("SERVE_PRIOR_FAR_TOSS", "1") == "1"
FAR_TOSS_GAP_F = 15    # frames (1/60 s): point 69 has 12 and 14
CONTACT_DZ = 0.5       # m: the anchor of fit_flight is soft; the fitted contact must stay this near the toss point
TOSS_UP_PX = 40.0      # the toss goes up the image (dRow <= -TOSS_UP_PX; point 69: -100 and -86)
SERVE_DOWN_PX = 10.0   # the serve goes down the image (serve_ball.DOWN_MIN_PX)


def far_toss_contact(P, toss_seg):
    """The contact point (x, y, z) of a far serve after the far toss segment toss_seg: the view ray of its last
    sample at y = SERVE_Y, if that is in the far contact zone (z 1.8 to 3.3 m, |x| < 5 m), else None."""
    M, C = P[:, :3], -np.linalg.inv(P[:, :3]) @ P[:, 3]
    d = np.linalg.inv(M) @ np.array([toss_seg[-1, 1], toss_seg[-1, 2], 1.0])
    if abs(d[1]) < 1e-9:
        return None
    k = (SERVE_Y - C[1]) / d[1]
    X = C + k * d
    if k <= 0 or not (1.8 <= X[2] <= 3.3) or abs(X[0]) > 5:
        return None
    return float(X[0]), SERVE_Y, float(X[2])


def far_fit(P, seg, X, n_back):
    """The best fit of the far serve segment seg with the start anchored at X at a contact time tc = -k / 60 s
    (k = 1 to n_back frames before the first sample): (p0, v0, rms, ts, tc, q0, w0), p0 and v0 at the first sample,
    q0 and w0 at the contact, if it is a plausible far serve, else None."""
    best = None
    ts = (seg[:, 0] - seg[0, 0]) / 60.0
    for k in range(1, n_back + 1):
        tc = -k / 60.0
        try:
            q0, w0, rms = fit_flight(P, ts - tc, seg[:, 1:3].astype(np.float64), [(0.0, *X)])
        except Exception:
            continue
        sp = 3.6 * float(np.linalg.norm(w0))
        if rms < 5 and 45 < sp < 240 and w0[1] < 0 and abs(q0[1] - SERVE_Y) < 1.5 and abs(q0[2] - X[2]) <= CONTACT_DZ \
                and (best is None or rms < best[2]):
            p0, v0 = state_at(q0, w0, -tc)
            best = (p0, v0, rms, ts, tc, q0, w0)
    return best


def near_toss(fl):
    """The fit fl is a toss above the near baseline area (as serve_ball.is_toss, near half). The far toss rule must
    not use it: its last sample can also have a ray in the far contact zone (copy run: 2060.86 s)."""
    p0 = fl["p0"]
    sp = 3.6 * float(np.linalg.norm(fl["v0"]))
    return fl["n"] >= 8 and fl["rms"] < 5 and -16 < p0[1] < -9 and 1.0 < p0[2] < 4.0 and abs(p0[0]) < 5.5 and sp < 30


def plausible_far_serve(fl):
    """The free fit fl is a far serve from the contact zone already (start |y - SERVE_Y| <= 1.5 m, 1.6 to 3.6 m high,
    45 to 240 km/h, to the near end)."""
    sp, p0 = 3.6 * float(np.linalg.norm(fl["v0"])), fl["p0"]
    return fl["rms"] < 5 and 45 < sp < 240 and fl["v0"][1] < 0 and abs(p0[1] - SERVE_Y) <= 1.5 and 1.6 <= p0[2] <= 3.6


def far_serves(P, segs, out):
    """A98: the far toss rule (see SERVE_PRIOR_FAR_TOSS) on the fits out of the segments segs (changed in place)."""
    for i in range(1, len(out)):
        fl, prev = out[i], out[i - 1]
        a, b, seg = segs[i]
        gap = fl["f0"] - prev["f1"]
        if fl.get("prior") or prev["cut1"] != a or not 0 < gap <= FAR_TOSS_GAP_F or prev["dRow"] > -TOSS_UP_PX \
                or fl["dRow"] < SERVE_DOWN_PX or plausible_far_serve(fl) or near_toss(prev):
            continue
        X = far_toss_contact(P, segs[i - 1][2])
        best = far_fit(P, seg, X, int(gap)) if X is not None else None
        if best is None:
            continue
        p0, v0, rms, ts, tc, q0, w0 = best
        fl.update(p0=p0, v0=v0, rms=rms, p1=simulate(p0, v0, [ts[-1]])[0], prior=3, prior_at=(0.0, *map(float, p0)),
                  contact=(float(tc), *map(float, q0)))


# E368 (S4, way b of the far serve; manager, gap-program.md "Far serve run 4"): the audio serve fit. A far segment that
# goes down the image and is not a plausible far serve (the fit of a far serve can have the wrong depth or speed) is
# fitted again with the start at the serve contact: y in PHYS_YC (at or behind the far baseline), height in PHYS_ZC,
# x from the ray of the first sample. The contact time comes from the audio: each hit of PHYS_AUDIO_DB or more (hits.npy
# of the audio stage) in the PHYS_HIT_S s before the first sample, minus the sound travel time from the far contact
# zone to the camera (measured lag 0.085 to 0.107 s on the 4 lab matches, predicted 0.093 to 0.097 s). The fit alone
# cannot fix the contact time (the rms is flat over 10 to 20 frames: events up to 0.3 s late). With no hit, the flight
# stays as it is. All grid points are one batched solve (fit_batch: the drag model and the soft_l1 loss of fit_flight,
# about 22 times faster than one fit_flight for each point). The best fit by rms that passes phys_ok replaces the flight
# (fields as A98: prior 3, contact, phys 1). Not on a segment just before a serve fit (the toss fall: run 3).
# Lab (E367, fragments of 4 matches): serve 94/127, precision 88.7 %, fault right 55 (base 89/127, 88.1 %, 53).
SERVE_PHYS = True
PHYS_YC, PHYS_ZC, PHYS_KMH = (11.4, 11.9, 12.4), (2.3, 2.7, 3.1), (60.0, 230.0)
PHYS_AUDIO_DB, PHYS_HIT_S, PHYS_SOUND, PHYS_NEXT_F = 9.0, 0.7, 343.0, 10
PHYS_CTX = {}                    # mid and w0 of the window of now (fit_window)
_PHYS_HITS = {}


def phys_ok(q0, w0, rms, yc):
    """The serve test of a physics fit: rms < 5 px, PHYS_KMH, to the near end, the contact near the anchor, a serve
    height, the landing in the near half. The landing (x, y, t) or None."""
    sp = 3.6 * float(np.linalg.norm(w0))
    if not (rms < 5 and PHYS_KMH[0] < sp < PHYS_KMH[1] and w0[1] < 0 and abs(q0[1] - yc) < 1.0 and 2.0 <= q0[2] <= 3.4):
        return None
    lx, ly, lt, _ = landing(q0, w0)
    return (lx, ly, lt) if -10.0 < ly < 1.0 and abs(lx) < 6 else None


def sim_batch(Q, nf, drag=DRAG, dt=1 / 60):
    """simulate for K flights at once: Q (K, 6) = p0, v0 at frame 0; the positions at the frames 0..nf (K, nf + 1, 3).
    The same midpoint steps as simulate (one step for each frame)."""
    p, v = Q[:, :3].copy(), Q[:, 3:].copy()
    gz = np.array([0, 0, G])
    out = np.empty((len(Q), nf + 1, 3))
    out[:, 0] = p
    for i in range(1, nf + 1):
        a1 = -drag * np.linalg.norm(v, axis=1)[:, None] * v - gz
        vm = v + 0.5 * dt * a1
        a2 = -drag * np.linalg.norm(vm, axis=1)[:, None] * vm - gz
        p = p + dt * vm
        v = v + dt * a2
        out[:, i] = p
    return out


def fit_batch(P, fr, xy, anchors, init, iters=12):
    """fit_flight for K anchored fits of the same samples at once: Levenberg-Marquardt with a finite-difference
    Jacobian, soft_l1 (f_scale 3 px) as weights on all rows (also the anchor rows, as least_squares). fr (K, N): the
    frame of each sample after the anchor time (int), anchors (K, 3): the position at frame 0, init (K, 6). Returns q
    (K, 6) at frame 0 and the image rms (K)."""
    K, N = fr.shape
    nf = int(fr.max())

    def res(Q):
        r = len(Q) // K
        X = sim_batch(Q, nf)[np.arange(len(Q))[:, None], np.tile(fr, (r, 1))]
        h = X @ P[:, :3].T + P[:, 3]
        return (h[..., :2] / h[..., 2:3] - xy[None]).reshape(len(Q), -1), ANCHOR_W * (Q[:, :3] - np.tile(anchors, (r, 1)))
    wt = lambda e: 1.0 / np.sqrt(1.0 + (e / 3.0) ** 2)
    eps = np.array([1e-4] * 3 + [1e-3] * 3)
    q, lam = init.astype(float).copy(), np.full(K, 1e-2)
    e, ea = res(q)
    for _ in range(iters):
        w, wa = wt(e), wt(ea)
        cost = (w * e * e).sum(1) + (wa * ea * ea).sum(1)
        E, EA = res(np.concatenate([q] + [q + eps[j] * np.eye(6)[j] for j in range(6)]))
        J = np.stack([(E[(j + 1) * K:(j + 2) * K] - E[:K]) / eps[j] for j in range(6)], 2)
        JA = np.stack([(EA[(j + 1) * K:(j + 2) * K] - EA[:K]) / eps[j] for j in range(6)], 2)
        H = np.einsum("kni,kn,knj->kij", J, w, J) + np.einsum("kni,kn,knj->kij", JA, wa, JA)
        g = np.einsum("kni,kn->ki", J, w * E[:K]) + np.einsum("kni,kn->ki", JA, wa * EA[:K])
        Hd = H + lam[:, None, None] * (np.eye(6) * np.diagonal(H, 0, 1, 2)[:, None, :] + 1e-9 * np.eye(6))
        qn = q - np.linalg.solve(Hd, g[..., None])[..., 0]
        en, ean = res(qn)
        better = (wt(en) * en * en).sum(1) + (wt(ean) * ean * ean).sum(1) < cost
        q[better], e[better], ea[better] = qn[better], en[better], ean[better]
        lam = np.where(better, lam * 0.3, lam * 10.0)
    return q, np.sqrt((e.reshape(K, N, 2) ** 2).sum(2).mean(1))


def free_init(P, xy, fr):
    """The init of fit_flight for each row of fr (K, N frames after the anchor time): the free gravity-only linear fit."""
    m = np.stack([P[0][None, :] - xy[:, :1] * P[2][None, :], P[1][None, :] - xy[:, 1:] * P[2][None, :]], 1).reshape(-1, 4)
    out = []
    for f in fr:
        t = np.repeat(f / 60.0, 2)
        A = np.concatenate([m[:, :3], m[:, :3] * t[:, None]], 1)
        out.append(np.linalg.lstsq(A, -m[:, 3] + m[:, 2] * 0.5 * G * t * t, rcond=None)[0])
    return np.array(out)


def phys_hits(mid):
    """The audio hit times (s) of match mid with an onset of PHYS_AUDIO_DB or more (hits.npy in lab.mdir), sorted."""
    p = os.path.join(lab.mdir(mid), "hits.npy")
    if (mid, p) not in _PHYS_HITS:
        h = np.load(p) if os.path.exists(p) else np.zeros((0, 2))
        _PHYS_HITS[(mid, p)] = np.sort(h[h[:, 1] >= PHYS_AUDIO_DB, 0]) if len(h) else np.zeros(0)
    return _PHYS_HITS[(mid, p)]


def phys_contacts(P, seg):
    """The contact frames before the first sample of seg from the audio (see E368), the last hit first. Empty with no
    hit, no hits.npy or no window context."""
    if "mid" not in PHYS_CTX:
        return []
    C = -np.linalg.inv(P[:, :3]) @ P[:, 3]
    lag = float(np.linalg.norm(C - np.array([0.0, PHYS_YC[1], PHYS_ZC[1]]))) / PHYS_SOUND
    t0 = PHYS_CTX["w0"] + float(seg[0, 0]) / 60.0
    hc = phys_hits(PHYS_CTX["mid"]) - lag
    k = hc[(hc >= t0 - PHYS_HIT_S) & (hc <= t0 + 0.02)]
    return [max(0, int(round((t0 - float(h)) * 60.0))) for h in k[::-1]]


def phys_fit(P, seg, tcfs):
    """The audio serve fit of seg: the grid PHYS_YC x tcfs (contact frames) x PHYS_ZC in one fit_batch; the best fit by
    rms that passes phys_ok, as (p0, v0, rms, ts, tc, q0, w0) like far_fit, or None."""
    M, C = P[:, :3], -np.linalg.inv(P[:, :3]) @ P[:, 3]
    d = np.linalg.inv(M) @ np.array([seg[0, 1], seg[0, 2], 1.0])
    xy = seg[:, 1:3].astype(np.float64)
    f = (seg[:, 0] - seg[0, 0]).astype(int)
    grid = []
    for yc in PHYS_YC:
        k = (yc - C[1]) / d[1]
        x = float((C + k * d)[0]) if k > 0 else 99.0
        if k > 0 and abs(x) <= 6:
            grid += [(x, yc, tcf, zc) for tcf in tcfs for zc in PHYS_ZC]
    if not grid:
        return None
    g = np.array(grid, float)
    fr = f[None, :] + g[:, 2:3].astype(int)
    q, rms = fit_batch(P, fr, xy, g[:, [0, 1, 3]], free_init(P, xy, fr))
    for i in np.argsort(rms):
        if rms[i] >= 5:
            break
        if phys_ok(q[i, :3], q[i, 3:], rms[i], g[i, 1]) is not None:
            tc = -g[i, 2] / 60.0
            p0, v0 = state_at(q[i, :3], q[i, 3:], -tc)
            return p0, v0, float(rms[i]), f / 60.0, tc, q[i, :3], q[i, 3:]
    return None


def phys_serves(P, segs, out):
    """E368: the audio serve fit on the fits out of the segments segs (changed in place)."""
    for i, ((a, b, seg), fl) in enumerate(zip(segs, out)):
        if plausible_far_serve(fl) or fl["dRow"] < SERVE_DOWN_PX or near_toss(fl):
            continue
        nxt = out[i + 1] if i + 1 < len(out) else None
        if nxt is not None and nxt["f0"] - fl["f1"] <= PHYS_NEXT_F and (nxt.get("prior") or plausible_far_serve(nxt)):
            continue                                     # the toss fall just before a serve fit
        tcfs = phys_contacts(P, seg)
        best = phys_fit(P, seg, tcfs) if tcfs else None
        if best is None:
            continue
        p0, v0, rms, ts, tc, q0, w0 = best
        fl.update(p0=p0, v0=v0, rms=rms, p1=simulate(p0, v0, [ts[-1]])[0], prior=3, phys=1, prior_at=(0.0, *map(float, p0)),
                  contact=(float(tc), *map(float, q0)))


def event_kinks(kk, fls):
    """A89: the kinks for the events (ball_bounce.events): without the kinks inside a joined near serve ("inner" of a
    flight), because the ball is in the air there by the fit (else the test can call that kink a bounce)."""
    inner = {float(c) for f in fls for c in f.get("inner", ())}
    return kk[np.array([float(k[0]) not in inner for k in kk], bool)] if inner else kk


# Ball round 1 (2026-12-30), off by default: with FLIGHT_NEAR=5, a segment of 5 to 7 finds at most 12 pictures (0.2 s) from a
# segment of 8 finds or more gets a fit too.
FLIGHT_NEAR = int(os.environ.get("FLIGHT_NEAR", "0"))
# Ball round 2 (2026-12-30), off by default: FLIGHT_GUARD=1 rejects loose balls and rackets (ball_guard.py).
GUARD = os.environ.get("FLIGHT_GUARD", "0") == "1"


def flights(path, kk, P, Hm=None, min_pts=8, free=None):
    """Splits the path at the kinks and fits each segment. Returns a list of dicts.
    With Hm (second pass): a kink that is a bounce gives an anchor on the ground for the
    segment after it (start) and a target for the segment before it (end).
    free: a list. The function adds a copy of the free fits (before the second pass) to it (E17d)."""
    cuts = [-1e9] + [k[0] for k in kk] + [1e9]
    segs, small = [], []
    for a, b in zip(cuts[:-1], cuts[1:]):
        seg = path[(path[:, 0] > a + 1) & (path[:, 0] < b - 1)]
        if len(seg) >= min_pts:
            segs.append((a, b, seg))
        elif FLIGHT_NEAR and len(seg) >= FLIGHT_NEAR:
            small.append((a, b, seg))
    if small and segs:                                   # ball round 1: a short segment next to a flight is a flight too
        near = [(s[2][0, 0], s[2][-1, 0]) for s in segs]
        segs += [s for s in small if any(0 < s[2][0, 0] - z <= 12 or 0 < a0 - s[2][-1, 0] <= 12 for a0, z in near)]
        segs.sort(key=lambda s: s[2][0, 0])
    out = []
    for a, b, seg in segs:
        ts = (seg[:, 0] - seg[0, 0]) / 60.0
        p0, v0, rms = fit_flight(P, ts, seg[:, 1:3].astype(np.float64))
        end = simulate(p0, v0, [ts[-1]])[0]
        out.append({"f0": float(seg[0, 0]), "f1": float(seg[-1, 0]), "n": len(seg), "p0": p0, "v0": v0, "p1": end, "rms": rms,
                    "cut0": a, "cut1": b, "anchored": 0, "dRow": float(seg[-1, 2] - seg[0, 2])})
    for (a, b, seg), fl in zip(segs, out):               # E10d: serve flights with a degenerate free fit
        serve_prior(P, seg, fl, Scale(Hm) if Hm is not None else None)
    if SERVE_PRIOR_NEAR:                                 # A89
        near_serves(P, segs, out)
    if SERVE_PRIOR_FAR_TOSS:                             # A98
        far_serves(P, segs, out)
    if SERVE_PHYS:                                       # E368
        phys_serves(P, segs, out)
    if free is not None:
        import copy
        free.extend(copy.deepcopy(out))
    if Hm is None:
        return out
    kpos = {float(k[0]): cv2.perspectiveTransform(np.array([[k[1:3]]], np.float64), Hm)[0, 0] for k in kk}
    for i, ((a, b, seg), fl) in enumerate(zip(segs, out)):
        anchors = []
        nxt = out[i + 1] if i + 1 < len(out) and out[i + 1]["cut0"] == b else None
        # bounce at the end of this segment: this flight comes down near the ground, the next goes up, same direction
        if nxt is not None and b in kpos and fl["p1"][2] < 1.0 and nxt["v0"][2] > 0 and nxt["p0"][2] < 1.0                 and fl["v0"][1] * nxt["v0"][1] > 0:
            g = kpos[b]
            if abs(g[0]) < 12 and abs(g[1]) < 22:
                anchors.append(((b - seg[0, 0]) / 60.0, g[0], g[1], 0.0))
        if not anchors:
            continue
        if fl.get("split"):                          # E152 (b): the flight starts at its kink
            seg = seg[seg[:, 0] >= fl["f0"]]
            anchors = [((b - seg[0, 0]) / 60.0,) + tuple(x[1:]) for x in anchors]
        if SERVE_PRIOR_KEEP and fl.get("prior_at"):
            anchors.insert(0, fl["prior_at"])
        ts = (seg[:, 0] - seg[0, 0]) / 60.0
        p0, v0, rms = fit_flight(P, ts, seg[:, 1:3].astype(np.float64), anchors)
        if rms < fl["rms"] * 1.5 + 1.0:
            fl.update(p0=p0, v0=v0, rms=rms, p1=simulate(p0, v0, [ts[-1]])[0], anchored=1,
                      bounce=[float(anchors[0][1]), float(anchors[0][2])])
    return out


SPLIT_LOG = None      # A184: a list to collect the split tests of fit_window (lab scripts)
EVENTS = True         # E17d: also the events (ball_bounce.py) and, for each flight, the fit that ends at its bounce event (evFit). The old fields do not change


def fit_window(mid, rows, w0, w1, t_ref, debug=None):
    """Blobs of one window (rows: frame, x, y, score, peak; frame 0 = w0) -> dict with flights,
    kinks, events, coverage. t_ref: time for the court model.
    Flight fields: t0, t1 (first and last detection), n, rms, p0, v0 (state at t0), p1 (position at t1),
    land, landT (the landing of the fit), netZ, anchored (1 = the fit has a soft anchor at a kink on the
    ground), bounce, prior. These fields are the same with and without EVENTS.
    With EVENTS (E17d): ev0, ev1 (index of the event at the start and at the end, or None), bounceEv (= ev1
    if that event is a bounce, else None), landSigma (m, 1-sigma error of the bounce event or of the
    extrapolated landing of evFit, or None), evFit (the fit of ball_bounce.py: p0, v0 at t0, rms, anchored:
    1 = the fit ends on the ground at the bounce event, 2 = the fit starts on the ground at a bounce event,
    0 = free; land, landT: the bounce event, or the landing of this fit).
    Event fields: t, kind ("bounce", "hit", "other", "end"), px (x, y of the ball center), court (x, y in m
    for a bounce and for a usable extrapolated landing, else None), src ("vertex" = the two paths meet,
    "kink" = the pixel of the kink sample, "fit" = extrapolation), conf (1-sigma error of court in m, or
    None), and for "end": tLast (the last detection of the flight)."""
    PHYS_CTX.update(mid=mid, w0=float(w0))               # E368: the window of the audio serve fit
    Hm = court_H(mid, t_ref)
    P, f, C = camera(Hm)
    cam = steady(mid, t_ref)
    if cam is not None:                                  # CAMERA_TIME
        rows = np.array(rows, np.float64)
        rows[:, 1:3] = cam.to_ref(w0 + rows[:, 0] / 60, rows[:, 1:3])
    if STILL_MASK:                                       # A189
        rows = rows[still_mask(rows)]
    for turn in range(ball_guard.ROUNDS if GUARD else 1):
        path = select(moving(link(rows)))
        kk = more_kinks(path, kinks(path, Scale(Hm)), P, Scale(Hm))
        if FLIGHT_SPLIT:                                 # A184
            kk = split_kinks(path, kk, P, Scale(Hm), log=SPLIT_LOG)
        free = [] if EVENTS else None
        raw = flights(path, kk, P, Hm, free=free)
        marks = ball_guard.judge(raw, P) if GUARD else []
        if not any(marks) or turn == ball_guard.ROUNDS - 1:
            break
        rows = ball_guard.drop(rows, path, raw, marks)   # ball round 2: the path again, without the rejected finds
    evs = []
    if EVENTS:
        import ball_bounce
        evs = ball_bounce.events(path, event_kinks(kk, free), free, P, Hm, debug)
    fls = []
    for i, fl in enumerate(raw):
        lx, ly, lt, nz = landing(fl["p0"], fl["v0"])
        land_t = w0 + fl["f0"] / 60 + lt
        o = {"t0": w0 + fl["f0"] / 60, "t1": w0 + fl["f1"] / 60, "n": fl["n"], "rms": fl["rms"],
             "p0": np.asarray(fl["p0"]).tolist(), "v0": np.asarray(fl["v0"]).tolist(), "p1": np.asarray(fl["p1"]).tolist(),
             "land": [lx, ly], "landT": land_t, "netZ": nz,
             "anchored": fl["anchored"], "bounce": fl.get("bounce"), "prior": fl.get("prior", 0),
             "dRow": fl.get("dRow")}     # E153: image row of the last blob - row of the first (px, 1920 wide; > 0 = down)
        if fl.get("joined", 0) > 1:
            o["joined"] = fl["joined"]                    # A89: a near serve of this many parts
        if fl.get("prior") == 3:
            o["contact"] = [w0 + (fl["f0"] / 60 + fl["contact"][0])] + list(fl["contact"][1:])   # A98: time (s), x, y, z
        if EVENTS:
            fe = free[i]
            e1 = evs[fe["e1"]] if fe["e1"] is not None else None
            ex, ey, et, _ = landing(fe["p0"], fe["v0"])
            fit = {"p0": np.asarray(fe["p0"]).tolist(), "v0": np.asarray(fe["v0"]).tolist(), "rms": fe["rms"], "anchored": fe["anchored"],
                   "land": [ex, ey], "landT": w0 + fe["f0"] / 60 + et}
            if fe.get("bounce_f") is not None:
                fit.update(land=fe["bounce"], landT=w0 + fe["bounce_f"] / 60)
            o.update(ev0=fe["e0"], ev1=fe["e1"], bounceEv=fe["e1"] if e1 and e1["kind"] == "bounce" else None,
                     landSigma=e1["conf"] if e1 and e1["kind"] in ("end", "bounce") else None, evFit=fit)
        fls.append(o)
    cov = len(np.unique(path[:, 0])) / max(1.0, (w1 - w0) * 60)
    kc = cv2.perspectiveTransform(kk[:, 1:3].astype(np.float64).reshape(1, -1, 2), Hm)[0] if len(kk) else np.zeros((0, 2))
    kinks_out = [[w0 + k[0] / 60, float(k[1]), float(k[2]), float(c[0]), float(c[1]), int(k[9])] for k, c in zip(kk, kc)]   # t, px x, px y, court x, court y (true only for a ball on the ground), gap
    ev_out, ev_map = [], {}
    for i, e in enumerate(evs):
        if e["kind"] == "gap":                              # a long gap between two tracks is not an event
            continue
        ev_map[i] = len(ev_out)
        o = {"t": w0 + e["f"] / 60, "kind": e["kind"], "px": [round(e["px"][0], 1), round(e["px"][1], 1)], "court": e["court"],
             "src": e["src"], "conf": e["conf"]}
        if e["kind"] == "end":
            o["tLast"] = w0 + e["f_last"] / 60
        if e.get("by_landing"):
            o["byLanding"] = True                           # E40: a bounce from the landing of the flight before it
        ev_out.append(o)
    for o in fls:
        for key in ("ev0", "ev1", "bounceEv"):
            if o.get(key) is not None:
                o[key] = ev_map.get(o[key])
    last = path[-1] if len(path) else None
    res = {"coverage": cov, "kinks": kinks_out, "flights": fls, "events": ev_out,
            "lastSeen": None if last is None else [w0 + float(last[0]) / 60, float(last[1]), float(last[2])]}
    if cam is not None:                                  # CAMERA_TIME: the picture places go back to the picture of their time
        for e in ev_out:
            e["px"] = cam.to_picture([e["t"]], e["px"])[0].round(1).tolist()
        for k in kinks_out:
            k[1:3] = cam.to_picture([k[0]], k[1:3])[0].tolist()
        if res["lastSeen"]:
            res["lastSeen"][1:] = cam.to_picture([res["lastSeen"][0]], res["lastSeen"][1:])[0].tolist()
        for o in fls:
            o["camT"] = float(t_ref)                     # the camera of p0 and v0, for the curve in the overlay
    return res


def run_points(mid, scale="0.35", out=None):
    """All marked points. Reads ballpts_s<scale>.npy, writes flights_s<scale>.json:
    for each point a list of flights. Times are in seconds of the video.
    scale may carry a weights tag, for example "0.35_e15b_a". out: another tag for the output file
    (flights_s<out>.json; BALL_TAG=<out> makes the other scripts read it)."""
    import json, time
    from ball_wasb import PRE, POST
    d = np.load(os.path.join(lab.mdir(mid), f"ballpts_s{scale}.npy"))
    pts, res, t0 = lab.gt_points(mid), [], time.time()
    for i, (a, b, _) in enumerate(pts):
        w0 = max(0.0, a - PRE)
        r = fit_window(mid, d[d[:, 0] == i, 1:], w0, b + POST, a)
        r.update(start=a, end=b)
        res.append(r)
    json.dump(res, open(os.path.join(lab.mdir(mid), f"flights_s{out or scale}.json"), "w"), default=float)
    print(f"{mid}: {len(pts)} points, flights {sum(len(o['flights']) for o in res)}, mean coverage "
          f"{np.mean([o['coverage'] for o in res]):.2f}, {time.time() - t0:.0f} s", flush=True)


def run_pre(mid, scale="0.35"):
    """The windows before the marked points (ball_wasb.py pre). Writes preflights_s<scale>.json."""
    import json, time
    from ball_wasb import pre_windows
    p = os.path.join(lab.mdir(mid), f"ballpre_s{scale}.npy")
    d = np.load(p)
    out, t0 = [], time.time()
    for i, (w0, w1) in enumerate(pre_windows(mid)):
        r = fit_window(mid, d[d[:, 0] == i, 1:], w0, w1, w1)
        r.update(w0=w0, w1=w1)
        out.append(r)
    json.dump(out, open(os.path.join(lab.mdir(mid), f"preflights_s{scale}.json"), "w"), default=float)
    print(f"{mid}: {len(out)} pre-windows, flights {sum(len(o['flights']) for o in out)}, {time.time() - t0:.0f} s", flush=True)


if __name__ == "__main__":
    if len(sys.argv) > 2 and sys.argv[2] in ("points", "pre"):
        (run_points if sys.argv[2] == "points" else run_pre)(sys.argv[1], *(sys.argv[3:5] if sys.argv[2] == "points" else sys.argv[3:4]))
        sys.exit()
    # test on one window file: python ball_3d.py <match> <start> <dur> <tag>
    mid, start, dur, tag = sys.argv[1], float(sys.argv[2]), float(sys.argv[3]), sys.argv[4]
    Hm = court_H(mid, start)
    P, f, C = camera(Hm)
    print(f"{mid}: focal {f:.0f} px, camera at x {C[0]:.1f} y {C[1]:.1f} z {C[2]:.2f} m")
    d = np.load(os.path.join(lab.mdir(mid), f"wasb_{int(start)}_{int(dur)}_{tag}.npy"))
    path = select(moving(link(d)))
    kk = more_kinks(path, kinks(path, Scale(Hm)), P, Scale(Hm))
    for fl in flights(path, kk, P, Hm):
        p0, v0, p1 = fl["p0"], fl["v0"], fl["p1"]
        print(f"t {start + fl['f0'] / 60:7.2f}-{start + fl['f1'] / 60:7.2f} n {fl['n']:3d} rms {fl['rms']:4.1f} px | start ({p0[0]:5.1f},{p0[1]:6.1f},{p0[2]:5.2f})"
              f" end ({p1[0]:5.1f},{p1[1]:6.1f},{p1[2]:5.2f}) | speed {np.linalg.norm(v0) * 3.6:5.0f} km/h vy {v0[1]:6.1f} {'bounce (%.1f, %.1f)' % tuple(fl['bounce']) if fl['anchored'] else ''}")
