"""Tests of a far toss with no serve flight joined (S4, the toss-join timing; E367): with toss_ball, the toss and the
down flight after it (its fit fails the serve test, for example a rms just over 5 px) are one serve event at the
flight start, not a toss at the toss start. MS01 and MS02 of the test library are such serves.
Usage: python -m unittest test_serve_toss_ball"""
import json, os, unittest
import serve_ball as sb


def flight(t0, t1, p0, v0, n=30, rms=1.0, d_row=100.0):
    return {"t0": t0, "t1": t1, "p0": list(p0), "v0": list(v0), "n": n, "rms": rms, "dRow": d_row}


# A far toss, then the serve flight with a fit rms of 5.1 px (not a serve by the test, as MS01).
TOSS = flight(100.0, 101.05, (0.0, 12.5, 1.5), (0.0, -1.0, 6.0), d_row=-60.0)
BAD = flight(101.12, 102.0, (0.0, 11.6, 2.3), (0.0, -22.0, -1.0), rms=5.1)
SERVE = flight(101.12, 101.6, (0.2, 11.7, 2.5), (0.0, -25.0, -2.0))


class TossBall(unittest.TestCase):
    def test_the_flights(self):
        self.assertTrue(sb.is_toss(TOSS))
        self.assertFalse(sb.is_serve(BAD) or sb.is_fast_out(BAD))
        self.assertGreaterEqual(BAD["dRow"], sb.TOSS_BALL_DOWN_PX)

    def test_on_a_far_toss_and_a_down_flight_are_a_serve_at_the_flight_start(self):
        ev = sb.serve_events([TOSS, BAD], 0, 200, toss_ball=True)
        self.assertEqual([(e[0], e[1], e[2]) for e in ev], [(101.12, False, "toss+ball")])
        self.assertIs(ev[0][3], BAD)

    def test_on_by_default_off_keeps_the_toss_at_the_toss_start(self):
        self.assertEqual([(e[0], e[2]) for e in sb.serve_events([TOSS, BAD], 0, 200)], [(101.12, "toss+ball")])   # E368
        self.assertEqual([(e[0], e[2]) for e in sb.serve_events([TOSS, BAD], 0, 200, toss_ball=False)], [(100.0, "toss")])

    def test_no_down_flight_or_a_late_one_keeps_the_toss(self):
        up = dict(BAD, dRow=-50.0)
        small = dict(BAD, dRow=50.0)
        late = dict(BAD, t0=101.5)
        for f in (up, small, late):
            self.assertEqual([e[2] for e in sb.serve_events([TOSS, f], 0, 200, toss_ball=True)], ["toss"])

    def test_not_when_a_serve_of_the_same_end_follows(self):
        later = dict(SERVE, t0=101.6, t1=102.1)          # 1.6 s after the toss start (its own event), 0.55 s after the toss end
        ev = sb.serve_events([TOSS, dict(BAD, t1=101.3), later], 0, 200, toss_ball=True)
        self.assertEqual([e[2] for e in ev], ["toss", "serve"])

    def test_a_joined_toss_and_serve_is_not_changed(self):
        for on in (False, True):
            self.assertEqual([(e[0], e[2]) for e in sb.serve_events([TOSS, SERVE], 0, 200, toss_ball=on)], [(101.12, "toss+serve")])

    def test_the_seen_layer_counts_it(self):
        import numpy as np, score_events as se
        data = {"full": {"flights": [TOSS, BAD]}, "t0": np.array([100.0, 101.12]), "nets": [], "audio": None}
        self.assertEqual([(e["t"], e["end"]) for e in se.seen_events(data, 99.0, 103.0)["serve"]], [(101.12, "far")])


class MissedServeCases(unittest.TestCase):
    """MS01 and MS02 on the flights of the code key (the bench cache of the bench inputs): the serve event is within
    0.3 s of the labeled contact. Skipped with no bench cache."""

    def test_ms01_ms02(self):
        import score_events as se
        here = os.path.dirname(os.path.abspath(__file__))
        for cid in ("MS01", "MS02"):
            c = json.load(open(os.path.join(here, "cases", "missed-serve", cid + ".json")))
            data = se.key_data(c["video"])
            if data is None:
                self.skipTest("no bench cache of the code key")
            t = c["expect"]["seen"][0]["t"]
            ev = sb.serve_events(sorted(data["full"]["flights"], key=lambda f: f["t0"]), t - 2.5, t + 1.5, toss_ball=True)
            self.assertTrue(any(abs(e[0] - t) <= 0.3 for e in ev), (cid, [round(e[0] - t, 2) for e in ev]))


if __name__ == "__main__":
    unittest.main()
