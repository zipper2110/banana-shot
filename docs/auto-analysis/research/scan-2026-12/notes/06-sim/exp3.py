# Query strategy 2: ask the user "what was the score after point t?" (the full score), t = highest entropy of the decoded game/set score
import sys
from hmm import *
import random, numpy as np
M=int(sys.argv[1]); rng=random.Random(1); matches=[simulate(rng) for _ in range(M)]
GS=np.array([hash(s[:4]) for s in S])
def gamma_after(L,sets):
    # state marginals after each point, same model as run()
    T=L.shape[0]; allowed=np.ones((N,2))
    for i_,s in enumerate(S):
        for w in (0,1):
            c=SETSC[i_][w]
            if c is not None and (SETIDX[i_]>=len(sets) or tuple(sets[SETIDX[i_]])!=c): allowed[i_,w]=0
    L=L*allowed[None]
    a=np.zeros((T+1,N)); a[0,idx[(0,0,0,0,0,0,0)]]=.5; a[0,idx[(0,0,0,0,0,0,1)]]=.5
    for t in range(T):
        m=a[t][:,None]*L[t]; nxt=np.zeros(N); np.add.at(nxt,SUCC[:,0],m[:,0]); np.add.at(nxt,SUCC[:,1],m[:,1])
        if t<T-1: nxt[DONE]=0
        a[t+1]=nxt/nxt.sum()
    b=np.zeros((T+1,N)); b[T]=DONE.astype(float)
    for t in range(T-1,-1,-1):
        b[t]=(L[t]*np.stack([b[t+1][SUCC[:,0]],b[t+1][SUCC[:,1]]],1)).sum(1); b[t]/=b[t].max()
    g=a[1:]*b[1:]; return g/g.sum(1,keepdims=True)
def metrics(path,post,traj,ws):
    true_sc=scores_after(traj); dec=replay(path,traj[0])
    return ((post.argmax(1)==np.array(ws)).mean(), np.mean([x==y for x,y in zip(true_sc,dec)]), np.mean([x[:4]==y[:4] for x,y in zip(true_sc,dec)]))
for K in (0,3,5,10):
  for strat in ('entropy','uniform'):
    if K==0 and strat=='uniform': continue
    r=random.Random(7); res=[]
    for traj,ws,sets in matches:
        L=evidence(traj,ws,r,0.7,0.6,True); T=len(ws); asked=[]
        for k in range(K):
            if strat=='uniform': t=int((k+1)*T/(K+1))
            else:
                g=gamma_after(L,sets); ent=[]
                for tt in range(T):
                    p={}
                    for s_,v in zip(GS,g[tt]): p[s_]=p.get(s_,0)+v
                    pv=np.array(list(p.values())); ent.append(-(pv*np.log(pv+1e-12)).sum())
                ent=np.array(ent); ent[asked]=-1; t=int(ent.argmax())
            asked.append(t); true_next=traj[t+1]
            L=L.copy(); L[t]*= (SUCC==true_next)   # user tells the full score after point t
        post,path=run(L,sets); res.append(metrics(path,post,traj,ws))
    rr=np.array(res).mean(0); print(f"acc=.7 server+gap final=1, ask score after K={K} points ({strat}): MPM {rr[0]:.3f} full-score {rr[1]:.3f} games-sets {rr[2]:.3f}",flush=True)
