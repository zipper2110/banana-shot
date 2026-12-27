"""S5 deep speed: compare 2 outputs of DeepSpeedCheckMain. Same = the same counts, finds, drops and each player of each
picture (exact floats). Use: cmp.py <a.json> <b.json>; exit 1 on a difference."""
import json, sys
a, b = (json.load(open(f)) for f in sys.argv[1:3])
bad = []
for k in ('gaps', 'gapSeconds', 'groups', 'pictures', 'detectorCalls', 'finds', 'dropped'):
    if a[k] != b[k]: bad.append(f'{k}: {a[k]} != {b[k]}' if not isinstance(a[k], list) else f'{k}: {len(a[k])} / {len(b[k])} differ')
for part in ('trigger', 'dense'):
    x, y = a[part], b[part]
    if len(x) != len(y): bad.append(f'{part}: {len(x)} / {len(y)} pictures'); continue
    d = [i for i in range(len(x)) if x[i] != y[i]]
    if d: bad.append(f'{part}: {len(d)} of {len(x)} pictures differ, first t {x[d[0]][0]}')
print(f"{sys.argv[1]} vs {sys.argv[2]}: trigger {len(a['trigger'])}, dense {len(a['dense'])} pictures, finds {len(a['finds'])}, "
      f"dropped {len(a['dropped'])}, calls {a['detectorCalls']} / {b['detectorCalls']}; seconds {a['seconds']:.1f} / {b['seconds']:.1f}")
print('SAME' if not bad else 'DIFFERENT: ' + '; '.join(bad))
sys.exit(1 if bad else 0)
