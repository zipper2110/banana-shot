"""Tests of stats_facts.py (the facts of the Stats tab) on a synthetic work folder: no video, no match data.
Usage: python -m unittest test_stats_facts"""
import json, os, shutil, tempfile, unittest
import numpy as np
import stats_facts as sf


def shot(t, near, end="in", court=None, how="hit", **k):
    return dict({"t": t, "near": near, "how": how, "end": end, "court": court}, **k)


class Folder(unittest.TestCase):
    """A work folder with one court window (H = identity: 1 px = 1 m), events, no flights and no poses."""

    def setUp(self):
        self.work = tempfile.mkdtemp()
        json.dump([{"t0": 0.0, "t1": 100.0, "ok": True, "H": np.eye(3).tolist()}], open(os.path.join(self.work, "court_track.json"), "w"))
        json.dump({"H": np.eye(3).tolist()}, open(os.path.join(self.work, "court.json"), "w"))
        ev = [{"t": 10.0, "kind": "hit"}, {"t": 10.8, "kind": "bounce", "court": [1.0, 5.0]},
              {"t": 12.0, "kind": "hit"}, {"t": 13.0, "kind": "bounce", "court": [0.5, 3.0]},   # own half of the far hitter
              {"t": 18.0, "kind": "bounce", "court": [5.0, 13.0]},                             # out, no shot
              {"t": 30.0, "kind": "bounce", "court": [0.0, 5.0]}]                              # far from each row
        json.dump({"flights": [], "events": ev}, open(os.path.join(self.work, "fullflights_s0.35.json"), "w"))
        self.res = {"created": "2026-12-30T03:54:12", "videoId": "x", "videoSeconds": 60, "range": [0, 60],
                    "cache": {"ballFile": "wasb_0_60_s0.35_ball_e38_dim_82f48fa9_k2.npy"},
                    "rallies": [{"start": 9.0, "end": 14.0, "serveSide": "deuce",
                                 "chain": {"shots": [shot(10.02, True, court=[1.0, 5.0]), shot(12.01, False, end="net"),
                                                     shot(12.03, False, end="net")]}}]}

    def tearDown(self):
        shutil.rmtree(self.work, ignore_errors=True)

    def test_shots_bounces_and_reasons(self):
        d = sf.build(self.work, self.res)
        self.assertEqual((d["format"], d["version"], d["result"], d["ballModel"]), ("stats-facts", 1, "2026-12-30T03:54:12", "ball_e38_dim"))
        S, B = d["shots"], d["bounces"]
        self.assertEqual(len(S), 2)                                   # 12.01 and 12.03 of the same end are one shot
        a, b = S
        self.assertEqual((a["side"], a["serve"], a["end"], a["depth"]), ("near", 0, "in", round(sf.BL - 5.0, 3)))
        self.assertEqual(a["bounce"], {"t": 10.8, "x": round(1.0 + sf.DX, 3), "y": round(5.0 + sf.BL, 3)})   # the frame of the app
        self.assertIsNone(a["kmh"])                                   # no poses: no hit place, so no speed and no guess
        self.assertEqual(a["why"]["speed"], "noHitPlace")
        self.assertEqual(a["why"]["pos"], "noPose")
        self.assertIsNone(a["at"])
        self.assertEqual((b["side"], b["end"]), ("far", "net"))
        self.assertEqual(b["why"]["depth"], "notIn")                  # the bounce is on the half of the hitter
        out = [x for x in B if x["t"] == 18.0][0]
        self.assertEqual((out["in"], out["shot"]), (False, None))
        self.assertFalse(any(x["t"] == 30.0 for x in B))
        self.assertIsNone(d["positions"])
        self.assertEqual(d["missing"]["speed:noHitPlace"], 2)

    def test_serve_numbers_and_positions_in_the_frame_of_the_app(self):
        f = {"shots": [{"t": 1.0, "end": "near", "kind": "serve", "serveN": 2, "bounce": None, "result": "unknown", "depth": None,
                        "speed": {"kmh": 90.0, "src": "serveHit", "good": True}, "serve": {"side": "ad", "dir": None},
                        "pos": {"near": [0.0, -12.0], "far": [1.0, 11.0]}}],
             "bounces": [], "positions": {"near": [[1.0, 0.0, -12.0]], "far": [[1.0, 1.0, 11.0], [2.0, 1.0, 11.0]]}, "missing": {}}
        g = sf.shape(f)
        s = g["shots"][0]
        self.assertEqual((s["serve"], s["kmh"], s["end"], s["serveSide"]), (2, 90.0, None, "ad"))
        self.assertEqual(s["at"], {"x": 5.485, "y": -0.115})                # behind the near end line: below 0
        self.assertEqual(g["positions"], [{"t": 1.0, "near": {"x": 5.485, "y": -0.115}, "far": {"x": 6.485, "y": 22.885}},
                                          {"t": 2.0, "near": None, "far": {"x": 6.485, "y": 22.885}}])

    def test_write_replaces_the_file(self):
        p = os.path.join(self.work, "facts.json")
        sf.write(self.work, self.res, p)
        self.assertEqual(json.load(open(p))["format"], "stats-facts")
        self.assertFalse(os.path.exists(p + ".tmp"))


class Parts(unittest.TestCase):
    def test_result_of_out_by_the_larger_excess(self):
        self.assertEqual(sf.result_of(shot(0, True, "out", [4.6, 12.0])), "wide")      # 0.49 m wide, 0.12 m long
        self.assertEqual(sf.result_of(shot(0, True, "out", [4.2, 12.9])), "long")
        self.assertEqual(sf.result_of(shot(0, True, "out", [1.0, 6.9], serve={})), "long")   # a serve: the service line
        self.assertEqual(sf.result_of(shot(0, True, "own")), "net")
        self.assertEqual(sf.result_of(shot(0, True, "none")), "unknown")

    def test_track_keeps_the_player_and_not_the_person_beside_the_court(self):
        t = np.array([0, 0, 1, 1, 2, 2], float)
        k = np.array([0, 0, 1, 1, 2, 2])
        xy = np.array([[0.5, -11], [8, -4], [1.0, -11], [8, -4], [1.5, -10], [8, -4]], float)
        p = sf.track(t, k, xy, 0, 2, True)
        self.assertEqual([round(q[1], 1) for q in p], [0.5, 1.0, 1.5])

    def test_pos_at_is_the_line_between_two_seconds(self):
        pos = {"near": [[10.0, 0.0, -10.0], [11.0, 1.0, -11.0]], "far": []}
        self.assertEqual(sf.pos_at(pos, "near", 10.5), [0.5, -10.5])
        self.assertIsNone(sf.pos_at(pos, "far", 10.5))
        self.assertIsNone(sf.pos_at(pos, "near", 14.0))


if __name__ == "__main__":
    unittest.main()
