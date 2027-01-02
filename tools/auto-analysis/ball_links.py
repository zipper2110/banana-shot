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

HIT_SPLIT: at a hit, ball_3d.flights fits the flight before and the flight after it apart, and each end is free. So the
  last and the first 0.05 s near the contact have the largest error (S3 lap 9: 5 balls at flight ends stay 10 to 17 px
  from the curve with either camera). The rule fits both flights of a hit together: one contact point and one contact
  time th (within HIT_DT of the middle of the two segments), the velocity of each side free. Each find of the path from
  the start of the first segment to the end of the second goes to the side of th that it is on, also the finds near the
  kink that the segments leave out. A pair is a hit when the two flights go in opposite directions along the court
  (v_y signs differ); a bounce keeps its direction and is not changed. The joint fit replaces the two fits (also the
  free fits that ball_bounce uses for its events) only when its rms is no more than HIT_RMS times the rms of the two
  fits apart, plus 0.5 px. Serve fits (prior) and bounce-anchored fits keep their fit.

LAST_LINK: after the last shot of a point the ball is often slow in the picture (the far half, after its bounce) and
  the track breaks into short pieces. ball_tracks._moving drops each piece (MIN_SAMPLES, MIN_LEN, MIN_PATH,
  MIN_SPEED), and no next hit starts a new track, so the whole end of the last flight with its bounce is lost (S3 lap
  12: 6 of the 12 points with a missing last bounce). The rule: when no kept track starts within LAST_GAP s after a
  kept track, the dropped pieces (2 finds or more) that touch its end, one after the other (ball_tracks.touches), join
  it, up to LAST_S s after its end. A piece slower than LAST_SLOW px a picture stops the chain (a rolling or still ball).
  REJECTED (lap 12, 2027-01-02): 0 of the 6 points get path finds at the expected bounce; the finds near that time are
  not on the curve of the last flight. Keep it off.

GAP_SHOW: the overlay shows the ball only on flights. ball_3d.flights leaves out the kink picture and 1 picture on each side, and a
  short piece between close kinks (under min_pts = 8 finds) makes no flight. So the places AT a hit or a bounce are lost, although
  the chosen path holds the ball (S3, Oksana bench A: 16 of the 17 far losses with a find). The rule: a find of the chosen path at a
  picture with no shown place, between the end of one flight and the start of the next flight, with a gap of at most GAP_N
  pictures, is shown (one place for each picture: the highest peak). It changes only the shown places, not flights or events.
  GAP_GATE (with GAP_SHOW): the place stays only if the ball can reach it: its distance to the nearest shown place of the flights
  is at most (pictures between them) x (the larger ball speed at the two shown places around the gap) x 1.5 + 10 px. Lap 18:
  without it, one find in the stands (600-780 px from both flights) made 15 of 23 jumps on Oksana bench A.
MOVE_NET: ball_tracks._moving needs a summed path of MIN_PATH (60 px) or more. The summed path adds the jitter of the finds,
  so a clean short piece at a bounce or a hit (41-56 px, straight, 4-10 px a picture; S3 cause 5, Oksana set A: 29:19.87,
  45:25.51, 64:47.56) is dropped, and a ball that lies in the net gets 35-50 px from its jitter only. The rule: a piece that
  fails only the path limit passes when it is straight (net shift / summed path >= NET_STRAIGHT) and its net shift is
  NET_SPEED px a picture or more. The other limits (samples, length, mean speed) do not change, and no kept piece is
  dropped. The sizes come from the noise of lying balls (15 tracks dropped by moving() with 30 finds or more, windows of
  5 to 15 finds): the net shift is 3.1 px a picture at the 99.9th percentile; with straightness >= 0.9 too, 6 of 4,094
  windows pass (ws/s3/r2/moving/noise.py).
KINK_PX: ball_events.kinks makes a cut at every track break with no test, and tests the kinks in a track in "local m/s"
  (px/s divided by the ground scale of the picture row). A ball in the air sits on a far row, so the smooth slowdown of a
  ball that flies away passes KINK. So one hit gives 2 to 4 cuts (S2, 2 Jan 2027: 5 cases on pictures). The rule (S2) tests
  each kink of the main call again in the picture: the path finds in +-PX_WIN pictures (up to +-PX_WMAX when a side has
  fewer than PX_SIDE finds); one third-order curve in time for x and for y, against two third-order curves that meet at a
  split point (the best find in the window). Third order: a ballistic flight seen by a camera is not a parabola in the
  picture (perspective, drag); with second order, smooth flights gave false kinks. The kink stays when one curve fails by
  PX_FAIL x the find noise or more AND the split lowers the squared error by PX_STAT x noise^2 or more (chi-square, 6 terms,
  0.999, with the search over the split point). It goes when it fails, or when the best split is within PX_NEAR pictures
  of another kink (the change is there). With too few finds the kink does not change. It only removes kinks, never adds:
  in 2 to 2.5 x the noise a soft event and a noisy smooth flight are not separated (S3 kinkpx, Oksana set A: 13 of 149
  windows with no event pass). The noise PX_SIGMA = 0.60 px (1920 px frame) is the median rms of one curve in 149 windows
  of flights with no kink (ws/s3/r2/kinkpx/kinktest.py). Oksana set A: 22 of 137 kinks go; S2's 5 cases: 3 of 14 cuts go.
