"""Tests of let_rule.py (A86, E237): the conservative same-side let rule (CHAIN_LET_RULE, off by default).
Usage: python -m unittest test_let_rule"""
import importlib, os, unittest
import let_rule as lr


def ev(t, near, x, kind="serve"):
    return (t, near, kind, {"p0": [x, -12.0 if near else 12.0, 2.5]})


FAR_AD = (False, True)                       # the far server at x > 0: the ad court (E235 sign)
ROW = {"start": 1645.0, "end": 1651.0}


def pose_ok(t, near):
    return (near, True)


class LetRule(unittest.TestCase):
    def test_switch(self):
        old = os.environ.pop("CHAIN_LET_RULE", None)
        try:
            for env, on in ((None, False), ("0", False), ("", False), ("1", True)):
                if env is None:
                    os.environ.pop("CHAIN_LET_RULE", None)
                else:
                    os.environ["CHAIN_LET_RULE"] = env
                self.assertEqual(importlib.reload(lr).MODE, on, env)
        finally:
            if old is None:
                os.environ.pop("CHAIN_LET_RULE", None)
            else:
                os.environ["CHAIN_LET_RULE"] = old
            importlib.reload(lr)

    def test_side_limit_is_the_chain_limit(self):
        import shot_chain
        self.assertEqual(lr.SIDE_X, shot_chain.SIDE_X)

    def test_let_is_removed(self):
        # the m1030 1646.3 case: the let serve, then the replay serve 7 s after the row end, same end and side
        serves = [ev(1646.37, False, 2.23, "toss+serve"), ev(1658.1, False, 1.72)]
        self.assertEqual(lr.drop([ROW], [FAR_AD], serves, pose_ok), {0})

    def test_serve_inside_the_row_does_not_count(self):
        # E237 first design: a shot of the row read as a serve lost real points
        serves = [ev(1646.37, False, 2.23), ev(1649.0, False, 1.5)]
        self.assertEqual(lr.drop([ROW], [FAR_AD], serves, pose_ok), set())

    def test_next_serve_too_late(self):
        serves = [ev(1646.37, False, 2.23), ev(1651.0 + lr.LET_NEXT + 0.5, False, 1.7)]
        self.assertEqual(lr.drop([ROW], [FAR_AD], serves, pose_ok), set())

    def test_only_the_first_serve_after_the_row(self):
        serves = [ev(1646.37, False, 2.23), ev(1655.0, False, -1.7), ev(1658.1, False, 1.72)]
        self.assertEqual(lr.drop([ROW], [FAR_AD], serves, pose_ok), set())

    def test_each_fact_must_agree(self):
        serves = [ev(1646.37, False, 2.23), ev(1658.1, False, 1.72)]
        self.assertEqual(lr.drop([ROW], [None], serves, pose_ok), set())                        # side not known
        self.assertEqual(lr.drop([ROW], [(False, False)], serves, pose_ok), set())              # e0 flight disagrees
        self.assertEqual(lr.drop([ROW], [FAR_AD], [serves[0], ev(1658.1, True, 1.72)], pose_ok), set())   # other end
        self.assertEqual(lr.drop([ROW], [FAR_AD], [serves[0], ev(1658.1, False, 0.1)], pose_ok), set())   # x near 0
        self.assertEqual(lr.drop([ROW], [FAR_AD], serves, lambda t, n: (n, False)), set())       # the pose disagrees
        self.assertEqual(lr.drop([ROW], [FAR_AD], serves, lambda t, n: None), set())             # no pose fact
        self.assertEqual(lr.drop([ROW], [FAR_AD], [ev(1646.37, False, 2.23, "toss"), serves[1]], pose_ok), set())  # no own serve

    def test_toss_alone_is_not_a_serve(self):
        serves = [ev(1646.37, False, 2.23), ev(1655.0, False, 1.7, "toss")]
        self.assertEqual(lr.drop([ROW], [FAR_AD], serves, pose_ok), set())


if __name__ == "__main__":
    unittest.main()
