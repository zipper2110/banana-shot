"""Tests of the row-chain hit measure and the "after the point" count of case_history (S4 E173, S5 E139).
Usage: python -m unittest test_case_history_hits"""
import unittest
import case_history as ch


def row(a, b, shots=(), fault_shots=None):
    r = {"start": a, "end": b, "chain": {"shots": [{"t": t, "near": True} for t in shots]}}
    if fault_shots is not None:
        r["fault"] = {"chain": {"shots": [{"t": t} for t in fault_shots]}}
    return r


class RowShots(unittest.TestCase):
    def test_the_chain_window_of_a_row_is_start_minus_1_to_end_plus_2_5(self):
        rows = [row(100.0, 110.0, [99.2, 105.0, 112.4])]
        self.assertTrue(ch.covered(rows, 99.0))
        self.assertTrue(ch.covered(rows, 112.5))
        self.assertFalse(ch.covered(rows, 98.9))
        self.assertFalse(ch.covered(rows, 112.6))

    def test_all_rows_that_meet_the_window_give_shots_inside_the_window(self):
        # a false row can hold a real hit (s016 50:43): all rows, not only the matched ones
        rows = [row(100.0, 110.0, [101.0, 109.0]), row(111.5, 113.0, [111.6]), row(200.0, 210.0, [201.0])]
        got = [s["t"] for s in ch.row_shots(rows, 108.0, 112.0)]
        self.assertEqual(got, [109.0, 111.6])

    def test_a_serve_on_a_fault_clip(self):
        rows = [row(100.0, 110.0, [101.0], fault_shots=[95.2])]
        self.assertTrue(ch.fault_clip_serve(rows, 95.4))
        self.assertFalse(ch.fault_clip_serve(rows, 95.6))      # outside TOL_HIT 0.3 s
        self.assertFalse(ch.fault_clip_serve([row(100.0, 110.0, [95.4])], 95.4))   # a row shot is not a fault clip


class AfterPoint(unittest.TestCase):
    def test_a_false_event_after_the_last_label_of_a_point_counts_apart(self):
        ev = [{"t": t} for t in (100.0, 101.0, 104.0, 130.0, 131.0)]
        points = [{"events": ev[:3]}, {"events": ev[3:]}]
        gaps = ch.dead_gaps(points, ev)
        self.assertEqual(gaps, [(104.0, 130.0), (131.0, float("inf"))])
        # 102.5: inside the point (a false event); 105 and 129: after the point; 140: after the last point
        self.assertEqual(ch.after_point([102.5, 105.0, 129.0, 140.0], gaps), 3)
        self.assertEqual(ch.after_point([104.0, 130.0], gaps), 0)   # at a labeled event: not after the point


class UserCheck(unittest.TestCase):
    """The user's check of s048 (label_checks.json, 2026-12-09: no fault serve in the span) reaches the measures."""
    def setUp(self):
        self.old = ch.window, ch.se.chain_shots, ch.lm.event_errors
        ch.window = lambda row, L=None: (5912.0, 5931.0)                 # the label window of s048 (about)
        ch.se.chain_shots = lambda data, a, b: []                         # no flights: only the fault clip is measured
        ch.lm.event_errors = lambda *a: {}

    def tearDown(self):
        ch.window, ch.se.chain_shots, ch.lm.event_errors = self.old

    def clips(self, fid):
        # the user's marks of s048: the serve that starts p2 and its bounce in; a chain fault clip at 5916.2 s
        L = {"events": [{"kind": "serve", "end": "near", "fault": False, "t": 5928.9063},
                        {"kind": "bounce", "out": False, "seen": True, "t": 5929.7895, "court": [-2.9, 3.1]}]}
        rows = [{"start": 5920.0, "end": 5924.0, "chain": {"shots": []}, "fault": {"t": 5916.0, "chain": {"shots": [{"t": 5916.2}]}}}]
        return ch.fragment({"id": fid, "match": "m1021", "points": []}, L, {"full": {"events": []}, "nets": []}, rows)["faultClips"]

    def test_a_checked_fragment_counts_the_clip_with_no_serve_as_wrong(self):
        fc = self.clips("s048")
        self.assertEqual((fc["clips"], fc["wrong"], fc["noServe"]), (1, 1, 0))
        self.assertEqual(fc["detail"][0]["userCheck"], "2026-12-09")

    def test_a_fragment_with_no_check_keeps_no_serve_label(self):
        fc = self.clips("s999")
        self.assertEqual((fc["clips"], fc["wrong"], fc["noServe"]), (1, 0, 1))

