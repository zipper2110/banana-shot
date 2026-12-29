"""A152: tests of detect.py --plan (detect_plan.py) on a small work folder with no video decode.
Usage: python -m unittest test_detect_plan

The plan of a folder with no keys says what runs; a second plan with the keys of that plan (as a run records them)
says that all is valid. Then one change at a time: a court key, court.json, a match range, the settings. The check
against a real run on the lab sample is plan_check.py (GPU).
"""
import argparse, contextlib, io, json, os, tempfile, unittest
import numpy as np
import detect
import detect_plan
import lab

N = 120                                                   # the seconds of the video of the folder
OUTPUTS = ["audio.flac", "kf_times.csv", "kf.done", "feat_audio.npy", "feat_mel.npy", "feat_dino.npy", "court.json",
           "court_track.json", "court_track_refined.json", "net_band_mask.npz", "net_band.npz", "fullflights_s0.35.json",
           "net_events.json", "feat_wasb.npy", "feat_wasbf.npy", "pose.npy"]


class Plan(unittest.TestCase):
    def setUp(self):
        self.saved = {k: getattr(detect, k) for k in ("READ_ONLY", "KEYS_FILE", "RANGE")}
        self.saved_keys, self.saved_vf = dict(detect.STAGE_KEYS), detect.video_format
        self.saved_tag, self.saved_cp = lab.BLOB_TAG, detect.court_problem
        detect.video_format = lambda path: {"bits": 8, "pixFmt": "yuv420p", "transfer": None, "rotation": 0}
        detect.court_problem = lambda f: None if os.path.exists(f) else "No tennis court found in the video."
        self.work = tempfile.mkdtemp(prefix="plan_")
        self.video = os.path.join(tempfile.mkdtemp(prefix="plan_v_"), "v.mp4")
        open(self.video, "wb").write(b"v" * 3000)
        for f in OUTPUTS:
            open(self.w(f), "w").write("x")
        json.dump({"H": [[1, 0, 0], [0, 1, 0], [0, 0, 1]], "chamfer_px": 1.0}, open(self.w("court.json"), "w"))
        np.save(self.w("pts.npy"), np.arange(N * 60) / 60.0)
        self.settings = {}

    def tearDown(self):
        for k, v in self.saved.items():
            setattr(detect, k, v)
        detect.STAGE_KEYS.clear()
        detect.STAGE_KEYS.update(self.saved_keys)
        detect.video_format, detect.court_problem, lab.BLOB_TAG = self.saved_vf, self.saved_cp, self.saved_tag

    def w(self, *p):
        return os.path.join(self.work, *p)

    def plan(self, force=False):
        """The plan of the folder: {stage: (state, reason, after)}; the end line in self.end."""
        detect.STAGE_KEYS.clear()
        detect.RANGE = None
        s = os.path.join(tempfile.mkdtemp(prefix="plan_s_"), "settings.json")
        json.dump(self.settings, open(s, "w"))
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            rows = detect_plan.plan(argparse.Namespace(video=self.video, work=self.work, settings=s, force=force), detect)
        self.lines = out.getvalue().splitlines()
        self.end = json.loads(self.lines[-1].split(" ", 1)[1])
        return {r["stage"]: (r["state"], r["reason"], r["after"]) for r in rows}

    def record(self):
        """As a run: the keys of the stages of the last plan go to stage_keys.json, and the ball file is there."""
        json.dump({k: v for k, v in detect.STAGE_KEYS.items() if v is not None}, open(self.w("stage_keys.json"), "w"))
        np.save(lab.blob_file(self.work, *detect.ball_window(N)), np.zeros((3, 5)))

    def valid_folder(self):
        self.plan()
        self.record()

    def test_a_folder_with_no_keys_runs_each_keyed_stage(self):
        p = self.plan()
        self.assertEqual(p["media"], ("rerun", "key", None))              # the files are there, but no key
        self.assertEqual([r.split(" ", 1)[0] for r in self.lines], ["@plan"] * 14 + ["@plan-end"])
        self.assertEqual(p["audio"][:2], ("rerun", "key"))
        self.assertEqual(p["court2"], ("rerun", "follows", "court"))
        self.assertEqual(p["ball"][:2], ("missing", "nofile"))
        self.assertEqual(p["netmask"], ("rerun", "follows", "ball"))     # the ball stage writes the masks
        self.assertEqual(p["rallies"][:2], ("rerun", "always"))

    def test_after_a_run_all_is_valid(self):
        self.valid_folder()
        p = self.plan()
        for s in ("media", "audio", "image", "court", "court2", "ball", "netmask", "netband", "flights", "netevents",
                  "wasbf", "pose"):
            self.assertEqual(p[s], ("valid", "cache", None), s)
        self.assertEqual(p["winners"][:2], ("rerun", "always"))

    def test_a_new_court_key_runs_court_and_the_stages_that_read_its_files(self):
        self.valid_folder()
        keys = json.load(open(self.w("stage_keys.json")))
        keys["court"] = "00000000"
        json.dump(keys, open(self.w("stage_keys.json"), "w"))
        p = self.plan()
        self.assertEqual(p["court"], ("rerun", "key", None))
        self.assertEqual(p["court2"], ("rerun", "follows", "court"))
        self.assertEqual(p["ball"][:2], ("valid", "cache"))              # court.json stays: the same ball tag
        self.assertEqual(p["flights"], ("rerun", "follows", "court"))
        self.assertEqual(p["netevents"], ("rerun", "follows", "flights"))
        self.assertEqual(p["pose"][:2], ("valid", "cache"))

    def test_a_court_stage_with_no_court_json_runs_the_ball_stage_again(self):
        self.valid_folder()
        os.remove(self.w("court_track.json"))
        os.remove(self.w("court.json"))
        p = self.plan()
        self.assertEqual(p["court"][:2], ("missing", "nofile"))
        self.assertEqual(p["ball"], ("missing", "follows", "court"))   # a new tag: no file of it

    def test_a_range_cuts_the_full_ball_file_and_scales_the_times(self):
        self.valid_folder()
        json.dump({"ball": 100.0, "netmask": 40.0, "flights": 30.0, "court2": 10.0}, open(self.w("stage_times.json"), "w"))
        self.settings = {"range": [30, 90]}
        p = self.plan()
        self.assertEqual(p["ball"][:2], ("valid", "cut"))
        self.assertEqual(p["netmask"][:2], ("rerun", "key"))            # the tag of the range is new
        rows = {json.loads(x.split(" ", 1)[1])["stage"]: json.loads(x.split(" ", 1)[1]) for x in self.lines[:-1]}
        self.assertEqual(rows["netmask"]["seconds"], 20.0)               # 40 s of 120 s, now 60 s
        self.assertEqual(rows["ball"]["seconds"], detect_plan.CUT_S)
        self.assertEqual(rows["court2"]["seconds"], 0.0)
        self.assertEqual(self.end["range"], [30, 90])

    def test_no_ball_pass_and_no_net_band(self):
        self.valid_folder()
        self.settings = {"netBand": False}
        p = self.plan()
        self.assertEqual(p["netmask"][:2], ("none", "netOff"))
        self.assertEqual(p["flights"][:2], ("valid", "cache"))
        self.assertEqual(p["netevents"][:2], ("rerun", "key"))           # its key has the net band key
        self.settings = {"ballPass": False}
        p = self.plan()
        for s in ("court", "ball", "flights", "pose", "winners"):
            self.assertEqual(p[s][:2], ("none", "noBall"), s)

    def test_the_rows_of_the_basic_detection_need_no_image_stage(self):
        self.valid_folder()
        os.remove(self.w("feat_dino.npy"))
        self.assertEqual(self.plan()["image"][:2], ("missing", "nofile"))
        self.settings = {"rows": "basic.json"}
        p = self.plan()
        self.assertEqual(p["image"][:2], ("none", "rows"))
        self.assertEqual(p["ball"][:2], ("valid", "cache"))

    def seconds_of(self):
        return {json.loads(x.split(" ", 1)[1])["stage"]: json.loads(x.split(" ", 1)[1])["seconds"] for x in self.lines[:-1]}

    def on_device(self, dev):
        """Runs the plan as on the device dev (platform_cfg.device()); restores the device after."""
        import platform_cfg
        saved = platform_cfg._cache.get("device")
        platform_cfg._cache["device"] = dev
        try:
            return self.plan()
        finally:
            if saved is None:
                platform_cfg._cache.pop("device", None)
            else:
                platform_cfg._cache["device"] = saved

    def test_a_fresh_folder_gets_the_default_times_of_the_device(self):
        # A166: no stage_times.json: the time of each stage from DEFAULT_RATES (the stages of the range: the range).
        self.settings = {"range": [30, 90]}
        self.on_device("cuda")
        s = self.seconds_of()
        self.assertEqual(s["media"], round(detect_plan.DEFAULT_RATES["cuda"]["media"] * N, 1))
        self.assertEqual(s["ball"], round(detect_plan.DEFAULT_RATES["cuda"]["ball"] * 60, 1))     # 60 s of range
        self.assertEqual(s["netmask"], 0.0)                              # the ball stage makes the masks
        self.assertIsNotNone(self.end["seconds"])

    def test_on_the_cpu_basic_rough_has_a_time_and_the_ball_stages_have_none(self):
        # A166: the CPU has rates only for Basic Rough (media, audio, image, rallies).
        self.settings = {"ballPass": False}
        p = self.on_device("cpu")
        s = self.seconds_of()
        self.assertEqual(p["ball"][:2], ("none", "noBall"))
        self.assertEqual(s["image"], round(detect_plan.DEFAULT_RATES["cpu"]["image"] * N, 1))
        self.assertTrue(all(v is not None for v in s.values()), s)
        self.settings = {}
        self.on_device("cpu")
        self.assertIsNone(self.seconds_of()["court"])                    # no CPU measurement: the app uses the check
        # A time of the folder wins over the default.
        json.dump({"image": 7.0}, open(self.w("stage_times.json"), "w"))
        self.settings = {"ballPass": False}
        self.on_device("cpu")
        self.assertEqual(self.seconds_of()["image"], 7.0)

    def test_the_pose_stages_get_an_estimate_when_the_folder_has_no_time(self):
        import pose_device
        from unittest import mock
        self.valid_folder()
        os.remove(self.w("pose.npy"))
        self.settings = {"pose10": True}
        with mock.patch.object(pose_device, "device", return_value="dml1"), \
                mock.patch.object(pose_device, "dense_nvidia", return_value=False):
            self.plan()
            rows = {json.loads(x.split(" ", 1)[1])["stage"]: json.loads(x.split(" ", 1)[1]) for x in self.lines[:-1]}
            self.assertEqual(rows["pose"]["seconds"], round(pose_device.POSE_S["dml"] * N, 1))
            self.assertEqual(rows["pose10"]["state"], "missing")         # A165: pose10 also with no NVIDIA GPU
            self.assertEqual(rows["pose10"]["seconds"], round(pose_device.DENSE_S["dml"] * N, 1))
            json.dump({"pose": 7.0}, open(self.w("stage_times.json"), "w"))
            self.plan()
            rows = {json.loads(x.split(" ", 1)[1])["stage"]: json.loads(x.split(" ", 1)[1]) for x in self.lines[:-1]}
            self.assertEqual(rows["pose"]["seconds"], 7.0)               # the time of the folder comes first
        with mock.patch.object(pose_device, "device", return_value="mps"), \
                mock.patch.object(pose_device, "dense_nvidia", return_value=False):
            self.plan()
            self.assertIn("pose10", self.end["unknown"])                 # no measure for CoreML

    def test_the_plan_writes_nothing(self):
        os.remove(self.w("audio.flac"))
        before = {f: (os.path.getmtime(self.w(f)), os.path.getsize(self.w(f))) for f in os.listdir(self.work)}
        self.plan()
        self.plan(force=True)
        self.assertEqual({f: (os.path.getmtime(self.w(f)), os.path.getsize(self.w(f))) for f in os.listdir(self.work)},
                         before)
        self.assertFalse(os.path.exists(self.w("video.json")))


if __name__ == "__main__":
    unittest.main()
