"""Tests of iphone_bench.py and iphone_truth.json (A108, E302).
Usage: python -m unittest test_iphone_bench"""
import json, os, tempfile, unittest
import iphone_bench as ib

RULES = {"structure": "SETS", "bestOfSets": 3, "gamesPerSet": 6, "setTiebreak": True, "earlyTiebreak": False,
         "tiebreakPoints": 7, "finalSet": "FULL_SET", "deuce": "ADVANTAGE", "manualScoring": False}


def servers(outcomes, marks=None, overrides=None):
    ids = [str(i) for i in range(len(outcomes))]
    return ib.timeline(ids, dict(zip(ids, outcomes)), RULES, marks or {}, overrides or {})


class Score(unittest.TestCase):
    def test_the_server_changes_after_each_game_and_a_fault_clip_keeps_the_score(self):
        s, before, _ = servers(["P1"] * 4 + [None] + ["P2"] * 4 + ["P1"], {"0": "P2"})
        self.assertEqual([2, 2, 2, 2, 1, 1, 1, 1, 1, 2], s)
        self.assertEqual([1, 0], before[4]["games"])           # the fault clip comes after the game
        self.assertEqual([0, 0], before[4]["points"])

    def test_deuce_and_advantage(self):
        _, before, _ = servers(["P1", "P2"] * 3 + ["P1", "P2", "P1", "P1", "P2"], {"0": "P1"})
        self.assertEqual([1, 0], before[-1]["games"])           # 3-3, A-40, 40-40, A-40, game

    def test_a_mark_swaps_the_guess_before_it(self):
        s, _, _ = servers(["P1"] * 4 + ["P2"], {"4": "P1"})
        self.assertEqual([2, 2, 2, 2, 1], s)                    # the guess started with player 1

    def test_no_mark_no_server(self):
        s, _, _ = servers(["P1", "P2"])
        self.assertEqual([None, None], s)

    def test_the_tiebreak_order(self):
        games = []
        for g in range(12):                                      # 6-6: each player holds the serve
            games += ["P1" if g % 2 == 0 else "P2"] * 4
        s, before, _ = servers(games + ["P1"] * 6, {"0": "P1"})
        self.assertTrue(before[48]["tiebreak"])
        self.assertEqual([1, 2, 2, 1, 1, 2], s[48:])            # the first server serves 1 point, then 2 each

    def test_an_override_sets_the_score_after_its_clip_and_a_mark_sets_the_server(self):
        ov = {"2": {"games": {"p1": 1, "p2": 0}, "points": {"p1": 0, "p2": 0}}}
        s, before, games = servers(["P1", "P1", "P1", "P2"], {"0": "P2", "3": "P1"}, ov)
        self.assertEqual({"sets": [0, 0], "games": [1, 0], "points": [0, 0], "tiebreak": False}, before[3])
        self.assertEqual([2, 2, 2, 1], s)
        self.assertEqual([0, 0, 0, 1], games)


def project(d, clips, outcomes, marks=None, declined=()):
    json.dump({"points": clips}, open(os.path.join(d, "edl.json"), "w"))
    json.dump({"outcomes": outcomes, "rules": RULES, "serverMarks": marks or {}, "scoreOverrides": {},
               "player1Name": "A", "player2Name": "B"}, open(os.path.join(d, "score.json"), "w"))
    os.makedirs(os.path.join(d, "autodetect"))
    json.dump({"points": list(declined)}, open(os.path.join(d, "autodetect", "declined.json"), "w"))
    json.dump({"rows": [], "swapped": True}, open(os.path.join(d, "autodetect", "import-1.json"), "w"))


def clip(i, start, end, near=None):
    c = {"id": i, "startMs": int(start * 1000), "endMs": int(end * 1000)}
    if near:
        c["auto"] = {"kind": "RALLY", "nearPlayer": near, "checked": True}
    return c


