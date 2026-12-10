"""Tests of the "entry before" of case_history: a pair entry (the note names a pair) is not the entry before.
Usage: python -m unittest test_case_history_prev"""
import unittest
import case_history as ch


def e(name, note="", level="small", flights="remake"):
    return {"entry": name, "note": note, "level": level, "labFlights": flights}


class EntryBefore(unittest.TestCase):
    def test_a_pair_entry_after_the_real_run_is_skipped(self):
        lines = [e("a"), e("b", "S5 night 2026-12-11: origin/auto-detect 1c8d4a87"),
                 e("c", "S5 night pair: 1c8d4a87 with label_faults.py of af5fb351^")]
        self.assertEqual(ch.entry_before(lines, "small", "remake")["entry"], "b")

    def test_the_a51_pairs_are_skipped_too(self):
        lines = [e("a", "A51: M2 measures on the head 0a1728b5"), e("b", "A51 pair: the head 0a1728b5 with RETURN_FIT=0")]
        self.assertEqual(ch.entry_before(lines, "small", "remake")["entry"], "a")

    def test_the_word_pair_only_counts_as_a_whole_word(self):
        lines = [e("a"), e("b", "repair of the window; pairs of rows")]
        self.assertEqual(ch.entry_before(lines, "small", "remake")["entry"], "b")

    def test_level_and_flights_must_match(self):
        lines = [e("a"), e("b", level="full"), e("c", flights="frozen")]
        self.assertEqual(ch.entry_before(lines, "small", "remake")["entry"], "a")
        old = {"entry": "x", "level": "small"}                     # an old entry with no labFlights: remake
        self.assertEqual(ch.entry_before([old], "small", "remake")["entry"], "x")

    def test_no_entry_gives_none(self):
        self.assertIsNone(ch.entry_before([e("a", "A51 pair: x")], "small", "remake"))
        self.assertIsNone(ch.entry_before([], "small", "remake"))


if __name__ == "__main__":
    unittest.main()