HIT_SPLIT=2 (the general form, S2 design D3, 2 Jan 2027): at a hit the tracker and kinks() often give 2 to 4 cuts (a cut
  at each track break, false kinks in the smooth flight), so a short piece of fewer than 8 finds lies between the two
  flights and makes no flight: the ball at the contact is not drawn (S3 cause C1: 30 of the 136 losses of Oksana set A).
  HIT_SPLIT=1 works only when the two flights meet at one cut, so it skips exactly these cases. The rule (more_kinks
  wrapper): a cluster is a run of short pieces (fewer than min_pts finds) between two long pieces, at most HS_GAP pictures
  from the last find before to the first find after. All path finds from HS_CTX pictures before the cluster to HS_CTX
  pictures after it are fitted with 3 stories: no event (one ballistic curve), one event (a shared point in space at a
  time th), two events (a bounce on the ground, z = 0, and a contact, in either order). The fit is linear: each
  piece has gravity and the drag (integrated from the velocity of the round before), each find
  weighted to its pixel error, and 3 rounds without the finds more than HS_OUT px from the curve (a racket, the body). The event times go over each
  picture of the cluster (one event: also each half picture). The choice: the pixel error, each find's squared error capped at HS_CUT^2 (a find off the
  curve costs the same in each story), with the standard information rule BIC: 2n ln(SSE / 2n) + k ln(2n), k = 6 + 4
  for each event (3 velocities and 1 time). Fixed before any count. The kinks of the cluster are then replaced by the
  kinks of the chosen story: none (the two long pieces become one flight), one, or two. The flights, the events and the
  joint fit at the one cut (HIT_SPLIT=1, on with 2) run as before on these kinks, so the ball up to the contact is part
  of a fitted flight; the overlay shows a find only near the curve of a flight. HS_LOGFILE=<file>: one JSON line for
  each cluster (lab).
