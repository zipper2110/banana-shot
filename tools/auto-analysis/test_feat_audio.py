"""A167: the block-wise envelopes of feat_audio are bit-equal to the one-piece envelope() of before.
Usage: python -m unittest test_feat_audio
"""
import os
import tempfile
import unittest

import numpy as np
import soundfile as sf

import feat_audio
import feat_mel
import lab


class Envelopes(unittest.TestCase):
    def setUp(self):
        rng = np.random.default_rng(7)
        sr = 24000
        n = sr * 25 + 77                                  # 25 s and a part of a step at the end
        x = rng.normal(0, 0.1, (n, 2)).astype(np.float32)
        x[sr * 3: sr * 3 + 200] += 0.8                    # a hit
        self.path = os.path.join(tempfile.mkdtemp(prefix="fa_"), "audio.flac")
        sf.write(self.path, x, sr, subtype="PCM_24")

    def test_the_blocks_give_the_same_bits_as_one_piece(self):
        x, sr = sf.read(self.path, dtype="float32")
        mono = x.mean(1)
        one = {name: feat_audio.envelope(mono if ch == "mono" else x[:, ch], sr, lo, hi)
               for name, ch, lo, hi in feat_audio.BANDS}
        for block_s in (1, 7, feat_audio.BLOCK_S, 1000):  # many block borders, one block, a block over the end
            env = feat_audio.envelopes(self.path, block_s=block_s)
            for name in one:
                self.assertEqual(env[name].dtype, one[name].dtype)
                self.assertTrue(np.array_equal(env[name], one[name]), (block_s, name))


class Mel(unittest.TestCase):
    def test_the_blocks_read_from_the_file_give_the_same_bits_as_the_whole_file(self):
        # A167: feat_mel reads one block of CHUNK_S seconds (and NFFT samples after it) at a time. The reference is
        # the code of before: the whole file in memory, the same blocks cut from it.
        import torch
        rng = np.random.default_rng(3)
        n_s = 25
        x = rng.normal(0, 0.1, (feat_mel.SR * n_s + 500, 2)).astype(np.float32)
        work = tempfile.mkdtemp(prefix="fm_")
        sf.write(os.path.join(work, "audio.flac"), x, feat_mel.SR, subtype="PCM_24")
        saved = (lab.mdir, lab.n_seconds, feat_mel.CHUNK_S)
        lab.mdir, lab.n_seconds, feat_mel.CHUNK_S = (lambda m: work), (lambda m: n_s), 7
        try:
            feat_mel.run("t")
        finally:
            lab.mdir, lab.n_seconds, feat_mel.CHUNK_S = saved
        new = np.load(os.path.join(work, "feat_mel.npy"))
        a, _ = sf.read(os.path.join(work, "audio.flac"), dtype="float32")
        a = torch.tensor(a.mean(1))
        fb, per, sr = feat_mel.mel_fb(), feat_mel.SR // feat_mel.HOP, feat_mel.SR
        old = np.zeros_like(new)
        for s0 in range(0, n_s, 7):
            seg = a[s0 * sr: (s0 + 7) * sr + feat_mel.NFFT]
            S = torch.stft(seg, feat_mel.NFFT, feat_mel.HOP, window=torch.hann_window(feat_mel.NFFT), return_complex=True,
                           center=False).abs() ** 2
            M = torch.log(fb @ S + 1e-8).T.numpy()
            flux = np.maximum(np.diff(M, axis=0, prepend=M[:1]), 0)
            k = min(7, len(M) // per, n_s - s0)
            Mr, Fr = M[: k * per].reshape(k, per, -1), flux[: k * per].reshape(k, per, -1)
            old[s0: s0 + k] = np.concatenate([Mr.mean(1), Mr.max(1), Fr.mean(1)], 1)
        self.assertTrue(np.array_equal(new, old))
        self.assertTrue(np.abs(new).sum() > 0)


if __name__ == "__main__":
    unittest.main()
