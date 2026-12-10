"""Tests of A142 (E354): the player features as an input of the rally GRU (rally_model.PLAYER_INPUT, the "ballpl"
model, train_eval "plite", detect.py stage "players"). Usage: python -m unittest test_player_input"""
import os, shutil, tempfile, unittest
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


if __name__ == "__main__":
    unittest.main()
