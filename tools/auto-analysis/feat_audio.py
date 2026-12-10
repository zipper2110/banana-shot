"""Audio features, 1 row for each second. Writes <match>/feat_audio.npy and
<match>/hits.npy (one row for each hit candidate).

Method: band-pass envelopes at 5 ms steps, background = 1 s median, hit
candidate = local peak with a sharp rise. No model.

hits.npy columns: time_s, onset_db (over background), level_db, rise_db,
ild_db (left minus right), hf_ratio_db (4-10 kHz minus 0.5-1.5 kHz).

A167 (S2): the file is read and filtered in blocks of BLOCK_S seconds (envelopes), with the filter state carried from
block to block (sosfilt zi). A block is a whole number of 5 ms steps, so each value is bit-equal to the one-piece
envelope() of before, and the memory does not grow with the length of the video (before: about 5.9 GB for 2.4 h).
Usage: python feat_audio.py [match id ...]
"""
import os, sys
import numpy as np
import soundfile as sf
from scipy.signal import butter, sosfilt
from scipy.ndimage import median_filter, maximum_filter
import lab

HOP_S = 0.005
THRESHOLDS = (6, 9, 12, 16, 20)
BLOCK_S = 60         # A167: seconds of audio in one block of envelopes()
# The envelopes of run(): name, channel ("mono": the mean of the two channels), band in Hz.
BANDS = (("db", "mono", 1500, 7000), ("lo", "mono", 500, 1500), ("hi", "mono", 4000, 10000), ("l", 0, 1500, 7000),
         ("r", 1, 1500, 7000))


def envelope(x, sr, lo, hi):
    sos = butter(4, [lo, hi], btype="band", fs=sr, output="sos")
    y = sosfilt(sos, x)
    hop = int(sr * HOP_S)
    n = len(y) // hop
    e = np.sqrt((y[: n * hop].reshape(n, hop) ** 2).mean(1)) + 1e-7
    return 20 * np.log10(e)


def envelopes(path, bands=BANDS, block_s=BLOCK_S):
    """A167: {name: envelope} of each band of bands, as envelope() of the whole file gives it, but in blocks of
    block_s seconds: the filter state goes from block to block, and each block is a whole number of steps."""
    with sf.SoundFile(path) as f:
        sr = f.samplerate
        hop = int(sr * HOP_S)
        sos = {name: butter(4, [lo, hi], btype="band", fs=sr, output="sos") for name, _, lo, hi in bands}
        zi = {name: np.zeros((s.shape[0], 2)) for name, s in sos.items()}
        parts = {name: [] for name, *_ in bands}
        for x in f.blocks(blocksize=hop * int(round(block_s / HOP_S)), dtype="float32", always_2d=True):
            mono = x.mean(1)
            n = len(x) // hop                       # only the last block can have a part step (as y[: n * hop])
            for name, ch, _, _ in bands:
                y, zi[name] = sosfilt(sos[name], mono if ch == "mono" else x[:, ch], zi=zi[name])
                e = np.sqrt((y[: n * hop].reshape(n, hop) ** 2).mean(1)) + 1e-7
                parts[name].append(20 * np.log10(e))
    return {name: np.concatenate(v) if v else np.zeros(0) for name, v in parts.items()}


def run(mid):
    out = lab.mdir(mid)
    env = envelopes(os.path.join(out, "audio.flac"))
    db, lo_db, hi_db, l_db, r_db = (env[k] for k in ("db", "lo", "hi", "l", "r"))
    bg = median_filter(db, size=200)
    onset = db - bg
    lm = maximum_filter(onset, size=21)
    rise = db - np.concatenate([np.full(3, db[0]), db[:-3]])
    idx = np.where((onset >= THRESHOLDS[0]) & (onset == lm) & (rise > 5))[0]
    hits = np.stack([idx * HOP_S, onset[idx], db[idx], rise[idx], l_db[idx] - r_db[idx], hi_db[idx] - lo_db[idx]], 1)
    np.save(os.path.join(out, "hits.npy"), hits.astype(np.float32))

    n = lab.n_seconds(mid)
    per = int(1 / HOP_S)
    f = np.zeros((n, len(THRESHOLDS) + 5), dtype=np.float32)
    sec = (hits[:, 0]).astype(int)
    for s, h in zip(sec, hits):
        if s >= n:
            continue
        for k, t in enumerate(THRESHOLDS):
            f[s, k] += h[1] >= t
        f[s, len(THRESHOLDS)] = max(f[s, len(THRESHOLDS)], h[1])          # max onset
    for s in range(min(n, len(db) // per)):
        seg = slice(s * per, (s + 1) * per)
        f[s, len(THRESHOLDS) + 1] = bg[seg].mean()                          # background level
        f[s, len(THRESHOLDS) + 2] = db[seg].max()                           # loudest instant
        f[s, len(THRESHOLDS) + 3] = lo_db[seg].mean()                       # low band (voices, steps)
        f[s, len(THRESHOLDS) + 4] = (l_db[seg] - r_db[seg]).mean()          # stereo balance
    np.save(os.path.join(out, "feat_audio.npy"), f)
    print(mid, "hits", len(hits), "feat", f.shape, flush=True)


if __name__ == "__main__":
    for mid in (sys.argv[1:] or lab.LABELED):
        if os.path.exists(os.path.join(lab.mdir(mid), "audio.flac")):
            run(mid)
