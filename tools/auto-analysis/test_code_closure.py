"""Tests of the code part of the stage keys (G12 follow-up, S2 item 13). Usage: python -m unittest test_code_closure"""
import json, os, tempfile, unittest
import numpy as np
import code_closure
import detect

# The modules in the import closure of the ball stage and of the pose stage that are not in their hand lists
# (detect.BALL_CODE, detect.POSE_CODE), each with the reason why a change of it does not change the output
# (decision 90f2389d). A new module in a closure makes the test fail: put it into the hand list, or here with a reason.
BALL_NO_EFFECT = {"lab": "paths, the video path and the match table; the time base enters the tag through n"}
POSE_NO_EFFECT = {"lab": "the path of the work folder"}
IMAGE_NO_EFFECT = {"lab": "the path of the work folder (feat_dino reads the kf pictures with glob)"}    # item 16
# Level 1 of the net band (detect.NETMASK_CODE, item 6 (b)): the modules of its closure that are not in the hand list.
# fill_in imports ball_wasb: the ball tag (detect.BALL_CODE) is a part of the level-1 key and covers it and its imports.
# Item 17 (E119): the ball stage in parts makes the level-1 file with net_band_join.join_parts (not in the key). The
# test of identical arrays (one pass against parts) is test_ball_parts.MaskParts, so each change of the join is checked.
MASK_PARTS = ("net_band_join",)
MASK_NO_EFFECT = {"lab": "paths, the video path and the match table (as for the ball tag)",
                  "net_band_join": "the join gives the same arrays as the one pass (test_ball_parts.MaskParts)"}


def module_folder(sources):
    d = tempfile.mkdtemp(prefix="cc_")
    for name, text in sources.items():
        open(os.path.join(d, name + ".py"), "w").write(text)
    return d


def names(code):
    return {f[:-3] for f in code}


