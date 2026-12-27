"""Lab experiment (2026-12-27): graph capture of the WebGPU provider for YOLOX and HRNet. Plan: <DATA>/plan.md.
Use:  graphcap.py build | prep | smoke | smoke2 | measure [part ...] | table
measure holds the heavy lock (text TIME) one time for all parts. Each variant is one process and saves its result at once.
A finished variant is not run again (delete <DATA>/m_*.json for a new measurement). A file <DATA>/STOP stops the run.
Standard library only."""
import ctypes, glob, json, os, re, shutil, subprocess, sys, threading, time

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, '..', '..', '..'))
DATA = r'D:\bananashot-lab\ws\mgr\graphcap'
N = r'C:\w\banana-shot\.claude\worktrees\s5-speed-741909\target\native\windows-x64'
LOCK = r'C:\w\banana-shot\.claude\worktrees\mgr-docs\tools\auto-analysis\heavy_lock.py'
JAVA_HOME = r'C:\Users\leetv\.jdks\temurin-25.0.2'
WORK = r'C:\Users\leetv\AppData\Roaming\BananaShot\detect-work'
MAIN = 'org.litvin.autodetect.rough.GraphCaptureLabMain'
MATCHES = [(r'D:\PXL_20261116_1_Igor.mp4', 'igor'), (r'D:\PXL_20261219_1_Yana.mp4', 'yana')]
SECONDS = 6          # the timed part of a variant
PLANNED = 17         # one variant with start, warm-up and the check of the results
# name: path, capture, validation, batch
V = {'app1': ('app', 0, '-', 1), 'fixed': ('fixed', 0, '-', 1), 'capture': ('fixed', 1, '-', 1),
     'capnoval': ('fixed', 1, 'disabled', 1), 'noval': ('app', 0, 'disabled', 1), 'app2': ('app', 0, '-', 1),
     'allgpu': ('app', 0, '-', 1),
     'b2': ('app', 0, '-', 2), 'b4': ('app', 0, '-', 4), 'b8': ('app', 0, '-', 8),
     'cap2': ('fixed', 1, '-', 2), 'cap4': ('fixed', 1, '-', 4), 'cap8': ('fixed', 1, '-', 8)}
SINGLE = ['app1', 'fixed', 'capture', 'capnoval', 'noval', 'app2']
# The plugin has no SpaceToDepth, and ONNX Runtime makes one from the first 8 Slice nodes of the detector. Without this
# optimizer step all nodes of the detector are on the GPU; graph capture needs that.
OFF = {('yolox', v): ('-Dlab.off=SliceConcatToSpaceToDepthFusion',) for v in ('allgpu', 'fixed', 'capture', 'capnoval')}
PARTS = {'pose1': [('hrnet', v) for v in SINGLE[:3]], 'pose2': [('hrnet', v) for v in SINGLE[3:]],
         'det1': [('yolox', v) for v in ('app1', 'allgpu', 'fixed', 'capture')], 'det2': [('yolox', v) for v in SINGLE[3:]],
         'batch1': [('hrnet', v) for v in ('b2', 'b4', 'b8')], 'batch2': [('hrnet', v) for v in ('cap2', 'cap4', 'cap8')]}
GATE = {'hrnet': (15, 30), 'yolox': (25, 45)}


def detection():
    """The run log of a detection that runs now, or None: a new line in the last 5 minutes and no @result at its end."""
    logs = glob.glob(os.path.join(WORK, '*', '**', 'run.log'), recursive=True)
    if not logs: return None
    f = max(logs, key=os.path.getmtime)
    if time.time() - os.path.getmtime(f) > 300: return None
    with open(f, 'rb') as h:
        h.seek(max(0, os.path.getsize(f) - 2000))
        lines = h.read().decode('utf-8', 'replace').strip().splitlines()
    return None if lines and '@result' in lines[-1] else f


