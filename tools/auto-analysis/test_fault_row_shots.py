"""Tests of A181 (E411): a fault rally that chain.fault_rallies removes gives its shots to the fault clip of the next
rally (CHAIN_FAULT_ROW_SHOTS). Usage: python -m unittest test_fault_row_shots"""
import unittest
import chain


def ev(t, near=False, x=2.0, kind="serve"):
    return (t, near, kind, {"p0": [x, -11.0 if not near else 11.0, 2.5], "v0": [0.0, 20.0, 0.0]})


def row(a, b, shots):
    return {"start": a, "end": b, "fault": None, "chain": {"shots": [{"t": t, "end": e} for t, e in shots]}}


class FaultRowShots(unittest.TestCase):
    def setUp(self):
        self.old = chain.FAULT_ROW_SHOTS
        self.serves = [ev(100.5), ev(112.0)]          # the same server and side: a first fault, then the second serve

    def tearDown(self):
        chain.FAULT_ROW_SHOTS = self.old

    def rows(self, shots):
        return chain.fault_rallies([row(100.0, 106.0, shots), row(111.0, 120.0, ((112.0, "in"), (113.0, "in")))], self.serves)

    def test_on_by_default(self):
        self.assertTrue(chain.FAULT_ROW_SHOTS)

    def test_the_fault_clip_gets_the_shots_of_the_removed_row(self):
        chain.FAULT_ROW_SHOTS = True
        got = self.rows(((100.52, "net"),))
        self.assertEqual(len(got), 1)
        f = got[0]["fault"]
        self.assertAlmostEqual(f["t"], 100.5)
        self.assertTrue(f["fromRally"])
        self.assertEqual([s["t"] for s in f["chain"]["shots"]], [100.52])

    def test_only_the_shots_of_the_clip_window(self):
        # the app clip: 1 s before the serve event to 2.5 s after it (chain.FAULT_BEFORE, FAULT_AFTER)
        chain.FAULT_ROW_SHOTS = True
        got = self.rows(((99.3, "out"), (100.52, "out"), (102.9, "none"), (103.1, "in")))
        self.assertEqual([s["t"] for s in got[0]["fault"]["chain"]["shots"]], [100.52, 102.9])

    def test_no_shots_when_no_shot_is_at_the_serve(self):
        # lab m1020 34:36 (E412): the first shot of the removed row is 1.2 s after the serve event; the clip would
        # take it as its serve contact. With no shot within shot_chain.SB_AT of the serve event, no shots (the old way).
        chain.FAULT_ROW_SHOTS = True
        got = self.rows(((101.7, "out"),))
        self.assertNotIn("chain", got[0]["fault"])

    def test_off_gives_no_shots(self):
        chain.FAULT_ROW_SHOTS = False
        got = self.rows(((100.52, "net"),))
        self.assertNotIn("chain", got[0]["fault"])

    def test_the_shots_are_copies(self):
        chain.FAULT_ROW_SHOTS = True
        r1 = row(100.0, 106.0, ((100.52, "net"),))
        got = chain.fault_rallies([r1, row(111.0, 120.0, ((112.0, "in"),))], self.serves)
        got[0]["fault"]["chain"]["shots"][0]["end"] = "out"
        self.assertEqual(r1["chain"]["shots"][0]["end"], "net")


if __name__ == "__main__":
    unittest.main()
