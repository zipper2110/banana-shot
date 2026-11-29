"""Tests of confidence (A67, E226): the confident level of a result row.
Usage: python -m unittest test_confidence"""
import os
import unittest
import confidence as cf


def row(case="out", p=0.95, start=100.0, old=None, new=None):
    return {"start": start, "end": start + 8.0, "pNearWins": p, "chain": {"case": case, "nearWins": new}, "lastShot": {"nearWins": old}}


SERVE = [(101.3, True, "toss+serve", {})]       # 1.3 s after the start: inside START_BAND


class Confidence(unittest.TestCase):
    def setUp(self):
        self.old = cf.FLAG

    def tearDown(self):
        cf.FLAG = self.old

    def test_the_default_is_on(self):
        if "CHAIN_CONFIDENT" not in os.environ:
            self.assertTrue(cf.FLAG)

    def test_off_the_rows_do_not_change(self):
        cf.FLAG = False
        rows = cf.apply([row()], SERVE)
        self.assertNotIn("confident", rows[0])
        self.assertNotIn("confidentLevel", rows[0])

    def test_a_seen_end_a_serve_at_the_start_and_a_large_margin_is_level_3(self):
        self.assertEqual(cf.level(row(p=0.05), SERVE), 3)
        cf.FLAG = True
        r = cf.apply([row()], SERVE)[0]
        self.assertEqual((r["confidentLevel"], r["confident"]), (3, True))

    def test_a_margin_from_08_to_09_is_level_2(self):
        self.assertEqual(cf.level(row(p=0.85), SERVE), 2)
        cf.FLAG = True
        self.assertFalse(cf.apply([row(p=0.85)], SERVE)[0]["confident"])

    def test_no_serve_event_in_the_band_is_level_1(self):
        self.assertEqual(cf.level(row(), []), 1)
        self.assertEqual(cf.level(row(), [(100.2, True, "serve", {})]), 1)    # 0.2 s after the start
        self.assertEqual(cf.level(row(), [(102.5, True, "serve", {})]), 1)    # 2.5 s after the start

    def test_a_toss_alone_is_not_a_serve_event(self):
        self.assertEqual(cf.level(row(), [(101.3, False, "toss", {})]), 1)

    def test_the_first_serve_event_of_the_window_counts(self):
        # a serve event 0.8 s before the start (a fault serve) comes first: outside the band
        self.assertEqual(cf.level(row(), [(99.2, True, "serve", {}), (101.3, True, "serve", {})]), 1)

    def test_level_4_needs_the_narrow_start_band_and_the_old_rule_agreement(self):
        self.assertEqual(cf.level(row(old=True, new=True), SERVE), 4)                       # serve 1.3 s after the start
        cf.FLAG = True
        r = cf.apply([row(old=False, new=False)], SERVE)[0]
        self.assertEqual((r["confidentLevel"], r["confident"]), (4, True))
        self.assertEqual(cf.level(row(old=True, new=False), SERVE), 3)                      # the rules disagree
        self.assertEqual(cf.level(row(old=None, new=True), SERVE), 3)                       # no old rule winner
        self.assertEqual(cf.level(row(old=True, new=True), [(101.9, True, "serve", {})]), 3)   # 1.9 s: level 3 band only
        self.assertEqual(cf.level(row(old=True, new=True, p=0.85), SERVE), 2)                # margin under 0.9

    def test_an_early_old_or_none_case_is_level_0(self):
        for c in ("out_early", "old_out", "none", None, "late_in"):
            self.assertEqual(cf.level(row(case=c), SERVE), 0, c)

    def test_a_row_with_no_winner_is_not_above_level_1(self):
        self.assertEqual(cf.level(row(p=0.5), SERVE), 1)
        self.assertEqual(cf.level(row(p=None), SERVE), 1)


if __name__ == "__main__":
    unittest.main()