class CodeClosure(unittest.TestCase):
    def test_follows_imports_also_inside_functions(self):
        d = module_folder({"a": "import os\ndef f():\n    import b\n", "b": "from c import x\nimport numpy as np\n",
                           "c": "x = 1\nfrom . import d\n", "d": "y = 2\n"})
        self.assertEqual(code_closure.modules("a", folder=d), ["a", "b", "c"])     # no os, numpy; no relative import

    def test_flights_key_has_serve_ball(self):
        # The gap that S1 found: feat_wasb imports serve_ball, and feat_wasb.npy is an output of the flights stage.
        mods = code_closure.modules(*detect.STAGE_ENTRIES["flights"])
        for m in ("serve_ball", "feat_wasb", "ball_full", "net_events", "court_refine", "frame_times"):
            self.assertIn(m, mods)

    def test_each_closure_stage_has_its_entry_modules(self):
        for stage, entries in detect.STAGE_ENTRIES.items():
            for m in entries:
                self.assertTrue(os.path.exists(os.path.join(code_closure.HERE, m + ".py")), f"{stage}: {m}")

    def test_ball_tag_covers_its_closure(self):
        keyed = names(detect.BALL_CODE)
        self.assertEqual(set(code_closure.modules(*keyed)) - keyed, set(BALL_NO_EFFECT))

    def test_10_bit_ball_tag_covers_its_closure(self):
        # E200: the tag of a video with more than 8 bits also has decode10.py; its imports must be in the tag too.
        keyed = names(detect.BALL_CODE) | names(detect.BALL_CODE_10BIT)
        self.assertEqual(set(code_closure.modules(*keyed)) - keyed, set(BALL_NO_EFFECT))

    def test_netmask_key_covers_its_closure(self):
        keyed = names(detect.NETMASK_CODE) | names(detect.BALL_CODE)
        self.assertEqual(set(code_closure.modules(*names(detect.NETMASK_CODE), *MASK_PARTS)) - keyed, set(MASK_NO_EFFECT))

    def test_pose_key_covers_its_closure(self):
        keyed = names(detect.POSE_CODE)
        self.assertEqual(set(code_closure.modules(*keyed)) - keyed, set(POSE_NO_EFFECT))

    def test_image_key_covers_its_closure(self):
        keyed = names(detect.IMAGE_CODE)
        self.assertEqual(set(code_closure.modules(*keyed)) - keyed, set(IMAGE_NO_EFFECT))

    def test_the_media_key_is_a_part_of_the_later_keys(self):
        # Item 16 (E117): new pictures or new audio of the media stage run audio, image, court and pose again.
        saved = dict(detect.STAGE_KEYS)
        try:
            detect.STAGE_KEYS["media"] = "11111111"
            k1 = {n: detect.stage_key(n) for n in ("audio", "image", "court", "pose", "court2")}
            detect.STAGE_KEYS["media"] = "22222222"
            k2 = {n: detect.stage_key(n) for n in k1}
        finally:
            detect.STAGE_KEYS.clear()
            detect.STAGE_KEYS.update(saved)
        self.assertEqual([n for n in k1 if k1[n] != k2[n]], ["audio", "image", "court", "pose"])
        self.assertEqual(k1["court2"], k2["court2"])      # court2 follows the bytes of court_track.json

    def test_a_new_media_key_runs_the_image_stage_again(self):
        w = tempfile.mkdtemp(prefix="up_")
        out = os.path.join(w, "feat_dino.npy")
        open(out, "w").write("x")
        detect.KEYS_FILE = os.path.join(w, "stage_keys.json")
        detect.STAGE_KEYS.clear()
        runs = []
        for media in ("k1", "k1", "k2"):
            detect.STAGE_KEYS["media"] = media
            detect.stage("image", [out], lambda: runs.append(media), key=detect.stage_key("image"))
        self.assertEqual(runs, ["k1", "k2"])

    def test_key_changes_with_an_imported_module(self):
        d = module_folder({"a": "import b\nx = b.v\n", "b": "v = 1\n"})
        k1 = detect.content_key(files=code_closure.files("a", folder=d))
        open(os.path.join(d, "b.py"), "w").write("v = 2\n")
        self.assertNotEqual(detect.content_key(files=code_closure.files("a", folder=d)), k1)


def key(entries, folder):
    return detect.content_key(files=code_closure.files(*entries, folder=folder))


