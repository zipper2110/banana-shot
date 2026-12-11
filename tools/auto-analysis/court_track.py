"""Court model over time. The camera can move during a match (a bump, a new
position after a break). This script fits the court again each 60 s.

Start: <match>/court.json (court_fit.py, fitted at the middle of the
match). If that file does not exist, court_auto.detect finds the court at
the middle. The fit goes forward and backward in time. Each window starts
from the fit of its neighbor window. If the chamfer cost stays high, the
script also tries shifted starts. If that also fails (a large camera move),
court_auto.detect finds the court again in that window.
E55 (G15): a camera that moves all the time (a hand or a loose mount) moves
the court lines by 20 to 100 px between the pictures of a median, and the
median blurs the thin lines: no start model. Then the start comes from one
picture, and each window uses one picture too ("onePicture" in each window).
A video whose median gives a start model does not change.
A model must always be valid (court_auto.valid_H: the full court quad is
convex and not folded). A window with no trusted model gets ok = False and
keeps the model of its neighbor.
Each window model gets a check: court_auto.polish fits it to the bright
thin pixels near the model lines. "cost" = that check cost in px (a clear
court: under 0.5; a wrong model: mostly over 1.3; a faint court: 1-3).
Output: <match>/court_track.json: list of {t0, t1, H, cost, ok, corners},
and <labRoot>/court/<match>_track.jpg (8 frames with the model in red).
Usage: python court_track.py [match id ...]
"""
import json, os, sys, time, collections
import numpy as np
import cv2
from scipy.optimize import minimize
import lab
from court_fit import SW, DW, BL, SL, line_mask
import court_auto

STEP, CAP = 60, 14.0
COURT4 = np.array([(-SW, -SL), (SW, -SL), (-SW, SL), (SW, SL)], np.float32)   # service-line corners: always in the frame
SEGS = [((-DW, -BL), (DW, -BL)), ((-DW, BL), (DW, BL)), ((-DW, -BL), (-DW, BL)), ((DW, -BL), (DW, BL)),
        ((-SW, -BL), (-SW, BL)), ((SW, -BL), (SW, BL)), ((-SW, -SL), (SW, -SL)), ((-SW, SL), (SW, SL)),
        ((0, -SL), (0, SL))]
SAMPLES = np.concatenate([np.linspace(a, b, 80) for a, b in SEGS]).astype(np.float32)


def window_frame(mid, t0, n, one=False):
    """Median of 7 keyframes of the window: removes the players. one (E55): only the middle picture of the 7, for a
    camera that moves."""
    kf = lab.kf_of_second(lab.mdir(mid))
    if one:
        return cv2.imread(lab.kf_file(lab.mdir(mid), min(n - 1, t0 + 4 + 3 * 8), kf))
    ims = []
    for k in range(7):
        s = min(n - 1, t0 + 4 + k * 8)
        im = cv2.imread(lab.kf_file(lab.mdir(mid), s, kf))
        if im is not None:
            ims.append(im)
    return np.median(np.stack(ims), 0).astype(np.uint8)


def track_mask(img):
    """Line mask that also works in a dark frame."""
    g = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
    th = cv2.morphologyEx(g, cv2.MORPH_TOPHAT, cv2.getStructuringElement(cv2.MORPH_RECT, (17, 17)))
    return th > max(8, np.percentile(th, 95.5))


def to_H(c):
    return cv2.getPerspectiveTransform(np.asarray(c, np.float32).reshape(4, 2), COURT4)


def valid(c):
    """The 4 points must make a convex quad in the start orientation (near
    points below far points, left points left of right points), and the
    full court quad must also be valid: not folded, not degenerate."""
    nl, nr, fl, fr = c.reshape(4, 2)
    if not (nl[0] < nr[0] and fl[0] < fr[0] and nl[1] > fl[1] + 10 and nr[1] > fr[1] + 10 and (nr[0] - nl[0]) > (fr[0] - fl[0])):
        return False
    return court_auto.valid_H(to_H(c))


