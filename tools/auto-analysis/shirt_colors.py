"""A150: a short check of the shirt colors of the two players before the detection run.

The "Players and score" step of the detection wizard gives the players default colors from their shirts. The step
runs this script with a time limit of about 1 min; after the limit the players keep the default colors.

The script reads some pictures from the start of the match range, finds the persons and their poses (the models of
pose_extract.py), takes the near and the far player (server_end.near_far, the rule of the detection), and the torso
color of each (near_identity.torso_color). Player 1 is the player at the near end at the start of the match (the rule
of the detection, chain.winners), so "near" is the default color of player 1.

Output: one JSON line on stdout, the last line:
  {"ok": true, "near": [r, g, b], "far": [r, g, b], "distance": <Lab distance>, "pictures": <n>, "seconds": <s>}
  {"ok": false, "reason": "...", "pictures": <n>, "seconds": <s>}

Usage: python shirt_colors.py --video FILE [--start S] [--end S] [--pictures 8] [--budget 45]
"""
import argparse, json, sys, time

T0 = time.time()

import numpy as np
import cv2

# The first part of the match range: the players are at the ends of the start (the ends change after game 1).
SKIP_S, SPAN_S = 15.0, 120.0
# The pictures with both players that the colors need.
MIN_PICTURES = 2
# The width of the keyframes of the detection: near_far uses pixel limits of 1920 x 1080 pictures.
WIDTH = 1920


def times(start, end, n):
    """[n] times (s) in the first part of the match range [start, end]."""
    a = start + min(SKIP_S, 0.1 * (end - start))
    b = min(end, a + SPAN_S)
    if b <= a:
        return [0.5 * (start + end)]
    return list(np.linspace(a, b, n))


def picture(cap, t):
    cap.set(cv2.CAP_PROP_POS_MSEC, 1000.0 * t)
    ok, img = cap.read()
    if not ok or img is None:
        return None
    h, w = img.shape[:2]
    return img if w == WIDTH else cv2.resize(img, (WIDTH, int(round(h * WIDTH / w))), interpolation=cv2.INTER_AREA)


def lab_to_rgb(lab):
    px = np.clip(np.round(lab), 0, 255).astype(np.uint8).reshape(1, 1, 3)
    b, g, r = cv2.cvtColor(px, cv2.COLOR_LAB2BGR)[0, 0]
    return [int(r), int(g), int(b)]


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("--video", required=True)
    ap.add_argument("--start", type=float, default=0.0)
    ap.add_argument("--end", type=float, default=None)
    ap.add_argument("--pictures", type=int, default=8)
    ap.add_argument("--budget", type=float, default=45.0, help="s from the script start; then it stops reading pictures")
    a = ap.parse_args(argv)

    def done(**kw):
        kw["seconds"] = round(time.time() - T0, 1)
        print(json.dumps(kw), flush=True)
        return 0

    cap = cv2.VideoCapture(a.video)
    if not cap.isOpened():
        return done(ok=False, reason="video", pictures=0)
    fps = cap.get(cv2.CAP_PROP_FPS) or 0.0
    frames = cap.get(cv2.CAP_PROP_FRAME_COUNT) or 0.0
    length = frames / fps if fps > 0 else 0.0
    end = a.end if a.end is not None else length
    if end <= a.start:
        end = a.start + SPAN_S

    from rtmlib import YOLOX, RTMPose
    import platform_cfg
    import pose_extract
    from server_end import near_far
    from near_identity import torso_color
    dev = platform_cfg.ort_device()
    det = YOLOX(platform_cfg.pose_model(pose_extract.DET), model_input_size=(640, 640), backend="onnxruntime", device=dev)
    pose = RTMPose(platform_cfg.pose_model(pose_extract.POSE), model_input_size=(192, 256), backend="onnxruntime", device=dev)

    near, far, used = [], [], 0
    for t in times(a.start, end, a.pictures):
        if time.time() - T0 > a.budget:
            break
        img = picture(cap, t)
        if img is None:
            continue
        used += 1
        boxes = pose_extract.detect(det, img)
        if not len(boxes):
            continue
        kp, sc = pose(img, bboxes=boxes.tolist())
        rows = np.array([np.concatenate([[0], b, [float(s.mean())], np.concatenate([k, s[:, None]], 1).ravel()])
                         for b, k, s in zip(boxes, kp, sc)], dtype=np.float32)
        r, fr = near_far(rows)
        if r is None or fr is None:
            continue
        c1, c2 = torso_color(img, r), torso_color(img, fr)
        if c1 is not None and c2 is not None:
            near.append(c1)
            far.append(c2)
    cap.release()
    if len(near) < MIN_PICTURES:
        return done(ok=False, reason="players", pictures=used)
    n, f = np.median(near, 0), np.median(far, 0)
    return done(ok=True, near=lab_to_rgb(n), far=lab_to_rgb(f), distance=round(float(np.linalg.norm(n - f)), 1),
                pictures=len(near))


if __name__ == "__main__":
    sys.exit(main())
