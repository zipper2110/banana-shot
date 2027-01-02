"""Tests of the blind click page (ball_click.py): the order of the moments and the saved answers."""
import unittest

import ball_click as bc

M = [{"n": i, "frame": 1000 + 10 * i, "t": i / 10, "group": [1000 + 10 * i - 2, 1000 + 10 * i]} for i in range(30)]


class Slots(unittest.TestCase):
    def test_repeats_come_later_and_once(self):
        s = bc.slots(M, 5, 7)
        self.assertEqual(len(s), 35)
        self.assertEqual([x["k"] for x in s], list(range(35)))
        first = {x["n"]: x["k"] for x in s if not x["repeat"]}
        rep = [x for x in s if x["repeat"]]
        self.assertEqual(len({x["n"] for x in rep}), 5)
        for x in rep:
            self.assertGreater(x["k"] - first[x["n"]], 10)
        self.assertEqual([x["n"] for x in s if not x["repeat"]], list(range(30)))

    def test_same_seed_same_order(self):
        self.assertEqual(bc.slots(M, 5, 7), bc.slots(M, 5, 7))


class Answer(unittest.TestCase):
    meta = {"coords": "c", "video": "v.mp4", "slots": bc.slots(M[:3], 1, 1)}

    def test_ball_place_in_both_sizes(self):
        u = bc.answer({}, self.meta, {"k": 1, "state": "ball", "x4k": 2000.04, "y4k": 1001, "zoom": 2}, "now")
        a = u["answers"]["1"]
        self.assertEqual((a["x4k"], a["y4k"], a["x"], a["y"], a["frame"], a["state"]), (2000.0, 1001.0, 1000.0, 500.5, 1010, "ball"))
        self.assertTrue(u["blind"])
        self.assertEqual(u["at"], 1)

    def test_state_replaces_place(self):
        u = bc.answer({}, self.meta, {"k": 0, "state": "ball", "x4k": 5, "y4k": 5}, "a")
        u = bc.answer(u, self.meta, {"k": 0, "state": "hidden"}, "b")
        self.assertNotIn("x4k", u["answers"]["0"])

    def test_bad_input(self):
        for e in ({"k": 9, "state": "none"}, {"k": 0, "state": "maybe"}, {"k": 0, "state": "ball", "x4k": -1, "y4k": 3}):
            with self.assertRaises(ValueError):
                bc.answer({}, self.meta, e, "now")

    def test_at_only(self):
        u = bc.answer({}, self.meta, {"at": 2}, "now")
        self.assertEqual((u["at"], u["answers"]), (2, {}))


if __name__ == "__main__":
    unittest.main()
