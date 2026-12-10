"""Tests of A142 (E354): the player features as an input of the rally GRU (rally_model.PLAYER_INPUT, the "ballpl"
model, train_eval "plite", detect.py stage "players"). Usage: python -m unittest test_player_input"""
import json, os, shutil, tempfile, unittest
import numpy as np
import lab, rally_model as rm, train_eval


class PlayerInput(unittest.TestCase):
    def setUp(self):
        self.old = (rm.SERVE_INPUT, rm.PLAYER_INPUT)

    def tearDown(self):
        rm.SERVE_INPUT, rm.PLAYER_INPUT = self.old

    def test_off_by_default(self):
        self.assertFalse(self.old[1])

    def test_names(self):
        rm.SERVE_INPUT, rm.PLAYER_INPUT = False, False
        self.assertEqual(rm.ball_name(), "ball")
        rm.PLAYER_INPUT = True
        self.assertEqual(rm.ball_name(), "ballpl")
        self.assertEqual(rm.MODELS["ballpl"], rm.MODELS["ball"] + ["plite"])
        self.assertEqual(os.path.basename(rm.path("ballpl", "m1020", 2)), "rally_ballpl_t2_h_xm1020_s2.pt")
        rm.SERVE_INPUT = True                          # SERVE_INPUT wins
        self.assertEqual(rm.ball_name(), "ballsv")
        self.assertTrue(rm.uses_players("ballpl"))
        self.assertFalse(any(rm.uses_players(n) for n in ("ball", "ballsv", "base", "nothing")))


