"""Links ball blobs (ball_wasb.py output) into tracks and gives a coverage
figure. No ball ground truth exists, so the figure is a proxy:
"coverage" = share of the frames of the marked points that are inside a
moving track (length >= MIN_LEN frames, path >= MIN_PATH px, mean speed
>= MIN_SPEED px/frame; all px in the 1920 x 1080 frame).
"noise" = the same share for the frames that are not in a marked point
(a ball can also fly there, so this is an upper limit of the false rate).
Usage: python ball_tracks.py <match id> <start_s> <dur_s> <file tag> [file tag ...]
       (more than one tag: the blobs of all tags are merged)
"""
import os, sys
import numpy as np
import lab

MAX_GAP, MIN_LEN, MIN_PATH, MIN_SPEED = 4, 8, 60.0, 2.5
# E30: a bounce or a hit turns the ball. With a sample each second frame (a 30 fps video) the next sample is then
# outside the gate around the predicted place, the track breaks at the bounce, and the short track after the bounce
# is below MIN_LEN. TURN: if no blob is in the gate, take a blob that is not farther from the last place than the
# ball moves in that time (a turn does not make the ball faster). LEN_TIME: MIN_LEN is a time (MIN_LEN frames of
# 1/60 s), with MIN_SAMPLES samples at least. TURN=0 and LEN_TIME=0 in the environment give the rules before E30.
TURN = os.environ.get("TURN", "1") == "1"
LEN_TIME = os.environ.get("LEN_TIME", "1") == "1"
TURN_K, MIN_SAMPLES = 1.2, 5
# Ball round 1 (2026-12-30), off by default. KEEP_NEAR: a piece that moving() drops (short, or slow in the picture: a far
# ball, a ball along the line of sight) stays when its end touches the end of a kept piece in time and place. A slow
# object with no kept piece next to it (a loose ball, a rolling ball) stays out.
KEEP_NEAR = os.environ.get("BALL_KEEP_NEAR", "0") == "1"
NEAR_GAP = 12          # pictures between the two pieces (0.2 s)


def link(d, max_disp=90.0):
    """d: rows frame, x, y, score, peak. Returns a list of arrays (frame, x, y, peak)."""
    order = np.argsort(d[:, 0], kind="stable")
    d = d[order]
    open_, done = [], []
    for f in np.unique(d[:, 0]):
        cur = d[d[:, 0] == f]
        used = set()
        keep = []
        for tr in open_:
            lf, lx, ly = tr[-1][:3]
            gap = f - lf
            if gap > MAX_GAP:
                done.append(tr); continue
            if len(tr) >= 2 and tr[-1][0] > tr[-2][0]:
                dt = tr[-1][0] - tr[-2][0]
                vx, vy = (tr[-1][1] - tr[-2][1]) / dt, (tr[-1][2] - tr[-2][2]) / dt
            else:
                vx = vy = 0.0
            px, py = lx + vx * gap, ly + vy * gap
            e = np.hypot(cur[:, 1] - px, cur[:, 2] - py)
            lim = (12.0 + 0.5 * np.hypot(vx, vy) * gap) if len(tr) >= 2 else max_disp
            e[list(used)] = 1e9
            k = int(e.argmin())
            if TURN and e[k] >= lim and len(tr) >= 3:
                e2 = np.hypot(cur[:, 1] - lx, cur[:, 2] - ly)
                e2[list(used)] = 1e9
                k2 = int(e2.argmin())
                if e2[k2] < 12.0 + TURN_K * np.hypot(vx, vy) * gap:
                    k, lim = k2, 1e9
            if e[k] < lim:
                used.add(k); tr.append((f, cur[k, 1], cur[k, 2], cur[k, 4]))
            keep.append(tr)
        open_ = keep
        for k in range(len(cur)):
            if k not in used:
                open_.append([(f, cur[k, 1], cur[k, 2], cur[k, 4])])
    return [np.array(t, np.float32) for t in done + open_]