def free():
    for d in ('C:\\', 'D:\\'):
        if shutil.disk_usage(d).free < 10e9: sys.exit(f'less than 10 GB free on {d}')
    if os.path.exists(os.path.join(DATA, 'STOP')): sys.exit('STOP file')
    d = detection()
    if d: sys.exit(f'a detection runs: {d}')


def cpu_times():
    v = [ctypes.c_ulonglong() for _ in range(3)]
    ctypes.windll.kernel32.GetSystemTimes(*[ctypes.byref(x) for x in v])
    idle, kernel, user = [x.value / 1e7 for x in v]
    return idle, kernel + user


def gpu_sample():
    q = 'utilization.gpu,power.draw,memory.used,clocks.sm'
    t = subprocess.run(['nvidia-smi', '--query-gpu=' + q, '--format=csv,noheader,nounits'], capture_output=True, text=True).stdout
    return [float(x) for x in t.strip().split(',')]


class Gpu(threading.Thread):
    """nvidia-smi, 1 sample each second: (time, busy %, W, MB, MHz)."""
    def __init__(self):
        super().__init__(daemon=True); self.rows = []
        self.p = subprocess.Popen(['nvidia-smi', '--query-gpu=utilization.gpu,power.draw,memory.used,clocks.sm', '--format=csv,noheader,nounits', '-l', '1'],
                                  stdout=subprocess.PIPE, text=True)

    def run(self):
        for ln in self.p.stdout:
            try: self.rows.append([time.time()] + [float(x) for x in ln.split(',')])
            except ValueError: pass

    def stop(self): self.p.kill(); self.join(3); return self.rows


def java(args, log, props=(), limit=120):
    snap = os.path.join(DATA, 'classes')
    cp = ';'.join([snap + r'\test', snap + r'\main', open(os.path.join(DATA, 'cp.txt')).read().strip()])
    af = os.path.join(DATA, 'args.txt')
    open(af, 'w').write('-cp "' + cp.replace('\\', '/') + '"\n')
    cmd = [JAVA_HOME + r'\bin\java.exe', '-Xmx2g', '-XX:MaxDirectMemorySize=2g', f'-XX:ErrorFile={DATA}\\hs_err_%p.log', f'-XX:ReplayDataFile={DATA}\\replay_%p.log',
           f'-Dbananashot.appDataDir={DATA}\\appdata', f'-Donnxruntime.native.path={N}\\onnxruntime', *props, '--enable-native-access=ALL-UNNAMED', '@' + af, MAIN, *args]
    with open(log, 'w') as f:
        try: return subprocess.run(cmd, cwd=DATA, stdin=subprocess.DEVNULL, stdout=f, stderr=subprocess.STDOUT, timeout=limit).returncode
        except subprocess.TimeoutExpired: return 'time limit'


def variant(model, name, seconds, prefix, props=(), spec=None):
    path, cap, val, batch = spec or V[name]
    out = os.path.join(DATA, f'{prefix}_{model}_{name}.json')
    log = out[:-5] + '.log'
    before = gpu_sample(); g = Gpu(); g.start(); c0 = cpu_times(); t = time.time()
    props = (*props, *(() if spec else OFF.get((model, name), ())))
    rc = java(['run', N, DATA, model, path, str(cap), val, str(batch), str(seconds), out], log, props, 2 * PLANNED)
    took = time.time() - t; c1 = cpu_times(); rows = g.stop()
    if rc != 0 or not os.path.exists(out):
        tail = open(log, errors='replace').read()[-1500:]
        return None, f'{model} {name}: rc {rc} after {took:.0f} s\n{tail}'
    j = json.load(open(out))
    w = [r for r in rows if j['start'] / 1000 + 0.5 <= r[0] <= j['end'] / 1000 + 0.5]
    mean = lambda i: round(sum(r[i] for r in w) / len(w), 1) if w else None
    busy = (c1[1] - c0[1]) - (c1[0] - c0[0])
    j['gpu'] = {'samples': len(w), 'busy': mean(1), 'watt': mean(2), 'mhz': mean(4), 'mbMore': max(r[3] for r in rows) - before[2] if rows else None, 'before': before}
    j['pcCpuPercent'] = round(100 * busy / (c1[1] - c0[1]), 1)
    j['wallSeconds'] = round(took, 1)
    json.dump(j, open(out, 'w'), indent=1)
    return j, line(name, j)


