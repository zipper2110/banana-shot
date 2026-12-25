"""T3 step 4 (saved data, no model run): for each label window of the saved 10/s baseline (a_pics/base10), the far
picks that stand more than 3 m outside the doubles court, and the pictures where the court rule can change the pick.

Court: the lab court_track.json of the match (10 s windows, H = 1920 px frame to court m; read only). The court rule
(RoughServe.nearFar with a court map): the far candidates of nearFar, ordered by the metres outside the doubles court of
the box bottom middle, then by the distance to the middle; the first with a pose score above 0.4. A picture is
"changed" when the court order reaches a read pose with a score above 0.4 that is not the saved far pick; "unknown" when
it reaches a box with no saved pose first (a new pose is necessary). Reads only. Usage: windows.py [base10 dir] [out]
"""
import glob, json, os, sys
import numpy as np

BASE = sys.argv[1] if len(sys.argv) > 1 else 'D:/bananashot-lab/ws/s5/a_pics/base10'
OUT = sys.argv[2] if len(sys.argv) > 2 else 'D:/bananashot-lab/ws/s5/t3/windows.json'
D = 'D:/bananashot-lab/data'
HW, HL = 10.97 / 2, 23.77 / 2


def court_of(m):
    ct = json.load(open(f'{D}/{m}/court_track.json'))
    ok = [c for c in ct if c['ok']]

    def H(s):
        c = [x for x in ok if x['t0'] <= s < x['t1']] or [min(ok, key=lambda x: abs(x['t0'] + 5 - s))]
        return np.array(c[0]['H'])
    return H


def to_m(H, x, y):
    p = H @ np.array([x, y, 1.0])
    return p[0] / p[2], p[1] / p[2]


def outside(x, y):
    return float(np.hypot(max(0.0, abs(x) - HW), max(0.0, abs(y) - HL)))


def main():
    res = {}
    courts = {}
    for f in sorted(glob.glob(f'{BASE}/w-*.json')):
        if f.endswith('_toss.json'):
            continue
        j = json.load(open(f))
        wid = j['id']
        m = wid.split('-')[1]
        H = courts.setdefault(m, court_of(m))
        w = j['size'][0]
        mid = w / 2
        n = picks = far3 = changed = unknown = 0
        near_y = []
        ex = []
        for p in j['people']:
            if len(p) <= 3:
                continue
            n += 1
            t, boxes, read, ni, fi = p[0], p[2], {r[0]: r[5] for r in p[3]}, p[4], p[5]
            if ni < 0:
                continue
            r = boxes[ni]
            rh = r[3] - r[1]
            h = H(t)
            near_y.append(to_m(h, (r[0] + r[2]) / 2, r[3])[1])
            cand = [i for i, b in enumerate(boxes) if b[3] < r[1] + 0.5 * rh and 40 < b[3] - b[1] < 0.7 * rh and abs((b[0] + b[2]) / 2 - mid) < 620]
            dist = {i: outside(*to_m(h, (boxes[i][0] + boxes[i][2]) / 2, boxes[i][3])) for i in cand}
            if fi >= 0:
                picks += 1
                if dist[fi] > 3:
                    far3 += 1
            order = sorted(cand, key=lambda i: (dist[i], abs((boxes[i][0] + boxes[i][2]) / 2 - mid)))
            new = None
            for i in order:
                if i not in read:
                    new = 'unknown'
                    break
                if read[i] > 0.4:
                    new = i
                    break
            new = -1 if new is None else new
            if new == 'unknown':
                unknown += 1
            elif new != fi:
                changed += 1
                if len(ex) < 5:
                    ex.append([round(t, 1), round(dist[fi], 1) if fi >= 0 else None, round(dist[new], 1) if new >= 0 else None])
        res[wid] = dict(pictures=n, farPicks=picks, farOver3m=far3, changed=changed, unknown=unknown,
                        nearYMedian=round(float(np.median(near_y)), 1) if near_y else None, examples=ex)
        print(wid, res[wid])
    json.dump(res, open(OUT, 'w'), indent=1)
    need = [k for k, v in res.items() if v['farOver3m'] > 0]
    print('windows with a far pick > 3 m outside:', len(need), need)
    print('windows where the court rule can change a pick (changed or unknown > 0):', [k for k, v in res.items() if v['changed'] + v['unknown'] > 0])


if __name__ == '__main__':
    main()
