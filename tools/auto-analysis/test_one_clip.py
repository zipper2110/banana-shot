"""Tests of the rule of a point with moved bounds (one_clip.py, chain.cut_point; S5, advanced-engine-note.md part 18).
Usage: python -m unittest test_one_clip"""
import inspect
import unittest
from unittest import mock
import chain


def fl(t0, t1, bounce=None):
    return {"t0": t0, "t1": t1, "bounceEv": bounce}


def window():
    """Shots at 10, 12 (bounce at 12.8, event 1) and 14 (bounce at 14.7, event 2); the detection end is 15."""
    events = [{"t": 10.6, "kind": "bounce"}, {"t": 12.8, "kind": "bounce"}, {"t": 14.7, "kind": "bounce"}]
    flights = [fl(10.0, 10.6, 0), fl(12.0, 12.8, 1), fl(14.0, 14.7, 2)]
    return {"start": 10.0, "end": 15.0, "flights": flights, "kinks": [[12.5], [14.5]], "events": events}


def build(flights, events, nets, min_speed, **k):
    """A stand-in of shot_chain.build: one shot for each flight."""
    return [{"t": f["t0"], "fl": [f]} for f in flights]


class CutPoint(unittest.TestCase):
    def setUp(self):
        p = mock.patch.object(chain.sc, "build", build)
        p.start()
        self.addCleanup(p.stop)

    def test_a_hit_after_the_new_end_goes_with_its_data_and_the_bounce_before_it_stays(self):
        nets = [{"t": 12.9}, {"t": 14.3}]
        pt, ns = chain.cut_point(window(), nets, 15.0, float("-inf"), 13.0, 8.0)
        self.assertEqual([f["t0"] for f in pt["flights"]], [10.0, 12.0])
        self.assertEqual(pt["flights"][1]["bounceEv"], 1, "the bounce of the last shot after the end stays")
        self.assertEqual(pt["events"][2]["kind"], "cut")
        self.assertEqual([k[0] for k in pt["kinks"]], [12.5])
        self.assertEqual(ns, [{"t": 12.9}])
        self.assertEqual(pt["end"], 15.0, "no added part: the end of the detection selects the last shot")

    def test_a_hit_in_the_added_part_counts_and_moves_the_end(self):
        w = window()
        w["flights"].append(fl(16.0, 16.5))
        pt, _ = chain.cut_point(w, [], 15.0, float("-inf"), 17.0, 8.0)
        self.assertEqual(len(pt["flights"]), 4)
        self.assertAlmostEqual(pt["end"], 16.0 - chain.T_CUT_E2E + 0.1)

    def test_a_later_start_leaves_out_the_shots_before_it(self):
        pt, _ = chain.cut_point(window(), [{"t": 10.5}], 15.0, 11.0, 15.0, 8.0)
        self.assertEqual([f["t0"] for f in pt["flights"]], [12.0, 14.0])

    def test_the_window_stays_when_the_bounds_cut_nothing(self):
        w = window()
        pt, _ = chain.cut_point(w, [], 15.0, float("-inf"), 15.0, 8.0)
        self.assertEqual(pt["flights"], w["flights"])
        self.assertEqual(pt["end"], 15.0)


class Defaults(unittest.TestCase):
    def test_the_switches_are_off_by_default(self):
        # A normal detection run gives the same result as before: colors on, no cut
        p = inspect.signature(chain.evidence).parameters
        self.assertEqual((p["colors"].default, p["cut"].default), (True, None))


if __name__ == "__main__":
    unittest.main()