def line(name, j):
    d, c, g = j['vsApp'], j['vsCpu'], j['gpu']
    s = ' '.join(f'{k[0]}{v:.1f}' for k, v in j['stagesMs'].items())
    px = f" px {d['keypointPx']:.2f}/{d['keypointPxScore03']:.2f} score {d['keypointScore']:.5f}" if j['model'] == 'hrnet' else ''
    return (f"{j['model']} {name:9s} ms {j['ms']:6.2f} ({j['p10']:.2f}..{j['p90']:.2f}) runs {j['runs']:4d} [{s}] cpu {j['cpuMsPerPicture']:.1f} ms | GPU {g['busy']} % {g['watt']} W "
            f"{g['mhz']} MHz +{g['mbMore']:.0f} MB n{g['samples']} (before {g['before'][0]:.0f} %) | load {j['loadMs']:.0f} first {j['firstRunMs']:.0f} | app {d['max']}{px} | "
            f"cpu {c['max']} | ok {j['ok']} | {j['wallSeconds']} s, PC cpu {j['pcCpuPercent']} %")


def build():
    env = dict(os.environ, JAVA_HOME=JAVA_HOME)
    r = subprocess.run(['mvn.cmd', '-o', '-q', 'test-compile', '-Dkotlin.compiler.daemon=false'], cwd=REPO, env=env)
    if r.returncode: sys.exit(r.returncode)
    # a copy: no later compile can change the code of the measurement
    snap = os.path.join(DATA, 'classes'); shutil.rmtree(snap, ignore_errors=True)
    shutil.copytree(os.path.join(REPO, 'target', 'classes'), snap + r'\main'); shutil.copytree(os.path.join(REPO, 'target', 'test-classes'), snap + r'\test')
    a = re.search(r'"(.*)"', open(r'D:\bananashot-lab\ws\mgr\base\cp_new.txt').read()).group(1).split(';')[2:]
    open(os.path.join(DATA, 'cp.txt'), 'w').write(';'.join(a))
    c = subprocess.run(['git', 'rev-parse', 'HEAD'], cwd=REPO, capture_output=True, text=True).stdout.strip()
    s = subprocess.run(['git', 'status', '--short', '--', 'src', 'tools'], cwd=REPO, capture_output=True, text=True).stdout.strip()
    open(os.path.join(DATA, 'commit.txt'), 'w').write(c + '\n' + s + '\n'); print('build', c, s)


def prep():
    args = []
    for video, m in MATCHES:
        r = json.load(open(rf'D:\bananashot-lab\ws\mgr\rel21\runs\{m}_new\result.json', encoding='utf-8'))['rallies']
        pick = [r[int((i + 0.5) * len(r) / 10)] for i in range(10)]
        args.append(video + '=' + ','.join('%.1f' % (x['start'] + 1) for x in pick))
    rc = java(['prep', N, DATA, *args], os.path.join(DATA, 'prep.log'), limit=120)
    print(open(os.path.join(DATA, 'prep.log'), errors='replace').read()[-3000:]); print('rc', rc); return rc


def smoke():
    """Each model for 1 s: app, fixed, capture; capture with the Java API only (no fixed buffers); capture of the detector as it is."""
    bad = 0
    for model in ('hrnet', 'yolox'):
        for name, spec, props in (('app1', None, ()), ('fixed', None, ()), ('capasis', ('fixed', 1, '-', 1), ('-Dlab.log=VERBOSE',)), ('javacap', ('app', 1, '-', 1), ())):
            free(); j, text = variant(model, name, 1, 's', props, spec); print(text, flush=True); bad += j is None
    return bad


