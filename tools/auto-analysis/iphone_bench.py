"""The iPhone bench (gap program A108, E302): the detection of the iPhone dev video against the full truth of the user's
review (the user, 2026-12-08: all 133 points and the score of the project are right).

Two commands:
  truth  Makes iphone_truth.json (beside hard_cases.json) from the user's project. It only reads the project: edl.json
         (the clips), score.json (the winners, the server marks, the score override) and autodetect/ (the import record
         and the detection rows that the user deleted). It writes nothing in the project folder.
  run    Compares the rows of a chain output (result.json of a detect.py work folder or of a chain-only copy) with the
         truth. It runs no stage: it only reads rows, so it takes seconds.

The truth (iphone_truth.json):
  points   each clip of the project, in time order: n (the point number of the app), start and end (s), outcome ("P1",
           "P2" or null), fault (true for a clip with no point: in basic mode the serve fault mark is a clip with no
           winner), nearPlayer (1 or 2), winnerNear, server (1 or 2), serverNear, the score before the clip, added
           (a clip that the user added: no detection row), override (the score override after this clip).
  deleted  the detection rows that the user deleted (declined.json): false rows. warmup = before the first clip.
           The records of a rule of the run (removedBy "rule": the fault rows of item 32, the gap items, the possible points) are not
           rows that the user deleted, so they are skipped.
  The server of each clip comes from the scoring rules of the app (ScoringEngine.timeline: the server changes after
  each game, a tiebreak has its own order, a server mark sets the server of its clip and the rest of the game follows,
  a score override sets the score after its clip). The override at point 75 (3571 s, the user: the players counted
  wrong on court and went to the next game too early) is a counting error of the players, not of the detection: the
  server order after it follows the override and the server mark after it.
  The near player: the nearPlayer of the import (the detection identity: the user did not mark it). A clip that the user
  added has no detection: it takes the near player of the nearest clip of the same game.

The measures of run (a row matches a clip when the overlap is at least 50 % of the shorter span, as lab.match_points;
a row with no such clip that overlaps a fault clip by FAULT_OVERLAP s or more is a row on that fault clip):
  points found       the clips with a winner that a row matches
  false rows         rows that match no clip: in the match span, and in the warm-up (before the first clip) apart
  winners            on the found points: right, wrong, no winner, by the end (near or far: the winner of the ball)
  winners by name    the same by the player (what the app shows): the row winner through the identity map of the
                     detection players to the project players (the map that agrees with the most found points)
  identity           the found points where the near player of the row (p1Near through the map) is not the near
                     player of the truth (A106: the identity break at the clothes change, point 108)
  servers            on the found points with a server in the row: serverNear right or wrong
  fault clips        the fault clips (no point) with a row "fault" (t in the clip, +-1 s), and the fault clips that a
                     row matches as a point (a wrong point). The import of the review added no fault clips (basic
                     scoring: off by default), so the truth has only the fault clips that the user made from point
                     rows. A row fault outside them is not checked (unchecked faults): the other first-serve faults of
                     the video have no mark.
  Not sure           the rows with confidentLevel <= 0 (the "Not sure" mark of the review, PointConfidence.kt). A row is
                     wrong when it is a false row, a row on a fault clip, or a found point with no winner or the wrong
                     winner. Not sure precision = the wrong rows in Not sure / the Not sure rows. Also the recall (the
                     wrong rows that are Not sure) and the right share of the other rows.

Usage: python iphone_bench.py truth [--project <folder>] [--out <file>]
       python iphone_bench.py run [--work <folder with result.json>] [--truth <file>] [--json <out file>] [--list]
"""
import argparse, json, os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
TRUTH = os.path.join(HERE, "iphone_truth.json")
PROJECT = r"D:\bananashot-lab\app-demo\projects\iPhone 2026-03-17 (auto)"
WORK = r"D:\bananashot-lab\ws\s3\a101\out_a104def"
FAULT_PAD = 1.0
FAULT_OVERLAP = 1.0


