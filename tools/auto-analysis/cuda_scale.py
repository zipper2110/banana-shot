"""The picture path of the chain for a computer with no NVIDIA GPU (docs/auto-analysis/mac-setup.md).

On the lab PC, ffmpeg decodes on the GPU and the filter scale_cuda makes the small pictures. The ball
detector and the other models were measured with these pictures. The software scaler of ffmpeg gives
other pixels (it has an anti-alias filter; scale_cuda has none). So this module makes the same
pictures as scale_cuda on the CPU:

  ffmpeg 1 (decode, yuv420p)  ->  scale() in this file  ->  ffmpeg 2 (NV12 to RGB, or JPEG files)

scale() is the bicubic kernel of scale_cuda (libavfilter/cuda/vf_scale_cuda.cu, default parameter 0)
with the same 32-bit float operations in the same sequence (the GPU code uses fused multiply-add).
Measured on the lab PC: the output is bit-exact (E24). The decoders of H.264 and HEVC are bit-exact
by their standards. ffmpeg 2 does the same conversion as the last filters of the GPU chain.

A video with more than 8 bits per sample (E345, for example 10-bit HEVC of a phone): the GPU chain is
scale_cuda=w:h:format=nv12 (decode10.py). The kernel reads the p010 samples (the value in the high bits of
16) as floats from 0 to 1, filters them, writes 16 bits, and keeps the high 8 bits. ffmpeg 1 here gives
yuv420p10le, and Plane does the same steps (bits=10). Before E345 the CPU path converted to 8 bits first and
then scaled (mean difference 0.39 of 255, maximum 6). Not in the stage keys (code_closure.KEY_PIN): the
output of an 8-bit video does not change.

A video with a 180 degree rotation tag (E345): the GPU chain scales first and then flips (rotation.FIX puts
"hflip,vflip" after the download). A software decode turns the picture first (autorotate), and bicubic scaling
and flipping do not commute. So here ffmpeg 1 decodes with -noautorotate, Plane scales the mirrored window, and
the scaled planes are flipped. A video with no tag does not change.
"""
import atexit, collections, json, os, subprocess, sys, threading
from concurrent.futures import ThreadPoolExecutor
import numpy as np
import platform_cfg