def smoke2():
    """The detector with all nodes on the GPU, and the other variants, for 1 s."""
    bad = 0
    for model, name, spec, props in (('yolox', 'allgpu', None, ()), ('yolox', 'capture', None, ()), ('yolox', 'noval', None, ()), ('hrnet', 'capnoval', None, ()),
                                     ('hrnet', 'b8', None, ()), ('hrnet', 'cap8', None, ())):
        free(); j, text = variant(model, name, 1, 's', props, spec); print(text, flush=True); bad += j is None
    return bad


def measure(parts):
    t0 = time.time(); todo = [(p, m, v) for p in parts for m, v in PARTS[p]]
    for p, m, v in todo:
        if os.path.exists(os.path.join(DATA, f'm_{m}_{v}.json')): print(p, m, v, 'is done'); continue
        free(); t = time.time()
        j, text = variant(m, v, SECONDS, 'm'); print(time.strftime('%H:%M:%S'), p, text, flush=True)
        if j is None: return 1                                  # an error: no more variants
        if v == 'app1' and not (GATE[m][0] <= j['ms'] <= GATE[m][1] and j['ok']): print('the known part fails: stop'); return 1
        if time.time() - t > 2 * PLANNED or time.time() - t0 > 2 * PLANNED * len(todo): print('over 2 times the planned time: stop'); return 1
    table(); return 0


def table():
    r = {}
    for f in glob.glob(os.path.join(DATA, 'm_*.json')):
        m, v = os.path.basename(f)[2:-5].split('_'); r[m, v] = json.load(open(f)); 
    for m in GATE:
        for v in V:
            if (m, v) in r: print(line(v, r[m, v]))
    mix = lambda a: 2 * r['hrnet', a]['ms'] + 0.36 * r['yolox', a]['ms']
    if all((m, v) in r for m in GATE for v in SINGLE):
        base = (mix('app1') + mix('app2')) / 2
        print(f"mix (2 poses + 0.36 detector parts): app {mix('app1'):.1f} and {mix('app2'):.1f} ms, noise {100 * abs(mix('app1') - mix('app2')) / base:.1f} %")
        rows = [(v, mix(v)) for v in ('fixed', 'capture', 'capnoval', 'noval')]
        one = r['yolox', 'app1']['ms'] / 2 + r['yolox', 'app2']['ms'] / 2
        if ('yolox', 'allgpu') in r: rows.append(('allgpu', base + 0.36 * (r['yolox', 'allgpu']['ms'] - one)))
        rows += [(v, 2 * r['hrnet', v]['ms'] + 0.36 * one) for v in ('b2', 'b4', 'b8', 'cap2', 'cap4', 'cap8') if ('hrnet', v) in r]
        print('  (allgpu: only the detector changes; b and cap: only the pose changes)')
        for v, t in rows: print(f'  {v:9s} {t:.1f} ms, {100 * (t / base - 1):+.1f} %')


if __name__ == '__main__':
    what = sys.argv[1]
    if what in ('build', 'prep', 'smoke', 'smoke2', 'measure') and not os.environ.get('HEAVY_LOCK_HELD'):
        free()
        text = {'build': 'compile the graph capture lab', 'prep': 'graph capture lab: inputs (under 1 min)', 'smoke': 'graph capture lab: smoke run (about 1 min)',
                'smoke2': 'graph capture lab: smoke run 2 (about 1 min)', 'measure': 'TIME graph capture measurement (about 5 min)'}[what]
        sys.exit(subprocess.run([sys.executable, LOCK, 'run', '--who', 'manager', '--what', text, '--', sys.executable, os.path.abspath(__file__), *sys.argv[1:]]).returncode)
    if what != 'table': free()
    sys.exit({'build': lambda: build() or 0, 'prep': prep, 'smoke': smoke, 'smoke2': smoke2, 'measure': lambda: measure(sys.argv[2:] or list(PARTS)), 'table': lambda: table() or 0}[what]())
