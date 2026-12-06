"""Worked analysis: exact forward-backward / Viterbi over the tennis score grammar (see notes 06-score-winner-fault.md).
Best of 3 sets, tiebreak to 7 at 6-6. Point win prob 0.5 for both players (amateur prior from the lab: server ~50 %).
Evidence per point t (all optional):
  - winner classifier with accuracy ACC, used as a calibrated likelihood;
  - server identity, seen with prob VIS, 97 % correct when seen (lab E12);
  - "long gap after the point": P=0.7 if a game ended there, 0.1 otherwise (changeovers / game ends);
  - user final score: each set's game score is enforced when that set completes, and the match must be complete at the end.
Point boundaries are assumed perfect (no missed or extra points)."""
import numpy as np, random, sys, math
GOLDEN = '--golden' in sys.argv
def norm(a,b,lim):
    if a>=lim and b>=lim:
        d=a-b
        if GOLDEN and lim==3: return (a,b)
        if abs(d)<=1: return (lim+max(d,0), lim+max(-d,0))
    return (a,b)
# state = (sA,sB,gA,gB,pA,pB,srv) ; srv = server of the current game (tiebreak: first server). DONE states have sA==2 or sB==2
idx={}; S=[]
def sid(s):
    if s not in idx: idx[s]=len(S); S.append(s)
    return idx[s]
