"""E22: which player is at the near end in each detected rally, with no marks and no score.

The app needs the winner as "player 1" or "player 2", not as "near end" or "far end". The score
decoder gives a state for each rally, but these states are not one consistent path: its "player 1
is near" value is right for only 30 to 66 % of the rallies (measured on pipeline.json, 2026-11-23).

Method (shirt color only, E11 and E14e):
  1. feature of a rally = median torso color of the near player minus the far player (Lab),
     with half weight for the lightness. Measured (in sample, 4 matches): full lightness and
     update rate 0.5: m1021 (hard sun and shadow) is right for 65 %; no lightness: m1030 62 %;
     weight 0.5 and rate 0.3: 100, 100, 99.4, 100 %;
  2. a running reference (near_identity.flips) gives a sign for each rally: +1 = the same
     player is near as at the reference, -1 = the players changed ends;
  3. a 2-state hidden Markov model smooths the signs: the players change ends rarely, so a
     single different sign between equal neighbors is noise. A rally with no color gets the
     state of its neighbors.
Player 1 = the player at the near end in the first rally.
Usage: python identity.py            (evaluation on the 4 singles matches against ends.json)
"""
import json, os
import numpy as np

# A106: a clothes change. Players can change shirts during a match (the iPhone video: both players at the set break
# before point 108, together with an end change). After the change the color difference is new: its cosine to the old
# reference is weak (0.52 at point 108), the sign stays, and the end change is lost for the rest of the match.
# The rule: a "break" is a place where the median feature of the BREAK_K rallies after it has a weak cosine
# (|cos| < BREAK_COS) to the median of the BREAK_K rallies before it (each block aligned to its own sign). The color
# does not link the two sides of a break. The serve does: the server changes each game, so at a game boundary the
# server stays at the same end only when the players changed ends. A break is taken as a game boundary (players change
# clothes in a break between games), and it needs a pause of BREAK_GAP or more before it (no break inside a game from
# sun and shadow). No serve on one side: the sign of the weak cosine, as before.
ID_BREAK = os.environ.get("CHAIN_ID_BREAK", "0") == "1"
BREAK_COS = 0.8        # below: not the same two shirts (the blocks of the 4 singles matches with no change: see E284)
BREAK_K = 3            # rallies with a color in each block
BREAK_GAP = 40.0       # s; a clothes change needs a pause: the 25 s rule between points with a margin (90 s at a
                       # changeover). In the 4 singles matches 7 of 451 gaps inside a game are this long (E284).

P_SWITCH = 0.04        # probability of an end change between two rallies (about one change each 2 games)
W_LAB = np.array([0.5, 1.0, 1.0])     # weight of L, a, b: sun and shadow change the lightness most
ALPHA = 0.3            # update rate of the running reference
P_RIGHT = 0.85         # probability that the sign of one rally is right


def signs(feats, alpha=None):
    """Sign of each rally against a running reference of the color difference, and its strength
    (cosine to the reference). None for a rally with no color. alpha None = ALPHA at the time of the call (E68: a
    default of alpha=ALPHA kept the value at import, so a change of identity.ALPHA had no effect)."""
    if alpha is None:
        alpha = ALPHA
    out, ref = [], None
    for d in feats:
        if d is None:
            out.append(None); continue
        d = np.asarray(d, float) * W_LAB
        if ref is None:
            ref = d.copy(); out.append((1, 1.0)); continue
        c = float(d @ ref) / (np.linalg.norm(d) * np.linalg.norm(ref) + 1e-9)
        s = 1 if c >= 0 else -1
        # E50: a weak sign moves the reference less (the same scale as in p1_near). With the full rate, one rally with
        # a cosine near 0 after a break turned the reference in m1030, and the players were swapped from there.
        a = alpha * min(1.0, abs(c) / 0.5)
        ref = (1 - a) * ref + a * s * d
        out.append((s, abs(c)))
    return out


def _aligned_median(ds):
    """Median of the weighted features ds, each turned to the sign of the first one."""
    ds = [np.asarray(d, float) * W_LAB for d in ds]
    return np.median([d if d @ ds[0] >= 0 else -d for d in ds], 0)


def _cos(a, b):
    return float(a @ b) / (np.linalg.norm(a) * np.linalg.norm(b) + 1e-9)


