"""A160: tests of the "seen" event layer of score_events.py (the case/1 expect.seen format, agreed with S5).
Usage: python -m unittest test_seen_layer"""
import unittest
import score_events as se


class Seen(unittest.TestCase):
    def test_serve_faults_from_the_labels(self):
        ev = [{"kind": "serve", "end": "far", "fault": False, "t": 10.0}, {"kind": "net", "net": "stop", "t": 10.8},
              {"kind": "serve", "end": "far", "fault": False, "t": 20.0}, {"kind": "bounce", "out": False, "t": 20.7},
              {"kind": "serve", "end": "near", "fault": True, "t": 30.0},
              {"kind": "serve", "end": "near", "fault": False, "t": 40.0}, {"kind": "bounce", "out": True, "t": 44.0}]
        f = [e["fault"] for e in se.serve_faults(ev) if e["kind"] == "serve"]
        self.assertEqual(f, [True, False, True, False])          # the out bounce of 40 s is 4 s later: not its end
        self.assertFalse(ev[0]["fault"])                           # the input stays

    def test_match_with_fields_and_extra(self):
        seen = [{"kind": "shot", "end": "near", "t": 5.0}, {"kind": "bounce", "out": True, "t": 5.6},
                {"kind": "serve", "end": "far", "fault": False, "t": 1.0}, {"kind": "net", "net": "cord", "t": 9.0}]
        det = {"shot": [{"t": 5.2, "end": "near"}, {"t": 1.05, "end": "far"}, {"t": 7.0, "end": "far"}],
               "bounce": [{"t": 5.75, "out": True}, {"t": 5.62, "out": False}],
               "serve": [{"t": 1.1, "end": "far", "fault": None}], "net": []}
        items, extra = se.seen_match(seen, det)
        by = {x["label"]["kind"]: x for x in items}
        self.assertTrue(by["shot"]["ok"])
        self.assertEqual(by["bounce"]["detected"]["t"], 5.62)     # the nearest pair; its "out" is wrong
        self.assertFalse(by["bounce"]["ok"])
        self.assertIn("out False", by["bounce"]["why"])
        self.assertIn("fault None", by["serve"]["why"])
        self.assertEqual(by["net"]["why"], "not seen")
        self.assertEqual([e["t"] for e in extra["shot"]], [7.0])   # the serve contact at 1.05 s is not an extra shot
        self.assertEqual([e["t"] for e in extra["bounce"]], [5.75])

    def test_the_tol_of_an_item(self):
        items, _ = se.seen_match([{"kind": "net", "net": "stop", "t": 3.0, "tol": 0.1}], {"net": [{"t": 3.3, "net": "stop"}]})
        self.assertFalse(items[0]["ok"])

    def test_match_case(self):
        old = se.seen_events
        se.seen_events = lambda data, r0, r1: {"serve": [], "shot": [{"t": 2.0, "end": "far"}, {"t": 8.0, "end": "near"}],
                                               "bounce": [], "net": []}
        try:
            seen = [{"kind": "shot", "end": "far", "t": 2.1}, {"kind": "shot", "end": "near", "t": 30.0}]
            r = se.match_case(seen, None, (0.0, 12.0), (0.0, 10.0), data={"x": 1})
            self.assertTrue(r["pass"])                             # the item at 30 s is outside the eval range
            self.assertEqual(len(r["items"]), 1)
            r = se.match_case(seen, None, (0.0, 12.0), (0.0, 10.0), no_extra=True, data={"x": 1})
            self.assertFalse(r["pass"])                            # the shot at 8 s has no label
            self.assertEqual([e["t"] for e in r["extra"]], [8.0])
        finally:
            se.seen_events = old


if __name__ == "__main__":
    unittest.main()
