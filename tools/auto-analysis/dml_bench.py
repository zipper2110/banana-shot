"""A131 (gap program, M3): the pipeline models on DirectML against CUDA. A measure only; it writes no match file.

Runs one model part on one device and writes the outputs and the times into --out:
  ball   the WASB HRNet ball model (ball_wasb.run) on a short window of a lab video
  dino   the DINOv2 ViT-S/14 features (feat_dino) on keyframes of the lab video
  decode the ball pictures of the window: the GPU path (scale_cuda) against the CPU path (cuda_scale.py), the time of
         each and the pixel difference (lab venv; the device argument is not used)
  pose   YOLOX-m + RTMPose-m (rtmlib, ONNX Runtime) on keyframes, with the tiles of pose_extract.detect
Devices:
  cuda, cuda32     PyTorch CUDA (cuda = fp16 as the pipeline, cuda32 = fp32); ONNX Runtime CUDAExecutionProvider
  dml<i>, dml<i>h  torch-directml device i (fp32; "h" = fp16); ONNX Runtime DmlExecutionProvider device i
  ort-dml<i>       ball and dino as ONNX models (--onnx folder) on ONNX Runtime DirectML device i
  ort-cuda         the same ONNX models on ONNX Runtime CUDA
  cpu              PyTorch CPU; ONNX Runtime CPU
The pictures are decoded on the CPU first (BANANASHOT_DECODE=software) and held in memory, so the model time does
not include the decode.

Usage: python dml_bench.py <part> <device> --out DIR [--mid m1113] [--start 1000] [--dur 20] [--frames 128]
       python dml_bench.py export --out DIR       (lab venv: the ball and dino models as ONNX)
       python dml_bench.py compare --out DIR      (the outputs of all devices against cuda32)
"""
import argparse, glob, json, os, sys, time
os.environ.setdefault("BANANASHOT_DECODE", "software")
import numpy as np


def torch_device(dev):
    import torch
    if dev.startswith("cuda"):
        return torch.device("cuda"), dev == "cuda"
    if dev.startswith("dml"):
        import torch_directml
        return torch_directml.device(int(dev[3:].rstrip("h"))), dev.endswith("h")
    return torch.device("cpu"), False


def ort_providers(dev):
    if dev in ("cuda", "cuda32", "ort-cuda"):
        return ["CUDAExecutionProvider"]
    if "dml" in dev:
        return [("DmlExecutionProvider", {"device_id": int(dev.split("dml")[1].rstrip("h"))})]
    return ["CPUExecutionProvider"]


def patch_platform(dev):
    """platform_cfg for the device: to_device, fp (fp16 only where the device name asks for it), half."""
    import platform_cfg
    d, half = torch_device(dev)
    platform_cfg.to_device = lambda x: x.to(d)
    platform_cfg.fp = (lambda x: x.half()) if half else (lambda x: x.float())
    platform_cfg.half = lambda: False          # no CUDA autocast in feat_dino (fp16 there only by the model dtype)
    platform_cfg.empty_cache = lambda: None
    return d, half


def sync(t):
    """Wait for the device: a small read of the result."""
    float(t.flatten()[0].float().cpu())


class OrtNet:
    """An ONNX model with the call of a torch module: torch tensor in, torch tensor out."""
    def __init__(self, path, dev):
        import onnxruntime as ort
        so = ort.SessionOptions()
        if "dml" in dev:
            so.enable_mem_pattern = False
            so.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
        self.s = ort.InferenceSession(path, so, providers=ort_providers(dev))
        self.name = self.s.get_inputs()[0].name

    def __call__(self, x):
        import torch
        return torch.from_numpy(self.s.run(None, {self.name: x.float().cpu().numpy()})[0])

    def forward_features(self, x):
        return self(x)

    def eval(self):
        return self


def ball(a, dev):
    import torch, lab, ball_wasb
    frames = list(ball_wasb.frames(a.mid, a.start, a.dur, 0.35))
    if dev.startswith("ort-"):
        import platform_cfg
        platform_cfg.to_device = lambda x: x
        platform_cfg.fp = lambda x: x.float()
        net = OrtNet(os.path.join(a.onnx, f"wasb_{frames[0].shape[0]}x{frames[0].shape[1]}.onnx"), dev)
    else:
        patch_platform(dev)
        net = ball_wasb.load_model().eval()
    calls = []

    def timed(x):
        t = time.perf_counter()
        y = net(x)
        if not isinstance(net, OrtNet):
            sync(y)
        calls.append(time.perf_counter() - t)
        return y
    ball_wasb.frames = lambda *args, **kw: iter(frames)
    with torch.no_grad():
        ball_wasb.run(a.mid, a.start, a.dur, 0.35, 2, save=False, net=timed, quiet=True)   # warm-up
        calls.clear()
        t = time.perf_counter()
        arr = ball_wasb.run(a.mid, a.start, a.dur, 0.35, 2, save=False, net=timed, quiet=True)
        total = time.perf_counter() - t
    np.save(os.path.join(a.out, f"ball_{dev}.npy"), arr)
    return {"frames": len(frames), "crop": list(frames[0].shape), "total": total, "model": sum(calls),
            "framesPerS": len(frames) / total, "modelFramesPerS": len(frames) / sum(calls), "blobs": len(arr)}