def touches(a, b):
    """True if piece b starts at most NEAR_GAP pictures after the end of piece a, at a place where the ball can be: near
    the line of a or of b through the gap, or (a turn at a bounce or a hit, only over MAX_GAP pictures: after a fast hit
    the circle is soon as large as the player) not farther than the ball moves in that time."""
    gap = b[0, 0] - a[-1, 0]
    if not 0 < gap <= NEAR_GAP:
        return False
    va = (a[-1, 1:3] - a[-min(5, len(a)), 1:3]) / max(1.0, a[-1, 0] - a[-min(5, len(a)), 0])
    vb = (b[min(4, len(b) - 1), 1:3] - b[0, 1:3]) / max(1.0, b[min(4, len(b) - 1), 0] - b[0, 0])
    d, speed = b[0, 1:3] - a[-1, 1:3], max(np.hypot(*va), np.hypot(*vb))
    return min(np.hypot(*(d - va * gap)), np.hypot(*(d - vb * gap))) < 10.0 + 0.3 * speed * gap or (gap <= MAX_GAP and np.hypot(*d) < 6.0 + speed * gap)


def moving(tracks):
    out = _moving(tracks)
    if KEEP_NEAR and out:
        ids = {id(t) for t in out}
        rest = [t for t in tracks if id(t) not in ids and len(t) >= MIN_SAMPLES]
        more = True
        while more and rest:
            more = [t for t in rest if any(touches(t, k) or touches(k, t) for k in out)]
            out += more
            rest = [t for t in rest if not any(t is m for m in more)]
    return out


def _moving(tracks):
    out = []
    for t in tracks:
        if LEN_TIME:
            if len(t) < MIN_SAMPLES or t[-1, 0] - t[0, 0] < MIN_LEN - 1:
                continue
        elif len(t) < MIN_LEN:
            continue
        path = np.hypot(np.diff(t[:, 1]), np.diff(t[:, 2])).sum()
        if path >= MIN_PATH and path / (t[-1, 0] - t[0, 0]) >= MIN_SPEED:
            out.append(t)
    return out


def merge(d, r=6.0):
    """Blobs of several scales: drop a blob that is within r px of a stronger blob of the same frame."""
    d = d[np.lexsort((-d[:, 4], d[:, 0]))]
    keep = np.ones(len(d), bool)
    f0 = 0
    for f1 in list(np.nonzero(np.diff(d[:, 0]))[0] + 1) + [len(d)]:
        for i in range(f0, f1):
            if keep[i]:
                for j in range(i + 1, f1):
                    if keep[j] and abs(d[i, 1] - d[j, 1]) < r and abs(d[i, 2] - d[j, 2]) < r:
                        keep[j] = False
        f0 = f1
    return d[keep]


def report(mid, start, dur, tags):
    d = np.concatenate([np.load(os.path.join(lab.mdir(mid), f"wasb_{int(start)}_{int(dur)}_{t}.npy")) for t in tags])
    if len(tags) > 1:
        d = merge(d)
    tr = moving(link(d))
    n = int(dur * 60)
    cov = np.zeros(n, bool)
    for t in tr:
        cov[int(t[0, 0]):int(t[-1, 0]) + 1] = True
    inp = np.zeros(n, bool)
    for a, b, _ in lab.gt_points(mid):
        if b > start and a < start + dur:
            inp[max(0, int((a - start) * 60)):max(0, min(n, int((b - start) * 60)))] = True
    print(f"{mid} {'+'.join(tags)}: blobs {len(d)}, moving tracks {len(tr)}, coverage in points {100 * cov[inp].mean():.0f}%"
          f", outside points {100 * cov[~inp].mean():.0f}%, median track {np.median([len(t) for t in tr]) if tr else 0:.0f} frames")
    return tr


if __name__ == "__main__":
    a = sys.argv[1:]
    report(a[0], float(a[1]), float(a[2]), a[3:])
