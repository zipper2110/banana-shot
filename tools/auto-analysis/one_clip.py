"""One clip of a finished advanced run, with new bounds (the user, 2026-12-30: "when I move the point boundaries, the
shots outside the point should be not considered for the point and should not influence the outcome").

The app starts this script when the user moves a bound of a point in the review. It judges the clip again with the
same rules as the winners stage of detect.py (chain.evidence, the shot chain, confidence.py), on the saved files of the
work folder: the flights, the events, the net events, the audio hits and the poses. It reads no picture and writes no
file: the shirt colors stay out (chain.evidence colors=False), and the player at the near end comes from the row of the
result.

The rule (the user, 2026-12-30; S5, advanced-engine-note.md part 18): a shot counts only when its hit is inside the
bounds of the point. The rally end model selects the last shot in the window of the row, with the later of the
detected end and the new end; a hit after the new end goes with all its data. The bounce (or net, or out) of the last
shot counts up to the time cut of the rules (2.5 s) after the end (chain.cut_point).

Usage:
  python one_clip.py --work <folder> --result <result.json> --index <i> --start <s> --end <s> [--pad-before <s>]
    --index       the row of "rallies" of the result (the server and the serve side stay as the row has them)
    --start/end   the bounds of the point in the app (s of the video)
    --pad-before  the clip time that the app put before the rally (s): the rally of the chain starts this much later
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


def clip(work, result, index, start, end, pad_before=0.0):
    """The new values of the row index of result (a dict of result.json) for the bounds start to end (s) of the point."""
    import detect, lab, chain, given_rows, confidence
    cfg = setup(work)
    row = result["rallies"][index]
    n = lab.video_seconds(work)
    prob = given_rows.curve(result, n)
    full = json.load(open(os.path.join(work, "fullflights_s0.35.json")))
    rng = detect.match_range(cfg.get("range"), n)
    _, serves = chain.segments(prob, full, cfg) if rng is None else chain.segments(prob, full, cfg, *rng)
    # The rally of the chain: the row of the detection (a later start and a later end move it; S5 rule 4), with the
    # rally end model of the run
    # A start that is not later than the start of the import (the row start minus the pad) cuts nothing at the start.
    later = start + pad_before > row["start"] + SAME_S
    a = min(start + pad_before, end) if later else row["start"]
    seg = [given_rows.seg(dict(row, start=a, end=max(row["end"], end)), prob)]
    r = chain.evidence(MID, seg, full, serves, prob=prob, given=[given_rows.serve(row)], colors=False,
                       cut=[(start if later else float("-inf"), end)])[0]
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
    a = ap.parse_args()
    t = time.time()
    try:
        result = json.load(open(a.result, encoding="utf-8"))
        out = clip(os.path.abspath(a.work), result, a.index, a.start, a.end, a.pad_before)
    except Exception as e:
        print("@error " + str(e).replace("\n", " "), flush=True)
        sys.exit(1)
    out["seconds"] = round(time.time() - t, 2)
    print("@clip " + json.dumps(out, default=float), flush=True)


if __name__ == "__main__":
    main()