_sp = subprocess        # A163: the scale processes start with this module (FfmpegLog and rotation.Shim replace the attribute)
F32, F64 = np.float32, np.float64
WORKERS = max(1, min(4, (os.cpu_count() or 2) - 1))     # threads of the fallback path (_pump_threads)
PROCS = max(1, min(8, (os.cpu_count() or 2) // 2))      # A163: scale processes (_Pool); 1: no processes
SLOT_BYTES = 256 << 20                                  # A163: the most shared memory for the source frames of a pool
BLOCK = 32


def _fma(a, b, c):
    """a * b + c with one rounding (the product of two 32-bit floats is exact in 64 bits)."""
    return (a.astype(F64) * b + c).astype(F32)


def _taps(src, dst, d0, dn):
    """For the output positions d0 .. d0 + dn - 1 of an axis (src pixels -> dst pixels): the 3 source
    indices of each position (clamped to the picture) and their 3 weights."""
    scale = F32(src) / F32(dst)
    xi = (np.arange(d0, d0 + dn, dtype=F32) + F32(0.5)) * scale - F32(0.5)
    px = np.floor(xi)
    x = xi - px
    one = F32(1)
    y = one - x
    c1 = _fma((F32(2) * x - F32(3)) * x, x, one)
    c2 = _fma((F32(2) * y - F32(3)) * y, y, one)
    c3 = one - c1 - c2
    idx = np.clip(px.astype(np.int64)[None, :] + np.arange(3)[:, None], 0, src - 1)
    return idx, (c1, c2, c3)


class Plane:
    """Scales a window of one plane to 8 bits. (sw, sh): size of the source plane. (dw, dh): size of the full
    scaled plane. (x0, y0, w, h): the window of the scaled plane to make. bits: the bits of a source sample (8, or
    more for a source in 16-bit words, as yuv420p10le)."""

    def __init__(self, sw, sh, dw, dh, x0=0, y0=0, w=None, h=None, bits=8):
        w, h = w or dw, h or dh
        self.ix, self.cx = _taps(sw, dw, x0, w)
        iy, cy = _taps(sh, dh, y0, h)
        self.rows, inv = np.unique(iy, return_inverse=True)        # each source row is filtered one time
        self.iy = inv.reshape(iy.shape)
        self.cx = [c.astype(F64) for c in self.cx]
        self.cy = [c[:, None].astype(F64) for c in cy]
        self.box = (int(self.ix.min()), int(self.rows.min()), int(self.ix.max()) + 1, int(self.rows.max()) + 1)   # source x0, y0, x1, y1
        self.bits = bits
        if bits == 8:
            self.unit = (np.arange(256, dtype=F32) / F32(255)).astype(F64)      # the GPU reads a pixel as a float from 0 to 1
        else:                                     # p010 and p016: the value in the high bits of a 16-bit word
            self.unit = ((np.arange(1 << bits, dtype=np.int64) << (16 - bits)).astype(F32) / F32(65535)).astype(F64)
        self.den = F32(255) if bits == 8 else F32(65535)
        self.c0 = self.cx[0].astype(F32)

    @staticmethod
    def _mix(c, t):
        """c[0] * t[0] + c[1] * t[1] + c[2] * t[2] as the GPU does it: one 32-bit product, then two fused
        multiply-adds. All values are 32-bit floats that are kept in 64-bit arrays."""
        z = (c[0] * t[0]).astype(F32)
        z = (c[1] * t[1] + z).astype(F32)
        return (c[2] * t[2] + z).astype(F32)

    def __call__(self, src, ox=0, oy=0):
        """src: the source plane, or a part of it that starts at column ox and row oy. A163: the same float values
        as _mix with fewer and cheaper steps: each source row is read to a float one time (the same division as
        self.unit), the taps are columns of a block of rows, and the first product is a 32-bit product (the
        exact product, rounded one time, as in _mix)."""
        rows = self.rows - oy
        ix = [i - ox for i in self.ix]
        c0 = self.c0
        hx = np.empty((len(rows), ix[0].shape[0]), F32)
        contiguous = rows[-1] - rows[0] + 1 == len(rows)
        for a in range(0, len(rows), BLOCK):
            r = rows[a:a + BLOCK]
            u = (src[r[0]:r[-1] + 1] if contiguous else src[r]).astype(F32)
            if self.bits > 8:
                u *= F32(1 << (16 - self.bits))
            u /= self.den
            z = c0 * u[:, ix[0]]
            w = self.cx[1] * u[:, ix[1]]
            w += z
            z = w.astype(F32)
            np.multiply(self.cx[2], u[:, ix[2]], out=w)
            w += z
            hx[a:a + len(r)] = w
        out = np.empty((self.iy.shape[1], hx.shape[1]), np.uint8)
        for a in range(0, len(out), BLOCK):
            v = self._mix([c[a:a + BLOCK] for c in self.cy], [hx[self.iy[k, a:a + BLOCK]] for k in range(3)])
            v *= self.den
            if self.bits == 8:
                out[a:a + BLOCK] = np.clip(v, 0, 255, out=v)
            else:                                 # 16 bits, then the high 8 bits (the nv12 output of the kernel)
                out[a:a + BLOCK] = np.clip(v, 0, 65535, out=v).astype(np.uint16) >> 8
        return out


def probe(video):
    """Width, height (as ffmpeg gives the frames), and the color properties of the first video stream."""
    r = subprocess.run([platform_cfg.tool("ffprobe"), "-v", "error", "-select_streams", "v:0", "-show_entries",
                        "stream=width,height,pix_fmt,bits_per_raw_sample,color_space,color_range,color_transfer,color_primaries:stream_side_data=rotation",
                        "-of", "json", video], capture_output=True, text=True, check=True)
    s = json.loads(r.stdout)["streams"][0]
    rot = next((int(float(d["rotation"])) for d in s.get("side_data_list", []) if "rotation" in d), 0)
    w, h = (s["height"], s["width"]) if abs(rot) in (90, 270) else (s["width"], s["height"])
    fmt = s.get("pix_fmt", "")
    bits = int(s.get("bits_per_raw_sample") or 0) or next((b for b in (16, 14, 12, 10, 9) if str(b) in fmt), 8)
    return {"w": w, "h": h, "bits": bits, "rot": rot % 360, "color": {k: s[k] for k in ("color_space", "color_range", "color_transfer", "color_primaries")
                                      if s.get(k) and s[k] not in ("unknown", "unspecified")}}


def _setparams(color):
    """A filter that gives raw frames the color properties of the video. The NV12 to RGB conversion uses them."""
    names = {"color_space": "colorspace", "color_range": "range", "color_transfer": "color_trc", "color_primaries": "color_primaries"}
    return "setparams=" + ":".join(f"{names[k]}={v}" for k, v in color.items()) if color else ""


def _even_box(boxes, w, h):
    """The smallest source window with even edges that contains the luma box and 2 x the chroma box."""
    (lx0, ly0, lx1, ly1), (cx0, cy0, cx1, cy1) = boxes
    x0, y0 = min(lx0, 2 * cx0) // 2 * 2, min(ly0, 2 * cy0) // 2 * 2
    x1, y1 = min(w, -(-max(lx1, 2 * cx1) // 2) * 2), min(h, -(-max(ly1, 2 * cy1) // 2) * 2)
    return x0, y0, x1 - x0, y1 - y0


class Scaler:
    """yuv420p frame (or an even window of it; yuv420p<bits>le for more than 8 bits) -> NV12 window of the scaled
    frame."""

    def __init__(self, sw, sh, dw, dh, x0=0, y0=0, w=None, h=None, bits=8, flip=False):
        """flip: a 180 degree tag (the source is not turned): scale the mirrored window, then turn the output."""
        w, h = w or dw, h or dh
        self.args = [sw, sh, dw, dh, x0, y0, w, h, bits, flip]   # A163: a scale process makes the same Scaler
        if flip:
            x0, y0 = dw - x0 - w, dh - y0 - h
        assert x0 % 2 == 0 and y0 % 2 == 0 and w % 2 == 0 and h % 2 == 0
        self.w, self.h, self.bits, self.flip = w, h, bits, flip
        self.luma = Plane(sw, sh, dw, dh, x0, y0, w, h, bits)
        self.chroma = Plane(sw // 2, sh // 2, dw // 2, dh // 2, x0 // 2, y0 // 2, w // 2, h // 2, bits)
        self.sx, self.sy, self.sw, self.sh = _even_box((self.luma.box, self.chroma.box), sw, sh)
        self.dtype = np.uint8 if bits == 8 else np.dtype("<u2")
        self.pix_fmt = "yuv420p" if bits == 8 else f"yuv420p{bits}le"
        self.in_bytes = self.sw * self.sh * 3 // 2 * (1 if bits == 8 else 2)
        self.out_bytes = w * h * 3 // 2

    def crop_filter(self):
        return f"crop={self.sw}:{self.sh}:{self.sx}:{self.sy}:exact=1"

    def __call__(self, buf):
        n = self.sw * self.sh
        a = np.frombuffer(buf, self.dtype)
        y = self.luma(a[:n].reshape(self.sh, self.sw), self.sx, self.sy)
        u = self.chroma(a[n:n + n // 4].reshape(self.sh // 2, self.sw // 2), self.sx // 2, self.sy // 2)
        v = self.chroma(a[n + n // 4:].reshape(self.sh // 2, self.sw // 2), self.sx // 2, self.sy // 2)
        if self.flip:                                      # hflip,vflip after the scale, as the GPU chain
            y, u, v = y[::-1, ::-1], u[::-1, ::-1], v[::-1, ::-1]
        return np.ascontiguousarray(y).tobytes() + np.stack([u, v], -1).tobytes()


def _read(pipe, size):
    buf = pipe.read(size)
    return buf if len(buf) == size else None


def _readinto(pipe, view):
    """Fills view from the pipe. False at the end of the stream."""
    got = 0
    while got < len(view):
        k = pipe.readinto(view[got:])
        if not k:
            return False
        got += k
    return True


def _attach(name):
    """A163: the shared memory of the main process, in a scale process (it does not free the memory at its end)."""
    from multiprocessing import shared_memory
    try:
        return shared_memory.SharedMemory(name, track=False)
    except TypeError:                                    # Python before 3.13: no track argument
        m = shared_memory.SharedMemory(name)
        try:
            from multiprocessing import resource_tracker
            resource_tracker.unregister(m._name, "shared_memory")
        except Exception:
            pass
        return m


def _worker():
    """A163: a scale process (python cuda_scale.py --worker). The lines on stdin: "S <in> <out> <args>" (a new Scaler
    and the two shared memories of the frames), "J <slot>" (scale the frame in a slot). One line on stdout for each
    line: "ok" or the slot, or "E <message>". The process stops at the end of stdin."""
    sc, mem, out = None, {}, sys.stdout.buffer
    for line in sys.stdin.buffer:
        cmd, _, rest = line.decode().strip().partition(" ")
        try:
            if cmd == "S":
                a, b, args = rest.split(" ", 2)
                for k in [k for k in mem if k not in (a, b)]:
                    mem.pop(k).close()
                for k in (a, b):
                    if k not in mem:
                        mem[k] = _attach(k)
                sc, src, dst, reply = Scaler(*json.loads(args)), mem[a].buf, mem[b].buf, "ok"
            else:
                slot = int(rest)
                ib, ob = sc.in_bytes, sc.out_bytes
                dst[slot * ob:(slot + 1) * ob] = sc(src[slot * ib:(slot + 1) * ib])
                reply = rest
        except Exception as e:                           # the main process scales the frame itself
            reply = "E " + repr(e).replace("\n", " ")
        out.write(reply.encode() + b"\n")
        out.flush()


class _Pool:
    """A163: n scale processes and the shared memory of their frames. numpy holds the lock of Python for each small
    step, so threads do not scale the frames in parallel (E: 1 thread 25 frames/s, 4 threads 32); processes do."""

    def __init__(self, n):
        env = dict(os.environ, OPENBLAS_NUM_THREADS="1", OMP_NUM_THREADS="1", MKL_NUM_THREADS="1")
        flags = {"creationflags": _sp.CREATE_NO_WINDOW} if os.name == "nt" else {}
        self.procs = [_sp.Popen([sys.executable, os.path.abspath(__file__), "--worker"], stdin=_sp.PIPE,
                                stdout=_sp.PIPE, env=env, **flags) for _ in range(n)]
        self.mem, self.ok = None, True

    def setup(self, sc):
        """The slots for the frames of sc; returns their number."""
        from multiprocessing import shared_memory
        n = len(self.procs)
        slots = max(n + 1, min(2 * n, SLOT_BYTES // sc.in_bytes))
        need = (slots * sc.in_bytes, slots * sc.out_bytes)
        if self.mem is None or any(m.size < k for m, k in zip(self.mem, need)):
            self._free()
            self.mem = [shared_memory.SharedMemory(create=True, size=k) for k in need]
        msg = f"S {self.mem[0].name} {self.mem[1].name} {json.dumps(sc.args)}\n".encode()
        for p in self.procs:
            p.stdin.write(msg)
            p.stdin.flush()
        for p in self.procs:
            self.reply(p)
        return slots

    def send(self, p, slot):
        p.stdin.write(f"J {slot}\n".encode())
        p.stdin.flush()

    def reply(self, p):
        r = p.stdout.readline().decode().strip()
        if not r or r.startswith("E"):
            raise RuntimeError(f"cuda_scale process: {r or 'no reply'}")
        return r

    def _free(self):
        for m in self.mem or ():
            try:
                m.close()
                m.unlink()
            except (OSError, BufferError):
                pass
        self.mem = None

    def close(self):
        for p in self.procs:
            try:
                p.stdin.close()                          # the process stops at the end of stdin
            except OSError:
                pass
        for p in self.procs:
            try:
                p.wait(5)
            except _sp.TimeoutExpired:
                p.kill()
        self._free()


_POOLS, _POOL_LOCK = [], threading.Lock()


def _take_pool():
    if PROCS < 2:
        return None
    with _POOL_LOCK:
        if _POOLS:
            return _POOLS.pop()
    try:
        return _Pool(PROCS)
    except OSError:
        return None


def _give_pool(pool):
    if pool.ok:
        with _POOL_LOCK:
            _POOLS.append(pool)
    else:
        pool.close()


@atexit.register
def _close_pools():
    with _POOL_LOCK:
        while _POOLS:
            _POOLS.pop().close()


def _pump_procs(src, scaler, dst, pool, slots):
    """Frames of ffmpeg 1 -> the scale processes -> ffmpeg 2, in the sequence of the frames. Frame f goes to process
    f % n and to slot f % slots; a slot is used again only after its frame went to ffmpeg 2. If a process fails, this
    thread scales the frames itself (the pool is then closed). slots: from pool.setup."""
    ib, ob = scaler.in_bytes, scaler.out_bytes
    inv, outv = pool.mem[0].buf, pool.mem[1].buf
    pending = collections.deque()

    def done():
        slot, p = pending.popleft()
        if p is not None and pool.ok:
            try:
                pool.reply(p)
                dst.stdin.write(outv[slot * ob:(slot + 1) * ob])
                return
            except (RuntimeError, OSError):
                pool.ok = False
        dst.stdin.write(scaler(inv[slot * ib:(slot + 1) * ib]))

    try:
        f = 0
        while True:
            if len(pending) == slots:
                done()
            slot = f % slots
            if not _readinto(src.stdout, inv[slot * ib:(slot + 1) * ib]):
                break
            p = pool.procs[f % len(pool.procs)] if pool.ok else None
            if p is not None:
                try:
                    pool.send(p, slot)
                except OSError:
                    pool.ok, p = False, None
            pending.append((slot, p))
            f += 1
        while pending:
            done()
    finally:
        for slot, p in pending:                          # the reader stopped: read the open replies
            if p is not None and pool.ok:
                try:
                    pool.reply(p)
                except (RuntimeError, OSError):
                    pool.ok = False
        del inv, outv


def _pump_threads(src, scaler, dst):
    pool = ThreadPoolExecutor(WORKERS)
    jobs = collections.deque()
    try:
        while True:
            buf = _read(src.stdout, scaler.in_bytes)
            if buf is None:
                break
            jobs.append(pool.submit(scaler, buf))
            if len(jobs) >= 2 * WORKERS:
                dst.stdin.write(jobs.popleft().result())
        while jobs:
            dst.stdin.write(jobs.popleft().result())
    finally:
        pool.shutdown(wait=False, cancel_futures=True)


def _pump(src, scaler, dst):
    """Thread: frames of ffmpeg 1 -> scale -> ffmpeg 2. A163: in scale processes (_Pool); threads when there is no
    pool."""
    pool = _take_pool()
    try:
        slots = 0
        if pool is not None:
            try:
                slots = pool.setup(scaler)
            except (RuntimeError, OSError):
                pool.ok = False
        if slots and pool.ok:
            _pump_procs(src, scaler, dst, pool, slots)
        else:
            _pump_threads(src, scaler, dst)
    except (BrokenPipeError, OSError, ValueError):
        pass                                             # the reader stopped
    finally:
        if pool is not None:
            _give_pool(pool)
        try:
            dst.stdin.close()
        except OSError:
            pass
        src.kill()


def _decode(video, pre, filters, scaler, post=()):
    turn = ["-noautorotate"] if scaler.flip else []          # the flip comes after the scale (Scaler)
    cmd = [platform_cfg.tool("ffmpeg"), "-v", "error"] + platform_cfg.hwaccel() + list(pre) + turn + ["-i", video, "-vf",
           ",".join(filters + ["format=" + scaler.pix_fmt, scaler.crop_filter()])] + list(post) + ["-fps_mode", "passthrough", "-f", "rawvideo", "-"]
    return subprocess.Popen(cmd, stdout=subprocess.PIPE, bufsize=scaler.in_bytes)


def rgb_frames(video, start, dur, fps, fw, fh, x0, y0, cw, ch):
    """Yields the RGB crops (ch x cw x 3) of the frames of a window of the video. The same pictures as the GPU chain
    fps, scale_cuda=fw:fh, hwdownload, format=nv12, crop=cw:ch:x0:y0, format=rgb24."""
    info = probe(video)
    x0, y0 = x0 // 2 * 2, y0 // 2 * 2                      # the crop filter does this for NV12
    sc = Scaler(info["w"], info["h"], fw, fh, x0, y0, cw, ch, info["bits"], flip=info["rot"] == 180)
    src = _decode(video, ["-ss", str(start), "-t", str(dur)], [f"fps={fps}"] if fps else [], sc)
    vf = ",".join(f for f in (_setparams(info["color"]), "format=rgb24") if f)
    dst = subprocess.Popen([platform_cfg.tool("ffmpeg"), "-v", "error", "-f", "rawvideo", "-pix_fmt", "nv12", "-s", f"{cw}x{ch}", "-i", "-",
                            "-vf", vf, "-fps_mode", "passthrough", "-f", "rawvideo", "-"],
                           stdin=subprocess.PIPE, stdout=subprocess.PIPE, bufsize=cw * ch * 3 * 4)
    threading.Thread(target=_pump, args=(src, sc, dst), daemon=True).start()
    size = cw * ch * 3
    try:
        while True:
            buf = _read(dst.stdout, size)
            if buf is None:
                break
            yield np.frombuffer(buf, np.uint8).reshape(ch, cw, 3)
    finally:
        dst.kill()
        src.kill()


def keyframes_1fps(video, n, pattern, width=1920):
    """Writes n JPEG files, one for each second. The same pictures as the GPU chain
    fps=1:round=down, scale_cuda=1920:-2, hwdownload, format=nv12, then JPEG with -q:v 3."""
    info = probe(video)
    height = max(2, (int(round(width * info["h"] / info["w"])) + 1) // 2 * 2)
    sc = Scaler(info["w"], info["h"], width, height, bits=info["bits"], flip=info["rot"] == 180)
    src = _decode(video, [], ["fps=1:round=down"], sc, ["-frames:v", str(n)])
    cmd = [platform_cfg.tool("ffmpeg"), "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "nv12", "-s", f"{width}x{height}", "-i", "-"]
    if info["color"]:
        cmd += ["-vf", _setparams(info["color"])]
    dst = subprocess.Popen(cmd + ["-fps_mode", "passthrough", "-q:v", "3", pattern], stdin=subprocess.PIPE)
    _pump(src, sc, dst)
    if dst.wait() != 0:
        raise RuntimeError("ffmpeg did not write the keyframes")


if __name__ == "__main__" and sys.argv[1:] == ["--worker"]:
    _worker()
