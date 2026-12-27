"""S5 court rule: the score of run_yana.py (yana_off.json, yana_on.json). Reads only; truth.py, count only (m1220 is
held out). For each part: the rows, the rows of the second pass, the reads that differ from today ("ctx"), the server
end right against the user's point (today and the part), the time of each row (from the progress marks: the first
pass of each row, then the second pass of each second-pass row). Then the table of each row (off, on, the second pass
in both, the user's server), the rows that change between off and on, and the stop check: a server end that is right
with the court rule off and wrong or lost (no end) with it on.
Usage: score_yana.py [out dir]"""
import json, os, sys

sys.path.insert(0, r"C:\w\banana-shot\.claude\worktrees\s5-truth\tools\auto-analysis")
import truth as T

B = sys.argv[1] if len(sys.argv) > 1 else r"D:\bananashot-lab\ws\s5\courtapp"


def part(name, pts):
    f = os.path.join(B, name + ".json")
    if not os.path.exists(f):
        return None
    d = json.load(open(f))
    m = d.get("marks", [])
    sel = [r["start"] for r in d["rows"]]
    n = len(sel)
    first = {sel[i]: round(m[i + 1][0] - m[i][0], 2) for i in range(n) if i + 1 < len(m)}
    sec = d.get("secondRows", [])
    idx = {r["i"]: r["start"] for r in d["rows"]}
    second = {}
    if len(sec) == d["secondPass"]:
        for j, i in enumerate(sec):
            if n + j + 1 < len(m):
                second[idx[i]] = round(m[n + j + 1][0] - m[n + j][0], 2)
    rows = {}
    for r in d["rows"]:
        p = T.point_at(r["start"] + 1, pts)
        rows[r["start"]] = dict(n=None if p is None else p.n, truthNear=None if p is None else p.serverNear,
                                today=r["ctx"], read=r["read"], sure=r.get("sure"), second=r.get("second"),
                                firstS=first.get(r["start"]), secondS=second.get(r["start"]))
    return d, rows


def main():
    pts = T.load("m1220")
    out = {}
    got = {}
    for name in ("yana_off", "yana_on"):
        x = part(name, pts)
        if x is None:
            out[name] = "missing"
            continue
        d, rows = x
        got[name] = rows
        known = [r for r in rows.values() if r["truthNear"] is not None]
        out[name] = dict(singlesCourt=d.get("singlesCourt"), rows=len(rows), secondPass=d["secondPass"], secondRead=d["secondRead"],
                         stepSeconds=round(d["stepSeconds"], 1), courtSeconds=d["courtSeconds"],
                         differFromToday=[(s, r["n"], r["today"], r["read"]) for s, r in rows.items() if r["today"] != r["read"]],
                         endRightToday=sum(r["today"][0] == r["truthNear"] for r in known),
                         endRight=sum(r["read"][0] == r["truthNear"] for r in known), endKnown=len(known),
                         firstPassS=round(sum(r["firstS"] or 0 for r in rows.values()), 1),
                         secondPassS=round(sum(r["secondS"] or 0 for r in rows.values()), 1),
                         secondTimesMatched=sum(r["secondS"] is not None for r in rows.values()) == d["secondPass"])
    if len(got) == 2:
        off, on = got["yana_off"], got["yana_on"]
        out["changedOffToOn"] = [(s, off[s]["n"], off[s]["read"], on[s]["read"], off[s]["second"], on[s]["second"]) for s in off if off[s]["read"] != on[s]["read"]]
        out["STOP_rightToWrongOrLost"] = [(s, off[s]["n"], on[s]["read"]) for s in off if off[s]["truthNear"] is not None
                                          and off[s]["read"][0] == off[s]["truthNear"] and on[s]["read"][0] != off[s]["truthNear"]]
        out["table"] = [dict(start=s, point=off[s]["n"], user=off[s]["truthNear"], today=off[s]["today"], off=off[s]["read"], on=on[s]["read"],
                             secondOff=off[s]["second"], secondOn=on[s]["second"], offS=[off[s]["firstS"], off[s]["secondS"]],
                             onS=[on[s]["firstS"], on[s]["secondS"]]) for s in off]
        out["secondOnlyOn"] = [s for s in off if on[s]["second"] and not off[s]["second"]]
        out["secondOnlyOff"] = [s for s in off if off[s]["second"] and not on[s]["second"]]
    json.dump(out, open(os.path.join(B, "score_yana.json"), "w"), indent=1)
    print(json.dumps(out, indent=1))


if __name__ == "__main__":
    main()