def make_cost(mask, anchor, cap=CAP, limit=120):
    """Chamfer cost. Limits against a collapse of the model: the points
    stay within "limit" px of "anchor", the quad stays valid, and the
    visible part of the model must not shrink much."""
    dt = cv2.distanceTransform((~mask).astype(np.uint8), cv2.DIST_L2, 3)
    hh, ww = mask.shape
    Ha = cv2.getPerspectiveTransform(anchor.astype(np.float32), COURT4)
    a_pts = cv2.perspectiveTransform(SAMPLES[None], np.linalg.inv(Ha))[0]
    # a low camera sees the far half only through the net: these points must not pull the model (E23b)
    lim = np.where(court_auto.hidden(Ha, SAMPLES, ww, hh)[0], min(court_auto.HID_CAP, cap), cap)
    a_vis = int(((a_pts[:, 0] >= 0) & (a_pts[:, 0] < ww - 1) & (a_pts[:, 1] >= 0) & (a_pts[:, 1] < hh - 1)).sum())

    def cost(c):
        if np.abs(c.reshape(4, 2) - anchor).max() > limit or not valid(c):
            return cap
        Hm = cv2.getPerspectiveTransform(c.reshape(4, 2).astype(np.float32), COURT4)
        try:
            pts = cv2.perspectiveTransform(SAMPLES[None], np.linalg.inv(Hm))[0]
        except np.linalg.LinAlgError:
            return cap
        ok = (pts[:, 0] >= 0) & (pts[:, 0] < ww - 1) & (pts[:, 1] >= 0) & (pts[:, 1] < hh - 1)
        if ok.sum() < 0.8 * a_vis:
            return cap
        d = cv2.remap(dt, pts[ok, 0].reshape(-1, 1), pts[ok, 1].reshape(-1, 1), cv2.INTER_LINEAR).ravel()
        return float(np.minimum(d, lim[ok]).mean())
    return cost


def refine(cost, start):
    r = minimize(cost, start.ravel(), method="Powell", options={"xtol": 0.05, "ftol": 1e-4, "maxiter": 3000})
    r = minimize(cost, r.x, method="Nelder-Mead", options={"xatol": 0.05, "fatol": 1e-4, "maxiter": 3000})
    return r.x.reshape(4, 2), r.fun


# E186 (A26): the time of each step of the stage (s), for the stage log; reset by run()
STEP_T = collections.Counter()


def _t(name, t0):
    STEP_T[name] += time.perf_counter() - t0
    return time.perf_counter()


# E187 (S5, A26): rules that make the court stage faster and can change results; the defaults give the results of
# before. COURT_HYP_N "n_h,n_s": the horizontal and side lines of the detector hypotheses (10,14); COURT_TOP: the
# sorted hypotheses that the candidate search reads (30000); COURT_REFINE_N: the candidates that get the refinement
# (8); COURT_COARSE_N: the points of each model line in the coarse score (24); COURT_SKIP_AFTER: no detect in a
# window when the window before it in the chain got this kind: "" (off), "lost", or "fail" (lost or weak).
def rules(hyp_n=None, top=None, refine_n=None, coarse_n=None, skip_after=None):
    """The E187 switches from their text values (None or "" = the default): (HYP_N, TOP, REFINE_N, COARSE_N,
    SKIP_AFTER)."""
    return (tuple(int(v) for v in (hyp_n or "10,14").split(",")), int(top or 30000), int(refine_n or 8),
            int(coarse_n or 24), {"": (), "lost": ("lost",), "fail": ("lost", "weak")}[skip_after or ""])


# environ.get with the literal names: bench.py finds the switches of the code key with this form
HYP_N, TOP, REFINE_N, COARSE_N, SKIP_AFTER = rules(os.environ.get("COURT_HYP_N"), os.environ.get("COURT_TOP"),
                                                   os.environ.get("COURT_REFINE_N"), os.environ.get("COURT_COARSE_N"),
                                                   os.environ.get("COURT_SKIP_AFTER"))