class Truth(unittest.TestCase):
    def make(self):
        d = tempfile.mkdtemp()
        project(d, [clip("a", 100, 110, 1), clip("f", 115, 118, 1), clip("b", 120, 130, 1), clip("c", 140, 150)],
                {"a": "P1", "f": "NONE", "b": "P2", "c": "P1", "gone": "P2"}, {"a": "P1"},
                [{"pointStartMs": 50000, "pointEndMs": 60000, "kind": "RALLY"},
                 {"pointStartMs": 131000, "pointEndMs": 138000, "kind": "SHORT"},
                 {"pointStartMs": 151000, "pointEndMs": 155000, "kind": "RALLY", "reason": "fault", "removedBy": "rule",
                  "kept": True},
                 {"pointStartMs": 60000, "pointEndMs": 100000, "reason": "gap", "removedBy": "rule", "kept": True},
                 {"pointStartMs": 156000, "pointEndMs": 159000, "reason": "candidate", "removedBy": "rule", "kept": True},
                 {"pointStartMs": 140000, "pointEndMs": 150000, "reason": "candidate", "removedBy": "rule", "kept": True,
                  "addedId": "c"}])
        return d, ib.make_truth(d)

    def test_points_faults_added_and_deleted(self):
        _, t = self.make()
        p = t["points"]
        self.assertEqual([1, 2, 3, 4], [x["n"] for x in p])
        self.assertTrue(p[1]["fault"])
        self.assertIsNone(p[1]["outcome"])
        self.assertTrue(p[3]["added"])
        self.assertEqual(1, p[3]["nearPlayer"])                 # from the nearest clip of the same game
        self.assertEqual([True, None, False, True], [x["winnerNear"] for x in p])
        self.assertEqual([1, 1, 1, 1], [x["server"] for x in p])
        self.assertEqual([True, False], [x["warmup"] for x in t["deleted"]])     # the 4 rule records are skipped
        self.assertEqual([50.0, 131.0], [x["start"] for x in t["deleted"]])
        self.assertTrue(t["detectionSwapped"])

    def test_the_truth_is_not_written_in_the_project(self):
        d, _ = self.make()
        with self.assertRaises(SystemExit):
            ib.main(["truth", "--project", d, "--out", os.path.join(d, "t.json")])
        self.assertFalse(os.path.exists(os.path.join(d, "t.json")))


def row(start, end, near_wins=None, level=1, server_near=None, fault=None):
    r = {"start": start, "end": end, "confidentLevel": level, "serverNear": server_near}
    if near_wins is not None:
        r.update(winner="P1", p1Near=near_wins, pNearWins=0.9 if near_wins else 0.1)
    if fault is not None:
        r["fault"] = {"t": fault}
    return r


