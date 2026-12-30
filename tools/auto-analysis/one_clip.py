"""One clip of a finished advanced run, with new bounds (the user, 2026-12-30: "when I move the point boundaries, the
shots outside the point should be not considered for the point and should not influence the outcome").

The app starts this script when the user moves a bound of a point in the review. It judges the clip again with the
same rules as the winners stage of detect.py (chain.evidence, the shot chain, confidence.py), on the saved files of the
work folder: the flights, the events, the net events, the audio hits and the poses. It reads no picture and writes no
file: the shirt colors stay out (chain.evidence colors=False), and the player at the near end comes from the row of the
result.

The rule (the user, 2026-12-30; S5, advanced-engine-note.md part 18): a shot counts only when its hit is inside the
bounds of the point. A hit after the new end goes with all its data; the bounce (or net, or out) of the last shot
counts up to the time cut of the rules (2.5 s) after the end (chain.cut_point). A later end (judge()): when the point
was over at the detected end (over()), the result of the detected end stays; else the rally end model selects the last
shot again with the new end.

Usage:
  python one_clip.py --work <folder> --result <result.json> --index <i> --start <s> --end <s> [--pad-before <s>]
                     [--pad-after <s>]
    --index       the row of "rallies" of the result (the server and the serve side stay as the row has them)
    --start/end   the bounds of the point in the app (s of the video)
    --pad-before  the clip time that the app put before the rally (s): the rally of the chain starts this much later
    --pad-after   the clip time that the app put after the rally (s): an end that is still the end of the import is the
                  end of the row, not a longer point (S5, 2026-12-30)
Output: one line on stdout, "@clip <json>": the new values of the row (see clip()). An error: "@error <text>", exit 1.
"""
import argparse, json, os, sys, time

MID = "job"
SAME_S = 0.01        # the app rounds a bound to 10 ms



def setup(work):
    """The settings of the run of the work folder for the chain (as detect.main), and the lab paths of the work folder."""
    import detect, lab, chain, ball_events
    for k in detect.LAB_ENV:                          # G12: the settings, not the environment
        os.environ.pop(k, None)
    cfg = detect.run_settings(os.path.join(work, "settings.json") if os.path.exists(os.path.join(work, "settings.json")) else "")
    video = json.load(open(os.path.join(work, "video.json"))).get("video") if os.path.exists(os.path.join(work, "video.json")) else ""
    lab.MATCHES[MID] = {"id": MID, "video": video}
    lab.mdir = lambda m, _o=lab.mdir: work if m == MID else _o(m)
    ball_events.COURT_TRACK = cfg["courtTrack"] or None
    chain.CHAIN, chain.END_MODEL = bool(cfg["chain"]), bool(cfg["endModel"])
    chain.sc.POSE10 = bool(cfg.get("pose10Chain"))
    return cfg


def over(ev, t_last):
    """S5 (part 18, "The point was over"): True if the last shot of the chain evidence ev ended the point: its end is
    the net, out or the own side, the ball stopped at the net before t_last, or it has 2 bounces or more."""
    import chain
    li = ev.get("last")
    if li is None:
        return False
    sh = ev["shots"][li]
    return chain.sc.shot_end(sh)[0] in ("net", "out", "own") or chain.sc.net_stop(sh, t_last) or len(sh["bounces"]) >= 2


def evidence(row, a, t_model, t_from, t_to, prob, full, serves):
    """chain.evidence of the row with start a (s) and end t_model for the rally end model, cut to t_from..t_to, and the
    shot chain evidence of its rally with the time of its last flights (pt end + time cut), or None."""
    import chain, given_rows
    got = []
    ev0 = chain.sc.evidence

    def keep(pt, nets, t_cut, p=None, *args, **kw):
        ev = ev0(pt, nets, t_cut, p, *args, **kw)
        if p is not None:                             # the chain of the rally (not of a fault before it)
            got.append((ev, pt["end"] + t_cut))
        return ev
    chain.sc.evidence = keep
    try:
        seg = [given_rows.seg(dict(row, start=a, end=t_model), prob)]
        r = chain.evidence(MID, seg, full, serves, prob=prob, given=[given_rows.serve(row)], colors=False,
                           cut=[(t_from, t_to)])[0]
    finally:
        chain.sc.evidence = ev0
    return r, (got[-1] if got else None)


