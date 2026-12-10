"""A164 (E380): the Rough section of bench.py: lab LOMO found / false rows of rally_model.rough_name(), the model
files in model_hashes, and a report whose ball part does not change. CPU; the lab data folder for the model files."""
import os, unittest

import bench
import rally_model

R = {"model": "basedelta", "perMatch": {"m1015": {"found": 90, "false": 5, "marked": 96},
                                        "m1020": {"found": 140, "false": 9, "marked": 152}},
     "found": 230, "false": 14, "marked": 248}
MAN = {"time": "t", "commit": "0" * 12, "dirty": False, "switches": {"chain": {}, "env": {}}, "hash": "h"}


class RoughSection(unittest.TestCase):
    def test_lines(self):
        self.assertEqual(bench.rough_lines(None), [])
        txt = "\n".join(bench.rough_lines(R))
        self.assertIn("## Rough level (no ball pass), lab LOMO: m1015, m1020", txt)
        self.assertIn("Rally model `basedelta`", txt)
        self.assertIn("| m1020 | 140 | 9 | 152 |", txt)
        self.assertIn("| **Total** | **230** | **14** | 248 |", txt)

    def test_report_shows_the_section_and_skips_it_in_the_sets(self):
        txt = bench.report(MAN, {bench.ROUGH_SET: R}, {}, None)
        self.assertIn("## Rough level", txt)
        self.assertNotIn("## Rough LOMO", txt)
        self.assertEqual(bench.report(MAN, {}, {}, None) + "\n".join(bench.rough_lines(R)) + "\n",
                         txt)                            # the section only adds lines at the end

    def test_model_files_of_the_rough_model(self):
        fs = [os.path.basename(f) for f in bench.rough_model_files()]
        name = rally_model.rough_name()
        self.assertEqual(len(fs), 5 * rally_model.SEEDS if name == "basedelta" else len(fs))
        self.assertTrue(all(f.startswith(f"rally_{name}_") for f in fs), fs)
        self.assertNotIn("rally_base.pt", fs)
        keys = bench.model_hashes()
        for f in fs:
            self.assertIn("models/" + f, keys)
        self.assertIn("models/rally_ball_t2_h.pt", keys)      # the ball models stay in the manifest


if __name__ == "__main__":
    unittest.main()