TRUST, LOOSE = 1.0, 3.0      # check cost (court_auto.polish px): trusted, and still acceptable if nothing is better
# A78 (S5, after E243): a weak window (ok, check cost TRUST or more) is a time when the camera moves. Its model, the model
# of the nearest trusted window before it (B) and the one after it (A) get a picture fit on BEST3_N pictures of the
# window (best3_fit); B or A replaces the model when its fit is better by more than BEST3_MARGIN px. The cost stays (the
# serve gate still does not trust the window). E243: the weak model fits better in 66 to 73 % of the pictures, so a
# plain fallback to the nearest trusted model is wrong; on the labels this rule gave 17 of 17 in/out (now 15 of 17).
# COURT_BEST3=0 gives the rule of before.
BEST3 = os.environ.get("COURT_BEST3", "1") != "0"
BEST3_MARGIN, BEST3_N, BEST3_CAP = 0.3, 6, 14.0
# A146 (E289): B and A are stale when the camera drifts, and on a court with a faded near service line the window fit can
# put the far baseline on the net tape (m1113 1800 to 1920 s). Then W fits the pictures better than the stale B and A,
# or only by about BEST3_MARGIN: a small picture difference (the PC and the Mac, E321) changes the choice. So B and A
# also come refined on the window ("B'", "A'": the track chamfer with a limit of BEST3_LIMIT px around the neighbor,
# then the check polish). A refined model already has the drift of the window, so it needs only BEST3_REFINED_MARGIN.
# COURT_BEST3_REFINE=0 gives the rule of A78.
BEST3_REFINE = os.environ.get("COURT_BEST3_REFINE", "1") != "0"
BEST3_LIMIT, BEST3_REFINED_MARGIN = 25.0, 0.1
# A171 (S3; the user's m001 labels, S4 E379): a camera that drifts inside a window. m1015 from 48:05 to about 51:00: the
# far baseline moves from 519 px to 491 px and back to 520 px; one model for each 60 s window has a check cost of 1.8 to
# 3.7 px, best3 fixes only one window, and the far baseline was about 2 m too near the net (49:41.147). On one picture
# each 10 s, a trusted neighbor model refined on that picture fits at about 0.3 px. COURT_DRIFT=1: after best3, a weak
# window (check cost TRUST or more, or not ok) with a trusted window on one side gets sub-windows of DRIFT_STEP s. Each
# takes the best picture fit (best3_fit) of the sub-model before it and the trusted neighbors B and A, each refined on
# the picture of its middle second (track chamfer with a limit of BEST3_LIMIT px, then the check polish), when the
# check cost is under TRUST; else the sub-window keeps the window model. A window is also weak when its model fits the
# picture 2 s after its start or 3 s before its end worse than DRIFT_FIT px (best3_fit): m1015 52:05 to 52:25, a move
# inside a window with a median cost of 0.76 px (its model fits the picture of 52:00 at 6.8 px; a fixed camera: 0.3 to
# 0.5 px). "0" gives the old way.
DRIFT = os.environ.get("COURT_DRIFT", "1") != "0"
DRIFT_STEP, DRIFT_FIT = 10, 1.0


def check(img, c):
    """Polish the model with court_auto.polish and return (points, check cost px)."""
    H, v = court_auto.polish(img, to_H(c))
    c2 = court_auto.to_img(H, COURT4)
    return (c2, v) if valid(c2) else (c, v)


def best3_dts(mid, t0, t1, n):
    """The distance maps (px to the nearest bright thin pixel: court_auto.tophat > 14) of BEST3_N pictures of the
    window: the seconds t0 + 5, t0 + 15, ... before t1."""
    kf = lab.kf_of_second(lab.mdir(mid), n)
    out = []
    for s in range(t0 + 5, min(t1, n), 10)[:BEST3_N]:
        im = cv2.imread(lab.kf_file(lab.mdir(mid), s, kf))
        if im is not None:
            mask = court_auto.tophat(im) > 14
            out.append(cv2.distanceTransform((~mask).astype(np.uint8), cv2.DIST_L2, 3))
    return out