def end_of(row, end, pad_after):
    """The end (s) to judge: the end of the row when end is still the end of the import (row end + pad_after; the user
    moved only the start, S5), else end."""
    return row["end"] if abs(end - pad_after - row["end"]) <= SAME_S else end


def judge(row, a, t_from, end, prob, full, serves):
    """The chain result (chain.evidence) of the row for the bounds t_from..end (s); a: the start of the rally of the
    chain. An end that is not later than the end of the row cuts the point (S5 rule 1 to 3). A later end (S5, part
    18): judge with the end of the row first; when the point was over there, that result stays, and no added hit
    counts. Else the rally end model selects the last shot with the new end."""
    t_row = row["end"]
    if end <= t_row + SAME_S:
        return evidence(row, a, t_row, t_from, end, prob, full, serves)[0]
    r, ev = evidence(row, a, t_row, t_from, t_row, prob, full, serves)
    if ev is not None and over(*ev):
        return r
    return evidence(row, a, end, t_from, end, prob, full, serves)[0]


def clip(work, result, index, start, end, pad_before=0.0, pad_after=0.0):
    """The new values of the row index of result (a dict of result.json) for the bounds start to end (s) of the point."""
    import detect, lab, chain, given_rows, confidence
    cfg = setup(work)
    row = result["rallies"][index]
    n = lab.video_seconds(work)
    prob = given_rows.curve(result, n)
    full = json.load(open(os.path.join(work, "fullflights_s0.35.json")))
    rng = detect.match_range(cfg.get("range"), n)
    _, serves = chain.segments(prob, full, cfg) if rng is None else chain.segments(prob, full, cfg, *rng)
    # The rally of the chain: the row of the detection (a later start moves it), with the rally end model of the run.
    # A start that is not later than the start of the import (the row start minus the pad) cuts nothing at the start.
    end = end_of(row, end, pad_after)
    later = start + pad_before > row["start"] + SAME_S
    a = min(start + pad_before, end) if later else row["start"]
    r = judge(row, a, start if later else float("-inf"), end, prob, full, serves)
    pp = r["pBall"]
    p1_near = row.get("p1Near")
    near_wins = None if abs(pp - 0.5) < 0.02 else bool(pp > 0.5)
    out = {
        "start": a, "end": end, "pNearWins": pp, "pBall": pp,
        "winner": None if near_wins is None or p1_near is None else ("P1" if near_wins == p1_near else "P2"),
        "confidence": max(pp, 1 - pp), "shots": r["shots"], "lastShot": r["lastShot"], "chain": r.get("chain"),
        "serveSpeedKmh": r["serveSpeed"],
    }
    confidence.apply([out], serves)
    if (out.get("chain") or {}).get("doubt"):
        out["confidentLevel"], out["confident"] = 0, False
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--work", required=True)
    ap.add_argument("--result", required=True)
    ap.add_argument("--index", type=int, required=True)
    ap.add_argument("--start", type=float, required=True)
    ap.add_argument("--end", type=float, required=True)
    ap.add_argument("--pad-before", type=float, default=0.0)
    ap.add_argument("--pad-after", type=float, default=0.0)
    a = ap.parse_args()
    t = time.time()
    try:
        result = json.load(open(a.result, encoding="utf-8"))
        out = clip(os.path.abspath(a.work), result, a.index, a.start, a.end, a.pad_before, a.pad_after)
    except Exception as e:
        print("@error " + str(e).replace("\n", " "), flush=True)
        sys.exit(1)
    out["seconds"] = round(time.time() - t, 2)
    print("@clip " + json.dumps(out, default=float), flush=True)


if __name__ == "__main__":
    main()