class PliteLoad(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.mdir, self.n = lab.mdir, lab.n_seconds
        lab.mdir = lambda m: self.dir
        lab.n_seconds = lambda m: 5

    def tearDown(self):
        lab.mdir, lab.n_seconds = self.mdir, self.n
        shutil.rmtree(self.dir)

    def test_the_nine_columns_raw(self):
        f = np.arange(6 * 34, dtype=np.float32).reshape(6, 34)
        f[2, 1] = np.nan
        np.save(os.path.join(self.dir, "feat_players.npy"), f)
        (name, g), = train_eval.load("x", ["plite"], 32)
        self.assertEqual(name, "plite")
        self.assertEqual(g.shape, (5, 9))
        np.testing.assert_array_equal(g, f[:5, train_eval.PLITE])     # no standardization; NaN stays (missing column)
        self.assertEqual(train_eval.PLITE, [6, 1, 2, 20, 15, 16, 28, 29, 30])


class PlayersKey(unittest.TestCase):
    def test_key_follows_pose_court_and_code(self):
        import detect
        old = dict(detect.STAGE_KEYS)
        try:
            detect.STAGE_KEYS.update({"media": "m1", "court": "c1"})
            k1 = detect.players_key()
            detect.STAGE_KEYS["court"] = "c2"
            k2 = detect.players_key()
            detect.STAGE_KEYS["media"] = "m2"            # the pose key follows the media key
            k3 = detect.players_key()
            self.assertEqual(len({k1, k2, k3}), 3)
            self.assertEqual(detect.PLAYERS_CODE, ("feat_players.py", "lab.py"))
        finally:
            detect.STAGE_KEYS.clear(); detect.STAGE_KEYS.update(old)

    def test_no_court_gives_false_and_a_warning(self):
        import detect
        d = tempfile.mkdtemp()
        try:
            msgs = []
            self.assertFalse(detect.stage_players(d, None, msgs.append))
            self.assertEqual(len(msgs), 1)
            self.assertIn("without them", msgs[0])
        finally:
            shutil.rmtree(d)


class FlightsStartLine(unittest.TestCase):
    """E356: "@stage flights start" names the parts that run."""
    def test_parts_in_the_line(self):
        import detect
        lines = []
        old = (detect.say, detect.flight_parts_to_run, detect.KEYS_FILE, dict(detect.STAGE_KEYS), dict(detect.STAGE_S))
        try:
            detect.say = lambda *a: lines.append(" ".join(str(x) for x in a))
            detect.flight_parts_to_run = lambda work, keys, force=False: ["wasbf"]
            detect.KEYS_FILE = None
            detect.run_flight_parts("w", {"wasbf": "k"}, {"wasbf": lambda: None})
        finally:
            detect.say, detect.flight_parts_to_run, detect.KEYS_FILE = old[:3]
            detect.STAGE_KEYS.clear(); detect.STAGE_KEYS.update(old[3])
            detect.STAGE_S.clear(); detect.STAGE_S.update(old[4])
        self.assertIn("@stage flights start wasbf", lines)


class EdgeHold(unittest.TestCase):
    """E356: a player who leaves the picture at a frame edge keeps the values of slot A for up to EDGE_HOLD s."""
    def setUp(self):
        import feat_players
        self.fp = feat_players
        self.dir = tempfile.mkdtemp()
        self.old = (lab.mdir, lab.n_seconds, lab.kf_of_second, feat_players.frame_size)
        lab.mdir = lambda m: self.dir
        lab.n_seconds = lambda m: 12
        lab.kf_of_second = lambda out, n=None: np.arange(12)
        feat_players.frame_size = lambda out: (1920, 1080)
        # court (x, y) = (0.001 px x, -0.001 px y): a person with the feet at y 1000 px stands at y -1 m (near half)
        json.dump({"H": [[0.001, 0, 0], [0, -0.001, 0], [0, 0, 1]]}, open(os.path.join(self.dir, "court.json"), "w"))

    def tearDown(self):
        lab.mdir, lab.n_seconds, lab.kf_of_second, self.fp.frame_size = self.old
        shutil.rmtree(self.dir)

    @staticmethod
    def person(k, x1, y1, x2, y2):
        r = np.zeros(6 + 51, np.float32)
        r[:6] = (k, x1, y1, x2, y2, 0.9)
        kp = np.zeros((17, 3), np.float32)
        kp[:, 2] = 0.9
        kp[:, 0] = (x1 + x2) / 2
        kp[:, 1] = y2 - 1
        kp[[5, 6], 1] = y1 + 5
        kp[[11, 12], 1] = y1 + 60
        kp[[9, 10], 1] = y1 + 30
        r[6:] = kp.reshape(-1)
        return r

    def feats(self, rows):
        np.save(os.path.join(self.dir, "pose.npy"), np.array(rows, np.float32))
        self.fp.run("x")
        return np.load(os.path.join(self.dir, "feat_players.npy"))

    def test_hold_after_an_edge_and_not_after_the_middle(self):
        hold = self.fp.EDGE_HOLD
        f = self.feats([self.person(0, 900, 500, 1000, 1000), self.person(1, 2, 500, 100, 1000)])   # second 1: left edge
        self.assertEqual(f[1, 6], 1.0)
        np.testing.assert_array_equal(f[2:2 + hold, 6], 1.0)            # held
        np.testing.assert_array_equal(f[2:2 + hold, 1], f[1, 1])         # the |y| of the second before
        np.testing.assert_array_equal(f[2:2 + hold, 28], 1.0)           # count near 1 while held
        self.assertEqual(f[2 + hold, 6], 0.0)                           # the hold ends
        self.assertEqual(f[2 + hold, 28], 0.0)
        g = self.feats([self.person(0, 900, 500, 1000, 1000), self.person(1, 800, 500, 900, 1000)])  # not at an edge
        self.assertEqual(g[2, 6], 0.0)

    def test_off(self):
        old, self.fp.EDGE_HOLD = self.fp.EDGE_HOLD, 0
        try:
            f = self.feats([self.person(0, 900, 500, 1000, 1000), self.person(1, 2, 500, 100, 1000)])
        finally:
            self.fp.EDGE_HOLD = old
        self.assertEqual(f[2, 6], 0.0)


if __name__ == "__main__":
    unittest.main()