def best3_fit(dt, H):
    """The picture fit of a model (px, lower is better): the mean distance of the court line samples in the frame to the
    bright thin pixels, each capped at BEST3_CAP. No polish: the model as it is (E243 f76.py)."""
    p = court_auto.to_img(np.asarray(H, np.float64), court_auto.SAMPLES)
    hh, ww = dt.shape
    ok = (p[:, 0] >= 0) & (p[:, 0] < ww - 1) & (p[:, 1] >= 0) & (p[:, 1] < hh - 1)
    if ok.sum() < 50:
        return BEST3_CAP
    d = cv2.remap(dt, p[ok, 0].reshape(-1, 1).astype(np.float32), p[ok, 1].reshape(-1, 1).astype(np.float32), cv2.INTER_LINEAR).ravel()
    return float(np.minimum(d, BEST3_CAP).mean())


def best3_refine(mid, n):
    """A146: refine_of for best3: refine_of(w, m) gives the trusted model m refined on the median picture of the weak
    window w (as fit_window: the track chamfer, with a limit of BEST3_LIMIT px around m, then the check polish), as
    {"t0", "H", "corners"}, or None when the refined model is not valid or has no camera."""
    cache = {}

    def refine_of(w, m):
        if w["t0"] not in cache:
            img = window_frame(mid, w["t0"], n)
            cache[w["t0"]] = (img, track_mask(img))
        img, mask = cache[w["t0"]]
        c0 = np.array(m["corners"], np.float32)
        c1, _ = refine(make_cost(mask, c0, limit=BEST3_LIMIT), c0)
        if not valid(c1):
            return None
        c2, _ = check(img, c1)
        if not has_camera(c2):
            return None
        return {"t0": m["t0"], "H": to_H(c2).tolist(), "corners": np.asarray(c2).tolist()}
    return refine_of


def best3(mid, track, n, dts_of=None, refine_of=None):
    """A78: the rule of BEST3 on the windows of track (in place). A changed window gets the H and the corners of B or A
    and "best3": {"from": t0 of that window, "fit": {"W", "B", "A": median px}}; a kept weak window gets "best3" with
    "from": None. dts_of(t0, t1): the distance maps (tests); default best3_dts. Returns the t0 of the changed windows.
    A146: with BEST3_REFINE, the candidates "B'" and "A'" are B and A refined on the window (refine_of(w, m), default
    best3_refine when the pictures come from the match; tests with their own dts_of give refine_of or get no refined
    candidates). A refined candidate wins with BEST3_REFINED_MARGIN; then "best3" also has "refined": True."""
    if refine_of is None and dts_of is None and BEST3_REFINE:
        refine_of = best3_refine(mid, n)
    dts_of = dts_of or (lambda t0, t1: best3_dts(mid, t0, t1, n))
    trusted = [w for w in track if w["ok"] and w["cost"] < TRUST]
    changed = []
    for w in track:
        if not w["ok"] or w["cost"] < TRUST or not trusted:
            continue
        src = {"W": w,
               "B": max((t for t in trusted if t["t1"] <= w["t0"]), key=lambda t: t["t0"], default=None),
               "A": min((t for t in trusted if t["t0"] >= w["t1"]), key=lambda t: t["t0"], default=None)}
        dts = dts_of(w["t0"], w["t1"])
        if not dts:
            continue
        if refine_of is not None and BEST3_REFINE:
            for k in ("B", "A"):
                if src[k] is not None:
                    src[k + "'"] = refine_of(w, src[k])
        fit = {k: float(np.median([best3_fit(dt, m["H"]) for dt in dts])) for k, m in src.items() if m is not None}
        margin = {k: BEST3_REFINED_MARGIN if k.endswith("'") else BEST3_MARGIN for k in fit}
        better = [k for k in fit if k != "W" and fit[k] < fit["W"] - margin[k]]
        k = min(better, key=fit.get) if better else "W"
        use = k != "W"
        w["best3"] = {"from": src[k]["t0"] if use else None, "fit": {x: round(v, 3) for x, v in fit.items()}}
        if use and k.endswith("'"):
            w["best3"]["refined"] = True
        if use:
            w["H"], w["corners"] = [list(r) for r in src[k]["H"]], [list(r) for r in src[k]["corners"]]
            changed.append(w["t0"])
    return changed


