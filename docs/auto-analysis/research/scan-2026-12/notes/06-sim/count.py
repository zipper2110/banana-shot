# Count winner sequences of a standard (ad) game with N points that the known winner W wins.
from math import comb, log2
def count_ad(N):
    if N<4: return 0
    if N<=6: return comb(N-1, N-4)        # W wins 4-k, k=N-4 losses among first N-1
    if N%2==1: return 0                   # beyond 6 points, the game length is even
    return comb(6,3)*2**((N-8)//2)        # reach 3-3, then (N-8)/2 deuce pairs split 1-1 (2 ways each), then 2 wins
def count_golden(N):                      # no-ad / golden point, max 7 points
    return comb(N-1,N-4) if 4<=N<=7 else 0
print("N  ad-count bits | golden-count bits | unconstrained bits")
for N in range(4,15):
    a=count_ad(N); g=count_golden(N)
    print(N, a, round(log2(a),2) if a else '-', '|', g, round(log2(g),2) if g else '-', '|', N)
# Tiebreak to 7 won by W with N points: W has 7, loser k<=5 -> comb(N-1,k), N=7..12; beyond: reach 6-6 then pairs
def count_tb(N):
    if 7<=N<=12: return comb(N-1,N-7)
    if N>=14 and N%2==0: return comb(12,6)*2**((N-14)//2)
    return 0
print("tiebreak:", [(N,count_tb(N),round(log2(count_tb(N)),2)) for N in range(7,17) if count_tb(N)])
# Expected bits per point that remain when the game boundaries (points per game) are known but not the winner, p=0.5
import itertools
def dist_ad(maxN=30):
    P={}
    for N in range(4,maxN+1,1):
        c=count_ad(N)
        if c: P[N]=2*c*0.5**N
    return P
P=dist_ad(); EN=sum(N*p for N,p in P.items()); EH=sum(p*log2(2*count_ad(N)) for N,p in P.items())
print(f"ad game, p=.5: P(sum)={sum(P.values()):.4f} E[points]={EN:.2f}  bits left/game={EH:.2f}  bits left/point={EH/EN:.2f} (of 1.0)")
Pg={N:2*count_golden(N)*0.5**N for N in range(4,8)}; ENg=sum(N*p for N,p in Pg.items()); EHg=sum(p*log2(2*count_golden(N)) for N,p in Pg.items())
print(f"golden game: E[points]={ENg:.2f} bits left/game={EHg:.2f} bits/point={EHg/ENg:.2f}")
print("set score -> game-winner sequences: 6-0:",comb(5,0),"6-3:",comb(8,3),"6-4:",comb(9,4),"7-5: ",comb(10,5)//1, "(7-5 needs 5-5 then two A games: C(10,5))")