def kf_files(a):
    import lab
    files = sorted(glob.glob(os.path.join(lab.mdir(a.mid), "kf", "*.jpg")))
    k = int(a.start)
    return files[k:k + a.frames]


def dino(a, dev):
    import torch, timm, feat_dino
    if dev.startswith("ort-"):
        model = OrtNet(os.path.join(a.onnx, "dino.onnx"), dev)
        to = lambda x: x
    else:
        d, half = patch_platform(dev)
        model = timm.create_model("vit_small_patch14_dinov2.lvd142m", pretrained=True,
                                  img_size=(feat_dino.H, feat_dino.W)).to(d).eval()
        if half:
            model = model.half()
        to = lambda x: x.to(d).half() if half else x.to(d)
    files = kf_files(a)
    batch = list(feat_dino.batches(files, size=32))
    with torch.no_grad():
        tok = model.forward_features(to(batch[0]))       # warm-up
        if not isinstance(model, OrtNet):
            sync(tok)
        out, t = [], time.perf_counter()
        for x in batch:
            tok = model.forward_features(to(x))
            out.append(torch.cat([tok[:, 0], tok[:, 1:].mean(1)], 1).float().cpu())
        total = time.perf_counter() - t
    np.save(os.path.join(a.out, f"dino_{dev}.npy"), torch.cat(out).numpy())
    return {"pictures": len(files), "total": total, "picturesPerS": len(files) / total}


def pose(a, dev):
    import onnxruntime as ort
    orig = ort.InferenceSession
    so = ort.SessionOptions()
    if "dml" in dev:
        so.enable_mem_pattern = False
        so.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
    ort.InferenceSession = lambda path_or_bytes, providers=None, **kw: orig(path_or_bytes, so, providers=ort_providers(dev))
    import cv2, platform_cfg, pose_extract
    from rtmlib import YOLOX, RTMPose
    det = YOLOX(platform_cfg.pose_model(pose_extract.DET), model_input_size=(640, 640), backend="onnxruntime", device="cpu")
    ps = RTMPose(platform_cfg.pose_model(pose_extract.POSE), model_input_size=(192, 256), backend="onnxruntime", device="cpu")
    print("providers", det.session.get_providers(), flush=True)
    files = kf_files(a)
    imgs = [cv2.imread(f) for f in files]
    pose_extract.detect(det, imgs[0])                   # warm-up
    rows, t = [], time.perf_counter()
    for k, img in enumerate(imgs):
        boxes = pose_extract.detect(det, img)
        if len(boxes):
            kp, sc = ps(img, bboxes=boxes.tolist())
            for b, p, s in zip(boxes, kp, sc):
                rows.append(np.concatenate([[k], b, [float(s.mean())], np.concatenate([p, s[:, None]], 1).ravel()]))
    total = time.perf_counter() - t
    np.save(os.path.join(a.out, f"pose_{dev}.npy"), np.array(rows, np.float32).reshape(-1, 57))
    return {"pictures": len(files), "total": total, "picturesPerS": len(files) / total, "persons": len(rows)}


def decode(a, dev):
    """E353 (S3): the resize changes the ball recall. A DirectML computer uses the CPU path (cuda_scale.py)."""
    import platform_cfg, ball_wasb
    out = {}
    pics = {}
    for name in ("cuda", "software"):
        platform_cfg._cache["decode"] = name
        t = time.perf_counter()
        pics[name] = np.stack(list(ball_wasb.frames(a.mid, a.start, a.dur, 0.35)))
        out[name + "S"] = time.perf_counter() - t
        out[name + "FramesPerS"] = len(pics[name]) / out[name + "S"]
    c, s_ = pics["cuda"], pics["software"]
    out["frames"] = [len(c), len(s_)]
    if c.shape == s_.shape:
        d = np.abs(c.astype(np.int16) - s_.astype(np.int16))
        out.update(maxDiff=int(d.max()), equalShare=round(float((d == 0).mean()), 6), meanDiff=round(float(d.mean()), 6))
    return out