def drift_fit(mid, n):
    """A171: sub_fit for drift: sub_fit(s, cands) refines each candidate model ({"H", "corners"}) on the picture of
    second s and gives the best as {"H", "corners", "fit", "chk", "from"}, or None."""
    kf = lab.kf_of_second(lab.mdir(mid), n)

    def sub_fit(s, cands):
        img = cv2.imread(lab.kf_file(lab.mdir(mid), min(n - 1, s), kf))
        if img is None:
            return None
        mask = track_mask(img)
        dt = cv2.distanceTransform((~(court_auto.tophat(img) > 14)).astype(np.uint8), cv2.DIST_L2, 3)
        best = None
        for k, m in cands.items():
            c0 = np.array(m["corners"], np.float32)
            c1, _ = refine(make_cost(mask, c0, limit=BEST3_LIMIT), c0)
            if not valid(c1):
                continue
            c2, chk = check(img, c1)
            if not has_camera(c2):
                continue
            f = best3_fit(dt, to_H(c2))
            if best is None or f < best["fit"]:
                best = {"H": to_H(c2).tolist(), "corners": np.asarray(c2).tolist(), "fit": f, "chk": float(chk), "from": k}
        return best
    return sub_fit


def drift_edge(mid, n):
    """A171: edge_fit for drift: edge_fit(s, H) is the picture fit (best3_fit, px) of model H on the picture of second s."""
    kf = lab.kf_of_second(lab.mdir(mid), n)

    def edge_fit(s, H):
        img = cv2.imread(lab.kf_file(lab.mdir(mid), max(0, min(n - 1, s)), kf))
        if img is None:
            return 0.0
        dt = cv2.distanceTransform((~(court_auto.tophat(img) > 14)).astype(np.uint8), cv2.DIST_L2, 3)
        return best3_fit(dt, H)
    return edge_fit


