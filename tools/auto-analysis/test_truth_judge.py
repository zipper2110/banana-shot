"""Tests of A161 (truth_judge.py): the chain end rules on the true (labeled) events.
Usage: python -m unittest test_truth_judge"""
import unittest
import truth_judge as tj


def c(t, kind="shot", end="near", fault=False):
    return {"kind": kind, "t": t, "end": end, "fault": fault}


def b(t, out=False):
    return {"kind": "bounce", "t": t, "out": out, "court": [0.0, 5.0]}


def n(t, kind="stop"):
    return {"kind": "net", "t": t, "net": kind}


class Judge(unittest.TestCase):
    def test_in_out_and_net(self):
        ev = [c(10.0, "serve", "far"), b(10.8), c(11.4, end="near"), b(12.3)]
        self.assertEqual(tj.judge(ev, 16.0)["nearWins"], True)                  # the last shot lands in: the hitter wins
        self.assertEqual(tj.judge(ev[:3] + [b(12.3, out=True)], 16.0)["nearWins"], False)
        self.assertEqual(tj.judge(ev[:3] + [n(12.0)], 16.0)["nearWins"], False)
        self.assertEqual(tj.judge(ev[:3] + [n(12.0)], 16.0)["case"], "net")

    def test_a_net_cord_that_goes_over_is_in_play(self):
        ev = [c(10.0, "serve", "far"), b(10.8), c(11.4, end="near"), n(12.0, "cord"), b(12.4)]
        r = tj.judge(ev, 16.0)
        self.assertEqual((r["nearWins"], r["case"]), (True, "in"))

    def test_double_fault_and_first_fault(self):
        ev = [c(10.0, "serve", "far", fault=True), b(10.7, out=True)]
        self.assertEqual(tj.judge(ev, 13.0)["case"], "double")
        self.assertEqual(tj.judge(ev, 13.0)["nearWins"], True)                  # the far server loses
        ev2 = ev + [c(20.0, "serve", "far"), b(20.8), c(21.4, end="near"), b(22.3, out=True)]
        self.assertEqual(tj.judge(ev2, 25.0)["nearWins"], False)                # the first fault is not the point: the near return is out

    def test_contacts_after_the_cut_are_ball_handling(self):
        ev = [c(10.0, "serve", "far"), b(10.8), c(11.4, end="near"), b(12.3, out=True), c(15.0, end="far"), b(15.6)]
        r = tj.judge(ev, 15.5)                    # the shot at 15.0 s starts after the end + T_CUT (14.0 s)
        self.assertEqual((r["nearWins"], r["last"]), (False, 1))

    def test_no_contact_before_the_cut(self):
        ev = [c(10.0, "serve", "far"), b(10.8, out=True)]
        r = tj.judge(ev, 10.5)                    # an end + T_CUT before the serve: the last contact before the end
        self.assertEqual((r["nearWins"], r["case"]), (True, "late_out"))

    def test_no_bounce_and_no_net_is_no_winner(self):
        self.assertIsNone(tj.judge([c(10.0, "serve", "far")], 14.0)["nearWins"])


if __name__ == "__main__":
    unittest.main()