class SeenBounces(unittest.TestCase):
    """A182 (manager, after S4 E440): the bounces found among the seen bounces, apart from the hidden ones (the user's
    I key: "seen": false). A hidden bounce is not in the picture, so its miss is not a detection error."""
    def setUp(self):
        self.old = ch.window, ch.se.chain_shots, ch.lm.event_errors
        ch.window = lambda row, L=None: (100.0, 120.0)
        ch.se.chain_shots = lambda data, a, b: []
        ch.lm.event_errors = lambda *a: {}

    def tearDown(self):
        ch.window, ch.se.chain_shots, ch.lm.event_errors = self.old

    def test_seen_and_hidden_bounces_count_apart(self):
        b = lambda t, seen=None: dict({"kind": "bounce", "out": False, "t": t, "court": [0.0, 5.0]}, **({} if seen is None else {"seen": seen}))
        L = {"events": [{"kind": "serve", "end": "near", "t": 101.0}, b(101.8, True), {"kind": "shot", "end": "far", "t": 102.6},
                        b(103.5, False), {"kind": "shot", "end": "near", "t": 104.4}, b(105.3), b(106.9, False)]}
        data = {"full": {"events": [{"kind": "bounce", "t": 101.82}, {"kind": "bounce", "t": 106.88}]}, "nets": []}
        f = ch.fragment({"id": "x001", "match": "m1021", "points": []}, L, data, [])
        self.assertEqual({k: f["bounces"][k] for k in ("labeled", "matched", "seenLabeled", "seenMatched", "hiddenLabeled", "hiddenMatched")},
                         {"labeled": 4, "matched": 2, "seenLabeled": 2, "seenMatched": 1, "hiddenLabeled": 2, "hiddenMatched": 1})
        t = ch.total([f])
        self.assertEqual((t["bounces_seenMatched"], t["bounces_seenLabeled"], t["bounces_hiddenMatched"], t["bounces_hiddenLabeled"]), (1, 2, 1, 2))

class LastShotEnd(unittest.TestCase):
    """E442 (manager, after S4 E441; meanings from S3): "own" and "stop" (also _early) are net ends. "back_stop" is the
    end of the shot before the last tracked shot (net, out, or own = net); with no such shot it has no end. A point
    whose chain case has no end counts as a miss, not dropped, and apart as "chain has no end"."""
    def setUp(self):
        self.old = ch.window, ch.se.chain_shots, ch.lm.event_errors
        ch.window = lambda row, L=None: (100.0, 200.0)
        ch.se.chain_shots = lambda data, a, b: []
        ch.lm.event_errors = lambda *a: {}

    def tearDown(self):
        ch.window, ch.se.chain_shots, ch.lm.event_errors = self.old

    def test_the_end_of_the_new_chain_cases(self):
        end = lambda c, shots=(): ch.chain_end({"chain": {"used": True, "case": c, "shots": [{"end": k} for k in shots]}})
        self.assertEqual([end(c) for c in ("own", "own_early", "stop", "stop_early", "out_line", "in_early", "net_hi", "back", "none")],
                         ["net", "net", "net", "net", "out", "in", "net", None, None])
        self.assertEqual(end("back_stop", ["in", "out", "none"]), "out")      # the shot before the last ended out
        self.assertEqual(end("back_stop", ["in", "own", "in"]), "net")        # own: it did not cross the net
        self.assertEqual(end("back_stop", ["in", "in", "none"]), None)        # the old rule only: not known

    def test_a_point_with_no_chain_end_counts_as_a_miss(self):
        pts, rows, ev = [], [], []
        for k, (case, label_out) in enumerate([("out_seen", True), ("own", False), ("back", True)]):
            a = 110.0 + 20 * k
            pts.append({"id": f"p{k}", "startMs": a * 1000, "endMs": (a + 6) * 1000})
            rows.append({"start": a - 1, "end": a + 6, "chain": {"used": True, "case": case, "shots": []}, "serverNear": True})
            ev += [{"kind": "serve", "end": "near", "t": a + 0.5},
                   {"kind": "bounce", "out": False, "seen": True, "t": a + 1.3, "court": [0.0, 4.0]},
                   {"kind": "shot", "end": "far", "t": a + 2.1}]
            ev.append({"kind": "bounce", "out": True, "seen": True, "t": a + 3.0, "court": [0.0, -13.0]} if label_out
                      else {"kind": "net", "net": "stop", "t": a + 2.6})
        f = ch.fragment({"id": "x001", "match": "m1021", "points": pts}, {"events": ev}, {"full": {"events": []}, "nets": []}, rows)
        self.assertEqual((f["serves"]["lastOk"], f["serves"]["lastN"], f["serves"]["lastNoEnd"]), (2, 3, 1))
        t = ch.total([f])
        self.assertEqual((t["serve_lastOk"], t["serve_lastN"], t["serve_lastNoEnd"]), (2, 3, 1))


if __name__ == "__main__":
    unittest.main()
