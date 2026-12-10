"""A165 (user decision "Pose everywhere"): the pose stages on each computer, not only with an NVIDIA GPU.

The 1 fps pose (pose_extract.py) and the 10 fps pose (pose_dense.py) run the ONNX models of rtmlib (YOLOX-m,
RTMPose-m) on ONNX Runtime. platform_cfg.ort_device() gives "cuda", "mps" (CoreML) or "cpu". This module adds
DirectML (ONNX Runtime DmlExecutionProvider, the package onnxruntime-directml): AMD, Intel and NVIDIA GPUs on Windows
(A131, E325: the pose outputs of DirectML are those of CUDA: 380 of 380 persons, keypoint p99 0.8 px).

device(): the device of platform_cfg.ort_device(); when that is "cpu" (no CUDA, no CoreML) and BANANASHOT_ORT does
not set it, "dml" when ONNX Runtime has the DirectML provider. BANANASHOT_DML: "off" (no DirectML), or the adapter
index (DXGI order; on the lab PC 0 = the NVIDIA GPU, 1 = the Intel UHD). With no index, ONNX Runtime takes the
high-performance GPU.

pose10 with no NVIDIA GPU (dense_frames): the software decode and the picture path of cuda_scale.py (A163), which
gives the pictures of the GPU chain bit-exact (E24, E345).

The stage keys do not change: this module is not in POSE_CODE or POSE10_CODE (manager: the CUDA path and its keys
stay the same on the lab PC). With CUDA, device() is "cuda" and models() makes the models of pose_extract; the
pictures of dense_frames are those of the NVDEC path. So a change here must keep the outputs of both paths equal
(test_pose_device.py).
"""
import os
import subprocess
import threading

import numpy as np

import platform_cfg

DML_ENV = "BANANASHOT_DML"
DET_SIZE, POSE_SIZE = (640, 640), (192, 256)        # the model input sizes of pose_extract


def _dml_setting():
    """None: DirectML off; "" : the high-performance adapter; "<i>": adapter i."""
    v = os.environ.get(DML_ENV, "").strip().lower()
    if v == "off":
        return None
    if v and not v.isdigit():
        raise RuntimeError(f"{DML_ENV}={v} is not valid. Use off or an adapter index (0, 1, ...).")
    return v


def device():
    """"cuda", "mps", "dml", "dml<i>" or "cpu"."""
    d = platform_cfg.ort_device()
    if d != "cpu" or os.environ.get("BANANASHOT_ORT", "").strip():
        return d
    v = _dml_setting()
    if v is None:
        return "cpu"
    import onnxruntime
    return "dml" + v if "DmlExecutionProvider" in onnxruntime.get_available_providers() else "cpu"


def dml_provider(dev):
    """The provider entry of a "dml" device for ONNX Runtime."""
    i = dev[3:]
    return ("DmlExecutionProvider", {"device_id": int(i)} if i else {"performance_preference": "high_performance",
                                                                      "device_filter": "gpu"})


def _to_dml(tool, dev):
    """Gives an rtmlib model (made on the CPU) a DirectML session of the same ONNX file. DirectML needs no memory
    pattern and the sequential mode (ONNX Runtime DirectML documentation; A131)."""
    import onnxruntime as ort
    so = ort.SessionOptions()
    so.enable_mem_pattern = False
    so.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
    tool.session = ort.InferenceSession(tool.onnx_model, so, providers=[dml_provider(dev)])
    tool.device = dev
    return tool


def _make(cls, url, size, dev):
    tool = cls(platform_cfg.pose_model(url), model_input_size=size, backend="onnxruntime",
               device="cpu" if dev.startswith("dml") else dev)
    return _to_dml(tool, dev) if dev.startswith("dml") else tool


def models(dev=None):
    """(person detector, pose model) of pose_extract on the device (default: device())."""
    from rtmlib import YOLOX, RTMPose
    import pose_extract
    dev = dev or device()
    return _make(YOLOX, pose_extract.DET, DET_SIZE, dev), _make(RTMPose, pose_extract.POSE, POSE_SIZE, dev)


def pose_model(dev=None):
    """The pose model of pose_dense on the device (default: device())."""
    from rtmlib import RTMPose
    import pose_extract
    return _make(RTMPose, pose_extract.POSE, POSE_SIZE, dev or device())


# ---- pose10 with no NVIDIA GPU

