"""Tests of the rule of a point with moved bounds (one_clip.py, chain.cut_point; S5, advanced-engine-note.md part 18).
Usage: python -m unittest test_one_clip"""
import inspect
import unittest
from unittest import mock
import chain
import one_clip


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
        pt, ns = chain.cut_point(window(), nets, float("-inf"), 13.0, 8.0)
        self.assertEqual([f["t0"] for f in pt["flights"]], [10.0, 12.0])
        self.assertEqual(pt["flights"][1]["bounceEv"], 1, "the bounce of the last shot after the end stays")
        self.assertEqual(pt["events"][2]["kind"], "cut")
        self.assertEqual([k[0] for k in pt["kinks"]], [12.5])
        self.assertEqual(ns, [{"t": 12.9}])
        self.assertEqual(pt["end"], 15.0, "the end of the rally end model stays")

    def test_a_later_start_leaves_out_the_shots_before_it(self):
        pt, _ = chain.cut_point(window(), [{"t": 10.5}], 11.0, 15.0, 8.0)
        self.assertEqual([f["t0"] for f in pt["flights"]], [12.0, 14.0])

    def test_the_window_stays_when_the_bounds_cut_nothing(self):
        w = window()
        pt, _ = chain.cut_point(w, [], float("-inf"), 15.0, 8.0)
        self.assertEqual(pt["flights"], w["flights"])
        self.assertEqual(pt["end"], 15.0)


class LaterEnd(unittest.TestCase):
    """S5 (part 18, "The point was over"): a later end judges with the end of the row first."""
    row = {"start": 10.0, "end": 15.0}

    def calls(self, over):
        seen = []

        def ev(row, a, t_model, t_from, t_to, *rest):
            seen.append((t_model, t_to))
            return {"pBall": t_model}, ({"last": 0}, 17.5)
        with mock.patch.object(one_clip, "evidence", ev), mock.patch.object(one_clip, "over", lambda e, t: over):
            r = one_clip.judge(self.row, 10.0, float("-inf"), 17.0, None, None, None)
        return r["pBall"], seen

    def test_a_point_that_was_over_keeps_the_result_of_the_row_end(self):
        self.assertEqual(self.calls(True), (15.0, [(15.0, 15.0)]))

    def test_a_point_that_was_not_over_runs_the_end_model_with_the_new_end(self):
        self.assertEqual(self.calls(False), (17.0, [(15.0, 15.0), (17.0, 17.0)]))

    def test_an_earlier_end_keeps_the_row_end_for_the_end_model(self):
        with mock.patch.object(one_clip, "evidence", lambda row, a, tm, tf, tt, *r: ({"m": (tm, tt)}, None)):
            self.assertEqual(one_clip.judge(self.row, 10.0, float("-inf"), 13.0, None, None, None)["m"], (15.0, 13.0))

    def test_the_end_of_the_import_is_not_a_longer_point(self):
        # S5: the import put 0.5 s after the row end; the user moved only the start
        self.assertEqual(one_clip.end_of(self.row, 15.5, 0.5), 15.0)
        self.assertEqual(one_clip.end_of(self.row, 16.0, 0.5), 16.0)
        self.assertEqual(one_clip.end_of(self.row, 15.5, 0.0), 15.5)

    def test_over(self):
        def shot(end="bounce", bounces=1):
            return {"last": 0, "shots": [{"end": end, "bounces": [None] * bounces, "net": None}]}
        with mock.patch.object(chain.sc, "shot_end", lambda sh: (sh["end"],)), \
                mock.patch.object(chain.sc, "net_stop", lambda sh, t: False):
            self.assertTrue(one_clip.over(shot("out"), 17.5))
            self.assertTrue(one_clip.over(shot(bounces=2), 17.5))
            self.assertFalse(one_clip.over(shot(), 17.5))
            self.assertFalse(one_clip.over({"last": None, "shots": []}, 17.5))


class Defaults(unittest.TestCase):
    def test_the_switches_are_off_by_default(self):
        # A normal detection run gives the same result as before: colors on, no cut
        p = inspect.signature(chain.evidence).parameters
        self.assertEqual((p["colors"].default, p["cut"].default), (True, None))


if __name__ == "__main__":
    unittest.main()