def done(s): return s[0]==2 or s[1]==2
def point_server(s):
    sA,sB,gA,gB,pA,pB,srv=s
    if gA==6 and gB==6:
        k=pA+pB  # in collapsed deuce, k parity is preserved (we collapse by 2)
        return srv if ((k+1)//2)%2==0 else 1-srv
    return srv
def step(s,w):
    """returns (next_state, game_ended, completed_set_score or None)"""
    sA,sB,gA,gB,pA,pB,srv=s
    tb = (gA==6 and gB==6)
    pA2,pB2 = (pA+1,pB) if w==0 else (pA,pB+1)
    target = 7 if tb else 4
    win=None
    if GOLDEN and not tb and pA2+pB2==7: win = 0 if pA2>pB2 else 1
    if pA2>=target and pA2-pB2>=2: win=0
    if pB2>=target and pB2-pA2>=2: win=1
    if win is None:
        a,b = norm(pA2,pB2, 6 if tb else 3)
        return (sA,sB,gA,gB,a,b,srv), False, None
    gA2,gB2 = (gA+1,gB) if win==0 else (gA,gB+1)
    setwin=None
    if tb: setwin=win
    elif gA2>=6 and gA2-gB2>=2: setwin=0
    elif gB2>=6 and gB2-gA2>=2: setwin=1
    if setwin is None:
        return (sA,sB,gA2,gB2,0,0,1-srv), True, None
    sA2,sB2 = (sA+1,sB) if setwin==0 else (sA,sB+1)
    return (sA2,sB2,0,0,0,0,1-srv), True, (gA2,gB2)
# enumerate
for srv in (0,1): sid((0,0,0,0,0,0,srv))
i=0; SUCC=[]; GEND=[]; SETSC=[]
while i<len(S):
    s=S[i]
    row=[];ge=[];sc=[]
    for w in (0,1):
        if done(s): row.append(i); ge.append(False); sc.append(None); continue
        n,g,c=step(s,w); row.append(sid(n)); ge.append(g); sc.append(c)
    SUCC.append(row); GEND.append(ge); SETSC.append(sc); i+=1
N=len(S); SUCC=np.array(SUCC); GEND=np.array(GEND)
SRV=np.array([point_server(s) if not done(s) else -1 for s in S]); DONE=np.array([done(s) for s in S])
SETIDX=np.array([s[0]+s[1] for s in S])
def simulate(rng):
    s=sid((0,0,0,0,0,0,rng.randint(0,1))); traj=[s]; ws=[]
    while not DONE[s]:
        w=rng.randint(0,1); ws.append(w); s=SUCC[s,w]; traj.append(s)
    sets=[c for (st,w) in zip(traj[:-1],ws) for c in [SETSC[st][w]] if c is not None]
    return traj, ws, sets
def evidence(traj, ws, rng, ACC, VIS, GAP):
    T=len(ws); L=np.ones((T,N,2))
    for t in range(T):
        st=traj[t]
        if ACC is not None:
            o = ws[t] if rng.random()<ACC else 1-ws[t]
            L[t,:,o]*=ACC; L[t,:,1-o]*=(1-ACC)
        if VIS and rng.random()<VIS:
            true=SRV[st]; o = true if rng.random()<0.97 else 1-true
            m = np.where(SRV==o,0.97,0.03); L[t]*=m[:,None]
        if GAP:
            ended=GEND[st,ws[t]]; o = rng.random()<(0.7 if ended else 0.1)
            pe = np.where(GEND, 0.7 if o else 0.3, 0.1 if o else 0.9); L[t]*=pe
    return L
def run(L, sets_given, clamp=None):
    T=L.shape[0]; L=L.copy()
    if clamp:
        for t,w in clamp.items(): L[t,:,1-w]=0
    if sets_given is not None:
        # forbid completing set k with a score other than the given one
        allowed=np.ones((N,2))
        for i_,s in enumerate(S):
            for w in (0,1):
                c=SETSC[i_][w]
                if c is not None:
                    k=SETIDX[i_]
                    if k>=len(sets_given) or tuple(sets_given[k])!=c: allowed[i_,w]=0
        L=L*allowed[None]
    a=np.zeros((T+1,N)); a[0,idx[(0,0,0,0,0,0,0)]]=.5; a[0,idx[(0,0,0,0,0,0,1)]]=.5
    for t in range(T):
        m=a[t][:,None]*L[t]*0.5; nxt=np.zeros(N)
        np.add.at(nxt,SUCC[:,0],m[:,0]); np.add.at(nxt,SUCC[:,1],m[:,1])
        nxt[DONE]*=0 if t<T-1 else 1  # match cannot end before the last point
        a[t+1]=nxt/nxt.sum()
    end=np.ones(N)
    if sets_given is not None: end=DONE.astype(float)
    b=np.zeros((T+1,N)); b[T]=end
    for t in range(T-1,-1,-1):
        bb=(L[t]*0.5)*np.stack([b[t+1][SUCC[:,0]],b[t+1][SUCC[:,1]]],1)
        b[t]=bb.sum(1); b[t]/=b[t].max()
    post=[]
    for t in range(T):
        m=a[t][:,None]*L[t]*np.stack([b[t+1][SUCC[:,0]],b[t+1][SUCC[:,1]]],1)
        pw=m.sum(0); post.append(pw/pw.sum())
    post=np.array(post)
    # Viterbi (exact: argmax per successor via lexsort)
    d=np.log(a[0]+1e-300); bp=[]
    srcs=np.concatenate([np.arange(N),np.arange(N)]); wcat=np.concatenate([np.zeros(N,int),np.ones(N,int)])
    tgt=np.concatenate([SUCC[:,0],SUCC[:,1]])
    for t in range(T):
        sc=d[:,None]+np.log(L[t]+1e-300); val=np.concatenate([sc[:,0],sc[:,1]])
        order=np.lexsort((val,tgt)); tg=tgt[order]
        last=np.r_[tg[1:]!=tg[:-1],True]; sel=order[last]
        best=np.full(N,-1e300); src=np.full(N,-1); wsel=np.full(N,-1)
        best[tgt[sel]]=val[sel]; src[tgt[sel]]=srcs[sel]; wsel[tgt[sel]]=wcat[sel]
        if t<T-1: best[DONE]=-1e300
        d=best; bp.append((src,wsel))
    d=d+np.log(end+1e-300); s=int(np.argmax(d)); path=[]
    for t in range(T-1,-1,-1):
        src,wsel=bp[t]; path.append(wsel[s]); s=src[s]
    return post, np.array(path[::-1])
def scores_after(traj): return [S[x][:6] for x in traj[1:]]
def replay(ws, s0):
    s=s0; out=[]
    for w in ws: s=SUCC[s,w]; out.append(S[s][:6])
    return out
if __name__=='__main__':
    rng=random.Random(1); M=int(sys.argv[1]) if len(sys.argv)>1 and sys.argv[1].isdigit() else 30
    matches=[simulate(rng) for _ in range(M)]
    print(f"states={N}, matches={M}, mean points={np.mean([len(m[1]) for m in matches]):.0f}, golden={GOLDEN}")
    configs=[(acc,vis,gap,fin) for acc in (0.6,0.7,0.8,0.9) for (vis,gap) in ((0,False),(0.6,True)) for fin in (False,True)]
    print("acc vis gap final | raw-acc  MPM-acc  Viterbi-acc  full-score-exact  games-sets-exact  final-set-scores-right")
    for acc,vis,gap,fin in configs:
        r=random.Random(7); raw=mp=vt=sc=gm=fs=tot=0
        for traj,ws,sets in matches:
            L=evidence(traj,ws,r,acc,vis,gap)
            post,path=run(L, sets if fin else None)
            ws_=np.array(ws); T=len(ws)
            raw+= (L[:,0,:].argmax(1)==ws_).sum() if True else 0
            mp+=(post.argmax(1)==ws_).sum(); vt+=(path==ws_).sum()
            # server of first game unknown: decoded start = argmax over the two starts; compare score only (not server)
            true_sc=scores_after(traj); dec=replay(path, traj[0])
            sc+=sum(1 for x,y in zip(true_sc,dec) if x==y); gm+=sum(1 for x,y in zip(true_sc,dec) if x[:4]==y[:4]); tot+=T
            dsets=[c for c in [None]]  # final set-scores check
            s=traj[0]; got=[]
            for w in path:
                c=SETSC[s][w]; s=SUCC[s,w]
                if c is not None: got.append(c)
            fs+= (got==sets)
        print(f"{acc} {vis} {int(gap)} {int(fin)} | {raw/tot:.3f}  {mp/tot:.3f}  {vt/tot:.3f}  {sc/tot:.3f}  {gm/tot:.3f}  {fs}/{M}",flush=True)
