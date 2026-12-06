import sys; sys.argv=[sys.argv[0]]+sys.argv[1:]
from hmm import *
import random, numpy as np
M=int(sys.argv[1]); rng=random.Random(1)
matches=[simulate(rng) for _ in range(M)]
PTS=np.array([(s[4],s[5]) for s in S])
def add_calls(L,traj,r,H):
    # amateur says the in-game point score before the serve with prob H; ASR+parser correct 90 %, else a random other score
    for t in range(L.shape[0]):
        if r.random()<H:
            true=PTS[traj[t]]
            if r.random()<0.9: o=true
            else:
                cand=[p for p in set(map(tuple,PTS)) if p!=tuple(true)]; o=np.array(r.choice(cand))
            m=np.where((PTS==o).all(1),0.9,0.1/20); L[t]*=m[:,None]
    return L
def metrics(path,post,traj,ws,sets):
    ws_=np.array(ws); true_sc=scores_after(traj); dec=replay(path,traj[0])
    return ((post.argmax(1)==ws_).mean(), np.mean([x==y for x,y in zip(true_sc,dec)]), np.mean([x[:4]==y[:4] for x,y in zip(true_sc,dec)]))
def row(name,res): r=np.array(res).mean(0); print(f"{name:55s} MPM-acc {r[0]:.3f}  full-score {r[1]:.3f}  games-sets {r[2]:.3f}",flush=True)
for acc in (0.6,0.7,0.8):
  for H in (0.0,0.2,0.5):
    for fin in (False,True):
        r=random.Random(7); res=[]
        for traj,ws,sets in matches:
            L=evidence(traj,ws,r,acc,0.6,True); L=add_calls(L,traj,r,H)
            post,path=run(L,sets if fin else None); res.append(metrics(path,post,traj,ws,sets))
        row(f"acc={acc} server+gap, score-call prob={H}, final={int(fin)}",res)
# active querying: acc .7, server+gap, final score given; ask K points
for K in (0,5,10,20):
  for strat in ('entropy','random'):
    if K==0 and strat=='random': continue
    r=random.Random(7); q=random.Random(3); res=[]
    for traj,ws,sets in matches:
        L=evidence(traj,ws,r,0.7,0.6,True)
        post,path=run(L,sets); clamp={}
        for _ in range(K):   # sequential: ask, clamp, re-decode
            if strat=='entropy':
                p=post[:,0].copy(); ent=-(p*np.log(p+1e-12)+(1-p)*np.log(1-p+1e-12))
                for t in clamp: ent[t]=-1
                t=int(ent.argmax())
            else:
                t=q.choice([i for i in range(len(ws)) if i not in clamp])
            clamp[t]=ws[t]; post,path=run(L,sets,clamp)
        res.append(metrics(path,post,traj,ws,sets))
    row(f"acc=.7 server+gap final=1, ask K={K} ({strat})",res)
