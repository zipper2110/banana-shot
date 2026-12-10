"""E368: the audio hits (hits.npy of the audio stage) are an input of the flights key, and the audio stage is done
before the flights stage. Usage: python -m unittest test_flights_hits"""
import os, re, tempfile, unittest
from unittest import mock
import numpy as np
import ball_3d as b3
import bench, detect, lab

HERE = os.path.dirname(os.path.abspath(__file__))
TAG = "_ball_e38_dim_0000aaaa"


def text(name):
    return open(os.path.join(HERE, name), encoding="utf-8").read()


class Key(unittest.TestCase):
    def setUp(self):
        self.w = tempfile.mkdtemp(prefix="fh_")
        self.court = [os.path.join(self.w, f) for f in ("court_track.json", "court_track_refined.json")]
        for f in self.court:
            open(f, "w").write("[]")
        self.hits = os.path.join(self.w, "hits.npy")

    def key(self, hits):
        return detect.flight_keys(TAG, "", self.court + [hits])["flights"]

    def test_the_key_changes_with_the_hits(self):
        np.save(self.hits, np.array([[1.0, 12.0]]))
        k1 = self.key(self.hits)
        np.save(self.hits, np.array([[1.5, 12.0]]))
        self.assertNotEqual(self.key(self.hits), k1)

    def test_no_hits_file_is_hashed_as_a_dash(self):
        k = self.key(self.hits)
        self.assertEqual(k, self.key(os.path.join(self.w, "other_missing.npy")))
        np.save(self.hits, np.zeros((0, 6)))
        self.assertNotEqual(self.key(self.hits), k)

    def test_detect_and_the_plan_give_the_same_flights_inputs(self):
        call = r'flight_keys\((?:lab\.BLOB_TAG|tag), (cfg\["courtTrack"\], court_files \+ \[W\("hits\.npy"\)\], nb_key)\)'
        a = re.findall(call, text("detect.py"))
        b = re.findall(call, text("detect_plan.py"))
        self.assertEqual((len(a), len(b)), (1, 1))
        self.assertEqual(a, b)

    def test_the_bench_copies_and_hashes_the_hits(self):
        self.assertIn("hits.npy", bench.NET_COPY)


class AudioFirst(unittest.TestCase):
    def test_the_audio_stage_is_done_before_the_flights_stage(self):
        s = text("detect.py")
        flights = s.index("run_flight_parts(work, flight_keys(")
        serial = s.index('stage("audio", [W("feat_audio.npy"), W("feat_mel.npy")], stage_audio')   # levels 1 to 3
        launch = s.index("def side_launch(")                         # level 0: the side process starts the audio
        wait = s.index('side.wait_stages(["audio"])')                 # level 0: the main process waits for it
        self.assertLess(serial, flights)
        self.assertLess(launch, flights)
        self.assertLess(wait, flights)
        self.assertGreater(wait, flights - 300)                      # just before the flights

    def test_no_hits_file_gives_no_hits_and_no_error(self):
        d = tempfile.mkdtemp(prefix="fh_")
        b3._PHYS_HITS.clear()
        P = np.array([[1.0, 0, 0, 0], [0, 1.0, 0, 0], [0, 0, 1.0, 5.0]])
        with mock.patch.object(lab, "mdir", lambda m: d):
            self.assertEqual(len(b3.phys_hits("nohits")), 0)
            b3.PHYS_CTX.update(mid="nohits", w0=0.0)
            try:
                self.assertEqual(b3.phys_contacts(P, np.array([[0, 1.0, 1.0]])), [])
            finally:
                b3.PHYS_CTX.clear()
                b3._PHYS_HITS.clear()


if __name__ == "__main__":
    unittest.main()