class Reach(unittest.TestCase):
    """A39 (E202): the key has the modules that the run can use, not each module that an import line names."""

    def test_an_unused_module_is_not_in_the_key(self):
        d = module_folder({"a": "import b\ndef f():\n    return b.g()\n",
                           "b": "import c\nK = 3\ndef g():\n    return K\ndef h():\n    return c.v\n", "c": "v = 1\n"})
        self.assertEqual(code_closure.reach("a", folder=d), ["a", "b"])
        self.assertEqual(code_closure.modules("a", folder=d), ["a", "b", "c"])
        k = key(["a"], d)
        open(os.path.join(d, "c.py"), "w").write("v = 2\n")
        self.assertEqual(key(["a"], d), k)                          # c only runs its pure definitions
        open(os.path.join(d, "b.py"), "w").write("import c\nK = 3\ndef g():\n    return K + c.v\n")
        self.assertEqual(code_closure.reach("a", folder=d), ["a", "b", "c"])

    def test_each_way_to_use_a_module_reaches_it(self):
        cases = {"from c import v\n": "a name of a from-import",
                 "def f():\n    from c import *\n": "import *",
                 "import c\nM = c\n": "the module as a value",
                 "import c\ndef f():\n    return getattr(c, 'v')\n": "the module as an argument",
                 "def f():\n    import importlib\n    return importlib.import_module('c')\n": "import_module",
                 "import b\nb.g()\n": "a top-level call into b (b calls c)"}
        for text, why in cases.items():
            d = module_folder({"a": text, "b": "import c\ndef g():\n    return c.v\n", "c": "v = 1\n"})
            self.assertIn("c", code_closure.reach("a", folder=d), why)

    def test_a_module_name_string_reaches_the_function(self):
        # A180 (S5): ball_full.fit_chunks gets the job function as the string "ball_3d:fit_window" (a process pool
        # resolves it with import_module), and fit_window imports ball_bounce inside the function. Before, the flights
        # key had no ball_bounce, so a change of the bounce events made no new flights.
        d = module_folder({"a": "def run(fn='b:g'):\n    return fn\n", "b": "def g():\n    import c\n    return c.v\n"
                           "def h():\n    return 0\n", "c": "v = 1\n"})
        self.assertEqual(code_closure.reach("a", folder=d), ["a", "b", "c"])
        d = module_folder({"a": "X = 'not:a_module'\nY = 'b:h'\n", "b": "import c\ndef g():\n    return c.v\ndef h():\n    return 0\n",
                           "c": "v = 1\n"})
        self.assertEqual(code_closure.reach("a", folder=d), ["a", "b"])     # only h of b: no c

    def test_the_flights_keys_have_the_bounce_events(self):
        for entries in (("ball_full",), detect.FLIGHTS_ENTRIES):
            self.assertIn("ball_bounce", code_closure.reach(*entries))

    def test_a_module_that_runs_code_at_import_is_in_the_key(self):
        cases = {"import os\nos.environ['X'] = '1'\n": "a store into an item",
                 "import d\nd.FPS = 30\n": "a store into an attribute of a module",
                 "def g():\n    return 1\nV = g()\n": "a call of a local function",
                 "import d\n@d.register\ndef g():\n    pass\n": "a decorator of a local module",
                 "try:\n    import numpy\nexcept ImportError:\n    pass\n": "a statement with a block",
                 "print('x')\n": "a call"}
        for text, why in cases.items():
            d = module_folder({"a": "import c\n", "c": text, "d": "FPS = 0\ndef register(f):\n    return f\n"})
            self.assertIn("c", code_closure.reach("a", folder=d), why)
        d = module_folder({"a": "import c\n", "c": '"""doc"""\nimport numpy as np\nK = np.array([1, 2]).astype(float)\n'
                           'class A:\n    X = 1\n    def f(self):\n        return K\nif __name__ == "__main__":\n    print(K)\n'})
        self.assertEqual(code_closure.reach("a", folder=d), ["a"])              # pure definitions only

    def test_a_name_of_a_function_global_reaches_the_function(self):
        d = module_folder({"a": "import b\ndef f():\n    return b.CACHE\n",
                           "b": "import c\ndef load():\n    global CACHE\n    CACHE = c.v\n", "c": "v = 1\n"})
        self.assertIn("c", code_closure.reach("a", folder=d))

    def test_the_flights_key_has_no_court_detector(self):
        # The cause of A39: E186 (a court_auto speed-up with the same results) made each flights cache stale.
        for entries in (detect.FLIGHTS_ENTRIES, ("ball_full", "net_events"), ("net_events",), ("feat_wasb",)):
            self.assertNotIn("court_auto", code_closure.reach(*entries), entries)
        mods = code_closure.reach(*detect.FLIGHTS_ENTRIES)
        for m in ("ball_full", "net_events", "feat_wasb", "serve_ball", "court_refine", "ball_events", "frame_times", "lab"):
            self.assertIn(m, mods)
        self.assertIn("court_auto", code_closure.reach("court_track"))
        self.assertIn("court_auto", code_closure.reach("court_refine"))

    def test_a_court_change_that_the_flights_use_gives_a_new_key(self):
        import shutil
        d = tempfile.mkdtemp(prefix="cc_")
        for m in code_closure.modules(*detect.FLIGHTS_ENTRIES):
            shutil.copy(os.path.join(code_closure.HERE, m + ".py"), d)
        k = key(detect.FLIGHTS_ENTRIES, d)
        src = open(os.path.join(d, "court_auto.py"), encoding="utf-8").read()
        assert src.count("def valid_H(H, w=1920, h=1080):\n") == 1 and src.count("def to_img(H, pts):\n") == 1
        open(os.path.join(d, "court_auto.py"), "w", encoding="utf-8").write(
            src.replace("def valid_H(H, w=1920, h=1080):\n", "def valid_H(H, w=1920, h=1000):\n"))
        self.assertEqual(key(detect.FLIGHTS_ENTRIES, d), k)           # the detect search: not used by the flights
        ref = open(os.path.join(d, "court_refine.py"), encoding="utf-8").read()
        old = 'xy = np.asarray(xy, np.float64).reshape(1, -1, 2)\n'
        assert ref.count(old) == 1
        open(os.path.join(d, "court_refine.py"), "w", encoding="utf-8").write(
            ref.replace(old, old + "    xy = court_auto.to_img(np.eye(3), xy[0])[None]\n"))
        k2 = key(detect.FLIGHTS_ENTRIES, d)
        self.assertNotEqual(k2, k)                                     # court_refine.py changed, and court_auto is in
        self.assertIn("court_auto", code_closure.reach(*detect.FLIGHTS_ENTRIES, folder=d))
        open(os.path.join(d, "court_auto.py"), "w", encoding="utf-8").write(src.replace(
            "def to_img(H, pts):\n", "def to_img(H, pts):\n    pts = np.asarray(pts) * 1.0\n"))
        self.assertNotEqual(key(detect.FLIGHTS_ENTRIES, d), k2)        # a change of a used court function: a new key