def export(a):
    """The ball model for the crop of the clip, and the dino model, as ONNX (fp32, opset 17)."""
    import torch, timm, feat_dino, ball_wasb
    fr = next(iter(ball_wasb.frames(a.mid, a.start, 1, 0.35)))
    h, w = fr.shape[:2]
    net = ball_wasb.wasb_hrnet.load(ball_wasb.EXT + "/weights/" + ball_wasb.WEIGHTS).float().eval()
    torch.onnx.export(net, torch.zeros(2, 9, h, w), os.path.join(a.out, f"wasb_{h}x{w}.onnx"), opset_version=17,
                      input_names=["x"], output_names=["y"], dynamic_axes={"x": {0: "n"}, "y": {0: "n"}}, dynamo=False)

    class Feat(torch.nn.Module):
        def __init__(self, m):
            super().__init__()
            self.m = m

        def forward(self, x):
            return self.m.forward_features(x)
    m = timm.create_model("vit_small_patch14_dinov2.lvd142m", pretrained=True, img_size=(feat_dino.H, feat_dino.W)).eval()
    torch.onnx.export(Feat(m), torch.zeros(1, 3, feat_dino.H, feat_dino.W), os.path.join(a.out, "dino.onnx"),
                      opset_version=17, input_names=["x"], output_names=["y"], dynamic_axes={"x": {0: "n"}, "y": {0: "n"}},
                      dynamo=False)
    print("exported", h, w)


def match_blobs(a, b, r=2.0):
    """a, b: rows frame, x, y, score, peak. For each frame, the top blob of a against the top blob of b."""
    fa = {int(f): a[a[:, 0] == f][0] for f in np.unique(a[:, 0])}
    fb = {int(f): b[b[:, 0] == f][0] for f in np.unique(b[:, 0])}
    both = sorted(set(fa) & set(fb))
    d = np.array([np.hypot(*(fa[f][1:3] - fb[f][1:3])) for f in both]) if both else np.zeros(0)
    return {"framesRef": len(fa), "framesDev": len(fb), "same": len(both),
            "onlyRef": len(set(fa) - set(fb)), "onlyDev": len(set(fb) - set(fa)),
            "within2px": round(float((d <= r).mean()), 4) if len(d) else None,
            "maxPx": round(float(d.max()), 2) if len(d) else None,
            "peakMaxDiff": round(float(max(abs(fa[f][4] - fb[f][4]) for f in both)), 4) if both else None}


def compare(a):
    res = {}
    for part in ("ball", "dino", "pose"):
        ref_f = os.path.join(a.out, f"{part}_cuda32.npy")
        if not os.path.exists(ref_f):
            continue
        ref = np.load(ref_f)
        for f in sorted(glob.glob(os.path.join(a.out, f"{part}_*.npy"))):
            dev = os.path.basename(f)[len(part) + 1:-4]
            x = np.load(f)
            if part == "ball":
                res[f"{part} {dev}"] = match_blobs(ref, x)
            elif part == "dino":
                cos = (ref * x).sum(1) / (np.linalg.norm(ref, axis=1) * np.linalg.norm(x, axis=1))
                res[f"{part} {dev}"] = {"cosMin": round(float(cos.min()), 6), "cosMean": round(float(cos.mean()), 6)}
            else:
                same = len(ref) == len(x) and (ref[:, 0] == x[:, 0]).all()
                r = {"personsRef": len(ref), "persons": len(x)}
                if same:
                    kd = np.hypot(ref[:, 6::3][:, :17] - x[:, 6::3][:, :17], ref[:, 7::3][:, :17] - x[:, 7::3][:, :17])
                    r.update(boxMaxPx=round(float(np.abs(ref[:, 1:5] - x[:, 1:5]).max()), 2),
                             kpMaxPx=round(float(kd.max()), 2), kpP99Px=round(float(np.percentile(kd, 99)), 2))
                res[f"{part} {dev}"] = r
    for k, v in res.items():
        print(k, v)
    json.dump(res, open(os.path.join(a.out, "compare.json"), "w"), indent=1)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("part", choices=("ball", "dino", "pose", "decode", "export", "compare"))
    ap.add_argument("device", nargs="?", default="cpu")
    ap.add_argument("--out", required=True)
    ap.add_argument("--onnx", help="the folder of the ONNX models (default: --out)")
    ap.add_argument("--mid", default="m1113")
    ap.add_argument("--start", type=float, default=1000)
    ap.add_argument("--dur", type=float, default=20)
    ap.add_argument("--frames", type=int, default=128)
    a = ap.parse_args(argv)
    a.onnx = a.onnx or a.out
    os.makedirs(a.out, exist_ok=True)
    if a.part == "export":
        return export(a)
    if a.part == "compare":
        return compare(a)
    r = {"part": a.part, "device": a.device, "python": sys.version.split()[0]}
    r.update({"ball": ball, "dino": dino, "pose": pose, "decode": decode}[a.part](a, a.device))
    print(json.dumps(r), flush=True)
    with open(os.path.join(a.out, "times.jsonl"), "a") as f:
        f.write(json.dumps(r) + "\n")


if __name__ == "__main__":
    sys.exit(main())
