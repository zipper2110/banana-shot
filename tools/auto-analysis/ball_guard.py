"""The guard of the ball path against objects that are not the ball in play (ball round 2, 2026-12-30). Off by default.

It judges the fitted flights of a window (ball_3d.flights). ball_3d.fit_window then removes the finds of the rejected
flights and selects the path again, so a ball that was behind the wrong object can take its place.
Rule A, a loose ball that rolls or bounces very low: gravity bends the path of a flying ball by 0.2 m or more in 0.4 s. A
rolling ball shows no bend, so the fit puts it far away (200 to 900 m on the Oksana match). A flight of LONG_S or more with
an end out of WORLD is not a flying ball.
Rule B, a racket, a hand or a head: a piece shorter than a swing (SWING_S) must meet each longer flight that is at most GAP_S
before or after it: the two paths come within MEET_M in the time between them. The ball meets both; a racket leaves the
ball at the hit, so it meets only one. A short piece at the same time as a longer flight does not meet it.
The sizes come from the time of a swing, the court and gravity, not from labels.
"""
import numpy as np

LONG_S, WORLD = 0.4, (40.0, 60.0, 30.0)             # s; m: |x|, |y|, |z|
SWING_S, GAP_S, MEET_M, SLACK_S = 0.35, 0.25, 0.6, 0.05
ROUNDS = 4


def out_of_world(fl):
    return any(abs(p[i]) > WORLD[i] or not np.isfinite(p[i]) for p in (fl["p0"], fl["p1"]) for i in range(3))


def place(fl, t):
    """The positions (m) of the flight fl (f0 in frames of 1/60 s) at the times t (s); before its start: gravity only."""
    from ball_3d import G, simulate
    s = np.asarray(t, float) - fl["f0"] / 60.0
    p, v = np.asarray(fl["p0"], float), np.asarray(fl["v0"], float)
    out = p + s[:, None] * v - 0.5 * G * s[:, None] ** 2 * np.array([0, 0, 1.0])
    if (s > 0).any():
        out[s > 0] = simulate(p, v, s[s > 0])
    return out


def distance(P, a, b, ref):
    """The smallest distance (m, at the depth of the flight ref) in the picture between the flights a and b (after a) in
    the time between them."""
    from ball_3d import project
    e, s = a["f1"] / 60.0, b["f0"] / 60.0
    t = np.arange(min(e, s) - SLACK_S, max(e, s) + SLACK_S + 1e-6, 1 / 120)
    X = np.clip(place(ref, t), [-10, -15, -5], [10, 15, 30])
    half = np.array([0.5, 0, 0])
    ppm = np.maximum(5.0, np.hypot(*(project(P, X + half) - project(P, X - half)).T))
    return float(np.min(np.hypot(*(project(P, place(a, t)) - project(P, place(b, t))).T) / ppm))


def judge(fls, P):
    """For each flight: "" (stays), "A" (a loose ball) or "B" (a racket or a body part)."""
    T = [(f["f1"] - f["f0"]) / 60.0 for f in fls]
    out = ["A" if t >= LONG_S and out_of_world(f) else "" for f, t in zip(fls, T)]
    base = [f for f, t in zip(fls, T) if t >= SWING_S and not out_of_world(f)]
    for i, f in enumerate(fls):
        if T[i] >= SWING_S:
            continue
        for g in base:
            before, after = (f["f0"] - g["f1"]) / 60.0, (g["f0"] - f["f1"]) / 60.0
            if -SLACK_S <= before <= GAP_S:
                bad = distance(P, g, f, g) > MEET_M
            elif -SLACK_S <= after <= GAP_S:
                bad = distance(P, f, g, g) > MEET_M
            else:
                bad = before < 0 and after < 0
            if bad:
                out[i] = "B"
                break
    return out


def drop(rows, path, fls, marks):
    """rows without the finds of the path in the flights with a mark."""
    m = np.zeros(len(path), bool)
    for f, k in zip(fls, marks):
        if k:
            m |= (path[:, 0] >= f["f0"]) & (path[:, 0] <= f["f1"])
    gone = {(float(a), float(x), float(y)) for a, x, y in path[m, :3]}
    return rows[np.array([(float(a), float(x), float(y)) not in gone for a, x, y in np.asarray(rows, np.float32)[:, :3]], bool)]
