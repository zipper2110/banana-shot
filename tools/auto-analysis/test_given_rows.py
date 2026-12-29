"""Tests of the setting "rows" of detect.py (given_rows.py, chain.winners with given=...): an advanced run on the clips of
the basic detection. All data is made up.
Usage: python -m unittest test_given_rows"""
import copy, json, os, subprocess, sys, tempfile, unittest
import numpy as np
import chain, given_rows, lab, server_rule

HERE = os.path.dirname(os.path.abspath(__file__))
N = 200


def clip(a, b, near=True, side="deuce", **more):
    return dict({"start": a, "end": b, "kind": "rally", "prob": 0.9, "winner": None, "serverNear": near, "serveSide": side,
                 "serveSure": near is not None}, **more)


def basic(rallies, finds=(), **more):
    prob = [0.0] * N
    for r in rallies:
        for s in range(int(r["start"]), int(r["end"]) + 1):
            prob[s] = 0.8
    return dict({"version": 2, "videoId": "v1", "engine": "onnx-rough-1", "rallies": rallies, "deepSearch": {"finds": list(finds)},
                 "removedRows": [{"start": 1.0, "end": 4.0, "reason": "fault"}], "format": {"chosen": "singles"},
                 "curve": {"stepS": 1.0, "parts": [{"offsetMs": 10000, "prob": prob[10:]}]}}, **more)


def find(toss, end, near=True, side="ad"):
    return {"toss": toss, "end": end, "serverNear": near, "serveSide": side, "serveSure": True}


class Read(unittest.TestCase):
    def test_the_curve_starts_at_its_offset(self):
        p = given_rows.curve(basic([clip(20.0, 25.0)]), N)
        self.assertEqual(len(p), N)
        self.assertEqual((p[19], p[26]), (0.0, 0.0))
        self.assertAlmostEqual(float(p[20]), 0.8, places=5)

    def test_the_finds_of_the_deep_search_are_the_possible_points(self):
        g = given_rows.given(basic([clip(20.0, 25.0)], [find(50.042, 59.0)]), N)
        self.assertEqual(g.possible[0]["id"], "cand:deep:50042")
        self.assertAlmostEqual(g.possible[0]["start"], 49.482)

    def test_the_list_possible_goes_before_the_finds(self):
        s = basic([clip(20.0, 25.0)], [find(50.0, 59.0)], possible=[clip(70.0, 75.0, id="a")])
        self.assertEqual([p["id"] for p in given_rows.given(s, N).possible], ["a"])
        s["possible"] = []                            # an empty list: no possible points
        self.assertEqual(given_rows.given(s, N).possible, [])

    def test_a_wrong_file_is_an_error(self):
        good = basic([clip(20.0, 25.0)])
        given_rows.check(good, "v1")
        for bad in (dict(good, version=1), dict(good, videoId="v2"), dict(good, parts=[{}, {}]),
                    dict(good, format={"chosen": "doubles"}), dict(good, rallies=None), []):
            with self.assertRaises(RuntimeError):
                given_rows.check(bad, "v1")
        with self.assertRaises(RuntimeError):
            given_rows.load(os.path.join(tempfile.gettempdir(), "no_such_file_rows.json"), "v1")

    def test_a_clip_with_wrong_times_or_side_is_an_error(self):
        for r in (clip(25.0, 20.0), clip(None, 20.0), clip(N + 1.0, N + 5.0), clip(-1.0, 4.0), clip(5.0, 9.0, side="left")):
            with self.assertRaises(RuntimeError):
                given_rows.given(dict(basic([]), rallies=[r]), N)

    def test_the_serve_side_of_the_chain(self):
        for near, side, want in ((True, "deuce", (True, True)), (True, "ad", (True, False)), (False, "deuce", (False, False)),
                                 (False, "ad", (False, True)), (True, None, (True, None)), (None, None, (None, None))):
            self.assertEqual(given_rows.serve(clip(1.0, 2.0, near, side)), want)
            if want[1] is not None:
                self.assertEqual(chain.serve_side_name(want), side)

    def test_a_clip_with_no_probability_gets_the_mean_of_the_curve(self):
        prob = np.full(N, 0.25, np.float32)
        self.assertEqual(given_rows.seg(clip(5.0, 9.0, prob=None), prob), (5.0, 9.0, 0.25))