def breaks(feats, gaps=None):
    """A106: the rally indices where a clothes change starts, with the cosine of the two blocks: [(index, cos)].
    A candidate needs BREAK_K rallies with a color on each side, and the rallies of each block must agree with their
    median (each |cos| >= BREAK_COS): one bad color is not a break, and a block before with new shirts in it is not
    the place of the change. Candidates closer than BREAK_K rallies
    are one change; of them the split with the most uniform blocks is kept (the mean |cos| of each rally to the median
    of its block), so the break is at the first rally with the new shirts. gaps: for each rally the pause in s before
    it (None = not known); with gaps, a break needs a pause of BREAK_GAP or more after the rally with a color before."""
    idx = [i for i, f in enumerate(feats) if f is not None]
    w = {i: np.asarray(feats[i], float) * W_LAB for i in idx}
    groups = []
    for k in range(BREAK_K, len(idx) - BREAK_K + 1):
        bk, ak = idx[k - BREAK_K:k], idx[k:k + BREAK_K]
        before = _aligned_median([feats[i] for i in bk])
        after = _aligned_median([feats[i] for i in ak])
        c = _cos(before, after)
        if abs(c) >= BREAK_COS or min(abs(_cos(w[i], after)) for i in ak) < BREAK_COS:
            continue
        if min(abs(_cos(w[i], before)) for i in bk) < BREAK_COS:     # new shirts in the block before: not the place
            continue
        if gaps is not None and max((g for g in gaps[idx[k - 1] + 1:idx[k] + 1] if g is not None), default=0) < BREAK_GAP:
            continue
        fit = np.mean([abs(_cos(w[i], before)) for i in bk] + [abs(_cos(w[i], after)) for i in ak])
        if groups and k - groups[-1][-1][0] < BREAK_K:
            groups[-1].append((k, fit, c))
        else:
            groups.append([(k, fit, c)])
    return [(idx[k], c) for k, _, c in (max(g, key=lambda x: x[1]) for g in groups)]


def p1_near(feats, server_near=None, gaps=None):
    """For each rally: True if player 1 (the near player of the first rally) is at the near end.
    server_near: for each rally True / False / None, the server end of the serve detection; gaps: the pause in s before
    each rally (both used only with ID_BREAK)."""
    brk = breaks(feats, gaps) if ID_BREAK else []
    if not brk:
        return _p1_near(feats)
    out, start = [], 0
    for b, c in brk + [(len(feats), None)]:
        local = _p1_near(feats[start:b])
        if start == 0:
            out = local
        else:
            prev = out[-1]
            sb = next((server_near[j] for j in range(start - 1, -1, -1) if server_near and server_near[j] is not None), None)
            sa = next((server_near[j] for j in range(start, b) if server_near and server_near[j] is not None), None)
            change = (sb == sa) if sb is not None and sa is not None else cs < 0
            first = (not prev) if change else prev
            out += [first if x else not first for x in local]
        start, cs = b, c
    return out


def _p1_near(feats):
    """The 2-state model on one stretch of rallies with the same shirts: True if the near player of the first rally of
    the stretch is at the near end."""
    sg = signs(feats)
    n = len(sg)
    if n == 0:
        return []
    lt = np.log(np.array([[1 - P_SWITCH, P_SWITCH], [P_SWITCH, 1 - P_SWITCH]]))
    score = np.zeros((n, 2)); back = np.zeros((n, 2), int)

    def emit(i):
        if sg[i] is None:
            return np.zeros(2)
        s, c = sg[i]
        p = 0.5 + (P_RIGHT - 0.5) * min(1.0, c / 0.5)       # a weak color difference says less
        return np.log(np.array([p, 1 - p]) if s > 0 else np.array([1 - p, p]))

    score[0] = emit(0)
    for i in range(1, n):
        m = score[i - 1][:, None] + lt
        back[i] = m.argmax(0)
        score[i] = m.max(0) + emit(i)
    st = np.zeros(n, int)
    st[-1] = score[-1].argmax()
    for i in range(n - 1, 0, -1):
        st[i - 1] = back[i][st[i]]
    first = st[0]
    return [bool(s == first) for s in st]


def main():
    import lab
    for mid in ["m1015", "m1020", "m1021", "m1030"]:
        pj = json.load(open(os.path.join(lab.mdir(mid), "pipeline.json")))["rallies"]
        import chain
        cache = json.load(open(os.path.join(lab.mdir(mid), chain.COLOR_CACHE)))
        ends = json.load(open(os.path.join(lab.mdir(mid), "ends.json")))
        gt = lab.gt_points(mid)
        feats = []
        for r in pj:
            cols = cache.get(f"{int(r['start'])}_{int(r['end'])}", [])
            feats.append(np.median(np.array(cols), 0) if len(cols) >= 2 else None)
        pn = p1_near(feats)
        n = a = w = wa = 0
        for r, p in zip(pj, pn):
            if "gt" not in r or ends[r["gt"]].get("nearPlayer") is None:
                continue
            n += 1
            a += p == (ends[r["gt"]]["nearPlayer"] == "P1")
            out = gt[r["gt"]][2]
            if out in ("P1", "P2"):
                w += 1
                wa += ("P1" if (r["pNearWins"] > 0.5) == p else "P2") == out
        a, wa = max(a, n - a), max(wa, w - wa)                # player 1 of the marks can be our player 2
        print(f"{mid}: rallies {n}, near player right {100 * a / n:.1f}%, winner as a player right {100 * wa / w:.1f}% "
              f"(no color: {sum(f is None for f in feats)})", flush=True)


if __name__ == "__main__":
    main()
