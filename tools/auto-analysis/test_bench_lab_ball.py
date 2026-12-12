"""E401: the passes and weights of a rerun of the stored lab ball model (bench.lab_ball, bench.lab_ball_rerun).
A fake ball_wasb stands in for the model. Usage: python -m unittest test_bench_lab_ball"""
import os, sys, types, unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import bench
from ball_full import WINDOWS


def fake_wasb(fail=False):
    """A ball_wasb with the module state of the real one (PASSES, WEIGHTS from no environment) that records each run."""
    m = types.SimpleNamespace(PASSES=[], WEIGHTS="wasb_tennis.pth.tar", calls=[], loads=[])
    m.load_model = lambda: m.loads.append(m.WEIGHTS) or ("net", m.WEIGHTS)

    def run(mid, start, dur, scale=0.35, stride=2, save=True, net=None, quiet=False):
        m.calls.append({"mid": mid, "passes": list(m.PASSES), "weights": m.WEIGHTS, "net": net, "save": save,
                        "scale": scale, "stride": stride})
        if fail:
            raise RuntimeError("decode failed")
        return [(0, 1.0, 2.0, 3.0, 0.9)]
    m.run = run
    return m


class LabBall(unittest.TestCase):
    def use(self, m):
        old = sys.modules.get("ball_wasb")
        sys.modules["ball_wasb"] = m
        self.addCleanup(lambda: sys.modules.__setitem__("ball_wasb", old) if old else sys.modules.pop("ball_wasb", None))

    def test_each_lab_match_has_the_dim_pass_and_its_e38_fold(self):
        # E38b, E38d: the stored _e27 blob files of the lab matches.
        want = {"m1015": "e38_f3.pth", "m1020": "e38_f2.pth", "m1021": "e38_f1.pth", "m1030": "e38_f4.pth"}
        self.assertEqual(set(WINDOWS), set(want))                     # each lab match with a stored blob file
        for mid, w in want.items():
            self.assertEqual(bench.lab_ball(mid), (["dim"], w))

    def test_a_match_with_no_stored_lab_blobs_is_an_error(self):
        for mid in ("m1113", "m1116", "iphone0317"):
            with self.assertRaises(KeyError):
                bench.lab_ball(mid)

    def test_the_rerun_uses_the_lab_model_and_gives_the_state_back(self):
        m = fake_wasb()
        self.use(m)
        nets = {}
        rows = bench.lab_ball_rerun("m1021", 2000.0, 6.0, nets=nets)
        bench.lab_ball_rerun("m1021", 2010.0, 6.0, nets=nets)
        self.assertEqual(rows, [(0, 1.0, 2.0, 3.0, 0.9)])
        self.assertEqual([c["passes"] for c in m.calls], [["dim"], ["dim"]])
        self.assertEqual([c["weights"] for c in m.calls], ["e38_f1.pth", "e38_f1.pth"])
        self.assertEqual(m.loads, ["e38_f1.pth"])                     # one model load: the cache
        self.assertTrue(all(c["net"] == ("net", "e38_f1.pth") and not c["save"] and c["scale"] == 0.35
                            for c in m.calls))
        self.assertEqual((m.PASSES, m.WEIGHTS), ([], "wasb_tennis.pth.tar"))

    def test_the_state_comes_back_after_an_error(self):
        m = fake_wasb(fail=True)
        self.use(m)
        with self.assertRaises(RuntimeError):
            bench.lab_ball_rerun("m1015", 900.0, 2.0)
        self.assertEqual(m.calls[0]["weights"], "e38_f3.pth")
        self.assertEqual((m.PASSES, m.WEIGHTS), ([], "wasb_tennis.pth.tar"))


if __name__ == "__main__":
    unittest.main()
