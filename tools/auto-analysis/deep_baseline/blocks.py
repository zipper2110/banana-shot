"""S5 deep search baseline: the run time estimate and the blocks of the heavy run (each block at most BLOCK_S, one java
process for one match, under its own TIME lock). Unit costs from the smoke check of 24 Dec (WebGPU, RTX 3060):
baseline 0.29 s for each picture (read 0.045 + all people 0.23 to 0.25), app deep search 1.5 s + 0.12 s for each
keyframe + 4 s for each dense group (1.5 groups assumed), the copy of the tracker 0.155 s for each keyframe and plan (4 plans).
Part A: the keyframe pass of the stage 2 runs (m1220 336.5 s, m1116 426.5 s) + 10 %. Writes blocks.json."""
import json, sys
sys.path.insert(0, 'D:/bananashot-lab/ws/s5/a_base')
import plan
B = 'D:/bananashot-lab/ws/s5/a_base'
BLOCK_S = 25 * 60
JVM_S = 12.0


def estimate():
    C = plan.contexts()
    F = json.load(open(f'{B}/frags.json'))['frags']
    est = []
    for f in F:
        c = dict(C[f['mid']]); c['rows'] = [r for i, r in enumerate(c['rows']) if i not in f['drop']]
        g = max((x for x in plan.gaps(c) if plan.over(x[0], x[1], f['t0'], f['t1'])), key=lambda x: min(x[1], f['t1']) - max(x[0], f['t0']))
        keys = min(g[1], f['t1']) - g[0]          # keyframes: about 1 each second
        secs = f['t1'] - f['t0']
        pics = secs * 60 + 1 if f['rate'] == 0 else secs * f['rate'] + 1 + secs
        base = 0.29 * pics
        app = 1.5 + 0.12 * keys + 4.0 * 1.5
        plans = 4 * 0.155 * keys
        est.append(dict(id=f['id'], mid=f['mid'], kind=f['kind'], seconds=base + app + plans, base=base, app=app, plans=plans))
    return est


def main():
    est = estimate()
    blocks = [dict(name='A', what='part A: check (10 gaps of m1220) + tracker log of all gaps of m1220 and m1116', seconds=1.1 * (336.5 + 426.5) + 60 + 3 * JVM_S)]
    for m in sorted({e['mid'] for e in est}):
        cur = None
        for e in [e for e in est if e['mid'] == m]:
            if cur is None or cur['seconds'] + e['seconds'] > BLOCK_S:
                cur = dict(name=f'B{len(blocks)}', mid=m, frags=[], seconds=JVM_S + 5.0)
                blocks.append(cur)
            cur['frags'].append(e['id']); cur['seconds'] += e['seconds']
    json.dump(blocks, open(f'{B}/blocks.json', 'w'), indent=1)
    tot = sum(b['seconds'] for b in blocks)
    by = {k: sum(e[k] for e in est) for k in ('base', 'app', 'plans')}
    print(f"fragments {len(est)}; blocks {len(blocks)}; total {tot / 60:.0f} min (part A {blocks[0]['seconds'] / 60:.0f} min; baseline {by['base'] / 60:.0f}, "
          f"app {by['app'] / 60:.0f}, tracker plans {by['plans'] / 60:.0f} min)")
    for kind in ('miss', 'serve', 'empty'):
        print(kind, f"{sum(e['seconds'] for e in est if e['kind'] == kind) / 60:.0f} min")
    for b in blocks: print(b['name'], b.get('mid', ''), len(b.get('frags', [])), f"{b['seconds'] / 60:.1f} min")


if __name__ == '__main__':
    main()
