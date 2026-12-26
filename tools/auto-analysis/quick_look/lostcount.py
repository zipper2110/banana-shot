"""Quick-look fix 1: how often a player of the trigger pass falls under LOST (0.3) after a picture with the player at
LOST or more (the saved trigger pictures of a full deep-search run). Each such picture gets one extra detector call
with the fix (an upper count: a picture with a planned detector call needs none). Reads only. Usage: lostcount.py file..."""
import json, sys
LOST = 0.3
for f in sys.argv[1:]:
    j = json.load(open(f))
    tr = j['trigger']
    n = len(tr)
    ev = {0: 0, 1: 0}
    both = 0
    gaps_break = 0
    for a, b in zip(tr, tr[1:]):
        if b[0] - a[0] > 1.5 or b[0] <= a[0]:
            gaps_break += 1
            continue
        hit = False
        for s in (0, 1):
            pa, pb = a[1 + s], b[1 + s]
            if pa and pb and len(pa) > 4 and len(pb) > 4 and pa[4] >= LOST and pb[4] < LOST:
                ev[s] += 1; hit = True
        both += hit
    print(f"{f.split('/')[-1]}: trigger pictures {n}, detector calls {j['detectorCalls']} (trigger + dense), gaps {j['gaps']}, "
          f"falls under LOST: near {ev[0]}, far {ev[1]}, pictures with a fall {both} (= extra calls, upper count); "
          f"pass breaks {gaps_break}")
