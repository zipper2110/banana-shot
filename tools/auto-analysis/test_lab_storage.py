"""Lab storage page (cleanup iteration 2): lab_storage.py on a temp lab with hard links and a junction.
Usage: python -m unittest test_lab_storage"""
import json, os, shutil, subprocess, tempfile, unittest
import lab_storage as S


def put(root, rel, size):
    p = os.path.join(root, *rel.split("/"))
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "wb") as f:
        f.write(b"x" * size)
    return p


def find(nd, path):
    if nd["path"] == path:
        return nd
    for c in nd.get("children", []):
        r = find(c, path)
        if r:
            return r
    return None


class Scan(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.root = tempfile.mkdtemp().replace("\\", "/")
        r = cls.root
        a = put(r, "ws/s3/a1/sub/x.jpg", 100)
        os.makedirs(r + "/ws/s3/a2/sub")
        os.link(a, r + "/ws/s3/a2/sub/x.jpg")                     # both links inside ws/s3
        f = put(r, "data/m1/kf/00001.jpg", 50)
        os.makedirs(r + "/ws/s3/a1/kf2")
        os.link(f, r + "/ws/s3/a1/kf2/00001.jpg")                 # a link shared by data and ws
        put(r, "data/m1/feat_ball.npy", 30)
        put(r, "data/m1/run.log", 5)
        put(r, "ws/s3/e7/result.json", 7)
        subprocess.run(["cmd", "/c", "mklink", "/J", os.path.normpath(r + "/ws/s3/a1/kf"),
                        os.path.normpath(r + "/data/m1/kf")], check=True, capture_output=True)
        cls.outdir = tempfile.mkdtemp()
        cls.out = os.path.join(cls.outdir, "scan.json")                # outside the scanned root
        cls.res = S.run_scan(r, cls.out)

    @classmethod
    def tearDownClass(cls):
        os.rmdir(os.path.join(cls.root, "ws", "s3", "a1", "kf"))   # the junction only, not its target
        shutil.rmtree(cls.root)
        shutil.rmtree(cls.outdir)

    def test_the_scan_does_not_go_into_the_junction_and_lists_it_with_its_target(self):
        t = self.res["tree"]
        self.assertEqual(t["files"], 7)                       # 7 file paths; the frame behind the junction is not counted again
        self.assertTrue(os.path.isfile(self.root + "/data/m1/kf/00001.jpg"))
        j = self.res["junctions"]
        self.assertEqual(len(j), 1)
        self.assertEqual(j[0]["path"], "ws/s3/a1/kf")
        self.assertEqual(j[0]["target"].lower(), (self.root + "/data/m1/kf").lower())
        self.assertTrue(j[0]["targetInLab"])
        self.assertEqual(j[0]["targetNode"], "data/m1/kf frames")
        self.assertEqual(j[0]["node"], "ws/s3/a1")
        self.assertEqual(find(t, "ws/s3/a1")["junctionsOut"], 1)
        self.assertEqual(find(t, "data/m1/kf frames")["junctionsIn"], 1)

    def test_freed_counts_a_file_only_where_all_its_links_are(self):
        t = self.res["tree"]
        self.assertEqual(find(t, "ws/s3/a1/sub")["bytes"], 100)
        self.assertEqual(find(t, "ws/s3/a1/sub")["freed"], 0)    # the other link is in a2
        self.assertEqual(find(t, "ws/s3")["freed"], 100 + 7)     # x.jpg (both links), result.json; not the data link
        self.assertEqual(find(t, "ws")["bytes"], 100 + 100 + 50 + 7)
        self.assertEqual(find(t, "data/m1")["freed"], 30 + 5)    # the frame also lives in ws
        self.assertEqual(t["freed"], 100 + 50 + 30 + 5 + 7)      # the whole lab: each file once
        self.assertEqual(self.res["stats"]["uniqueBytes"], 100 + 50 + 30 + 5 + 7)

    def test_shares_name_the_other_node_and_the_bytes(self):
        t = self.res["tree"]
        self.assertIn(["ws", 50], find(t, "data")["shares"])
        self.assertIn(["ws/s3/a2", 100], find(t, "ws/s3/a1")["shares"])
        self.assertIn(["data/m1/kf frames", 50], find(t, "ws/s3/a1/kf2")["shares"])

    def test_data_match_folders_split_by_kind_and_types(self):
        m = find(self.res["tree"], "data/m1")
        self.assertEqual(sorted(c["name"] for c in m["children"]), ["features (feat_*)", "kf frames", "logs"])
        self.assertEqual(m["types"], {"frames": 50, "arrays": 30, "logs": 5})

    def test_the_api_adds_the_action_state_from_the_plan_and_the_journal(self):
        notes = os.path.join(self.outdir, "notes.json")
        with open(notes, "w", encoding="utf-8") as f:
            json.dump({"notes": {"ws/s3/a1": {"what": "test"}}}, f)
        d = S.api({"A1": "done", "A2": "running"}, "| E7 | 2026-12-01 | A2 check |", self.out, notes)
        self.assertEqual(d["actions"]["ws/s3/a1"], {"id": "A1", "state": "closed", "status": "done"})
        self.assertEqual(d["actions"]["ws/s3/a2"]["state"], "open")
        self.assertEqual(d["actions"]["ws/s3/e7"]["openRefs"], ["A2"])
        self.assertEqual(d["notes"]["ws/s3/a1"]["what"], "test")
        self.assertIsNone(d["running"])


if __name__ == "__main__":
    unittest.main()