"""
import json, os
import numpy as np

FIT_EDGE = os.environ.get("FIT_EDGE") == "1"
EDGE_S, EDGE_PX, EDGE_FIT = 0.20, float(os.environ.get("EDGE_PX", "6")), 8          # s to the event, px (12 px: rejected, lap 7: 5 of 18 racket), curve points
EDGE_ANY = os.environ.get("EDGE_ANY") == "1"      # FIT_EDGE takes any find, not only a path find. REJECTED (lap 5): 5 of 15 racket or body
LINK_BACK = os.environ.get("LINK_BACK") == "1"
BACK_SHARE = 3
HIT_SPLIT = os.environ.get("HIT_SPLIT") in ("1", "2")
HIT_STORY = os.environ.get("HIT_SPLIT") == "2"
HS_GAP, HS_CTX, HS_CUT, HS_OUT = 30, 24, 6.0, 12.0    # pictures (60 a second), pictures, px, px
HS_LOG = []


def _drag_shift(v0, T):
    """The shift (m) of the drag from the path with gravity only, for a ball that starts with v0 (m/s): times (s) on a grid
    of 1/240 s from 0 to T, shifts (len, 3). Two rounds: the drag of the gravity-only velocity, then of that velocity plus
    the first drag (the error is of the order of the drag squared)."""
    import ball_3d
    dt = 1 / 240.0
    ts = np.arange(0.0, max(T, 0.0) + 2 * dt, dt)
    v = np.asarray(v0, float)[None, :] + np.outer(ts, [0.0, 0.0, -ball_3d.G])
    dv = np.zeros_like(v)
    for _ in range(2):
        u = v + dv
        a = -ball_3d.DRAG * np.linalg.norm(u, axis=1)[:, None] * u
        dv = np.vstack([np.zeros((1, 3)), np.cumsum(0.5 * (a[1:] + a[:-1]) * dt, 0)])
    dx = np.vstack([np.zeros((1, 3)), np.cumsum(0.5 * (dv[1:] + dv[:-1]) * dt, 0)])
    return ts, dx


def _story(P, tf, xy, taus, bounce=None):
    """The linear story fit. tf: times of the finds (s), xy: px, taus: event times (s, sorted), bounce: the index in taus
    of the event on the ground or None. Each piece has gravity and a known drag shift: the drag of the start velocity of
    the round before, integrated on a fine time grid (_drag_shift; the first round: gravity only). Returns (pixel errors (n, 2), the event positions (K, 3))
    or None."""
    import ball_3d
    K, n = len(taus), len(tf)
    npar = 3 + 3 * (K + 1)
    edges = np.array([tf.min() - 1e-9] + list(taus) + [np.inf])
    vel = [None] * (K + 1)
    gz = np.array([0.0, 0.0, -0.5 * ball_3d.G])

    def design(t):
        """X(t) = A q + c for the times t: (len(t), 3, npar), (len(t), 3)."""
        t = np.atleast_1d(np.asarray(t, float))
        A, c = np.zeros((len(t), 3, npar)), np.zeros((len(t), 3))
        A[:, :, :3] = np.eye(3)
        for j in range(K + 1):
            d = np.clip(t, edges[j], edges[j + 1]) - edges[j]
            A[:, :, 3 + 3 * j:6 + 3 * j] = d[:, None, None] * np.eye(3)
            c += (d * d)[:, None] * gz
            if vel[j] is not None:
                c += np.stack([np.interp(d, shift[j][0], shift[j][1][:, i]) for i in range(3)], 1)
        return A, c
    M = np.stack([P[0] - xy[:, :1] * P[2], P[1] - xy[:, 1:2] * P[2]], 1)          # (n, 2, 4): m . (X, 1) = 0
    w, use = np.ones(n), np.ones(n, bool)
    for _ in range(4):
        A, c = design(tf)
        rows = np.einsum("nrk,nkp->nrp", M[:, :, :3], A)
        rhs = -M[:, :, 3] - np.einsum("nrk,nk->nr", M[:, :, :3], c)
        R, r = (rows * w[:, None, None])[use].reshape(-1, npar), (rhs * w[:, None])[use].ravel()
        if bounce is not None:
            Ab, cb = design([taus[bounce]])
            R, r = np.vstack([R, 25.0 * Ab[0, 2]]), np.append(r, -25.0 * cb[0, 2])      # 25 px for 1 m (ANCHOR_W)
        if len(r) < npar + 2:
            return None
        q = np.linalg.lstsq(R, r, rcond=None)[0]
        X = np.einsum("nkp,p->nk", A, q) + c
        h = X @ P[:, :3].T + P[:, 3]
        if np.any(h[:, 2] * h[0, 2] <= 0):
            return None
        e = h[:, :2] / h[:, 2:3] - xy
        w = 1.0 / np.abs(h[:, 2])
        use = np.hypot(e[:, 0], e[:, 1]) <= HS_OUT
        if use.sum() < 6:
            return None
        vel = [q[3 + 3 * j:6 + 3 * j].copy() for j in range(K + 1)]
        shift = [_drag_shift(vel[j], min(edges[j + 1], tf.max()) - edges[j] if j < K else tf.max() - edges[j]) for j in range(K + 1)]
    Ae, ce = design(np.array(taus)) if K else (np.zeros((0, 3, npar)), np.zeros((0, 3)))
    return e, (np.einsum("nkp,p->nk", Ae, q) + ce)


def _bic(e, k):
    n2 = 2 * len(e)
    sse = float(np.minimum((e ** 2).sum(1), HS_CUT ** 2).sum()) + 1e-6
    return n2 * np.log(sse / n2) + k * np.log(n2)


def hit_story(orig):
    """Wraps ball_3d.more_kinks: see HIT_SPLIT=2."""
    import ball_3d

    def more_kinks(path, kk, P, sc, *a, **k):
        kk = orig(path, kk, P, sc, *a, **k)
        if len(kk) < 2:
            return kk
        f = path[:, 0]
        cuts = [-1e9] + [float(x[0]) for x in kk] + [1e9]
        segs = [(len(path[(f > a0 + 1) & (f < b0 - 1)]) >= 8) for a0, b0 in zip(cuts[:-1], cuts[1:])]
        drop, add, i = set(), [], 0
        while i < len(segs) - 1:
            if not segs[i]:
                i += 1
                continue
            j = i + 1
            while j < len(segs) and not segs[j]:
                j += 1
            if j == len(segs) or j - i < 2:                       # no long piece after, or one cut only (HIT_SPLIT=1)
                i = j
                continue
            ks = list(range(i, j))                                # the kinks between the long pieces i and j
            fa = f[(f > cuts[i] + 1) & (f < cuts[i + 1] - 1)][-1]       # the last find of the long piece before
            fb = f[(f > cuts[j] + 1) & (f < cuts[j + 1] - 1)][0]        # the first find of the long piece after
            if fb - fa <= HS_GAP:
                res = _choose(path, P, fa, fb)
                if res is not None:
                    drop.update(ks)
                    for fe in res["events"]:
                        ix = int(np.searchsorted(f, fe))
                        if 0 < ix < len(path) - 1:
                            add.append(ball_3d.kink_row(path, ix, sc))
                    res.update(w0=ball_3d.PHYS_CTX.get("w0"), fa=float(fa), fb=float(fb), kinks=[float(kk[x][0]) for x in ks])
                    HS_LOG.append(res)
                    if os.environ.get("HS_LOGFILE"):
                        with open(os.environ["HS_LOGFILE"], "a") as fh:
                            fh.write(json.dumps(res, default=float) + "\n")
            i = j
        if not drop:
            return kk
        keep = [x for n_, x in enumerate(kk) if n_ not in drop] + add
        kk = np.array(keep, np.float32).reshape(-1, 10)
        return kk[np.argsort(kk[:, 0], kind="stable")]
    more_kinks._s3 = True
    return more_kinks


def _choose(path, P, fa, fb):
    """The 3 stories over the finds from fa - HS_CTX to fb + HS_CTX (frames). Returns the chosen story or None."""
    f = path[:, 0]
    m = (f >= fa - HS_CTX) & (f <= fb + HS_CTX)
    tf, xy = f[m] / 60.0, path[m, 1:3].astype(np.float64)
    grid = np.arange(fa - 2, fb + 2.01, 0.5)                   # event frames: at each find and between finds (one event)
    grid2 = np.arange(fa - 2, fb + 2.01, 2.0)                  # two events: each 2 pictures, then each picture near the best
    best = []
    r = _story(P, tf, xy, [])
    if r is not None:
        best.append((_bic(r[0], 6), [], None, r))
    one = None
    for g in grid:
        r = _story(P, tf, xy, [g / 60.0])
        if r is not None and (one is None or _bic(r[0], 10) < one[0]):
            one = (_bic(r[0], 10), [g], None, r)
    if one:
        best.append(one)
    two = None

    def try2(g1, g2, b):
        nonlocal two
        if g2 - g1 < 3:
            return
        r = _story(P, tf, xy, [g1 / 60.0, g2 / 60.0], bounce=b)
        if r is not None and (two is None or _bic(r[0], 14) < two[0]):
            two = (_bic(r[0], 14), [g1, g2], b, r)
    for x, g1 in enumerate(grid2):                             # a coarse pass each 2 pictures, then +-1 picture around the best
        for g2 in grid2[x + 1:]:
            for b in (0, 1):
                try2(g1, g2, b)
    if two:
        (c1, c2), b0 = two[1], two[2]
        for d1 in (-1.0, 0.0, 1.0):
            for d2 in (-1.0, 0.0, 1.0):
                if d1 or d2:
                    try2(c1 + d1, c2 + d2, b0)
    if two:
        best.append(two)
    if not best:
        return None
    s = min(best, key=lambda x: x[0])
    e, X = s[3]
    return dict(model=len(s[1]), events=[float(g) for g in s[1]], bounce=s[2], z=[round(float(z), 2) for z in X[:, 2]],
                rms=round(float(np.sqrt((e ** 2).sum(1).mean())), 2), bic=[round(float(b[0]), 1) for b in best], n=int(m.sum()))


LAST_LINK = os.environ.get("LAST_LINK") == "1"
GAP_SHOW = os.environ.get("GAP_SHOW") == "1"
GAP_N = 15                                         # pictures between the end of one flight and the start of the next (60 a second)
GAP_GATE = os.environ.get("GAP_GATE") == "1"    # reach gate: distance to the nearest shown place <= pictures x larger neighbour speed x 1.5 + 10 px
LAST_GAP, LAST_S, LAST_SLOW = 60, 36, 0.7          # pictures (1.0 s, 0.6 s at 60 a second), px a picture
KINK_PX = os.environ.get("KINK_PX") == "1"
PX_WIN, PX_WMAX, PX_SIDE, PX_NEAR, PX_FAIL, PX_STAT, PX_SIGMA = 8, 15, 4, 3, 2.0, 30.0, 0.60
KINK_LOG = []         # (kinks in, kinks out) of each main call (for the lab)


def _px_terms(t, split=None):
    if split is None:
        return np.c_[np.ones_like(t), t, t * t, t ** 3]
    b, a = t < 0, t >= 0
    return np.c_[np.ones_like(t), t * b, t * t * b, t ** 3 * b, t * a, t * t * a, t ** 3 * a]


def _px_sse(A, z):
    c = np.linalg.lstsq(A, z, rcond=None)[0]
    return float(((A @ c - z) ** 2).sum())


def px_kink(f, x, y, fk):
    """The picture test at frame fk. f, x, y: the path (frames, px). None (no data) or (rms1, drop in SSE / sigma^2, split)."""
    for w in range(PX_WIN, PX_WMAX + 1):
        m = np.abs(f - fk) <= w + 1e-6
        t0 = f[m] - fk
        if (t0 < 0).sum() >= PX_SIDE and (t0 > 0).sum() >= PX_SIDE:
            break
    else:
        return None
    X, Y, n = x[m], y[m], int(m.sum())
    A1 = _px_terms(t0)
    s1 = _px_sse(A1, X) + _px_sse(A1, Y)
    best = None
    for s in t0[2:-2]:
        A2 = _px_terms(t0 - s, True)
        s2 = _px_sse(A2, X) + _px_sse(A2, Y)
        if best is None or s2 < best[1]:
            best = (float(s), s2)
    return (s1 / (2 * n)) ** 0.5, (s1 - best[1]) / PX_SIGMA ** 2, best[0]


def kink_px(orig):
    """Wraps kinks (as ball_3d uses it): see KINK_PX. Only the main call (thr None) is tested."""
    def kinks(path, sc, thr=None):
        kk = orig(path, sc, thr)
        if thr is not None or len(kk) == 0:
            return kk
        f, x, y = path[:, 0].astype(np.float64), path[:, 1].astype(np.float64), path[:, 2].astype(np.float64)
        keep = np.ones(len(kk), bool)
        for i, k in enumerate(kk):
            r = px_kink(f, x, y, float(k[0]))
            if r is None:
                continue
            rms1, stat, split = r
            if rms1 < PX_FAIL * PX_SIGMA or stat < PX_STAT:
                keep[i] = False
            elif abs(split) > PX_NEAR:
                at = float(k[0]) + split
                keep[i] = not any(abs(float(o[0]) - at) <= PX_NEAR for j, o in enumerate(kk) if j != i)
        KINK_LOG.append((len(kk), int(keep.sum())))
        return kk[keep]
    kinks._s3 = True
    return kinks


MOVE_NET = os.environ.get("MOVE_NET") == "1"
NET_STRAIGHT, NET_SPEED = 0.9, 3.1                # net shift / summed path; net shift in px a picture (noise of lying balls)


MOVE_LOG = []         # the number of added pieces in each call (for the lab)


def move_net(orig):
    """Wraps ball_tracks._moving: see MOVE_NET."""
    import ball_tracks as bt

    def _moving(tracks):
        out = orig(tracks)
        kept = {id(t) for t in out}
        add = set()
        for t in tracks:
            if id(t) in kept or len(t) < bt.MIN_SAMPLES or t[-1, 0] - t[0, 0] < bt.MIN_LEN - 1:
                continue
            span = float(t[-1, 0] - t[0, 0])
            path = float(np.hypot(np.diff(t[:, 1]), np.diff(t[:, 2])).sum())
            net = float(np.hypot(t[-1, 1] - t[0, 1], t[-1, 2] - t[0, 2]))
            if path < bt.MIN_PATH and path / span >= bt.MIN_SPEED and net >= NET_STRAIGHT * path and net / span >= NET_SPEED:
                add.add(id(t))
        if not add:
            return out
        MOVE_LOG.append(len(add))
        return [t for t in tracks if id(t) in kept or id(t) in add]      # the order of the input, as orig
    _moving._s3 = True
    return _moving


def last_link(orig):
    """Wraps ball_tracks.moving (as ball_3d uses it): see LAST_LINK."""
    import ball_tracks

    def moving(tracks):
        out = orig(tracks)
        if not out:
            return out
        kept = {id(t) for t in out}
        rest = sorted([t for t in tracks if id(t) not in kept and len(t) >= 2], key=lambda t: float(t[0, 0]))
        starts = np.array(sorted(float(t[0, 0]) for t in out))
        new = []
        for t in out:
            end = float(t[-1, 0])
            if np.any((starts > end) & (starts <= end + LAST_GAP)):
                new.append(t)                                      # a next track: the middle of a rally, no change
                continue
            tail, add = t, []
            for piece in rest:
                if piece[0, 0] <= end or piece[0, 0] > end + LAST_S:
                    continue
                if not ball_tracks.touches(tail, piece):
                    continue
                span = max(1.0, float(piece[-1, 0] - piece[0, 0]))
                if np.hypot(*np.diff(piece[:, 1:3], axis=0).T).sum() / span < LAST_SLOW:
                    break
                keep = piece[piece[:, 0] <= end + LAST_S]
                add.append(keep)
                tail = np.concatenate([tail, keep])
                LAST_LOG.append((end, float(keep[0, 0]), len(keep)))
            new.append(np.concatenate([t] + add) if add else t)
        return [x[np.argsort(x[:, 0], kind="stable")] for x in new]
    moving._s3 = True
    return moving


# SPEED_CAP (S3 lap 13, 2027-01-02, off): a flight with a start-speed error over DEPTH_SD or a speed over VMAX gets
# noDepth and is not usable in the chain. Oksana: the limits of the lap failed (7 of the 19 bad high fits marked,
# 10.8 % of the shot speeds lost), but winners 99 -> 102 right with none lost, and no shot speed over 180 km/h is left.
# Not proven: test it unchanged on another match.
SPEED_CAP = os.environ.get("SPEED_CAP") == "1"
DEPTH_SD, VMAX = 20.0, 200.0       # km/h: the largest 1-sigma error of the start speed; the fastest shot (amateur)


def speed_sd(P, f):
    """1-sigma error (km/h) of the start speed of a fitted flight: the Jacobian of its picture places by (p0, v0) at
    n equal times from t0 to t1, with a pixel error of max(rms, 1 px). Large when the ball flies along the line of
    sight: the picture has no depth."""
    import ball_3d
    n = max(int(f["n"]), 3)
    ts = np.linspace(0.0, float(f["t1"]) - float(f["t0"]), n)
    q0 = np.concatenate([np.asarray(f["p0"], float), np.asarray(f["v0"], float)])

    def px(q):
        return ball_3d.project(P, ball_3d.simulate(q[:3], q[3:], ts)).ravel()
    J = np.empty((2 * n, 6))
    for j in range(6):
        h = 1e-3 if j < 3 else 1e-2
        e = np.zeros(6); e[j] = h
        J[:, j] = (px(q0 + e) - px(q0 - e)) / (2 * h)
    if not np.all(np.isfinite(J)):
        return float("inf")
    C = np.linalg.pinv(J.T @ J) * max(float(f["rms"]), 1.0) ** 2
    v = q0[3:]; g = np.r_[np.zeros(3), v / max(np.linalg.norm(v), 1e-9)]
    return 3.6 * float(np.sqrt(max(g @ C @ g, 0.0)))


def no_depth(P, f):
    """SPEED_CAP: the flight has no reliable speed and bounce place."""
    k = 3.6 * float(np.linalg.norm(f["v0"]))
    return bool(not np.isfinite(k) or k > VMAX or speed_sd(P, f) > DEPTH_SD)


def speed_cap(orig):
    """Wraps ball_3d.fit_window: marks each flight with noDepth (see SPEED_CAP)."""
    def fit_window(mid, rows, w0, w1, t_ref, debug=None):
        import ball_3d, ball_events
        out = orig(mid, rows, w0, w1, t_ref, debug)
        P = ball_3d.camera(ball_events.court_H(mid, t_ref))[0]
        for f in out.get("flights", []):
            f["noDepth"] = int(no_depth(P, f))
        return out
    fit_window._s3 = True
    return fit_window


def chain_skip(fn):
    """Wraps shot_chain.usable / lob_ok: a noDepth flight is not usable (no speed, no bounce place)."""
    def g(f, *a, **k):
        return False if f.get("noDepth") else fn(f, *a, **k)
    g._s3 = True
    return g


GUARD_SPEED = os.environ.get("GUARD_SPEED") in ("1", "B")
GUARD_B_ONLY = os.environ.get("GUARD_SPEED") == "B"      # lap 16: the mark only for the references of rule B
GUARD_LOG = []        # (f0, f1, old mark) of the flights that the guard does not judge


def _pick(full_mark, sub):
    """The mark of a flight that is in the list without the long no-depth flights: from that list (the same order)."""
    m = next(sub)
    return "A" if full_mark == "A" else m


def guard_speed(judge):
    """GUARD_SPEED (S3 lap 15): wraps ball_guard.judge. A flight with no depth (no_depth) gets no mark A and is no
    reference of rule B: the guard judges it only as a short piece. REJECTED on far (2027-01-02): wrong places 6 -> 19,
    coverage -2.8 on bench A: the loose balls of rule A have no depth too. Keep it off."""
    def g(fls, P):
        nd = [no_depth(P, dict(t0=f["f0"] / 60.0, t1=f["f1"] / 60.0, n=f["n"], p0=f["p0"], v0=f["v0"], rms=f["rms"]))
              for f in fls]
        if GUARD_B_ONLY:                       # mark A as before; a long no-depth flight is no reference of rule B
            import ball_guard
            full = judge(fls, P)
            long_nd = [x and (f["f1"] - f["f0"]) / 60.0 >= ball_guard.SWING_S for f, x in zip(fls, nd)]
            rest = [f for f, x in zip(fls, long_nd) if not x]
            sub = iter(judge(rest, P) if rest else [])
            return [full[i] if long_nd[i] else _pick(full[i], sub) for i in range(len(fls))]
        keep = [f for f, x in zip(fls, nd) if not x]
        sub = judge(keep, P) if keep else []
        it = iter(sub)
        out = []
        for f, x in zip(fls, nd):
            if x:
                out.append("")
                GUARD_LOG.append((f["f0"], f["f1"]))
            else:
                out.append(next(it))
        return out
    g._s3 = True
    return g


HIT_DB, HIT_PRE, HIT_POST, HIT_N, HIT_S = 9.0, 0.05, 0.20, 6, 0.15


def hit_shots(flights, events, audio):
    """HIT_SHOT (S3 lap 17): marks hitShot = 1 on each flight that usable() rejects, but that starts at a hit event with
    a loud audio hit (HIT_DB or more from HIT_PRE s before to HIT_POST s after the event), has HIT_N finds and HIT_S s
    or more, a finite fit, and a direction along the court opposite to the flight before it. A hit that the video sees
    and the sound confirms is a fact; the chain would drop it only for the bad fit of the flight after it.
    Returns the count of marked flights. REJECTED (lap 17, 2027-01-02, Oksana far + guard): 19 flights marked, no winner
    changes; the 2 target points fail for other reasons (a continuity test; a shot that exists)."""
    import shot_chain
    a = np.asarray(audio, float).reshape(-1, np.asarray(audio).shape[-1] if np.asarray(audio).ndim == 2 else 1)
    at, adb = (a[:, 0], a[:, 1]) if a.shape[1] > 1 else (a[:, 0], np.full(len(a), 99.0))
    n = 0
    for i, f in enumerate(flights):
        if shot_chain.usable(f) or f.get("ev0") is None or events[f["ev0"]]["kind"] != "hit":
            continue
        te = float(events[f["ev0"]]["t"])
        if not np.any((at >= te - HIT_PRE) & (at <= te + HIT_POST) & (adb >= HIT_DB)):
            continue
        if f["n"] < HIT_N or f["t1"] - f["t0"] < HIT_S or not np.all(np.isfinite(f["v0"])) or not np.all(np.isfinite(f["p0"])):
            continue
        prev = [g for g in flights[:i] if g["t1"] <= f["t0"] + 1e-6]
        if not prev or float(prev[-1]["v0"][1]) * float(f["v0"][1]) >= 0:
            continue
        f["hitShot"] = 1
        n += 1
    return n


def chain_hit(fn):
    """Wraps shot_chain.usable: a flight with hitShot is usable (see hit_shots)."""
    def g(f, *a, **k):
        return True if f.get("hitShot") else fn(f, *a, **k)
    g._s3 = True
    return g


LAST_LOG = []         # (end of the kept track, start of the joined piece, finds) for the lab
HIT_DT, HIT_RMS = 0.10, 1.2        # s around the middle of the two segments; allowed rms growth of the joint fit


def sim_pv(p0, v0, ts, drag=None, dt=1 / 60):
    """ball_3d.simulate, with the velocity too: positions and velocities at the times ts (sorted, s, from 0)."""
    import ball_3d
    drag = ball_3d.DRAG if drag is None else drag
    P, V, p, v, t = [], [], np.array(p0, float), np.array(v0, float), 0.0
    gz = np.array([0, 0, ball_3d.G])
    for tt in ts:
        while t < tt - 1e-9:
            h = min(dt, tt - t)
            a1 = -drag * np.sqrt(v @ v) * v - gz
            vm = v + 0.5 * h * a1
            a2 = -drag * np.sqrt(vm @ vm) * vm - gz
            p, v, t = p + h * vm, v + h * a2, t + h
        P.append(p.copy())
        V.append(v.copy())
    return np.array(P).reshape(-1, 3), np.array(V).reshape(-1, 3)


def joint_fit(P, rows, t_hit, a_state):
    """rows: path rows (frame, x, y, ...) of both flights, frame 0 = the start of the first. Contact time th (s from the
    first row). a_state: (p0, v0) of the first flight at its start (the init). Returns (p0A, v0A, contact, vB, rms)."""
    import ball_3d
    from scipy.optimize import least_squares
    ts, xy = (rows[:, 0] - rows[0, 0]) / 60.0, rows[:, 1:3].astype(np.float64)
    a = ts < t_hit
    if a.sum() < 4 or (~a).sum() < 4:
        return None
    tb = ts[~a] - t_hit

    def model(q):
        pa = ball_3d.simulate(q[:3], q[3:6], [t_hit])[0]
        XA = ball_3d.simulate(q[:3], q[3:6], ts[a])
        XB = ball_3d.simulate(pa, q[6:9], tb)
        return XA, XB, pa

    def res(q):
        XA, XB, _ = model(q)
        return np.concatenate([(ball_3d.project(P, XA) - xy[a]).ravel(), (ball_3d.project(P, XB) - xy[~a]).ravel()])
    pA, vA = np.asarray(a_state[0], float), np.asarray(a_state[1], float)
    (pc,), (vc,) = sim_pv(pA, vA, [t_hit])
    # the first guess of vB: the straight line in 3D is not known; take the mirror of vA along y (a hit sends it back)
    q0 = np.concatenate([pA, vA, [vc[0], -vc[1], max(vc[2], 0.0)]])
    r = least_squares(res, q0, loss="soft_l1", f_scale=3.0, max_nfev=30)
    e = res(r.x).reshape(-1, 2)
    _, _, pc = model(r.x)
    return r.x[:3], r.x[3:6], pc, r.x[6:9], float(np.sqrt((e ** 2).sum(1).mean()))


def hit_split(orig):
    """Wraps ball_3d.flights: the joint fit at each hit (see HIT_SPLIT)."""
    def flights(path, kk, P, Hm=None, min_pts=8, free=None):
        base = len(free) if free is not None else 0
        out = orig(path, kk, P, Hm, min_pts, free)
        HIT_LOG.append(0)
        for i in range(len(out) - 1):
            A, B = out[i], out[i + 1]
            if A["cut1"] != B["cut0"] or A.get("prior") or B.get("prior") or A.get("split") or B.get("split"):
                continue
            if float(A["v0"][1]) * float(B["v0"][1]) >= 0:            # no change of direction: a bounce, not a hit
                continue
            rows = path[(path[:, 0] >= A["f0"]) & (path[:, 0] <= B["f1"])]
            kmid = 0.5 * (A["f1"] + B["f0"])                           # frames
            best = None
            for d in np.arange(-HIT_DT, HIT_DT + 1e-9, 1 / 30):
                th = (kmid - A["f0"]) / 60.0 + d
                r = joint_fit(P, rows, th, (A["p0"], A["v0"]))
                if r is not None and (best is None or r[4] < best[1][4]):
                    best = (th, r)
            if best is None:
                continue
            th, (pA, vA, pc, vB, rms) = best
            sep = np.sqrt((A["rms"] ** 2 * A["n"] + B["rms"] ** 2 * B["n"]) / (A["n"] + B["n"]))
            if rms > HIT_RMS * sep + 0.5:
                continue
            tA1 = (A["f1"] - A["f0"]) / 60.0
            tB0, tB1 = (B["f0"] - A["f0"]) / 60.0 - th, (B["f1"] - A["f0"]) / 60.0 - th
            if tB0 < 0:                                                # the contact is after the first find of B
                continue
            (pB0,), (vB0,) = sim_pv(pc, vB, [tB0])
            newA = dict(p0=pA, v0=vA, p1=ball_3d_sim(pA, vA, tA1), rms=rms, hitSplit=1, hitT=float(A["f0"] + th * 60))
            newB = dict(p0=pB0, v0=vB0, p1=ball_3d_sim(pc, vB, tB1), rms=rms, hitSplit=1, hitT=float(A["f0"] + th * 60))
            for k, new in ((i, newA), (i + 1, newB)):
                if not out[k].get("anchored"):
                    out[k].update(new)
                if free is not None and base + k < len(free):
                    free[base + k].update({x: (np.array(v, float) if isinstance(v, np.ndarray) else v) for x, v in new.items()})
            HIT_LOG[-1] += 1
        return out
    flights._s3 = True
    return flights


HIT_LOG = []          # the number of changed hits in each call (for the lab)


def ball_3d_sim(p0, v0, t):
    import ball_3d
    return ball_3d.simulate(p0, v0, [t])[0]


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


def fit_edge(work, n, blobs=None):
    """blobs: the ball file of the run. detect.py gives it: when detect.py runs as the main script, "import detect" is a
    second copy of the module with no match range, so its ball_window names the file of the full video."""
    import ball_coverage, detect, lab
    f = os.path.join(work, "overlay.json")
    ov = json.load(open(f))
    d, ft, _, _, path = ball_coverage.stage_rows(work, blobs or lab.blob_file(work, *detect.ball_window(n)))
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


def _speed(base, k):
    """Ball speed at shown place k (px a picture) from the shown places next to it (at most 3 pictures away); 0 if none."""
    v = [np.hypot(*(base[j, 1:] - base[k, 1:])) / ((abs(base[j, 0] - base[k, 0])) * 60) for j in (k - 1, k + 1)
         if 0 <= j < len(base) and 0 < abs(base[j, 0] - base[k, 0]) <= 3.5 / 60]
    return max(v) if v else 0.0


def _reach(base, t, x, y):
    """GAP_GATE: can the ball reach (x, y) at time t from the nearest shown place?"""
    i = int(np.searchsorted(base[:, 0], t))
    nb = [k for k in (i - 1, i) if 0 <= k < len(base)]
    if not nb:
        return False
    k = min(nb, key=lambda j: abs(base[j, 0] - t))
    v = max(_speed(base, j) for j in nb)
    return np.hypot(x - base[k, 1], y - base[k, 2]) <= abs(base[k, 0] - t) * 60 * v * 1.5 + 10


def gap_show(work, n):
    """GAP_SHOW (see above): path finds in the short gaps between two flights become shown places."""
    import ball_coverage, detect, lab
    f = os.path.join(work, "overlay.json")
    ov = json.load(open(f))
    start, dur = detect.ball_window(n)
    d, ft, _, _, path = ball_coverage.stage_rows(work, lab.blob_file(work, start, dur))
    shown = {round(b[0], 3) for b in ov["ball"]}
    t0 = np.sort([fl["t0"] for fl in ov["flights"]])
    t1 = np.sort([fl["t1"] for fl in ov["flights"]])
    inside = lambda t: any(fl["t0"] - 1e-4 <= t <= fl["t1"] + 1e-4 for fl in ov["flights"])
    base = np.array(sorted((b[0], b[1], b[2]) for b in ov["ball"]), float).reshape(-1, 3)
    add = {}
    for i in np.flatnonzero(path):
        t = round(float(ft[i]), 3)
        if t in shown:
            continue
        a, b = t1[t1 < t], t0[t0 > t]
        if not len(a) or not len(b) or (b[0] - a[-1]) * 60 > GAP_N + 0.5 or inside(t):
            continue
        if GAP_GATE and not _reach(base, t, d[i, 1], d[i, 2]):
            continue
        if t not in add or d[i, 4] > add[t][0]:
            add[t] = (float(d[i, 4]), [t, round(float(d[i, 1]), 1), round(float(d[i, 2]), 1)])
    ov["ball"] = sorted(ov["ball"] + [v[1] for v in add.values()], key=lambda q: q[0])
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
    if KINK_PX:
        import ball_3d
        if not getattr(ball_3d.kinks, "_s3", False):
            ball_3d.kinks = kink_px(ball_3d.kinks)
    if MOVE_NET:
        import ball_tracks
        if not getattr(ball_tracks._moving, "_s3", False):
            ball_tracks._moving = move_net(ball_tracks._moving)
    if LAST_LINK:
        import ball_3d
        if not getattr(ball_3d.moving, "_s3", False):
            ball_3d.moving = last_link(ball_3d.moving)
    if GUARD_SPEED:
        import ball_guard
        if not getattr(ball_guard.judge, "_s3", False):
            ball_guard.judge = guard_speed(ball_guard.judge)
    if SPEED_CAP:
        import ball_3d, ball_full, shot_chain
        if not getattr(ball_3d.fit_window, "_s3", False):
            ball_3d.fit_window = speed_cap(ball_3d.fit_window)
            if getattr(ball_full, "fit_window", None) is not None:
                ball_full.fit_window = ball_3d.fit_window
        if not getattr(shot_chain.usable, "_s3", False):
            shot_chain.usable, shot_chain.lob_ok = chain_skip(shot_chain.usable), chain_skip(shot_chain.lob_ok)
    if HIT_SPLIT:
        import ball_3d
        if not getattr(ball_3d.flights, "_s3", False):
            ball_3d.flights = hit_split(ball_3d.flights)
    if HIT_STORY:
        import ball_3d
        if not getattr(ball_3d.more_kinks, "_s3", False):
            ball_3d.more_kinks = hit_story(ball_3d.more_kinks)
    if LINK_BACK:
        import ball_tracks, ball_3d, ball_events
        if not getattr(ball_tracks.link, "_s3", False):
            new = link_back(ball_tracks.link)
            ball_tracks.link = ball_3d.link = ball_events.link = new
    edge = FIT_EDGE and not getattr(detect, "FIT_EDGE", False)       # detect.py runs fit_edge itself when its switch is on
    if (edge or GAP_SHOW) and not getattr(detect.write_overlay, "_s3", False):
        orig = detect.write_overlay

        def write_overlay(work, n, full, serves, net_ev=()):
            orig(work, n, full, serves, net_ev)
            if edge:
                fit_edge(work, n)
            if GAP_SHOW:
                gap_show(work, n)
        write_overlay._s3 = True
        detect.write_overlay = write_overlay