class GitChanges(unittest.TestCase):
    def test_git_log_of_this_folder(self):
        import time
        self.assertTrue(detect.git_changes(["detect.py"], 0))                     # detect.py has commits
        self.assertEqual(detect.git_changes(["detect.py"], time.time() + 86400), [])  # none after tomorrow


class AdoptKeys(unittest.TestCase):
    """detect.adopt_keys: a ball file of the old tag and a pose.npy get the new keys only with no git change."""
    N = 30

    def work(self):
        import lab
        w = tempfile.mkdtemp(prefix="ak_")
        json.dump({"H": np.eye(3).tolist(), "chamfer_px": 1.0}, open(os.path.join(w, "court.json"), "w"))
        tag = lab.BLOB_TAG
        lab.BLOB_TAG = detect.ball_tag("ball_e38.pth", "dim", self.N, w, detect.BALL_CODE_OLD)
        self.old = lab.blob_file(w, 0, self.N)
        lab.BLOB_TAG = detect.ball_tag("ball_e38.pth", "dim", self.N, w)
        self.new = lab.blob_file(w, 0, self.N)
        lab.BLOB_TAG = tag
        for f in ("audio.flac", "kf_times.csv", "kf.done", "pts.npy"):          # item 16: media files, older than the others
            open(os.path.join(w, f), "w").write("m")
            os.utime(os.path.join(w, f), (1e9, 1e9))
        np.save(self.old, np.array([[0, 1, 2, 3, 0.5], [60, 4, 5, 6, 0.6]]))
        np.save(os.path.join(w, "pose.npy"), np.zeros((2, 57)))
        np.save(os.path.join(w, "feat_dino.npy"), np.zeros((2, 4)))
        for f in ("court_track.json", "court_track_refined.json", "fullflights_s0.35.json"):
            json.dump([], open(os.path.join(w, f), "w"))
        court = [os.path.join(w, "court_track.json"), os.path.join(w, "court_track_refined.json")]
        self.flights_old = os.path.basename(self.old).split("_s0.35")[1][:-7] + "_" + detect.content_key(
            "", files=court + [os.path.join(detect.HERE, f) for f in detect.FLIGHTS_CODE_OLD])
        detect.KEYS_FILE = os.path.join(w, "stage_keys.json")
        detect.STAGE_KEYS.clear()
        detect.STAGE_KEYS["flights"] = self.flights_old
        detect.STAGE_KEYS["media"] = detect.stage_key("media")
        return w

    def run_adopt(self, changes, dry=False):
        real = detect.git_changes
        detect.git_changes = lambda files, since: changes
        try:
            return detect.adopt_keys(self.w, "ball_e38.pth", "dim", self.N, dry=dry)
        finally:
            detect.git_changes = real

    def test_no_change_adopts(self):
        self.w = self.work()
        self.assertNotEqual(self.old, self.new)
        out = self.run_adopt([])
        self.assertEqual((out["ball"]["state"], out["pose"]["state"], out["flights"]["state"]), ("adopted", "adopted", "adopted"))
        self.assertTrue(np.array_equal(np.load(self.new), np.load(self.old)))        # a copy; the old file stays
        keys = json.load(open(os.path.join(self.w, "stage_keys.json")))
        self.assertEqual(keys["pose"], detect.pose_key())
        self.assertEqual(self.run_adopt([])["ball"]["state"], "current")              # a second call: nothing to do

    def test_court_with_no_recorded_key_is_adopted_and_another_key_stays_stale(self):
        self.w = self.work()
        out = self.run_adopt([])
        self.assertEqual((out["court"]["state"], out["court2"]["state"], out["media"]["state"], out["image"]["state"]),
                         ("adopted", "adopted", "current", "adopted"))
        keys = json.load(open(os.path.join(self.w, "stage_keys.json")))
        self.assertEqual(keys["court"], detect.stage_key("court"))
        self.assertEqual(keys["image"], detect.stage_key("image"))
        self.w = self.work()
        detect.STAGE_KEYS["court"] = "00000000"                                   # a run of other code
        self.assertEqual(self.run_adopt([])["court"]["state"], "stale")

    def test_flights_of_another_key_stay_stale(self):
        self.w = self.work()
        detect.STAGE_KEYS["flights"] = "_ball_e38_dim_00000000_00000000"
        self.assertEqual(self.run_adopt([])["flights"]["state"], "stale")

    def test_an_e52_record_moves_to_the_new_name(self):
        self.w = self.work()
        detect.STAGE_KEYS["ballAdopted"] = {"file": os.path.basename(self.old), "from": "wasb_0_30_s0.35_k2.npy"}
        self.run_adopt([])
        keys = json.load(open(os.path.join(self.w, "stage_keys.json")))
        self.assertEqual(keys["ballAdopted"]["file"], os.path.basename(self.new))

    def test_keys_before_item_16_are_adopted_with_a_note(self):
        self.w = self.work()
        for n in ("audio", "court", "pose"):
            detect.STAGE_KEYS[n] = detect.old_key(n)
        for f in ("feat_audio.npy", "feat_mel.npy"):
            np.save(os.path.join(self.w, f), np.zeros(2))
        detect.STAGE_KEYS["keysAdopted"] = {"pose": {"state": "current"}, "time": "2026-11-26T14:50:12"}
        out = self.run_adopt(["abc1234 a change"])                 # git is not asked for a key of the old formula
        keys = json.load(open(os.path.join(self.w, "stage_keys.json")))
        for n in ("audio", "court", "pose"):
            self.assertEqual(out[n]["state"], "adopted", n)
            self.assertIn("before item 16", out[n]["from"])
            self.assertEqual(keys[n], detect.stage_key(n))
        self.assertEqual(keys["keysAdopted"]["earlier"]["time"], "2026-11-26T14:50:12")     # the E113 record stays
        self.assertEqual(self.run_adopt([])["pose"]["state"], "current")

    def test_new_pictures_leave_the_later_stages_stale(self):
        self.w = self.work()
        detect.STAGE_KEYS["pose"] = detect.old_key("pose")
        os.utime(os.path.join(self.w, "kf.done"), None)               # the pictures are newer than pose.npy and feat_dino.npy
        os.utime(os.path.join(self.w, "pose.npy"), (2e9 - 10, 1.5e9))
        os.utime(os.path.join(self.w, "feat_dino.npy"), (2e9 - 10, 1.5e9))
        out = self.run_adopt([])
        self.assertEqual((out["pose"]["state"], out["image"]["state"]), ("stale", "stale"))
        self.assertIn("older than the media files", out["pose"]["changes"])

    def test_a_media_key_of_other_code_leaves_the_later_stages_stale(self):
        self.w = self.work()
        detect.STAGE_KEYS["media"] = "00000000"
        detect.STAGE_KEYS["pose"] = detect.old_key("pose")
        out = self.run_adopt([])
        self.assertEqual((out["media"]["state"], out["pose"]["state"], out["court"]["state"], out["image"]["state"]),
                         ("stale", "stale", "stale", "stale"))
        self.assertEqual(out["pose"]["changes"], "the media stage is not current")

    def test_dry_writes_and_copies_nothing(self):
        self.w = self.work()
        out = self.run_adopt([], dry=True)
        self.assertEqual(out["ball"]["state"], "adopted")
        self.assertFalse(os.path.exists(self.new))
        self.assertFalse(os.path.exists(os.path.join(self.w, "stage_keys.json")))

    def test_a_change_leaves_the_files_stale(self):
        self.w = self.work()
        out = self.run_adopt(["abc1234 2026-11-26T12:00:00+04:00 burst_ball: a new crop"])
        self.assertEqual((out["ball"]["state"], out["pose"]["state"], out["flights"]["state"], out["court"]["state"]),
                         ("stale", "stale", "stale", "stale"))
        self.assertFalse(os.path.exists(self.new))
        self.assertNotIn("pose", json.load(open(os.path.join(self.w, "stage_keys.json"))))
        self.assertEqual(self.run_adopt(None)["ball"]["changes"], "no git")


