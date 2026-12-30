"""Tests of the cut of one_clip.py (the user, 2026-12-30): only the flights with their hit inside the bounds of the
point count, and the end of the last one counts up to a limit after the end (chain.cut_flights).
Usage: python -m unittest test_one_clip"""
import inspect
import math
import unittest
import chain


def flight(t0, t1, ev1=7, land_t=None):
    return {"t0": t0, "t1": t1, "ev0": 6, "ev1": ev1, "bounceEv": ev1, "bounce": [1.0, 5.0],
            "land": [1.0, 5.0], "landT": t1 if land_t is None else land_t, "landSigma": 0.1}


class CutFlights(unittest.TestCase):
    def test_a_hit_before_the_start_or_after_the_end_does_not_count(self):
        fls = [flight(9.5, 10.2), flight(10.5, 11.0), flight(12.0, 12.6), flight(13.1, 13.5)]
        out = chain.cut_flights(fls, 10.0, 13.0, 2.0)
        self.assertEqual([f["t0"] for f in out], [10.5, 12.0])

    def test_the_end_of_the_last_flight_counts_up_to_the_limit(self):
        out = chain.cut_flights([flight(12.0, 13.5)], 10.0, 13.0, 1.0)
        self.assertEqual((out[0]["ev1"], out[0]["bounceEv"], out[0]["t1"]), (7, 7, 13.5))

    def test_a_later_end_is_not_known(self):
        f = flight(12.0, 14.5)
        out = chain.cut_flights([f], 10.0, 13.0, 1.0)
        self.assertEqual((out[0]["ev1"], out[0]["bounceEv"], out[0]["bounce"], out[0]["t1"]), (None, None, None, 14.0))
        self.assertTrue(math.isnan(out[0]["landT"]) and math.isnan(out[0]["land"][0]))
        self.assertEqual(f["ev1"], 7, "the flights file stays as it is")


class Defaults(unittest.TestCase):
    def test_the_switches_are_off_by_default(self):
        # A normal detection run gives the same result as before: colors on, no cut
        p = inspect.signature(chain.evidence).parameters
        self.assertEqual((p["colors"].default, p["cut"].default), (True, None))


if __name__ == "__main__":
    unittest.main()
