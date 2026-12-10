"""A166 (gap program, S2): Basic Rough with no NVIDIA GPU against the CUDA path. Read only: it writes only --out.

Compares two work folders of the same video (or of the same part of it): A (the reference, CUDA) and B (the run
under test, CPU or DirectML).
  features   feat_audio, feat_mel: the largest absolute difference; feat_dino, feat_dinodelta, feat_dinogrid: the
             smallest cosine of a row (the A131 bar: >= 0.99999); the keyframe times
  prob       the base rally model on the features of each folder (rally_model.predict, as detect.py with no ball
             pass; the model on the CPU): the largest difference of the per-second probability
  rows       chain.segments of each probability: the rows of A, the rows of B, the rows with the same start and end
             (within --tol s), and the result.json rows of B against the rows of the model on B
The rows use the full video (no match range): the stages media, audio and image read the full video.

Usage: python cpu_compare.py --ref <work A> --test <work B> --out FILE.json [--tol 0.01]
"""
import argparse, json, os
import numpy as np

FEATS = ("feat_audio", "feat_mel", "feat_dino", "feat_dinodelta", "feat_dinogrid")
COSINE = ("feat_dino", "feat_dinodelta", "feat_dinogrid")


def feature_diff(a, b, name):
    fa, fb = os.path.join(a, name + ".npy"), os.path.join(b, name + ".npy")
    if not (os.path.exists(fa) and os.path.exists(fb)):
        return {"missing": [p for p in (fa, fb) if not os.path.exists(p)]}
    x, y = np.load(fa).astype(np.float64), np.load(fb).astype(np.float64)
    out = {"shapeRef": list(x.shape), "shapeTest": list(y.shape)}
    n = min(len(x), len(y))
    x, y = x[:n].reshape(n, -1), y[:n].reshape(n, -1)
    out["maxAbs"] = float(np.abs(x - y).max()) if n else None
    if name in COSINE and n:
        na, nb = np.linalg.norm(x, axis=1), np.linalg.norm(y, axis=1)
        ok = (na > 0) & (nb > 0)
        cos = (x[ok] * y[ok]).sum(1) / (na[ok] * nb[ok])
        out["minCosine"] = float(cos.min()) if len(cos) else None
        out["rowsBelow0.99999"] = int((cos < 0.99999).sum())
    return out


def model_rows(work, mid):
    """The probability and the rows of the base model on the features of work, as detect.py does with no ball pass."""
    import lab, rally_model, chain, pipeline
    lab.MATCHES[mid] = {"id": mid, "video": ""}
    lab.mdir = lambda m, _o=lab.mdir, _w=work, _m=mid: _w if m == _m else _o(m)
    prob = rally_model.predict(mid, "base")
    seg, _ = chain.segments(prob, None, pipeline.CFG, 0.0, None)
    return prob, chain.rally_rows(seg)


def same_rows(ra, rb, tol):
    key = lambda r: (r["start"], r["end"])
    left = list(rb)
    same = 0
    for r in ra:
        hit = next((x for x in left if abs(key(x)[0] - key(r)[0]) <= tol and abs(key(x)[1] - key(r)[1]) <= tol), None)
        if hit is not None:
            same += 1
            left.remove(hit)
    return same


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("--ref", required=True)
    ap.add_argument("--test", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--tol", type=float, default=0.01)
    a = ap.parse_args(argv)
    import platform_cfg
    platform_cfg._cache["device"] = "cpu"            # the small rally model runs on the CPU in both arms
    ref, test = os.path.abspath(a.ref), os.path.abspath(a.test)
    out = {"ref": ref, "test": test, "features": {n: feature_diff(ref, test, n) for n in FEATS}}
    ka = np.loadtxt(os.path.join(ref, "kf_times.csv"))
    kb = np.loadtxt(os.path.join(test, "kf_times.csv"))
    out["keyframes"] = {"ref": int(len(ka)), "test": int(len(kb)),
                        "maxTimeDiff": float(np.abs(ka[:min(len(ka), len(kb))] - kb[:min(len(ka), len(kb))]).max())}
    pa, rows_a = model_rows(ref, "cmp_ref")
    pb, rows_b = model_rows(test, "cmp_test")
    n = min(len(pa), len(pb))
    out["prob"] = {"maxDiff": float(np.abs(pa[:n] - pb[:n]).max()), "seconds": int(n)}
    out["rows"] = {"ref": len(rows_a), "test": len(rows_b), "same": same_rows(rows_a, rows_b, a.tol), "tol": a.tol}
    res = os.path.join(test, "result.json")
    if os.path.exists(res):
        rr = [{"start": r["start"], "end": r["end"]} for r in json.load(open(res, encoding="utf-8"))["rallies"]]
        out["rows"]["testResult"] = len(rr)
        out["rows"]["testResultSameAsModel"] = same_rows(rows_b, rr, a.tol)
    for name in ("stage_times.json",):
        for side, w in (("ref", ref), ("test", test)):
            p = os.path.join(w, name)
            if os.path.exists(p):
                out.setdefault("stageTimes", {})[side] = json.load(open(p))
    json.dump(out, open(a.out, "w"), indent=1)
    print(json.dumps({k: out[k] for k in ("keyframes", "prob", "rows")}))
    for k, v in out["features"].items():
        print(k, {x: v.get(x) for x in ("maxAbs", "minCosine", "rowsBelow0.99999", "missing")})


if __name__ == "__main__":
    main()
