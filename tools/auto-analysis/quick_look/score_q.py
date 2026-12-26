"""Quick-look fix 1: the score of the finds of full deep-search runs (DeepSpeedCheckMain output). Truth: truth.py
(s5-truth checkout), the user's marked points; each find gets truth.serve_class: point / first_serve / none_mark /
none (false). Only the finds of the deep search; curve suggestions are not in these files. Also the found point
numbers and the detector calls. Reads only. Usage: score_q.py <mid> <run.json> [<run.json> ...]"""
import json, sys, collections
sys.dont_write_bytecode = True
sys.path.insert(1, 'C:/w/banana-shot/.claude/worktrees/s5-truth/tools/auto-analysis')
import truth as T

mid, files = sys.argv[1], sys.argv[2:]
pts = T.load(mid)
nm = T.nones(mid)
mm = lambda t: f'{int(t // 60)}:{t % 60:04.1f}'
for f in files:
    j = json.load(open(f))
    c = collections.Counter()
    found = {}
    nones = []
    for x in j['finds']:
        k, hit = T.serve_class(x['toss'], x['near'], x['side'], pts, nm)
        c[k] += 1
        if k == 'point':
            for p in hit: found[p.n] = mm(x['toss'])
        if k == 'none': nones.append(mm(x['toss']))
    print(f"{f.split('/')[-1]}: finds {len(j['finds'])} ({dict(c)}), points found {sorted(found)}, false (none) {nones}, "
          f"detector calls {j['detectorCalls']}, pictures {j['pictures']}, seconds {j['seconds']:.0f}")
