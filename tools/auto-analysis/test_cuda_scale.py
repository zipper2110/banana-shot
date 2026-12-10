"""E345: the CPU copy of scale_cuda (cuda_scale.py). (1) The 8-bit output is bit-exact with the code before E345 (the
hashes of fixed random frames). (2) The keys read the frozen copy of the old file (code_closure.KEY_PIN), so the
change makes no stage run again. (3) The 10-bit path against frames of scale_cuda of the iPhone video: a lab test, it
needs D:/IMG_0004.MOV and the saved GPU frames (ws/s5/a134/fix10/save_gpu.py); else it is skipped."""
import hashlib, os, unittest
import numpy as np

import code_closure
import cuda_scale

GPU10 = r"D:\bananashot-lab\ws\s5\a134\fix10\gpu10.npz"
VIDEO10 = r"D:\IMG_0004.MOV"


class CudaScaleTest(unittest.TestCase):
    def test_8_bit_output_is_as_before(self):
        rng = np.random.default_rng(7)

        def digest(sw, sh, dw, dh, win):
            sc = cuda_scale.Scaler(sw, sh, dw, dh, *win)
            frames = [rng.integers(0, 256, sc.in_bytes, dtype=np.uint8).tobytes() for _ in range(2)]
            return hashlib.sha256(b"".join(sc(f) for f in frames)).hexdigest()[:16]
        # the values of the code before E345 (cuda_scale.py of 77f81d86)
        self.assertEqual(digest(1920, 1080, 672, 378, (0, 0, 672, 378)), "5feaa029b6b8c617")
        self.assertEqual(digest(1920, 1080, 1408, 792, (104, 96, 512, 288)), "5887f151e96ed616")
        self.assertEqual(digest(3840, 2160, 1920, 1080, (0, 0, 1920, 1080)), "0bc671925f51ac15")

    def test_10_bit_reads_16_bit_words(self):
        sc = cuda_scale.Scaler(64, 32, 32, 16, bits=10)
        self.assertEqual((sc.pix_fmt, sc.in_bytes), ("yuv420p10le", 64 * 32 * 3))
        flat = np.full(64 * 32 * 3 // 2, 1023, "<u2").tobytes()        # white: the top value of 10 bits
        self.assertTrue(all(b == 255 for b in sc(flat)[:32 * 16]))
        black = np.zeros(64 * 32 * 3 // 2, "<u2").tobytes()
        self.assertTrue(all(b == 0 for b in sc(black)[:32 * 16]))
        mid = np.full(64 * 32 * 3 // 2, 512, "<u2").tobytes()          # 512 << 6 = 32768: high byte 128
        self.assertEqual(set(sc(mid)[:32 * 16]), {128})

    def test_the_keys_read_the_frozen_copy(self):
        path = os.path.join(code_closure.HERE, "cuda_scale.py")
        pin = code_closure.key_path(path)
        self.assertNotEqual(pin, path)
        self.assertTrue(os.path.isfile(pin))
        self.assertIn(pin, code_closure.files("prep", "frame_times"))
        self.assertNotIn(path, code_closure.files("prep", "frame_times"))
        b = open(pin, "rb").read().replace(b"\r\n", b"\n")
        self.assertEqual(hashlib.sha1(b).hexdigest()[:12], "d8c3bb2758cc")       # the bytes of 77f81d86

    def test_the_cpu10_key_part(self):
        import detect, platform_cfg
        old = platform_cfg._cache.get("decode")
        try:
            for dec, bits, want in (("cuda", 10, ()), ("software", 8, ()), ("software", 10, ("cpu10",))):
                platform_cfg._cache["decode"] = dec
                self.assertEqual(detect.cpu10(bits), want)
        finally:
            platform_cfg._cache.pop("decode", None) if old is None else platform_cfg._cache.update(decode=old)

    @unittest.skipUnless(os.path.isfile(GPU10) and os.path.isfile(VIDEO10), "lab files")
    def test_10_bit_cpu_path_equals_scale_cuda(self):
        import ball_wasb
        g = np.load(GPU10)
        x0, y0, cw, ch, fw, fh = (int(v) for v in g["box"])
        for start in (600, 3000):
            cpu = np.stack(list(cuda_scale.rgb_frames(VIDEO10, float(start), 2.0, ball_wasb.FPS, fw, fh, x0, y0, cw, ch)))
            gpu = g[f"w{start}"]
            self.assertEqual(cpu.shape, gpu.shape)
            d = np.abs(cpu.astype(np.int16) - gpu.astype(np.int16))
            self.assertEqual(int(d.max()), 0, f"window {start}: {(d > 0).mean() * 100:.3f} % differ, max {d.max()}")


if __name__ == "__main__":
    unittest.main()