class AutoAdopt(unittest.TestCase):
    """Item 16b (E118): detect.auto_adopt keeps the files of a folder of a run before item 16 when the code is the same."""

    def work(self):
        w = tempfile.mkdtemp(prefix="aa_")
        for f in ("audio.flac", "kf_times.csv", "kf.done", "pts.npy"):           # media files, older than the features
            open(os.path.join(w, f), "w").write("m")
            os.utime(os.path.join(w, f), (1e9, 1e9))
        for f in ("feat_audio.npy", "feat_mel.npy", "feat_dino.npy", "pose.npy"):
            np.save(os.path.join(w, f), np.zeros(2))
        json.dump([], open(os.path.join(w, "court_track.json"), "w"))
        detect.KEYS_FILE = os.path.join(w, "stage_keys.json")
        detect.STAGE_KEYS.clear()
        detect.STAGE_KEYS["media"] = detect.stage_key("media")
        for n in ("audio", "court", "pose"):                                     # the format before item 16; no image key
            detect.STAGE_KEYS[n] = detect.old_key(n)
        detect.STAGE_KEYS["keysAdopted"] = {"time": "2026-11-26T14:50:12"}
        return w

    def test_an_old_folder_with_the_same_code_is_adopted(self):
        w = self.work()
        done = detect.auto_adopt(w)
        self.assertEqual(sorted(done), ["audio", "court", "image", "pose"])
        keys = json.load(open(detect.KEYS_FILE))
        for n in done:
            self.assertEqual(keys[n], detect.stage_key(n), n)
            self.assertEqual(keys["keysAdopted"][n]["how"], "automatic")
        self.assertEqual(keys["keysAdopted"]["earlier"]["time"], "2026-11-26T14:50:12")
        runs = []
        detect.stage("pose", [os.path.join(w, "pose.npy")], lambda: runs.append(1), key=detect.stage_key("pose"))
        self.assertEqual(runs, [])                                               # the stage does not run
        self.assertEqual(detect.auto_adopt(w), {})                               # a second call: nothing to do

    def test_an_old_folder_with_changed_stage_code_runs_again(self):
        w = self.work()
        detect.STAGE_KEYS["court"] = "00000000"         # the old-format key of other court code
        done = detect.auto_adopt(w)
        self.assertNotIn("court", done)
        self.assertEqual(sorted(done), ["audio", "image", "pose"])
        runs = []
        detect.stage("court", [os.path.join(w, "court_track.json")], lambda: runs.append(1), key=detect.stage_key("court"))
        self.assertEqual(runs, [1])

    def test_a_changed_media_key_runs_the_stages_again(self):
        w = self.work()
        detect.STAGE_KEYS["media"] = "00000000"
        self.assertEqual(detect.auto_adopt(w), {})
        self.assertFalse(os.path.exists(detect.KEYS_FILE))

    def test_features_older_than_the_media_files_run_again(self):
        w = self.work()
        os.utime(os.path.join(w, "kf.done"), None)      # new pictures, after the image, court and pose files
        for f in ("feat_dino.npy", "court_track.json", "pose.npy"):
            os.utime(os.path.join(w, f), (1.5e9, 1.5e9))
        self.assertEqual(sorted(detect.auto_adopt(w)), ["audio"])

    def test_a_new_picture_time_file_runs_the_picture_stages_again(self):
        # Item 16b (manager): each output must be newer than each media file that the stage reads.
        w = self.work()
        os.utime(os.path.join(w, "kf_times.csv"), None)
        for f in ("feat_dino.npy", "court_track.json", "pose.npy"):
            os.utime(os.path.join(w, f), (1.5e9, 1.5e9))
        self.assertEqual(sorted(detect.auto_adopt(w)), ["audio"])


