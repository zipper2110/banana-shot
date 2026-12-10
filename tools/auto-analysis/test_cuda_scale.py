"""E345: the CPU copy of scale_cuda (cuda_scale.py). (1) The 8-bit output with no rotation tag is bit-exact with the
code before E345 (the hashes of fixed random frames). (2) The keys read the frozen copy of the old file
(code_closure.KEY_PIN), so the change makes no stage run again; only the changed cases get new key parts. (3) The
10-bit path with the 180 degree flip against frames of scale_cuda of the iPhone video: lab tests, they need
D:/IMG_0004.MOV and the saved GPU frames (ws/s5/a134/fix10/save_gpu.py and save_gpu_yuv.py); else they are skipped.
Not bit-exact: the last bit of the 16-bit kernel value differs on about 0.002 % of the samples, so the NV12 output is
within 1 of 255 (245 of 45.7 million samples), and the RGB output within 3."""
import hashlib, os, unittest
import numpy as np

import code_closure
import cuda_scale

LAB = os.path.join("D:" + os.sep, "bananashot-lab", "ws", "s5", "a134", "fix10")
GPU10 = os.path.join(LAB, "gpu10.npz")
GPUYUV = os.path.join(LAB, "gpu_yuv600.npz")
VIDEO10 = os.path.join("D:" + os.sep, "IMG_0004.MOV")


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

    def test_10_bit_output_is_as_before_a163(self):
        rng = np.random.default_rng(11)

        def digest(sw, sh, dw, dh, win, flip=False):
            sc = cuda_scale.Scaler(sw, sh, dw, dh, *win, bits=10, flip=flip)
            frames = [rng.integers(0, 1024, sc.in_bytes // 2, dtype=np.uint16).astype("<u2").tobytes() for _ in range(2)]
            return hashlib.sha256(b"".join(sc(f) for f in frames)).hexdigest()[:16]
        # the values of the code before A163 (cuda_scale.py of c193659f)
        self.assertEqual(digest(1920, 1080, 672, 378, (0, 0, 672, 378)), "60a45d710f7919c7")
        self.assertEqual(digest(1920, 1080, 1408, 792, (104, 96, 512, 288), True), "fad31100782f2fb1")
        self.assertEqual(digest(3840, 2160, 1920, 1080, (0, 0, 1920, 1080)), "abba019b1a134e75")

    def test_processes_give_the_frames_of_the_threads(self):
        import subprocess, tempfile
        import platform_cfg
        old = cuda_scale.PROCS, cuda_scale._Pool.reply
        with tempfile.TemporaryDirectory() as tmp:
            for fmt in ("yuv420p", "yuv420p10le"):
                video = os.path.join(tmp, fmt + ".mkv")
                subprocess.run([platform_cfg.tool("ffmpeg"), "-v", "error", "-f", "lavfi", "-i", "testsrc2=size=320x180:rate=30",
                                "-t", "1", "-pix_fmt", fmt, "-c:v", "ffv1", video], check=True)

                def frames(procs):
                    cuda_scale.PROCS = procs
                    return b"".join(f.tobytes() for f in cuda_scale.rgb_frames(video, 0, 1, 0, 224, 126, 32, 16, 128, 96))
                try:
                    threads = frames(1)
                    self.assertEqual(len(threads), 30 * 128 * 96 * 3)
                    self.assertEqual(frames(3), threads)
                    self.assertEqual(frames(3), threads)                # a pool used again
                    calls = []

                    def fail(pool, p):                                  # the 5th reply fails: this thread scales
                        calls.append(1)
                        if len(calls) == 5:
                            raise RuntimeError("test")
                        return old[1](pool, p)
                    cuda_scale._Pool.reply = fail
                    self.assertEqual(frames(3), threads)
                    self.assertGreaterEqual(len(calls), 5)
                finally:
                    cuda_scale.PROCS, cuda_scale._Pool.reply = old
                    cuda_scale._close_pools()

    def test_10_bit_reads_16_bit_words(self):
        sc = cuda_scale.Scaler(64, 32, 32, 16, bits=10)
        self.assertEqual((sc.pix_fmt, sc.in_bytes), ("yuv420p10le", 64 * 32 * 3))
        flat = np.full(64 * 32 * 3 // 2, 1023, "<u2").tobytes()        # white: the top value of 10 bits
        self.assertTrue(all(b == 255 for b in sc(flat)[:32 * 16]))
        black = np.zeros(64 * 32 * 3 // 2, "<u2").tobytes()
        self.assertTrue(all(b == 0 for b in sc(black)[:32 * 16]))
        mid = np.full(64 * 32 * 3 // 2, 512, "<u2").tobytes()          # 512 << 6 = 32768: high byte 128
        self.assertEqual(set(sc(mid)[:32 * 16]), {128})

    def test_flip_scales_the_mirrored_window_and_turns_it(self):
        rng = np.random.default_rng(2)
        sw, sh = 64, 36
        y = rng.integers(0, 256, (sh, sw), dtype=np.uint8)
        u, v = (rng.integers(0, 256, (sh // 2, sw // 2), dtype=np.uint8) for _ in range(2))
        def crop(sc):           # the source window that ffmpeg 1 gives (crop_filter)
            x, y0_, w_, h_ = sc.sx, sc.sy, sc.sw, sc.sh
            return (y[y0_:y0_ + h_, x:x + w_].tobytes() + u[y0_ // 2:(y0_ + h_) // 2, x // 2:(x + w_) // 2].tobytes()
                    + v[y0_ // 2:(y0_ + h_) // 2, x // 2:(x + w_) // 2].tobytes())
        w, h, x0, y0 = 10, 8, 4, 2
        flip = cuda_scale.Scaler(sw, sh, 40, 22, x0, y0, w, h, flip=True)
        plain = cuda_scale.Scaler(sw, sh, 40, 22, 40 - x0 - w, 22 - y0 - h, w, h)
        a = np.frombuffer(flip(crop(flip)), np.uint8)
        b = np.frombuffer(plain(crop(plain)), np.uint8)
        self.assertTrue(np.array_equal(a[:w * h].reshape(h, w), b[:w * h].reshape(h, w)[::-1, ::-1]))
        self.assertTrue(np.array_equal(a[w * h:].reshape(h // 2, w // 2, 2), b[w * h:].reshape(h // 2, w // 2, 2)[::-1, ::-1]))

    def test_the_keys_read_the_frozen_copy(self):
        path = os.path.join(code_closure.HERE, "cuda_scale.py")
        pin = code_closure.key_path(path)
        self.assertNotEqual(pin, path)
        self.assertTrue(os.path.isfile(pin))
        self.assertIn(pin, code_closure.files("prep", "frame_times"))
        self.assertNotIn(path, code_closure.files("prep", "frame_times"))
        b = open(pin, "rb").read().replace(b"\r\n", b"\n")
        self.assertEqual(hashlib.sha1(b).hexdigest()[:12], "d8c3bb2758cc")       # the bytes of 77f81d86

    def test_the_e345_key_parts(self):
        import detect, platform_cfg
        old = platform_cfg._cache.get("decode")
        try:
            for dec, bits, rot, want in (("cuda", 10, 180, ()), ("software", 8, 0, ()), ("software", 10, 0, ("cpu10",)),
                                         ("software", 8, 180, ("cpurot",)), ("software", 10, 180, ("cpu10", "cpurot"))):
                platform_cfg._cache["decode"] = dec
                self.assertEqual(detect.cpu10(bits, rot), want)
        finally:
            platform_cfg._cache.pop("decode", None) if old is None else platform_cfg._cache.update(decode=old)

    @unittest.skipUnless(os.path.isfile(GPUYUV) and os.path.isfile(VIDEO10), "lab files")
    def test_10_bit_nv12_within_1_of_scale_cuda(self):
        g = np.load(GPUYUV)["nv12"]
        info = cuda_scale.probe(VIDEO10)
        self.assertEqual((info["bits"], info["rot"]), (10, 180))
        sc = cuda_scale.Scaler(info["w"], info["h"], 672, 378, 0, 0, 672, 378, info["bits"], flip=True)
        p = cuda_scale._decode(VIDEO10, ["-ss", "600", "-t", "2"], [], sc)
        try:
            ours = [np.frombuffer(sc(cuda_scale._read(p.stdout, sc.in_bytes)), np.uint8) for _ in range(len(g))]
        finally:
            p.kill()
        d = np.abs(np.stack(ours).astype(np.int16) - g.astype(np.int16))
        self.assertLessEqual(int(d.max()), 1)
        self.assertLess((d > 0).mean(), 2e-5)

    @unittest.skipUnless(os.path.isfile(GPU10) and os.path.isfile(VIDEO10), "lab files")
    def test_10_bit_rgb_of_the_ball_chain(self):
        import ball_wasb
        g = np.load(GPU10)
        x0, y0, cw, ch, fw, fh = (int(v) for v in g["box"])
        for start in (600, 3000):
            cpu = np.stack(list(cuda_scale.rgb_frames(VIDEO10, float(start), 2.0, ball_wasb.FPS, fw, fh, x0, y0, cw, ch)))
            gpu = g[f"w{start}"]
            self.assertEqual(cpu.shape, gpu.shape)
            d = np.abs(cpu.astype(np.int16) - gpu.astype(np.int16))
            self.assertLessEqual(int(d.max()), 3, f"window {start}")       # 1 of 255 in NV12 gives up to 3 in RGB
            self.assertGreater((d == 0).mean(), 0.99998, f"window {start}")


if __name__ == "__main__":
    unittest.main()
