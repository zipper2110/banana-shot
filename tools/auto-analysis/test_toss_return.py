"""Tests of A113 (serve_ball.SERVE_TOSS_NO_RETURN): a flight that ends before a far toss of the same end is not a
return of the serve after that toss. The flights are the iPhone point 75 case (3570.25 s, 3572.45 s, 3573.42 s).
Usage: python -m unittest test_toss_return"""
import importlib, os, unittest
import serve_ball as sb


def flight(t0, n, p0, v0, rms=1.0, d_row=0.0):
    return {"t0": t0, "t1": t0 + (n - 1) / 60.0, "n": n, "p0": list(p0), "v0": list(v0), "rms": rms, "dRow": d_row}


BETWEEN = flight(3570.25, 14, (2.1, -8.9, 1.6), (2.3, 14.4, -2.5), 1.01, 35.5)        # near to far, a ball between the points
FAR_TOSS = flight(3572.45, 55, (-1.1, 11.4, 2.6), (0.5, 0.5, 4.5), 0.97, -4.2)
FAR_SERVE = flight(3573.42, 49, (-0.4, 11.7, 2.7), (6.2, -30.0, 0.5), 2.83, 409.1)


def kinds(flights, t0=3572.0, t1=3580.0):
    return [(round(e[0], 2), e[1], e[2]) for e in sb.serve_events(flights, t0, t1)]


class TossReturn(unittest.TestCase):
    def setUp(self):
        self.old = sb.SERVE_TOSS_NO_RETURN

    def tearDown(self):
        sb.SERVE_TOSS_NO_RETURN = self.old

    def test_the_point_75_flights(self):
        self.assertTrue(sb.is_toss(FAR_TOSS))
        self.assertTrue(sb.is_serve(FAR_SERVE))
        self.assertTrue(sb.is_return(FAR_SERVE, [BETWEEN]))                 # 0.05 s inside the window

    def test_on_the_serve_after_a_far_toss_is_an_event(self):
        sb.SERVE_TOSS_NO_RETURN = True
        self.assertEqual([(3573.42, False, "toss+serve")], kinds([BETWEEN, FAR_TOSS, FAR_SERVE]))

    def test_off_the_filter_of_before(self):
        sb.SERVE_TOSS_NO_RETURN = False
        self.assertEqual([(3572.45, False, "toss")], kinds([BETWEEN, FAR_TOSS, FAR_SERVE]))

    def test_a_return_after_the_toss_start_still_counts(self):
        sb.SERVE_TOSS_NO_RETURN = True
        late = flight(3572.50, 14, (2.1, -8.9, 1.6), (2.3, 14.4, -2.5), 1.01, 35.5)   # ends after the toss start
        far = [k for k in kinds([BETWEEN, FAR_TOSS, late, FAR_SERVE]) if not k[1]]
        self.assertEqual([(3572.45, False, "toss")], far)

    def test_no_toss_no_change(self):
        sb.SERVE_TOSS_NO_RETURN = True
        self.assertEqual([], kinds([BETWEEN, FAR_SERVE]))

    def test_a_far_toss_more_than_1_5_s_before(self):
        sb.SERVE_TOSS_NO_RETURN = True
        early = dict(FAR_TOSS, t0=3571.80, t1=3571.80 + 54 / 60.0)
        serve = dict(FAR_SERVE, t0=3573.40, t1=3573.40 + 48 / 60.0)
        self.assertEqual([(3571.8, False, "toss")], kinds([BETWEEN, early, serve], t0=3571.0))

    def test_near_tosses_do_not_use_the_rule(self):
        sb.SERVE_TOSS_NO_RETURN = True
        mirror = lambda f: dict(f, p0=[f["p0"][0], -f["p0"][1], f["p0"][2]], v0=[f["v0"][0], -f["v0"][1], f["v0"][2]], dRow=-f["dRow"])
        flights = [mirror(BETWEEN), mirror(FAR_TOSS), mirror(FAR_SERVE)]
        self.assertTrue(sb.is_return(flights[2], [flights[0]]))
        self.assertEqual([], kinds(flights))                               # the near toss alone is not an event

    def test_the_switch(self):
        old = os.environ.get("SERVE_TOSS_NO_RETURN")
        try:
            for env, on in (("1", True), ("0", False)):
                os.environ["SERVE_TOSS_NO_RETURN"] = env
                self.assertEqual(on, importlib.reload(sb).SERVE_TOSS_NO_RETURN)
        finally:
            if old is None:
                os.environ.pop("SERVE_TOSS_NO_RETURN", None)
            else:
                os.environ["SERVE_TOSS_NO_RETURN"] = old
            importlib.reload(sb)


if __name__ == "__main__":
    unittest.main()
