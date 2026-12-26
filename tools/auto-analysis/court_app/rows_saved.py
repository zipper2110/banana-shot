"""S5 court into the app (2026-12-26), saved data, no model run: in which serve step rows of a singles match does the far
player change with the court rule (RoughServe.nearFar with a court map), and does the serve read of the row change?

Input: the saved people of the app serve step (ServeLabMain output: the rows, the people of the 3 pictures of each row)
and a court: the lab court_track.json of the match (10 s windows, H = 1920 px frame to court m; read only).
The rules are copies of RoughServe.nearFar (with and without the court) and RoughServe.singles (first pass only; the
second pass has no saved people). Reads only. Usage: rows_saved.py <app_people.json> <court_track.json> <out.json>
"""
import json, sys
import numpy as np

HW, HL = 10.97 / 2, 23.77 / 2
UP, SIDE_DX, FAR_TRACK_PX, FAR_MIN_PX = 0.5, 40.0, 150.0, 80.0


def court_of(path):
    ok = [c for c in json.load(open(path)) if c['ok']]

    def H(s):
        c = [x for x in ok if x['t0'] <= s < x['t1']] or [min(ok, key=lambda x: abs(x['t0'] + 5 - s))]
        return np.array(c[0]['H'])
    return H


def to_m(H, x, y):
    p = H @ np.array([x, y, 1.0])
    return p[0] / p[2], p[1] / p[2]


def outside(m):
    return float(np.hypot(max(0.0, abs(m[0]) - HW), max(0.0, abs(m[1]) - HL)))


def cx(p): return (p[0] + p[2]) / 2
def hgt(p): return p[3] - p[1]


def wrist_up(p):
    k = p[5:]
    x = lambda i: k[3 * i]; y = lambda i: k[3 * i + 1]; c = lambda i: k[3 * i + 2]
    if min(c(5), c(6), c(11), c(12)) < 0.3 or max(c(9), c(10)) < 0.3:
        return float('nan')
    torso = np.hypot((x(5) + x(6)) / 2 - (x(11) + x(12)) / 2, (y(5) + y(6)) / 2 - (y(11) + y(12)) / 2) + 1e-3
    wr = min(y(i) for i in (9, 10) if c(i) > 0.3)
    return ((y(5) + y(6)) / 2 - wr) / torso


def near_far(people, w, h, H=None):
    near = [p for p in people if p[4] > 0.5 and p[3] > 0.45 * h]
    if not near:
        return None, None
    r = max(near, key=hgt)  # max keeps the first of a tie, as maxByOrNull
    if hgt(r) < 150:
        return None, None
    mid = w / 2
    c = [p for p in people if p[4] > 0.4 and p[3] < r[1] + 0.5 * hgt(r) and 40 < hgt(p) < 0.7 * hgt(r) and abs(cx(p) - mid) < 620]
    if not c:
        return r, None
    if H is None:
        return r, min(c, key=lambda p: abs(cx(p) - mid))
    return r, min(c, key=lambda p: (outside(to_m(H, cx(p), p[3])), abs(cx(p) - mid)))


def singles(frames, w, h, H=None):
    nu, far, dx = [], [], []
    for ds, people in sorted(frames, key=lambda f: f[0]):
        r, fr = near_far(people, w, h, H)
        if r is not None: nu.append(wrist_up(r))
        if fr is not None: far.append(fr)
        if r is not None and fr is not None and ds <= 0: dx.append(cx(r) - cx(fr))
    far_x = float(np.median([cx(p) for p in far])) if far else 0.0
    fu = [wrist_up(p) for p in far if abs(cx(p) - far_x) <= FAR_TRACK_PX and hgt(p) >= FAR_MIN_PX]
    nmax = max([v for v in nu if np.isfinite(v)], default=-9.0)
    fmax = max([v for v in fu if np.isfinite(v)], default=-9.0)
    near = None if max(nmax, fmax) < UP else nmax > fmax
    d = float(np.median(dx)) if dx else 0.0
    side = None if near is None or abs(d) < SIDE_DX else ('deuce' if d > 0 else 'ad')
    return near, side


def main():
    app, court, out = sys.argv[1:4]
    j = json.load(open(app))
    H = court_of(court)
    times = {int(k): v for k, v in j['pictureTimes'].items()}
    w, h = 1920, 1080
    rows = []
    for r in j['rows']:
        a = round(r['start'])
        frames = []
        for ds in (-1, 0, 1):
            s = a + ds
            k = min(times, key=lambda q: abs(times[q] - (s + 0.5)), default=None)
            if k is None or abs(times[k] - (s + 0.5)) > 1.0:
                continue
            frames.append((ds, j['people'][str(k)]))
        Hr = H(r['start'])
        changed = []
        for ds, people in frames:
            _, f0 = near_far(people, w, h)
            _, f1 = near_far(people, w, h, Hr)
            if f0 is not f1:
                changed.append(dict(ds=ds, old=None if f0 is None else [round(v) for v in f0[:4]] + [round(outside(to_m(Hr, cx(f0), f0[3])), 1)],
                                    new=None if f1 is None else [round(v) for v in f1[:4]] + [round(outside(to_m(Hr, cx(f1), f1[3])), 1)]))
        old = singles(frames, w, h)
        new = singles(frames, w, h, Hr)
        rows.append(dict(start=r['start'], saved=[r['near'], r['side']], old=list(old), new=list(new), changedPictures=changed))
    ch = [x for x in rows if x['changedPictures']]
    diff = [x for x in rows if x['old'] != x['new']]
    same_saved = sum(1 for x in rows if x['old'] == x['saved'])
    json.dump(dict(rows=len(rows), replayEqualsSaved=same_saved, changedRows=ch, readChanged=diff), open(out, 'w'), indent=1)
    print(f'rows {len(rows)}, replay = saved read {same_saved}, rows with a changed far pick {len(ch)}, rows with a changed read {len(diff)}')
    for x in ch:
        print(x['start'], x['old'], '->', x['new'], x['changedPictures'])


if __name__ == '__main__':
    main()