class Compare(unittest.TestCase):
    T = {"span": [100.0, 200.0], "points": [
        {"n": 1, "start": 100, "end": 110, "fault": False, "winnerNear": True, "serverNear": True, "nearPlayer": 1, "outcome": "P1"},
        {"n": 2, "start": 112, "end": 118, "fault": True, "winnerNear": None, "serverNear": True, "nearPlayer": 1, "outcome": None},
        {"n": 3, "start": 120, "end": 130, "fault": False, "winnerNear": False, "serverNear": False, "nearPlayer": 1, "outcome": "P2"},
        {"n": 4, "start": 140, "end": 150, "fault": False, "winnerNear": True, "serverNear": False, "nearPlayer": 2, "outcome": "P2"},
        {"n": 5, "start": 160, "end": 166, "fault": True, "winnerNear": None, "serverNear": False, "nearPlayer": 2, "outcome": None}]}

    def test_the_measures(self):
        rows = [row(20, 30, True), row(101, 109, True, 2, True), row(121, 129, True, 0, False, fault=114.0),
                row(122, 128, False), row(170, 180, True, 0), row(165, 172, True, 2)]
        out, per = ib.compare(self.T, rows)
        self.assertEqual(3, out["points"])
        self.assertEqual(2, out["pointsFound"])
        self.assertEqual([4], out["missed"])
        self.assertEqual(1, out["warmupRows"])
        self.assertEqual(1, out["falseRows"])                    # 170-180
        self.assertEqual(1, out["splitRows"])                    # the second row on clip 3
        self.assertEqual([5], out["faultClipsAsPoint"])          # 165-172: 1 s on the fault clip 5
        self.assertEqual({"right": 1, "wrong": 1, "none": 0}, out["winners"])
        self.assertEqual({"right": 2, "wrong": 0, "none": 0}, out["servers"])
        self.assertEqual({"right": 1, "wrong": 1, "none": 0}, out["winnersByName"])
        self.assertFalse(out["swapped"])
        self.assertEqual([], out["identityWrong"])
        self.assertEqual([2], out["faultClipsFound"])
        self.assertEqual(2, out["notSure"])                       # the warm-up row is not counted
        self.assertEqual(2, out["notSureWrong"])
        self.assertEqual(100.0, out["notSurePrecision"])
        self.assertEqual(50.0, out["notSureRecall"])             # 2 of the 4 wrong rows
        self.assertEqual(["warmup", "point", "point", "split", "onFault", "false"], [p["kind"] for p in per])   # in time order

    def test_an_identity_break_is_a_wrong_winner_by_name(self):
        """Point 4: the row says detection player 1 is near (the near player wins), but the near player is P2 there (A106)."""
        rows = [row(101, 109, True), row(121, 129, False), row(141, 149, True)]
        rows[1].update(winner="P2", p1Near=True, pNearWins=0.1)
        out, _ = ib.compare(self.T, rows)
        self.assertEqual({"right": 3, "wrong": 0, "none": 0}, out["winners"])          # by the end: all right
        self.assertEqual({"right": 2, "wrong": 1, "none": 0}, out["winnersByName"])    # by name: point 4 is wrong
        self.assertEqual([4], out["identityWrong"])

    def test_near_and_far_not_the_names(self):
        flipped = dict(row(101, 109), winner="P2", p1Near=False)        # P2 is near and wins: the near player wins
        out, _ = ib.compare(self.T, [flipped])
        self.assertEqual(1, out["winners"]["right"])


class RealTruth(unittest.TestCase):
    """The iPhone truth file of the user's review (A108)."""

    def setUp(self):
        self.t = json.load(open(ib.TRUTH, encoding="utf-8"))
        self.p = {x["n"]: x for x in self.t["points"]}

    def test_the_counts_of_the_review(self):
        self.assertEqual(133, len(self.p))
        self.assertEqual(125, sum(1 for x in self.p.values() if not x["fault"]))
        self.assertEqual([46, 48, 117], [n for n, x in self.p.items() if x["added"]])
        self.assertEqual(23, len(self.t["deleted"]))
        self.assertEqual(15, sum(1 for x in self.t["deleted"] if x["warmup"]))

    def test_the_override_of_point_75_and_the_servers_of_the_hard_cases(self):
        self.assertIn("override", self.p[75])
        self.assertEqual(2, self.p[75]["server"])                # the far server, the receiver (near) wins
        self.assertEqual((False, True), (self.p[75]["serverNear"], self.p[75]["winnerNear"]))
        self.assertEqual(1, self.p[76]["server"])                # the next game after the override
        self.assertTrue(self.p[82]["serverNear"])                # HC20: the near server
        self.assertFalse(self.p[82]["winnerNear"])               # a double fault: the far player wins
        self.assertTrue(self.p[74]["fault"])                     # HC14

    def test_each_clip_has_a_near_player_and_a_server_and_no_end_change_in_a_game(self):
        prev = None
        for x in self.t["points"]:
            self.assertIn(x["nearPlayer"], (1, 2), x["n"])
            self.assertIn(x["server"], (1, 2), x["n"])
            key = (sum(x["before"]["sets"]), sum(x["before"]["games"]))
            if prev and prev[0] == key:
                self.assertEqual(prev[1], x["nearPlayer"], x["n"])
            prev = (key, x["nearPlayer"])


if __name__ == "__main__":
    unittest.main()
