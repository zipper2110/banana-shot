"""The guard of the work/check split of the case library (case-library-process.md, step 5): the unit is the RALLY.

A rally = the cases and moments of one video that are 10 s or less apart (from the last time of one to the first time of the
next), joined in a chain.
It is found by time, never by the name of a case or a play (2 Jan 2027: cases oks-2648 and oks-2651, 3 s apart, had other play
names, so a lot put one on each side).

  python split_guard.py [--difficult <split.json>] [--ordinary <split.json>] [--out <report.json>]
Defaults: D:/bananashot-lab/ws/s2/ball/split/split.json (checkCases, workCases) and cases/ordinary/split.json (check, work).
Inputs: each cases/ball/*/case.json and cases/ordinary/*/case.json (video, pictures[].t), and the moments of
cases/ordinary/split-list.json that have no case folder yet (their match gives the video).
Exit code 1 if a rally has cases on both sides, or if an item has no side. A lot tool calls rallies() for its units and
check() after the draw, so that a wrong split stops with an error.
"""
import argparse, collections, glob, json, os, sys

LAB = "D:/bananashot-lab/"
PAD = 10.0
MATCH_VIDEO = {"Oksana": "PXL_20261224_1_Oksana.mp4", "Vlad": "PXL_20260913_1_Vlad.mp4",
               "Doubles, overcast": "PXL_20261226_2_Stas_Eli_Geo_Igor.mp4"}


def items(lab=LAB):
    """[{id, video, t0, t1, part}] of all difficult cases, ordinary cases and listed ordinary moments."""
    out, seen = [], set()
    for part, pat in (("difficult", "cases/ball/*/case.json"), ("ordinary", "cases/ordinary/*/case.json")):
        for f in sorted(glob.glob(os.path.join(lab, pat))):
            c = json.load(open(f, encoding="utf-8"))
            ts = [p["t"] for p in c["pictures"] if p.get("t") is not None]
            if ts:
                i = c.get("id") or os.path.basename(os.path.dirname(f))
                out.append(dict(id=i, video=os.path.basename(c["video"]), t0=min(ts), t1=max(ts), part=part)); seen.add(i)
    f = os.path.join(lab, "cases/ordinary/split-list.json")
    if os.path.exists(f):
        for match, M in json.load(open(f, encoding="utf-8"))["matches"].items():
            for m in M:
                if m["id"] not in seen:
                    out.append(dict(id=m["id"], video=MATCH_VIDEO[match], t0=m["t"], t1=m["t"], part="ordinary"))
    return out


def rallies(I, pad=PAD):
    """{item id: rally name}: items of one video with a gap of pad seconds or less, in a chain, share a rally."""
    R = {}
    by = collections.defaultdict(list)
    for x in I:
        by[x["video"]].append(x)
    for v, X in by.items():
        X.sort(key=lambda x: x["t0"])
        k, end = -1, None
        for x in X:
            if end is None or x["t0"] - end > pad:
                k += 1; end = x["t1"]
            else:
                end = max(end, x["t1"])
            R[x["id"]] = "%s@%d" % (v.split("_")[3].split(".")[0] if v.count("_") >= 3 else v, k)
    return R


def sides(difficult, ordinary):
    S = {}
    d = json.load(open(difficult, encoding="utf-8"))
    W = eval(d["workCases"]) if isinstance(d["workCases"], str) else d["workCases"]      # an old file keeps the list as text
    S.update({c: "check" for c in d["checkCases"]}); S.update({c: "work" for c in W})
    o = json.load(open(ordinary, encoding="utf-8"))
    S.update({c: "check" for c in o["check"]}); S.update({c: "work" for c in o["work"]})
    S.update({c: "held" for c in o.get("held", [])})
    return S


def check(I, S, pad=PAD):
    R = rallies(I, pad)
    G = collections.defaultdict(list)
    for x in I:
        G[R[x["id"]]].append(x["id"])
    mixed = {r: {i: S.get(i) for i in ids} for r, ids in G.items() if len({S.get(i) for i in ids} - {"held"}) > 1}
    none = sorted(x["id"] for x in I if x["id"] not in S)
    return dict(items=len(I), rallies=len(G), mixed=mixed, noSide=none,
                sides=dict(collections.Counter(S.get(x["id"], "none") for x in I)),
                checkRallies=sum(1 for ids in G.values() if any(S.get(i) == "check" for i in ids)))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--difficult", default=LAB + "ws/s2/ball/split/split.json")
    ap.add_argument("--ordinary", default=LAB + "cases/ordinary/split.json")
    ap.add_argument("--out")
    a = ap.parse_args()
    r = check(items(), sides(a.difficult, a.ordinary))
    if a.out:
        json.dump(r, open(a.out, "w", encoding="utf-8"), indent=1)
    print("items %d, rallies %d, rallies with a check item %d, sides %s" % (r["items"], r["rallies"], r["checkRallies"], r["sides"]))
    for k, v in r["mixed"].items():
        print("MIXED rally", k, v)
    if r["noSide"]:
        print("NO SIDE:", ", ".join(r["noSide"]))
    sys.exit(1 if r["mixed"] or r["noSide"] else 0)


if __name__ == "__main__":
    main()