def fake_winners(calls):
    """A chain with a result that depends on the rows of its call, as the identity of the players does: player 1 is the
    player at the near end in the first row."""
    def run(segs, serves):
        calls.append(len(segs))
        first = segs[0][0]
        return [{"start": a + 0.5, "end": b, "prob": 0.1, "kind": "rally", "pNotPoint": 0.5, "winner": "P1", "server": "P1",
                 "p1Near": (int(a) // 100) % 2 == (int(first) // 100) % 2, "look": 0, "endChangeBefore": False,
                 "serverNear": True if s[0] is None else s[0], "serveSide": "ad", "firstOfPass": first} for (a, b, _), s in zip(segs, serves)]
    return run


class TwoPasses(unittest.TestCase):
    ROWS = [clip(120.0, 125.0), clip(140.0, 146.0, None, None), clip(160.0, 164.0, False, "ad")]

    def run_it(self, finds):
        calls = []
        return given_rows.run(given_rows.given(basic(copy.deepcopy(self.ROWS), finds), N), fake_winners(calls)), calls

    def test_the_possible_points_do_not_change_the_clips(self):
        (alone, none), one = self.run_it([])
        (both, possible), two = self.run_it([find(20.0, 28.0), find(130.0, 135.0)])
        self.assertEqual((one, two), ([3], [3, 5]))
        self.assertEqual(none, [])
        self.assertEqual(json.dumps(alone), json.dumps(both))
        self.assertEqual([p["id"] for p in possible], ["cand:deep:20000", "cand:deep:130000"])

    def test_the_basic_values_stay_and_a_missing_server_is_filled(self):
        rows = self.run_it([])[0][0]
        self.assertEqual([(r["start"], r["end"], r["prob"]) for r in rows], [(r["start"], r["end"], 0.9) for r in self.ROWS])
        self.assertEqual([r["serverNear"] for r in rows], [True, True, False])
        self.assertEqual([r["serveSide"] for r in rows], ["deuce", "ad", "ad"])
        self.assertEqual({r["winner"] for r in rows}, {"P1"})
        self.assertTrue(all("pNotPoint" not in r for r in rows))
        self.assertTrue(rows[0]["serveSure"])

    def test_a_possible_point_before_the_first_clip_keeps_the_player_names(self):
        # The second pass starts at 19 s, so its player 1 is the player 2 of the first pass.
        possible = self.run_it([find(20.0, 28.0)])[0][1]
        self.assertEqual((possible[0]["winner"], possible[0]["p1Near"]), ("P2", False))
        possible = self.run_it([find(130.0, 135.0)])[0][1]
        self.assertEqual((possible[0]["winner"], possible[0]["p1Near"]), ("P1", True))

    def test_only_possible_points_and_no_rows(self):
        g = given_rows.given(basic([], [find(20.0, 28.0)]), N)
        rows, possible = given_rows.run(g, fake_winners([]))
        self.assertEqual((rows, len(possible)), ([], 1))
        self.assertEqual(given_rows.run(given_rows.given(basic([]), N), fake_winners([])), ([], []))

    def test_a_chain_that_loses_a_row_is_an_error(self):
        g = given_rows.given(basic([clip(20.0, 25.0), clip(40.0, 45.0)]), N)
        with self.assertRaises(RuntimeError):
            given_rows.run(g, lambda segs, serves: fake_winners([])(segs, serves)[:1])


class Chain(unittest.TestCase):
    """chain.winners on a made-up work folder: no court, no picture of a player, and serve events of the test."""

    def setUp(self):
        self.work = tempfile.mkdtemp(prefix="given_")
        np.save(os.path.join(self.work, "pts.npy"), np.arange(N * 10) / 10.0)
        np.savetxt(os.path.join(self.work, "kf_times.csv"), np.arange(N, dtype=float))
        np.save(os.path.join(self.work, "pose.npy"), np.zeros((0, 57), np.float32))
        self.mdir = lab.mdir
        lab.mdir = lambda m, _o=lab.mdir: self.work if m == "made" else _o(m)
        self.prob = np.zeros(N, np.float32)

    def tearDown(self):
        lab.mdir = self.mdir

    def winners(self, segs, serves, given=None):
        full = {"flights": [], "kinks": []}
        return chain.winners("made", segs, full, serves, prob=self.prob, given=given)

    @staticmethod
    def serve(t, near, x, y=None):
        return (t, near, "serve", {"t0": t, "t1": t + 0.8, "p0": [x, (-11.9 if near else 11.9) if y is None else y, 2.5],
                                   "v0": [0.0, 30.0 if near else -30.0, 0.0], "n": 20, "rms": 1.0})

    def test_a_row_with_no_evidence_stays_only_with_given(self):
        segs = [(20.0, 26.0, 0.9), (60.0, 66.0, 0.9)]
        rows = self.winners(segs, [], given=[(True, True), (None, None)])
        self.assertEqual([(r["start"], r["end"]) for r in rows], [(20.0, 26.0), (60.0, 66.0)])
        self.assertEqual((rows[0]["serverNear"], rows[0]["serveSide"]), (True, "deuce"))
        self.assertIsNone(rows[1]["serveSide"])

    def test_the_given_server_wins_over_a_serve_event_of_the_other_end(self):
        segs, serves = [(20.0, 26.0, 0.9)], [self.serve(21.0, True, 1.5)]
        self.assertEqual(self.winners(segs, serves)[0]["serverNear"], True)
        row = self.winners(segs, serves, given=[(False, True)])[0]
        self.assertEqual((row["serverNear"], row["serveSide"], row["serveSpeedKmh"]), (False, "ad", None))
        row = self.winners(segs, serves, given=[(None, None)])[0]
        self.assertEqual((row["serverNear"], row["serveSide"]), (True, "deuce"))

    def test_the_start_does_not_move(self):
        segs, serves = [(20.0, 30.0, 0.9)], [self.serve(23.9, True, 1.5)]
        self.assertNotEqual(self.winners(segs, serves)[0]["start"], 20.0)
        self.assertEqual(self.winners(segs, serves, given=[(True, True)])[0]["start"], 20.0)

    def test_a_first_serve_before_the_clip_is_its_fault(self):
        segs, serves = [(20.0, 30.0, 0.9)], [self.serve(12.0, True, 1.5), self.serve(21.0, True, 1.5)]
        self.assertEqual(self.winners(segs, serves, given=[(True, True)])[0]["fault"]["t"], 12.0)
        self.assertIsNone(self.winners(segs, serves, given=[(False, True)])[0]["fault"])


class FixedServer(unittest.TestCase):
    def test_a_strong_vote_does_not_change_a_fixed_server(self):
        saved = lab.pose_by_second, lab.n_seconds, server_rule.vote
        lab.pose_by_second, lab.n_seconds, server_rule.vote = (lambda *a: []), (lambda m: N), (lambda pose, a: (0.0, 0.9))
        try:
            row = {"start": 20.0, "end": 26.0, "server": "P1", "serverNear": True, "p1Near": True}
            self.assertEqual(server_rule.apply("made", [dict(row)], [True])[0]["serverNear"], True)
            self.assertEqual(server_rule.apply("made", [dict(row)], [False])[0]["serverNear"], False)
            self.assertEqual(server_rule.apply("made", [dict(row)])[0]["serverNear"], False)
        finally:
            lab.pose_by_second, lab.n_seconds, server_rule.vote = saved


DRIVER = """
import json, os, sys
import numpy as np
sys.path.insert(0, sys.argv[1])
import detect
work, video, settings = sys.argv[2:5]
def write(name, outs, fn, force, key):
    if name == "image": raise SystemExit("the image stage ran")
    if name == "media":
        np.save(os.path.join(work, "pts.npy"), np.arange(2000) / 10.0)
        np.savetxt(os.path.join(work, "kf_times.csv"), np.arange(200, dtype=float))
detect.stage = write
detect.video_format = lambda p: {"bits": 8, "pixFmt": "yuv420p", "transfer": None, "rotation": 0}
detect.video_minutes = lambda p: 3.0
detect.disk_stop = lambda *a, **k: None
sys.argv = ["detect.py", "--video", video, "--work", work, "--settings", settings]
detect.main()
"""


class Run(unittest.TestCase):
    def test_with_no_ball_pass_the_result_has_the_rows_of_the_basic_detection(self):
        """detect.main in a process of its own; the test writes the files of the media stage."""
        import detect
        d = tempfile.mkdtemp(prefix="given_run_")
        p = lambda f: os.path.join(d, f)
        open(p("v.mp4"), "wb").write(b"v" * 3000)
        rows = [clip(20.0, 25.0), clip(40.0, 45.5, None, None)]
        json.dump(basic(rows, [find(70.0, 79.0)], videoId=detect.video_id(p("v.mp4"))), open(p("basic.json"), "w"))
        json.dump({"ballPass": False, "rows": p("basic.json")}, open(p("settings.json"), "w"))
        os.makedirs(p("work"))
        r = subprocess.run([sys.executable, "-c", DRIVER, HERE, p("work"), p("v.mp4"), p("settings.json")], cwd=HERE,
                           capture_output=True, text=True, timeout=300)
        self.assertEqual(r.returncode, 0, r.stdout[-2000:] + r.stderr[-2000:])
        res = json.load(open(os.path.join(p("work"), "result.json")))
        self.assertEqual(res["rallies"], rows)
        self.assertEqual([x["id"] for x in res["possible"]], ["cand:deep:70000"])
        self.assertEqual((res["rowsFrom"]["clips"], res["rowsFrom"]["possible"], res["partial"]), (2, 1, False))
        self.assertEqual(res["removedRows"][0]["reason"], "fault")
        self.assertEqual(res["curve"]["stepS"], 1.0)


class Defaults(unittest.TestCase):
    def test_the_setting_is_not_in_the_defaults(self):
        import detect
        self.assertNotIn("rows", detect.RUN_DEFAULTS)
        self.assertNotIn("rows", detect.run_settings(""))


if __name__ == "__main__":
    unittest.main()