class NoOutput(unittest.TestCase):
    """A148 follow-up: a module that only sizes the resources (free_memory) is in no stage key."""

    def test_free_memory_is_reached_but_not_in_the_flights_key(self):
        self.assertIn("free_memory", code_closure.reach("ball_full"))
        names = [os.path.basename(f) for f in code_closure.files(*detect.FLIGHTS_ENTRIES)]
        self.assertNotIn("free_memory.py", names)
        self.assertIn("ball_full.py", names)
        for name in detect.STAGE_ENTRIES:
            self.assertNotIn("free_memory.py", [os.path.basename(f) for f in code_closure.files(*detect.STAGE_ENTRIES[name])])


class LineEndings(unittest.TestCase):
    """E371: a closure file with CRLF lines and LF lines stops the key; one line ending passes."""

    def test_mixed_stops_and_one_line_ending_passes(self):
        with tempfile.TemporaryDirectory() as d:
            for name, body in (("crlf", b"a = 1\r\nb = 2\r\n"), ("lf", b"a = 1\nb = 2\n"), ("one", b"a = 1")):
                p = os.path.join(d, name + ".py")
                open(p, "wb").write(body)
                code_closure.check_eol(p)
            p = os.path.join(d, "mixed.py")
            open(p, "wb").write(b"a = 1\r\nb = 2\n")
            with self.assertRaises(code_closure.MixedLineEndings) as e:
                code_closure.check_eol(p)
            self.assertIn("mixed.py", str(e.exception))
            self.assertIn("git checkout -- mixed.py", str(e.exception))

    def test_files_checks_each_closure_file(self):
        with tempfile.TemporaryDirectory() as d:
            open(os.path.join(d, "top.py"), "wb").write(b"import low\r\nx = low.y\r\n")
            open(os.path.join(d, "low.py"), "wb").write(b"y = 1\n")
            self.assertEqual(sorted(os.path.basename(f) for f in code_closure.files("top", folder=d)), ["low.py", "top.py"])
            open(os.path.join(d, "low.py"), "wb").write(b"y = 1\r\nz = 2\n")
            with self.assertRaises(code_closure.MixedLineEndings):
                code_closure.files("top", folder=d)

    def test_the_code_files_of_now_have_one_line_ending(self):
        entries = [e for es in detect.STAGE_ENTRIES.values() for e in es] + ["chain", "rally_model", "pipeline"]
        for f in code_closure.files(*entries):
            code_closure.check_eol(f)


if __name__ == "__main__":
    unittest.main()
