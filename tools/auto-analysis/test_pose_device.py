"""A165: the pose device (pose_device.py): DirectML when there is no CUDA, the models of pose_extract with CUDA, and
the pose10 pictures with no NVIDIA GPU (bit-exact with the NVDEC path)."""
import os, shutil, subprocess, tempfile, unittest
from unittest import mock
import numpy as np
import platform_cfg
import pose_dense
import pose_device


class Device(unittest.TestCase):
    def dev(self, ort, providers, env=None):
        env = dict(env or {})
        with mock.patch.object(platform_cfg, "ort_device", return_value=ort), \
                mock.patch("onnxruntime.get_available_providers", return_value=providers), \
                mock.patch.dict(os.environ, env, clear=False):
            for k in ("BANANASHOT_ORT", pose_device.DML_ENV):
                if k not in env:
                    os.environ.pop(k, None)
            return pose_device.device()

    def test_cuda_and_coreml_stay_and_dml_comes_only_in_place_of_the_cpu(self):
        dml = ["DmlExecutionProvider", "CPUExecutionProvider"]
        self.assertEqual(self.dev("cuda", dml), "cuda")
        self.assertEqual(self.dev("mps", dml), "mps")
        self.assertEqual(self.dev("cpu", dml), "dml")
        self.assertEqual(self.dev("cpu", ["CPUExecutionProvider"]), "cpu")
        self.assertEqual(self.dev("cpu", dml, {pose_device.DML_ENV: "1"}), "dml1")
        self.assertEqual(self.dev("cpu", dml, {pose_device.DML_ENV: "off"}), "cpu")
        self.assertEqual(self.dev("cpu", dml, {"BANANASHOT_ORT": "cpu"}), "cpu")     # an explicit choice stays
        with self.assertRaises(RuntimeError):
            self.dev("cpu", dml, {pose_device.DML_ENV: "intel"})

    def test_the_dml_provider(self):
        self.assertEqual(pose_device.dml_provider("dml1"), ("DmlExecutionProvider", {"device_id": 1}))
        self.assertEqual(pose_device.dml_provider("dml")[1]["performance_preference"], "high_performance")


class Models(unittest.TestCase):
    def test_the_models_of_pose_extract_on_the_cpu(self):
        import pose_extract
        from rtmlib import YOLOX, RTMPose
        det, ps = pose_device.models("cpu")
        self.assertEqual((det.device, ps.device), ("cpu", "cpu"))
        old_det = YOLOX(platform_cfg.pose_model(pose_extract.DET), model_input_size=(640, 640), backend="onnxruntime", device="cpu")
        old_ps = RTMPose(platform_cfg.pose_model(pose_extract.POSE), model_input_size=(192, 256), backend="onnxruntime", device="cpu")
        self.assertEqual((det.onnx_model, ps.onnx_model), (old_det.onnx_model, old_ps.onnx_model))
        self.assertEqual((tuple(det.model_input_size), tuple(ps.model_input_size)), ((640, 640), (192, 256)))

    def test_a_dml_device_gets_a_dml_session_with_the_dml_options(self):
        import onnxruntime as ort
        made = []

        def session(path, so, providers):
            made.append((path, so.enable_mem_pattern, so.execution_mode, providers))
            return "session"
        with mock.patch.object(ort, "InferenceSession", session):
            tool = pose_device._to_dml(mock.Mock(onnx_model="m.onnx"), "dml1")
        self.assertEqual(tool.session, "session")
        self.assertEqual(tool.device, "dml1")
        self.assertEqual(made, [("m.onnx", False, ort.ExecutionMode.ORT_SEQUENTIAL,
                                 [("DmlExecutionProvider", {"device_id": 1})])])

    def test_run_dense_puts_the_frames_back(self):
        old = pose_dense.frames
        seen = {}

        def fake_run(work, video, seg, pose_model=None, tick=None, out=None):
            seen.update(frames=pose_dense.frames, model=pose_model)
            raise ValueError("stop")
        with mock.patch.object(pose_dense, "run", fake_run), mock.patch.object(pose_device, "pose_model", return_value="pm"):
            with self.assertRaises(ValueError):
                pose_device.run_dense("w", "v", [], dev="cpu")
        self.assertIs(seen["frames"], pose_device.dense_frames)
        self.assertEqual(seen["model"], "pm")
        self.assertIs(pose_dense.frames, old)


class Estimates(unittest.TestCase):
    def test_the_rates_of_the_plan(self):
        with mock.patch.object(os, "cpu_count", return_value=16):
            self.assertEqual(pose_device.pose_seconds(3600, "cuda"), round(pose_device.POSE_S["cuda"] * 3600, 1))
            self.assertEqual(pose_device.pose_seconds(100, "dml0"), round(pose_device.POSE_S["dml"] * 100, 1))
            self.assertEqual(pose_device.pose_seconds(100, "cpu"), round(pose_device.POSE_S["cpu"] * 100, 1))
            self.assertIsNone(pose_device.pose_seconds(100, "mps"))
            self.assertEqual(pose_device.dense_seconds(100, "dml"), round(pose_device.DENSE_S["dml"] * 100, 1))
        with mock.patch.object(os, "cpu_count", return_value=4):              # fewer cores: a longer CPU time
            self.assertEqual(pose_device.pose_seconds(100, "cpu"), round(pose_device.POSE_S["cpu"] * 4 * 100, 1))
        with mock.patch.object(pose_device, "dense_nvidia", return_value=True):
            self.assertEqual(pose_device.dense_seconds(100), round(pose_device.DENSE_S["cuda"] * 100, 1))
        self.assertTrue(pose_device.dense_ok())


def _nvdec():
    try:
        return platform_cfg.decode() == "cuda"
    except Exception:
        return False


@unittest.skipUnless(_nvdec(), "needs NVDEC and scale_cuda (the reference path)")
class DenseFrames(unittest.TestCase):
    """The pictures of dense_frames against the NVDEC path of pose_dense (decode_cmd): bit-exact, 8-bit with a resize
    and 10-bit with no resize."""

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp, ignore_errors=True)

    def video(self, name, size, codec, pix):
        p = os.path.join(self.tmp, name)
        subprocess.run([platform_cfg.tool("ffmpeg"), "-v", "error", "-f", "lavfi", "-i", f"testsrc2=size={size}:rate=30:duration=2",
                        "-c:v", codec, "-pix_fmt", pix, "-x264-params" if codec == "libx264" else "-x265-params",
                        "log-level=error" if codec == "libx265" else "log=-1", "-color_range", "tv", "-colorspace", "bt709",
                        "-color_primaries", "bt709", "-color_trc", "bt709", p], check=True)
        return p

    def same(self, video):
        ref = [f.copy() for f in pose_dense.frames(video, 0.5, 1.0, 3)]
        got = [f.copy() for f in pose_device.dense_frames(video, 0.5, 1.0, 3)]
        self.assertEqual(len(ref), 10)
        self.assertEqual(len(got), len(ref))
        for a, b in zip(ref, got):
            self.assertTrue(np.array_equal(a, b), f"max difference {np.abs(a.astype(int) - b).max()}")

    def test_8_bit_with_a_resize(self):
        self.same(self.video("a.mp4", "2560x1440", "libx264", "yuv420p"))

    def test_10_bit(self):
        self.same(self.video("b.mp4", "1920x1080", "libx265", "yuv420p10le"))


if __name__ == "__main__":
    unittest.main()