def dense_frames(video, start, dur, step, w=1920, h=1080):
    """Yields the RGB frames of pose_dense.decode_cmd (each step-th frame of the window, scale_cuda to w x h NV12,
    then RGB) with the software decode and cuda_scale (bit-exact pictures of the GPU chain)."""
    import cuda_scale
    info = cuda_scale.probe(video)
    sc = cuda_scale.Scaler(info["w"], info["h"], w, h, bits=info["bits"], flip=info["rot"] == 180)
    src = cuda_scale._decode(video, ["-ss", "%.4f" % start, "-t", "%.4f" % dur], [f"select='not(mod(n\\,{step}))'"], sc)
    vf = ",".join(f for f in (cuda_scale._setparams(info["color"]), "format=rgb24") if f)
    dst = subprocess.Popen([platform_cfg.tool("ffmpeg"), "-v", "error", "-f", "rawvideo", "-pix_fmt", "nv12", "-s",
                            f"{w}x{h}", "-i", "-", "-vf", vf, "-fps_mode", "passthrough", "-f", "rawvideo", "-"],
                           stdin=subprocess.PIPE, stdout=subprocess.PIPE, bufsize=w * h * 3 * 2)
    threading.Thread(target=cuda_scale._pump, args=(src, sc, dst), daemon=True).start()
    size = w * h * 3
    try:
        while True:
            buf = cuda_scale._read(dst.stdout, size)
            if buf is None:
                break
            yield np.frombuffer(buf, np.uint8).reshape(h, w, 3)
    finally:
        dst.kill()
        src.kill()
        dst.stdout.close()
        src.stdout.close()


def dense_nvidia():
    """True: pose_dense runs as before (NVDEC and the CUDA pose model)."""
    import pose_dense
    return pose_dense.available()


def dense_ok():
    """True: pose10 can run with no NVIDIA GPU (A165, E374). Measured on the lab PC: the software path takes 24 to 38
    min for each video hour on the CPU and 30 to 37 min on DirectML (Intel UHD), less than the 1 fps pose stage on the
    same device (57 and 48 min), which each run with the ball pass has. So the setting pose10 runs on each device; the
    plan shows its time."""
    return True


# ---- the time estimates of the plan (A165, E374: lab PC, i7 with 16 logical cores, RTX 3060 Laptop, Intel UHD)
# 1 fps pose: s for each keyframe (60 keyframes spread over m1030 and the iPhone video; the slower of the two).
POSE_S = {"cuda": 0.18, "dml": 0.82, "cpu": 1.01}
# pose10: s for each video second (1500 s of rally windows a video hour, E364; 30 s windows of m1030 (4K) and the
# iPhone video (1080p 10-bit), the slower of the two). "cuda": NVDEC and CUDA; the others: the software path.
DENSE_S = {"cuda": 0.17, "dml": 0.61, "cpu": 0.64}
CPU_CORES = 16
# DirectML: the plan does not know the GPU. The rate is the integrated GPU (Intel UHD); a discrete GPU is about 7 times
# faster (RTX 3060 by DirectML: 0.12 s a keyframe, 0.45 s a video second for pose10). After a run the plan uses the
# stage time of the work folder.


def _rate(table, dev):
    kind = "dml" if dev.startswith("dml") else dev
    if kind not in table:
        return None                                  # no measure (mps)
    r = table[kind]
    if kind == "cpu":
        r *= max(1.0, CPU_CORES / max(1, os.cpu_count() or 1))
    return r


def pose_seconds(n_keyframes, dev=None):
    """The estimate of the 1 fps pose stage (s), or None."""
    r = _rate(POSE_S, dev or device())
    return None if r is None else round(r * n_keyframes, 1)


def dense_seconds(video_seconds, dev=None):
    """The estimate of the pose10 stage (s), or None. With an NVIDIA GPU the rate of the NVDEC path."""
    if dev is None:
        dev = "cuda" if dense_nvidia() else device()
    r = _rate(DENSE_S, dev)
    return None if r is None else round(r * video_seconds, 1)


def run_dense(work, video, seg, tick=None, out=None, dev=None):
    """pose_dense.run with no NVIDIA GPU: the frames of dense_frames and the pose model on device()."""
    import pose_dense
    old = pose_dense.frames
    pose_dense.frames = dense_frames
    try:
        return pose_dense.run(work, video, seg, pose_model=pose_model(dev), tick=tick, out=out)
    finally:
        pose_dense.frames = old