# ---------- the score of the app (ScoringEngine.kt, structure SETS) ----------

class Match:
    """The score of a SETS match as ScoringEngine.Match: the points, games, sets, tiebreaks and the game server."""

    def __init__(self, rules):
        if rules.get("structure", "SETS") != "SETS" or rules.get("manualScoring"):
            raise ValueError("only the SETS structure with automatic scoring")
        self.r = rules
        self.p = [0, 0]
        self.g = [0, 0]
        self.s = [0, 0]
        self.tb = False
        self.tb_target = rules.get("tiebreakPoints", 7)
        self.tb_replaces = False
        self.game_server = 1
        self.ended = False

    def tb_games(self):
        n = self.r.get("gamesPerSet", 6)
        return n - 1 if self.r.get("earlyTiebreak") else n

    def sets_to_win(self):
        return self.r.get("bestOfSets", 3) // 2 + 1

    def receiver_serves(self):
        return self.tb and ((sum(self.p) + 1) // 2) % 2 == 1

    def server(self):
        return 3 - self.game_server if self.receiver_serves() else self.game_server

    def set_server(self, player):
        self.game_server = 3 - player if self.receiver_serves() else player

    def won_by(self, player):
        if self.ended:
            return
        self.p[player - 1] += 1
        if self.tb:
            self.check_tiebreak()
        else:
            self.check_game()

    def check_game(self):
        lead, top = abs(self.p[0] - self.p[1]), max(self.p)
        deuce = self.r.get("deuce", "ADVANTAGE")
        if deuce == "NO_AD":
            won = top >= 4
        elif deuce == "STAR_POINT":
            won = top >= 4 and (lead >= 2 or (lead == 1 and min(self.p) >= 5))
        else:
            won = top >= 4 and lead >= 2
        if won:
            self.win_game(1 if self.p[0] > self.p[1] else 2)

    def game_won(self, player):
        self.g[player - 1] += 1
        self.p = [0, 0]
        self.game_server = 3 - self.game_server

    def win_game(self, player):
        self.game_won(player)
        lead, top = abs(self.g[0] - self.g[1]), max(self.g)
        if top >= self.r.get("gamesPerSet", 6) and lead >= 2:
            self.complete_set(player)
        elif self.r.get("setTiebreak", True) and self.g[0] == self.g[1] == self.tb_games():
            self.tb, self.tb_target, self.tb_replaces, self.p = True, self.r.get("tiebreakPoints", 7), False, [0, 0]

    def check_tiebreak(self):
        if max(self.p) < self.tb_target or abs(self.p[0] - self.p[1]) < 2:
            return
        player = 1 if self.p[0] > self.p[1] else 2
        if self.tb_replaces:
            self.game_server = 3 - self.game_server
        else:
            self.game_won(player)
        self.complete_set(player)

    def complete_set(self, player):
        self.s[player - 1] += 1
        self.g, self.p, self.tb = [0, 0], [0, 0], False
        if max(self.s) >= self.sets_to_win():
            self.ended = True
        elif (self.r.get("finalSet") == "MATCH_TIEBREAK" and self.r.get("bestOfSets", 3) > 1
              and self.s[0] == self.s[1] == self.sets_to_win() - 1):
            self.tb, self.tb_target, self.tb_replaces, self.p = True, 10, True, [0, 0]

    def apply_override(self, o):
        if o.get("sets") is not None:
            sets = o["sets"]
            self.s = [sum(1 for x in sets if x["p1"] > x["p2"]), sum(1 for x in sets if x["p2"] > x["p1"])]
        if o.get("games") is not None:
            self.g = [max(0, o["games"]["p1"]), max(0, o["games"]["p2"])]
        if o.get("sets") is not None or o.get("games") is not None:
            self.refresh_phase()
        if o.get("points") is not None:
            self.p = [max(0, o["points"]["p1"]), max(0, o["points"]["p2"])]

    def refresh_phase(self):
        self.ended = max(self.s) >= self.sets_to_win()
        if self.ended:
            self.tb = False
        elif (self.r.get("finalSet") == "MATCH_TIEBREAK" and self.r.get("bestOfSets", 3) > 1
              and self.s[0] == self.s[1] == self.sets_to_win() - 1):
            self.tb, self.tb_target, self.tb_replaces = True, 10, True
        elif self.r.get("setTiebreak", True) and self.g[0] == self.g[1] == self.tb_games():
            self.tb, self.tb_target, self.tb_replaces = True, self.r.get("tiebreakPoints", 7), False
        else:
            self.tb = False

    def state(self):
        return {"sets": list(self.s), "games": list(self.g), "points": list(self.p), "tiebreak": self.tb}


def timeline(ids, outcomes, rules, marks, overrides):
    """(servers, scores before, games) for the clip ids in time order, as ScoringEngine.timeline with server marks:
    the servers before the first mark are a guess that starts with player 1, swapped when the first mark disagrees.
    games[i] is a game number that changes after each game (for the near player of an added clip)."""
    m = Match(rules)
    servers, before, games, marked, game = [], [], [], False, 0
    for pid in ids:
        mark = {"P1": 1, "P2": 2}.get(marks.get(pid))
        if mark:
            if not marked and m.server() != mark:
                servers = [3 - x for x in servers]
            marked = True
            m.set_server(mark)
        servers.append(m.server())
        before.append(m.state())
        games.append(game)
        g0 = (list(m.g), list(m.s))
        w = {"P1": 1, "P2": 2}.get(outcomes.get(pid))
        if w:
            m.won_by(w)
        if pid in overrides:
            m.apply_override(overrides[pid])
        if (list(m.g), list(m.s)) != g0:
            game += 1
    return (servers if marked else [None] * len(ids)), before, games


# ---------- truth ----------

def load_json(path):
    return json.load(open(path, encoding="utf-8"))


def make_truth(project):
    """The truth dict from the user's project folder (read only)."""
    edl = load_json(os.path.join(project, "edl.json"))
    score = load_json(os.path.join(project, "score.json"))
    auto = os.path.join(project, "autodetect")
    declined = load_json(os.path.join(auto, "declined.json"))["points"] if os.path.isfile(os.path.join(auto, "declined.json")) else []
    declined = [x for x in declined if x.get("removedBy") != "rule"]   # a rule record, not a row that the user deleted
    imports = sorted(f for f in os.listdir(auto) if f.startswith("import-")) if os.path.isdir(auto) else []
    swapped = [load_json(os.path.join(auto, f)).get("swapped") for f in imports]
    clips = sorted(edl["points"], key=lambda p: p["startMs"])
    ids = [p["id"] for p in clips]
    outcomes = score.get("outcomes", {})
    overrides = {k: v for k, v in (score.get("scoreOverrides") or {}).items() if not v.get("isEmpty")}
    servers, before, games = timeline(ids, outcomes, score["rules"], score.get("serverMarks") or {}, overrides)
    near = [(p.get("auto") or {}).get("nearPlayer") for p in clips]
    for i, n in enumerate(near):
        if n is None:       # an added clip: the near player of the nearest clip of the same game
            pool = [j for j in range(len(clips)) if games[j] == games[i] and near[j] is not None and (clips[j].get("auto") or {})]
            if pool:
                j = min(pool, key=lambda j: abs(clips[j]["startMs"] - clips[i]["startMs"]))
                near[i] = (clips[j]["auto"]).get("nearPlayer")
    points = []
    for i, p in enumerate(clips):
        o = outcomes.get(p["id"])
        o = o if o in ("P1", "P2") else None
        w = {"P1": 1, "P2": 2}.get(o)
        nr = near[i]
        sv = servers[i]
        d = {"n": i + 1, "id": p["id"], "start": p["startMs"] / 1000, "end": p["endMs"] / 1000, "outcome": o,
             "fault": o is None, "nearPlayer": nr, "winnerNear": (w == nr) if (w and nr) else None,
             "server": sv, "serverNear": (sv == nr) if (sv and nr) else None, "before": before[i],
             "added": not p.get("auto"), "kind": (p.get("auto") or {}).get("kind")}
        if p["id"] in overrides:
            d["override"] = overrides[p["id"]]
        if p["id"] in (score.get("serverMarks") or {}):
            d["serverMark"] = score["serverMarks"][p["id"]]
        points.append(d)
    first = points[0]["start"] if points else 0.0
    deleted = [{"start": x["pointStartMs"] / 1000, "end": x["pointEndMs"] / 1000, "rallyStart": x.get("rallyStart"),
                "rallyEnd": x.get("rallyEnd"), "kind": x.get("kind"), "warmup": x["pointEndMs"] / 1000 <= first}
               for x in sorted(declined, key=lambda x: x["pointStartMs"])]
    return {
        "version": 1,
        "video": "D:/IMG_0004.MOV",
        "project": os.path.basename(os.path.normpath(project)),
        "source": "the user's review, 2026-12-08: all 133 points and the score are right (A108)",
        "players": {"P1": score.get("player1Name"), "P2": score.get("player2Name")},
        "detectionSwapped": bool(swapped and swapped[-1]),
        "note": ("P1 and P2 are the players of the project. Compare the detection by the near end (winnerNear, "
                 "serverNear): detectionSwapped true = player 1 of the detection is P2 of the project. nearPlayer is "
                 "the import's (the detection identity; the user did not mark it). fault: a clip with no point (in "
                 "basic mode the serve fault mark). The server: the scoring rules of the app with the server marks "
                 "and the score override at point 75 (a counting error of the players)."),
        "span": [first, points[-1]["end"] if points else 0.0],
        "points": points,
        "deleted": deleted,
    }


# ---------- run ----------

def overlap_ok(a0, a1, b0, b1):
    ov = min(a1, b1) - max(a0, b0)
    short = min(a1 - a0, b1 - b0)
    return ov if short > 0 and ov / short >= 0.5 else 0.0


def best_clip(row, clips):
    """The clip with the most overlap (at least 50 % of the shorter span). Else a fault clip with an overlap of
    FAULT_OVERLAP s or more: the user can move a fault clip to the fault serve (point 96: 1.1 s of the row stay)."""
    best, out = 0.0, None
    for c in clips:
        ov = overlap_ok(row["start"], row["end"], c["start"], c["end"])
        if ov > best:
            best, out = ov, c
    if out is None:
        for c in clips:
            ov = min(row["end"], c["end"]) - max(row["start"], c["start"])
            if c["fault"] and ov >= FAULT_OVERLAP and ov > best:
                best, out = ov, c
    return out


def row_near_wins(row):
    if row.get("pNearWins") is not None and row.get("winner"):
        return row["pNearWins"] > 0.5
    if row.get("winner") in ("P1", "P2") and row.get("p1Near") is not None:
        return (row["winner"] == "P1") == row["p1Near"]
    return None


def not_sure(row):
    return row.get("confidentLevel") is not None and row["confidentLevel"] <= 0


def pct(a, b):
    return round(100.0 * a / b, 2) if b else None


def compare(truth, rows):
    clips = truth["points"]
    first = truth["span"][0]
    real = [c for c in clips if not c["fault"]]
    faults = [c for c in clips if c["fault"]]
    rows = sorted(rows, key=lambda r: r["start"])
    per_row, found = [], {}
    for r in rows:
        c = best_clip(r, clips)
        if c is None:
            kind = "warmup" if r["end"] <= first else "false"
        elif c["fault"]:
            kind = "onFault"
        elif c["n"] in found:
            kind = "split"
        else:
            kind = "point"
            found[c["n"]] = r
        wn = row_near_wins(r)
        ok = None
        if kind == "point":
            ok = None if wn is None else wn == c["winnerNear"]
        per_row.append({"start": r["start"], "end": r["end"], "kind": kind, "n": c["n"] if c else None,
                        "winnerNear": wn, "right": ok, "notSure": not_sure(r), "level": r.get("confidentLevel"),
                        "serverNear": r.get("serverNear"), "fault": (r.get("fault") or {}).get("t")})
    win = {"right": 0, "wrong": 0, "none": 0}
    srv = {"right": 0, "wrong": 0, "none": 0}
    for n, r in found.items():
        c = clips[n - 1]
        wn = row_near_wins(r)
        win["none" if wn is None else ("right" if wn == c["winnerNear"] else "wrong")] += 1
        sn = r.get("serverNear")
        if sn is None or c["serverNear"] is None:
            srv["none"] += 1
        else:
            srv["right" if sn == c["serverNear"] else "wrong"] += 1
    votes = [(r["p1Near"], clips[n - 1]["nearPlayer"]) for n, r in found.items()
             if r.get("p1Near") is not None and clips[n - 1]["nearPlayer"]]
    swapped = sum(1 for p1n, nr in votes if p1n != (nr == 1)) > len(votes) / 2
    name = {"right": 0, "wrong": 0, "none": 0}
    ident = []
    for n, r in sorted(found.items()):
        c = clips[n - 1]
        w = {"P1": 1, "P2": 2}.get(r.get("winner"))
        w = (3 - w if swapped else w) if w else None
        name["none" if w is None else ("right" if w == {"P1": 1, "P2": 2}[c["outcome"]] else "wrong")] += 1
        if r.get("p1Near") is not None and c["nearPlayer"]:
            near = (1 if r["p1Near"] else 2) if not swapped else (2 if r["p1Near"] else 1)
            if near != c["nearPlayer"]:
                ident.append(n)
    row_faults = [(r, r["fault"]["t"]) for r in rows if (r.get("fault") or {}).get("t") is not None]
    fault_hit = [c for c in faults if any(c["start"] - FAULT_PAD <= t <= c["end"] + FAULT_PAD for _, t in row_faults)]
    unchecked = [t for _, t in row_faults
                 if not any(c["start"] - FAULT_PAD <= t <= c["end"] + FAULT_PAD for c in faults) and t > first - 5]
    on_fault = sorted({p["n"] for p in per_row if p["kind"] == "onFault"})
    for p in per_row:
        p["wrong"] = p["kind"] in ("false", "warmup", "onFault", "split") or (p["kind"] == "point" and p["right"] is not True)
    match_rows = [p for p in per_row if p["kind"] != "warmup"]
    ns = [p for p in match_rows if p["notSure"]]
    sure = [p for p in match_rows if not p["notSure"] and p["level"] is not None]
    wrong = [p for p in match_rows if p["wrong"]]
    out = {
        "rows": len(rows), "rowsInMatch": len(match_rows),
        "points": len(real), "pointsFound": len(found), "recall": pct(len(found), len(real)),
        "missed": [c["n"] for c in real if c["n"] not in found],
        "falseRows": sum(1 for p in per_row if p["kind"] == "false"),
        "splitRows": sum(1 for p in per_row if p["kind"] == "split"),
        "warmupRows": sum(1 for p in per_row if p["kind"] == "warmup"),
        "precision": pct(len(found), len(match_rows)),
        "winners": win, "winnerRight": pct(win["right"], len(real)),
        "swapped": swapped, "winnersByName": name, "winnerNameRight": pct(name["right"], len(real)), "identityWrong": ident,
        "servers": srv, "serverRight": pct(srv["right"], srv["right"] + srv["wrong"]),
        "faultClips": len(faults), "faultClipsFound": [c["n"] for c in fault_hit], "faultClipsAsPoint": on_fault,
        "faultsUnchecked": len(unchecked),
        "notSure": len(ns), "notSureWrong": sum(1 for p in ns if p["wrong"]),
        "notSurePrecision": pct(sum(1 for p in ns if p["wrong"]), len(ns)),
        "notSureRecall": pct(sum(1 for p in wrong if p["notSure"]), len(wrong)),
        "sureRows": len(sure), "sureRight": pct(sum(1 for p in sure if not p["wrong"]), len(sure)),
        "wrongRows": len(wrong),
    }
    return out, per_row


def report(out, work):
    w, s = out["winners"], out["servers"]
    return "\n".join([
        f"iPhone bench of {work}",
        f"Points found: {out['pointsFound']} of {out['points']} ({out['recall']} %); missed: {out['missed']}",
        f"Rows: {out['rows']} ({out['warmupRows']} in the warm-up); in the match {out['rowsInMatch']}: false {out['falseRows']},"
        f" split {out['splitRows']}, on a fault clip {len(out['faultClipsAsPoint'])}; precision {out['precision']} %",
        f"Winners by the end: right {w['right']}, wrong {w['wrong']}, none {w['none']}: {out['winnerRight']} % of the points",
        f"Winners by name: right {out['winnersByName']['right']}, wrong {out['winnersByName']['wrong']}, none"
        f" {out['winnersByName']['none']}: {out['winnerNameRight']} %; near player not the truth on {len(out['identityWrong'])}"
        f" points {out['identityWrong'][:12]}",
        f"Servers: right {s['right']}, wrong {s['wrong']}, none {s['none']} ({out['serverRight']} %)",
        f"Fault clips: {len(out['faultClipsFound'])} of {out['faultClips']} with a row fault {out['faultClipsFound']};"
        f" as a point: {out['faultClipsAsPoint']}; row faults outside the fault clips (not checked): {out['faultsUnchecked']}",
        f"Not sure: {out['notSure']} rows, {out['notSureWrong']} wrong (precision {out['notSurePrecision']} %);"
        f" recall {out['notSureRecall']} % of {out['wrongRows']} wrong rows; the other rows {out['sureRight']} % right",
    ])


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    sub = ap.add_subparsers(dest="cmd", required=True)
    t = sub.add_parser("truth")
    t.add_argument("--project", default=PROJECT)
    t.add_argument("--out", default=TRUTH)
    r = sub.add_parser("run")
    r.add_argument("--work", default=WORK)
    r.add_argument("--truth", default=TRUTH)
    r.add_argument("--json")
    r.add_argument("--list", action="store_true", help="print each wrong row")
    a = ap.parse_args(argv)
    if a.cmd == "truth":
        out = os.path.normcase(os.path.abspath(a.out))
        if out.startswith(os.path.normcase(os.path.abspath(a.project))):
            sys.exit("the truth file must not be in the project folder")
        d = make_truth(a.project)
        with open(a.out, "w", encoding="utf-8", newline="\n") as f:
            json.dump(d, f, indent=1, ensure_ascii=False)
            f.write("\n")
        pts = d["points"]
        print(f"{a.out}: {len(pts)} clips ({sum(1 for p in pts if not p['fault'])} points, {sum(1 for p in pts if p['fault'])}"
              f" fault clips, added {[p['n'] for p in pts if p['added']]}), deleted rows {len(d['deleted'])}"
              f" ({sum(1 for x in d['deleted'] if x['warmup'])} in the warm-up)")
        return 0
    truth = load_json(a.truth)
    res = load_json(os.path.join(a.work, "result.json"))
    out, per_row = compare(truth, res.get("rallies") or [])
    print(report(out, a.work))
    if a.list:
        for p in per_row:
            if p["wrong"]:
                print(f"  {p['start']:8.2f}-{p['end']:8.2f} {p['kind']:8s} n={p['n']} winnerNear={p['winnerNear']} level={p['level']}")
    if a.json:
        json.dump({"work": a.work, "result": out, "rows": per_row}, open(a.json, "w", encoding="utf-8"), indent=1)
    return 0


if __name__ == "__main__":
    sys.exit(main())