def drift(track, sub_fit, edge_fit=None):
    """A171: the rule of DRIFT; returns the new track (a weak window can become DRIFT_STEP s sub-windows with "drift":
    {"from", "fit"}). sub_fit(s, cands): see drift_fit; edge_fit(s, H): see drift_edge (None: no edge test)."""
    trusted = [w for w in track if w["ok"] and w["cost"] < TRUST]
    if not DRIFT or not trusted:
        return track
    def sub(s0, s1, r, src):
        return {"t0": s0, "t1": s1, "H": r["H"], "corners": r["corners"], "cost": float(r["chk"]), "ok": True,
                "drift": {"from": src, "fit": round(float(r["fit"]), 3)}}

    # groups: [window, [sub-windows] or None (kept), [True for each accepted sub-window]]
    groups, prev = [], None
    for w in track:
        if w["ok"] and w["cost"] < TRUST and (edge_fit is None or max(edge_fit(w["t0"] + 2, w["H"]),
                                                                        edge_fit(w["t1"] - 3, w["H"])) <= DRIFT_FIT):
            groups.append([w, None, None])
            prev = None
            continue
        nb = {"B": max((t for t in trusted if t["t1"] <= w["t0"]), key=lambda t: t["t0"], default=None),
              "A": min((t for t in trusted if t["t0"] >= w["t1"]), key=lambda t: t["t0"], default=None)}
        nb = {k: m for k, m in nb.items() if m is not None}
        if not nb:
            groups.append([w, None, None])
            prev = None
            continue
        subs, oks = [], []
        # "prev": the sub-model before, also the last one of the window before (S5, m1015 2940-3000: B and A were far)
        for s0 in range(w["t0"], w["t1"], DRIFT_STEP):
            s1 = min(w["t1"], s0 + DRIFT_STEP)
            r = sub_fit((s0 + s1) // 2, dict(nb, prev=prev) if prev is not None else dict(nb))
            if r is None or r["chk"] >= TRUST:
                subs.append(dict(w, t0=s0, t1=s1))
                oks.append(False)
                continue
            prev = sub(s0, s1, r, r["from"])
            subs.append(prev)
            oks.append(True)
        groups.append([w, subs, oks])
    # backward: a failed sub-window is fitted again from the accepted sub-model after it ("next")
    nxt = None
    for g in reversed(groups):
        w, subs, oks = g
        if subs is None:
            nxt = None
            continue
        for i in range(len(subs) - 1, -1, -1):
            if oks[i]:
                nxt = subs[i]
                continue
            if nxt is not None:
                s0, s1 = subs[i]["t0"], subs[i]["t1"]
                r = sub_fit((s0 + s1) // 2, {"next": nxt})
                if r is not None and r["chk"] < TRUST:
                    subs[i], oks[i] = sub(s0, s1, r, "next"), True
                    nxt = subs[i]
                    continue
            nxt = None
    out = []
    for w, subs, oks in groups:
        out += subs if subs is not None and any(oks) else [w]
    return out


class NoCamera(ValueError):
    """The court model gives no camera (a copy of ball_3d.NoCamera)."""


def camera(Hm, w=1920, h=1080):
    """A copy of ball_3d.camera (A89, manager option b): P (3 x 4), f (px), the camera center (m); NoCamera for a model
    with no real focal length. court_track does not import ball_3d, so a change of ball_3d.py does not change the
    court key (the import closure of court_track; 220 s of court stage for each app video). test_no_camera.py checks
    that the copy stays equal to ball_3d.camera."""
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
    if t[2] < 0:
        r1, r2, t = -r1, -r2, -t
    U, _, Vt = np.linalg.svd(np.stack([r1, r2, np.cross(r1, r2)], 1))
    R = U @ Vt
    C = -R.T @ t
    if C[2] < 0:
        R[:, 2] = -R[:, 2]
        C = -R.T @ t
    P = T @ np.diag([f, f, 1.0]) @ np.concatenate([R, t[:, None]], 1)
    return P, f, C


def has_camera(c):
    """A80: True when the model of the corners c gives a camera (camera, the copy of ball_3d.camera). A window with no
    camera stops the 3D stages (net_events.NetPlane), so it gets ok = False and keeps the model of its neighbor."""
    try:
        camera(to_H(c))
        return True
    except (NoCamera, np.linalg.LinAlgError):
        return False


def fit_window(mid, t0, n, start, ref_cost, one=False, prev_how=None):
    """Returns (points, track cost, check cost, ok, how). ok = False: no
    trusted fit. how: "track", "detect", "weak" (a faint court: only the
    tracker found a model and no better model exists) or "lost". prev_how: the kind of the window before it in the
    chain (for SKIP_AFTER)."""
    tt = time.perf_counter()
    img = window_frame(mid, t0, n, one)
    tt = _t("frame", tt)
    # A low camera (E23b) sees much of the hall above the court. There the threshold of track_mask is
    # too high for the court lines (120 on the test video; 35 to 96 in the lab matches), so use the
    # mask of the detector.
    low = court_auto.hidden(to_H(start), SAMPLES, img.shape[1], img.shape[0]).any()
    mask = court_auto.line_mask(img) if low else track_mask(img)
    fine = make_cost(mask, start)
    best = None
    tt = _t("mask", tt)
    if fine(start.ravel()) < ref_cost * 1.15 + 0.2:           # no change: only a small refinement
        c, v = refine(fine, start)
        if valid(c):
            best = (c, v)
    tt = _t("track", tt)
    if best is None:
        # the camera moved: wide search first (cap 45 px), then the fine cost
        wide = make_cost(mask, start, cap=45.0)
        for dx, dy in ((0, 0), (-30, 0), (30, 0), (0, -30), (0, 30)):
            s0 = start + np.array([dx, dy], np.float32)
            c1, _ = refine(wide, s0)
            c2, v2 = refine(make_cost(mask, c1, limit=25), c1)
            if valid(c2) and (best is None or v2 < best[1]):
                best = (c2, v2)
            if best is not None and best[1] < ref_cost * 1.3 + 0.5:
                break
        tt = _t("wide search", tt)
    if best is not None:
        c, chk = check(img, best[0])
        tt = _t("check", tt)
        if chk < TRUST:
            return c, best[1], chk, True, "track"
    # not trusted: find the court again, with no start
    if prev_how in SKIP_AFTER:                                  # E187: no detect after a failed window (off by default)
        H, score, info = None, CAP, {"ok": False, "why": "skip after " + prev_how}
    else:
        H, score, info = court_auto.detect(img, HYP_N[0], HYP_N[1], REFINE_N, prior=to_H(start), top=TOP, coarse_n=COARSE_N)
    tt = _t("detect", tt)
    if H is not None and info["ok"]:
        c = court_auto.to_img(H, COURT4)
        return c, fine(c.ravel()), score, True, "detect"
    if best is not None and chk < LOOSE and (H is None or score > chk - 0.3 or court_auto.model_dist(to_H(c), H) < 10):
        return c, best[1], chk, True, "weak"
    if H is not None and court_auto.valid_H(H) and (best is None or score < chk):
        c = court_auto.to_img(H, COURT4)
        return c, fine(c.ravel()), score, False, "lost"          # the best guess, not trusted
    return (c if best is not None else start), (best[1] if best is not None else CAP), (chk if best is not None else CAP), False, "lost"


def montage(mid, track, n, k=8, one=False):
    """k frames spread over the match, each 480x270, with the model in red
    (yellow if the window is not ok)."""
    tiles = []
    for t in np.linspace(30, n - 30, k).astype(int):
        w = window_of(track, t)
        im = window_frame(mid, w["t0"], n, one)
        v = court_auto.draw(im, np.array(w["H"]), (0, 0, 255) if w["ok"] else (0, 255, 255), 3)
        cv2.putText(v, f"{w['t0']}s c{w['cost']:.1f}", (20, 70), cv2.FONT_HERSHEY_SIMPLEX, 2.2, (0, 255, 0), 5)
        tiles.append(v)
    cv2.imwrite(os.path.join(lab.ROOT, "court", f"{mid}_track.jpg"), court_auto.montage(tiles, 4, 480, 270),
                [cv2.IMWRITE_JPEG_QUALITY, 80])


def window_of(track, t):
    """The window of second t (A171: the windows can have other lengths than STEP)."""
    return min(track, key=lambda w: 0 if w["t0"] <= t < w["t1"] else min(abs(t - w["t0"]), abs(t - w["t1"])))


def run(mid):
    t_start = time.time()
    STEP_T.clear()
    out = lab.mdir(mid)
    n = lab.n_seconds(mid)
    has_gt = os.path.exists(os.path.join(out, "gt.json"))
    gt = lab.gt_points(mid) if has_gt else []
    t_mid = int(gt[len(gt) // 2][0]) if gt else n // 2
    one = False                       # E55: True = one picture for each window (a camera that moves)
    if os.path.exists(os.path.join(out, "court.json")):
        cj = json.load(open(os.path.join(out, "court.json")))
        H0, ref0 = np.array(cj["H"]), cj["chamfer_px"]
    else:
        # a video with no marks (the app): the middle can be a break, so try more times. First the median of
        # 9 pictures; if no median gives a court, one picture (E55: the camera moves, the median blurs the lines).
        t_gt, found = t_mid, False
        for one, n_frames in ((False, 9), (True, 1)):
            for frac in ((None,) if gt else (0.5, 0.4, 0.6, 0.3, 0.7, 0.2, 0.8)):
                t_mid = t_gt if frac is None else int(n * frac)
                H0, _, info = court_auto.detect(court_auto.frame_at(mid, t_mid, n_frames=n_frames))
                if H0 is not None and info["ok"]:
                    found = True
                    break
            if found:
                break
        if not found:
            print(mid, "no court found", info, flush=True)
            return None
        ref0 = 2.0
    mid_w = t_mid // STEP
    c0 = court_auto.to_img(H0, COURT4)
    nwin = (n + STEP - 1) // STEP
    res = {}
    for order in (range(mid_w, nwin), range(mid_w - 1, -1, -1)):
        c, ref, prev = c0.copy(), ref0, None
        for w in order:
            tw = time.perf_counter()
            c2, v, chk, ok, how = fit_window(mid, w * STEP, n, c, ref, one, prev)
            if ok and not has_camera(c2):              # A80
                ok, how = False, "no camera"
            prev = how
            STEP_T["windows " + how] += time.perf_counter() - tw
            if ok:
                c, ref = c2, min(max(v, 1.0), 5.0)
            res[w] = (c2.copy(), chk, ok, how)
    track = []
    for w in range(nwin):
        c, v, ok, how = res[w]
        track.append({"t0": w * STEP, "t1": min(n, (w + 1) * STEP), "H": to_H(c).tolist(), "cost": float(v), "ok": bool(ok), "corners": c.tolist()})
        if one:
            track[-1]["onePicture"] = True
    if BEST3:                                          # A78
        b3 = best3(mid, track, n)
        print(mid, "best3: weak windows", sum("best3" in t for t in track), "changed at s", b3, flush=True)
    if DRIFT:                                          # A171
        nw = len(track)
        track = drift(track, drift_fit(mid, n), drift_edge(mid, n))
        print(mid, "drift: sub-windows at s", [t["t0"] for t in track if "drift" in t][:30], "windows", nw, "->", len(track), flush=True)
    json.dump(track, open(os.path.join(out, "court_track.json"), "w"))
    # camera moves: the model moves more than 8 px (mean over the model points in the frame)
    Hs = [np.array(t["H"]) for t in track]
    jumps = [(track[i + 1]["t0"], round(court_auto.model_dist(Hs[i], Hs[i + 1]), 1)) for i in range(len(track) - 1)
             if track[i]["ok"] and track[i + 1]["ok"]]
    jumps = [j for j in jumps if j[1] > 8]
    if has_gt:
        montage(mid, track, n, one=one)
    hows = [res[w][3] for w in range(nwin)]
    print(mid, "windows", nwin, "not ok", sum(not t["ok"] for t in track),
          "| not ok at s", [t["t0"] for t in track if not t["ok"]][:20],
          "| detect used at s", [w * STEP for w in range(nwin) if hows[w] == "detect"][:20],
          "| weak at s", [w * STEP for w in range(nwin) if hows[w] == "weak"][:20],
          "| cost median %.2f max %.2f" % (np.median([t["cost"] for t in track]), max(t["cost"] for t in track)),
          "| jumps (s, px)", jumps[:12], "| %.0f s" % (time.time() - t_start), flush=True)
    kinds = collections.Counter(hows)
    print(mid, "court steps (s):", ", ".join(f"{k} {v:.0f}" for k, v in sorted(STEP_T.items()) if not k.startswith("windows")),
          "| by window kind (n, s):", ", ".join(f"{k} {kinds[k]} {STEP_T['windows ' + k]:.0f}" for k in sorted(kinds)), flush=True)
    return track


if __name__ == "__main__":
    for mid in (sys.argv[1:] or [m for m in lab.LABELED if os.path.exists(os.path.join(lab.mdir(m), "court.json"))]):
        run(mid)
